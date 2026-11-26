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
    /** Browser-side locator for PAGE_OBJECT elements; null otherwise or when dynamic. */
    private final PoLocator locator;
    /** Source position of a PageObject field: "path:line". */
    private final String declaredAt;
    /** {@code @UiElement(states = ...)}. */
    private final java.util.List<String> expectedStates;
    private final String suggestedTestId;

    private DiscoveredElement(Builder b) {
        this.pageKey            = b.pageKey;
        this.selector           = b.selector;
        this.displayName        = b.displayName;
        this.origin             = b.origin;
        this.declaredIn         = b.declaredIn;
        this.selectorResolution = b.selectorResolution;
        this.locator            = b.locator;
        this.declaredAt         = b.declaredAt;
        this.expectedStates     = b.expectedStates;
        this.suggestedTestId    = b.suggestedTestId;
    }

    public PageKey  getPageKey()            { return pageKey; }
    public Selector getSelector()           { return selector; }
    public String   getDisplayName()        { return displayName; }
    public Origin   getOrigin()             { return origin; }
    public String   getDeclaredIn()         { return declaredIn; }
    public String   getSelectorResolution() { return selectorResolution; }
    public PoLocator getLocator()           { return locator; }
    public String   getDeclaredAt()         { return declaredAt; }
    public java.util.List<String> getExpectedStates() { return expectedStates; }
    /** {@code @UiElement(suggestedTestId)}: the data-testid developers are asked to add; null if none. */
    public String getSuggestedTestId() { return suggestedTestId; }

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
        private PoLocator locator         = null;
        private String declaredAt         = null;
        private java.util.List<String> expectedStates = java.util.List.of();
        private String suggestedTestId;

        private Builder(PageKey pageKey, Selector selector, Origin origin) {
            this.pageKey   = pageKey;
            this.selector  = selector;
            this.origin    = origin;
        }

        public Builder displayName(String v)        { this.displayName = v; return this; }
        public Builder declaredIn(String v)         { this.declaredIn  = v; return this; }
        public Builder selectorResolution(String v) { this.selectorResolution = v; return this; }
        public Builder locator(PoLocator v)         { this.locator = v; return this; }
        public Builder declaredAt(String v)         { this.declaredAt = v; return this; }
        public Builder suggestedTestId(String v) { this.suggestedTestId = v == null || v.isBlank() ? null : v; return this; }
        public Builder expectedStates(java.util.List<String> v) { this.expectedStates = v == null ? java.util.List.of() : java.util.List.copyOf(v); return this; }

        public DiscoveredElement build() {
            return new DiscoveredElement(this);
        }
    }
}
