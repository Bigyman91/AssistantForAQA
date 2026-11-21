package ru.negorkin.uicoverage.starter;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.inventory.PageObjectRegistry;
import ru.negorkin.uicoverage.core.normalize.ElementKeyResolver;
import ru.negorkin.uicoverage.core.normalize.UrlNormalizer;
import ru.negorkin.uicoverage.core.report.CoverageCalculator;
import ru.negorkin.uicoverage.core.report.CoverageThresholdChecker;
import ru.negorkin.uicoverage.selenide.dom.DomInventoryScanner;
import ru.negorkin.uicoverage.selenide.engine.SelectorEngine;
import ru.negorkin.uicoverage.selenide.listener.CoverageWebDriverListener;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverage;

/**
 * Thin Spring adapter: builds the {@link UiCoverage} facade from {@code ui-coverage.*} properties,
 * installs it as the JVM-wide instance the TestNG / JUnit 5 integrations use, runs the PageObject
 * scan when the context is ready, and exposes the components as beans.
 */
@AutoConfiguration
@EnableConfigurationProperties(UiCoverageProperties.class)
@ConditionalOnProperty(prefix = "ui-coverage", name = "enabled", havingValue = "true", matchIfMissing = true)
public class UiCoverageAutoConfiguration {

    @Bean
    UiCoverage uiCoverage(UiCoverageProperties props) {
        UiCoverage coverage = UiCoverage.create(props.toConfig());
        UiCoverage.install(coverage);
        return coverage;
    }

    /** PageObject scan once all beans exist, so tests see the inventory right after context start. */
    @Bean
    SmartInitializingSingleton uiCoveragePageObjectScan(UiCoverage coverage) {
        return coverage::scanPageObjects;
    }

    // ── components as beans ───────────────────────────────────────────────────

    @Bean CoverageInventory coverageInventory(UiCoverage c)           { return c.inventory(); }
    @Bean PageObjectRegistry pageObjectRegistry(UiCoverage c)         { return c.registry(); }
    @Bean SelectorEngine selectorEngine(UiCoverage c)                 { return c.engine(); }
    @Bean UrlNormalizer urlNormalizer(UiCoverage c)                   { return c.normalizer(); }
    @Bean ElementKeyResolver elementKeyResolver(UiCoverage c)         { return c.resolver(); }
    @Bean DomInventoryScanner domInventoryScanner(UiCoverage c)       { return c.domScanner(); }
    @Bean CoverageWebDriverListener coverageWebDriverListener(UiCoverage c) { return c.webDriverListener(); }
    @Bean CoverageCalculator coverageCalculator(UiCoverage c)         { return c.calculator(); }
    @Bean CoverageThresholdChecker coverageThresholdChecker(UiCoverage c) { return c.thresholdChecker(); }
}
