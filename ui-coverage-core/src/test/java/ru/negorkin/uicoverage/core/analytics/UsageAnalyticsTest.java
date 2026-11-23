package ru.negorkin.uicoverage.core.analytics;

import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.model.*;
import ru.negorkin.uicoverage.core.normalize.UrlNormalizer;
import ru.negorkin.uicoverage.core.report.CoverageCalculator;
import ru.negorkin.uicoverage.core.report.CoverageReport;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class UsageAnalyticsTest {

    // ── CSV formats ─────────────────────────────────────────────────────────────

    @Test
    public void yandexMetricaExport() {
        UsageData d = UsageCsvReader.parse("﻿\"Адрес страницы\";\"Визиты\";\"Просмотры\"\n"
                + "\"Итого и средние\";\"\";\"\"\n"
                + "\"https://shop.example.com/orders/42?utm=x\";\"900\";\"1 234\"\n"
                + "\"https://shop.example.com/orders/43\";\"10\";\"16\"\n"
                + "\"https://shop.example.com/catalog\";\"5\";\"12,4\"\n");
        assertThat(d.pageViews()).containsEntry("https://shop.example.com/orders/42?utm=x", 1234L)
                .containsEntry("https://shop.example.com/catalog", 12L).hasSize(3);
    }

    @Test
    public void ga4ExportWithCommentLines() {
        UsageData d = UsageCsvReader.parse("# ----------------------------------------\n# Pages and screens\n#\n"
                + "Page path and screen class,Views,Users\n/catalog,\"1,500\",300\n/orders/7,700,90\n");
        assertThat(d.pageViews()).containsExactlyInAnyOrderEntriesOf(Map.of("/catalog", 1500L, "/orders/7", 700L));
    }

    @Test
    public void matomoAndElementClicks() {
        assertThat(UsageCsvReader.parse("label\tnb_visits\tnb_hits\n/login\t40\t55\n").pageViews())
                .containsEntry("/login", 55L);

        UsageData clicks = UsageCsvReader.parse("page,element,clicks\n/catalog,buy-button,320\n,Помощь,15\n");
        assertThat(clicks.elements()).containsExactly(
                new UsageData.ElementClicks("/catalog", "buy-button", 320),
                new UsageData.ElementClicks(null, "Помощь", 15));
        assertThat(clicks.pageViews()).isEmpty();
    }

    @Test
    public void unrecognisedFileFailsClearly() {
        assertThatThrownBy(() -> UsageCsvReader.parse("a,b\n1,2\n")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("No page/url or element column");
        assertThat(UsageCsvReader.parse("")).isEqualTo(UsageData.empty());
    }

    // ── weights ─────────────────────────────────────────────────────────────────

    private static CoverageReport report() {
        CoverageInventory inv = new CoverageInventory();
        PageKey orders = new PageKey("/orders/{id}"), catalog = new PageKey("/catalog");
        // orders: 1 of 2 covered (50%); catalog: 2 of 2 covered (100%)
        inv.merge(DiscoveredElement.builder(orders, Selector.ofDataTestId("pay"), Origin.PAGE_OBJECT).displayName("Pay").build(), Origin.PAGE_OBJECT);
        inv.merge(DiscoveredElement.builder(orders, Selector.ofId("cancel"), Origin.PAGE_OBJECT).displayName("Cancel").build(), Origin.PAGE_OBJECT);
        inv.markTouched(new ElementKey(orders, Selector.ofDataTestId("pay")), InteractionType.INTERACTED);
        PoLocator buy = PoLocator.of(PoLocator.Step.css(".buy", true));
        inv.merge(DiscoveredElement.builder(catalog, buy.toSelector(), Origin.PAGE_OBJECT).displayName("Buy").locator(buy).build(), Origin.PAGE_OBJECT);
        inv.merge(DiscoveredElement.builder(catalog, Selector.ofId("help"), Origin.PAGE_OBJECT).displayName("Помощь").build(), Origin.PAGE_OBJECT);
        inv.markTouched(new ElementKey(catalog, buy.toSelector()), InteractionType.INTERACTED);
        inv.markTouched(new ElementKey(catalog, Selector.ofId("help")), InteractionType.INTERACTED);
        return new CoverageCalculator(List.of()).calculate(inv);
    }

    @Test
    public void riskIsUsageTimesUncoveredShare() {
        UsageData data = new UsageData(Map.of(
                "https://app/orders/1", 300L, "https://app/orders/2?x=1", 300L,   // → /orders/{id}: 600
                "https://app/catalog", 300L,
                "https://app/admin", 100L),                                         // traffic, no tests at all
                List.of(new UsageData.ElementClicks("/orders/9", "pay", 50),         // test id, covered
                        new UsageData.ElementClicks(null, "cancel", 30),              // bare id, uncovered
                        new UsageData.ElementClicks("/catalog", ".buy", 15),          // locator, covered
                        new UsageData.ElementClicks(null, "Unknown widget", 5)));
        UsageReport u = UsageWeights.compute(report(), data, new UrlNormalizer("", List.of(), List.of()));

        assertThat(u.pages()).extracting(UsageReport.PageUsage::page).containsExactly("/orders/{id}", "/admin", "/catalog");
        UsageReport.PageUsage orders = u.pages().get(0);
        assertThat(orders.views()).isEqualTo(600);
        assertThat(orders.share()).isEqualTo(0.6);
        assertThat(orders.risk()).as("0.6 × (1 − 50%)").isEqualTo(0.3);
        assertThat(u.pages().get(1).tested()).isFalse();
        assertThat(u.pages().get(1).risk()).as("no tests: whole share").isEqualTo(0.1);
        assertThat(u.pages().get(2).risk()).isZero();
        assertThat(u.weightedInteraction()).as("0.6×50 + 0.3×100 + 0.1×0").isEqualTo(60.0);

        assertThat(u.elements()).extracting(UsageReport.ElementUsage::element, UsageReport.ElementUsage::matchedBy,
                        UsageReport.ElementUsage::state)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("Cancel", "id", "NEVER_IN_DOM"),
                        org.assertj.core.groups.Tuple.tuple("Unknown widget", "не найден в отчёте", "NOT_FOUND"),
                        org.assertj.core.groups.Tuple.tuple("Pay", "testid", "COVERED"),
                        org.assertj.core.groups.Tuple.tuple("Buy", "selector", "COVERED"));
        assertThat(u.elements().get(0).risk()).isEqualTo(0.3);
    }

    @Test
    public void usageGoesIntoTheReport() {
        CoverageReport r = report();
        UsageReport u = UsageWeights.compute(r, new UsageData(Map.of("/catalog", 1L), List.of()),
                new UrlNormalizer("", List.of(), List.of()));
        CoverageReport weighted = r.withUsage(u).withUnmappedPageObjects(List.of("X"));
        assertThat(weighted.getUsage()).isSameAs(u);
        assertThat(weighted.getUnmappedPageObjects()).containsExactly("X");
        assertThat(r.getUsage()).isNull();
    }
}
