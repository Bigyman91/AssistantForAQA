package ru.negorkin.uicoverage.selenide.runtime;

import org.testng.annotations.Test;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class UiCoverageConfigLoaderTest {

    /** A class loader that sees only the given files as classpath resources. */
    private static ClassLoader classpath(Map<String, String> files) throws IOException {
        Path dir = Files.createTempDirectory("uicov-config");
        for (var f : files.entrySet()) Files.writeString(dir.resolve(f.getKey()), f.getValue());
        return new URLClassLoader(new URL[]{dir.toUri().toURL()}, null);
    }

    private static Properties props(String... kv) {
        Properties p = new Properties();
        for (int i = 0; i < kv.length; i += 2) p.setProperty(kv[i], kv[i + 1]);
        return p;
    }

    @Test
    public void defaultsWithoutAnySource() throws IOException {
        UiCoverageConfig c = UiCoverageConfigLoader.load(classpath(Map.of()), new Properties());
        assertThat(c.enabled).isTrue();
        assertThat(c.outputDir).isEqualTo("target/ui-coverage");
        assertThat(c.scanOn).isEqualTo(UiCoverageConfig.ScanMode.NAVIGATION);
        assertThat(c.pageObjects.maxInheritanceDepth).isEqualTo(5);
        assertThat(c.inspectorOutputDir()).isEqualTo("target/ui-coverage/inspector");
        assertThat(c.inspector.locatorStyle).isEqualTo(UiCoverageConfig.LocatorStyle.AUTO);
    }

    @Test
    public void locatorStyleIsCaseInsensitive() throws IOException {
        UiCoverageConfig yaml = UiCoverageConfigLoader.load(classpath(Map.of("ui-coverage.yml", """
                ui-coverage:
                  inspector:
                    locator-style: xpath
                """)), new Properties());
        assertThat(yaml.inspector.locatorStyle).isEqualTo(UiCoverageConfig.LocatorStyle.XPATH);

        UiCoverageConfig sys = UiCoverageConfigLoader.load(classpath(Map.of()),
                props("ui-coverage.inspector.locator-style", "CSS"));
        assertThat(sys.inspector.locatorStyle).isEqualTo(UiCoverageConfig.LocatorStyle.CSS);

        assertThatThrownBy(() -> UiCoverageConfigLoader.load(classpath(Map.of()),
                props("ui-coverage.inspector.locator-style", "jquery")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("locator-style");
    }

    @Test
    public void yamlWithPrefix() throws IOException {
        UiCoverageConfig c = UiCoverageConfigLoader.load(classpath(Map.of("ui-coverage.yml", """
                ui-coverage:
                  output-dir: build/cov
                  known-pages: [/login, "/orders/{id}"]
                  scan-on: EVERY_ACTION
                  prefer-data-testid: false
                  page-objects:
                    scan-paths: [src/test/java]
                    max-inheritance-depth: 2
                  pages:
                    ru.example.LegacyPage: /legacy
                  thresholds:
                    elements: 60.5
                    fail-on-threshold: true
                  inspector:
                    enabled: true
                """)), new Properties());
        assertThat(c.outputDir).isEqualTo("build/cov");
        assertThat(c.knownPages).containsExactly("/login", "/orders/{id}");
        assertThat(c.scanOn).isEqualTo(UiCoverageConfig.ScanMode.EVERY_ACTION);
        assertThat(c.preferDataTestId).isFalse();
        assertThat(c.pageObjects.scanPaths).containsExactly("src/test/java");
        assertThat(c.pageObjects.maxInheritanceDepth).isEqualTo(2);
        assertThat(c.pages).containsEntry("ru.example.LegacyPage", "/legacy");
        assertThat(c.thresholds.elements).isEqualTo(60.5);
        assertThat(c.thresholds.failOnThreshold).isTrue();
        assertThat(c.inspector.enabled).isTrue();
    }

    @Test
    public void yamlWithoutPrefix() throws IOException {
        UiCoverageConfig c = UiCoverageConfigLoader.load(classpath(Map.of("ui-coverage.yml", "output-dir: out\n")),
                new Properties());
        assertThat(c.outputDir).isEqualTo("out");
    }

    @Test
    public void precedenceYamlThenPropertiesThenSystem() throws IOException {
        ClassLoader cl = classpath(Map.of(
                "ui-coverage.yml", "ui-coverage:\n  output-dir: from-yaml\n  base-url: http://yaml\n  run-id: yaml\n",
                "ui-coverage.properties", "ui-coverage.output-dir=from-props\nui-coverage.run-id=props\n"));
        UiCoverageConfig c = UiCoverageConfigLoader.load(cl, props("ui-coverage.run-id", "system"));
        assertThat(c.baseUrl).isEqualTo("http://yaml");
        assertThat(c.outputDir).isEqualTo("from-props");
        assertThat(c.runId).isEqualTo("system");
    }

    @Test
    public void listsFromCommasAndIndexes() throws IOException {
        UiCoverageConfig c = UiCoverageConfigLoader.load(classpath(Map.of()), props(
                "ui-coverage.known-pages", "/a, /b,/c",
                "ui-coverage.url-patterns[0]", "/users/\\d{1,9} -> /users/{id}",
                "ui-coverage.url-patterns[1]", "/x -> /y",
                "ui-coverage.url-patterns[10]", "/last -> /z",
                "ui-coverage.url-patterns[2]", "/second -> /w"));
        assertThat(c.knownPages).containsExactly("/a", "/b", "/c");
        assertThat(c.urlPatterns).containsExactly(
                "/users/\\d{1,9} -> /users/{id}", "/x -> /y", "/second -> /w", "/last -> /z");
    }

    @Test
    public void systemPropertiesTypesAndNesting() throws IOException {
        UiCoverageConfig c = UiCoverageConfigLoader.load(classpath(Map.of()), props(
                "ui-coverage.enabled", "false",
                "ui-coverage.thresholds.pages", "80",
                "ui-coverage.page-objects.base-packages", "ru.a,ru.b",
                "ui-coverage.pages.ru.example.pages.OldPage", "/old",
                "unrelated.key", "ignored"));
        assertThat(c.enabled).isFalse();
        assertThat(c.thresholds.pages).isEqualTo(80.0);
        assertThat(c.pageObjects.basePackages).containsExactly("ru.a", "ru.b");
        assertThat(c.pages).containsExactly(Map.entry("ru.example.pages.OldPage", "/old"));
    }

    @Test
    public void unknownKeysAreIgnoredButBadValuesFail() throws IOException {
        assertThat(UiCoverageConfigLoader.load(classpath(Map.of()), props("ui-coverage.no-such-key", "1")).enabled)
                .isTrue();
        assertThatThrownBy(() -> UiCoverageConfigLoader.load(classpath(Map.of()), props("ui-coverage.scan-on", "SOMETIMES")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid ui-coverage configuration");
    }
}
