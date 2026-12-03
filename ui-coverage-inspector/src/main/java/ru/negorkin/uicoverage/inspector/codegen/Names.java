package ru.negorkin.uicoverage.inspector.codegen;

import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.inspector.InspectedElement;

import java.util.*;

/** Java identifiers from UI text: transliteration, camelCase, type suffixes, de-duplication. */
public final class Names {

    private static final int MAX_WORDS = 4;

    private static final Map<Character, String> TRANSLIT = new HashMap<>();
    static {
        String[][] t = {
                {"а", "a"}, {"б", "b"}, {"в", "v"}, {"г", "g"}, {"д", "d"}, {"е", "e"}, {"ё", "e"},
                {"ж", "zh"}, {"з", "z"}, {"и", "i"}, {"й", "y"}, {"к", "k"}, {"л", "l"}, {"м", "m"},
                {"н", "n"}, {"о", "o"}, {"п", "p"}, {"р", "r"}, {"с", "s"}, {"т", "t"}, {"у", "u"},
                {"ф", "f"}, {"х", "kh"}, {"ц", "ts"}, {"ч", "ch"}, {"ш", "sh"}, {"щ", "shch"},
                {"ъ", ""}, {"ы", "y"}, {"ь", ""}, {"э", "e"}, {"ю", "yu"}, {"я", "ya"}
        };
        for (String[] p : t) TRANSLIT.put(p[0].charAt(0), p[1]);
    }

    private Names() {}

    /** Russian → Latin; other characters unchanged. */
    public static String transliterate(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            char low = Character.toLowerCase(ch);
            String rep = TRANSLIT.get(low);
            if (rep == null) {
                sb.append(ch);
            } else if (Character.isUpperCase(ch) && !rep.isEmpty()) {
                sb.append(Character.toUpperCase(rep.charAt(0))).append(rep.substring(1));
            } else {
                sb.append(rep);
            }
        }
        return sb.toString();
    }

    /** Words of a phrase after transliteration; camelCase / kebab / snake are split too. */
    static List<String> words(String phrase) {
        String latin = transliterate(phrase == null ? "" : phrase)
                .replaceAll("([a-z])([A-Z])", "$1 $2");
        List<String> out = new ArrayList<>();
        for (String w : latin.split("[^A-Za-z0-9]+")) {
            if (!w.isBlank()) out.add(w.toLowerCase(Locale.ROOT));
            if (out.size() == MAX_WORDS) break;
        }
        return out;
    }

    public static String camel(String phrase) {
        List<String> w = words(phrase);
        if (w.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(w.get(0));
        for (int i = 1; i < w.size(); i++) sb.append(capitalize(w.get(i)));
        return safeStart(sb.toString());
    }

    public static String pascal(String phrase) {
        String c = camel(phrase);
        return c.isEmpty() ? "" : capitalize(c);
    }

    /** {@code /orders/{id}} → {@code OrdersPage}, {@code /catalog.html} → {@code CatalogPage}, {@code /} → {@code HomePage}. */
    public static String pageClassName(PageKey page) {
        return pageClassName(page, false);
    }

    /**
     * {@code qualified} also names the path parameters — to tell apart pages that differ only by them:
     * {@code /editor} → {@code EditorPage}, {@code /editor/{slug}} → {@code EditorBySlugPage}.
     */
    public static String pageClassName(PageKey page, boolean qualified) {
        List<String> parts = new ArrayList<>();
        for (String seg : page.getTemplate().split("/")) {
            if (seg.isBlank()) continue;
            if (seg.startsWith("{")) {
                if (qualified) parts.add("by " + seg.replaceAll("[{}]", ""));
                continue;
            }
            int dot = seg.lastIndexOf('.');
            parts.add(dot > 0 ? seg.substring(0, dot) : seg);
        }
        String base = pascal(String.join(" ", parts));
        return withSuffix(base.isEmpty() ? "Home" : base, "Page");
    }

    public static String withSuffix(String name, String suffix) {
        return name.toLowerCase(Locale.ROOT).endsWith(suffix.toLowerCase(Locale.ROOT)) ? name : name + suffix;
    }

    /** Type suffix for a field: Button, Link, Input, Checkbox, Radio, Select, Textarea, Tab, MenuItem, Switch, Element. */
    public static String typeSuffix(InspectedElement e) {
        String tag  = e.tag();
        String role = e.attr("role").toLowerCase(Locale.ROOT);
        String type = e.attr("type").toLowerCase(Locale.ROOT);
        if (role.equals("tab")) return "Tab";
        if (role.equals("menuitem")) return "MenuItem";
        if (role.equals("switch")) return "Switch";
        if (role.equals("checkbox") || type.equals("checkbox")) return "Checkbox";
        if (role.equals("radio") || type.equals("radio")) return "Radio";
        if (role.equals("combobox") || tag.equals("select")) return "Select";
        if (role.equals("link") || tag.equals("a")) return "Link";
        if (role.equals("button") || tag.equals("button")
                || (tag.equals("input") && Set.of("submit", "button", "reset", "image").contains(type))) return "Button";
        if (tag.equals("textarea")) return "Textarea";
        if (tag.equals("input")) return "Input";
        return "Element";
    }

    /** Base phrase for a field name: test id, aria-label, text, label, placeholder, name, title, id. */
    public static String fieldBase(InspectedElement e) {
        for (String k : List.of("testid", "ariaLabel", "text", "labelText", "placeholder", "name", "title", "id")) {
            if (k.equals("text") && e.hasOptionText()) continue;
            String v = e.attr(k);
            if (!v.isBlank() && !camel(v).isEmpty() && !InspectedElement.looksLikeData(v)) return v;
        }
        return "";
    }

    /** Allocates unique identifiers within one class. */
    public static final class Scope {
        private final Set<String> used = new HashSet<>();

        public Scope(String... reserved) {
            used.addAll(Arrays.asList(reserved));
        }

        public String unique(String name) {
            String candidate = name;
            for (int i = 2; !used.add(candidate); i++) candidate = name + i;
            return candidate;
        }
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String safeStart(String s) {
        return !s.isEmpty() && Character.isDigit(s.charAt(0)) ? "n" + s : s;
    }
}
