package ru.negorkin.uicoverage.core.diff;

import ru.negorkin.uicoverage.core.report.CoverageThresholdException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * {@code thresholds.no-regression}: compare the report just written with a baseline report
 * (e.g. downloaded from the main branch) and fail when coverage got worse.
 */
public final class RegressionGate {

    private RegressionGate() {}

    /**
     * @return the diff, or empty when there is no baseline file (nothing to compare with)
     * @throws CoverageThresholdException on regression when {@code fail} is set
     */
    public static Optional<ReportDiff> check(Path baseline, Path currentReport, boolean fail) {
        if (baseline == null || !Files.isRegularFile(baseline)) return Optional.empty();
        ReportDiff diff = ReportDiff.compare(baseline, currentReport);
        if (fail && diff.isRegression()) {
            throw new CoverageThresholdException(diff.toText() + System.lineSeparator() + diff.toMarkdown());
        }
        return Optional.of(diff);
    }
}
