package ru.negorkin.uicoverage.starter;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import ru.negorkin.uicoverage.inspector.UiInspector;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverage;

/**
 * Exposes the passive inspector as a bean when {@code ui-coverage.inspector.enabled=true}.
 * The inspector itself is wired into {@link UiCoverage} by {@code InspectorCoverageExtension}
 * (ServiceLoader), so it works the same with and without Spring.
 */
@AutoConfiguration(after = UiCoverageAutoConfiguration.class)
@ConditionalOnClass(UiInspector.class)
@ConditionalOnProperty(prefix = "ui-coverage.inspector", name = "enabled", havingValue = "true")
public class UiInspectorAutoConfiguration {

    @Bean
    UiInspector uiInspector(UiCoverage coverage) {
        return coverage.attachment(UiInspector.class)
                .orElseThrow(() -> new IllegalStateException("Inspector extension did not contribute (classpath?)"));
    }
}
