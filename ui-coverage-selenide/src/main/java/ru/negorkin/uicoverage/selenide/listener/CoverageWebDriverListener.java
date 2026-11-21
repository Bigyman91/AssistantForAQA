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

    private volatile String lastUrl = "";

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
        touch(element, InteractionType.INTERACTED, true);
    }

    @Override
    public void beforeSendKeys(WebElement element, CharSequence... keysToSend) {
        touch(element, InteractionType.INTERACTED, false);
    }

    @Override
    public void beforeClear(WebElement element) {
        touch(element, InteractionType.INTERACTED, false);
    }

    @Override
    public void beforeSubmit(WebElement element) {
        touch(element, InteractionType.INTERACTED, false);
    }

    // ── verifications ─────────────────────────────────────────────────────────

    @Override
    public void beforeGetText(WebElement element) {
        touch(element, InteractionType.VERIFIED, false);
    }

    @Override
    public void beforeGetAttribute(WebElement element, String name) {
        touch(element, InteractionType.VERIFIED, false);
    }

    /** Reads without a dedicated hook in this Selenium version (Selenide reads {@code value} this way). */
    private static final java.util.Set<String> OTHER_READS =
            java.util.Set.of("getDomAttribute", "getDomProperty", "getAriaRole", "getAccessibleName");

    @Override
    public void beforeAnyWebElementCall(WebElement element, java.lang.reflect.Method method, Object[] args) {
        if (OTHER_READS.contains(method.getName())) {
            touch(element, InteractionType.VERIFIED, false);
        }
    }

    @Override
    public void beforeIsDisplayed(WebElement element) {
        touch(element, InteractionType.VERIFIED, false);
    }

    @Override
    public void beforeIsEnabled(WebElement element) {
        touch(element, InteractionType.VERIFIED, false);
    }

    @Override
    public void beforeIsSelected(WebElement element) {
        touch(element, InteractionType.VERIFIED, false);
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
        if (type == null || command.wasTouched() || command.lastFound().isEmpty()) return;
        withDriver(driver -> {
            PageKey page = currentPage(driver);
            for (WebElement el : command.lastFound()) {
                for (ElementKey key : domScanner.resolveElements(driver, page, el)) {
                    inventory.markTouched(key, type);
                }
            }
        });
    }

    // ── core ──────────────────────────────────────────────────────────────────

    /**
     * @param webDriverLevel classification used outside Selenide commands
     * @param mayNavigate    re-scan first if the URL changed since the last scan (SPA routing)
     */
    private void touch(WebElement element, InteractionType webDriverLevel, boolean mayNavigate) {
        Optional<SelenideCommandContext.Command> command = SelenideCommandContext.current();
        InteractionType type = webDriverLevel;
        if (command.isPresent()) {
            type = command.get().interaction();
            if (type == null) return;                                   // NEUTRAL command
            if (!command.get().firstTouch(elementId(element))) return;  // already counted in this command
        }
        InteractionType finalType = type;
        withDriver(driver -> {
            if (mayNavigate) checkUrlChange(driver);
            PageKey page = currentPage(driver);
            for (ElementKey key : domScanner.resolveElements(driver, page, element)) {
                inventory.markTouched(key, finalType);
            }
        });
    }

    private void processNavigation(WebDriver driver, String url) {
        PageKey page = urlNormalizer.normalizeLiveUrl(url);
        inventory.markPageVisited(page);
        domScanner.scan(driver, page);
        lastUrl = url;
    }

    private void checkUrlChange(WebDriver driver) {
        try {
            String current = driver.getCurrentUrl();
            if (current != null && !current.equals(lastUrl)) {
                processNavigation(driver, current);
            }
        } catch (Exception ignored) {
            // best effort
        }
    }

    private PageKey currentPage(WebDriver driver) {
        try {
            return urlNormalizer.normalizeLiveUrl(driver.getCurrentUrl());
        } catch (Exception e) {
            return PageKey.UNKNOWN;
        }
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
