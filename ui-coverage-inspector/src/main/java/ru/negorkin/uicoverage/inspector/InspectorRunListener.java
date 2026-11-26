package ru.negorkin.uicoverage.inspector;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.negorkin.uicoverage.selenide.lifecycle.RunFinishedListener;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverageConfig.LocatorStyle;

import ru.negorkin.uicoverage.inspector.report.InspectionWriter;

import java.nio.file.Path;
import java.util.List;

/** Writes the inspection of the whole run when it finishes. */
public class InspectorRunListener implements RunFinishedListener {

    private static final Logger LOG = LoggerFactory.getLogger(InspectorRunListener.class);

    private final UiInspector inspector;
    private final Path outputDir;
    private final String basePackage;
    private final LocatorStyle locatorStyle;
    private final String runId;

    public InspectorRunListener(UiInspector inspector, Path outputDir, String basePackage) {
        this(inspector, outputDir, basePackage, LocatorStyle.AUTO);
    }

    public InspectorRunListener(UiInspector inspector, Path outputDir, String basePackage, LocatorStyle locatorStyle) {
        this(inspector, outputDir, basePackage, locatorStyle, "");
    }

    /** With a {@code runId} (forked JVMs of one build) the output combines all forks of the run. */
    public InspectorRunListener(UiInspector inspector, Path outputDir, String basePackage, LocatorStyle locatorStyle,
                                String runId) {
        this.inspector    = inspector;
        this.outputDir    = outputDir;
        this.basePackage  = basePackage;
        this.locatorStyle = locatorStyle;
        this.runId        = runId == null ? "" : runId;
    }

    @Override
    public void onRunFinished() {
        if (inspector.pages().isEmpty()) return;
        try {
            if (runId.isBlank()) {
                inspector.write(outputDir, basePackage, locatorStyle);
                LOG.info("[UiCoverage] Inspector: {} page(s) → {}", inspector.pages().size(), outputDir.toAbsolutePath());
                return;
            }
            // forks share the output directory: save ours, then write what all forks of the run saw so far
            InspectionSnapshots.save(inspector.pages(), runId, outputDir);
            InspectionSnapshots.locked(outputDir, () -> {
                List<PageInspection> pages = InspectionSnapshots.merge(outputDir, runId);
                new InspectionWriter(basePackage, locatorStyle).write(pages, outputDir);
                LOG.info("[UiCoverage] Inspector: {} page(s) of run {} ({} in this JVM) → {}",
                        pages.size(), runId, inspector.pages().size(), outputDir.toAbsolutePath());
            });
        } catch (Exception e) {
            LOG.error("[UiCoverage] Inspector output failed: {}", e.toString());
        }
    }
}
