package ru.negorkin.uicoverage.inspector;

import com.codeborne.selenide.WebDriverRunner;
import org.openqa.selenium.WebDriver;
import ru.negorkin.uicoverage.core.inventory.PageObjectRegistry;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.core.model.PageObjectElement;
import ru.negorkin.uicoverage.core.model.PoLocator;
import ru.negorkin.uicoverage.core.normalize.UrlNormalizer;
import ru.negorkin.uicoverage.inspector.codegen.Names;
import ru.negorkin.uicoverage.inspector.report.InspectionWriter;
import ru.negorkin.uicoverage.selenide.engine.ElementInfo;
import ru.negorkin.uicoverage.selenide.engine.ScanOptions;
import ru.negorkin.uicoverage.selenide.engine.ScanResult;
import ru.negorkin.uicoverage.selenide.engine.SelectorEngine;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverageConfig.LocatorStyle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Collects the elements of visited pages with verified CSS/XPath selectors.
 *
 * <ul>
 *   <li>{@link #capture} — full scan of the current page, incl. elements hidden in the DOM
 *       (closed modals) and open Shadow DOM; also starts observing the document.</li>
 *   <li>{@link #drain} — cheap: collects elements that appeared since the last call (portals, menus,
 *       lazy content), described at the moment they appeared. Re-captures if the URL changed.</li>
 * </ul>
 *
 * <p>With a {@link PageObjectRegistry}, every element is matched against existing PageObject fields
 * in the browser, so the output can tell what is not declared yet and which fields were never found.</p>
 *
 * <p>Quick use from a test: {@code UiInspector.dump("orders")}.</p>
 */
public class UiInspector {

    private final SelectorEngine     engine;
    private final UrlNormalizer      normalizer;
    private final PageObjectRegistry registry;
    private final ScanOptions        options;

    private final Map<PageKey, PageInspection> pages = new ConcurrentHashMap<>();
    private final ThreadLocal<String> lastCapturedUrl = new ThreadLocal<>();

    public UiInspector(SelectorEngine engine,
                       UrlNormalizer normalizer,
                       PageObjectRegistry registry,
                       String elementSelector,
                       List<String> ignoreSelectors) {
        this.engine     = engine;
        this.normalizer = normalizer;
        this.registry   = registry != null ? registry : new PageObjectRegistry();
        this.options    = ScanOptions.inspector()
                .withElementSelector(elementSelector)
                .withIgnore(ignoreSelectors);
    }

    /** Inspector without PageObject comparison and with default URL normalisation. */
    public static UiInspector standalone() {
        return new UiInspector(new SelectorEngine(), new UrlNormalizer("", List.of(), List.of()),
                null, null, List.of());
    }

    /**
     * One-liner for tests: inspect the current Selenide page and write elements + a PageObject draft
     * to {@code target/ui-inspector/<name>/}.
     *
     * @return the output directory
     */
    public static Path dump(String name) {
        UiInspector inspector = standalone();
        inspector.capture(WebDriverRunner.getWebDriver(), Names.withSuffix(Names.pascal(name), "Page"));
        Path out = Path.of("target", "ui-inspector", Names.camel(name).isEmpty() ? "page" : Names.camel(name));
        try {
            new InspectionWriter("generated.pages").write(inspector.pages(), out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out;
    }

    // ── capturing ─────────────────────────────────────────────────────────────

    public PageInspection capture(WebDriver driver) {
        return capture(driver, null);
    }

    /** Full scan of the current page. {@code classNameHint} names the generated PageObject class. */
    public PageInspection capture(WebDriver driver, String classNameHint) {
        String url = driver.getCurrentUrl();
        PageKey key = normalizer.normalizeLiveUrl(url);
        PageInspection page = page(key);
        page.addUrl(url);
        page.classNameHint(classNameHint);

        Indexed po = index(key);
        ScanOptions opts = options.withLocators(po.locators());

        engine.observe(driver, opts);           // before the scan, so nothing slips in between
        ScanResult result = engine.scan(driver, opts);

        for (ElementInfo info : result.elements()) {
            page.add(InspectedElement.of(info, InspectedElement.SCAN, po.declaredIn(info.locatorIds())));
        }
        result.containers().forEach(page::addModal);
        result.locators().forEach((id, match) -> {
            PageObjectElement field = po.byId().get(id);
            if (field != null && field.page().equals(key)) {
                page.pageObjectField(field.declaredIn(), field.locator().display(), match.isPresent());
            }
        });
        addObserved(driver, page, po);
        lastCapturedUrl.set(url);
        return page;
    }

    /** Collect elements that appeared since the last call; full capture if the URL changed. */
    public void drain(WebDriver driver) {
        String url = driver.getCurrentUrl();
        if (!Objects.equals(url, lastCapturedUrl.get())) {
            capture(driver);
            return;
        }
        PageKey key = normalizer.normalizeLiveUrl(url);
        addObserved(driver, page(key), index(key));
    }

    private void addObserved(WebDriver driver, PageInspection page, Indexed po) {
        for (ElementInfo info : engine.drainObserved(driver)) {
            page.add(InspectedElement.of(info, InspectedElement.OBSERVED, po.declaredIn(info.locatorIds())));
        }
    }

    // ── results ───────────────────────────────────────────────────────────────

    public List<PageInspection> pages() {
        List<PageInspection> list = new ArrayList<>(pages.values());
        list.sort(Comparator.comparing(p -> p.pageKey().getTemplate()));
        return list;
    }

    public Optional<PageInspection> page(String template) {
        return Optional.ofNullable(pages.get(new PageKey(template)));
    }

    public void write(Path outDir, String basePackage) throws IOException {
        write(outDir, basePackage, LocatorStyle.AUTO);
    }

    /** Writes elements.json / elements.md and PageObject drafts with locators in {@code style}. */
    public void write(Path outDir, String basePackage, LocatorStyle style) throws IOException {
        new InspectionWriter(basePackage, style).write(pages(), outDir);
    }

    private PageInspection page(PageKey key) {
        return pages.computeIfAbsent(key, PageInspection::new);
    }

    // ── PageObject locators for the browser ──────────────────────────────────

    private record Indexed(Map<String, PoLocator> locators, Map<String, PageObjectElement> byId) {
        List<String> declaredIn(List<String> ids) {
            List<String> out = new ArrayList<>();
            for (String id : ids) {
                PageObjectElement f = byId.get(id);
                if (f != null && f.declaredIn() != null && !out.contains(f.declaredIn())) out.add(f.declaredIn());
            }
            return out;
        }
    }

    private Indexed index(PageKey page) {
        List<PageObjectElement> fields = registry.forPage(page);
        Map<String, PoLocator> locators = new LinkedHashMap<>();
        Map<String, PageObjectElement> byId = new HashMap<>();
        for (int i = 0; i < fields.size(); i++) {
            locators.put(Integer.toString(i), fields.get(i).locator());
            byId.put(Integer.toString(i), fields.get(i));
        }
        return new Indexed(locators, byId);
    }
}
