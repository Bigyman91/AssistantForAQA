package ru.negorkin.uicoverage.selenide.pageobject;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.expr.Expression;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.model.PoLocator;
import ru.negorkin.uicoverage.core.model.PoLocator.Step;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** Selectors with a parameter (any value matches) and locators referring to other members of the PageObject. */
public class LocatorTemplatesAndMembersTest {

    private static final String H = LocatorTemplates.HOLE_S;

    @DataProvider
    public Object[][] xpaths() {
        return new Object[][]{
                {".//tr[@data-row='" + H + "']",                  ".//tr[@data-row]"},
                {".//a[@href='/article/" + H + "']",              ".//a[starts-with(@href, '/article/')]"},
                {".//a[@href='/o/" + H + "/edit']",
                        ".//a[(starts-with(@href, '/o/') and substring(@href, string-length(@href) - 4) = '/edit')]"},
                {".//a[contains(@href, '" + H + "')]",             ".//a[true()]"},
                {".//a[contains(@href, '/o/" + H + "/e')]",
                        ".//a[(contains(@href, '/o/') and contains(@href, '/e'))]"},
                {"//li[normalize-space()='" + H + "']",            "//li[string-length(normalize-space()) > 0]"},
                {"//li[.//a[@href=\"/p/" + H + "\"]]",             "//li[.//a[starts-with(@href, \"/p/\")]]"},
                {"//tr[@class='row' and @data-row='" + H + "']",   "//tr[@class='row' and @data-row]"},
        };
    }

    @Test(dataProvider = "xpaths")
    public void xpathParameterMatchesAnyValue(String template, String expected) {
        assertThat(LocatorTemplates.xpath(template)).isEqualTo(expected);
    }

    @Test
    public void unsupportedParameterPlacesAreDynamic() {
        assertThat(LocatorTemplates.xpath("(//tr)[" + H + "]")).isNull();
        assertThat(LocatorTemplates.xpath("//tr[@a!='" + H + "']")).isNull();
        assertThat(LocatorTemplates.css("#" + H)).isNull();
        assertThat(LocatorTemplates.css(".row-" + H)).isNull();
    }

    @Test
    public void cssParameterMatchesAnyValue() {
        assertThat(LocatorTemplates.css("tr[data-row='" + H + "'] button")).isEqualTo("tr[data-row] button");
        assertThat(LocatorTemplates.css("a[href=\"/article/" + H + "\"]")).isEqualTo("a[href^='/article/']");
        assertThat(LocatorTemplates.css("a[href='/o/" + H + "/edit']")).isEqualTo("a[href^='/o/'][href$='/edit']");
    }

    // ── members ──────────────────────────────────────────────────────────────

    private static final Map<String, String> FIELDS = Map.of(
            "filters", "$x(\"//div[@class='filters']\")",
            "orders", "$x(\"//table[@class='orders']\")",
            "ROW", "\".//tr[@data-row='%s']\"",
            "self", "self.$x(\".//a\")");
    private static final Map<String, String> METHODS = Map.of(
            "orderRow", "orders.$x(String.format(\".//tr[@data-row='%s']\", id))");

    private static final SelenideLocatorParser.Members MEMBERS = new SelenideLocatorParser.Members() {
        @Override public Optional<Expression> field(String name) {
            return Optional.ofNullable(FIELDS.get(name)).map(StaticJavaParser::parseExpression);
        }
        @Override public Optional<Expression> method(String name) {
            return Optional.ofNullable(METHODS.get(name)).map(StaticJavaParser::parseExpression);
        }
    };

    private static Optional<PoLocator> parse(String expr) {
        return SelenideLocatorParser.parse(StaticJavaParser.parseExpression(expr), MEMBERS);
    }

    @Test
    public void chainFromAnotherField() {
        assertThat(parse("filters.$x(\".//input[@name='product']\")")).contains(PoLocator.of(
                Step.xpath("//div[@class='filters']", true), Step.xpath(".//input[@name='product']", true)));
        assertThat(parse("this.filters.$x(\".//button\")")).contains(PoLocator.of(
                Step.xpath("//div[@class='filters']", true), Step.xpath(".//button", true)));
    }

    @Test
    public void recordMethodsWithAParameter() {
        // the parameter step matches every record (firstOnly = false): the method covers any row a test picks
        PoLocator row = PoLocator.of(Step.xpath("//table[@class='orders']", true), Step.xpath(".//tr[@data-row]", false));
        assertThat(parse("orders.$x(String.format(\".//tr[@data-row='%s']\", id))")).contains(row);
        assertThat(parse("orders.$x(\".//tr[@data-row='%s']\".formatted(id))")).contains(row);
        assertThat(parse("orders.$x(\".//tr[@data-row='\" + id + \"']\")")).contains(row);
        assertThat(parse("orders.$x(String.format(ROW, id))")).as("format string from a constant").contains(row);
        assertThat(parse("orderRow(id).$x(\".//button\")")).contains(row.then(Step.xpath(".//button", true)));
    }

    @Test
    public void constantsAreInlinedAndCyclesAreDynamic() {
        assertThat(parse("$x(ROW)")).contains(PoLocator.of(Step.xpath(".//tr[@data-row='%s']", true)));
        assertThat(parse("self.$x(\".//b\")")).isEmpty();
        assertThat(parse("$x(locator)")).as("unknown selector").isEmpty();
        assertThat(parse("unknown.$x(\".//a\")")).isEmpty();
    }
}
