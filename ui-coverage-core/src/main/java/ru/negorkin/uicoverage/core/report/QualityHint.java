package ru.negorkin.uicoverage.core.report;

import java.util.List;

/**
 * A suggestion to improve the PageObjects.
 *
 * @param kind       FRAGILE_LOCATOR, DUPLICATE, DEAD_FIELD or GHOST_CANDIDATE
 * @param page       page template
 * @param element    display name
 * @param fields     PageObject fields concerned ({@code OrderPage#submit}); empty for ghost candidates
 * @param declaredAt {@code path:line} of the (first) field, if known
 * @param locator    locator as written, or the suggested selector for a ghost candidate
 * @param message    human-readable reason (Russian, like the HTML report)
 */
public record QualityHint(Kind kind, String page, String element, List<String> fields, String declaredAt,
                          String locator, String message) {

    public enum Kind { FRAGILE_LOCATOR, DUPLICATE, DEAD_FIELD, GHOST_CANDIDATE }

    public QualityHint {
        fields = List.copyOf(fields);
    }
}
