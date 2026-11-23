package ru.negorkin.uicoverage.core.diff;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.model.*;
import ru.negorkin.uicoverage.core.report.CoverageCalculator;
import ru.negorkin.uicoverage.core.report.CoverageThresholdException;
import ru.negorkin.uicoverage.core.report.JsonReportWriter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class ReportDiffTest {

    private static final PageKey P = new PageKey("/orders");

    private Path base, current;

    private static void declare(CoverageInventory inv, String id, String name, int line) {
        inv.merge(DiscoveredElement.builder(P, Selector.ofId(id), Origin.PAGE_OBJECT).displayName(name)
                .declaredIn("OrderPage#" + id).declaredAt("src/test/java/OrderPage.java:" + line).build(), Origin.PAGE_OBJECT);
    }

    private static void touch(CoverageInventory inv, String id) {
        inv.markTouched(new ElementKey(P, Selector.ofId(id)), InteractionType.INTERACTED);
    }

    private static Path write(CoverageInventory inv) throws IOException {
        Path dir = Files.createTempDirectory("uicov-diff");
        return new JsonReportWriter(dir).write(new CoverageCalculator(1).calculate(inv));
    }

    @BeforeClass
    public void reports() throws IOException {
        // base: a, b covered; c uncovered; e declared; ghost g1
        CoverageInventory b = new CoverageInventory();
        for (String[] f : new String[][]{{"a", "A", "10"}, {"b", "B", "11"}, {"c", "C", "12"}, {"e", "E", "14"}}) {
            declare(b, f[0], f[1], Integer.parseInt(f[2]));
        }
        touch(b, "a"); touch(b, "b"); touch(b, "g1");
        base = write(b);

        // current: a covered, b LOST, c GAINED, new field d uncovered, e removed, g1 still a ghost, new ghost g2
        CoverageInventory c = new CoverageInventory();
        for (String[] f : new String[][]{{"a", "A", "10"}, {"b", "B", "11"}, {"c", "C", "12"}, {"d", "D", "13"}}) {
            declare(c, f[0], f[1], Integer.parseInt(f[2]));
        }
        touch(c, "a"); touch(c, "c"); touch(c, "g1"); touch(c, "g2");
        current = write(c);
    }

    @Test
    public void classifiesChanges() {
        ReportDiff d = ReportDiff.compare(base, current);
        assertThat(d.lostCoverage()).extracting(ReportDiff.Item::element).containsExactly("B");
        assertThat(d.newCoverage()).extracting(ReportDiff.Item::element).containsExactly("C");
        assertThat(d.newUncovered()).extracting(ReportDiff.Item::element).containsExactly("D");
        assertThat(d.removed()).extracting(ReportDiff.Item::element).containsExactly("E");
        assertThat(d.newGhosts()).extracting(ReportDiff.Item::selector).containsExactly("#g2");
        assertThat(d.isRegression()).isTrue();
        assertThat(ReportDiff.compare(base, base).isRegression()).isFalse();
    }

    @Test
    public void markdownAndCodeQuality() throws IOException {
        ReportDiff d = ReportDiff.compare(base, current);
        assertThat(d.toMarkdown())
                .contains("❌ UI-покрытие ухудшилось", "**Потеряно покрытие: 1**", "(src/test/java/OrderPage.java:11)",
                        "**Новые призраки (тронуты, но нет в PageObject): 1**", "| Метрика | Было | Стало | Δ |");

        JsonNode issues = new ObjectMapper().readTree(d.toCodeQuality());
        assertThat(issues).hasSize(3);
        JsonNode lost = issues.get(0);
        assertThat(lost.get("check_name").asText()).isEqualTo("ui-coverage/lost");
        assertThat(lost.get("severity").asText()).isEqualTo("major");
        assertThat(lost.at("/location/path").asText()).isEqualTo("src/test/java/OrderPage.java");
        assertThat(lost.at("/location/lines/begin").asInt()).isEqualTo(11);
    }

    @Test
    public void cliExitCodes() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PrintStream ps = new PrintStream(out, true, StandardCharsets.UTF_8);
        Path md = Files.createTempDirectory("uicov-md").resolve("diff.md");

        assertThat(DiffReports.run(new String[]{base.toString(), current.toString(), "--out", md.toString()}, ps, ps)).isZero();
        assertThat(md).content().contains("Потеряно покрытие");
        assertThat(DiffReports.run(new String[]{base.toString(), current.toString(), "--fail-on-regression"}, ps, ps)).isEqualTo(1);
        assertThat(DiffReports.run(new String[]{base.toString(), base.toString(), "--fail-on-regression"}, ps, ps)).isZero();
        assertThat(DiffReports.run(new String[]{base.toString()}, ps, ps)).isEqualTo(2);
        assertThat(DiffReports.run(new String[]{base.toString(), "missing.json"}, ps, ps)).isEqualTo(2);
        assertThat(DiffReports.run(new String[]{base.toString(), current.toString(), "--format", "xml"}, ps, ps)).isEqualTo(2);
    }

    @Test
    public void regressionGate() {
        assertThat(RegressionGate.check(Path.of("no-such-baseline.json"), current, true)).isEmpty();
        assertThat(RegressionGate.check(base, current, false)).hasValueSatisfying(d -> assertThat(d.isRegression()).isTrue());
        assertThatThrownBy(() -> RegressionGate.check(base, current, true))
                .isInstanceOf(CoverageThresholdException.class).hasMessageContaining("REGRESSION");
        assertThat(RegressionGate.check(base, base, true)).isPresent();
    }
}
