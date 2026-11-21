package ru.negorkin.uicoverage.core.model;

/** Where the element was first discovered. */
public enum Origin {
    /** Found via static analysis of a PageObject class. */
    PAGE_OBJECT,
    /** Found via live DOM scan during a test run. */
    DOM_SCAN
}
