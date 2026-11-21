# UiAssistantForAQA

**Библиотека для оценки покрытия UI автотестами.**

Встраивается в существующие Selenide + TestNG тесты без изменения их кода, собирает два источника знаменателя (PageObject-скан + DOM-скан) и выдаёт отчёт о покрытии в JSON + HTML.

---

## Быстрый старт

### 1. Добавить зависимость

```xml
<dependency>
    <groupId>ru.negorkin</groupId>
    <artifactId>ui-coverage-spring-boot-starter</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

### 2. Аннотировать PageObject-классы

```java
@Page(url = "/orders/{id}")
public class OrderPage extends BasePage {

    @UiElement(name = "Submit order button")
    private SelenideElement submitButton = $("[data-testid=submit-order]");

    private SelenideElement cancelButton = $("#cancel");
    private ElementsCollection orderItems = $$(".order-item");

    @UiElement(ignore = true)
    private SelenideElement debugPanel = $(".debug");
}
```

Поля `SelenideElement` и `ElementsCollection` из родительских классов включаются автоматически.

### 3. Настроить `application.yml`

```yaml
ui-coverage:
  enabled: true
  output-dir: target/ui-coverage
  base-url: https://app.example.com
  known-pages:
    - /login
    - /orders/{id}
  page-objects:
    scan-paths:
      - src/test/java
    base-packages:
      - ru.example.pages
  thresholds:
    pages: 80
    elements: 60
    fail-on-threshold: false
```

Всё — TestNG listener регистрируется автоматически через `META-INF/services`. Отчёт генерируется после завершения suite.

---

## Как работает покрытие

Инвентарь элементов формируется из двух источников:

| Источник | Что даёт |
|---|---|
| **PageObject-скан** | Все `SelenideElement`/`ElementsCollection` поля в классах с `@Page` |
| **DOM-скан** | Интерактивные элементы, реально отрисованные в браузере во время прогона |

Каждый элемент получает один из четырёх статусов:

| Статус | Значение |
|---|---|
| `COVERED` | Задекларирован в PageObject, виден в DOM, тест коснулся |
| `UNCOVERED_DECLARED` | Задекларирован в PageObject, тест не коснулся — **главная цель** |
| `GHOST` | Тест коснулся, но PageObject не декларирует |
| `NEVER_IN_DOM` | Задекларирован, но ни разу не отрисовался |

Уровни покрытия (от мелкого к глубокому):
- `VISITED` — страница открыта
- `INTERACTED` — был клик, ввод текста, очистка поля, submit
- `VERIFIED` — было чтение состояния: getText, getAttribute, isDisplayed, isEnabled

---

## Аннотации

### `@Page`

```java
@Page(url = "/orders/{id}", aliases = {"/order/{id}"})
public class OrderPage { ... }
```

Привязывает класс к URL-шаблону. Плейсхолдеры `{id}`, `{uuid}` и т.п. автоматически нормализуются из живых URL.

### `@UiElement`

```java
@UiElement(name = "Human-readable name")
private SelenideElement myButton = $("[data-testid=my-btn]");

@UiElement(ignore = true)
private SelenideElement internalHelper = $(".hidden");
```

- `name` — отображаемое имя в отчёте (по умолчанию — имя поля).
- `ignore = true` — поле не включается в инвентарь.

### `@Fragment`

```java
@Fragment(of = "header")
public class HeaderComponent {
    private SelenideElement logo = $("a.logo");
}
```

Компонентный класс без привязки к конкретной странице. Его элементы идут под ключом `__global__` и сопоставляются с любой страницей, на которой DOM-скан их обнаружил.

---

## Конфигурация

| Ключ | По умолчанию | Описание |
|---|---|---|
| `ui-coverage.enabled` | `true` | Включить/выключить библиотеку |
| `ui-coverage.output-dir` | `target/ui-coverage` | Директория для отчётов |
| `ui-coverage.base-url` | `""` | Базовый URL приложения |
| `ui-coverage.known-pages` | `[]` | Список известных маршрутов |
| `ui-coverage.url-patterns` | `[]` | Правила нормализации URL: `"/users/\\d+ -> /users/{id}"` |
| `ui-coverage.element-selector` | `button,a[href],input,...` | CSS для DOM-сканера |
| `ui-coverage.ignore-selectors` | `[]` | CSS для исключения элементов |
| `ui-coverage.prefer-data-testid` | `true` | Предпочитать `data-testid` как ключ |
| `ui-coverage.page-objects.scan-paths` | `[]` | Пути к исходникам PageObject |
| `ui-coverage.page-objects.follow-inheritance` | `true` | Включать поля родительских классов |
| `ui-coverage.thresholds.pages` | `0` | Минимальный % покрытых страниц |
| `ui-coverage.thresholds.elements` | `0` | Минимальный % interaction-покрытия |
| `ui-coverage.thresholds.fail-on-threshold` | `false` | Роняет сборку при нарушении порога |

---

## Отчёты

После завершения TestNG suite в `target/ui-coverage/` появляются:

- **`report.json`** — машиночитаемый отчёт для CI и diff между прогонами.
- **`report.html`** — сводка с таблицей страниц, цветовой индикацией и списком непокрытых элементов.

Страница в отчёте подсвечивается зелёным при покрытии ≥ 80%, жёлтым при ≥ 50%, красным — ниже.

---

## Структура проекта

```
ui-coverage-core/                 Доменная модель, нормализаторы, калькулятор, writers
ui-coverage-selenide/             Selenide listener, DOM-сканер, PageObject-сканер, TestNG listener
ui-coverage-spring-boot-starter/  Spring Boot autoconfiguration и @ConfigurationProperties
ui-coverage-example/              Демо-тесты на локальной HTML-странице
```

---

## Ограничения

- **Динамические селекторы** `$("btn#" + id)` не извлекаются статически — поле попадает в инвентарь с типом `FIELD_NAME` и помечается `selectorResolution: dynamic`.
- **Родители без исходников** (библиотечные базовые классы) сканируются через рефлексию, которая видит `@FindBy`, но не аргументы `$()`.
- **iframe и Shadow DOM** требуют дополнительного переключения контекста — будет добавлено в следующей итерации.
- **Allure-attachment** — запланирован во второй итерации.
