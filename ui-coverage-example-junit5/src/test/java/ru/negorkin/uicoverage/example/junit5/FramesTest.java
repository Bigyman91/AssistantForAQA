package ru.negorkin.uicoverage.example.junit5;

import com.codeborne.selenide.Condition;
import com.codeborne.selenide.Configuration;
import com.codeborne.selenide.Selenide;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.model.CoverageEntry;
import ru.negorkin.uicoverage.core.model.InteractionType;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.example.junit5.pages.FramesPage;
import ru.negorkin.uicoverage.example.junit5.pages.NoteFrame;
import ru.negorkin.uicoverage.example.junit5.pages.PaymentFrame;
import ru.negorkin.uicoverage.fixtures.LocalSite;
import ru.negorkin.uicoverage.selenide.runtime.UiCoverage;

import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * iframes: a frame with its own URL is a page of its own ({@code /payment.html}); a srcdoc frame is
 * {@code /frames.html::#note}. Switching frames is followed, nothing inside frames is a ghost, and the
 * page screenshot is never taken from inside a frame.
 */
class FramesTest {

    private static final PageKey FRAMES = new PageKey("/frames.html");
    private static final PageKey PAYMENT = new PageKey("/payment.html");
    private static final PageKey NOTE = new PageKey("/frames.html::#note");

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
    void framesAreTrackedAsTheirOwnPages() {
        Selenide.open("/frames.html");
        FramesPage top = new FramesPage();
        top.topButton.click();

        Selenide.switchTo().frame("pay");
        PaymentFrame payment = new PaymentFrame();
        payment.card.setValue("4111 1111 1111 1111");
        payment.pay.click();

        Selenide.switchTo().defaultContent();
        Selenide.switchTo().frame("note");
        new NoteFrame().ok.click();

        Selenide.switchTo().defaultContent();
        top.topButton.shouldBe(Condition.visible);

        CoverageInventory inventory = UiCoverage.current().orElseThrow().inventory();
        assertThat(byName(inventory, PAYMENT).get("Card number").getMaxInteraction()).isEqualTo(InteractionType.INTERACTED);
        assertThat(byName(inventory, PAYMENT).get("Pay").getMaxInteraction()).isEqualTo(InteractionType.INTERACTED);
        assertThat(byName(inventory, NOTE).get("Got it").getMaxInteraction()).isEqualTo(InteractionType.INTERACTED);
        assertThat(byName(inventory, FRAMES).get("Top button").getMaxInteraction()).isEqualTo(InteractionType.VERIFIED);

        for (PageKey page : new PageKey[]{FRAMES, PAYMENT, NOTE}) {
            assertThat(inventory.entriesForPage(page)).as("ghosts on %s", page).noneMatch(CoverageEntry::isGhost);
        }
        assertThat(inventory.visitedPages()).contains(FRAMES, PAYMENT, NOTE);

        // screenshot only of the top-level page, boxes only for its elements
        assertThat(inventory.screenshot(FRAMES)).hasValueSatisfying(s -> assertThat(s.fullPage()).isTrue());
        assertThat(inventory.screenshot(PAYMENT)).isEmpty();
        assertThat(inventory.screenshot(NOTE)).isEmpty();
        assertThat(byName(inventory, FRAMES).get("Top button").getRect()).isNotNull();
    }

    private static Map<String, CoverageEntry> byName(CoverageInventory inventory, PageKey page) {
        return inventory.entriesForPage(page).stream()
                .collect(Collectors.toMap(CoverageEntry::getDisplayName, Function.identity(), (a, b) -> a));
    }
}
