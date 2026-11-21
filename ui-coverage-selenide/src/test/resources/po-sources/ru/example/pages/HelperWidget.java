package ru.example.pages;

import com.codeborne.selenide.SelenideElement;

import static com.codeborne.selenide.Selenide.$;

/** Selenide fields, no mapping, nobody extends it → reported as unmapped. */
public class HelperWidget {
    public SelenideElement toggle = $(".toggle");
}
