package ru.negorkin.uicoverage.selenide.listener;

import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.core.normalize.ElementKeyResolver;
import ru.negorkin.uicoverage.core.normalize.UrlNormalizer;
import ru.negorkin.uicoverage.selenide.dom.DomInventoryScanner;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

public class FramePageKeyTest {

    private final CoverageWebDriverListener listener = new CoverageWebDriverListener(new CoverageInventory(),
            new UrlNormalizer("", List.of(), List.of()),
            new DomInventoryScanner(new CoverageInventory(), new ElementKeyResolver(true), null, List.of()));

    @Test
    public void framesWithoutOwnUrlAreKeyedByParentAndSelector() {
        assertThat(listener.pageOf("http://app/orders/42?tab=1::#card-frame")).isEqualTo(new PageKey("/orders/{id}::#card-frame"));
        assertThat(listener.pageOf("http://app/payment.html")).isEqualTo(new PageKey("/payment.html"));
        assertThat(listener.pageOf("about:blank::frame").getTemplate()).isEqualTo("__unknown__::frame");
    }

    @Test
    public void fragmentIsDroppedOnlyFromTheDocumentPart() {        assertThat(CoverageWebDriverListener.withoutFragment("http://app/a#top")).isEqualTo("http://app/a");
        assertThat(CoverageWebDriverListener.withoutFragment("http://app/a#top::#note")).isEqualTo("http://app/a::#note");
        assertThat(CoverageWebDriverListener.withoutFragment("http://app/a::#note"))
                .isNotEqualTo(CoverageWebDriverListener.withoutFragment("http://app/a::#other"));
    }

    @Test
    public void hash_route_counts_as_navigation() {
        // HashRouter: the page lives in the fragment, so a route change must not look like "same URL"
        assertThat(CoverageWebDriverListener.withoutFragment("http://app/#/customers/1"))
                .isNotEqualTo(CoverageWebDriverListener.withoutFragment("http://app/#/customers/2"));
        assertThat(CoverageWebDriverListener.withoutFragment("http://app/#/customers/1"))
                .isNotEqualTo(CoverageWebDriverListener.withoutFragment("http://app/#/orders/1"));
        // the same route with another query is another page, exactly as for a plain path
        assertThat(CoverageWebDriverListener.withoutFragment("http://app/#/customers?page=1"))
                .isNotEqualTo(CoverageWebDriverListener.withoutFragment("http://app/#/customers?page=2"));
        // an ordinary anchor is still dropped
        assertThat(CoverageWebDriverListener.withoutFragment("http://app/customers#top"))
                .isEqualTo(CoverageWebDriverListener.withoutFragment("http://app/customers#main"));
    }
}
