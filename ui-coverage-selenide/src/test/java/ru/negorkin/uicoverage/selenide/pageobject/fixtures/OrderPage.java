package ru.negorkin.uicoverage.selenide.pageobject.fixtures;

import com.codeborne.selenide.ElementsCollection;
import com.codeborne.selenide.SelenideElement;
import ru.negorkin.uicoverage.selenide.annotation.Page;
import ru.negorkin.uicoverage.selenide.annotation.UiElement;

import static com.codeborne.selenide.Selenide.$;
import static com.codeborne.selenide.Selenide.$$;

/**
 * Fixture PageObject used by {@link ru.negorkin.uicoverage.selenide.pageobject.JavaParserPageObjectScannerTest}.
 *
 * Expected scan result: 5 elements total — 3 own fields plus 2 inherited from {@link BasePage}.
 * The {@code debugPanel} field is excluded because it is annotated {@code @UiElement(ignore = true)}.
 */
@Page(url = "/orders/{id}")
public class OrderPage extends BasePage {

    @UiElement(name = "Submit order button")
    private SelenideElement submitButton = $("[data-testid=submit-order]");

    private SelenideElement cancelButton = $("#cancel");

    private ElementsCollection orderItems = $$(".order-item");

    @UiElement(ignore = true)
    private SelenideElement debugPanel = $(".debug");
}
