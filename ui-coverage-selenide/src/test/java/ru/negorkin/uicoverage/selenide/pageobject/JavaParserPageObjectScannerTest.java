package ru.negorkin.uicoverage.selenide.pageobject;

import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.model.Origin;
import ru.negorkin.uicoverage.core.model.SelectorType;
import ru.negorkin.uicoverage.core.normalize.ElementKeyResolver;
import ru.negorkin.uicoverage.core.normalize.UrlNormalizer;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link JavaParserPageObjectScanner}.
 *
 * Fixture PageObject classes live in
 * {@code src/test/java/ru/negorkin/uicoverage/selenide/pageobject/fixtures/}.
 */
public class JavaParserPageObjectScannerTest {

    private static final Path SOURCE_ROOT =
            Paths.get("src/test/java");

    private JavaParserPageObjectScanner scanner(CoverageInventory inventory) {
        UrlNormalizer urlNorm = new UrlNormalizer("", List.of(), List.of());
        return new JavaParserPageObjectScanner(
                List.of(SOURCE_ROOT),
                List.of("ru.negorkin.uicoverage.selenide.pageobject.fixtures"),
                true,  // followInheritance
                5,
                Map.of(),
                urlNorm,
                inventory
        );
    }

    @Test
    void order_page_has_five_elements_including_two_from_base() {
        CoverageInventory inv = new CoverageInventory();
        scanner(inv).scan();

        long orderPageElements = inv.allEntries().stream()
                .filter(e -> e.getKey().getPageKey().getTemplate().equals("/orders/{id}"))
                .count();

        // submitButton, cancelButton, orderItems — 3 own fields
        // header, footer — 2 from BasePage
        // debugPanel excluded (@UiElement ignore=true)
        assertThat(orderPageElements).isEqualTo(5);
    }

    @Test
    void debug_panel_field_is_excluded() {
        CoverageInventory inv = new CoverageInventory();
        scanner(inv).scan();

        boolean hasDebug = inv.allEntries().stream()
                .anyMatch(e -> e.getDeclaredIn() != null
                        && e.getDeclaredIn().contains("debugPanel"));
        assertThat(hasDebug).isFalse();
    }

    @Test
    void submit_button_has_data_testid_selector() {
        CoverageInventory inv = new CoverageInventory();
        scanner(inv).scan();

        boolean found = inv.allEntries().stream()
                .filter(e -> "/orders/{id}".equals(e.getKey().getPageKey().getTemplate()))
                .filter(e -> e.getDeclaredIn() != null && e.getDeclaredIn().contains("submitButton"))
                .anyMatch(e -> e.getKey().getSelector().getType() == SelectorType.DATA_TESTID);
        assertThat(found).isTrue();
    }

    @Test
    void all_page_object_elements_have_po_origin() {
        CoverageInventory inv = new CoverageInventory();
        scanner(inv).scan();

        boolean allPo = inv.allEntries().stream()
                .allMatch(e -> e.getOrigins().contains(Origin.PAGE_OBJECT));
        assertThat(allPo).isTrue();
    }

    @Test
    void page_key_matches_page_annotation_url() {        CoverageInventory inv = new CoverageInventory();
        scanner(inv).scan();

        // OrderPage is annotated @Page(url = "/orders/{id}")
        boolean found = inv.allEntries().stream()
                .anyMatch(e -> "/orders/{id}".equals(e.getKey().getPageKey().getTemplate()));
        assertThat(found).isTrue();
    }

    @Test
    void aliases_of_page_are_mapped_to_the_declaring_page() {
        UrlNormalizer urlNorm = new UrlNormalizer("", List.of(), List.of());
        new JavaParserPageObjectScanner(List.of(SOURCE_ROOT),
                List.of("ru.negorkin.uicoverage.selenide.pageobject.fixtures"),
                true, 5, Map.of(), urlNorm, new CoverageInventory()).scan();

        // drawer fields declared for /reviews are matched on /reviews/{id} too (react-admin Drawer)
        assertThat(urlNorm.normalizeLiveUrl("https://app.example.com/reviews/606").getTemplate()).isEqualTo("/reviews");
        assertThat(urlNorm.normalizeLiveUrl("https://app.example.com/reviews/new").getTemplate()).isEqualTo("/reviews");
        assertThat(urlNorm.normalizeLiveUrl("https://app.example.com/reviews").getTemplate()).isEqualTo("/reviews");
        // another page with a dynamic segment stays separate
        assertThat(urlNorm.normalizeLiveUrl("https://app.example.com/orders/42").getTemplate()).isEqualTo("/orders/{id}");
    }
}
