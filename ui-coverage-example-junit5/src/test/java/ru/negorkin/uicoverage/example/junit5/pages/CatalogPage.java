package ru.negorkin.uicoverage.example.junit5.pages;

import com.codeborne.selenide.ElementsCollection;
import com.codeborne.selenide.SelenideElement;
import ru.negorkin.uicoverage.selenide.annotation.Page;
import ru.negorkin.uicoverage.selenide.annotation.UiElement;

import static com.codeborne.selenide.Selectors.byText;
import static com.codeborne.selenide.Selenide.$;
import static com.codeborne.selenide.Selenide.$$;
import static com.codeborne.selenide.Selenide.$x;

/**
 * Deliberately uses every selector style that a DOM-attribute key can't reproduce:
 * unquoted attributes, class chains, data-qa, tag#id, Selenide chains, collections,
 * indexes, XPath and byText.
 */
@Page(url = "/catalog.html")
public class CatalogPage {

    @UiElement(name = "Search input")
    public SelenideElement searchInput = $("[name=query]");

    @UiElement(name = "Search button")
    public SelenideElement searchButton = $(".search-form button.btn-primary");

    @UiElement(name = "Filters panel")
    public SelenideElement filters = $("[data-qa=filters]");

    @UiElement(name = "In stock checkbox")
    public SelenideElement inStock = $("[data-qa=filters]").$("input[type=checkbox]");

    @UiElement(name = "Sort select")
    public SelenideElement sortSelect = $("select#sort");

    @UiElement(name = "Products")
    public ElementsCollection products = $$(".product");

    @UiElement(name = "Buy buttons")
    public ElementsCollection buyButtons = $$(".product .buy");

    @UiElement(name = "Second buy button")
    public SelenideElement secondBuy = $$(".product .buy").get(1);

    @UiElement(name = "Load more")
    public SelenideElement loadMore = $x("//button[normalize-space()='Показать ещё']");

    @UiElement(name = "Help link")
    public SelenideElement helpLink = $(byText("Помощь"));

    @UiElement(name = "Promo close")
    public SelenideElement promoClose = $(".promo-close");
}
