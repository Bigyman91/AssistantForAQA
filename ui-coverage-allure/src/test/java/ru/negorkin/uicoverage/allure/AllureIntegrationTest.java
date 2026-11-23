package ru.negorkin.uicoverage.allure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.qameta.allure.model.TestResult;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.inventory.CoverageRecorder;
import ru.negorkin.uicoverage.core.model.*;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverage;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverageConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Against the real Allure 2.x lifecycle, writing to a temporary results directory. */
public class AllureIntegrationTest {

    private static final PageKey PAGE = new PageKey("/orders");
    private static final String TEST = "com.x.OrderTest#submit";

    private Path results;
    private UiCoverage coverage;

    @BeforeClass
    public void setUp() throws IOException {
        results = Files.createTempDirectory("allure-results");
        System.setProperty("allure.results.directory", results.toString());   // before the first Allure use

        UiCoverageConfig cfg = new UiCoverageConfig();
        cfg.outputDir = Files.createTempDirectory("uicov-out").toString();
        cfg.report.screenshots = false;
        cfg.thresholds.elements = 90;   // not met → the summary result is FAILED
        coverage = UiCoverage.create(cfg);
        UiCoverage.install(coverage);

        CoverageInventory inv = coverage.inventory();
        inv.merge(DiscoveredElement.builder(PAGE, Selector.ofId("submit"), Origin.PAGE_OBJECT).displayName("Submit")
                .declaredIn("OrderPage#submit").build(), Origin.PAGE_OBJECT);
        inv.merge(DiscoveredElement.builder(PAGE, Selector.ofId("cancel"), Origin.PAGE_OBJECT).displayName("Cancel")
                .declaredIn("OrderPage#cancel").build(), Origin.PAGE_OBJECT);
        CoverageRecorder.setCurrentTest(TEST);
        inv.markPageVisited(PAGE);
        inv.markTouched(new ElementKey(PAGE, Selector.ofId("submit")), InteractionType.INTERACTED);
        inv.markTouched(new ElementKey(PAGE, Selector.ofId("stray")), InteractionType.VERIFIED);
        CoverageRecorder.clearCurrentTest();
    }

    @AfterClass(alwaysRun = true)
    public void tearDown() {
        UiCoverage.resetForTests();
    }

    @Test
    public void allureIsDetected() {
        assertThat(AllureSupport.available()).isTrue();
    }

    @Test
    public void testResultGetsCoverageAttachment() throws IOException {
        TestResult result = new TestResult().setFullName("com.x.OrderTest.submit");
        new AllureTestCoverageListener().beforeTestStop(result);

        assertThat(result.getAttachments()).singleElement().satisfies(a -> {
            assertThat(a.getName()).isEqualTo("UI coverage");
            assertThat(a.getType()).isEqualTo("text/html");
            assertThat(results.resolve(a.getSource())).content()
                    .contains("/orders", "Submit", "взаимодействие", "призрак");
        });

        TestResult other = new TestResult().setFullName("com.x.Untouched.test");
        new AllureTestCoverageListener().beforeTestStop(other);
        assertThat(other.getAttachments()).as("nothing touched, no page opened").isEmpty();
    }

    @Test
    public void runSummaryResultWithReportAttached() throws IOException {
        coverage.finish();
        new AllureRunSummary(coverage).onRunFinished();

        JsonNode summary = null;
        try (Stream<Path> files = Files.list(results)) {
            for (Path f : files.filter(p -> p.toString().endsWith("-result.json")).toList()) {
                JsonNode n = new ObjectMapper().readTree(f.toFile());
                if (AllureRunSummary.NAME.equals(n.path("name").asText())) summary = n;
            }
        }
        assertThat(summary).as("summary result written").isNotNull();
        assertThat(summary.path("status").asText()).isEqualTo("failed");
        assertThat(summary.path("historyId").asText()).isEqualTo(AllureRunSummary.HISTORY_ID);
        List<String> names = summary.path("attachments").findValuesAsText("name");
        assertThat(names).containsExactly("Summary", "report.html");
    }

    @Test
    public void allureFullNameToTestId() {
        assertThat(AllureTestCoverageListener.testId("com.x.OrderTest.submit")).isEqualTo("com.x.OrderTest#submit");
        assertThat(AllureTestCoverageListener.testId("plain")).isEqualTo("plain");
        assertThat(AllureTestCoverageListener.testId(null)).isEmpty();
    }
}
