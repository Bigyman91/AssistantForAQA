package ru.negorkin.uicoverage.junit5;

import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import ru.negorkin.uicoverage.selenide.listener.SelenideCoverageListener;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverage;

/**
 * JUnit 5 integration.
 *
 * <p>Use explicitly with {@code @ExtendWith(UiCoverageExtension.class)}, or for every test class via
 * auto-detection — {@code junit.jupiter.extensions.autodetection.enabled=true} in
 * {@code src/test/resources/junit-platform.properties}.</p>
 *
 * <p>The report is written once, when the whole test run ends: a resource in the root
 * {@link ExtensionContext.Store} is closed by JUnit at the end of the run.</p>
 */
public class UiCoverageExtension implements BeforeAllCallback, BeforeEachCallback, AfterEachCallback {

    private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace.create(UiCoverageExtension.class);

    @Override
    public void beforeAll(ExtensionContext context) {
        SelenideCoverageListener.register();
        coverage(context);
    }

    @Override
    public void beforeEach(ExtensionContext context) {
        UiCoverage coverage = coverage(context);   // retry: a Spring context may have started meanwhile
        if (coverage == null) return;
        coverage.testStarted(context.getRequiredTestClass().getName() + "#" + context.getRequiredTestMethod().getName());
    }

    @Override
    public void afterEach(ExtensionContext context) {
        UiCoverage.current().ifPresent(UiCoverage::testFinished);
    }

    /** Resolve the instance and make sure the run-end report is scheduled exactly once. */
    private static UiCoverage coverage(ExtensionContext context) {
        UiCoverage coverage = UiCoverage.forTestRun();
        if (coverage != null) {
            context.getRoot().getStore(NAMESPACE)
                    .getOrComputeIfAbsent(RunFinisher.class, k -> new RunFinisher(coverage), RunFinisher.class);
        }
        return coverage;
    }

    /** Closed by JUnit when the root context ends — i.e. after all tests of the run. */
    private record RunFinisher(UiCoverage coverage) implements ExtensionContext.Store.CloseableResource {
        @Override
        public void close() {
            coverage.finish();
        }
    }
}
