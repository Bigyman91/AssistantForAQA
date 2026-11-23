package ru.negorkin.uicoverage.core.analytics;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Reads analytics exports as CSV, recognising columns by name — Yandex Metrica, GA4, Matomo or a plain
 * {@code page,views} / {@code element,clicks} file. Delimiter ({@code ,} {@code ;} tab), BOM, quoted
 * values, comment lines ({@code #}), numbers like {@code "1 234"} or {@code 12,5} are handled; rows
 * without a usable number (totals, sub-headers) are skipped.
 */
public final class UsageCsvReader {

    static final List<String> PAGE = List.of("page", "url", "path", "адрес страницы", "url страницы", "страница",
            "page path and screen class", "page path", "page location", "pagepath", "label", "страницы входа");
    static final List<String> VIEWS = List.of("views", "pageviews", "page views", "просмотры", "просмотры страниц",
            "nb_hits", "nb_visits", "визиты", "sessions", "сеансы", "screenpageviews", "hits");
    static final List<String> ELEMENT = List.of("element", "testid", "data-testid", "selector", "event label",
            "event_label", "eventlabel", "link", "ссылка", "element id", "элемент");
    static final List<String> CLICKS = List.of("clicks", "events", "event count", "eventcount", "количество событий",
            "nb_events", "клики", "переходы", "достижения цели", "conversions");

    private UsageCsvReader() {}

    public static UsageData read(Path file) {
        try {
            return parse(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read analytics file " + file, e);
        }
    }

    public static UsageData readAll(List<Path> files) {
        UsageData all = UsageData.empty();
        for (Path f : files) all = all.plus(read(f));
        return all;
    }

    static UsageData parse(String text) {
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        List<String> lines = text.lines().filter(l -> !l.isBlank() && !l.stripLeading().startsWith("#")).toList();
        Map<String, Long> views = new LinkedHashMap<>();
        List<UsageData.ElementClicks> clicks = new ArrayList<>();
        if (lines.isEmpty()) return UsageData.empty();

        // header: the first line that names a page or an element column
        int headerAt = -1;
        char delim = ',';
        int page = -1, view = -1, element = -1, click = -1;
        for (int i = 0; i < Math.min(lines.size(), 20) && headerAt < 0; i++) {
            char d = delimiter(lines.get(i));
            List<String> cols = split(lines.get(i), d).stream().map(UsageCsvReader::norm).toList();
            int p = find(cols, PAGE), e = find(cols, ELEMENT);
            if (p >= 0 || e >= 0) {
                headerAt = i; delim = d; page = p; element = e;
                view = find(cols, VIEWS); click = find(cols, CLICKS);
            }
        }
        if (headerAt < 0) throw new IllegalArgumentException("No page/url or element column in the analytics CSV header");

        for (int i = headerAt + 1; i < lines.size(); i++) {
            List<String> row = split(lines.get(i), delim);
            String p = cell(row, page);
            if (element >= 0 && click >= 0) {
                String el = cell(row, element);
                Long n = number(cell(row, click));
                if (el != null && n != null) {
                    clicks.add(new UsageData.ElementClicks(p, el, n));
                    continue;
                }
            }
            if (p != null && view >= 0) {
                Long n = number(cell(row, view));
                if (n != null) views.merge(p, n, Long::sum);
            }
        }
        return new UsageData(views, clicks);
    }

    // ── CSV helpers ─────────────────────────────────────────────────────────────

    static char delimiter(String header) {
        int commas = count(header, ','), semis = count(header, ';'), tabs = count(header, '\t');
        if (tabs >= commas && tabs >= semis && tabs > 0) return '\t';
        return semis > commas ? ';' : ',';
    }

    private static int count(String s, char c) {
        int n = 0;
        boolean q = false;
        for (char ch : s.toCharArray()) {
            if (ch == '"') q = !q;
            else if (ch == c && !q) n++;
        }
        return n;
    }

    static List<String> split(String line, char delim) {
        List<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                if (q && i + 1 < line.length() && line.charAt(i + 1) == '"') { sb.append('"'); i++; }
                else q = !q;
            } else if (ch == delim && !q) {
                out.add(sb.toString()); sb.setLength(0);
            } else {
                sb.append(ch);
            }
        }
        out.add(sb.toString());
        return out;
    }

    private static String norm(String header) {
        return header.trim().toLowerCase(Locale.ROOT).replace('ё', 'е');
    }

    private static int find(List<String> cols, List<String> aliases) {
        for (String a : aliases) {
            int i = cols.indexOf(a.replace('ё', 'е'));
            if (i >= 0) return i;
        }
        return -1;
    }

    private static String cell(List<String> row, int i) {
        if (i < 0 || i >= row.size()) return null;
        String v = row.get(i).trim();
        return v.isEmpty() ? null : v;
    }

    /** "1 234", "1,234", "12,5", "1234.0" → rounded long; null if not a number. */
    static Long number(String s) {
        if (s == null) return null;
        String t = s.replaceAll("[\\s\\u00a0\\u202f]", "");
        if (t.matches("\\d{1,3}(,\\d{3})+")) t = t.replace(",", "");      // thousands separators
        t = t.replace(',', '.');
        try {
            return Math.round(Double.parseDouble(t));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
