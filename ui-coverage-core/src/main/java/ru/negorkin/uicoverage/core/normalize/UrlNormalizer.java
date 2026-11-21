package ru.negorkin.uicoverage.core.normalize;

import ru.negorkin.uicoverage.core.model.PageKey;

import java.net.URI;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Converts raw URLs and URL-template strings into canonical {@link PageKey} values.
 *
 * <p>Built-in normalisation rules (applied in order):</p>
 * <ol>
 *   <li>Strip scheme + host matching {@code baseUrl}, trailing slash, query, fragment.</li>
 *   <li>Replace numeric segments with {@code {id}}.</li>
 *   <li>Replace UUID segments with {@code {uuid}}.</li>
 *   <li>Apply user-supplied patterns from {@code urlPatterns} (regex → template).</li>
 *   <li>Match against the registered {@code knownPages} templates; return the first match.</li>
 * </ol>
 */
public class UrlNormalizer {

    private static final Pattern UUID_SEG  =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final Pattern NUM_SEG   = Pattern.compile("(?<=/|^)\\d+(?=/|$)");

    private final String       baseUrl;
    private final List<CompiledPattern> customPatterns;
    private final List<PageKey>         knownPages;

    public UrlNormalizer(String baseUrl,
                         List<String> urlPatterns,
                         List<String> knownPages) {
        this.baseUrl        = stripTrailingSlash(baseUrl != null ? baseUrl : "");
        this.customPatterns = compile(urlPatterns != null ? urlPatterns : List.of());
        this.knownPages     = knownPages != null
                ? knownPages.stream().map(PageKey::new).toList()
                : List.of();
    }

    // ── public API ────────────────────────────────────────────────────────────

    /**
     * Normalise a live URL seen in the browser into a {@link PageKey}.
     * Example: {@code "https://app.com/orders/123?tab=info"} → {@code /orders/{id}}
     */
    public PageKey normalizeLiveUrl(String url) {
        if (url == null || url.isBlank()) return PageKey.UNKNOWN;
        String path = extractPath(url);
        path = applyBuiltinRules(path);
        path = applyCustomPatterns(path);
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

    private String extractPath(String url) {
        try {
            URI uri  = URI.create(url);
            String path = uri.getPath();
            if (path == null || path.isBlank()) path = "/";
            // strip base-url host prefix if present
            if (!baseUrl.isBlank()) {
                URI base = URI.create(baseUrl);
                String baseHost = base.getScheme() + "://" + base.getHost()
                        + (base.getPort() > 0 ? ":" + base.getPort() : "");
                String urlHost  = uri.getScheme()  + "://" + uri.getHost()
                        + (uri.getPort() > 0 ? ":" + uri.getPort() : "");
                if (!baseHost.equalsIgnoreCase(urlHost)) {
                    // different host — return as-is (relative or cross-origin)
                }
                String basePath = stripTrailingSlash(base.getPath());
                if (!basePath.isBlank() && path.startsWith(basePath)) {
                    path = path.substring(basePath.length());
                }
            }
            return stripTrailingSlash(path.isBlank() ? "/" : path);
        } catch (IllegalArgumentException e) {
            // not a valid URI — treat as a plain path
            int q = url.indexOf('?');
            int h = url.indexOf('#');
            int end = url.length();
            if (q > 0) end = Math.min(end, q);
            if (h > 0) end = Math.min(end, h);
            return stripTrailingSlash(url.substring(0, end));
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

    private PageKey matchKnownPages(String normalizedPath) {
        PageKey candidate = new PageKey(normalizedPath);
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

    private record CompiledPattern(Pattern pattern, String replacement) {}
}
