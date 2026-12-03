package ru.negorkin.uicoverage.selenide.dom;

import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.inventory.PageObjectRegistry;
import ru.negorkin.uicoverage.core.model.*;
import ru.negorkin.uicoverage.core.normalize.ElementKeyResolver;
import ru.negorkin.uicoverage.selenide.engine.ElementInfo;
import ru.negorkin.uicoverage.selenide.engine.LocatorMatch;
import ru.negorkin.uicoverage.selenide.engine.ScanOptions;
import ru.negorkin.uicoverage.selenide.engine.ScanResult;
import ru.negorkin.uicoverage.selenide.engine.SelectorEngine;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Connects live pages to the inventory via {@link SelectorEngine}.
 *
 * <p>PageObject fields are located <b>in the browser</b> with their own locators
 * ({@link PageObjectRegistry}), so any selector kind matches — classes, attributes, XPath,
 * {@code byText}, chains — not only {@code #id} / {@code data-testid}:</p>
 * <ul>
 *   <li>DOM scan: a rendered PageObject field gets {@link Origin#DOM_SCAN} on its own entry;
 *       interactive elements not covered by any PageObject locator become DOM-only entries.</li>
 *   <li>Interaction: the touched element is attributed to every PageObject field pointing to it;
 *       only if none does, it is keyed by its attributes (→ GHOST).</li>
 * </ul>
 */
public class DomInventoryScanner {

    private static final Logger LOG = LoggerFactory.getLogger(DomInventoryScanner.class);

    static final String DEFAULT_ELEMENT_SELECTOR =
            "button,a[href],input,select,textarea,[role=button],[data-testid]";

    private final CoverageInventory  inventory;
    private final ElementKeyResolver resolver;
    private final SelectorEngine     engine;
    private final PageObjectRegistry registry;
    private final ScanOptions        options;
    private final Set<String>        reportedInvalid = ConcurrentHashMap.newKeySet();
    private volatile boolean         trackChanges;

    public DomInventoryScanner(CoverageInventory inventory,
                               ElementKeyResolver resolver,
                               String elementSelector,
                               List<String> ignoreSelectors) {
        this(inventory, resolver, elementSelector, ignoreSelectors, new SelectorEngine(), new PageObjectRegistry());
    }

    public DomInventoryScanner(CoverageInventory inventory,
                               ElementKeyResolver resolver,
                               String elementSelector,
                               List<String> ignoreSelectors,
                               SelectorEngine engine,
                               PageObjectRegistry registry) {
        this.inventory = inventory;
        this.resolver  = resolver;
        this.engine    = engine;
        this.registry  = registry != null ? registry : new PageObjectRegistry();
        this.options   = ScanOptions.coverage(
                elementSelector != null && !elementSelector.isBlank() ? elementSelector : DEFAULT_ELEMENT_SELECTOR,
                ignoreSelectors);
    }

    public SelectorEngine engine() {
        return engine;
    }

    /**
     * Scan the current page: mark rendered PageObject fields, collect undeclared interactive elements.
     * Called from {@link ru.negorkin.uicoverage.selenide.listener.CoverageWebDriverListener} after navigation.
     */
    public void scan(WebDriver driver, PageKey pageKey) {
        scan(driver, pageKey, false);
    }

    /** @param withRects also record element boxes (for the page screenshot of the visual report) */
    public void scan(WebDriver driver, PageKey pageKey, boolean withRects) {
        if (!(driver instanceof JavascriptExecutor)) return;
        try {
            Indexed po = index(pageKey);
            merge(pageKey, po, engine.scan(driver, options.withLocators(po.locators())
                    .withTrackChanges(trackChanges).withRects(withRects)));
        } catch (Exception e) {
            LOG.warn("[UiCoverage] DOM inventory scan failed for {}: {}", pageKey, e.getMessage());
        }
    }

    /**
     * Re-scan only if the DOM changed since the last scan (modals, lazy content, SPA re-renders) —
     * {@code scan-on: EVERY_ACTION}.
     *
     * @return the document URL if a scan happened (lets the caller notice an SPA route change), else empty
     */
    public Optional<String> rescanIfChanged(WebDriver driver, PageKey pageKey) {
        if (!(driver instanceof JavascriptExecutor)) return Optional.empty();
        try {
            Indexed po = index(pageKey);
            Optional<ScanResult> result = engine.scanIfChanged(driver, options.withLocators(po.locators()));
            result.ifPresent(r -> merge(pageKey, po, r));
            return result.map(r -> r.url() == null ? "" : r.url());
        } catch (Exception e) {
            LOG.debug("[UiCoverage] Re-scan failed for {}: {}", pageKey, e.toString());
            return Optional.empty();
        }
    }

    /** Make {@link #scan} watch DOM changes so {@link #rescanIfChanged} can skip unchanged pages. */
    public void setTrackChanges(boolean trackChanges) {
        this.trackChanges = trackChanges;
    }

    private void merge(PageKey pageKey, Indexed po, ScanResult result) {
        // duplicates: several single-element PageObject fields locate the same node
        for (List<String> group : result.shared()) {
            List<String> fields = group.stream().map(po.byId()::get).filter(Objects::nonNull)
                    .filter(f -> !f.locator().isCollection() && f.declaredIn() != null)
                    .map(PageObjectElement::declaredIn).distinct().sorted().toList();
            if (fields.size() > 1) inventory.recordDuplicate(pageKey, fields);
        }
        result.locators().forEach((id, match) -> {
            PageObjectElement field = po.byId().get(id);
            if (field == null) return;
            if (match.isInvalid()) {
                warnInvalid(field);
            } else if (match.isRendered()) {
                inventory.merge(DiscoveredElement.builder(field.page(), field.key().getSelector(), Origin.DOM_SCAN)
                        .displayName(field.displayName())
                        .build(), Origin.DOM_SCAN);
            }
            inventory.get(field.key()).ifPresent(e -> {
                if (match.rect() != null) e.setRect(rect(match.rect()));
                if (field.locator().isCollection()) e.updateCollectionSize(match.count());
            });
        });

        for (ElementInfo info : result.elements()) {
            if (!info.locatorIds().isEmpty()) continue;   // represented by its PageObject entry
            Map<String, String> attrs = info.attributes();
            ElementKey key = resolver.fromAttributes(pageKey, attrs);
            String displayName = displayName(attrs);
            inventory.merge(DiscoveredElement.builder(pageKey, key.getSelector(), Origin.DOM_SCAN)
                    .displayName(displayName != null ? displayName : key.getSelector().getValue())
                    .build(), Origin.DOM_SCAN);
            if (info.rect() != null && info.rect().width() > 0) {
                inventory.get(key).ifPresent(e -> e.setRect(rect(info.rect())));
            }
        }
    }

    private static Rect rect(ElementInfo.Rect r) {
        return new Rect(r.x(), r.y(), r.width(), r.height());
    }

    /**
     * Inventory keys for an element a test is interacting with: every PageObject field that
     * locates it, or — if none — a single attribute-based key (a GHOST candidate).
     *
     * <p>Empty when the element cannot be described (stale after a reload, no JS): nothing is
     * recorded rather than an invented key. Selenide retries the command on a fresh element,
     * and that attempt is recorded.</p>
     */
    public List<ElementKey> resolveElements(WebDriver driver, PageKey pageKey, WebElement element) {
        return resolve(driver, pageKey, element).keys();
    }

    /**
     * Keys for an element plus the document URL at that moment, in one browser round-trip.
     *
     * @param keys see {@link #resolveElements}
     * @param url  {@code location.href}, or null if the element could not be resolved
     */
    public record Resolved(List<ElementKey> keys, String url, boolean declared, List<String> states,
                           String displayName) {
        static final Resolved NONE = new Resolved(List.of(), null, false, List.of(), null);
    }

    /** Like {@link #resolveElements}, also returning the current URL (lets callers detect SPA navigation). */
    public Resolved resolve(WebDriver driver, PageKey pageKey, WebElement element) {
        if (!(driver instanceof JavascriptExecutor)) {
            return Resolved.NONE;
        }
        try {
            Indexed po = index(pageKey);
            SelectorEngine.Resolution r = engine.resolve(driver, element, po.locators());
            if (!r.locatorIds().isEmpty()) {
                LinkedHashSet<ElementKey> keys = new LinkedHashSet<>();
                for (String id : r.locatorIds()) {
                    PageObjectElement field = po.byId().get(id);
                    if (field != null) keys.add(field.key());
                }
                return new Resolved(List.copyOf(keys), r.url(), true, r.states(), null);
            }
            if (r.element() != null) {
                Map<String, String> a = r.element().attributes();
                return new Resolved(List.of(resolver.fromAttributes(pageKey, a)), r.url(), false, r.states(),
                        displayName(a));
            }
            LOG.debug("[UiCoverage] resolveElements: engine returned no description");
        } catch (Exception e) {
            // typically StaleElementReferenceException during a page reload
            LOG.debug("[UiCoverage] Could not resolve element via JS: {}", e.toString());
        }
        return Resolved.NONE;
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    /** PageObject fields relevant to a page, with string ids for the browser round-trip. */
    private record Indexed(Map<String, PoLocator> locators, Map<String, PageObjectElement> byId) {}

    private Indexed index(PageKey page) {
        List<PageObjectElement> fields = registry.forPage(page);
        Map<String, PoLocator> locators = new LinkedHashMap<>();
        Map<String, PageObjectElement> byId = new HashMap<>();
        for (int i = 0; i < fields.size(); i++) {
            String id = Integer.toString(i);
            locators.put(id, fields.get(i).locator());
            byId.put(id, fields.get(i));
        }
        return new Indexed(locators, byId);
    }

    private void warnInvalid(PageObjectElement field) {
        if (reportedInvalid.add(field.declaredIn() + "|" + field.locator())) {
            LOG.warn("[UiCoverage] Locator of {} is invalid in the browser: {}", field.declaredIn(), field.locator());
        }
    }

    /** Human-readable name of an undeclared element — a framework-generated id names nothing. */
    static String displayName(Map<String, String> a) {
        String id = a.get("id");
        return firstNonBlank(ElementKeyResolver.isGeneratedId(id) ? null : id, a.get("ariaLabel"), a.get("text"),
                a.get("placeholder"), a.get("name"), a.get("testid"), a.get("tag"));
    }

    private static String firstNonBlank(String... vals) {
        for (String v : vals) if (v != null && !v.isBlank()) return v;
        return null;
    }
}
