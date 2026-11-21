package ru.negorkin.uicoverage.core.inventory;

/**
 * Provides per-thread test identity so every interaction recorded during a test
 * can be attributed to that test's name.
 *
 * <p>The TestNG listener sets the current test id in
 * {@code ITestListener.onTestStart} and clears it in
 * {@code ITestListener.onTestFinish}.</p>
 */
public final class CoverageRecorder {

    private static final ThreadLocal<String> currentTestId = new ThreadLocal<>();

    private CoverageRecorder() {}

    public static void setCurrentTest(String testId) {
        currentTestId.set(testId);
    }

    public static String getCurrentTest() {
        String id = currentTestId.get();
        return id != null ? id : "unknown";
    }

    public static void clearCurrentTest() {
        currentTestId.remove();
    }
}
