package ru.negorkin.uicoverage.core.report;

import java.util.ArrayList;
import java.util.List;

/**
 * Checks coverage thresholds and throws {@link CoverageThresholdException}
 * when configured to fail the build.
 */
public class CoverageThresholdChecker {

    private final double pagesThreshold;
    private final double elementsThreshold;
    private final boolean failOnThreshold;

    public CoverageThresholdChecker(double pagesThreshold,
                                    double elementsThreshold,
                                    boolean failOnThreshold) {
        this.pagesThreshold    = pagesThreshold;
        this.elementsThreshold = elementsThreshold;
        this.failOnThreshold   = failOnThreshold;
    }

    /**
     * Evaluate thresholds against the report summary.
     * When {@code failOnThreshold=true} and a threshold is breached, throws
     * {@link CoverageThresholdException}.
     *
     * @return a human-readable verdict string (useful for logging even when not failing)
     */
    /** Whether the report meets the thresholds (never throws). */
    public boolean passes(CoverageReport report) {
        CoverageReport.Summary s = report.getSummary();
        return s.getPagesCoveragePercent() >= pagesThreshold && s.getInteractionPercent() >= elementsThreshold;
    }

    public String check(CoverageReport report) {
        CoverageReport.Summary s = report.getSummary();
        List<String> breaches = new ArrayList<>();

        if (s.getPagesCoveragePercent() < pagesThreshold) {
            breaches.add(String.format("Pages coverage %.1f%% < threshold %.1f%%",
                    s.getPagesCoveragePercent(), pagesThreshold));
        }
        if (s.getInteractionPercent() < elementsThreshold) {
            breaches.add(String.format("Element interaction coverage %.1f%% < threshold %.1f%%",
                    s.getInteractionPercent(), elementsThreshold));
        }

        if (breaches.isEmpty()) {
            return "Coverage thresholds passed. pages=" + s.getPagesCoveragePercent()
                    + "%, elements=" + s.getInteractionPercent() + "%";
        }

        String msg = "Coverage thresholds not met:\n  " + String.join("\n  ", breaches);
        if (failOnThreshold) {
            throw new CoverageThresholdException(msg);
        }
        return msg;
    }
}
