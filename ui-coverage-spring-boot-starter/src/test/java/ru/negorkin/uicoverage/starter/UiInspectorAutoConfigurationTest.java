package ru.negorkin.uicoverage.starter;

import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.inspector.UiInspector;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverage;

import static org.assertj.core.api.Assertions.assertThat;

public class UiInspectorAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(UiCoverageAutoConfiguration.class, UiInspectorAutoConfiguration.class));

    @AfterMethod
    public void reset() {
        UiCoverage.resetForTests();
    }

    @Test
    public void facadeIsInstalledAndComponentsAreBeans() {
        runner.withPropertyValues("ui-coverage.output-dir=build/cov", "ui-coverage.known-pages=/a,/b")
              .run(ctx -> {
                  assertThat(ctx).hasNotFailed();
                  UiCoverage coverage = ctx.getBean(UiCoverage.class);
                  assertThat(UiCoverage.current()).contains(coverage);
                  assertThat(ctx.getBean(CoverageInventory.class)).isSameAs(coverage.inventory());
                  assertThat(coverage.config().outputDir).isEqualTo("build/cov");
                  assertThat(coverage.config().knownPages).containsExactly("/a", "/b");
              });
    }

    @Test
    public void inspectorIsOffByDefault() {
        runner.run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx).doesNotHaveBean(UiInspector.class);
            assertThat(ctx.getBean(UiCoverage.class).attachment(UiInspector.class)).isEmpty();
        });
    }

    @Test
    public void inspectorWhenEnabled() {
        runner.withPropertyValues("ui-coverage.inspector.enabled=true")
              .run(ctx -> {
                  assertThat(ctx).hasNotFailed();
                  assertThat(ctx).hasSingleBean(UiInspector.class);
                  assertThat(ctx.getBean(UiCoverage.class).attachment(UiInspector.class))
                          .containsSame(ctx.getBean(UiInspector.class));
              });
    }

    @Test
    public void disabledLibraryRegistersNothing() {
        runner.withPropertyValues("ui-coverage.enabled=false")
              .run(ctx -> assertThat(ctx).doesNotHaveBean(UiCoverage.class));
    }
}
