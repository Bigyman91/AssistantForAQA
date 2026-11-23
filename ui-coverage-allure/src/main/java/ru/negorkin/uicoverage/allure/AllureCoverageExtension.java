package ru.negorkin.uicoverage.allure;

import ru.negorkin.uicoverage.selenide.runtime.UiCoverage;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverageExtension;

/**
 * Wires the Allure run summary into {@link UiCoverage} (ServiceLoader). Per-test attachments are
 * registered with Allure itself ({@link AllureTestCoverageListener}). Does nothing without a
 * supported Allure on the classpath or with {@code ui-coverage.allure.summary=false}.
 */
public class AllureCoverageExtension implements UiCoverageExtension {

    @Override
    public void contribute(UiCoverage coverage) {
        if (coverage.config().allure.summary && AllureSupport.available()) {
            coverage.addRunFinishedListener(new AllureRunSummary(coverage));
        }
    }
}
