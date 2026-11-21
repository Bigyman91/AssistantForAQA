package ru.negorkin.uicoverage.selenide.testng;

import com.codeborne.selenide.WebDriverRunner;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.support.events.EventFiringDecorator;
import org.testng.*;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.inventory.CoverageRecorder;
import ru.negorkin.uicoverage.core.report.*;
import org.openqa.selenium.support.events.WebDriverListener;
import ru.negorkin.uicoverage.selenide.lifecycle.RunFinishedListener;
import ru.negorkin.uicoverage.selenide.listener.CoverageWebDriverListener;
import ru.negorkin.uicoverage.selenide.listener.SelenideCommandContext;
import ru.negorkin.uicoverage.selenide.listener.SelenideCoverageListener;

import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * TestNG listener that wires coverage tracking into the Selenide run.
 *
 * <p>The Spring context may not exist when {@link #onStart} is called
 * (TestNG's suite start fires before {@code @BeforeClass}). To handle that,
 * registration is <b>lazy</b>: {@link #ensureRegistered()} runs at test start
 * and retries on each test until the Spring beans are available.</p>
 */
public class TestNGCoverageListener implements ISuiteListener, ITestListener {

    private static final Logger LOG = LoggerFactory.getLogger(TestNGCoverageListener.class);

    private static final AtomicBoolean registered = new AtomicBoolean(false);

    // ── ISuiteListener ────────────────────────────────────────────────────────

    @Override
    public void onStart(ISuite suite) {
        // Spring context is typically not yet created here — registration happens lazily.
        SelenideCoverageListener.register();
        ensureRegistered();
    }

    @Override
    public void onFinish(ISuite suite) {
        LOG.info("[UiCoverage] onFinish: suite=" + suite.getName());
        try {
            CoverageInventory        inventory  = bean(CoverageInventory.class);
            CoverageCalculator       calculator = bean(CoverageCalculator.class);
            JsonReportWriter         json       = bean(JsonReportWriter.class);
            HtmlReportWriter         html       = bean(HtmlReportWriter.class);
            CoverageThresholdChecker checker    = bean(CoverageThresholdChecker.class);

            if (inventory == null || calculator == null) {
                LOG.warn("[UiCoverage] Core beans not available — skipping report.");
                return;
            }

            CoverageReport report = calculator.calculate(inventory);

            if (json != null) {
                LOG.info("[UiCoverage] JSON report: " + json.write(report).toAbsolutePath());
            }
            if (html != null) {
                LOG.info("[UiCoverage] HTML report: " + html.write(report).toAbsolutePath());
            }

            CoverageReport.Summary s = report.getSummary();
            LOG.info(String.format(
                    "[UiCoverage] Pages: %.1f%% | Interaction: %.1f%% | Verification: %.1f%%"
                            + " | Untouched PO: %d | Ghosts: %d",
                    s.getPagesCoveragePercent(), s.getInteractionPercent(),
                    s.getVerificationPercent(), s.getUntouchedDeclared(), s.getGhostObserved()));

            if (checker != null) {
                LOG.info("[UiCoverage] " + checker.check(report));
            }
        } catch (CoverageThresholdException e) {
            throw e;  // fail the build
        } catch (Exception e) {
            LOG.error("[UiCoverage] Error generating coverage report: " + e.getMessage());
        } finally {
            for (RunFinishedListener l : beans(RunFinishedListener.class)) {
                try {
                    l.onRunFinished();
                } catch (Exception e) {
                    LOG.error("[UiCoverage] {} failed on run finish: {}", l.getClass().getSimpleName(), e.toString());
                }
            }
        }
    }

    // ── ITestListener ─────────────────────────────────────────────────────────

    @Override
    public void onTestStart(ITestResult result) {
        // Selenide log listeners are per thread: register on every test thread (idempotent).
        SelenideCoverageListener.register();
        SelenideCommandContext.reset();
        ensureRegistered();
        CoverageRecorder.setCurrentTest(
                result.getTestClass().getName() + "#" + result.getMethod().getMethodName());
    }

    @Override
    public void onTestSuccess(ITestResult result) { finishTest(); }
    @Override
    public void onTestFailure(ITestResult result) { finishTest(); }
    @Override
    public void onTestSkipped(ITestResult result) { finishTest(); }

    private static void finishTest() {
        CoverageRecorder.clearCurrentTest();
        SelenideCommandContext.reset();
    }

    // ── lazy registration with recovery ──────────────────────────────────────

    private void ensureRegistered() {
        if (registered.get()) return;

        CoverageWebDriverListener wdListener = bean(CoverageWebDriverListener.class);
        LOG.info("[UiCoverage] ensureRegistered: bean=" + (wdListener != null)
                + ", driverStarted=" + safeHasDriver());
        if (wdListener == null) {
            return;  // Spring context not ready yet; will retry
        }

        WebDriverRunner.addListener(wdListener);
        SelenideCommandContext.onCommandEnd(wdListener::commandFinished);
        // other modules (e.g. the inspector) contribute their own WebDriver listeners as beans
        for (WebDriverListener extra : beans(WebDriverListener.class)) {
            if (extra != wdListener) WebDriverRunner.addListener(extra);
        }
        LOG.info("[UiCoverage] WebDriverListener registered via WebDriverRunner.");
        registered.set(true);
    }

    private static boolean safeHasDriver() {
        try { return WebDriverRunner.hasWebDriverStarted(); } catch (Exception e) { return false; }
    }

    // ── Spring context bridge (reflection to avoid a hard starter dependency) ─

    private <T> T bean(Class<T> type) {
        try {
            if (context() instanceof org.springframework.context.ApplicationContext ac) {
                return ac.getBean(type);
            }
        } catch (Exception ignored) {}
        return null;
    }

    private <T> java.util.Collection<T> beans(Class<T> type) {
        try {
            if (context() instanceof org.springframework.context.ApplicationContext ac) {
                return ac.getBeansOfType(type).values();
            }
        } catch (Exception ignored) {}
        return java.util.List.of();
    }

    private static Object context() throws ReflectiveOperationException {
        Class<?> holderClass = Class.forName("ru.negorkin.uicoverage.starter.UiCoverageApplicationContextHolder");
        return holderClass.getMethod("getContext").invoke(null);
    }
}
