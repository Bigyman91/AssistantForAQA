package ru.negorkin.uicoverage.core.inventory;

import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.model.*;

import static org.assertj.core.api.Assertions.assertThat;

public class CoverageInventoryTest {

    private DiscoveredElement po(PageKey page, Selector sel, String name) {
        return DiscoveredElement.builder(page, sel, Origin.PAGE_OBJECT)
                .displayName(name)
                .declaredIn("ru.example.OrderPage#" + name)
                .build();
    }

    @Test
    void merging_same_key_from_two_origins_combines_origins() {
        CoverageInventory inv = new CoverageInventory();
        PageKey page  = new PageKey("/orders/{id}");
        Selector sel  = Selector.fromString("#submit");

        inv.merge(po(page, sel, "Submit"), Origin.PAGE_OBJECT);
        DiscoveredElement dom = DiscoveredElement.builder(page, sel, Origin.DOM_SCAN)
                .displayName("Submit")
                .build();
        inv.merge(dom, Origin.DOM_SCAN);

        CoverageEntry e = inv.get(new ElementKey(page, sel)).orElseThrow();
        assertThat(e.getOrigins()).containsExactlyInAnyOrder(Origin.PAGE_OBJECT, Origin.DOM_SCAN);
        assertThat(e.isInPageObject()).isTrue();
        assertThat(e.isInDom()).isTrue();
    }

    @Test
    void id_shorthand_and_attribute_selector_collapse_into_one_entry() {
        CoverageInventory inv = new CoverageInventory();
        PageKey page = new PageKey("/p");

        inv.merge(po(page, Selector.fromString("#checkout"), "Checkout"), Origin.PAGE_OBJECT);
        DiscoveredElement dom = DiscoveredElement.builder(page,
                Selector.fromString("[id=\"checkout\"]"), Origin.DOM_SCAN).build();
        inv.merge(dom, Origin.DOM_SCAN);

        assertThat(inv.size()).isEqualTo(1);
    }

    @Test
    void markTouched_on_ghost_creates_dom_entry_and_sets_touched() {
        CoverageInventory inv = new CoverageInventory();
        PageKey page = new PageKey("/p");
        ElementKey ghost = new ElementKey(page, Selector.fromString("#unexpected"));

        inv.markTouched(ghost, InteractionType.INTERACTED);

        CoverageEntry e = inv.get(ghost).orElseThrow();
        assertThat(e.isGhost()).isTrue();
        assertThat(e.isTouched()).isTrue();
        assertThat(e.getMaxInteraction()).isEqualTo(InteractionType.INTERACTED);
    }

    @Test
    void uncovered_declared_state_holds_when_po_element_never_touched() {
        CoverageInventory inv = new CoverageInventory();
        PageKey page = new PageKey("/p");
        ElementKey key = new ElementKey(page, Selector.fromString("#cancel"));

        inv.merge(po(page, key.getSelector(), "Cancel"), Origin.PAGE_OBJECT);

        CoverageEntry e = inv.get(key).orElseThrow();
        assertThat(e.isUncoveredDeclared()).isTrue();
        assertThat(e.isNeverInDom()).isTrue();
        assertThat(e.isGhost()).isFalse();
    }

    @Test
    void visited_interaction_records_only_visited_level() {
        CoverageInventory inv = new CoverageInventory();
        PageKey page = new PageKey("/p");
        ElementKey key = new ElementKey(page, Selector.fromString("#x"));

        inv.markTouched(key, InteractionType.VISITED);
        CoverageEntry e = inv.get(key).orElseThrow();
        assertThat(e.getMaxInteraction()).isEqualTo(InteractionType.VISITED);
    }

    @Test
    void verified_is_deeper_than_interacted() {
        CoverageInventory inv = new CoverageInventory();
        PageKey page = new PageKey("/p");
        ElementKey key = new ElementKey(page, Selector.fromString("#x"));

        inv.markTouched(key, InteractionType.INTERACTED);
        inv.markTouched(key, InteractionType.VERIFIED);

        CoverageEntry e = inv.get(key).orElseThrow();
        assertThat(e.getMaxInteraction()).isEqualTo(InteractionType.VERIFIED);
        assertThat(e.getInteractionCount()).isEqualTo(2);
    }
}
