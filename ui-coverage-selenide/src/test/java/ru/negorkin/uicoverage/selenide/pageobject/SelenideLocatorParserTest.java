package ru.negorkin.uicoverage.selenide.pageobject;

import com.github.javaparser.StaticJavaParser;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.model.PoLocator;
import ru.negorkin.uicoverage.core.model.PoLocator.Kind;
import ru.negorkin.uicoverage.core.model.PoLocator.Step;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

public class SelenideLocatorParserTest {

    private static Optional<PoLocator> parse(String expr) {
        return SelenideLocatorParser.parse(StaticJavaParser.parseExpression(expr));
    }

    @DataProvider
    public Object[][] supported() {
        return new Object[][]{
                {"$(\"#id\")",                         PoLocator.of(Step.css("#id", true))},
                {"$$(\".item\")",                      PoLocator.of(Step.css(".item", false))},
                {"Selenide.$(\"[name=q]\")",           PoLocator.of(Step.css("[name=q]", true))},
                {"$x(\"//button[@type='submit']\")",   PoLocator.of(Step.xpath("//button[@type='submit']", true))},
                {"$$x(\"//li\")",                      PoLocator.of(Step.xpath("//li", false))},
                {"$(\".form\").$(\"button\")",         PoLocator.of(Step.css(".form", true), Step.css("button", true))},
                {"$(\".form\").find(\"input\")",       PoLocator.of(Step.css(".form", true), Step.css("input", true))},
                {"$(\".list\").$$(\"li\")",            PoLocator.of(Step.css(".list", true), Step.css("li", false))},
                {"$(\".card\").$x(\".//span\")",       PoLocator.of(Step.css(".card", true), Step.xpath(".//span", true))},
                {"$$(\".item\").get(2)",               PoLocator.of(Step.css(".item", false), Step.index(2))},
                {"$$(\".item\").first()",              PoLocator.of(Step.css(".item", false), Step.index(0))},
                {"$$(\".item\").last()",               PoLocator.of(Step.css(".item", false), Step.index(-1))},
                {"$(\"#x\").as(\"Alias\")",            PoLocator.of(Step.css("#x", true))},
                {"$(byText(\"Save\"))",                PoLocator.of(Step.xpath(".//*[text()[normalize-space(.)='Save']]", true))},
                {"$(withText(\"Sav\"))",               PoLocator.of(Step.xpath(".//*[text()[contains(normalize-space(.), 'Sav')]]", true))},
                {"$(byAttribute(\"data-qa\", \"x\"))", PoLocator.of(Step.css("[data-qa=\"x\"]", true))},
                {"$(byId(\"login\"))",                 PoLocator.of(Step.css("#login", true))},
                {"$(byId(\":r1:\"))",                  PoLocator.of(Step.css("[id=\":r1:\"]", true))},
                {"$(By.name(\"email\"))",              PoLocator.of(Step.css("[name=\"email\"]", true))},
                {"$(By.xpath(\"//a\"))",               PoLocator.of(Step.xpath("//a", true))},
                {"$(Selectors.byTagAndText(\"h2\", \"Title\"))",
                        PoLocator.of(Step.xpath(".//h2[text()[normalize-space(.)='Title']]", true))},
                {"$$(byClassName(\"row\"))",           PoLocator.of(Step.css(".row", false))},
                {"$(byText(\"Don't\"))",               PoLocator.of(Step.xpath(".//*[text()[normalize-space(.)=\"Don't\"]]", true))},
                {"$(shadowCss(\"button\", \"#rating\"))", PoLocator.of(Step.shadowCss(java.util.List.of("#rating"), "button", true))},
                {"$$(Selectors.shadowCss(\"li\", \"x-app\", \"x-list\"))",
                        PoLocator.of(Step.shadowCss(java.util.List.of("x-app", "x-list"), "li", false))},
                {"$(shadowDeepCss(\".inner\"))", PoLocator.of(Step.shadowDeep(".inner", true))},
        };
    }

    @Test(dataProvider = "supported")
    public void parsesSupportedForms(String expr, PoLocator expected) {
        assertThat(parse(expr)).contains(expected);
    }

    @DataProvider
    public Object[][] dynamic() {
        return new Object[][]{
                {"$(SELECTOR)"},
                {"$(\"#row-\" + id)"},
                {"$(\".a\").parent()"},
                {"$$(\".item\").get(index)"},
                {"$(byText(name))"},
                {"someHelper(\".x\")"},
                {"$(\".a\").closest(\"form\")"},
        };
    }

    @Test(dataProvider = "dynamic")
    public void unsupportedFormsAreDynamic(String expr) {
        assertThat(parse(expr)).isEmpty();
    }

    @Test
    public void collectionAndDisplay() {
        PoLocator chain = parse("$(\".list\").$$(\"li\")").orElseThrow();
        assertThat(chain.isCollection()).isTrue();
        assertThat(chain.display()).isEqualTo(".list >> li");

        PoLocator indexed = parse("$$(\".item\").get(2)").orElseThrow();
        assertThat(indexed.isCollection()).isFalse();
        assertThat(indexed.display()).isEqualTo(".item >> [2]");
        assertThat(indexed.steps().get(1).kind()).isEqualTo(Kind.INDEX);
    }

    @Test
    public void findByAnnotationAttributes() {
        assertThat(SelenideLocatorParser.fromFindBy(Map.of("css", ".a"), false))
                .contains(PoLocator.of(Step.css(".a", true)));
        assertThat(SelenideLocatorParser.fromFindBy(Map.of("xpath", "//li"), true))
                .contains(PoLocator.of(Step.xpath("//li", false)));
        assertThat(SelenideLocatorParser.fromFindBy(Map.of("linkText", "Help"), false))
                .contains(PoLocator.of(Step.xpath(".//a[normalize-space(.)='Help']", true)));
        assertThat(SelenideLocatorParser.fromFindBy(Map.of(), false)).isEmpty();
    }
}
