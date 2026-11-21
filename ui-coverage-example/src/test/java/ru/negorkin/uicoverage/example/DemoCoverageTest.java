package ru.negorkin.uicoverage.example;

import com.codeborne.selenide.Selenide;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.model.CoverageEntry;
import ru.negorkin.uicoverage.core.model.InteractionType;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.example.pages.DemoPage;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Opens a local HTML page over HTTP, interacts with 4 of 10 declared elements and reads 2 more.
 * After the suite the {@link ru.negorkin.uicoverage.selenide.testng.TestNGCoverageListener}
 * writes the coverage report.
 *
 * <p>The listener is registered via {@code META-INF/services} — no {@code @Listeners} needed.</p>
 */
public class DemoCoverageTest {

    @BeforeClass(alwaysRun = true)
    public void setUp() throws Exception {
        ExampleEnvironment.start();
    }

    @AfterClass(alwaysRun = true)
    public void tearDown() {
        Selenide.closeWebDriver();
    }

    @Test
    public void coverFourElementsAndVerifyTwo() {
        Selenide.open("/demo.html");

        DemoPage page = new DemoPage();

        // INTERACTED — 4 elements
        page.addressInput.sendKeys("123 Main Street");
        page.phoneInput.sendKeys("+155512345");
        page.applyPromoButton.click();
        page.submitButton.click();

        // VERIFIED — 2 elements read
        page.totalPrice.getText();
        page.deliverySelect.getText();

        CoverageInventory inventory = ExampleEnvironment.bean(CoverageInventory.class);
        List<CoverageEntry> entries = inventory.entriesForPage(new PageKey("/demo.html"));

        long declared  = entries.stream().filter(CoverageEntry::isInPageObject).count();
        long touched   = entries.stream().filter(CoverageEntry::isTouched).count();
        long untouched = entries.stream().filter(CoverageEntry::isUncoveredDeclared).count();

        System.out.println("=== INVENTORY /demo.html ===");
        entries.forEach(e -> System.out.println("  " + e.getKey() + " origins=" + e.getOrigins()
                + " touched=" + e.isTouched() + " max=" + e.getMaxInteraction()));
        System.out.println("declared=" + declared + " touched=" + touched + " untouched=" + untouched);

        assertThat(declared).as("PageObject declared elements").isEqualTo(10);
        assertThat(touched).as("touched elements").isEqualTo(6);
        assertThat(untouched).as("uncovered declared elements").isEqualTo(4);

        // A Selenide click is an interaction, not a verification (Selenide checks visibility before clicking).
        assertThat(maxOf(entries, "Apply promo button")).isEqualTo(InteractionType.INTERACTED);
        assertThat(maxOf(entries, "Total price")).isEqualTo(InteractionType.VERIFIED);
    }

    private static InteractionType maxOf(List<CoverageEntry> entries, String displayName) {
        return entries.stream().filter(e -> displayName.equals(e.getDisplayName()))
                .findFirst().orElseThrow().getMaxInteraction();
    }
}
