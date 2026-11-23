package ru.negorkin.uicoverage.core.analytics;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Real usage from web analytics: page views by URL and clicks by element.
 *
 * @param pageViews raw page URL or path → views (summed over files)
 * @param elements  element clicks; {@code page} may be null (element counted on any page)
 */
public record UsageData(Map<String, Long> pageViews, List<ElementClicks> elements) {

    /**
     * @param element test id, selector, {@code #id} or visible name — matched against report elements
     */
    public record ElementClicks(String page, String element, long clicks) {}

    public UsageData {
        pageViews = Map.copyOf(pageViews);
        elements = List.copyOf(elements);
    }

    public static UsageData empty() {
        return new UsageData(Map.of(), List.of());
    }

    public boolean isEmpty() {
        return pageViews.isEmpty() && elements.isEmpty();
    }

    public UsageData plus(UsageData other) {
        Map<String, Long> views = new LinkedHashMap<>(pageViews);
        other.pageViews.forEach((p, v) -> views.merge(p, v, Long::sum));
        List<ElementClicks> clicks = new ArrayList<>(elements);
        clicks.addAll(other.elements);
        return new UsageData(views, clicks);
    }
}
