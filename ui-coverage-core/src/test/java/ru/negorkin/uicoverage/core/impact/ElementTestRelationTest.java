package ru.negorkin.uicoverage.core.impact;

import org.testng.annotations.AfterMethod;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.inventory.CoverageRecorder;
import ru.negorkin.uicoverage.core.merge.Snapshots;
import ru.negorkin.uicoverage.core.model.*;
import ru.negorkin.uicoverage.core.report.CoverageCalculator;
import ru.negorkin.uicoverage.core.report.CoverageReport;
import ru.negorkin.uicoverage.core.report.TestCoverage;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

public class ElementTestRelationTest {

    private static final PageKey ORDERS = new PageKey("/orders/{id}");
    private static final PageKey LOGIN  = new PageKey("/login");
    private static final Selector SUBMIT = Selector.ofDataTestId("submit");
    private static final Selector USER   = Selector.ofId("user");
    private static final Selector STRAY  = Selector.ofId("stray");

    @AfterMethod(alwaysRun = true)
    public void clear() {
        CoverageRecorder.clearCurrentTest();
    }

    /** OrderTest#submit: opens /orders, submits; LoginTest#login: opens /login, types user, verifies submit. */
    private static CoverageInventory run() {
        CoverageInventory inv = new CoverageInventory();
        inv.merge(DiscoveredElement.builder(ORDERS, SUBMIT, Origin.PAGE_OBJECT).displayName("Submit")
                .declaredIn("OrderPage#submit").declaredAt("src/test/java/pages/OrderPage.java:12").build(), Origin.PAGE_OBJECT);
        inv.merge(DiscoveredElement.builder(LOGIN, USER, Origin.PAGE_OBJECT).displayName("User")
                .declaredIn("LoginPage#user").declaredAt("src/test/java/pages/LoginPage.java:9").build(), Origin.PAGE_OBJECT);

        CoverageRecorder.setCurrentTest("com.x.OrderTest#submit");
        inv.markPageVisited(ORDERS);
        inv.markTouched(new ElementKey(ORDERS, SUBMIT), InteractionType.INTERACTED);
        inv.markTouched(new ElementKey(ORDERS, STRAY), InteractionType.INTERACTED);

        CoverageRecorder.setCurrentTest("com.x.LoginTest#login");
        inv.markPageVisited(LOGIN);
        inv.markTouched(new ElementKey(LOGIN, USER), InteractionType.INTERACTED);
        inv.markTouched(new ElementKey(ORDERS, SUBMIT), InteractionType.VERIFIED);
        CoverageRecorder.clearCurrentTest();

        inv.markTouched(new ElementKey(LOGIN, USER), InteractionType.VERIFIED);   // outside any test: no attribution
        return inv;
    }

    @Test
    public void entriesKnowTheirTests() {
        CoverageInventory inv = run();
        CoverageEntry submit = inv.get(new ElementKey(ORDERS, SUBMIT)).orElseThrow();
        assertThat(submit.getTests()).containsExactly(
                java.util.Map.entry("com.x.LoginTest#login", InteractionType.VERIFIED),
                java.util.Map.entry("com.x.OrderTest#submit", InteractionType.INTERACTED));
        assertThat(inv.get(new ElementKey(LOGIN, USER)).orElseThrow().getTests())
                .containsOnlyKeys("com.x.LoginTest#login");
        assertThat(inv.testsOfPage(ORDERS)).containsExactly("com.x.OrderTest#submit");
    }

    @Test
    public void reportHasPerTestView() {
        CoverageReport report = new CoverageCalculator(2).calculate(run());
        assertThat(report.getTests()).extracting(TestCoverage::testId)
                .containsExactly("com.x.LoginTest#login", "com.x.OrderTest#submit");
        TestCoverage order = report.getTests().get(1);
        assertThat(order.pages()).containsExactly("/orders/{id}");
        assertThat(order.interacted()).isEqualTo(1);
        assertThat(order.ghosts()).isEqualTo(1);
        TestCoverage login = report.getTests().get(0);
        assertThat(login.verified()).isEqualTo(1);
        assertThat(report.getPages()).filteredOn(p -> p.getPageKey().equals("/login")).singleElement()
                .satisfies(p -> assertThat(p.getTests()).containsExactly("com.x.LoginTest#login"));
    }

    /** Regression: a test that opened a page but touched nothing broke report calculation. */
    @Test
    public void testThatOnlyOpenedAPage() {
        CoverageInventory inv = run();
        CoverageRecorder.setCurrentTest("com.x.SmokeTest#opens");
        inv.markPageVisited(LOGIN);
        CoverageRecorder.clearCurrentTest();

        TestCoverage smoke = new CoverageCalculator(2).calculate(inv).getTests().stream()
                .filter(t -> t.testId().equals("com.x.SmokeTest#opens")).findFirst().orElseThrow();
        assertThat(smoke.pages()).containsExactly("/login");
        assertThat(smoke.elements()).isEmpty();
    }

    @Test
    public void testsAndSourcesSurviveForkMerge() {
        CoverageInventory merged = Snapshots.merge(List.of(Snapshots.of(run(), "r", 2, 0, 0, false)));
        CoverageEntry submit = merged.get(new ElementKey(ORDERS, SUBMIT)).orElseThrow();
        assertThat(submit.getTests()).hasSize(2);
        assertThat(submit.getDeclaredAt()).isEqualTo("src/test/java/pages/OrderPage.java:12");
        assertThat(merged.testsOfPage(LOGIN)).containsExactly("com.x.LoginTest#login");
    }

    @Test
    public void impactedTestsByChangedPageObject() throws IOException {
        Path dir = Files.createTempDirectory("uicov-impact");
        ElementTestMap.of(new CoverageCalculator(2).calculate(run())).write(dir);

        ElementTestMap map = ElementTestMap.read(dir.resolve(ElementTestMap.FILE));
        assertThat(map.impacted(List.of("module/src/test/java/pages/OrderPage.java")))
                .containsExactly("com.x.LoginTest#login", "com.x.OrderTest#submit");
        assertThat(map.impacted(List.of("LoginPage.java"))).containsExactly("com.x.LoginTest#login");
        assertThat(map.impacted(List.of("README.md"))).isEmpty();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int code = ImpactedTests.run(new String[]{"--format", "surefire", dir.toString(), "pages/OrderPage.java"},
                new PrintStream(out, true, StandardCharsets.UTF_8), System.err);
        assertThat(code).isZero();
        assertThat(out.toString(StandardCharsets.UTF_8).trim()).isEqualTo("LoginTest#login,OrderTest#submit");

        assertThat(ImpactedTests.run(new String[]{dir.resolve("missing").toString(), "x"}, System.out,
                new PrintStream(new ByteArrayOutputStream()))).isEqualTo(2);
    }

    @Test
    public void surefireFormatGroupsMethodsByClass() {
        assertThat(ImpactedTests.surefire(List.of("a.A#m1", "a.A#m2", "b.B#m3", "c.C")))
                .isEqualTo("A#m1+m2,B#m3,C");
    }
}
