package ru.negorkin.uicoverage.selenide.dom;

import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.negorkin.uicoverage.core.inventory.CoverageInventory;
import ru.negorkin.uicoverage.core.model.*;
import ru.negorkin.uicoverage.core.normalize.ElementKeyResolver;
import ru.negorkin.uicoverage.selenide.engine.ElementInfo;
import ru.negorkin.uicoverage.selenide.engine.ScanOptions;
import ru.negorkin.uicoverage.selenide.engine.SelectorEngine;

import java.util.List;
import java.util.Map;

/**
 * Discovers interactive elements on the current page via {@link SelectorEngine}
 * and merges them into {@link CoverageInventory}.
 */
public class DomInventoryScanner {

    private static final Logger LOG = LoggerFactory.getLogger(DomInventoryScanner.class);

    static final String DEFAULT_ELEMENT_SELECTOR =
            "button,a[href],input,select,textarea,[role=button],[data-testid]";

    private final CoverageInventory  inventory;
    private final ElementKeyResolver resolver;
    private final SelectorEngine     engine;
    private final ScanOptions        options;

    public DomInventoryScanner(CoverageInventory inventory,
                               ElementKeyResolver resolver,
                               String elementSelector,
                               List<String> ignoreSelectors) {
        this(inventory, resolver, elementSelector, ignoreSelectors, new SelectorEngine());
    }

    public DomInventoryScanner(CoverageInventory inventory,
                               ElementKeyResolver resolver,
                               String elementSelector,
                               List<String> ignoreSelectors,
                               SelectorEngine engine) {
        this.inventory = inventory;
        this.resolver  = resolver;
        this.engine    = engine;
        this.options   = ScanOptions.coverage(
                elementSelector != null && !elementSelector.isBlank() ? elementSelector : DEFAULT_ELEMENT_SELECTOR,
                ignoreSelectors);
    }

    public SelectorEngine engine() {
        return engine;
    }

    /**
     * Execute the DOM scan for the given page.
     * Called from {@link ru.negorkin.uicoverage.selenide.listener.CoverageWebDriverListener}
     * after each navigation.
     */
    public void scan(WebDriver driver, PageKey pageKey) {
        if (!(driver instanceof JavascriptExecutor)) return;
        try {
            for (ElementInfo info : engine.scan(driver, options).elements()) {
                Map<String, String> attrs = info.attributes();
                ElementKey key = resolver.fromAttributes(pageKey, attrs);
                String displayName = firstNonBlank(
                        attrs.get("id"), attrs.get("ariaLabel"), attrs.get("text"),
                        attrs.get("testid"), attrs.get("tag"));
                DiscoveredElement el = DiscoveredElement.builder(pageKey, key.getSelector(), Origin.DOM_SCAN)
                        .displayName(displayName != null ? displayName : key.getSelector().getValue())
                        .build();
                inventory.merge(el, Origin.DOM_SCAN);
            }
        } catch (Exception e) {
            LOG.warn("[UiCoverage] DOM inventory scan failed for {}: {}", pageKey, e.getMessage());
        }
    }

    /**
     * Resolve the {@link ElementKey} for a specific {@link WebElement} during an interaction.
     * Uses the same engine as the full-page scan, so keys are consistent.
     */
    public ElementKey resolveElement(WebDriver driver, PageKey pageKey, WebElement element) {
        if (!(driver instanceof JavascriptExecutor)) {
            return resolver.fromAttributes(pageKey, Map.of());
        }
        try {
            ElementInfo info = engine.describe(driver, element);
            if (info != null) {
                return resolver.fromAttributes(pageKey, info.attributes());
            }
            LOG.warn("[UiCoverage] resolveElement: engine returned no description");
        } catch (Exception e) {
            LOG.warn("[UiCoverage] Could not resolve element key via JS: {}", e.toString());
        }
        return new ElementKey(pageKey, Selector.fromString("unknown"));
    }

    private static String firstNonBlank(String... vals) {
        for (String v : vals) if (v != null && !v.isBlank()) return v;
        return null;
    }
}
