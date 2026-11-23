package ru.negorkin.uicoverage.core.analytics;

import java.util.List;

/**
 * Coverage weighted by real usage.
 *
 * @param weightedInteraction page coverage averaged by page views (pages with traffic but no tests count as 0%)
 * @param pages               pages from the analytics, highest risk first
 * @param elements            elements with clicks, highest risk first
 */
public record UsageReport(double weightedInteraction, List<PageUsage> pages, List<ElementUsage> elements) {

    /**
     * @param share  views / all views
     * @param tested the page is in the coverage report (opened or declared)
     * @param risk   share × (1 − interaction coverage); a page without tests carries its whole share
     */
    public record PageUsage(String page, long views, double share, double interactionPercent, boolean tested,
                            double risk) {}

    /**
     * @param state coverage state of the matched element (COVERED, UNCOVERED_DECLARED, GHOST...)
     * @param risk  clicks share if the element is not covered, otherwise 0
     */
    public record ElementUsage(String page, String element, String matchedBy, long clicks, double share, String state,
                               double risk) {}

    public UsageReport {
        pages = List.copyOf(pages);
        elements = List.copyOf(elements);
    }
}
