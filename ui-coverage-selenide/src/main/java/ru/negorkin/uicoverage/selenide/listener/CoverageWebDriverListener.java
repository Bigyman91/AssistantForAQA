package ru.negorkin.uicoverage.selenide.listener;

import com.codeborne.selenide.WebDriverRunner;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.events.WebDriverListener;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.model.*;
import ru.negorkin.uicoverage.core.normalize.UrlNormalizer;
import ru.negorkin.uicoverage.selenide.dom.DomInventoryScanner;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Intercepts Selenium WebDriver events and feeds them into {@link CoverageInventory}.
 *
 * <p>Registered via {@code WebDriverRunner.addListener(listener)} in
 * {@link ru.negorkin.uicoverage.selenide.testng.TestNGCoverageListener#onStart}.</p>
 *
 * <p>WebElement-level methods receive only the element (not the driver).
 * The driver is retrieved from {@link WebDriverRunner#getWebDriver()} when needed.</p>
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

    // ── interactions (WebElement-only signatures) ─────────────────────────────

    @Override
    public void beforeClick(WebElement element) {
        withDriver(driver -> {
            checkUrlChange(driver);
            PageKey  page = currentPage(driver);
            ElementKey key = domScanner.resolveElement(driver, page, element);
            inventory.markTouched(key, InteractionType.INTERACTED);
        });
    }

    @Override
    public void beforeSendKeys(WebElement element, CharSequence... keysToSend) {
        withDriver(driver -> {
            PageKey    page = currentPage(driver);
            ElementKey key  = domScanner.resolveElement(driver, page, element);
            inventory.markTouched(key, InteractionType.INTERACTED);
        });
    }

    @Override
    public void beforeClear(WebElement element) {
        withDriver(driver -> {
            PageKey    page = currentPage(driver);
            ElementKey key  = domScanner.resolveElement(driver, page, element);
            inventory.markTouched(key, InteractionType.INTERACTED);
        });
    }

    @Override
    public void beforeSubmit(WebElement element) {
        withDriver(driver -> {
            PageKey    page = currentPage(driver);
            ElementKey key  = domScanner.resolveElement(driver, page, element);
            inventory.markTouched(key, InteractionType.INTERACTED);
        });
    }

    // ── verifications ─────────────────────────────────────────────────────────

    @Override
    public void beforeGetText(WebElement element) {
        withDriver(driver -> {
            PageKey    page = currentPage(driver);
            ElementKey key  = domScanner.resolveElement(driver, page, element);
            inventory.markTouched(key, InteractionType.VERIFIED);
        });
    }

    @Override
    public void beforeGetAttribute(WebElement element, String name) {
        withDriver(driver -> {
            PageKey    page = currentPage(driver);
            ElementKey key  = domScanner.resolveElement(driver, page, element);
            inventory.markTouched(key, InteractionType.VERIFIED);
        });
    }

    @Override
    public void beforeIsDisplayed(WebElement element) {
        withDriver(driver -> {
            PageKey    page = currentPage(driver);
            ElementKey key  = domScanner.resolveElement(driver, page, element);
            inventory.markTouched(key, InteractionType.VERIFIED);
        });
    }

    @Override
    public void beforeIsEnabled(WebElement element) {
        withDriver(driver -> {
            PageKey    page = currentPage(driver);
            ElementKey key  = domScanner.resolveElement(driver, page, element);
            inventory.markTouched(key, InteractionType.VERIFIED);
        });
    }

    @Override
    public void beforeIsSelected(WebElement element) {
        withDriver(driver -> {
            PageKey    page = currentPage(driver);
            ElementKey key  = domScanner.resolveElement(driver, page, element);
            inventory.markTouched(key, InteractionType.VERIFIED);
        });
    }

    // ── helpers ───────────────────────────────────────────────────────────────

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
        } catch (Exception ignored) {}
    }

    private PageKey currentPage(WebDriver driver) {
        try {
            return urlNormalizer.normalizeLiveUrl(driver.getCurrentUrl());
        } catch (Exception e) {
            return PageKey.UNKNOWN;
        }
    }

    /** Run an action with the current Selenide WebDriver; silently skip if unavailable. */
    private void withDriver(java.util.function.Consumer<WebDriver> action) {
        try {
            WebDriver driver = WebDriverRunner.getWebDriver();
            action.accept(driver);
        } catch (Exception e) {
            LOG.debug("[UiCoverage] WebDriver not available: " + e.getMessage());
        }
    }}
