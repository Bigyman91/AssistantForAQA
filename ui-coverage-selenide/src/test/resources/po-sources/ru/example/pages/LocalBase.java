package ru.example.pages;

import com.codeborne.selenide.SelenideElement;

import static com.codeborne.selenide.Selenide.$;

/** No @Page, but extended by OtherPage — not "unmapped". */
public class LocalBase {
    public SelenideElement footer = $("footer");
}
