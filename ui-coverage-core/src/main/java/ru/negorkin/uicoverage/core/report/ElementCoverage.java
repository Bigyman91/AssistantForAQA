package ru.negorkin.uicoverage.core.report;

import ru.negorkin.uicoverage.core.model.CoverageEntry;
import ru.negorkin.uicoverage.core.model.Origin;

import java.util.Set;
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
    private final String      state;              // COVERED | UNCOVERED_DECLARED | GHOST | NEVER_IN_DOM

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
    }

    private static String resolveState(CoverageEntry e) {
        if (e.isGhost())             return "GHOST";
        if (e.isNeverInDom())        return "NEVER_IN_DOM";
        if (e.isUncoveredDeclared()) return "UNCOVERED_DECLARED";
        return "COVERED";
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
}
