package ru.negorkin.uicoverage.core.report;

import ru.negorkin.uicoverage.core.model.CoverageEntry;
import ru.negorkin.uicoverage.core.model.SelectorType;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Full coverage report produced by {@link CoverageCalculator}. */
public final class CoverageReport {

    private final Instant        generatedAt;
    private final Summary        summary;
    private final List<PageCoverage> pages;
    private final List<ElementCoverage> weakElements;
    /** PageObject classes with Selenide fields but no @Page / @Fragment / pages: mapping. */
    private final List<String>   unmappedPageObjects;
    /** Per test: pages opened and elements touched. */
    private final List<TestCoverage> tests;
    /** PageObject quality hints. */
    private final List<QualityHint> quality;
    /** Coverage weighted by real usage (analytics), or null when no analytics were given. */
    private final ru.negorkin.uicoverage.core.analytics.UsageReport usage;

    public CoverageReport(Instant generatedAt, Summary summary,
                          List<PageCoverage> pages,
                          List<ElementCoverage> weakElements) {
        this(generatedAt, summary, pages, weakElements, List.of());
    }

    public CoverageReport(Instant generatedAt, Summary summary,
                          List<PageCoverage> pages,
                          List<ElementCoverage> weakElements,
                          List<TestCoverage> tests) {
        this(generatedAt, summary, pages, weakElements, tests, List.of());
    }

    public CoverageReport(Instant generatedAt, Summary summary,
                          List<PageCoverage> pages,
                          List<ElementCoverage> weakElements,
                          List<TestCoverage> tests,
                          List<QualityHint> quality) {
        this.quality      = List.copyOf(quality);
        this.usage        = null;
        this.generatedAt  = generatedAt;
        this.summary      = summary;
        this.pages        = List.copyOf(pages);
        this.weakElements = List.copyOf(weakElements);
        this.unmappedPageObjects = List.of();
        this.tests        = List.copyOf(tests);
    }

    private CoverageReport(CoverageReport base, ru.negorkin.uicoverage.core.analytics.UsageReport usage) {
        this.generatedAt  = base.generatedAt;
        this.summary      = base.summary;
        this.pages        = base.pages;
        this.weakElements = base.weakElements;
        this.unmappedPageObjects = base.unmappedPageObjects;
        this.tests        = base.tests;
        this.quality      = base.quality;
        this.usage        = usage;
    }

    /** Same report with usage weights from analytics. */
    public CoverageReport withUsage(ru.negorkin.uicoverage.core.analytics.UsageReport usage) {
        return new CoverageReport(this, usage);
    }

    private CoverageReport(CoverageReport base, List<String> unmapped) {
        this.generatedAt  = base.generatedAt;
        this.summary      = base.summary;
        this.pages        = base.pages;
        this.weakElements = base.weakElements;
        this.unmappedPageObjects = List.copyOf(unmapped);
        this.tests        = base.tests;
        this.quality      = base.quality;
        this.usage        = base.usage;
    }

    /** Same report listing PageObject classes that could not be mapped to a page. */
    public CoverageReport withUnmappedPageObjects(List<String> unmapped) {
        return new CoverageReport(this, unmapped == null ? List.of() : unmapped);
    }

    public Instant           getGeneratedAt()  { return generatedAt; }
    public Summary           getSummary()      { return summary; }
    public List<PageCoverage> getPages()       { return pages; }
    public List<ElementCoverage> getWeakElements() { return weakElements; }
    public List<String>      getUnmappedPageObjects() { return unmappedPageObjects; }
    public List<TestCoverage> getTests()       { return tests; }
    public List<QualityHint> getQuality()      { return quality; }
    public ru.negorkin.uicoverage.core.analytics.UsageReport getUsage() { return usage; }

    // ── Summary ───────────────────────────────────────────────────────────────

    public static final class Summary {
        private final int    totalPages;
        private final int    visitedPages;
        private final int    totalDeclared;
        private final int    totalObserved;
        private final int    touched;
        private final int    untouchedDeclared;
        private final int    ghostObserved;
        private final int    declaredNeverInDom;
        private final double pagesCoveragePercent;
        private final double interactionPercent;
        private final double verificationPercent;
        /** Interacted elements / all elements, over all pages (the plain average above weights pages equally). */
        private final double interactionPercentWeighted;
        private final double verificationPercentWeighted;
        /** Expected states ({@code @UiElement(states)}) and how many of them tests observed. */
        private final int    statesExpected;
        private final int    statesCovered;

        public Summary(int totalPages, int visitedPages,
                       int totalDeclared, int totalObserved,
                       int touched, int untouchedDeclared,
                       int ghostObserved, int declaredNeverInDom,
                       double pagesCoveragePercent,
                       double interactionPercent,
                       double verificationPercent,
                       double interactionPercentWeighted,
                       double verificationPercentWeighted) {
            this(totalPages, visitedPages, totalDeclared, totalObserved, touched, untouchedDeclared, ghostObserved,
                 declaredNeverInDom, pagesCoveragePercent, interactionPercent, verificationPercent,
                 interactionPercentWeighted, verificationPercentWeighted, 0, 0);
        }

        public Summary(int totalPages, int visitedPages,
                       int totalDeclared, int totalObserved,
                       int touched, int untouchedDeclared,
                       int ghostObserved, int declaredNeverInDom,
                       double pagesCoveragePercent,
                       double interactionPercent,
                       double verificationPercent,
                       double interactionPercentWeighted,
                       double verificationPercentWeighted,
                       int statesExpected,
                       int statesCovered) {
            this.statesExpected = statesExpected;
            this.statesCovered  = statesCovered;
            this.totalPages            = totalPages;
            this.visitedPages          = visitedPages;
            this.totalDeclared         = totalDeclared;
            this.totalObserved         = totalObserved;
            this.touched               = touched;
            this.untouchedDeclared     = untouchedDeclared;
            this.ghostObserved         = ghostObserved;
            this.declaredNeverInDom    = declaredNeverInDom;
            this.pagesCoveragePercent  = pagesCoveragePercent;
            this.interactionPercent    = interactionPercent;
            this.verificationPercent   = verificationPercent;
            this.interactionPercentWeighted  = interactionPercentWeighted;
            this.verificationPercentWeighted = verificationPercentWeighted;
        }

        public int    getTotalPages()           { return totalPages; }
        public int    getVisitedPages()         { return visitedPages; }
        public int    getTotalDeclared()        { return totalDeclared; }
        public int    getTotalObserved()        { return totalObserved; }
        public int    getTouched()              { return touched; }
        public int    getUntouchedDeclared()    { return untouchedDeclared; }
        public int    getGhostObserved()        { return ghostObserved; }
        public int    getDeclaredNeverInDom()   { return declaredNeverInDom; }
        public double getPagesCoveragePercent() { return pagesCoveragePercent; }
        public double getInteractionPercent()   { return interactionPercent; }
        public double getVerificationPercent()  { return verificationPercent; }
        public double getInteractionPercentWeighted()  { return interactionPercentWeighted; }
        public double getVerificationPercentWeighted() { return verificationPercentWeighted; }
        public int    getStatesExpected()       { return statesExpected; }
        public int    getStatesCovered()        { return statesCovered; }
        public double getStatesPercent() {
            return statesExpected == 0 ? 0.0 : Math.round(statesCovered * 1000.0 / statesExpected) / 10.0;
        }
    }
}
