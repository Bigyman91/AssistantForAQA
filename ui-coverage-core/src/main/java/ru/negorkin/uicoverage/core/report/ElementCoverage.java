package ru.negorkin.uicoverage.core.report;

import ru.negorkin.uicoverage.core.model.CoverageEntry;
import ru.negorkin.uicoverage.core.model.Origin;

import java.util.Set;
import java.util.List;
import java.util.stream.Collectors;

/** Immutable snapshot of a single element's coverage state for the report. */
public final class ElementCoverage {

    private final String      selectorCanonical;
    private final String      selectorType;
    private final String      displayName;
    private final Set<String> origins;
    private final boolean     touched;
    private final String      maxInteraction;    // null | VISITED | INTERACTED | VERIFIED
    private final int         interactionCount;
    private final String      declaredIn;
    private final String      selectorResolution; // "static" | "dynamic"
    private final String      state;              // COVERED | UNCOVERED_DECLARED | NEVER_IN_DOM | GHOST | OBSERVED
    private final String      locator;            // PageObject locator as written: ".form >> button"
    private final boolean     collection;
    private final String      declaredAt;         // "path:line" of the PageObject field
    private final java.util.Map<String, String> tests; // testId -> INTERACTED | VERIFIED
    private final String      suggestedCss;       // for GHOST elements
    private final String      suggestedXpath;
    private final ru.negorkin.uicoverage.core.model.Rect rect;   // on the page screenshot
    private final int         collectionSize;     // $$: items matched (M)
    private final int         touchedItems;       // $$: distinct items touched (N)
    private final java.util.Map<String, String> observedStates;   // state -> INTERACTED | VERIFIED
    private final List<String> expectedStates;    // @UiElement(states)
    private final List<String> missingStates;     // expected, never observed

    public ElementCoverage(CoverageEntry e) {
        this.selectorCanonical  = e.getKey().getSelector().getCanonical();
        this.selectorType       = e.getKey().getSelector().getType().name();
        this.displayName        = e.getDisplayName();
        this.origins            = e.getOrigins().stream().map(Origin::name).collect(Collectors.toUnmodifiableSet());
        this.touched            = e.isTouched();
        this.maxInteraction     = e.getMaxInteraction() != null ? e.getMaxInteraction().name() : null;
        this.interactionCount   = e.getInteractionCount();
        this.declaredIn         = e.getDeclaredIn();
        this.selectorResolution = e.getSelectorResolution();
        this.state              = resolveState(e);
        this.locator            = e.getLocator();
        this.collection         = e.isCollection();
        this.declaredAt         = e.getDeclaredAt();
        java.util.Map<String, String> t = new java.util.LinkedHashMap<>();
        e.getTests().forEach((id, level) -> t.put(id, level.name()));
        this.tests              = java.util.Collections.unmodifiableMap(t);
        this.suggestedCss       = e.getSuggestedCss();
        this.suggestedXpath     = e.getSuggestedXpath();
        this.rect               = e.getRect();
        this.collectionSize     = e.getCollectionSize();
        this.touchedItems       = e.isCollection() ? e.getTouchedItems() : 0;
        java.util.Map<String, String> st = new java.util.LinkedHashMap<>();
        e.getObservedStates().forEach((k, v) -> st.put(k, v.name()));
        this.observedStates     = java.util.Collections.unmodifiableMap(st);
        this.expectedStates     = e.getExpectedStates();
        this.missingStates      = e.getMissingStates();
    }

    /**
     * COVERED — declared and touched; UNCOVERED_DECLARED — declared, rendered, not touched;
     * NEVER_IN_DOM — declared, never rendered; GHOST — touched but not declared;
     * OBSERVED — only seen by the DOM scan, neither declared nor touched.
     */
    private static String resolveState(CoverageEntry e) {
        if (e.isInPageObject()) {
            if (e.isTouched())   return "COVERED";
            if (e.isNeverInDom()) return "NEVER_IN_DOM";
            return "UNCOVERED_DECLARED";
        }
        return e.isTouched() ? "GHOST" : "OBSERVED";
    }

    public String      getSelectorCanonical()  { return selectorCanonical; }
    public String      getSelectorType()       { return selectorType; }
    public String      getDisplayName()        { return displayName; }
    public Set<String> getOrigins()            { return origins; }
    public boolean     isTouched()             { return touched; }
    public String      getMaxInteraction()     { return maxInteraction; }
    public int         getInteractionCount()   { return interactionCount; }
    public String      getDeclaredIn()         { return declaredIn; }
    public String      getSelectorResolution() { return selectorResolution; }
    public String      getState()              { return state; }
    public String      getLocator()            { return locator; }
    public boolean     isCollection()          { return collection; }
    public String      getDeclaredAt()         { return declaredAt; }
    public java.util.Map<String, String> getTests() { return tests; }
    public String      getSuggestedCss()       { return suggestedCss; }
    public String      getSuggestedXpath()     { return suggestedXpath; }
    public ru.negorkin.uicoverage.core.model.Rect getRect() { return rect; }
    public int         getCollectionSize()     { return collectionSize; }
    public int         getTouchedItems()       { return touchedItems; }
    public java.util.Map<String, String> getObservedStates() { return observedStates; }
    public List<String> getExpectedStates()   { return expectedStates; }
    public List<String> getMissingStates()    { return missingStates; }
}
