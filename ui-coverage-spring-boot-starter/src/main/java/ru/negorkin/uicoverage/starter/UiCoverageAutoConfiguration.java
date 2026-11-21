package ru.negorkin.uicoverage.starter;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.inventory.PageObjectRegistry;
import ru.negorkin.uicoverage.selenide.engine.SelectorEngine;
import ru.negorkin.uicoverage.core.normalize.ElementKeyResolver;
import ru.negorkin.uicoverage.core.normalize.UrlNormalizer;
import ru.negorkin.uicoverage.core.report.*;
import ru.negorkin.uicoverage.selenide.dom.DomInventoryScanner;
import ru.negorkin.uicoverage.selenide.listener.CoverageWebDriverListener;
import ru.negorkin.uicoverage.selenide.pageobject.JavaParserPageObjectScanner;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Spring Boot autoconfiguration that wires up all coverage beans when
 * {@code ui-coverage.enabled=true} (the default).
 *
 * <p>The TestNG listener {@link ru.negorkin.uicoverage.selenide.testng.TestNGCoverageListener}
 * is auto-registered through {@code META-INF/services}, so this configuration
 * only needs to create beans and trigger the PageObject scan at startup.</p>
 */
@AutoConfiguration
@EnableConfigurationProperties(UiCoverageProperties.class)
@ConditionalOnProperty(prefix = "ui-coverage", name = "enabled", havingValue = "true", matchIfMissing = true)
public class UiCoverageAutoConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(UiCoverageAutoConfiguration.class);

    // ── core beans ─────────────────────────────────────────────────────────────

    @Bean
    CoverageInventory coverageInventory() {
        return new CoverageInventory();
    }

    @Bean
    PageObjectRegistry pageObjectRegistry() {
        return new PageObjectRegistry();
    }

    @Bean
    SelectorEngine selectorEngine() {
        return new SelectorEngine();
    }

    @Bean
    UrlNormalizer urlNormalizer(UiCoverageProperties props) {
        return new UrlNormalizer(
                props.getBaseUrl(),
                props.getUrlPatterns(),
                props.getKnownPages()
        );
    }

    @Bean
    ElementKeyResolver elementKeyResolver(UiCoverageProperties props) {
        return new ElementKeyResolver(props.isPreferDataTestId());
    }

    @Bean
    CoverageCalculator coverageCalculator(UiCoverageProperties props) {
        int known = props.getKnownPages() != null ? props.getKnownPages().size() : 0;
        return new CoverageCalculator(known);
    }

    @Bean
    CoverageThresholdChecker coverageThresholdChecker(UiCoverageProperties props) {
        UiCoverageProperties.Thresholds t = props.getThresholds();
        return new CoverageThresholdChecker(t.getPages(), t.getElements(), t.isFailOnThreshold());
    }

    @Bean
    JsonReportWriter jsonReportWriter(UiCoverageProperties props) {
        return new JsonReportWriter(Path.of(props.getOutputDir()));
    }

    @Bean
    HtmlReportWriter htmlReportWriter(UiCoverageProperties props) {
        return new HtmlReportWriter(Path.of(props.getOutputDir()));
    }

    // ── selenide beans ────────────────────────────────────────────────────────

    @Bean
    DomInventoryScanner domInventoryScanner(CoverageInventory inventory,
                                             ElementKeyResolver resolver,
                                             SelectorEngine engine,
                                             PageObjectRegistry registry,
                                             UiCoverageProperties props) {
        return new DomInventoryScanner(
                inventory,
                resolver,
                props.getElementSelector(),
                props.getIgnoreSelectors(),
                engine,
                registry
        );
    }

    @Bean
    CoverageWebDriverListener coverageWebDriverListener(CoverageInventory inventory,
                                                        UrlNormalizer urlNormalizer,
                                                        DomInventoryScanner domScanner) {
        return new CoverageWebDriverListener(inventory, urlNormalizer, domScanner);
    }

    // ── Spring context bridge ─────────────────────────────────────────────────

    @Bean
    SmartInitializingSingleton contextBridge(ApplicationContext ctx) {
        return () -> UiCoverageApplicationContextHolder.setContext(ctx);
    }

    // ── PageObject scanner ────────────────────────────────────────────────────

    @Bean
    JavaParserPageObjectScanner pageObjectScanner(CoverageInventory inventory,
                                                   PageObjectRegistry registry,
                                                   UrlNormalizer urlNormalizer,
                                                   UiCoverageProperties props) {
        UiCoverageProperties.PageObjects po = props.getPageObjects();
        if (po == null || !po.isEnabled() || po.getScanPaths().isEmpty()) {
            return null;
        }

        List<Path> roots = po.getScanPaths().stream().map(Paths::get).toList();
        return new JavaParserPageObjectScanner(
                roots,
                po.getBasePackages(),
                po.isFollowInheritance(),
                po.getMaxInheritanceDepth(),
                new HashMap<>(props.getPages()),
                urlNormalizer,
                inventory,
                registry
        );
    }

    /**
     * Trigger the one-time PageObject scan after all singleton beans are ready.
     */
    @Bean
    SmartInitializingSingleton pageObjectScanStarter(JavaParserPageObjectScanner scanner) {
        return () -> {
            if (scanner == null) return;
            try {
                int count = scanner.scan();
                LOG.info("[UiCoverage] PageObject inventory populated with " + count + " elements.");
            } catch (Exception e) {
                LOG.warn("[UiCoverage] PageObject scan failed: " + e.getMessage());
            }
        };
    }
}
