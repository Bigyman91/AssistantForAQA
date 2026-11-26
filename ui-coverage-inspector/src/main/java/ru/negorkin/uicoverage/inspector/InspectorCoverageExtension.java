package ru.negorkin.uicoverage.inspector;

import ru.negorkin.uicoverage.selenide.runtime.UiCoverage;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverageConfig;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverageExtension;

import java.nio.file.Path;

/**
 * Passive inspector, enabled with {@code ui-coverage.inspector.enabled=true}: adds its WebDriver listener
 * and writes the result when the run finishes. The {@link UiInspector} is available as
 * {@code coverage.attachment(UiInspector.class)}.
 */
public class InspectorCoverageExtension implements UiCoverageExtension {

    @Override
    public void contribute(UiCoverage coverage) {
        UiCoverageConfig cfg = coverage.config();
        if (!cfg.inspector.enabled) return;

        UiInspector inspector = new UiInspector(coverage.engine(), coverage.normalizer(), coverage.registry(),
                cfg.inspector.elementSelector.isBlank() ? null : cfg.inspector.elementSelector,
                cfg.inspector.ignoreSelectors);
        coverage.attach(UiInspector.class, inspector);
        coverage.addWebDriverListener(new InspectorWebDriverListener(inspector));
        coverage.addRunFinishedListener(
                new InspectorRunListener(inspector, Path.of(cfg.inspectorOutputDir()), cfg.inspector.basePackage,
                        cfg.inspector.locatorStyle, cfg.runId));
    }
}
