package ru.negorkin.uicoverage.example.plain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.impact.ElementTestMap;
import ru.negorkin.uicoverage.core.merge.InventorySnapshot;
import ru.negorkin.uicoverage.core.merge.MergeReports;
import ru.negorkin.uicoverage.core.merge.Snapshots;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs in a separate surefire execution, after the forked tests (see pom.xml): the "merge step".
 * Merges the forks' snapshots of this build, enforces thresholds, and checks the combined report.
 */
public class MergedReportCheck {

    private static final Path OUT = Path.of("target", "ui-coverage");

    @Test
    public void forksAreMergedIntoOneReport() throws IOException {
        String runId = System.getProperty("expected.run-id");
        assertThat(runId).as("run id passed by the pom").isNotBlank();

        List<InventorySnapshot> snapshots = Snapshots.readAll(OUT.resolve(Snapshots.RAW_DIR), runId);
        assertThat(snapshots).as("one snapshot per forked JVM").hasSize(2);
        assertThat(snapshots.stream().map(InventorySnapshot::pid).distinct()).hasSize(2);

        MergeReports.merge(OUT, runId);   // throws CoverageThresholdException if thresholds are violated

        JsonNode report = new ObjectMapper().readTree(OUT.resolve("report.json").toFile());
        List<String> pages = new ArrayList<>();
        report.get("pages").forEach(p -> pages.add(p.get("pageKey").asText()));
        assertThat(pages).contains("/catalog.html", "/demo.html");
        assertThat(report.get("summary").get("visitedPages").asInt()).isEqualTo(2);

        // screenshots of both forks' pages are in the merged, self-contained HTML
        report.get("pages").forEach(p -> assertThat(p.get("screenshot").isNull())
                .as("screenshot of %s", p.get("pageKey").asText()).isFalse());
        String html = java.nio.file.Files.readString(OUT.resolve("report.html"));
        assertThat(html.split("data:image/jpeg;base64,", -1)).as("2 embedded screenshots").hasSize(3);

        // tests from both forks, and which of them a PageObject change affects
        List<String> tests = new ArrayList<>();
        report.get("tests").forEach(t -> tests.add(t.get("testId").asText()));
        assertThat(tests).containsExactly(
                PlainCatalogTest.class.getName() + "#coverageWorksWithoutSpring",
                PlainDemoTest.class.getName() + "#fillsTheOrderForm");

        // Allure: each test result has a "UI coverage" attachment; each fork added the run summary.
        // allure-results accumulates across builds without `clean` — only this build's results count
        // (the run id is the build start time, maven.build.timestamp is UTC).
        long buildStart = java.time.LocalDateTime.parse(runId, java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS"))
                .toInstant(java.time.ZoneOffset.UTC).toEpochMilli();
        Path allure = Path.of("target", "allure-results");
        List<JsonNode> results = new ArrayList<>();
        try (var files = java.nio.file.Files.list(allure)) {
            for (Path f : files.filter(p -> p.toString().endsWith("-result.json")).toList()) {
                JsonNode r = new ObjectMapper().readTree(f.toFile());
                if (r.path("start").asLong() >= buildStart) results.add(r);
            }
        }
        JsonNode catalogResult = results.stream()
                .filter(r -> r.path("fullName").asText().endsWith("PlainCatalogTest.coverageWorksWithoutSpring"))
                .findFirst().orElseThrow();
        JsonNode attachment = null;
        for (JsonNode a : catalogResult.path("attachments")) {
            if (a.path("name").asText().equals("UI coverage")) attachment = a;
        }
        assertThat(attachment).as("UI coverage attachment on the TestNG result").isNotNull();
        assertThat(allure.resolve(attachment.path("source").asText())).content().contains("Search button", "/catalog.html");
        assertThat(results).filteredOn(r -> r.path("name").asText().equals("UI coverage report"))
                .as("one summary per fork, same history id").hasSize(2)
                .allSatisfy(r -> assertThat(r.path("historyId").asText()).isEqualTo("ui-coverage-report"));

        // analytics (ui-coverage.yml → analytics.files): coverage weighted by real traffic
        JsonNode usage = report.get("usage");
        assertThat(usage.isNull()).as("usage section").isFalse();
        JsonNode topPage = usage.get("pages").get(0);
        assertThat(topPage.get("page").asText()).as("traffic without any test is the top risk").isEqualTo("/orders.html");
        assertThat(topPage.get("tested").asBoolean()).isFalse();
        assertThat(usage.get("weightedInteraction").asDouble())
                .isLessThan(report.get("summary").get("interactionPercent").asDouble());
        Map<String, Double> elementRisk = new java.util.HashMap<>();
        usage.get("elements").forEach(e -> elementRisk.put(e.get("element").asText(), e.get("risk").asDouble()));
        assertThat(elementRisk).containsEntry("Search button", 0.0);
        assertThat(elementRisk.get("Promo close")).isPositive();
        assertThat(elementRisk.get("Неучтённая кнопка")).isPositive();

        ElementTestMap map = ElementTestMap.read(OUT.resolve(ElementTestMap.FILE));
        assertThat(map.impacted(List.of("ui-coverage-example-plain/src/test/java/ru/negorkin/uicoverage/example/plain/pages/DemoPage.java")))
                .containsExactly(PlainDemoTest.class.getName() + "#fillsTheOrderForm");
        assertThat(map.impacted(List.of("CatalogPage.java")))
                .containsExactly(PlainCatalogTest.class.getName() + "#coverageWorksWithoutSpring");
    }
}
