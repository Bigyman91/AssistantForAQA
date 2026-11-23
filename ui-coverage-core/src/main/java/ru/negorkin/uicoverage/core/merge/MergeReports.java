package ru.negorkin.uicoverage.core.merge;

import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.report.*;

import java.nio.file.Path;
import java.util.List;

/**
 * Merge step for forked runs: reads {@code <output-dir>/raw/*.json} of one run, writes the combined
 * {@code report.json} / {@code report.html} and applies the thresholds recorded in the snapshots.
 *
 * <pre>
 * java -cp ui-coverage-core.jar:... ru.negorkin.uicoverage.core.merge.MergeReports target/ui-coverage [run-id]
 * </pre>
 * Exit codes: 0 — ok, 1 — thresholds violated with fail-on-threshold, 2 — no snapshots found.
 */
public final class MergeReports {

    private MergeReports() {}

    public static void main(String[] args) {
        if (args.length < 1) {
            System.err.println("usage: MergeReports <output-dir> [run-id]");
            System.exit(2);
        }
        try {
            CoverageReport report = merge(Path.of(args[0]), args.length > 1 ? args[1] : "");
            System.out.println("[UiCoverage] merged report: " + Path.of(args[0]).resolve("report.json").toAbsolutePath());
            System.out.println("[UiCoverage] interaction " + report.getSummary().getInteractionPercent() + "%");
        } catch (CoverageThresholdException e) {
            System.err.println("[UiCoverage] " + e.getMessage());
            System.exit(1);
        } catch (IllegalStateException e) {
            System.err.println("[UiCoverage] " + e.getMessage());
            System.exit(2);
        }
    }

    /**
     * Merge, write reports, check thresholds.
     *
     * @throws CoverageThresholdException if thresholds are violated and fail-on-threshold is set
     * @throws IllegalStateException      if there is nothing to merge
     */
    public static CoverageReport merge(Path outputDir, String runId) {
        List<InventorySnapshot> snapshots = Snapshots.readAll(outputDir.resolve(Snapshots.RAW_DIR), runId);
        if (snapshots.isEmpty()) {
            throw new IllegalStateException("No coverage snapshots in " + outputDir.resolve(Snapshots.RAW_DIR)
                    + (runId == null || runId.isBlank() ? "" : " for run " + runId));
        }
        CoverageInventory inventory = Snapshots.merge(snapshots);
        InventorySnapshot first = snapshots.get(0);
        int knownPages = snapshots.stream().mapToInt(InventorySnapshot::knownPagesTotal).max().orElse(0);

        List<String> knownList = snapshots.stream().flatMap(s -> s.knownPages().stream()).distinct().toList();
        CoverageCalculator calculator = knownList.isEmpty() ? new CoverageCalculator(knownPages)
                : new CoverageCalculator(knownList);
        CoverageReport report = calculator.calculate(inventory)
                .withUnmappedPageObjects(Snapshots.unmapped(snapshots));
        if (!first.analyticsFiles().isEmpty()) {
            var normalizer = new ru.negorkin.uicoverage.core.normalize.UrlNormalizer(first.baseUrl(), first.urlPatterns(), knownList);
            var data = ru.negorkin.uicoverage.core.analytics.UsageCsvReader.readAll(
                    first.analyticsFiles().stream().map(Path::of).toList());
            report = report.withUsage(ru.negorkin.uicoverage.core.analytics.UsageWeights.compute(report, data, normalizer));
        }
        new JsonReportWriter(outputDir).write(report);
        new HtmlReportWriter(outputDir).write(report);
        ru.negorkin.uicoverage.core.impact.ElementTestMap.of(report).write(outputDir);
        new CoverageThresholdChecker(first.thresholdPages(), first.thresholdElements(), first.failOnThreshold())
                .check(report);
        if (first.baselineReport() != null && !first.baselineReport().isBlank()) {
            ru.negorkin.uicoverage.core.diff.RegressionGate.check(Path.of(first.baselineReport()),
                    outputDir.resolve("report.json"), first.noRegression())
                    .ifPresent(d -> System.out.println("[UiCoverage] " + d.toText()));
        }
        return report;
    }
}
