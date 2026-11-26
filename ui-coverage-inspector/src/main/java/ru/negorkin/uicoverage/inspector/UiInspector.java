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

        Indexed po = index();
        // the observer outlives the route in an SPA: give it every page's locators once, and attribute
        // what it records to the page it appeared on (see addObserved)
        engine.observe(driver, options.withLocators(po.locators()));   // before the scan: nothing slips in
        ScanResult result = engine.scan(driver, options.withLocators(po.locatorsFor(key)));

        for (ElementInfo info : result.elements()) {
            page.add(InspectedElement.of(info, InspectedElement.SCAN, po.declaredIn(info.locatorIds(), key)));
        }
        result.containers().forEach(page::addModal);
        result.locators().forEach((id, match) -> {
            PageObjectElement field = po.byId().get(id);
            if (field != null && field.page().equals(key)) {
                page.pageObjectField(field.declaredIn(), field.locator().display(), match.isPresent());
            }
        });
        addObserved(driver, url);
        lastCapturedUrl.set(url);
        return page;
    }

    /** Collect elements that appeared since the last call; full capture if the URL changed. */
    public void drain(WebDriver driver) {
        String url = driver.getCurrentUrl();
        if (url == null || !(url.startsWith("http:") || url.startsWith("https:"))) return;   // data:, about:blank
        if (!Objects.equals(url, lastCapturedUrl.get())) {
            capture(driver);
            return;
        }
        addObserved(driver, url);
    }

    /**
     * Observed elements go to the page whose URL was current <b>when they appeared</b>, not when they
     * are drained: after an SPA route change the new page's elements are often recorded before the next
     * WebDriver command notices the new URL.
     */
    private void addObserved(WebDriver driver, String currentUrl) {
        Indexed po = index();
        for (ElementInfo info : engine.drainObserved(driver)) {
            String appearedOn = info.attr(InspectedElement.PAGE_URL);
            String url = appearedOn.isBlank() ? currentUrl : appearedOn;
            PageKey key = normalizer.normalizeLiveUrl(url);
            PageInspection page = page(key);
            page.addUrl(url);
            page.add(InspectedElement.of(info, InspectedElement.OBSERVED, po.declaredIn(info.locatorIds(), key)));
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

    /** All PageObject fields under stable ids; the registry is filled once, before the first capture. */
    private record Indexed(Map<String, PoLocator> locators, Map<String, PageObjectElement> byId) {

        /** Locators relevant to {@code page}: its own fields and the global {@code @Fragment} ones. */
        Map<String, PoLocator> locatorsFor(PageKey page) {
            Map<String, PoLocator> out = new LinkedHashMap<>();
            locators.forEach((id, loc) -> {
                if (relevant(byId.get(id), page)) out.put(id, loc);
            });
            return out;
        }

        List<String> declaredIn(List<String> ids, PageKey page) {
            List<String> out = new ArrayList<>();
            for (String id : ids) {
                PageObjectElement f = byId.get(id);
                if (relevant(f, page) && f.declaredIn() != null && !out.contains(f.declaredIn())) {
                    out.add(f.declaredIn());
                }
            }
            return out;
        }

        private static boolean relevant(PageObjectElement f, PageKey page) {
            return f != null && (f.page().equals(page) || PageKey.GLOBAL.equals(f.page()));
        }
    }

    private volatile Indexed index;

    private Indexed index() {
        Indexed i = index;
        if (i == null) {
            List<PageObjectElement> fields = registry.all();
            Map<String, PoLocator> locators = new LinkedHashMap<>();
            Map<String, PageObjectElement> byId = new HashMap<>();
            for (int n = 0; n < fields.size(); n++) {
                if (!fields.get(n).isResolvable()) continue;
                locators.put(Integer.toString(n), fields.get(n).locator());
                byId.put(Integer.toString(n), fields.get(n));
            }
            index = i = new Indexed(locators, byId);
        }
        return i;
    }
}
