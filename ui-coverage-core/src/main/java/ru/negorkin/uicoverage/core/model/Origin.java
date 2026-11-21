package ru.negorkin.uicoverage.core.model;

/** How the inventory learned about an element. */
public enum Origin {
    /** Found via static analysis of a PageObject class. */
    PAGE_OBJECT,
    /** Found rendered on the page by a live DOM scan. */
    DOM_SCAN,
    /** A test interacted with it (so it was certainly in the DOM at that moment). */
    INTERACTION
}
