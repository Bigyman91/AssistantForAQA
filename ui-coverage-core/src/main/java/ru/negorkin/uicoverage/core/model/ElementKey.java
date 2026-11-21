package ru.negorkin.uicoverage.core.model;

import java.util.Objects;

/**
 * Composite identity of a single UI element: which page it lives on + its selector.
 */
public final class ElementKey {

    private final PageKey  pageKey;
    private final Selector selector;

    public ElementKey(PageKey pageKey, Selector selector) {
        this.pageKey  = Objects.requireNonNull(pageKey,  "pageKey must not be null");
        this.selector = Objects.requireNonNull(selector, "selector must not be null");
    }

    public PageKey  getPageKey()  { return pageKey; }
    public Selector getSelector() { return selector; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ElementKey other)) return false;
        return pageKey.equals(other.pageKey) && selector.equals(other.selector);
    }

    @Override
    public int hashCode() {
        return Objects.hash(pageKey, selector);
    }

    @Override
    public String toString() {
        return pageKey + " :: " + selector;
    }
}
