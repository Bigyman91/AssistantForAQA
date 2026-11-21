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
        if (origin == Origin.DOM_SCAN && firstSeenDom == null) {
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
    public Set<Origin>       getOrigins()          { return Set.copyOf(origins); }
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

    // ── coverage state ───────────────────────────────────────────────────────

    public boolean isInPageObject() { return origins.contains(Origin.PAGE_OBJECT); }
    public boolean isInDom()        { return origins.contains(Origin.DOM_SCAN); }

    /** PageObject declares element, but no test touched it. */
    public boolean isUncoveredDeclared() { return isInPageObject() && !touched; }

    /** Test touched it but no PageObject declares it. */
    public boolean isGhost() { return !isInPageObject() && isInDom() && touched; }

    /** PageObject declares it, but it never appeared in DOM during the run. */
    public boolean isNeverInDom() { return isInPageObject() && !isInDom(); }

    @Override
    public String toString() {
        return "CoverageEntry{key=" + key + ", origins=" + origins
                + ", touched=" + touched + "}";
    }
}
