package ru.negorkin.uicoverage.testng;

import org.testng.ISuite;
import org.testng.ISuiteListener;
import org.testng.ITestListener;
import org.testng.ITestResult;
import ru.negorkin.uicoverage.core.report.CoverageThresholdException;
import ru.negorkin.uicoverage.selenide.listener.SelenideCoverageListener;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverage;

/**
 * TestNG integration. Registered automatically through
 * {@code META-INF/services/org.testng.ITestNGListener} — no {@code @Listeners} or testng.xml entry needed.
 *
 * <p>The {@link UiCoverage} instance is resolved lazily at test start: with the Spring starter it
 * appears once the application context is up (often in a {@code @BeforeClass}), without Spring it is
 * created from {@code ui-coverage.yml} / {@code -Dui-coverage.*}.</p>
 */
public class TestNGCoverageListener implements ISuiteListener, ITestListener {

    @Override
    public void onStart(ISuite suite) {
        // Selenide log listeners are per thread; tests on this thread may run before onTestStart hooks
        SelenideCoverageListener.register();
    }

    @Override
    public void onTestStart(ITestResult result) {
        UiCoverage coverage = UiCoverage.forTestRun();
        if (coverage == null) return;
        coverage.testStarted(result.getTestClass().getName() + "#" + result.getMethod().getMethodName());
    }

    @Override
    public void onTestSuccess(ITestResult result) { testFinished(); }

    @Override
    public void onTestFailure(ITestResult result) { testFinished(); }

    @Override
    public void onTestSkipped(ITestResult result) { testFinished(); }

    @Override
    public void onFinish(ISuite suite) {
        UiCoverage.current().ifPresent(coverage -> {
            try {
                coverage.finish();
            } catch (CoverageThresholdException e) {
                throw e;   // fail the build
            }
        });
    }

    private static void testFinished() {
        UiCoverage.current().ifPresent(UiCoverage::testFinished);
    }
}
