package ru.negorkin.uicoverage.core.normalize;

import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.core.model.Selector;
import ru.negorkin.uicoverage.core.model.SelectorType;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public class SelectorTest {

    @Test
    void id_shorthand_and_attribute_selector_canonicalise_to_same_key() {
        Selector hash      = Selector.fromString("#checkout");
        Selector attrForm   = Selector.fromString("[id=\"checkout\"]");
        Selector attrSingle = Selector.fromString("[id='checkout']");
        Selector attrBare   = Selector.fromString("[id=checkout]");

        assertThat(hash).isEqualTo(attrForm)
                        .isEqualTo(attrSingle)
                        .isEqualTo(attrBare);
        assertThat(hash.getType()).isEqualTo(SelectorType.ID);
    }

    @Test
    void data_testid_selector_canonicalises_stably() {
        Selector s = Selector.fromString("[data-testid=\"submit-order\"]");
        Selector bare = Selector.fromString("[data-testid=submit-order]");

        assertThat(s).isEqualTo(bare);
        assertThat(s.getType()).isEqualTo(SelectorType.DATA_TESTID);
        assertThat(s.getCanonical()).isEqualTo("[data-testid=\"submit-order\"]");
    }

    @Test
    void xpath_detected_by_leading_double_slash() {
        Selector s = Selector.fromString("//button[@id='x']");
        assertThat(s.getType()).isEqualTo(SelectorType.XPATH);
    }

    @Test
    void css_whitespace_is_normalised() {
        Selector loose  = Selector.fromString("main   >   form button");
        Selector tight  = Selector.fromString("main > form button");
        assertThat(loose).isEqualTo(tight);
    }

    @Test
    void two_different_selectors_are_not_equal() {
        Selector a = Selector.fromString("#a");
        Selector b = Selector.fromString("#b");
        assertThat(a).isNotEqualTo(b);
    }

    // ── ElementKeyResolver ────────────────────────────────────────────────────

    @Test
    void resolver_prefers_data_testid_when_flag_on() {
        ElementKeyResolver r = new ElementKeyResolver(true);
        var key = r.fromAttributes(new PageKey("/p"),
                Map.of("data-testid", "submit", "id", "btn1"));

        assertThat(key.getSelector().getType()).isEqualTo(SelectorType.DATA_TESTID);
        assertThat(key.getSelector().getCanonical()).isEqualTo("[data-testid=\"submit\"]");
    }

    @Test
    void resolver_skips_generated_id_and_falls_back_to_name() {
        ElementKeyResolver r = new ElementKeyResolver(true);
        var key = r.fromAttributes(new PageKey("/p"),
                Map.of("id", "ember123", "name", "email"));

        // [name="email"] is treated as CSS by Selector.fromString
        assertThat(key.getSelector().getType()).isEqualTo(SelectorType.CSS);
        assertThat(key.getSelector().getCanonical()).contains("email");
    }

    @Test
    void react_useid_in_all_version_formats_is_generated() {
        // React 18, 19.0–19.1, 19.2+ (and an id a library derived from one)
        assertThat(ElementKeyResolver.isGeneratedId(":r1:")).isTrue();
        assertThat(ElementKeyResolver.isGeneratedId("«r1»")).isTrue();
        assertThat(ElementKeyResolver.isGeneratedId("_r_1_")).isTrue();
        assertThat(ElementKeyResolver.isGeneratedId("_r_1e_")).isTrue();
        assertThat(ElementKeyResolver.isGeneratedId("_r_1_-label")).isTrue();
        assertThat(ElementKeyResolver.isGeneratedId(":R2:")).isTrue();           // server-rendered
        assertThat(ElementKeyResolver.isGeneratedId("_row_1_")).isFalse();
        assertThat(ElementKeyResolver.isGeneratedId("email")).isFalse();
    }

    @Test
    void resolver_skips_useid_and_falls_back_to_name() {
        ElementKeyResolver r = new ElementKeyResolver(false);
        var key = r.fromAttributes(new PageKey("/p"),
                Map.of("id", "_r_1_", "name", "username"));

        assertThat(key.getSelector().getCanonical()).isEqualTo("[name=\"username\"]");
    }

    @Test
    void resolver_uses_field_name_when_no_selector_value() {
        ElementKeyResolver r = new ElementKeyResolver(true);
        var key = r.fromParsedField(new PageKey("/p"), null, "submitButton");
        assertThat(key.getSelector().getType()).isEqualTo(SelectorType.FIELD_NAME);
    }
}
