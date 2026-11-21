package ru.negorkin.uicoverage.core.merge;

import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.model.*;
import ru.negorkin.uicoverage.core.report.CoverageReport;
import ru.negorkin.uicoverage.core.report.CoverageThresholdException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class SnapshotsTest {

    private static final PageKey CATALOG = new PageKey("/catalog");
    private static final PageKey ORDERS  = new PageKey("/orders/{id}");

    private static final PoLocator BUY = PoLocator.of(PoLocator.Step.css(".buy", false));
    private static final Selector BUY_SEL = BUY.toSelector();
    private static final Selector SAVE = Selector.ofDataTestId("save");

    /** Fork A: declared both fields, touched "buy" twice (INTERACTED), visited /catalog. */
    private static CoverageInventory forkA() {
        CoverageInventory inv = new CoverageInventory();
        inv.merge(DiscoveredElement.builder(CATALOG, BUY_SEL, Origin.PAGE_OBJECT)
                .displayName("Buy buttons").declaredIn("CatalogPage#buy").locator(BUY).build(), Origin.PAGE_OBJECT);
        inv.merge(DiscoveredElement.builder(ORDERS, SAVE, Origin.PAGE_OBJECT)
                .displayName("Save").declaredIn("OrdersPage#save").build(), Origin.PAGE_OBJECT);
        inv.merge(DiscoveredElement.builder(CATALOG, BUY_SEL, Origin.DOM_SCAN).build(), Origin.DOM_SCAN);
        inv.markPageVisited(CATALOG);
        inv.markTouched(new ElementKey(CATALOG, BUY_SEL), InteractionType.INTERACTED);
        inv.markTouched(new ElementKey(CATALOG, BUY_SEL), InteractionType.INTERACTED);
        return inv;
    }

    /** Fork B: same declarations, verified "buy" once, touched "save", one ghost, visited /orders. */
    private static CoverageInventory forkB() {
        CoverageInventory inv = new CoverageInventory();
        inv.merge(DiscoveredElement.builder(CATALOG, BUY_SEL, Origin.PAGE_OBJECT)
                .displayName("Buy buttons").declaredIn("CatalogPage#buy").locator(BUY).build(), Origin.PAGE_OBJECT);
        inv.merge(DiscoveredElement.builder(ORDERS, SAVE, Origin.PAGE_OBJECT)
                .displayName("Save").declaredIn("OrdersPage#save").build(), Origin.PAGE_OBJECT);
        inv.markPageVisited(ORDERS);
        inv.markTouched(new ElementKey(CATALOG, BUY_SEL), InteractionType.VERIFIED);
        inv.markTouched(new ElementKey(ORDERS, SAVE), InteractionType.INTERACTED);
        inv.markTouched(new ElementKey(ORDERS, Selector.ofId("stray")), InteractionType.INTERACTED);
        return inv;
    }

    private static InventorySnapshot snap(CoverageInventory inv, String runId) {
        return Snapshots.of(inv, runId, 2, 0, 50, true);
    }

    @Test
    public void mergeCombinesForks() {
        CoverageInventory merged = Snapshots.merge(List.of(snap(forkA(), "r1"), snap(forkB(), "r1")));

        CoverageEntry buy = merged.get(new ElementKey(CATALOG, BUY_SEL)).orElseThrow();
        assertThat(buy.getInteractionCount()).isEqualTo(3);
        assertThat(buy.getMaxInteraction()).isEqualTo(InteractionType.VERIFIED);
        assertThat(buy.getOrigins()).containsExactlyInAnyOrder(Origin.PAGE_OBJECT, Origin.DOM_SCAN, Origin.INTERACTION);
        assertThat(buy.getDeclaredIn()).isEqualTo("CatalogPage#buy");
        assertThat(buy.getLocator()).isEqualTo(".buy");
        assertThat(buy.isCollection()).isTrue();

        assertThat(merged.get(new ElementKey(ORDERS, SAVE)).orElseThrow().isTouched()).isTrue();
        CoverageEntry ghost = merged.get(new ElementKey(ORDERS, Selector.ofId("stray"))).orElseThrow();
        assertThat(ghost.isGhost()).isTrue();
        assertThat(merged.visitedPages()).containsExactlyInAnyOrder(CATALOG, ORDERS);
        assertThat(merged.size()).isEqualTo(3);
    }

    @Test
    public void untouchedEntriesStayUntouched() {
        CoverageInventory inv = new CoverageInventory();
        inv.merge(DiscoveredElement.builder(CATALOG, SAVE, Origin.PAGE_OBJECT).displayName("Save").build(), Origin.PAGE_OBJECT);
        CoverageEntry e = Snapshots.merge(List.of(snap(inv, ""))).get(new ElementKey(CATALOG, SAVE)).orElseThrow();
        assertThat(e.isTouched()).isFalse();
        assertThat(e.isUncoveredDeclared()).isTrue();
        assertThat(e.isNeverInDom()).isTrue();
    }

    @Test
    public void filesRoundTripAndFilterByRunId() throws IOException {
        Path raw = Files.createTempDirectory("uicov-raw");
        Snapshots.write(snap(forkA(), "r1"), raw.resolve("a.json"));
        Snapshots.write(snap(forkB(), "r1"), raw.resolve("b.json"));
        Snapshots.write(snap(forkB(), "old"), raw.resolve("stale.json"));
        Files.writeString(raw.resolve("not-json.txt"), "x");

        assertThat(Snapshots.readAll(raw, "r1")).hasSize(2);
        assertThat(Snapshots.readAll(raw, "")).hasSize(3);
        assertThat(Snapshots.readAll(raw.resolve("missing"), "r1")).isEmpty();
        assertThat(Snapshots.withLock(raw, () -> "locked")).isEqualTo("locked");
    }

    @Test
    public void mergeReportsWritesReportAndAppliesThresholds() throws IOException {
        Path out = Files.createTempDirectory("uicov-out");
        Path raw = out.resolve(Snapshots.RAW_DIR);
        Snapshots.write(Snapshots.of(forkA(), "r1", 2, 0, 10, true), raw.resolve("a.json"));
        Snapshots.write(Snapshots.of(forkB(), "r1", 2, 0, 10, true), raw.resolve("b.json"));

        CoverageReport report = MergeReports.merge(out, "r1");
        assertThat(report.getSummary().getVisitedPages()).isEqualTo(2);
        assertThat(out.resolve("report.json")).exists();
        assertThat(out.resolve("report.html")).exists();

        Snapshots.write(Snapshots.of(forkA(), "strict", 2, 0, 99, true), raw.resolve("strict.json"));
        assertThatThrownBy(() -> MergeReports.merge(out, "strict")).isInstanceOf(CoverageThresholdException.class);
        assertThatThrownBy(() -> MergeReports.merge(out, "nope")).isInstanceOf(IllegalStateException.class);
    }
}
