package ru.negorkin.uicoverage.core.model;

/**
 * Raw element descriptor produced by a scanner before it is merged into
 * {@link ru.negorkin.uicoverage.core.inventory.CoverageInventory}.
 */
public final class DiscoveredElement {

    private final PageKey  pageKey;
    private final Selector selector;
    private final String   displayName;
    private final Origin   origin;
    /** "ru.example.OrderPage#submitButton" — present for PAGE_OBJECT elements. */
    private final String   declaredIn;
    /** "static" or "dynamic" (computed selector, not extractable). */
    private final String   selectorResolution;

    private DiscoveredElement(Builder b) {
        this.pageKey            = b.pageKey;
        this.selector           = b.selector;
        this.displayName        = b.displayName;
        this.origin             = b.origin;
        this.declaredIn         = b.declaredIn;
        this.selectorResolution = b.selectorResolution;
    }

    public PageKey  getPageKey()            { return pageKey; }
    public Selector getSelector()           { return selector; }
    public String   getDisplayName()        { return displayName; }
    public Origin   getOrigin()             { return origin; }
    public String   getDeclaredIn()         { return declaredIn; }
    public String   getSelectorResolution() { return selectorResolution; }

    public ElementKey toElementKey() {
        return new ElementKey(pageKey, selector);
    }

    // ── builder ──────────────────────────────────────────────────────────────

    public static Builder builder(PageKey pageKey, Selector selector, Origin origin) {
        return new Builder(pageKey, selector, origin);
    }

    public static final class Builder {
        private final PageKey  pageKey;
        private final Selector selector;
        private final Origin   origin;
        private String displayName        = "";
        private String declaredIn         = null;
        private String selectorResolution = "static";

        private Builder(PageKey pageKey, Selector selector, Origin origin) {
            this.pageKey   = pageKey;
            this.selector  = selector;
            this.origin    = origin;
        }

        public Builder displayName(String v)        { this.displayName = v; return this; }
        public Builder declaredIn(String v)         { this.declaredIn  = v; return this; }
        public Builder selectorResolution(String v) { this.selectorResolution = v; return this; }

        public DiscoveredElement build() {
            return new DiscoveredElement(this);
        }
    }
}
