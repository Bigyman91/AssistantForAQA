package ru.negorkin.uicoverage.example.plain.pages;

import com.codeborne.selenide.ElementsCollection;
import com.codeborne.selenide.SelenideElement;
import ru.negorkin.uicoverage.selenide.annotation.Page;
import ru.negorkin.uicoverage.selenide.annotation.UiElement;

import static com.codeborne.selenide.Selenide.$;
import static com.codeborne.selenide.Selenide.$$;

/**
 * PageObject for the demo.html page used in the example integration test.
 * 10 declared elements total.
 */
@Page(url = "/demo.html")
public class DemoPage {

    @UiElement(name = "Address input")
    public SelenideElement addressInput = $("#address");

    @UiElement(name = "Phone input")
    public SelenideElement phoneInput = $("#phone");

    @UiElement(name = "Delivery selector")
    public SelenideElement deliverySelect = $("[data-testid=delivery]");

    @UiElement(name = "Promo code input")
    public SelenideElement promoInput = $("[data-testid=promo-input]");

    @UiElement(name = "Apply promo button")
    public SelenideElement applyPromoButton = $("[data-testid=apply-promo]");

    @UiElement(name = "Total price")
    public SelenideElement totalPrice = $("[data-testid=total-price]");

    @UiElement(name = "Submit order button")
    public SelenideElement submitButton = $("[data-testid=submit-order]");

    @UiElement(name = "Cancel button")
    public SelenideElement cancelButton = $("[data-testid=cancel]");

    @UiElement(name = "Back link")
    public SelenideElement backLink = $("#back-link");

    @UiElement(name = "Help button")
    public SelenideElement helpButton = $("[data-testid=help-btn]");
}
