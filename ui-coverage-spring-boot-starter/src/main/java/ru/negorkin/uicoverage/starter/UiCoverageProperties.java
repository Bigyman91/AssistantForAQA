package ru.negorkin.uicoverage.starter;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Map;

/**
 * Configuration properties for the UI coverage library.
 *
 * <p>All keys live under the {@code ui-coverage} prefix, e.g.
 * {@code ui-coverage.enabled=true}.</p>
 */
@ConfigurationProperties(prefix = "ui-coverage")
public class UiCoverageProperties {

    /** Master switch. When {@code false} the autoconfiguration registers no beans. */
    private boolean enabled = true;

    /** Directory where JSON and HTML reports are written. */
    private String outputDir = "target/ui-coverage";

    /** Base URL of the application under test — used to strip the host prefix from live URLs. */
    private String baseUrl = "";

    /** Explicit list of known page templates. */
    private List<String> knownPages = List.of();

    /** Custom URL normalisation patterns of the form "regex -&gt; /template". */
    private List<String> urlPatterns = List.of();

    /** CSS selector used by the DOM scanner to find interactive elements. */
    private String elementSelector = "button,a[href],input,select,textarea,[role=button],[data-testid]";

    /** CSS selectors of elements the DOM scanner should ignore. */
    private List<String> ignoreSelectors = List.of();

    /** When to run a DOM scan: on navigation only, or after every action. */
    private ScanMode scanOn = ScanMode.NAVIGATION;

    /** When {@code true} the element key resolver prefers {@code data-testid} over id. */
    private boolean preferDataTestId = true;

    /** Identifies one run across forked JVMs: raw snapshots with another run id are not merged. */
    private String runId = "";

    private PageObjects pageObjects = new PageObjects();

    /** Manual PageObject className -&gt; URL template overrides (for classes you cannot annotate). */
    private Map<String, String> pages = Map.of();

    private Thresholds thresholds = new Thresholds();

    private Inspector inspector = new Inspector();

    private Report report = new Report();

    private Allure allure = new Allure();

    private Analytics analytics = new Analytics();

    /** Analytics CSV exports to weight coverage by real usage. */
    public static class Analytics {
        private List<String> files = List.of();

        public List<String> getFiles()        { return files; }
        public void   setFiles(List<String> v) { this.files = v; }
    }

    /** Allure integration (ui-coverage-allure). */
    public static class Allure {
        private boolean perTest = true;
        private boolean summary = true;

        public boolean isPerTest()           { return perTest; }
        public void    setPerTest(boolean v)  { this.perTest = v; }
        public boolean isSummary()           { return summary; }
        public void    setSummary(boolean v)  { this.summary = v; }
    }

    /** Visual report options. */
    public static class Report {
        /** Page screenshots with element boxes in report.html (one per page template). */
        private boolean screenshots = true;
        private int screenshotMaxHeight = 8000;
        /** JPEG quality 1..100. */
        private int screenshotQuality = 70;

        public boolean isScreenshots()               { return screenshots; }
        public void    setScreenshots(boolean v)      { this.screenshots = v; }
        public int     getScreenshotMaxHeight()       { return screenshotMaxHeight; }
        public void    setScreenshotMaxHeight(int v)  { this.screenshotMaxHeight = v; }
        public int     getScreenshotQuality()         { return screenshotQuality; }
        public void    setScreenshotQuality(int v)    { this.screenshotQuality = v; }
    }

    // ── nested groups ─────────────────────────────────────────────────────────

    /** Passive inspection: collect page elements with selectors and generate PageObject drafts. */
    public static class Inspector {
        /** Off by default: inspection adds a full-page scan per navigation. */
        private boolean enabled = false;
        /** Output directory; blank → {@code <output-dir>/inspector}. */
        private String outputDir = "";
        /** Package of the generated PageObject classes. */
        private String basePackage = "generated.pages";
        /** Locator style of generated PageObjects: AUTO (CSS, XPath for text/label), CSS or XPATH. */
        private LocatorStyle locatorStyle = LocatorStyle.AUTO;
        /** CSS for elements to collect; blank → interactive elements (engine default). */
        private String elementSelector = "";
        /** CSS of elements to skip. */
        private List<String> ignoreSelectors = List.of();

        public boolean isEnabled()                       { return enabled; }
        public void    setEnabled(boolean v)              { this.enabled = v; }
        public String  getOutputDir()                     { return outputDir; }
        public void    setOutputDir(String v)             { this.outputDir = v; }
        public String  getBasePackage()                   { return basePackage; }
        public void    setBasePackage(String v)           { this.basePackage = v; }
        public LocatorStyle getLocatorStyle()             { return locatorStyle; }
        public void    setLocatorStyle(LocatorStyle v)    { this.locatorStyle = v; }
        public String  getElementSelector()               { return elementSelector; }
        public void    setElementSelector(String v)       { this.elementSelector = v; }
        public List<String> getIgnoreSelectors()          { return ignoreSelectors; }
        public void    setIgnoreSelectors(List<String> v) { this.ignoreSelectors = v; }
    }

    public static class PageObjects {
        private boolean enabled = true;
        private List<String> scanPaths = List.of();
        private List<String> basePackages = List.of();
        private boolean followInheritance = true;
        private int maxInheritanceDepth = 5;
        private boolean warnOnUnannotated = true;

        public boolean isEnabled()                  { return enabled; }
        public void   setEnabled(boolean v)          { this.enabled = v; }
        public List<String> getScanPaths()           { return scanPaths; }
        public void   setScanPaths(List<String> v)   { this.scanPaths = v; }
        public List<String> getBasePackages()        { return basePackages; }
        public void   setBasePackages(List<String> v){ this.basePackages = v; }
        public boolean isFollowInheritance()         { return followInheritance; }
        public void   setFollowInheritance(boolean v){ this.followInheritance = v; }
        public int    getMaxInheritanceDepth()       { return maxInheritanceDepth; }
        public void   setMaxInheritanceDepth(int v)  { this.maxInheritanceDepth = v; }
        public boolean isWarnOnUnannotated()         { return warnOnUnannotated; }
        public void   setWarnOnUnannotated(boolean v){ this.warnOnUnannotated = v; }
    }

    public static class Thresholds {
        private double pages = 0.0;
        private double elements = 0.0;
        private boolean failOnThreshold = false;
        private boolean noRegression = false;
        private String baseline = "";

        public double getPages()                  { return pages; }
        public void   setPages(double v)           { this.pages = v; }
        public double getElements()               { return elements; }
        public void   setElements(double v)        { this.elements = v; }
        public boolean isFailOnThreshold()         { return failOnThreshold; }
        public void   setFailOnThreshold(boolean v){ this.failOnThreshold = v; }
        public boolean isNoRegression()            { return noRegression; }
        public void   setNoRegression(boolean v)   { this.noRegression = v; }
        public String getBaseline()                { return baseline; }
        public void   setBaseline(String v)        { this.baseline = v; }
    }

    public enum ScanMode { NAVIGATION, EVERY_ACTION }

    public enum LocatorStyle { AUTO, CSS, XPATH }

    // ── getters / setters ─────────────────────────────────────────────────────

    public boolean isEnabled()                       { return enabled; }
    public void   setEnabled(boolean v)               { this.enabled = v; }
    public String getOutputDir()                      { return outputDir; }
    public void   setOutputDir(String v)              { this.outputDir = v; }
    public String getBaseUrl()                        { return baseUrl; }
    public void   setBaseUrl(String v)                { this.baseUrl = v; }
    public List<String> getKnownPages()               { return knownPages; }
    public void   setKnownPages(List<String> v)       { this.knownPages = v; }
    public List<String> getUrlPatterns()              { return urlPatterns; }
    public void   setUrlPatterns(List<String> v)       { this.urlPatterns = v; }
    public String getElementSelector()                { return elementSelector; }
    public void   setElementSelector(String v)         { this.elementSelector = v; }
    public List<String> getIgnoreSelectors()         { return ignoreSelectors; }
    public void   setIgnoreSelectors(List<String> v)  { this.ignoreSelectors = v; }
    public ScanMode getScanOn()                       { return scanOn; }
    public void   setScanOn(ScanMode v)               { this.scanOn = v; }
    public boolean isPreferDataTestId()               { return preferDataTestId; }
    public void   setPreferDataTestId(boolean v)      { this.preferDataTestId = v; }
    public String getRunId()                          { return runId; }
    public void   setRunId(String v)                  { this.runId = v; }
    public PageObjects getPageObjects()               { return pageObjects; }
    public void   setPageObjects(PageObjects v)       { this.pageObjects = v; }
    public Map<String, String> getPages()             { return pages; }
    public void   setPages(Map<String, String> v)     { this.pages = v; }
    public Thresholds getThresholds()                 { return thresholds; }
    public void   setThresholds(Thresholds v)         { this.thresholds = v; }
    public Inspector getInspector()                   { return inspector; }
    public Report getReport()                         { return report; }
    public Allure getAllure()                         { return allure; }
    public Analytics getAnalytics()                   { return analytics; }
    public void   setAnalytics(Analytics v)           { this.analytics = v; }
    public void   setAllure(Allure v)                 { this.allure = v; }
    public void   setReport(Report v)                 { this.report = v; }
    public void   setInspector(Inspector v)           { this.inspector = v; }

    /** The Spring-independent configuration the {@code UiCoverage} facade is built from. */
    public ru.negorkin.uicoverage.selenide.runtime.UiCoverageConfig toConfig() {
        var c = new ru.negorkin.uicoverage.selenide.runtime.UiCoverageConfig();
        c.enabled          = enabled;
        c.outputDir        = outputDir;
        c.baseUrl          = baseUrl;
        c.knownPages       = new java.util.ArrayList<>(knownPages);
        c.urlPatterns      = new java.util.ArrayList<>(urlPatterns);
        c.elementSelector  = elementSelector;
        c.ignoreSelectors  = new java.util.ArrayList<>(ignoreSelectors);
        c.scanOn           = ru.negorkin.uicoverage.selenide.runtime.UiCoverageConfig.ScanMode.valueOf(scanOn.name());
        c.preferDataTestId = preferDataTestId;
        c.runId            = runId;
        c.pages            = new java.util.LinkedHashMap<>(pages);

        c.pageObjects.enabled             = pageObjects.isEnabled();
        c.pageObjects.scanPaths           = new java.util.ArrayList<>(pageObjects.getScanPaths());
        c.pageObjects.basePackages        = new java.util.ArrayList<>(pageObjects.getBasePackages());
        c.pageObjects.followInheritance   = pageObjects.isFollowInheritance();
        c.pageObjects.maxInheritanceDepth = pageObjects.getMaxInheritanceDepth();
        c.pageObjects.warnOnUnannotated   = pageObjects.isWarnOnUnannotated();

        c.thresholds.pages           = thresholds.getPages();
        c.thresholds.elements        = thresholds.getElements();
        c.thresholds.failOnThreshold = thresholds.isFailOnThreshold();
        c.thresholds.noRegression    = thresholds.isNoRegression();
        c.thresholds.baseline        = thresholds.getBaseline();

        c.inspector.enabled         = inspector.isEnabled();
        c.inspector.outputDir       = inspector.getOutputDir();
        c.inspector.basePackage     = inspector.getBasePackage();
        c.inspector.locatorStyle    = ru.negorkin.uicoverage.selenide.runtime.UiCoverageConfig.LocatorStyle
                .valueOf(inspector.getLocatorStyle().name());
        c.inspector.elementSelector = inspector.getElementSelector();
        c.inspector.ignoreSelectors = new java.util.ArrayList<>(inspector.getIgnoreSelectors());

        c.report.screenshots         = report.isScreenshots();
        c.report.screenshotMaxHeight = report.getScreenshotMaxHeight();
        c.report.screenshotQuality   = report.getScreenshotQuality();

        c.allure.perTest = allure.isPerTest();
        c.allure.summary = allure.isSummary();
        c.analytics.files = new java.util.ArrayList<>(analytics.getFiles());
        return c;
    }
}
