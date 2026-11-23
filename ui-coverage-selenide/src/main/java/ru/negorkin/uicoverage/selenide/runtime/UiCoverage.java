package ru.negorkin.uicoverage.selenide.runtime;

import com.codeborne.selenide.WebDriverRunner;
import org.openqa.selenium.support.events.WebDriverListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.inventory.CoverageRecorder;
import ru.negorkin.uicoverage.core.inventory.PageObjectRegistry;
import ru.negorkin.uicoverage.core.merge.InventorySnapshot;
import ru.negorkin.uicoverage.core.merge.Snapshots;
import ru.negorkin.uicoverage.core.normalize.ElementKeyResolver;
import ru.negorkin.uicoverage.core.normalize.UrlNormalizer;
import ru.negorkin.uicoverage.core.report.*;
import ru.negorkin.uicoverage.selenide.dom.DomInventoryScanner;
import ru.negorkin.uicoverage.selenide.engine.SelectorEngine;
import ru.negorkin.uicoverage.selenide.lifecycle.RunFinishedListener;
import ru.negorkin.uicoverage.selenide.listener.CoverageWebDriverListener;
import ru.negorkin.uicoverage.selenide.listener.SelenideCommandContext;
import ru.negorkin.uicoverage.selenide.listener.SelenideCoverageListener;
import ru.negorkin.uicoverage.selenide.pageobject.JavaParserPageObjectScanner;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The library, assembled from a {@link UiCoverageConfig} — one object that test-runner integrations
 * (TestNG, JUnit 5) and the Spring starter drive:
 *
 * <pre>
 * start()              PageObject scan (once) + WebDriver listeners registration (once)
 * testStarted(id)      per test, on the test thread (Selenide listeners are thread-local)
 * testFinished()
 * finish()             report.json / report.html, run-finished listeners, thresholds
 * </pre>
 *
 * <p>One instance per JVM: {@link #forTestRun()} creates it from {@code ui-coverage.yml} /
 * {@code -Dui-coverage.*}, unless the Spring starter is present — then the starter
 * {@link #install installs} the instance it builds from {@code application.yml}.</p>
 */
public final class UiCoverage {

    private static final Logger LOG = LoggerFactory.getLogger(UiCoverage.class);

    static final String SPRING_STARTER = "ru.negorkin.uicoverage.starter.UiCoverageAutoConfiguration";

    private static volatile UiCoverage installed;
    private static volatile boolean disabled;

    private final UiCoverageConfig           config;
    private final CoverageInventory          inventory  = new CoverageInventory();
    private final PageObjectRegistry         registry   = new PageObjectRegistry();
    private final SelectorEngine             engine     = new SelectorEngine();
    private final UrlNormalizer              normalizer;
    private final ElementKeyResolver         resolver;
    private final DomInventoryScanner        domScanner;
    private final CoverageWebDriverListener  webDriverListener;
    private final CoverageCalculator         calculator;
    private final JsonReportWriter           jsonWriter;
    private final HtmlReportWriter           htmlWriter;
    private final CoverageThresholdChecker   thresholdChecker;
    private final JavaParserPageObjectScanner pageObjectScanner;   // null when not configured

    private final List<WebDriverListener>  extraListeners = new CopyOnWriteArrayList<>();
    private final List<RunFinishedListener> runListeners  = new CopyOnWriteArrayList<>();
    private final Map<Class<?>, Object>     attachments   = new ConcurrentHashMap<>();

    /** This JVM's raw snapshot file name (stable, so repeated finish() calls overwrite it). */
    private final String snapshotFile = ProcessHandle.current().pid() + "-" + UUID.randomUUID() + ".json";

    private volatile CoverageReport lastReport;

    private boolean pageObjectsScanned;
    private boolean listenersRegistered;

    private UiCoverage(UiCoverageConfig config) {
        this.config     = config;
        this.normalizer = new UrlNormalizer(config.baseUrl, config.urlPatterns, config.knownPages);
        this.resolver   = new ElementKeyResolver(config.preferDataTestId);
        this.domScanner = new DomInventoryScanner(inventory, resolver, config.elementSelector,
                config.ignoreSelectors, engine, registry);
        this.webDriverListener = new CoverageWebDriverListener(inventory, normalizer, domScanner);
        this.webDriverListener.setScanEveryAction(config.scanOn == UiCoverageConfig.ScanMode.EVERY_ACTION);
        if (config.report.screenshots) {
            this.webDriverListener.setScreenshots(new ru.negorkin.uicoverage.selenide.dom.PageScreenshotTaker(
                    Path.of(config.outputDir, "screenshots"), config.report.screenshotMaxHeight,
                    config.report.screenshotQuality));
        }
        this.calculator = new CoverageCalculator(
                config.knownPages.stream().map(p -> normalizer.normalizeTemplate(p).getTemplate()).toList());
        this.jsonWriter = new JsonReportWriter(Path.of(config.outputDir));
        this.htmlWriter = new HtmlReportWriter(Path.of(config.outputDir));
        this.thresholdChecker = new CoverageThresholdChecker(
                config.thresholds.pages, config.thresholds.elements, config.thresholds.failOnThreshold);

        UiCoverageConfig.PageObjects po = config.pageObjects;
        this.pageObjectScanner = po.enabled && !po.scanPaths.isEmpty()
                ? new JavaParserPageObjectScanner(po.scanPaths.stream().map(Path::of).toList(), po.basePackages,
                        po.followInheritance, po.maxInheritanceDepth, config.pages, normalizer, inventory, registry)
                : null;
        if (pageObjectScanner != null) pageObjectScanner.setWarnOnUnannotated(po.warnOnUnannotated);
    }

    // ── lifecycle of the global instance ─────────────────────────────────────

    /** Build an instance and let {@link UiCoverageExtension}s contribute to it. Not installed. */
    public static UiCoverage create(UiCoverageConfig config) {
        UiCoverage coverage = new UiCoverage(config);
        for (UiCoverageExtension ext : ServiceLoader.load(UiCoverageExtension.class, UiCoverage.class.getClassLoader())) {
            ext.contribute(coverage);
        }
        return coverage;
    }

    /** Make {@code coverage} the JVM-wide instance (the Spring starter does this). */
    public static synchronized void install(UiCoverage coverage) {
        installed = coverage;
        disabled = false;
    }

    public static Optional<UiCoverage> current() {
        return Optional.ofNullable(installed);
    }

    /**
     * Instance for a test-runner integration, or {@code null} if coverage is off — or not yet
     * available because the Spring starter is present and its context has not started.
     */
    public static synchronized UiCoverage forTestRun() {
        if (installed != null) return installed;
        if (disabled || isSpringManaged()) return null;
        UiCoverageConfig cfg = UiCoverageConfigLoader.load();
        if (!cfg.enabled) {
            disabled = true;
            LOG.info("[UiCoverage] Disabled by configuration.");
            return null;
        }
        installed = create(cfg);
        return installed;
    }

    /** For tests of the library itself. */
    public static synchronized void resetForTests() {
        installed = null;
        disabled = false;
    }

    static boolean isSpringManaged() {
        try {
            Class.forName(SPRING_STARTER, false, UiCoverage.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    // ── run lifecycle ─────────────────────────────────────────────────────────

    /** PageObject scan, once. Returns the number of fields added by this call. */
    public synchronized int scanPageObjects() {
        if (pageObjectsScanned || pageObjectScanner == null) return 0;
        pageObjectsScanned = true;
        try {
            return pageObjectScanner.scan();
        } catch (Exception e) {
            LOG.warn("[UiCoverage] PageObject scan failed: {}", e.getMessage());
            return 0;
        }
    }

    /** PageObject scan + WebDriver listener registration; idempotent. */
    public synchronized void start() {
        scanPageObjects();
        if (listenersRegistered) return;
        listenersRegistered = true;
        if (safeHasDriver()) {
            LOG.warn("[UiCoverage] A WebDriver was already open when coverage started: it is not tracked. "
                    + "Interactions are recorded from the next driver Selenide creates.");
        }
        WebDriverRunner.addListener(webDriverListener);
        extraListeners.forEach(WebDriverRunner::addListener);
        SelenideCommandContext.onCommandEnd(webDriverListener::commandFinished);
        LOG.info("[UiCoverage] Tracking started ({} PageObject fields).", registry.all().size());
    }

    /** Call on the thread that runs the test. */
    public void testStarted(String testId) {
        start();
        SelenideCoverageListener.register();
        SelenideCommandContext.reset();
        CoverageRecorder.setCurrentTest(testId);
    }

    public void testFinished() {
        CoverageRecorder.clearCurrentTest();
        SelenideCommandContext.reset();
    }

    /**
     * Write the report (cumulative — may be called once per suite), notify run-finished listeners,
     * then check thresholds.
     *
     * <p>With {@code ui-coverage.run-id} set (forked JVMs), this JVM's raw snapshot goes to
     * {@code <output-dir>/raw/} and the report is built from all snapshots of the run, under a file
     * lock — the fork that finishes last writes the complete report. Thresholds are then only logged:
     * an early fork sees partial data; enforce them with {@code MergeReports} after all forks.</p>
     *
     * @return the report, or null if it could not be built (the error is logged, the run is not affected)
     * @throws CoverageThresholdException when thresholds are violated and {@code fail-on-threshold} is set
     *                                    (not in forked mode)
     */
    public synchronized CoverageReport finish() {
        boolean forked = !config.runId.isBlank();
        CoverageReport report;
        try {
            report = forked ? mergedReport()
                    : writeReport(calculator.calculate(inventory).withUnmappedPageObjects(unmappedPageObjects()));
        } catch (RuntimeException e) {
            // a bug in coverage must never break the test run — only thresholds may fail the build
            LOG.error("[UiCoverage] Coverage report could not be built", e);
            return null;
        }
        lastReport = report;

        for (RunFinishedListener l : runListeners) {
            try {
                l.onRunFinished();
            } catch (Exception e) {
                LOG.error("[UiCoverage] {} failed on run finish: {}", l.getClass().getSimpleName(), e.toString());
            }
        }
        if (forked) {
            String verdict = new CoverageThresholdChecker(config.thresholds.pages, config.thresholds.elements, false)
                    .check(report);
            LOG.info("[UiCoverage] {} (run {}: thresholds are enforced by MergeReports after all forks)",
                    verdict, config.runId);
        } else {
            LOG.info("[UiCoverage] {}", thresholdChecker.check(report));   // throws on violation
            if (!config.thresholds.baseline.isBlank()) {
                Path baseline = Path.of(config.thresholds.baseline);
                var diff = ru.negorkin.uicoverage.core.diff.RegressionGate.check(baseline,
                        Path.of(config.outputDir, "report.json"), config.thresholds.noRegression);   // throws on regression
                if (diff.isPresent()) LOG.info("[UiCoverage] {}", diff.get().toText());
                else LOG.warn("[UiCoverage] Baseline {} not found — no regression check.", baseline);
            }
        }
        return report;
    }

    private CoverageReport mergedReport() {
        Path raw = Path.of(config.outputDir).resolve(Snapshots.RAW_DIR);
        return Snapshots.withLock(raw, () -> {
            Snapshots.write(Snapshots.of(inventory, config.runId, config.knownPages.size(),
                    config.thresholds.pages, config.thresholds.elements, config.thresholds.failOnThreshold,
                    unmappedPageObjects(), config.thresholds.noRegression, config.thresholds.baseline,
                    config.knownPages.stream().map(p -> normalizer.normalizeTemplate(p).getTemplate()).toList(),
                    config.analytics.files, config.baseUrl, config.urlPatterns),
                    raw.resolve(snapshotFile));
            List<InventorySnapshot> all = Snapshots.readAll(raw, config.runId);
            LOG.info("[UiCoverage] Run {}: merging {} snapshot(s).", config.runId, all.size());
            return writeReport(calculator.calculate(Snapshots.merge(all))
                    .withUnmappedPageObjects(Snapshots.unmapped(all)));
        });
    }

    /** Weight the report with analytics, if configured; a broken analytics file only logs a warning. */
    private CoverageReport withUsage(CoverageReport report) {
        if (config.analytics.files.isEmpty()) return report;
        try {
            var data = ru.negorkin.uicoverage.core.analytics.UsageCsvReader.readAll(
                    config.analytics.files.stream().map(Path::of).toList());
            var usage = ru.negorkin.uicoverage.core.analytics.UsageWeights.compute(report, data, normalizer);
            LOG.info("[UiCoverage] Coverage weighted by usage: {}% ({} pages, {} elements from analytics)",
                    usage.weightedInteraction(), usage.pages().size(), usage.elements().size());
            return report.withUsage(usage);
        } catch (RuntimeException e) {
            LOG.warn("[UiCoverage] Analytics not applied: {}", e.getMessage());
            return report;
        }
    }

    private List<String> unmappedPageObjects() {
        return pageObjectScanner == null ? List.of() : pageObjectScanner.unmappedClasses();
    }

    private CoverageReport writeReport(CoverageReport report) {
        report = withUsage(report);
        try {
            LOG.info("[UiCoverage] JSON report: {}", jsonWriter.write(report).toAbsolutePath());
            LOG.info("[UiCoverage] HTML report: {}", htmlWriter.write(report).toAbsolutePath());
            ru.negorkin.uicoverage.core.impact.ElementTestMap.of(report).write(Path.of(config.outputDir));
            CoverageReport.Summary s = report.getSummary();
            LOG.info(String.format(
                    "[UiCoverage] Pages: %.1f%% | Interaction: %.1f%% | Verification: %.1f%% | Untouched PO: %d | Ghosts: %d",
                    s.getPagesCoveragePercent(), s.getInteractionPercent(), s.getVerificationPercent(),
                    s.getUntouchedDeclared(), s.getGhostObserved()));
        } catch (Exception e) {
            LOG.error("[UiCoverage] Error writing coverage report: {}", e.toString());
        }
        return report;
    }

    // ── extension points ──────────────────────────────────────────────────────

    public void addWebDriverListener(WebDriverListener listener) {
        extraListeners.add(listener);
    }

    public void addRunFinishedListener(RunFinishedListener listener) {
        runListeners.add(listener);
    }

    public <T> void attach(Class<T> type, T value) {
        attachments.put(type, value);
    }

    public <T> Optional<T> attachment(Class<T> type) {
        return Optional.ofNullable(type.cast(attachments.get(type)));
    }

    // ── components ────────────────────────────────────────────────────────────

    public UiCoverageConfig config()                    { return config; }
    /** The report built by the last {@link #finish()}, or null. */
    public CoverageReport lastReport()                  { return lastReport; }
    public CoverageInventory inventory()                { return inventory; }
    public PageObjectRegistry registry()                { return registry; }
    public SelectorEngine engine()                      { return engine; }
    public UrlNormalizer normalizer()                   { return normalizer; }
    public ElementKeyResolver resolver()                { return resolver; }
    public DomInventoryScanner domScanner()             { return domScanner; }
    public CoverageWebDriverListener webDriverListener() { return webDriverListener; }
    public CoverageCalculator calculator()              { return calculator; }
    public CoverageThresholdChecker thresholdChecker()  { return thresholdChecker; }

    private static boolean safeHasDriver() {
        try {
            return WebDriverRunner.hasWebDriverStarted();
        } catch (Exception e) {
            return false;
        }
    }
}
