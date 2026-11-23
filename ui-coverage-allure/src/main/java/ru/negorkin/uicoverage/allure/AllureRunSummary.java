package ru.negorkin.uicoverage.allure;

import io.qameta.allure.Allure;
import io.qameta.allure.AllureLifecycle;
import io.qameta.allure.model.Attachment;
import io.qameta.allure.model.Label;
import io.qameta.allure.model.Status;
import io.qameta.allure.model.StatusDetails;
import io.qameta.allure.model.TestResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.negorkin.uicoverage.core.report.CoverageReport;
import ru.negorkin.uicoverage.selenide.lifecycle.RunFinishedListener;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverage;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * When the run finishes: a result "UI coverage report" in Allure (suite "UI coverage") with the summary
 * and the self-contained {@code report.html} attached; failed if the coverage thresholds are not met.
 * A fixed history id makes repeated results (e.g. one per forked JVM) show up as retries of one test.
 */
class AllureRunSummary implements RunFinishedListener {

    private static final Logger LOG = LoggerFactory.getLogger(AllureRunSummary.class);

    static final String NAME = "UI coverage report";
    static final String HISTORY_ID = "ui-coverage-report";

    private final UiCoverage coverage;

    AllureRunSummary(UiCoverage coverage) {
        this.coverage = coverage;
    }

    @Override
    public void onRunFinished() {
        CoverageReport report = coverage.lastReport();
        if (report == null || !AllureSupport.available()) return;
        try {
            write(report);
        } catch (RuntimeException | LinkageError e) {
            LOG.warn("[UiCoverage] Could not add the coverage report to Allure: {}", e.toString());
        }
    }

    private void write(CoverageReport report) throws RuntimeException {
        AllureLifecycle lifecycle = Allure.getLifecycle();
        CoverageReport.Summary s = report.getSummary();
        boolean passed = coverage.thresholdChecker().passes(report);
        String summary = String.format(Locale.ROOT,
                "Pages %.1f%% · interaction %.1f%% (weighted %.1f%%) · verification %.1f%% · uncovered %d · ghosts %d",
                s.getPagesCoveragePercent(), s.getInteractionPercent(), s.getInteractionPercentWeighted(),
                s.getVerificationPercent(), s.getUntouchedDeclared(), s.getGhostObserved());

        String uuid = UUID.randomUUID().toString();
        long now = System.currentTimeMillis();
        List<Attachment> attachments = new ArrayList<>();
        attachments.add(attach(lifecycle, "Summary", "text/plain", "txt",
                new ByteArrayInputStream(summary.getBytes(StandardCharsets.UTF_8))));
        Path html = Path.of(coverage.config().outputDir, "report.html");
        if (Files.isRegularFile(html)) {
            try (InputStream in = Files.newInputStream(html)) {
                attachments.add(attach(lifecycle, "report.html", "text/html", "html", in));
            } catch (java.io.IOException e) {
                LOG.debug("[UiCoverage] report.html not attached: {}", e.toString());
            }
        }

        TestResult result = new TestResult()
                .setUuid(uuid)
                .setName(NAME)
                .setFullName("ui-coverage.report")
                .setHistoryId(HISTORY_ID)
                .setStatus(passed ? Status.PASSED : Status.FAILED)
                .setStatusDetails(new StatusDetails().setMessage(passed ? summary
                        : "Coverage thresholds not met. " + summary))
                .setStart(now)
                .setStop(now)
                .setLabels(List.of(new Label().setName("suite").setValue("UI coverage"),
                        new Label().setName("feature").setValue("UI coverage")))
                .setAttachments(attachments);
        lifecycle.scheduleTestCase(result);
        lifecycle.writeTestCase(uuid);
    }

    private static Attachment attach(AllureLifecycle lifecycle, String name, String type, String ext, InputStream content) {
        String source = UUID.randomUUID() + "-attachment." + ext;
        lifecycle.writeAttachment(source, content);
        return new Attachment().setName(name).setType(type).setSource(source);
    }
}
