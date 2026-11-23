package ru.negorkin.uicoverage.selenide.engine;

import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.WrapsElement;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import ru.negorkin.uicoverage.core.model.PoLocator;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Java facade over {@code uicov/selector-engine.js}.
 *
 * <p>The engine is installed into the page lazily: every call first checks
 * {@code window.__uicov.version}; on a fresh document (after navigation) or a stale copy
 * the script is injected and the call is retried once. So callers never install it explicitly.</p>
 *
 * <p>Thread-safe and stateless apart from the loaded script; one instance can serve all drivers.</p>
 */
public class SelectorEngine {

    private static final String RESOURCE = "/uicov/selector-engine.js";
    private static final String MISSING  = "__UICOV_MISSING__";

    private final String source;
    private final String version;

    public SelectorEngine() {
        String raw = loadResource();
        this.version = Integer.toHexString(raw.hashCode());
        this.source  = raw.replace("__UICOV_VERSION__", version);
    }

    public String version() {
        return version;
    }

    // ── API ───────────────────────────────────────────────────────────────────

    /** Scan the current document. */
    public ScanResult scan(WebDriver driver, ScanOptions options) {
        return ScanResult.from(call(driver, "scan(arguments[0])", options.toJs()));
    }

    /**
     * Scan only if the DOM changed since the last scan with {@link ScanOptions#trackChanges()} on this
     * document (one cheap round-trip when nothing changed).
     */
    public java.util.Optional<ScanResult> scanIfChanged(WebDriver driver, ScanOptions options) {
        Object raw = call(driver, "scanIfChanged(arguments[0])", options.withTrackChanges(true).toJs());
        return raw == null ? java.util.Optional.empty() : java.util.Optional.of(ScanResult.from(raw));
    }

    /** Document and viewport size, scroll position (CSS pixels). */
    public record PageSize(int width, int height, int viewportWidth, int viewportHeight, int scrollX, int scrollY,
                           boolean inFrame) {}

    public PageSize pageSize(WebDriver driver) {
        Object raw = call(driver, "pageSize()");
        if (!(raw instanceof Map<?, ?> m)) return new PageSize(0, 0, 0, 0, 0, 0, false);
        return new PageSize(JsValues.integer(m.get("width")), JsValues.integer(m.get("height")),
                JsValues.integer(m.get("viewportWidth")), JsValues.integer(m.get("viewportHeight")),
                JsValues.integer(m.get("scrollX")), JsValues.integer(m.get("scrollY")),
                JsValues.bool(m.get("inFrame")));
    }

    /**
     * URL identifying the current document (the frame the driver is switched to): its own URL, or
     * {@code parentUrl::frameSelector} for frames without one (srcdoc, about:blank).
     */
    public String documentUrl(WebDriver driver) {
        return JsValues.str(call(driver, "docUrl()"));
    }

    /** Describe a single element (attributes, visibility, container). */
    public ElementInfo describe(WebDriver driver, WebElement element) {
        return ElementInfo.from(call(driver, "describe(arguments[0])", unwrap(element)));
    }

    /** Best verified CSS and XPath for an element. */
    public SelectorSuggestion suggest(WebDriver driver, WebElement element) {
        return SelectorSuggestion.from(call(driver, "suggest(arguments[0])", unwrap(element)));
    }

    /** Number of elements matching a CSS or XPath selector; -1 if the selector is invalid. */
    public int count(WebDriver driver, String selector) {
        return JsValues.integer(call(driver, "count(arguments[0])", selector));
    }

    /** True if the selector matches exactly one element and it is {@code element}. */
    public boolean pointsTo(WebDriver driver, String selector, WebElement element) {
        return JsValues.bool(call(driver, "pointsTo(arguments[0], arguments[1])", selector, unwrap(element)));
    }

    /**
     * Describe {@code element} and report which of the given PageObject locators point to it,
     * in a single browser round-trip.
     */
    public Resolution resolve(WebDriver driver, WebElement element, Map<String, PoLocator> locators) {
        Object raw = call(driver, "resolve(arguments[0], arguments[1])",
                unwrap(element), JsValues.locators(locators));
        if (!(raw instanceof Map<?, ?> m)) return new Resolution(null, List.of(), null, List.of());
        Object url = m.get("url");
        return new Resolution(ElementInfo.from(m.get("element")), JsValues.strings(m.get("locators")),
                url == null ? null : url.toString(), JsValues.strings(m.get("states")));
    }

    /** Evaluate PageObject locators on the current page. */
    public Map<String, LocatorMatch> matchLocators(WebDriver driver, Map<String, PoLocator> locators) {
        return ScanResult.locatorMatches(call(driver, "matchLocators(arguments[0])", JsValues.locators(locators)));
    }

    /**
     * Start recording interactive elements added to the current document (idempotent per document;
     * a new document after navigation needs a new call). Uses {@code elementSelector} and
     * {@code ignoreSelectors} from {@code options}.
     */
    public void observe(WebDriver driver, ScanOptions options) {
        call(driver, "observe(arguments[0])", options.toJs());
    }

    /** Elements (with selectors) that appeared since the last drain; empty if not observing. */
    public List<ElementInfo> drainObserved(WebDriver driver) {
        return JsValues.list(call(driver, "drainObserved()")).stream()
                .map(ElementInfo::from).filter(Objects::nonNull).toList();
    }

    /**
     * Result of {@link #resolve}.
     *
     * @param element    description of the element (or of its {@code <select>} for an option)
     * @param locatorIds ids of the locators pointing to it; empty → not declared in any PageObject
     * @param url        {@code location.href} at resolution time
     * @param states     state of the element at that moment (enabled/disabled, checked, empty/filled...)
     */
    public record Resolution(ElementInfo element, List<String> locatorIds, String url, List<String> states) {}

    // ── plumbing ──────────────────────────────────────────────────────────────

    private Object call(WebDriver driver, String invocation, Object... args) {
        JavascriptExecutor js = executor(driver);
        String script = "var u = window.__uicov;"
                + " if (!u || u.version !== '" + version + "') return '" + MISSING + "';"
                + " return u." + invocation + ";";
        Object result = js.executeScript(script, args);
        if (MISSING.equals(result)) {
            // install and call in one round-trip (first call on every new document)
            result = js.executeScript(source + "\n" + script, args);
            if (MISSING.equals(result)) {
                throw new IllegalStateException("selector-engine.js could not be installed (CSP or non-HTML document?)");
            }
        }
        return result;
    }

    private static JavascriptExecutor executor(WebDriver driver) {
        Objects.requireNonNull(driver, "driver");
        if (driver instanceof JavascriptExecutor js) return js;
        throw new IllegalArgumentException("WebDriver does not support JavaScript: " + driver.getClass());
    }

    /** Unwrap Selenide / EventFiring proxies down to the remote element the driver understands. */
    public static WebElement unwrap(WebElement element) {
        WebElement current = element;
        for (int i = 0; i < 5 && current instanceof WrapsElement wrapper; i++) {
            WebElement inner = wrapper.getWrappedElement();
            if (inner == null || inner == current) break;
            current = inner;
        }
        return current;
    }

    private static String loadResource() {
        try (InputStream is = SelectorEngine.class.getResourceAsStream(RESOURCE)) {
            if (is == null) throw new IllegalStateException(RESOURCE + " not found on classpath");
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load " + RESOURCE, e);
        }
    }

    /** Convenience for callers holding element lists. */
    public List<SelectorSuggestion> suggestAll(WebDriver driver, List<WebElement> elements) {
        return elements.stream().map(e -> suggest(driver, e)).toList();
    }
}
