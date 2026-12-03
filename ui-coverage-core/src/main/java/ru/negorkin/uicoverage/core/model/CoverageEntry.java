package ru.negorkin.uicoverage.core.model;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Mutable holder for a single element's coverage state.
 * Thread-safe for concurrent reads/writes during a parallel test run.
 */
public final class CoverageEntry {

    private final ElementKey key;
    private volatile String  displayName;
    private final Set<Origin> origins = EnumSet.noneOf(Origin.class);
    private volatile boolean touched    = false;
    private final AtomicInteger interactionCount = new AtomicInteger(0);
    private volatile InteractionType maxInteraction = null;
    private volatile Instant firstSeenPageObject;
    private volatile Instant firstSeenDom;
    private volatile Instant lastTouched;
    private volatile String  selectorResolution = "static"; // "static" | "dynamic"
    private volatile String  declaredIn;  // "ru.example.OrderPage#submitButton"
    private volatile String  locator;     // readable PageObject locator: ".form >> button"
    private volatile boolean collection;  // declared as ElementsCollection ($$)
    private volatile String  declaredAt;  // "src/test/java/.../OrderPage.java:42"
    /** Tests that touched this element → deepest level per test. */
    private final java.util.concurrent.ConcurrentHashMap<String, InteractionType> tests =
            new java.util.concurrent.ConcurrentHashMap<>();
    /** Ready-to-use selectors for an undeclared (GHOST) element, from the selector engine. */
    private volatile String  suggestedCss;
    private volatile String  suggestedXpath;
    /** Box on the page screenshot (set when the page is first scanned), or null. */
    private volatile Rect    rect;
    /** ElementsCollection: most items the locator ever matched (M). */
    private volatile int     collectionSize;
    /** ElementsCollection: distinct items touched (N) — node ids in this JVM + counts from other forks. */
    private final Set<String> touchedNodes = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private volatile int     touchedItemsElsewhere;
    /** States the element was in when tests touched it → deepest level in that state. */
    private final java.util.concurrent.ConcurrentHashMap<String, InteractionType> observedStates =
            new java.util.concurrent.ConcurrentHashMap<>();
    /** {@code @UiElement(states = ...)}: states the tests are expected to cover. */
    private volatile java.util.List<String> expectedStates = java.util.List.of();
    private volatile String suggestedTestId;

    public CoverageEntry(ElementKey key, String displayName) {
        this.key         = key;
        this.displayName = displayName;
    }

    // ── mutation ─────────────────────────────────────────────────────────────

    public synchronized void addOrigin(Origin origin) {
        origins.add(origin);
        if (origin == Origin.PAGE_OBJECT && firstSeenPageObject == null) {
            firstSeenPageObject = Instant.now();
        }
        if ((origin == Origin.DOM_SCAN || origin == Origin.INTERACTION) && firstSeenDom == null) {
            firstSeenDom = Instant.now();
        }
    }

    public synchronized void markTouched(InteractionType type) {
        touched = true;
        interactionCount.incrementAndGet();
        lastTouched = Instant.now();
        if (maxInteraction == null || type.ordinal() > maxInteraction.ordinal()) {
            maxInteraction = type;
        }
    }

    /** Touch attributed to a test (null testId = outside any test). */
    public synchronized void markTouched(InteractionType type, String testId) {
        markTouched(type);
        recordTest(testId, type);
    }

    /** Remember that {@code testId} reached {@code type} on this element (deepest level wins). */
    public void recordTest(String testId, InteractionType type) {
        if (testId == null || testId.isBlank() || type == null) return;
        tests.merge(testId, type, (a, b) -> b.ordinal() > a.ordinal() ? b : a);
    }

    /**
     * Add touches recorded elsewhere (another forked JVM): counts add up, the deepest level wins.
     */
    public synchronized void absorbTouches(int count, InteractionType max, Instant last) {
        if (count <= 0 && max == null) return;
        touched = true;
        interactionCount.addAndGet(Math.max(count, 0));
        if (max != null && (maxInteraction == null || max.ordinal() > maxInteraction.ordinal())) {
            maxInteraction = max;
        }
        if (last != null && (lastTouched == null || last.isAfter(lastTouched))) {
            lastTouched = last;
        }
    }

    /** Prefer a richer display name (from @UiElement / @Name) over the field name fallback. */
    public synchronized void refineDisplayName(String candidate) {
        if (candidate != null && !candidate.isBlank()
                && (displayName == null || displayName.equals(key.getSelector().getValue()))) {
            displayName = candidate;
        }
    }

    // ── accessors ────────────────────────────────────────────────────────────

    public ElementKey        getKey()              { return key; }
    public String            getDisplayName()      { return displayName; }
    public synchronized Set<Origin> getOrigins()   { return Set.copyOf(origins); }
    public boolean           isTouched()           { return touched; }
    public int               getInteractionCount() { return interactionCount.get(); }
    public InteractionType   getMaxInteraction()   { return maxInteraction; }
    public Instant           getFirstSeenPageObject(){ return firstSeenPageObject; }
    public Instant           getFirstSeenDom()     { return firstSeenDom; }
    public Instant           getLastTouched()      { return lastTouched; }
    public String            getSelectorResolution(){ return selectorResolution; }
    public String            getDeclaredIn()       { return declaredIn; }

    public void setSelectorResolution(String r) { this.selectorResolution = r; }
    public void setDeclaredIn(String d)         { this.declaredIn = d; }
    public String  getDeclaredAt()              { return declaredAt; }
    public void    setDeclaredAt(String d)      { this.declaredAt = d; }
    /** testId → deepest interaction, sorted by test id. */
    public java.util.SortedMap<String, InteractionType> getTests() { return new java.util.TreeMap<>(tests); }
    public String  getSuggestedCss()            { return suggestedCss; }
    public String  getSuggestedXpath()          { return suggestedXpath; }
    public boolean hasSuggestion()              { return suggestedCss != null || suggestedXpath != null; }
    public void    setSuggestion(String css, String xpath) { this.suggestedCss = css; this.suggestedXpath = xpath; }
    /** Record the states the element was in during a touch of level {@code type}. */
    public void    recordStates(java.util.Collection<String> states, InteractionType type) {
        if (states == null || type == null) return;
        for (String s : states) observedStates.merge(s, type, (a, b) -> b.ordinal() > a.ordinal() ? b : a);
    }
    public java.util.SortedMap<String, InteractionType> getObservedStates() { return new java.util.TreeMap<>(observedStates); }
    public java.util.List<String> getExpectedStates() { return expectedStates; }
    /** data-testid the PageObject asks developers to add ({@code @UiElement(suggestedTestId)}), or null. */
    public String  getSuggestedTestId() { return suggestedTestId; }
    public void    setSuggestedTestId(String id) { if (id != null && !id.isBlank()) this.suggestedTestId = id; }
    public void    setExpectedStates(java.util.Collection<String> states) {
        if (states != null && !states.isEmpty()) this.expectedStates = java.util.List.copyOf(new java.util.LinkedHashSet<>(states));
    }
    /** Expected states never observed during a touch. */
    public java.util.List<String> getMissingStates() {
        return expectedStates.stream().filter(s -> !observedStates.containsKey(s)).toList();
    }
    public Rect    getRect()                    { return rect; }
    public void    setRect(Rect r)              { if (r != null && !r.isEmpty()) this.rect = r; }
    public int     getCollectionSize()          { return collectionSize; }
    public synchronized void updateCollectionSize(int size) { if (size > collectionSize) collectionSize = size; }
    /** A distinct item of a collection was touched (node id, unique per browser session). */
    public void    recordTouchedNode(String nodeId) { if (nodeId != null && touchedNodes.size() < 10_000) touchedNodes.add(nodeId); }
    public synchronized void addTouchedItems(int n) { touchedItemsElsewhere += Math.max(n, 0); }
    /** N of "touched N of M"; capped by M when M is known. */
    public int     getTouchedItems() {
        int n = touchedNodes.size() + touchedItemsElsewhere;
        return collectionSize > 0 ? Math.min(n, collectionSize) : n;
    }
    public String  getLocator()                 { return locator; }
    public void    setLocator(String l)         { this.locator = l; }
    public boolean isCollection()               { return collection; }
    public void    setCollection(boolean c)     { this.collection = c; }

    // ── coverage state ───────────────────────────────────────────────────────

    public boolean isInPageObject() { return origins.contains(Origin.PAGE_OBJECT); }
    /** Seen rendered by a DOM scan, or touched by a test (so it was in the DOM). */
    public synchronized boolean isInDom() {
        return origins.contains(Origin.DOM_SCAN) || origins.contains(Origin.INTERACTION);
    }

    /** PageObject declares element, but no test touched it. */
    public boolean isUncoveredDeclared() { return isInPageObject() && !touched; }

    /** Test touched it but no PageObject declares it. */
    public boolean isGhost() { return !isInPageObject() && touched; }

    /** PageObject declares it, but it never appeared in DOM during the run. */
    public boolean isNeverInDom() { return isInPageObject() && !isInDom(); }

    @Override
    public String toString() {
        return "CoverageEntry{key=" + key + ", origins=" + origins
                + ", touched=" + touched + "}";
    }
}
