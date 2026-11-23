package ru.negorkin.uicoverage.core.report;

import ru.negorkin.uicoverage.core.model.CoverageEntry;
import ru.negorkin.uicoverage.core.model.InteractionType;
import ru.negorkin.uicoverage.core.model.Origin;

import java.util.List;

/** Immutable data for a single page's coverage. */
public final class PageCoverage {

    private final String pageKey;
    private final int    totalElements;
    private final int    interactedCount;
    private final int    verifiedCount;
    private final int    pageObjectOnlyUntouched;
    private final int    ghostCount;
    private final int    neverInDomCount;
    private final List<ElementCoverage> elements;
    private final List<String> tests;   // tests that opened the page
    private ru.negorkin.uicoverage.core.model.PageScreenshot screenshot;

    public PageCoverage(String pageKey, List<CoverageEntry> entries) {
        this(pageKey, entries, List.of());
    }

    public PageCoverage(String pageKey, List<CoverageEntry> entries, List<String> tests) {
        this.tests = List.copyOf(tests);
        this.pageKey = pageKey;

        int interacted = 0, verified = 0, poUntouched = 0, ghost = 0, neverDom = 0;
        List<ElementCoverage> elems = new java.util.ArrayList<>();

        for (CoverageEntry e : entries) {
            elems.add(new ElementCoverage(e));
            if (e.getMaxInteraction() != null && e.getMaxInteraction().isAtLeast(InteractionType.INTERACTED)) interacted++;
            if (e.getMaxInteraction() != null && e.getMaxInteraction().isAtLeast(InteractionType.VERIFIED))  verified++;
            if (e.isUncoveredDeclared()) poUntouched++;
            if (e.isGhost())             ghost++;
            if (e.isNeverInDom())        neverDom++;
        }

        this.totalElements           = entries.size();
        this.interactedCount         = interacted;
        this.verifiedCount           = verified;
        this.pageObjectOnlyUntouched = poUntouched;
        this.ghostCount              = ghost;
        this.neverInDomCount         = neverDom;
        this.elements                = List.copyOf(elems);
    }

    public String  getPageKey()                 { return pageKey; }
    public int     getTotalElements()           { return totalElements; }
    public int     getInteractedCount()         { return interactedCount; }
    public int     getVerifiedCount()           { return verifiedCount; }
    public int     getPageObjectOnlyUntouched() { return pageObjectOnlyUntouched; }
    public int     getGhostCount()              { return ghostCount; }
    public int     getNeverInDomCount()         { return neverInDomCount; }
    public List<ElementCoverage> getElements()  { return elements; }
    public List<String> getTests()              { return tests; }
    public ru.negorkin.uicoverage.core.model.PageScreenshot getScreenshot() { return screenshot; }
    PageCoverage withScreenshot(ru.negorkin.uicoverage.core.model.PageScreenshot s) { this.screenshot = s; return this; }

    public double interactionPercent() {
        return totalElements == 0 ? 0.0 : (interactedCount * 100.0) / totalElements;
    }
    public double verificationPercent() {
        return totalElements == 0 ? 0.0 : (verifiedCount * 100.0) / totalElements;
    }
}
