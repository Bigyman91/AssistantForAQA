package ru.negorkin.uicoverage.inspector;

import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.inspector.codegen.PageObjectGenerator;
import ru.negorkin.uicoverage.inspector.report.InspectionWriter;
import ru.negorkin.uicoverage.selenide.engine.ContainerInfo;
import ru.negorkin.uicoverage.selenide.engine.ElementStructure;
import ru.negorkin.uicoverage.selenide.engine.Locator;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Output of several pages / several forked JVMs: class names, stale files, snapshot merge, collections. */
public class InspectionOutputTest {

    private static InspectedElement el(String text, Locator css, Locator xpath, ContainerInfo container) {
        Map<String, String> attrs = new HashMap<>();
        attrs.put("tag", "button");
        attrs.put("text", text);
        return new InspectedElement(attrs, container, css, xpath, List.of(), true, InspectedElement.SCAN, List.of());
    }

    private static InspectedElement button(String text) {
        return el(text, new Locator("button." + text.toLowerCase(Locale.ROOT), "class", false, false),
                new Locator("//button[normalize-space()='" + text + "']", "text", false, false), null);
    }

    private static PageInspection page(String template, InspectedElement... elements) {
        PageInspection p = new PageInspection(new PageKey(template));
        p.addUrl("http://app" + template.replace("{slug}", "my-post"));
        for (InspectedElement e : elements) p.add(e);
        return p;
    }

    private static Set<String> javaFiles(Path dir) throws IOException {
        try (Stream<Path> s = Files.walk(dir)) {
            return new TreeSet<>(s.filter(p -> p.toString().endsWith(".java")).map(p -> p.getFileName().toString()).toList());
        }
    }

    private static Path freshDir(String name) throws IOException {
        Path dir = Path.of("target", "inspection-output-test", name);
        if (Files.exists(dir)) {
            try (Stream<Path> s = Files.walk(dir)) {
                for (Path p : s.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
        return dir;
    }

    @Test
    public void pagesThatDifferOnlyByAParameterGetDistinctClasses() {
        List<PageInspection> pages = List.of(page("/editor"), page("/editor/{slug}"), page("/article/{slug}"));
        Map<PageInspection, String> names = PageObjectGenerator.pageClassNames(pages);
        assertThat(names.values()).containsExactly("EditorPage", "EditorBySlugPage", "ArticlePage");
    }

    @Test
    public void sameModalOnTwoPagesDoesNotOverwrite() throws IOException {
        ContainerInfo confirm = new ContainerInfo("modal", "Confirm", null, "//div[@role='dialog']", false);
        InspectedElement ok = el("Ok", new Locator("button.ok", "class", false, false), null, confirm);
        Path out = freshDir("modals");
        new InspectionWriter("p").write(List.of(page("/a", ok), page("/b", ok)), out);
        assertThat(javaFiles(out)).containsExactly("APage.java", "BPage.java", "ConfirmModal.java", "ConfirmModal2.java");
    }

    @Test
    public void staleDraftsOfAPreviousWriteAreRemoved() throws IOException {
        Path out = freshDir("stale");
        new InspectionWriter("p").write(List.of(page("/editor/{slug}", button("Save"))), out);
        assertThat(javaFiles(out)).containsExactly("EditorPage.java");

        Path mine = out.resolve("pageobjects/p/MyOwn.java");    // not ours: must survive
        Files.writeString(mine, "class MyOwn {}");
        new InspectionWriter("p").write(List.of(page("/editor", button("Publish")), page("/editor/{slug}", button("Save"))), out);
        assertThat(javaFiles(out)).containsExactly("EditorBySlugPage.java", "EditorPage.java", "MyOwn.java");
        assertThat(out.resolve("pageobjects/p/EditorPage.java")).content().contains("@Page(url = \"/editor\")");
    }

    @Test
    public void forksOfOneRunAreMergedOthersIgnored() throws IOException {
        Path out = freshDir("forks");
        PageInspection loginA = page("/login", button("Submit"));
        loginA.pageObjectField("LoginPage#submit", "button.submit", true);
        loginA.pageObjectField("LoginPage#errors", ".errors", false);
        InspectionSnapshots.save(List.of(loginA, page("/settings", button("Update"))), "run-1", out);

        PageInspection loginB = page("/login", button("Forgot"));
        loginB.pageObjectField("LoginPage#errors", ".errors", true);     // another fork saw the errors
        InspectionSnapshots.save(List.of(loginB, page("/editor/{slug}", button("Save"))), "run-1", out);
        InspectionSnapshots.save(List.of(page("/old-page", button("Old"))), "run-0", out);

        List<PageInspection> merged = InspectionSnapshots.merge(out, "run-1");
        assertThat(merged).extracting(p -> p.pageKey().getTemplate())
                .containsExactly("/editor/{slug}", "/login", "/settings");
        PageInspection login = merged.get(1);
        assertThat(login.elements()).extracting(InspectedElement::label).containsExactlyInAnyOrder("Submit", "Forgot");
        assertThat(login.missingFields()).as("found by one fork = found").isEmpty();
        assertThat(login.elements()).filteredOn(e -> e.label().equals("Submit")).singleElement()
                .isEqualTo(loginA.elements().get(0));   // round trip keeps the element intact
    }

    @Test
    public void groupBecomesACollectionOnlyIfItsBaseFindsExactlyTheGroup() {
        // 2 rows' "Open" buttons; the base XPath finds exactly these two → one collection
        InspectedElement r1 = el("Open", null, new Locator("(//button[normalize-space()='Open'])[1]", "text", true, false, 2), null);
        InspectedElement r2 = el("Open", null, new Locator("(//button[normalize-space()='Open'])[2]", "text", true, false, 2), null);
        String src = new PageObjectGenerator("p").generate(page("/rows", r1, r2)).get(0).source();
        assertThat(src).contains("$$x(\"//button[normalize-space()='Open']\")", "2 similar elements");

        // "Follow" at [1] and [3] of "//button[contains(@class,'btn')]", which finds 5 buttons:
        // $$x(base) would also return Favorite / Post Comment → keep them single (and fragile)
        InspectedElement f1 = el("Follow", null, new Locator("(//button[contains(@class, 'btn')])[1]", "class", true, false, 5), null);
        InspectedElement f3 = el("Follow", null, new Locator("(//button[contains(@class, 'btn')])[3]", "class", true, false, 5), null);
        src = new PageObjectGenerator("p").generate(page("/article/{slug}", f1, f3)).get(0).source();
        assertThat(src).doesNotContain("ElementsCollection", "similar elements")
                .contains("$x(\"(//button[contains(@class, 'btn')])[1]\")", "$x(\"(//button[contains(@class, 'btn')])[3]\")");
    }

    @Test
    public void structureSurvivesTheSnapshotRoundTrip() throws IOException {
        Path out = freshDir("structure-roundtrip");
        ElementStructure record = new ElementStructure(ElementStructure.RECORD,
                new ElementStructure.Block("//table[@class='orders']", "table.orders", "orders"),
                "tr[@data-row='%s']", "data-row", "%s", "3f2a", new ElementStructure.Inner(".//button", "tag"), false);
        ElementStructure block = new ElementStructure(ElementStructure.BLOCK,
                new ElementStructure.Block("//div[@class='filters']", null, "filters"),
                null, null, null, null, new ElementStructure.Inner(".//button[normalize-space()='Сбросить']", "text"), false);
        ElementStructure testId = new ElementStructure(ElementStructure.TESTID, null, null, null, null, null, null, true);
        Map<String, String> a = Map.of("tag", "button", "text", "Открыть");
        PageInspection p = page("/orders");
        p.add(new InspectedElement(a, null, null, new Locator("(//button)[1]", "tag", true, false), List.of(), true,
                InspectedElement.SCAN, List.of(), record));
        p.add(new InspectedElement(Map.of("tag", "button", "text", "Сбросить"), null, null,
                new Locator("(//button)[2]", "tag", true, false), List.of(), true, InspectedElement.SCAN, List.of(), block));
        p.add(new InspectedElement(Map.of("tag", "button", "text", "Экспорт"), null, null,
                new Locator("(//button)[3]", "tag", true, false), List.of(), true, InspectedElement.SCAN, List.of(), testId));
        InspectionSnapshots.save(List.of(p), "run-s", out);

        List<PageInspection> merged = InspectionSnapshots.merge(out, "run-s");
        assertThat(merged).hasSize(1);
        assertThat(merged.get(0).elements()).extracting(InspectedElement::structure)
                .containsExactlyInAnyOrder(record, block, testId);
    }
}
