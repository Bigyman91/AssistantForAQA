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
import ru.negorkin.uicoverage.example.junit5.pages.StatesPage;
import ru.negorkin.uicoverage.fixtures.LocalSite;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverage;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** State coverage: which states each element was seen in, and which expected ones no test reached. */
class StatesTest {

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
    void expectedStatesAreTracked() {
        Selenide.open("/states.html");
        StatesPage page = new StatesPage();

        page.submit.shouldBe(Condition.disabled);           // disabled, verified
        page.email.setValue("not-an-email");                // acted on it while empty
        page.email.shouldHave(Condition.value("not-an-email"));   // filled + invalid, verified
        page.agree.click();                                  // unchecked → checked (seen before the click: unchecked)
        page.submit.click();                                 // enabled now
        page.more.click();                                   // collapsed before the click

        Map<String, CoverageEntry> e = UiCoverage.current().orElseThrow().inventory()
                .entriesForPage(new PageKey("/states.html")).stream()
                .collect(Collectors.toMap(CoverageEntry::getDisplayName, Function.identity(), (a, b) -> a));

        assertThat(e.get("Submit").getObservedStates())
                .containsEntry("disabled", InteractionType.VERIFIED)
                .containsEntry("enabled", InteractionType.INTERACTED);
        assertThat(e.get("Submit").getMissingStates()).isEmpty();

        assertThat(e.get("Email").getObservedStates()).containsKeys("empty", "filled", "invalid");
        assertThat(e.get("Email").getObservedStates().get("filled")).isEqualTo(InteractionType.VERIFIED);
        assertThat(e.get("Email").getMissingStates()).isEmpty();

        assertThat(e.get("Agree").getMissingStates()).as("never seen checked").containsExactly("checked");
        assertThat(e.get("More").getMissingStates()).as("never seen expanded").containsExactly("expanded");
        assertThat(e.get("More").getExpectedStates()).containsExactly("collapsed", "expanded");
    }
}
