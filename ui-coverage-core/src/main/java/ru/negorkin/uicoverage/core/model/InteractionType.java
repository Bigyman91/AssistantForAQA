package ru.negorkin.uicoverage.core.model;

/** Level of test coverage for an element, ordered by depth. */
public enum InteractionType {
    /** Page URL was opened. */
    VISITED,
    /** Element received a user action: click, sendKeys, clear, select. */
    INTERACTED,
    /** Element state was read: getText, getAttribute, isDisplayed, isEnabled. */
    VERIFIED;

    /** Returns true if this level is at least as deep as {@code other}. */
    public boolean isAtLeast(InteractionType other) {
        return this.ordinal() >= other.ordinal();
    }
}
