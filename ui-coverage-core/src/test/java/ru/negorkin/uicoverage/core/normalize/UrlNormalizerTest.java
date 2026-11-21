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
}
