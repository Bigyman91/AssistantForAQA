package ru.negorkin.uicoverage.core.merge;

import java.util.List;
import java.util.Set;

/**
 * Raw coverage of one JVM, written to {@code <output-dir>/raw/} so forked runs can be merged.
 *
 * @param runId             run identifier shared by the forks of one build ({@code ui-coverage.run-id})
 * @param pid               process that wrote it
 * @param createdAt         ISO instant
 * @param knownPagesTotal   number of configured known pages (denominator of page coverage)
 * @param thresholdPages    configured thresholds, applied by the merge step
 * @param thresholdElements
 * @param failOnThreshold
 * @param visitedPages      page templates opened during the run
 * @param entries           inventory entries
 * @param unmappedPageObjects PageObject classes that could not be mapped to a page
 * @param pageTests         page template → tests that opened it
 * @param screenshots       page template → screenshot metadata (files in {@code <output-dir>/screenshots})
 * @param noRegression      fail the merge step when coverage got worse than {@code baselineReport}
 * @param baselineReport    path of the baseline report.json, or null
 * @param knownPages        known page templates (page coverage denominator)
 * @param duplicates        page template → groups of PageObject fields locating the same node
 * @param analyticsFiles    analytics CSV files to weight the merged report with
 * @param baseUrl           URL normalisation settings (to map analytics URLs to page templates)
 * @param urlPatterns
 */
public record InventorySnapshot(String runId,
                                long pid,
                                String createdAt,
                                int knownPagesTotal,
                                double thresholdPages,
                                double thresholdElements,
                                boolean failOnThreshold,
                                List<String> visitedPages,
                                List<Entry> entries,
                                List<String> unmappedPageObjects,
                                java.util.Map<String, List<String>> pageTests,
                                java.util.Map<String, ru.negorkin.uicoverage.core.model.PageScreenshot> screenshots,
                                boolean noRegression,
                                String baselineReport,
                                List<String> knownPages,
                                java.util.Map<String, List<List<String>>> duplicates,
                                List<String> analyticsFiles,
                                String baseUrl,
                                List<String> urlPatterns) {

    public InventorySnapshot {
        unmappedPageObjects = unmappedPageObjects == null ? List.of() : List.copyOf(unmappedPageObjects);
        pageTests = pageTests == null ? java.util.Map.of() : java.util.Map.copyOf(pageTests);
        screenshots = screenshots == null ? java.util.Map.of() : java.util.Map.copyOf(screenshots);
        knownPages = knownPages == null ? List.of() : List.copyOf(knownPages);
        duplicates = duplicates == null ? java.util.Map.of() : java.util.Map.copyOf(duplicates);
        analyticsFiles = analyticsFiles == null ? List.of() : List.copyOf(analyticsFiles);
        urlPatterns = urlPatterns == null ? List.of() : List.copyOf(urlPatterns);
    }


    /** One inventory entry, flat and JSON-friendly. */
    public record Entry(String page,
                        String selectorValue,
                        String selectorType,
                        String selectorCanonical,
                        String displayName,
                        Set<String> origins,
                        int interactionCount,
                        String maxInteraction,
                        String lastTouched,
                        String declaredIn,
                        String selectorResolution,
                        String locator,
                        boolean collection,
                        String declaredAt,
                        java.util.Map<String, String> tests,
                        String suggestedCss,
                        String suggestedXpath,
                        ru.negorkin.uicoverage.core.model.Rect rect,
                        int collectionSize,
                        int touchedItems,
                        java.util.Map<String, String> observedStates,
                        List<String> expectedStates,
                        String suggestedTestId) {
        public Entry {
            tests = tests == null ? java.util.Map.of() : java.util.Map.copyOf(tests);
            observedStates = observedStates == null ? java.util.Map.of() : java.util.Map.copyOf(observedStates);
            expectedStates = expectedStates == null ? List.of() : List.copyOf(expectedStates);
        }
    }
}
