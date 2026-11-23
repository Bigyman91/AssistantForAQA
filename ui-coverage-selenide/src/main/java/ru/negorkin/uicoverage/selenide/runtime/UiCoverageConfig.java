package ru.negorkin.uicoverage.selenide.runtime;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * All settings of the library, independent of Spring.
 *
 * <p>Loaded by {@link UiCoverageConfigLoader} from {@code ui-coverage.yml} / {@code ui-coverage.properties}
 * on the classpath and {@code -Dui-coverage.*} system properties; the Spring starter builds it from
 * {@code UiCoverageProperties}. Keys are kebab-case under the {@code ui-coverage} prefix.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class UiCoverageConfig {

    public enum ScanMode { NAVIGATION, EVERY_ACTION }

    /** Locator style of generated PageObjects. */
    public enum LocatorStyle {
        /** CSS, XPath where it identifies the element by text/label and CSS is only structural. */
        AUTO,
        /** Only {@code $(css)} / {@code $$(css)}; XPath only when there is no CSS locator at all. */
        CSS,
        /** Only {@code $x(xpath)} / {@code $$x(xpath)}; Shadow DOM stays {@code shadowCss}. */
        XPATH;

        @com.fasterxml.jackson.annotation.JsonCreator
        public static LocatorStyle parse(String value) {
            if (value == null || value.isBlank()) return AUTO;
            try {
                return valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("locator-style must be auto, css or xpath, got " + value);
            }
        }
    }

    /** Master switch. */
    public boolean enabled = true;
    /** Directory for report.json / report.html / raw snapshots. */
    @JsonProperty("output-dir")
    public String outputDir = "target/ui-coverage";
    /** Base URL of the application — its path prefix is stripped from live URLs. */
    @JsonProperty("base-url")
    public String baseUrl = "";
    @JsonProperty("known-pages") @JsonDeserialize(using = StringListDeserializer.class)
    public List<String> knownPages = new ArrayList<>();
    /** "regex -> /template" rules; use indexed keys in .properties if a regex contains commas. */
    @JsonProperty("url-patterns") @JsonDeserialize(using = StringListDeserializer.class)
    public List<String> urlPatterns = new ArrayList<>();
    @JsonProperty("element-selector")
    public String elementSelector = "button,a[href],input,select,textarea,[role=button],[data-testid]";
    @JsonProperty("ignore-selectors") @JsonDeserialize(using = StringListDeserializer.class)
    public List<String> ignoreSelectors = new ArrayList<>();
    @JsonProperty("scan-on")
    public ScanMode scanOn = ScanMode.NAVIGATION;
    @JsonProperty("prefer-data-testid") @JsonAlias("prefer-data-test-id")
    public boolean preferDataTestId = true;
    /** Identifies one test run across forked JVMs: raw snapshots of other runs are not merged. */
    @JsonProperty("run-id")
    public String runId = "";
    @JsonProperty("page-objects")
    public PageObjects pageObjects = new PageObjects();
    /** PageObject class (simple or qualified name) → URL template, for classes you cannot annotate. */
    public Map<String, String> pages = new LinkedHashMap<>();
    public Thresholds thresholds = new Thresholds();
    public Inspector inspector = new Inspector();
    public Report report = new Report();
    public Allure allure = new Allure();
    public Analytics analytics = new Analytics();

    /** Real usage: analytics CSV exports (Yandex Metrica, GA4, Matomo, or page,views / element,clicks). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Analytics {
        @JsonDeserialize(using = StringListDeserializer.class)
        public List<String> files = new ArrayList<>();
    }

    /** Used when ui-coverage-allure (and Allure 2.x) is on the classpath. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Allure {
        /** Attach "UI coverage" (elements the test touched) to every test result. */
        @JsonProperty("per-test")
        public boolean perTest = true;
        /** Add a "UI coverage report" result with report.html attached when the run finishes. */
        public boolean summary = true;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Report {
        /** Page screenshots with element boxes in report.html (one per page template). */
        public boolean screenshots = true;
        @JsonProperty("screenshot-max-height")
        public int screenshotMaxHeight = 8000;
        /** JPEG quality 1..100. */
        @JsonProperty("screenshot-quality")
        public int screenshotQuality = 70;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PageObjects {
        public boolean enabled = true;
        @JsonProperty("scan-paths") @JsonDeserialize(using = StringListDeserializer.class)
        public List<String> scanPaths = new ArrayList<>();
        @JsonProperty("base-packages") @JsonDeserialize(using = StringListDeserializer.class)
        public List<String> basePackages = new ArrayList<>();
        @JsonProperty("follow-inheritance")
        public boolean followInheritance = true;
        @JsonProperty("max-inheritance-depth")
        public int maxInheritanceDepth = 5;
        @JsonProperty("warn-on-unannotated")
        public boolean warnOnUnannotated = true;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Thresholds {
        public double pages = 0;
        public double elements = 0;
        @JsonProperty("fail-on-threshold")
        public boolean failOnThreshold = false;
        /** Fail when coverage got worse than {@link #baseline} (lost coverage or lower weighted interaction). */
        @JsonProperty("no-regression")
        public boolean noRegression = false;
        /** Baseline report.json to compare with (e.g. from the main branch); missing file → no comparison. */
        public String baseline = "";
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Inspector {
        public boolean enabled = false;
        /** Blank → {@code <output-dir>/inspector}. */
        @JsonProperty("output-dir")
        public String outputDir = "";
        @JsonProperty("base-package")
        public String basePackage = "generated.pages";
        /** Locator style of generated PageObjects: AUTO (default), CSS or XPATH. */
        @JsonProperty("locator-style")
        public LocatorStyle locatorStyle = LocatorStyle.AUTO;
        /** Blank → engine default (interactive elements). */
        @JsonProperty("element-selector")
        public String elementSelector = "";
        @JsonProperty("ignore-selectors") @JsonDeserialize(using = StringListDeserializer.class)
        public List<String> ignoreSelectors = new ArrayList<>();
    }

    public String inspectorOutputDir() {
        return inspector.outputDir == null || inspector.outputDir.isBlank()
                ? outputDir + "/inspector" : inspector.outputDir;
    }
}
