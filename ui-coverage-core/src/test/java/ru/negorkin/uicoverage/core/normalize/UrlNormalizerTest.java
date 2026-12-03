package ru.negorkin.uicoverage.core.normalize;

import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.model.PageKey;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

public class UrlNormalizerTest {

    private UrlNormalizer newNormalizer() {
        return new UrlNormalizer(
                "https://app.example.com",
                List.of("/users/\\d+ -> /users/{id}",
                        "/orders/[a-f0-9-]{36} -> /orders/{uuid}"),
                List.of("/login", "/users", "/users/{id}", "/orders/{uuid}")
        );
    }

    @Test
    void numeric_segment_replaced_with_id_placeholder() {
        UrlNormalizer n = newNormalizer();
        PageKey k = n.normalizeLiveUrl("https://app.example.com/users/123?tab=info");
        assertThat(k.getTemplate()).isEqualTo("/users/{id}");
    }

    @Test
    void uuid_segment_replaced_with_uuid_placeholder() {
        UrlNormalizer n = newNormalizer();
        PageKey k = n.normalizeLiveUrl(
                "https://app.example.com/orders/550e8400-e29b-41d4-a716-446655440000");
        assertThat(k.getTemplate()).isEqualTo("/orders/{uuid}");
    }

    @Test
    void query_and_fragment_stripped() {
        UrlNormalizer n = newNormalizer();
        PageKey k = n.normalizeLiveUrl("https://app.example.com/login?redirect=/x#frag");
        assertThat(k.getTemplate()).isEqualTo("/login");
    }

    @Test
    void custom_pattern_overrides_builtin_for_uuid_segment() {
        UrlNormalizer n = new UrlNormalizer(
                "https://app.example.com",
                List.of("/catalog/[a-z-]+ -> /catalog/{slug}"),
                List.of("/catalog/{slug}")
        );
        PageKey k = n.normalizeLiveUrl("https://app.example.com/catalog/spring-jacket");
        assertThat(k.getTemplate()).isEqualTo("/catalog/{slug}");
    }

    @Test
    void template_normalisation_ignores_placeholder_name() {
        UrlNormalizer n = new UrlNormalizer("", List.of(), List.of());
        PageKey a = n.normalizeTemplate("/orders/{id}");
        PageKey b = n.normalizeTemplate("/orders/{orderId}");
        assertThat(a).isEqualTo(b);
    }

    @Test
    void unknown_url_returns_auto_normalised_key_not_unknown() {
        UrlNormalizer n = newNormalizer();
        PageKey k = n.normalizeLiveUrl("https://app.example.com/some/new/path/42");
        assertThat(k.getTemplate()).isEqualTo("/some/new/path/{id}");
    }

    @Test
    void blank_url_returns_unknown_page_key() {
        UrlNormalizer n = newNormalizer();
        assertThat(n.normalizeLiveUrl("")).isEqualTo(PageKey.UNKNOWN);
        assertThat(n.normalizeLiveUrl(null)).isEqualTo(PageKey.UNKNOWN);
    }

    @Test
    void base_url_path_prefix_is_stripped() {
        UrlNormalizer n = new UrlNormalizer(
                "https://app.example.com/v2",
                List.of(),
                List.of("/users"));
        PageKey k = n.normalizeLiveUrl("https://app.example.com/v2/users/7");
        assertThat(k.getTemplate()).isEqualTo("/users/{id}");
    }

    // ── hash routing (react-admin HashRouter, Angular) ────────────────────────

    @Test
    void hash_route_becomes_the_page_path() {
        UrlNormalizer n = new UrlNormalizer("http://localhost:5173", List.of(), List.of());
        assertThat(n.normalizeLiveUrl("http://localhost:5173/#/customers/606").getTemplate())
                .isEqualTo("/customers/{id}");
        assertThat(n.normalizeLiveUrl("http://localhost:5173/#/customers").getTemplate()).isEqualTo("/customers");
    }

    @Test
    void hash_route_is_customisable_and_matches_known_pages() {
        UrlNormalizer n = new UrlNormalizer("http://localhost:5173",
                List.of("^/reviews/[^/]+$ -> /reviews/{id}"), List.of("/reviews/{id}"));
        assertThat(n.normalizeLiveUrl("http://localhost:5173/#/reviews/abc"))
                .isEqualTo(new PageKey("/reviews/{id}"));
    }

    @Test
    void hashbang_and_prefix_routes_keep_the_path_prefix() {
        UrlNormalizer n = new UrlNormalizer("https://app.example.com/admin", List.of(), List.of());
        assertThat(n.normalizeLiveUrl("https://app.example.com/admin/#/settings/profile").getTemplate())
                .isEqualTo("/settings/profile");
        assertThat(n.normalizeLiveUrl("https://app.example.com/admin#!/users/5").getTemplate())
                .isEqualTo("/users/{id}");
    }

    @Test
    void hash_route_query_is_dropped_with_the_route() {
        UrlNormalizer n = new UrlNormalizer("http://localhost:5173", List.of(), List.of());
        assertThat(n.normalizeLiveUrl("http://localhost:5173/#/customers?page=2&perPage=25").getTemplate())
                .isEqualTo("/customers");
        assertThat(n.normalizeLiveUrl("http://localhost:5173/#/reviews?filter=%7B%22status%22%3A%22pending%22%7D")
                .getTemplate()).isEqualTo("/reviews");
    }

    @Test
    void ordinary_fragment_is_still_dropped() {
        UrlNormalizer n = new UrlNormalizer("https://app.example.com", List.of(), List.of());
        assertThat(n.normalizeLiveUrl("https://app.example.com/login#main").getTemplate()).isEqualTo("/login");
        assertThat(n.normalizeLiveUrl("https://app.example.com/#top").getTemplate()).isEqualTo("/");
    }

    // ── URLs URI.create rejects ──────────────────────────────────────────────

    @Test
    void braces_in_query_do_not_leak_the_full_url_into_the_page_key() {
        UrlNormalizer n = new UrlNormalizer("http://localhost:5173", List.of(), List.of("/reviews"));
        PageKey k = n.normalizeLiveUrl("http://localhost:5173/reviews?filter={\"status\":\"pending\"}");
        assertThat(k.getTemplate()).isEqualTo("/reviews");
    }

    @Test
    void percent_encoding_is_decoded_but_plus_is_not_a_space() {
        UrlNormalizer n = new UrlNormalizer("", List.of(), List.of());
        assertThat(n.normalizeLiveUrl("/catalog/spring%2Djacket").getTemplate()).isEqualTo("/catalog/spring-jacket");
        assertThat(n.normalizeLiveUrl("/search/a+b").getTemplate()).isEqualTo("/search/a+b");
    }

    // ── aliases ──────────────────────────────────────────────────────────────

    @Test
    void alias_route_maps_to_the_declaring_page() {
        UrlNormalizer n = new UrlNormalizer("http://app", List.of(), List.of("/reviews"));
        assertThat(n.addAlias("/reviews/{id}", "/reviews")).isTrue();
        assertThat(n.normalizeLiveUrl("http://app/reviews/606").getTemplate()).isEqualTo("/reviews");
        assertThat(n.normalizeLiveUrl("http://app/reviews/new").getTemplate()).isEqualTo("/reviews");
        // one segment per placeholder: deeper paths are not swallowed
        assertThat(n.normalizeLiveUrl("http://app/reviews/606/history").getTemplate())
                .isEqualTo("/reviews/{id}/history");
    }

    @Test
    void alias_equal_to_the_page_itself_is_rejected() {
        UrlNormalizer n = new UrlNormalizer("", List.of(), List.of());
        assertThat(n.addAlias("/reviews", "/reviews")).isFalse();
        assertThat(n.addAlias("", "/reviews")).isFalse();
    }

    @Test
    void declared_page_wins_over_an_alias_that_would_swallow_it() {
        UrlNormalizer n = new UrlNormalizer("http://app", List.of(), List.of("/reviews", "/reviews/create"));
        assertThat(n.addAlias("/reviews/{id}", "/reviews")).isTrue();
        assertThat(n.normalizeLiveUrl("http://app/reviews/create").getTemplate()).isEqualTo("/reviews/create");
        assertThat(n.normalizeLiveUrl("http://app/reviews/606").getTemplate()).isEqualTo("/reviews");
    }
}
