package ru.negorkin.uicoverage.inspector;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.negorkin.uicoverage.selenide.lifecycle.RunFinishedListener;

import java.nio.file.Path;

/** Writes the inspection of the whole run when it finishes. */
public class InspectorRunListener implements RunFinishedListener {

    private static final Logger LOG = LoggerFactory.getLogger(InspectorRunListener.class);

    private final UiInspector inspector;
    private final Path outputDir;
    private final String basePackage;

    public InspectorRunListener(UiInspector inspector, Path outputDir, String basePackage) {
        this.inspector   = inspector;
        this.outputDir   = outputDir;
        this.basePackage = basePackage;
    }

    @Override
    public void onRunFinished() {
        if (inspector.pages().isEmpty()) return;
        try {
            inspector.write(outputDir, basePackage);
            LOG.info("[UiCoverage] Inspector: {} page(s) → {}", inspector.pages().size(), outputDir.toAbsolutePath());
        } catch (Exception e) {
            LOG.error("[UiCoverage] Inspector output failed: {}", e.toString());
        }
    }
}
