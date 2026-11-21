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
                                List<String> unmappedPageObjects) {

    public InventorySnapshot {
        unmappedPageObjects = unmappedPageObjects == null ? List.of() : List.copyOf(unmappedPageObjects);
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
                        boolean collection) {}
}
