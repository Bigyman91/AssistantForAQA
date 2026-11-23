package ru.negorkin.uicoverage.core.report;

import java.util.List;

/**
 * What one test covered — the element ↔ test relation seen from the test side.
 *
 * @param testId     {@code com.example.CatalogTest#search}
 * @param pages      page templates the test opened
 * @param interacted elements touched at least at INTERACTED
 * @param verified   elements whose state the test read
 * @param ghosts     elements touched that no PageObject declares
 * @param elements   everything the test touched
 */
public record TestCoverage(String testId,
                           List<String> pages,
                           int interacted,
                           int verified,
                           int ghosts,
                           List<Touch> elements) {

    /** One touched element. */
    public record Touch(String page, String element, String declaredIn, String level, boolean ghost) {}

    public TestCoverage {
        pages = List.copyOf(pages);
        elements = List.copyOf(elements);
    }
}
