package ru.negorkin.uicoverage.example.junit5.pages;

import com.codeborne.selenide.SelenideElement;
import ru.negorkin.uicoverage.selenide.annotation.Page;
import ru.negorkin.uicoverage.selenide.annotation.UiElement;

import static com.codeborne.selenide.Selenide.$;

/** Content of {@code <iframe src="/payment.html">}: a frame with its own URL is a page of its own. */
@Page(url = "/payment.html")
public class PaymentFrame {

    @UiElement(name = "Card number")
    public SelenideElement card = $("[name=card]");

    @UiElement(name = "Pay")
    public SelenideElement pay = $(".pay");
}
