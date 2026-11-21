package ru.negorkin.uicoverage.core.report;

/** Thrown when coverage falls below configured thresholds and fail-on-threshold is true. */
public class CoverageThresholdException extends RuntimeException {
    public CoverageThresholdException(String message) {
        super(message);
    }
}
