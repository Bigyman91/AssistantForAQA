package ru.negorkin.uicoverage.core.inventory;

import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.core.model.PageObjectElement;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * PageObject fields grouped by page, so the browser side can locate them on a live page.
 *
 * <p>Filled once by the PageObject scanner; read on every DOM scan and interaction.</p>
 */
public class PageObjectRegistry {

    private final Map<PageKey, List<PageObjectElement>> byPage = new ConcurrentHashMap<>();

    public void register(PageObjectElement element) {
        List<PageObjectElement> list = byPage.computeIfAbsent(element.page(), p -> new CopyOnWriteArrayList<>());
        boolean duplicate = list.stream().anyMatch(e -> e.key().equals(element.key())
                && java.util.Objects.equals(e.declaredIn(), element.declaredIn()));
        if (!duplicate) list.add(element);
    }

    /**
     * Resolvable elements relevant to a live page: the page's own fields plus all
     * {@code @Fragment} (global) fields.
     */
    public List<PageObjectElement> forPage(PageKey page) {
        List<PageObjectElement> out = new ArrayList<>();
        addResolvable(out, byPage.get(page));
        if (!PageKey.GLOBAL.equals(page)) addResolvable(out, byPage.get(PageKey.GLOBAL));
        return out;
    }

    public List<PageObjectElement> all() {
        return byPage.values().stream().flatMap(List::stream).toList();
    }

    public boolean isEmpty() {
        return byPage.isEmpty();
    }

    private static void addResolvable(List<PageObjectElement> out, List<PageObjectElement> src) {
        if (src == null) return;
        for (PageObjectElement e : src) if (e.isResolvable()) out.add(e);
    }
}
