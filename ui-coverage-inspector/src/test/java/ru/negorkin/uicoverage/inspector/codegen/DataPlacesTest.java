package ru.negorkin.uicoverage.inspector.codegen;

import org.testng.annotations.Test;
import ru.negorkin.uicoverage.inspector.InspectedElement;
import ru.negorkin.uicoverage.selenide.engine.ElementStructure;
import ru.negorkin.uicoverage.selenide.engine.ElementStructure.Block;
import ru.negorkin.uicoverage.selenide.engine.ElementStructure.Inner;
import ru.negorkin.uicoverage.selenide.engine.Locator;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Several visits of one page: data at one place, different states at one place, a list seen with one row. */
public class DataPlacesTest {

    private static final String AUTHOR_PATH = "body > app-root > div.banner > div > a";
    private static final ElementStructure CONTENT_FREE = new ElementStructure(ElementStructure.PLAIN, null, null, null,
            null, null, new Inner("//div[contains(@class, 'banner')]//a[contains(@class, 'author')]", "class"));

    private static InspectedElement el(String text, String path, String xpath, ElementStructure st) {
        return new InspectedElement(Map.of("tag", "a", "text", text, "cssPath", path), null, null,
                new Locator(xpath, "text", false, false), List.of(), true, InspectedElement.SCAN, List.of(), st);
    }

    private static ElementStructure plainWithAlt() {
        return new ElementStructure(ElementStructure.PLAIN, null, null, null, null, null, null, false, CONTENT_FREE);
    }

    @Test
    public void manyValuesAtOnePlaceAreDataOneContentFreeElementRemains() {
        List<InspectedElement> visits = List.of(
                el("Иван Петров", AUTHOR_PATH, "//a[normalize-space()='Иван Петров']", plainWithAlt()),
                el("Анна Смирнова", AUTHOR_PATH, "//a[normalize-space()='Анна Смирнова']", plainWithAlt()),
                el("Олег Ким", AUTHOR_PATH, "//a[normalize-space()='Олег Ким']", plainWithAlt()),
                el("Мария Лис", AUTHOR_PATH, "//a[normalize-space()='Мария Лис']", plainWithAlt()));

        List<InspectedElement> out = PageObjectGenerator.withoutDataLocators(visits);

        assertThat(out).singleElement().satisfies(e -> {
            assertThat(e.xpath().value()).isEqualTo(CONTENT_FREE.inner().xpath());
            assertThat(e.structure()).isNull();
            assertThat(e.label()).as("not named after one visit's data").isEqualTo("a");
        });
    }

    @Test
    public void fewUiLabelsAtOnePlaceAreStatesEachStays() {
        String path = "body > nav > ul > li:nth-of-type(2) > a";
        List<InspectedElement> visits = List.of(
                el("Sign in", path, "//a[normalize-space()='Sign in']", plainWithAlt()),
                el("New Article", path, "//a[normalize-space()='New Article']", plainWithAlt()));

        assertThat(PageObjectGenerator.withoutDataLocators(visits)).extracting(InspectedElement::label)
                .containsExactly("Sign in", "New Article");
    }

    @Test
    public void listSeenWithASingleRowIsTheSameList() {
        ElementStructure record = new ElementStructure(ElementStructure.RECORD, new Block("//table", null, "orders"),
                "tr[@data-row='%s']", "data-row", "%s", "a1", new Inner(".//button", "tag"));
        InspectedElement inRecord = el("Открыть", "body > table > tbody > tr:nth-of-type(2) > td > button",
                "(//button)[2]", record);
        InspectedElement aloneOnce = el("Открыть", "body > table > tbody > tr > td > button",
                "//button[normalize-space()='Открыть']", null);

        assertThat(PageObjectGenerator.withoutDataLocators(List.of(aloneOnce, inRecord))).containsExactly(inRecord);
    }
}
