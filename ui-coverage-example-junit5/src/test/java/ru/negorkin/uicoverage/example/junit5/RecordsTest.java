package ru.negorkin.uicoverage.example.junit5;

import com.codeborne.selenide.Condition;
import com.codeborne.selenide.Configuration;
import com.codeborne.selenide.Selenide;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import ru.negorkin.uicoverage.core.model.CoverageEntry;
import ru.negorkin.uicoverage.core.model.InteractionType;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.example.junit5.pages.RecordsPage;
import ru.negorkin.uicoverage.fixtures.LocalSite;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverage;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Fields declared from their block ({@code filters.$x(...)}) and record methods ({@code orderRowOpen(id)}) count. */
class RecordsTest {

    private static LocalSite site;

    @BeforeAll
    static void setUp() {
        site = LocalSite.start();
        Configuration.browser = "chrome";
        Configuration.headless = true;
        Configuration.baseUrl = site.baseUrl();
    }

    @AfterAll
    static void tearDown() {
        Selenide.closeWebDriver();
        site.close();
    }

    @Test
    void blockFieldsAndRecordMethodsAreCovered() {
        Selenide.open("/records.html");
        RecordsPage page = new RecordsPage();
        String id = "8c1d0b7a-2e3f-4a5b-8c9d-0e1f2a3b4c5d";    // in a real test: the order created via the API

        page.filtersProduct.setValue("Монитор");
        page.find.click();
        page.orderRowOpen(id).click();
        page.orderRowStatus(id).shouldHave(Condition.text("Открыт"));
        page.articleLike("second-post").click();

        Map<String, CoverageEntry> e = UiCoverage.current().orElseThrow().inventory()
                .entriesForPage(new PageKey("/records.html")).stream()
                .filter(x -> x.getDisplayName() != null)
                .collect(Collectors.toMap(CoverageEntry::getDisplayName, Function.identity(), (a, b) -> a));

        assertThat(e.get("Фильтры: Продукт").getMaxInteraction()).isEqualTo(InteractionType.INTERACTED);
        assertThat(e.get("Найти").getMaxInteraction()).isEqualTo(InteractionType.INTERACTED);
        assertThat(e.get("Строка заказа: Открыть").getMaxInteraction()).isEqualTo(InteractionType.INTERACTED);
        assertThat(e.get("Строка заказа: Статус").getMaxInteraction()).isEqualTo(InteractionType.VERIFIED);
        assertThat(e.get("Статья: Like").getMaxInteraction()).isEqualTo(InteractionType.INTERACTED);
        assertThat(e.values()).as("nothing the test touched is a ghost").noneMatch(CoverageEntry::isGhost);
    }
}
