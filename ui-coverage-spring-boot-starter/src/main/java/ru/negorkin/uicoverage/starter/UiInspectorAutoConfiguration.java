package ru.negorkin.uicoverage.starter;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import ru.negorkin.uicoverage.core.inventory.PageObjectRegistry;
import ru.negorkin.uicoverage.core.normalize.UrlNormalizer;
import ru.negorkin.uicoverage.inspector.InspectorRunListener;
import ru.negorkin.uicoverage.inspector.InspectorWebDriverListener;
import ru.negorkin.uicoverage.inspector.UiInspector;
import ru.negorkin.uicoverage.selenide.engine.SelectorEngine;

import java.nio.file.Path;

/**
 * Passive inspector, enabled with {@code ui-coverage.inspector.enabled=true}
 * (or {@code -Dui-coverage.inspector.enabled=true}).
 *
 * <p>Its WebDriver listener and run listener are picked up by the TestNG listener as beans.</p>
 */
@AutoConfiguration(after = UiCoverageAutoConfiguration.class)
@ConditionalOnClass(UiInspector.class)
@ConditionalOnProperty(prefix = "ui-coverage.inspector", name = "enabled", havingValue = "true")
public class UiInspectorAutoConfiguration {

    @Bean
    UiInspector uiInspector(SelectorEngine engine, UrlNormalizer normalizer,
                            PageObjectRegistry registry, UiCoverageProperties props) {
        UiCoverageProperties.Inspector cfg = props.getInspector();
        return new UiInspector(engine, normalizer, registry,
                cfg.getElementSelector().isBlank() ? null : cfg.getElementSelector(),
                cfg.getIgnoreSelectors());
    }

    @Bean
    InspectorWebDriverListener inspectorWebDriverListener(UiInspector inspector) {
        return new InspectorWebDriverListener(inspector);
    }

    @Bean
    InspectorRunListener inspectorRunListener(UiInspector inspector, UiCoverageProperties props) {
        UiCoverageProperties.Inspector cfg = props.getInspector();
        Path out = cfg.getOutputDir().isBlank()
                ? Path.of(props.getOutputDir(), "inspector")
                : Path.of(cfg.getOutputDir());
        return new InspectorRunListener(inspector, out, cfg.getBasePackage());
    }
}
