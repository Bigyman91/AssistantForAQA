package ru.negorkin.uicoverage.core.model;

/** Type of selector value held in a {@link Selector}. */
public enum SelectorType {
    CSS,
    XPATH,
    ID,
    NAME,
    DATA_TESTID,
    ARIA_LABEL,
    TAG_TEXT,
    FIELD_NAME  // fallback: Java field name, no real DOM selector
}
