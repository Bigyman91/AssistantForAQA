package ru.negorkin.uicoverage.inspector.codegen;

import org.testng.annotations.Test;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.inspector.InspectedElement;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public class NamesTest {

    private static InspectedElement el(Map<String, String> attrs) {
        return new InspectedElement(attrs, null, null, null, List.of(), true, InspectedElement.SCAN, List.of());
    }

    @Test
    public void transliteratesRussian() {
        assertThat(Names.transliterate("Щука и Ёж")).isEqualTo("Shchuka i Ezh");
        assertThat(Names.camel("Удалить заказ?")).isEqualTo("udalitZakaz");
        assertThat(Names.pascal("Фильтры")).isEqualTo("Filtry");
    }

    @Test
    public void camelCaseFromVariousInputs() {
        assertThat(Names.camel("submit-order")).isEqualTo("submitOrder");
        assertThat(Names.camel("user_name field")).isEqualTo("userNameField");
        assertThat(Names.camel("createOrder")).isEqualTo("createOrder");
        assertThat(Names.camel("3D view")).isEqualTo("n3dView");
        assertThat(Names.camel("one two three four five")).isEqualTo("oneTwoThreeFour");
        assertThat(Names.camel("×")).isEmpty();
    }

    @Test
    public void pageClassNames() {
        assertThat(Names.pageClassName(new PageKey("/orders/{id}"))).isEqualTo("OrdersPage");
        assertThat(Names.pageClassName(new PageKey("/catalog.html"))).isEqualTo("CatalogPage");
        assertThat(Names.pageClassName(new PageKey("/admin/users/{id}/edit"))).isEqualTo("AdminUsersEditPage");
        assertThat(Names.pageClassName(new PageKey("/"))).isEqualTo("HomePage");
        assertThat(Names.pageClassName(new PageKey("/login-page"))).isEqualTo("LoginPage");
    }

    @Test
    public void typeSuffixes() {
        assertThat(Names.typeSuffix(el(Map.of("tag", "button")))).isEqualTo("Button");
        assertThat(Names.typeSuffix(el(Map.of("tag", "input", "type", "submit")))).isEqualTo("Button");
        assertThat(Names.typeSuffix(el(Map.of("tag", "input", "type", "checkbox")))).isEqualTo("Checkbox");
        assertThat(Names.typeSuffix(el(Map.of("tag", "input", "type", "email")))).isEqualTo("Input");
        assertThat(Names.typeSuffix(el(Map.of("tag", "a")))).isEqualTo("Link");
        assertThat(Names.typeSuffix(el(Map.of("tag", "div", "role", "tab")))).isEqualTo("Tab");
        assertThat(Names.typeSuffix(el(Map.of("tag", "select")))).isEqualTo("Select");
        assertThat(Names.typeSuffix(el(Map.of("tag", "span")))).isEqualTo("Element");
    }

    @Test
    public void fieldBaseSkipsOptionTextOfSelect() {
        assertThat(Names.fieldBase(el(Map.of("tag", "select", "text", "Новый Закрыт", "name", "status"))))
                .isEqualTo("status");
        assertThat(Names.fieldBase(el(Map.of("tag", "button", "text", "Сохранить", "testid", "save"))))
                .isEqualTo("save");
    }

    @Test
    public void scopeDeduplicates() {
        Names.Scope scope = new Names.Scope("OrdersPage");
        assertThat(scope.unique("saveButton")).isEqualTo("saveButton");
        assertThat(scope.unique("saveButton")).isEqualTo("saveButton2");
        assertThat(scope.unique("saveButton")).isEqualTo("saveButton3");
        assertThat(scope.unique("OrdersPage")).isEqualTo("OrdersPage2");
    }
}
