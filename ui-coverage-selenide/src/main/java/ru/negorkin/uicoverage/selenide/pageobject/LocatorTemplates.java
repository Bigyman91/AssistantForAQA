package ru.negorkin.uicoverage.selenide.pageobject;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Selectors with a parameter — {@code String.format(".//tr[@data-row='%s']", id)}, {@code "...'" + id + "'..."}
 * — turned into selectors matching <b>any</b> value of the parameter, so coverage counts the PageObject method
 * whichever record a test used:
 * <pre>
 * .//tr[@data-row='%s']             → .//tr[@data-row]
 * .//a[@href='/article/%s']         → .//a[starts-with(@href, '/article/')]
 * .//a[contains(@href, '/o/%s/e')]  → .//a[(contains(@href, '/o/') and contains(@href, '/e'))]
 * tr[data-row='%s']                 → tr[data-row]
 * a[href='/article/%s']             → a[href^='/article/']
 * </pre>
 * A parameter anywhere else ({@code "#" + id}, {@code "//div[" + n + "]"}) can't be generalised → {@code null}.
 */
public final class LocatorTemplates {

    /** Marks a parameter inside a template; never occurs in real selectors. */
    static final char HOLE = '\u0000';
    static final String HOLE_S = String.valueOf(HOLE);

    private static final Pattern XPATH_EQ_LHS =
            Pattern.compile("(@[\\w:.-]+|[\\w:-]+\\([^()]*\\)|\\.)\\s*=\\s*$");
    private static final Pattern XPATH_FN_PREFIX =
            Pattern.compile("(contains|starts-with)\\(\\s*(@[\\w:.-]+|[\\w:-]+\\([^()]*\\)|\\.)\\s*,\\s*$");
    private static final Pattern CSS_ATTR =
            Pattern.compile("\\[\\s*([\\w:-]+)\\s*=\\s*(?:'([^']*)'|\"([^\"]*)\"|([^\\]\\s'\"]*))\\s*]");

    private LocatorTemplates() {}

    /**
     * XPath with {@code %s} for a parameter ({@code .//tr[@data-row='%s']}) → XPath for any value
     * ({@code .//tr[@data-row]}); {@code null} if the parameter can't be generalised.
     */
    public static String anyValueXpath(String withPercentS) {
        return xpath(withPercentS.replace("%s", HOLE_S));
    }

    static boolean hasHole(String s) {
        return s.indexOf(HOLE) >= 0;
    }

    /** XPath template → XPath for any parameter value; {@code null} if a parameter can't be generalised. */
    static String xpath(String t) {
        String s = t;
        for (int guard = 0; hasHole(s) && guard < 16; guard++) {
            int hole = s.indexOf(HOLE);
            int qs = lastQuoteBefore(s, hole);
            if (qs < 0) return null;
            char q = s.charAt(qs);
            int qe = s.indexOf(q, hole);
            if (qe < 0) return null;
            String[] parts = s.substring(qs + 1, qe).split(HOLE_S, -1);
            String before = s.substring(0, qs);

            Matcher fn = XPATH_FN_PREFIX.matcher(before);
            if (fn.find()) {
                int close = skipSpaces(s, qe + 1);
                if (close >= s.length() || s.charAt(close) != ')') return null;
                String expr = fn.group(2);
                List<String> conds = new ArrayList<>();
                for (int i = 0; i < parts.length; i++) {
                    if (parts[i].isEmpty()) continue;
                    boolean prefix = fn.group(1).equals("starts-with") && i == 0;
                    conds.add((prefix ? "starts-with(" : "contains(") + expr + ", " + q + parts[i] + q + ")");
                }
                String cond = conds.isEmpty() ? "true()" : "(" + String.join(" and ", conds) + ")";
                s = before.substring(0, fn.start()) + cond + s.substring(close + 1);
                continue;
            }

            Matcher eq = XPATH_EQ_LHS.matcher(before);
            if (!eq.find() || before.substring(0, eq.start()).endsWith("!")) return null;
            String lhs = eq.group(1);
            s = before.substring(0, eq.start()) + anyValue(lhs, parts, q) + s.substring(qe + 1);
        }
        return hasHole(s) ? null : s;
    }

    /** CSS template → CSS for any parameter value; {@code null} if a parameter can't be generalised. */
    static String css(String t) {
        StringBuilder out = new StringBuilder();
        Matcher m = CSS_ATTR.matcher(t);
        int last = 0;
        while (m.find()) {
            String value = m.group(2) != null ? m.group(2) : m.group(3) != null ? m.group(3) : m.group(4);
            out.append(t, last, m.start());
            if (hasHole(value)) {
                String attr = m.group(1);
                String[] parts = value.split(HOLE_S, -1);
                StringBuilder sel = new StringBuilder();
                for (int i = 0; i < parts.length; i++) {
                    if (parts[i].isEmpty()) continue;
                    String op = i == 0 ? "^=" : i == parts.length - 1 ? "$=" : "*=";
                    sel.append('[').append(attr).append(op).append(cssString(parts[i])).append(']');
                }
                out.append(sel.length() == 0 ? "[" + attr + "]" : sel);
            } else {
                out.append(m.group());
            }
            last = m.end();
        }
        out.append(t.substring(last));
        return hasHole(out.toString()) ? null : out.toString();
    }

    /** Condition on {@code lhs} equal to {@code p0 HOLE p1 HOLE ... pn} for any hole values. */
    private static String anyValue(String lhs, String[] parts, char q) {
        List<String> conds = new ArrayList<>();
        String first = parts[0], lastPart = parts[parts.length - 1];
        if (!first.isEmpty()) conds.add("starts-with(" + lhs + ", " + q + first + q + ")");
        for (int i = 1; i < parts.length - 1; i++) {
            if (!parts[i].isEmpty()) conds.add("contains(" + lhs + ", " + q + parts[i] + q + ")");
        }
        if (!lastPart.isEmpty()) {
            conds.add("substring(" + lhs + ", string-length(" + lhs + ") - " + (lastPart.length() - 1) + ") = "
                    + q + lastPart + q);
        }
        if (conds.isEmpty()) {
            // the whole value is the parameter: the attribute exists / the text is not empty
            return lhs.startsWith("@") ? lhs : "string-length(" + lhs + ") > 0";
        }
        return conds.size() == 1 ? conds.get(0) : "(" + String.join(" and ", conds) + ")";
    }

    /** Start of the string literal that contains {@code pos}, or -1 if {@code pos} is outside literals. */
    private static int lastQuoteBefore(String s, int pos) {
        int open = -1;
        char quote = 0;
        for (int i = 0; i < pos; i++) {
            char c = s.charAt(i);
            if (quote == 0 && (c == '\'' || c == '"')) {
                quote = c;
                open = i;
            } else if (c == quote) {
                quote = 0;
                open = -1;
            }
        }
        return open;
    }

    private static int skipSpaces(String s, int i) {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        return i;
    }

    private static String cssString(String s) {
        return "'" + s.replace("\\", "\\\\").replace("'", "\\'") + "'";
    }
}
