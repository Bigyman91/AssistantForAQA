package ru.negorkin.uicoverage.inspector;

import com.codeborne.selenide.WebDriverRunner;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.events.WebDriverListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Consumer;

/**
 * Passive inspection during a normal test run: a full capture after every navigation,
 * and collection of newly appeared elements (modals, menus) around user actions.
 * Never fails a test — errors are logged at debug level.
 */
public class InspectorWebDriverListener implements WebDriverListener {

    private static final Logger LOG = LoggerFactory.getLogger(InspectorWebDriverListener.class);

    private final UiInspector inspector;

    public InspectorWebDriverListener(UiInspector inspector) {
        this.inspector = inspector;
    }

    // Before leaving the document: what appeared since the last command (an SPA route the test only asserted
    // on, never clicked in) would be lost with the old document's observer queue.
    @Override
    public void beforeGet(WebDriver driver, String url) {
        safely(inspector::drain, driver);
    }

    @Override
    public void beforeTo(WebDriver.Navigation navigation, String url) {
        withDriver(inspector::drain);
    }

    @Override
    public void beforeBack(WebDriver.Navigation navigation) {
        withDriver(inspector::drain);
    }

    @Override
    public void beforeRefresh(WebDriver.Navigation navigation) {
        withDriver(inspector::drain);
    }

    @Override
    public void beforeQuit(WebDriver driver) {
        safely(inspector::drain, driver);
    }

    @Override
    public void afterGet(WebDriver driver, String url) {
        safely(inspector::capture, driver);
    }

    @Override
    public void afterTo(WebDriver.Navigation navigation, String url) {
        withDriver(inspector::capture);
    }

    @Override
    public void afterBack(WebDriver.Navigation navigation) {
        withDriver(inspector::capture);
    }

    @Override
    public void afterRefresh(WebDriver.Navigation navigation) {
        withDriver(inspector::capture);
    }

    /** Before an action: collect what appeared since the previous one (e.g. the modal being clicked). */
    @Override
    public void beforeClick(WebElement element) {
        withDriver(inspector::drain);
    }

    /** After a click: what it opened (MutationObserver callbacks have run by the next command). */
    @Override
    public void afterClick(WebElement element) {
        withDriver(inspector::drain);
    }

    @Override
    public void beforeSendKeys(WebElement element, CharSequence... keysToSend) {
        withDriver(inspector::drain);
    }

    private void withDriver(Consumer<WebDriver> action) {
        try {
            safely(action, WebDriverRunner.getWebDriver());
        } catch (Exception e) {
            LOG.debug("[UiCoverage] inspector: no driver: {}", e.getMessage());
        }
    }

    private static void safely(Consumer<WebDriver> action, WebDriver driver) {
        try {
            action.accept(driver);
        } catch (Exception e) {
            LOG.debug("[UiCoverage] inspector capture failed: {}", e.toString());
        }
    }
}
