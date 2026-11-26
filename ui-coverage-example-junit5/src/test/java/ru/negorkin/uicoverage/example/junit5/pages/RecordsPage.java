package ru.negorkin.uicoverage.example.junit5.pages;

import com.codeborne.selenide.ElementsCollection;
import com.codeborne.selenide.SelenideElement;
import ru.negorkin.uicoverage.selenide.annotation.Page;
import ru.negorkin.uicoverage.selenide.annotation.UiElement;

import static com.codeborne.selenide.Selenide.$x;

/**
 * Blocks and records: an element repeated in two blocks is declared from its block,
 * a DB record (row with a uuid) through a method taking the id.
 */
@Page(url = "/records.html")
public class RecordsPage {

    @UiElement(name = "Фильтры")
    public final SelenideElement filters = $x("//div[@class='filters']");

    @UiElement(name = "Фильтры: Продукт")
    public final SelenideElement filtersProduct = filters.$x(".//input[@name='product']");

    @UiElement(name = "Найти")
    public final SelenideElement find = filters.$x(".//button[normalize-space()='Найти']");

    @UiElement(name = "Заказы")
    public final SelenideElement orders = $x("//table[@class='orders']");

    @UiElement(name = "Строки заказов")
    public final ElementsCollection orderRows = orders.$$x(".//tr[@data-row]");

    @UiElement(name = "Строка заказа")
    public SelenideElement orderRow(String id) {
        return orders.$x(String.format(".//tr[@data-row='%s']", id));
    }

    @UiElement(name = "Строка заказа: Открыть")
    public SelenideElement orderRowOpen(String id) {
        return orderRow(id).$x(".//button[normalize-space()='Открыть']");
    }

    @UiElement(name = "Строка заказа: Статус")
    public SelenideElement orderRowStatus(String id) {
        return orderRow(id).$x(".//td[@class='status']");
    }

    @UiElement(name = "Статья")
    public SelenideElement article(String slug) {
        return $x(String.format("//ul[@class='articles']/li[.//a[@href='/article/%s']]", slug));
    }

    @UiElement(name = "Статья: Like")
    public SelenideElement articleLike(String slug) {
        return article(slug).$x(".//button[normalize-space()='Like']");
    }
}
