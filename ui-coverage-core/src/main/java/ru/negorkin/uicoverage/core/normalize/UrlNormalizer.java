package ru.negorkin.uicoverage.core.normalize;

import ru.negorkin.uicoverage.core.model.PageKey;

import java.net.URI;
import java.net.URLDecoder;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Converts raw URLs and URL-template strings into canonical {@link PageKey} values.
 *
 * <p>Built-in normalisation rules (applied in order):</p>
 * <ol>
 *   <li>Strip scheme + host matching {@code baseUrl}, trailing slash, query, fragment.</li>
 *   <li>Hash routing: a route-like fragment ({@code #/customers/606}, {@code #!/customers}) is the route —
 *       the path is only a prefix there ({@code /admin/#/customers} → {@code /admin/customers}).</li>
 *   <li>Replace numeric segments with {@code {id}}.</li>
 *   <li>Replace UUID segments with {@code {uuid}}.</li>
 *   <li>Apply user-supplied patterns from {@code urlPatterns} (regex → template).</li>
 *   <li>Apply registered aliases ({@code @Page(aliases = …)}) — another route showing the same page.</li>
 *   <li>Match against the registered {@code knownPages} templates; return the first match.</li>
 * </ol>
 */
public class UrlNormalizer {

    private static final Pattern UUID_SEG  =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final Pattern NUM_SEG   = Pattern.compile("(?<=/|^)\\d+(?=/|$)");
    /** {@code scheme://authority} of an absolute URL (the path may contain anything, e.g. {@code {}}). */
    private static final Pattern ABSOLUTE = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*://[^/?#]*");
    /** {@code !/x} — the {@code #} is cut off before the fragment is examined. */
    private static final Pattern GEO_HASH = Pattern.compile("^!");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{[^}]+}");

    private final String       baseUrl;
    private final String       basePath;
    private final List<CompiledPattern> customPatterns;
    private final List<CompiledAlias>   aliases;
    private final List<PageKey>         knownPages;

    public UrlNormalizer(String baseUrl,
                         List<String> urlPatterns,
                         List<String> knownPages) {
        this.baseUrl        = stripTrailingSlash(baseUrl != null ? baseUrl.trim() : "");
        this.basePath       = stripTrailingSlash(ABSOLUTE.matcher(this.baseUrl).replaceFirst(""));
        this.customPatterns = compile(urlPatterns != null ? urlPatterns : List.of());
        this.aliases        = new CopyOnWriteArrayList<>();
        this.knownPages     = knownPages != null
                ? knownPages.stream().map(PageKey::new).toList()
                : List.of();
    }

    /**
     * Another URL template that shows the same page as {@code target} — attributed to {@code target}
     * instead of becoming a page of its own. Placeholders match one path segment.
     *
     * @return false if the alias is unusable (invalid regex after compiling its placeholders)
     */
    public boolean addAlias(String aliasTemplate, String target) {
        if (aliasTemplate == null || aliasTemplate.isBlank() || target == null || target.isBlank()) return false;
        String alias = normalizeTemplate(aliasTemplate).getTemplate();
        String canonical = normalizeTemplate(target).getTemplate();
        if (alias.equals(canonical) || PageKey.UNKNOWN.getTemplate().equals(canonical)) return false;
        for (CompiledAlias existing : aliases) {
            if (existing.target.getTemplate().equals(canonical) && existing.source.equals(alias)) return true;
        }
        try {
            aliases.add(new CompiledAlias(alias, Pattern.compile(placeholderRegex(alias)), new PageKey(canonical)));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ── public API ────────────────────────────────────────────────────────────

    /**
     * Normalise a live URL seen in the browser into a {@link PageKey}.
     * Example: {@code "https://app.com/orders/123?tab=info"} → {@code /orders/{id}}
     */
    public PageKey normalizeLiveUrl(String url) {
        if (url == null || url.isBlank()) return PageKey.UNKNOWN;
        String path = extractPath(url);
        // a declared page wins over an alias that would swallow it: /reviews/create is not /reviews/{id}
        if (isKnownPage(path)) return matchKnownPages(path);
        path = applyAliases(path);          // before the built-in rules: it names the page, not one segment
        path = applyBuiltinRules(path);
        path = applyCustomPatterns(path);
        path = applyAliases(path);
        return matchKnownPages(path);
    }

    /**
     * Normalise a template string (from {@code @Page(url=…)} or config) into a {@link PageKey}.
     * Example: {@code "/orders/{orderId}"} → same canonical key as {@code "/orders/{id}"}
     */
    public PageKey normalizeTemplate(String template) {
        if (template == null || template.isBlank()) return PageKey.UNKNOWN;
        String path = stripTrailingSlash(template.strip());
        if (!path.startsWith("/")) path = "/" + path;
        return new PageKey(path);
    }

    // ── private helpers ───────────────────────────────────────────────────────

    /**
     * Path part of a URL, query and fragment dropped — except a route-like fragment ({@code #/x},
     * {@code #!/x}): that is where hash routing (e.g. react-admin's default HashRouter) keeps the route.
     *
     * <p>Parsed by hand, not with {@link URI}: browsers accept URLs {@code URI.create} rejects
     * ({@code /reviews?filter={"status":"pending"}}), and there the whole string used to leak into
     * the page key.</p>
     */
    private String extractPath(String url) {
        String s = url.strip();
        String base = ABSOLUTE.matcher(s).replaceFirst("");
        int hash  = base.indexOf('#');
        String fragment = hash < 0 ? "" : base.substring(hash + 1);
        String beforeHash = hash < 0 ? base : base.substring(0, hash);
        int q = beforeHash.indexOf('?');
        String path = q < 0 ? beforeHash : beforeHash.substring(0, q);
        path = percentDecode(path);

        // base-url path prefix (an app served from /admin, not from the host root)
        if (!basePath.isBlank() && path.startsWith(basePath)) path = path.substring(basePath.length());

        String route = fragmentRoute(fragment);
        if (route != null) {
            path = stripTrailingSlash(path);      // "/admin/" + "/x" → "/admin/x", "" or "/" + "/x" → "/x"
            if ("/".equals(path)) path = "";
            path = path + route;
        }
        if (!path.startsWith("/")) path = "/" + path;
        return stripTrailingSlash(path.isBlank() ? "/" : path);
    }

    /** Route inside a route-like fragment ({@code #/customers/606?tab=1} → {@code /customers/606}), or null. */
    private static String fragmentRoute(String fragment) {
        if (fragment.isEmpty()) return null;
        String route = GEO_HASH.matcher(fragment).replaceFirst("");
        int q = route.indexOf('?');                       // HashRouter keeps the query inside the fragment
        if (q >= 0) route = route.substring(0, q);
        return route.startsWith("/") ? route : null;
    }

    private static String percentDecode(String s) {
        if (s.indexOf('%') < 0) return s;
        try {
            return URLDecoder.decode(s.replace("+", "%2B"), java.nio.charset.StandardCharsets.UTF_8);  // '+' stays '+'
        } catch (IllegalArgumentException e) {
            return s;   // malformed escape sequence — keep as is
        }
    }

    private String applyBuiltinRules(String path) {
        // UUID first (longer pattern), then numeric
        path = UUID_SEG.matcher(path).replaceAll("{uuid}");
        path = NUM_SEG .matcher(path).replaceAll("{id}");
        return path;
    }

    private String applyCustomPatterns(String path) {
        for (CompiledPattern cp : customPatterns) {
            Matcher m = cp.pattern.matcher(path);
            if (m.matches() || m.find()) {
                return cp.replacement;
            }
        }
        return path;
    }

    /** Canonical template of the page an alias route shows, or the path unchanged. */
    private String applyAliases(String path) {
        if (aliases.isEmpty()) return path;
        for (CompiledAlias alias : aliases) {
            if (alias.pattern.matcher(path).matches()) return alias.target.getTemplate();
        }
        return path;
    }

    /** The path is a declared page or an alias target without any normalisation needed. */
    private boolean isKnownPage(String path) {
        if (knownPages.isEmpty()) return false;
        long placeholders = PLACEHOLDER.matcher(path).results().count();
        if (placeholders > 0) return false;                  // a live URL with braces is not a template
        PageKey candidate = new PageKey(path);
        return knownPages.contains(candidate);
    }

    private PageKey matchKnownPages(String normalizedPath) {        PageKey candidate = new PageKey(normalizedPath);
        for (PageKey known : knownPages) {
            if (known.equals(candidate)) return known;
        }
        // no registered match — still return the auto-normalised key
        return candidate;
    }

    private static String stripTrailingSlash(String s) {
        return (s.length() > 1 && s.endsWith("/")) ? s.substring(0, s.length() - 1) : s;
    }

    // ── pattern compilation ───────────────────────────────────────────────────

    /**
     * Compile entries of the form {@code "regex -> /template"}.
     */
    private static List<CompiledPattern> compile(List<String> patterns) {
        List<CompiledPattern> result = new ArrayList<>();
        for (String p : patterns) {
            String[] parts = p.split("\\s*->\\s*", 2);
            if (parts.length == 2) {
                try {
                    result.add(new CompiledPattern(Pattern.compile(parts[0].strip()), parts[1].strip()));
                } catch (Exception e) {
                    // skip invalid patterns — caller may log warning
                }
            }
        }
        return Collections.unmodifiableList(result);
    }

    /** {@code /orders/{id}} → {@code ^/orders/[^/]+$} — a placeholder matches one path segment. */
    private static String placeholderRegex(String template) {
        StringBuilder out = new StringBuilder("^");
        Matcher m = PLACEHOLDER.matcher(template);
        int last = 0;
        while (m.find()) {
            out.append(Pattern.quote(template.substring(last, m.start()))).append("[^/]+");
            last = m.end();
        }
        return out.append(Pattern.quote(template.substring(last))).append('$').toString();
    }

    private record CompiledPattern(Pattern pattern, String replacement) {}

    private record CompiledAlias(String source, Pattern pattern, PageKey target) {}
}
