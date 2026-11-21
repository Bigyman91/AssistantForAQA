package ru.negorkin.uicoverage.core.model;

import java.util.Objects;

/**
 * Normalised URL template used as the page identity throughout the inventory.
 * Examples: "/orders/{id}", "/login", "/users/{uuid}"
 *
 * Placeholder variable names are ignored for equality:
 * "/orders/{id}" equals "/orders/{orderId}".
 */
public final class PageKey {

    private final String template;
    /** Template with all {…} replaced by {} — used for equals/hashCode. */
    private final String canonical;

    public static final PageKey UNKNOWN = new PageKey("__unknown__");
    public static final PageKey GLOBAL  = new PageKey("__global__");

    public PageKey(String template) {
        Objects.requireNonNull(template, "template must not be null");
        this.template  = template;
        this.canonical = template.replaceAll("\\{[^}]+}", "{}");
    }

    public String getTemplate() {
        return template;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PageKey other)) return false;
        return canonical.equals(other.canonical);
    }

    @Override
    public int hashCode() {
        return canonical.hashCode();
    }

    @Override
    public String toString() {
        return template;
    }
}
