package ru.negorkin.uicoverage.starter;

import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.inspector.InspectorRunListener;
import ru.negorkin.uicoverage.inspector.InspectorWebDriverListener;
import ru.negorkin.uicoverage.inspector.UiInspector;
import ru.negorkin.uicoverage.selenide.lifecycle.RunFinishedListener;

import static org.assertj.core.api.Assertions.assertThat;

public class UiInspectorAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(UiCoverageAutoConfiguration.class, UiInspectorAutoConfiguration.class));

    @Test
    public void inspectorIsOffByDefault() {
        runner.run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx).doesNotHaveBean(UiInspector.class);
            assertThat(ctx).doesNotHaveBean(InspectorWebDriverListener.class);
        });
    }

    @Test
    public void inspectorBeansWhenEnabled() {
        runner.withPropertyValues("ui-coverage.inspector.enabled=true", "ui-coverage.output-dir=build/cov")
              .run(ctx -> {
                  assertThat(ctx).hasNotFailed();
                  assertThat(ctx).hasSingleBean(UiInspector.class);
                  assertThat(ctx).hasSingleBean(InspectorWebDriverListener.class);
                  assertThat(ctx.getBeansOfType(RunFinishedListener.class).values())
                          .singleElement().isInstanceOf(InspectorRunListener.class);
              });
    }
}
