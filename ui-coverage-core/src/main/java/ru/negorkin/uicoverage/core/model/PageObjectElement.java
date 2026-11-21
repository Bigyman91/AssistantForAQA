package ru.negorkin.uicoverage.core.model;

import java.util.Objects;

/**
 * A PageObject field as seen by the static scanner.
 *
 * @param key         inventory identity (page + selector)
 * @param locator     how to find it in the browser; null when the selector is computed at runtime
 * @param declaredIn  {@code OrderPage#submitButton}
 * @param displayName {@code @UiElement(name)} / {@code @Name} / field name
 */
public record PageObjectElement(ElementKey key, PoLocator locator, String declaredIn, String displayName) {

    public PageObjectElement {
        Objects.requireNonNull(key, "key");
    }

    public PageKey page() {
        return key.getPageKey();
    }

    public boolean isResolvable() {
        return locator != null;
    }
}
