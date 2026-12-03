package ru.negorkin.uicoverage.selenide.listener;

import com.codeborne.selenide.WebDriverRunner;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.remote.RemoteWebElement;
import org.openqa.selenium.support.events.WebDriverListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.model.*;
import ru.negorkin.uicoverage.core.normalize.UrlNormalizer;
import ru.negorkin.uicoverage.selenide.dom.DomInventoryScanner;
import ru.negorkin.uicoverage.selenide.engine.SelectorEngine;

import org.openqa.selenium.By;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Intercepts Selenium WebDriver events and feeds them into {@link CoverageInventory}.
 *
 * <p><b>What</b> was touched comes from the browser ({@link DomInventoryScanner#resolveElements}).
 * <b>How</b> it was touched comes from the running Selenide command ({@link SelenideCommandContext})
 * when there is one — so the {@code isDisplayed()} Selenide performs before a click does not turn
 * the click into a verification. Outside Selenide commands (plain Selenium) the WebDriver method
 * decides: click/sendKeys/clear/submit → INTERACTED, getText/getAttribute/is* → VERIFIED.</p>
 */
public class CoverageWebDriverListener implements WebDriverListener {

    private static final Logger LOG = LoggerFactory.getLogger(CoverageWebDriverListener.class);

    private final CoverageInventory   inventory;
    private final UrlNormalizer       urlNormalizer;
    private final DomInventoryScanner domScanner;

    /** URL of the last scanned document, per thread (Selenide keeps one driver per thread). */
    private final ThreadLocal<String> lastUrl = new ThreadLocal<>();

    private volatile boolean scanEveryAction;
    private volatile ru.negorkin.uicoverage.selenide.dom.PageScreenshotTaker screenshots;

    public CoverageWebDriverListener(CoverageInventory inventory,
                                     UrlNormalizer urlNormalizer,
                                     DomInventoryScanner domScanner) {
        this.inventory     = inventory;
        this.urlNormalizer = urlNormalizer;
        this.domScanner    = domScanner;
    }

    // ── navigation ────────────────────────────────────────────────────────────

    @Override
    public void afterGet(WebDriver driver, String url) {
        processNavigation(driver, url);
    }

    @Override
    public void afterTo(WebDriver.Navigation navigation, String url) {
        // Selenide uses navigate().to() — driver is not passed, so resolve it lazily.
        withDriver(driver -> processNavigation(driver, driver.getCurrentUrl()));
    }

    @Override
    public void afterBack(WebDriver.Navigation navigation) {
        withDriver(driver -> processNavigation(driver, driver.getCurrentUrl()));
    }

    @Override
    public void afterRefresh(WebDriver.Navigation navigation) {
        withDriver(driver -> processNavigation(driver, driver.getCurrentUrl()));
    }

    // ── interactions ──────────────────────────────────────────────────────────

    @Override
    public void beforeClick(WebElement element) {
        touch(element, InteractionType.INTERACTED);
    }

    @Override
    public void beforeSendKeys(WebElement element, CharSequence... keysToSend) {
        touch(element, InteractionType.INTERACTED);
    }

    @Override
    public void beforeClear(WebElement element) {
        touch(element, InteractionType.INTERACTED);
    }

    @Override
    public void beforeSubmit(WebElement element) {
        touch(element, InteractionType.INTERACTED);
    }

    // ── verifications ─────────────────────────────────────────────────────────

    @Override
    public void beforeGetText(WebElement element) {
        touch(element, InteractionType.VERIFIED);
    }

    @Override
    public void beforeGetAttribute(WebElement element, String name) {
        touch(element, InteractionType.VERIFIED);
    }

    /** Reads without a dedicated hook in this Selenium version (Selenide reads {@code value} this way). */
    private static final java.util.Set<String> OTHER_READS =
            java.util.Set.of("getDomAttribute", "getDomProperty", "getAriaRole", "getAccessibleName");

    @Override
    public void beforeAnyWebElementCall(WebElement element, java.lang.reflect.Method method, Object[] args) {
        if (OTHER_READS.contains(method.getName())) {
            touch(element, InteractionType.VERIFIED);
        }
    }

    @Override
    public void beforeIsDisplayed(WebElement element) {
        touch(element, InteractionType.VERIFIED);
    }

    @Override
    public void beforeIsEnabled(WebElement element) {
        touch(element, InteractionType.VERIFIED);
    }

    @Override
    public void beforeIsSelected(WebElement element) {
        touch(element, InteractionType.VERIFIED);
    }

    // ── Selenide commands implemented in JavaScript ──────────────────────────

    /*
     * Selenide runs some commands as JavaScript on the raw driver (selectOption, getText of a
     * <select>, setValue with fastSetValue, click(usingJavaScript())): no element-level event
     * reaches this listener. Element lookups do, so we remember the subject of the running
     * command and credit it when the command ends without any element-level event.
     */

    @Override
    public void afterFindElement(WebDriver driver, By locator, WebElement result) {
        recordFound(List.of(result));
    }

    @Override
    public void afterFindElements(WebDriver driver, By locator, List<WebElement> result) {
        recordFound(result);
    }

    @Override
    public void afterFindElement(WebElement element, By locator, WebElement result) {
        recordFound(List.of(result));
    }

    @Override
    public void afterFindElements(WebElement element, By locator, List<WebElement> result) {
        recordFound(result);
    }

    private static void recordFound(List<WebElement> found) {
        SelenideCommandContext.current().ifPresent(c -> c.recordFound(found));
    }

    /** {@link SelenideCommandContext#onCommandEnd} handler. */
    public void commandFinished(SelenideCommandContext.Command command) {
        InteractionType type = command.interaction();
        if (type != null && !command.wasTouched() && !command.lastFound().isEmpty()) {
            withDriver(driver -> {
                for (WebElement el : command.lastFound()) record(driver, el, type);
            });
        }
        if (scanEveryAction && command.intent() == SelenideCommandContext.Intent.INTERACT) {
            withDriver(this::rescanAfterAction);
        }
    }

    /**
     * {@code scan-on: EVERY_ACTION}: after an interaction, scan again if the DOM changed —
     * modals, menus and lazy content become part of the denominator, not only once touched.
     */
    private void rescanAfterAction(WebDriver driver) {
        String known = lastUrl.get();
        if (known == null) return;
        domScanner.rescanIfChanged(driver, pageOf(known)).ifPresent(url -> {
            if (!url.isEmpty() && !withoutFragment(url).equals(withoutFragment(known))) {
                processNavigation(driver, url);   // SPA route change: scan as the new page
            }
        });
    }

    /** Enable {@code scan-on: EVERY_ACTION}. */
    public void setScanEveryAction(boolean scanEveryAction) {
        this.scanEveryAction = scanEveryAction;
        domScanner.setTrackChanges(scanEveryAction);
    }

    // ── core ──────────────────────────────────────────────────────────────────

    /** @param webDriverLevel classification used outside Selenide commands */
    private void touch(WebElement element, InteractionType webDriverLevel) {
        Optional<SelenideCommandContext.Command> command = SelenideCommandContext.current();
        InteractionType type = webDriverLevel;
        if (command.isPresent()) {
            type = command.get().interaction();
            if (type == null) return;                                   // NEUTRAL command
            if (!command.get().firstTouch(elementId(element))) return;  // already counted in this command
        }
        InteractionType finalType = type;
        withDriver(driver -> record(driver, element, finalType));
    }

    /**
     * Resolve and mark an element. One browser round-trip in the common case: the page comes from the
     * URL remembered at the last scan, and the resolution reports the live URL — if the document moved
     * on (SPA routing, redirect) the new page is scanned and the element resolved again.
     */
    private void record(WebDriver driver, WebElement element, InteractionType type) {
        String known = lastUrl.get();
        if (known == null) {                       // first touch on this thread without a navigation event
            known = documentUrl(driver);
            processNavigation(driver, known);
        }
        DomInventoryScanner.Resolved r = domScanner.resolve(driver, pageOf(known), element);
        if (r.url() != null && !withoutFragment(r.url()).equals(withoutFragment(known))) {
            processNavigation(driver, r.url());
            r = domScanner.resolve(driver, pageOf(r.url()), element);
        }
        for (ElementKey key : r.keys()) {
            inventory.markTouched(key, type);
            DomInventoryScanner.Resolved res = r;
            inventory.get(key).ifPresent(e -> {
                e.recordStates(res.states(), type);
                e.refineDisplayName(res.displayName());   // ghosts first seen on touch: text, not the selector
            });
        }
        if (r.declared()) {
            String node = elementId(element);   // $$: count distinct items touched
            for (ElementKey key : r.keys()) {
                inventory.get(key).filter(e -> e.isCollection()).ifPresent(e -> e.recordTouchedNode(node));
            }
        } else {
            suggestSelectors(driver, element, r.keys());
        }
    }

    /**
     * An undeclared (GHOST) element gets verified CSS/XPath once, so the report can say what to add
     * to the PageObject. One extra round-trip per new ghost, not per touch.
     */
    private void suggestSelectors(WebDriver driver, WebElement element, java.util.List<ElementKey> keys) {
        for (ElementKey key : keys) {
            var entry = inventory.get(key);
            if (entry.isEmpty() || entry.get().hasSuggestion()) continue;
            try {
                var s = domScanner.engine().suggest(driver, element);
                if (s != null) {
                    entry.get().setSuggestion(s.css() == null ? null : s.css().value(),
                            s.xpath() == null ? null : s.xpath().value());
                }
            } catch (Exception e) {
                LOG.debug("[UiCoverage] No selector suggestion for {}: {}", key, e.toString());
            }
        }
    }

    private void processNavigation(WebDriver driver, String url) {
        PageKey page = pageOf(url);
        inventory.markPageVisited(page);
        // first visit of a page: element boxes + screenshot for the visual report
        boolean shoot = screenshots != null && !PageKey.UNKNOWN.equals(page) && !inventory.hasScreenshot(page);
        domScanner.scan(driver, page, shoot);
        if (shoot) {
            screenshots.take(driver, page, domScanner.engine()).ifPresent(s -> inventory.setScreenshot(page, s));
        }
        lastUrl.set(url);
    }

    /** Enable page screenshots for the visual report (null disables). */
    public void setScreenshots(ru.negorkin.uicoverage.selenide.dom.PageScreenshotTaker taker) {
        this.screenshots = taker;
    }

    // ── frames ────────────────────────────────────────────────────────────────

    /** switchTo().frame(...) / parentFrame() / defaultContent(): scan the document the driver is now in. */
    @Override
    public void afterAnyTargetLocatorCall(WebDriver.TargetLocator targetLocator, java.lang.reflect.Method method,
                                          Object[] args, Object result) {
        String name = method.getName();
        if (!name.equals("frame") && !name.equals("parentFrame") && !name.equals("defaultContent")) return;
        withDriver(driver -> {
            String url = documentUrl(driver);
            String known = lastUrl.get();
            if (known == null || !withoutFragment(url).equals(withoutFragment(known))) processNavigation(driver, url);
        });
    }

    /**
     * Page of a document URL. A frame without its own URL comes as {@code parentUrl::frameSelector}
     * and becomes {@code /parent/template::frameSelector} — e.g. {@code /checkout::#card-frame}.
     */
    PageKey pageOf(String url) {
        int sep = url == null ? -1 : url.indexOf("::");
        if (sep < 0) return urlNormalizer.normalizeLiveUrl(url);
        String parent = url.substring(0, sep);
        String parentTemplate = parent.startsWith("about:") ? PageKey.UNKNOWN.getTemplate()
                : urlNormalizer.normalizeLiveUrl(parent).getTemplate();
        return new PageKey(parentTemplate + "::" + url.substring(sep + 2));
    }

    /** URL of the document the driver is in (frame-aware); falls back to the top-level URL. */
    private String documentUrl(WebDriver driver) {
        try {
            String url = domScanner.engine().documentUrl(driver);
            if (url != null && !url.isBlank()) return url;
        } catch (Exception e) {
            LOG.debug("[UiCoverage] documentUrl failed: {}", e.toString());
        }
        return driver.getCurrentUrl();
    }

    /**
     * Drop the URL fragment — of the document part only: in {@code url::#frame-id} the selector stays.
     * A route-like fragment ({@code #/customers}) is the route under hash routing, so it stays too.
     */
    static String withoutFragment(String url) {
        int sep = url.indexOf("::");
        String head = sep < 0 ? url : url.substring(0, sep);
        String tail = sep < 0 ? "" : url.substring(sep);
        int hash = head.indexOf('#');
        if (hash < 0) return head + tail;
        String fragment = head.substring(hash + 1);
        String route = fragment.startsWith("!/") ? fragment.substring(1) : fragment;
        // a route-like fragment stays whole: its path and query are the route, as for a plain path
        return (route.startsWith("/") ? head : head.substring(0, hash)) + tail;
    }

    private static String elementId(WebElement element) {
        WebElement raw = SelectorEngine.unwrap(element);
        return raw instanceof RemoteWebElement remote ? remote.getId() : null;
    }

    /** Run an action with the current Selenide WebDriver; silently skip if unavailable. */
    private void withDriver(Consumer<WebDriver> action) {
        try {
            WebDriver driver = WebDriverRunner.getWebDriver();
            action.accept(driver);
        } catch (Exception e) {
            LOG.debug("[UiCoverage] WebDriver not available: {}", e.getMessage());
        }
    }
}
