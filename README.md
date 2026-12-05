# AssistantForAQA

**Библиотека для оценки покрытия UI автотестами.**

Встраивается в существующие Selenide-тесты (TestNG или JUnit 5, со Spring или без) без изменения их кода, собирает два источника знаменателя (PageObject-скан + DOM-скан) и выдаёт отчёт о покрытии в JSON + HTML.

---

## Быстрый старт

### 1. Добавить зависимость — модуль вашего раннера

| Тесты | Зависимость | Конфигурация |
|---|---|---|
| TestNG | `ui-coverage-testng` | `src/test/resources/ui-coverage.yml` |
| JUnit 5 | `ui-coverage-junit5` | `ui-coverage.yml` + `junit.jupiter.extensions.autodetection.enabled=true` в `junit-platform.properties` (или `@ExtendWith(UiCoverageExtension.class)`) |
| + Spring Boot | дополнительно `ui-coverage-spring-boot-starter` | `application.yml` (ключи те же) |

```xml
<dependency>
    <groupId>io.github.bigyman91</groupId>
    <artifactId>ui-coverage-testng</artifactId>   <!-- или ui-coverage-junit5 -->
    <version>1.0.0</version>
    <scope>test</scope>
</dependency>
```

Слушатель TestNG и расширение JUnit 5 подключаются сами (`ServiceLoader`) — в `testng.xml` и в
тестах ничего объявлять не нужно. Готовые примеры: `ui-coverage-example-plain` (TestNG),
`ui-coverage-example-junit5`, `ui-coverage-example` (TestNG + Spring).

Публикуемые модули — `ui-coverage-core`, `-selenide`, `-testng`, `-junit5`, `-inspector`,
`-allure`, `-spring-boot-starter` (группа `io.github.bigyman91`). Инспектор как CLI — отдельный
исполняемый jar с классификатором `cli`. Как выпускается новая версия — `RELEASING.md`.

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

### 3. Настроить `ui-coverage.yml` (или `application.yml` со Spring)

Источники без Spring, по возрастанию приоритета: `ui-coverage.yml` → `ui-coverage.properties` →
`-Dui-coverage.*`. Списки в properties — через запятую или `url-patterns[0]=...` (если в регулярке есть запятые).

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

Всё. Отчёт генерируется после завершения suite (TestNG) или всего прогона (JUnit 5).

---

## Как работает покрытие

Инвентарь элементов формируется из двух источников:

| Источник | Что даёт |
|---|---|
| **PageObject-скан** | Все `SelenideElement`/`ElementsCollection` поля в классах с `@Page` / `@Fragment` |
| **DOM-скан** | Интерактивные элементы, реально отрисованные в браузере во время прогона |

Поля PageObject ищутся **в браузере их собственными локаторами** — поэтому сопоставляются любые
селекторы: классы, атрибуты, XPath, цепочки `$(".form").$("button")`, `$$(".row").get(2)`,
`byText`, `withText`, `byAttribute`, `By.*`, `@FindBy`, цепочки от другого поля (`filters.$x(".//input")`),
строковые константы класса и методы, принимающие id записи (см. «Записи из БД»). Не извлекаются
селекторы, вычисленные иначе, — см. «Ограничения».

### Записи из БД

Строки таблиц, карточки и т.п. различаются по id из БД. В PageObject это метод с параметром; шаблон —
через `String.format` (или `.formatted()`, или конкатенацию):

```java
public final SelenideElement orders = $x("//table[@class='orders']");

@UiElement(name = "Строка заказа: Открыть")
public SelenideElement orderRowOpen(String id) {
    return orders.$x(String.format(".//tr[@data-row='%s']", id)).$x(".//button[normalize-space()='Открыть']");
}
```

Параметр означает «любое значение»: элемент считается покрытым, если тест нажал «Открыть» в любой строке
(`[@data-row='%s']` → `[@data-row]`, `[@href='/article/%s']` → `starts-with(@href, '/article/')`).
Методы читаются, если возвращают `SelenideElement`/`ElementsCollection` одним `return`; вызовы своих
методов (`orderRow(id).$x(...)`) разворачиваются.

Каждый элемент получает один из статусов:

| Статус | Значение |
|---|---|
| `COVERED` | Задекларирован в PageObject, тест коснулся |
| `UNCOVERED_DECLARED` | Задекларирован, отрисовывался, тест не коснулся — **главная цель** |
| `NEVER_IN_DOM` | Задекларирован, но ни разу не отрисовался |
| `GHOST` | Тест коснулся, но PageObject не декларирует |
| `OBSERVED` | Только виден DOM-сканом: не задекларирован и не тронут |

Уровни покрытия (от мелкого к глубокому):
- `VISITED` — страница открыта
- `INTERACTED` — `click`, `setValue`, `selectOption`, `press*`, `hover`, `clear`, `submit`…
- `VERIFIED` — `should*`, `getText`, `val()`, `is*`, `exists`…

Уровень определяется по **команде Selenide**, а не по внутренним вызовам WebDriver: проверка
видимости, которую Selenide делает перед кликом, не превращает клик в проверку. Элемент
считается один раз за команду (поллинг `should*` не накручивает счётчик).

---

## Аннотации

### `@Page`

```java
@Page(url = "/orders/{id}", aliases = {"/order/{id}"})
public class OrderPage { ... }
```

Привязывает класс к URL-шаблону. Плейсхолдеры `{id}`, `{uuid}` и т.п. автоматически нормализуются из живых URL.

`aliases` — другие маршруты, на которых показывается та же страница: живой URL превращается в `url`
этого класса, поля считаются объявленными. Пример — react-admin: список на `/reviews`, а форма
редактирования открывается в `Drawer` уже на `/reviews/{id}`; без алиаса поля Drawer'а на `/reviews/{id}`
выглядят как `NEVER_IN_DOM`.

```java
@Page(url = "/reviews", aliases = {"/reviews/{id}", "/reviews/new"})
public class ReviewsPage { ... }
```

Плейсхолдер алиаса совпадает с одним сегментом пути (`/reviews/{id}` → `/reviews/606`, но не
`/reviews/606/history`).

## Хеш-роутинг

В приложениях на `HashRouter` (react-admin по умолчанию, Angular) маршрут лежит во фрагменте.
Если фрагмент похож на путь (`#/customers/606`, `#!/customers`), он становится путём страницы:
`/#/customers/606` → `/customers/{id}`, `/admin/#/settings` → `/settings`. Обычный якорь
(`#section`) по-прежнему отбрасывается, `url-patterns` и `known-pages` применяются к уже
восстановленному пути.

### `@UiElement`

```java
@UiElement(name = "Human-readable name")
private SelenideElement myButton = $("[data-testid=my-btn]");

@UiElement(ignore = true)
private SelenideElement internalHelper = $(".hidden");
```

- `name` — отображаемое имя в отчёте (по умолчанию — имя поля).
- `ignore = true` — поле не включается в инвентарь.
- `suggestedTestId = "..."` — у элемента нет устойчивого локатора: какой `data-testid` попросить у
  разработчиков. Отчёт показывает его в «Качество PO → Кандидаты на data-testid», пока локатор его не использует.
  Проставляется инспектором.
- `states = {...}` — состояния, в которых тесты должны увидеть элемент: `enabled`, `disabled`, `readonly`,
  `checked`, `unchecked`, `expanded`, `collapsed`, `empty`, `filled`, `invalid`, `hidden`.
  Состояние фиксируется в момент касания (для клика — до клика). Отчёт показывает увиденные состояния
  и ожидаемые, но не проверенные (`expanded ✗`), сводка — «Состояния: N из M».

```java
@UiElement(name = "Submit", states = {"disabled", "enabled"})
private SelenideElement submit = $("#submit");
```

### Фреймы (iframe)

Переключение `switchTo().frame(...)` / `defaultContent()` отслеживается, содержимое фрейма сканируется сразу.

- Фрейм **со своим URL** (`<iframe src="/payment.html">`) — отдельная страница: `@Page(url = "/payment.html")`.
  Один и тот же виджет на разных страницах учитывается один раз.
- Фрейм **без своего URL** (`srcdoc`, `about:blank`) — страница `родитель::селектор фрейма`:
  `@Page(url = "/checkout::#card-frame")`.
- Скриншот и рамки визуального отчёта снимаются только с основной страницы, не изнутри фрейма.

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
| `ui-coverage.scan-on` | `NAVIGATION` | `EVERY_ACTION` — пересканировать DOM после каждого действия, если он изменился (модалки, ленивый контент, SPA) |
| `ui-coverage.prefer-data-testid` | `true` | Предпочитать `data-testid` как ключ |
| `ui-coverage.page-objects.enabled` | `true` | Сканировать исходники PageObject (выключить, чтобы знаменателем был только DOM-скан) |
| `ui-coverage.page-objects.scan-paths` | `[]` | Пути к исходникам PageObject |
| `ui-coverage.page-objects.base-packages` | `[]` | Пакеты под `scan-paths`, в которых искать PageObject и исходники их базовых классов; пусто — весь `scan-paths` |
| `ui-coverage.page-objects.follow-inheritance` | `true` | Включать поля родительских классов |
| `ui-coverage.page-objects.max-inheritance-depth` | `5` | Предельная глубина подъёма по иерархии наследования |
| `ui-coverage.page-objects.warn-on-unannotated` | `true` | Предупреждать о классах с полями Selenide, ни к какой странице не привязанных (раздел «Unmapped PageObjects») |
| `ui-coverage.pages.<класс>` | `{}` | Привязка класса к URL без аннотации — имя класса (простое или полное) → шаблон: в YAML `pages: { ru.example.OrderPage: /orders/{id} }`, в `.properties` — `ui-coverage.pages.ru.example.OrderPage=/orders/{id}` |
| `ui-coverage.thresholds.pages` | `0` | Минимальный % покрытых страниц |
| `ui-coverage.thresholds.elements` | `0` | Минимальный % interaction-покрытия |
| `ui-coverage.thresholds.fail-on-threshold` | `false` | Роняет сборку при нарушении порога |
| `ui-coverage.run-id` | `""` | Общий id форков одной сборки: включает склейку снапшотов |
| `ui-coverage.thresholds.no-regression` | `false` | Падать, если покрытие хуже, чем в `baseline` |
| `ui-coverage.thresholds.baseline` | `""` | Базовый `report.json` для сравнения |
| `ui-coverage.allure.per-test` | `true` | Вложение «UI coverage» к каждому тесту (только при `ui-coverage-allure` в classpath) |
| `ui-coverage.allure.summary` | `true` | Результат «UI coverage report» в конце прогона |
| `ui-coverage.report.screenshots` | `true` | Скриншоты страниц для визуального отчёта |
| `ui-coverage.report.screenshot-max-height` | `8000` | Максимальная высота скриншота (px) |
| `ui-coverage.report.screenshot-quality` | `70` | Качество JPEG, 1–100 |
| `ui-coverage.inspector.enabled` | `false` | Пассивный инспектор (см. ниже) |
| `ui-coverage.inspector.output-dir` | `<output-dir>/inspector` | Куда писать результат инспектора |
| `ui-coverage.inspector.base-package` | `generated.pages` | Пакет сгенерированных PageObject |
| `ui-coverage.inspector.locator-style` | `AUTO` | Стиль локаторов в PageObject: `AUTO`, `CSS` или `XPATH` (см. ниже) |
| `ui-coverage.inspector.element-selector` | `""` | CSS элементов, которые собирает инспектор; пусто — интерактивные элементы по умолчанию |
| `ui-coverage.inspector.ignore-selectors` | `[]` | CSS элементов, которые инспектор пропускает |

---

## Инспектор и генерация PageObject

Собирает элементы страниц с проверенными CSS и XPath и генерирует черновики PageObject.

**Из теста, одной строкой:**

```java
Selenide.open("/orders");
UiInspector.dump("orders");   // → target/ui-inspector/orders/
```

**Пассивно во время обычного прогона:** `-Dui-coverage.inspector.enabled=true` (или в `application.yml`).
После каждой навигации — полный скан; между действиями `MutationObserver` фиксирует появившиеся
элементы, поэтому попадают и модалки-порталы, которые тест открыл и закрыл.

**Из командной строки, без тестов:** `./mvnw -pl ui-coverage-inspector package` собирает
`ui-coverage-inspector/target/ui-coverage-inspector-<version>-cli.jar` (в Maven Central этого jar нет —
он утолщён зависимостями; готовый файл прилагается к GitHub Release, либо соберите сами):

```
java -jar ui-coverage-inspector-1.0.0-cli.jar --url https://app.example.com/login \
     --do "type:#login=admin" --do "type:#password=secret" --do "click:button[type=submit]" \
     --do "click:#open-filters" --out ./inspector --package my.pages --locator-style css
```

Шаги `--do` выполняются по порядку: `click:<css>`, `type:<css>=<text>`, `open:<url>`, `wait:<ms>`,
`capture`. Всё, что появилось после шага (модалки, меню), попадает в результат; смена URL — новая
страница. В `type:` текст начинается после первого `=` вне `[...]`, `(...)` и кавычек, так что
атрибутные селекторы работают: `type:input[name=email]=me@example.com`. Если шаг упал, собранное до
него всё равно записывается (код выхода 1, в выводе — на каком шаге остановились).
`--headed` показывает браузер, `--name` задаёт имя класса, `--help` — все опции.

Что собирается: интерактивные элементы, включая скрытые в DOM модалки и открытый Shadow DOM.
Селекторы — по приоритету `data-testid` → `id` (кроме сгенерированных `:r1:`, `ember12`…) → `name` /
`aria-label` / `placeholder` → текст (`normalize-space()`) → `label` → скоуп модалки/формы →
индекс (помечается как хрупкий). Каждый селектор проверяется в браузере: находит ровно свой элемент.

Результат:

```
elements.json                      элементы, селекторы, модалки, сравнение с PageObject
elements.md                        таблицы: контейнер | имя | CSS | XPath | стабильность | в PageObject
pageobjects/generated/pages/*.java @Page-класс страницы + @Fragment на каждую модалку
```

Имена классов уникальны в пакете: страницы, отличающиеся только параметром, получают его в имени
(`/editor` → `EditorPage`, `/editor/{slug}` → `EditorBySlugPage`). Файлы прошлой генерации, которых
больше нет, удаляются (список — в `pageobjects/.generated`); свои файлы в этой папке не трогаются.
Элементы считаются коллекцией (`$$`), только если её локатор находит ровно эти элементы.

Правила генерации (по порядку):

| Ситуация | Что генерируется |
|---|---|
| Элемент в записи из БД: `data-row` (и `data-id`, `data-uuid`, `data-key`…), атрибут с uuid или — если id в разметке нет — сегмент ссылки, уникальный среди записей (`/article/{slug}`) | поле блока списка, коллекция всех записей, метод записи `orderRow(String id)` и методы её элементов `orderRowOpenButton(String id)` |
| Нумерованные элементы без id и ссылок (пагинация `1 2 3`) | то же, номер — параметр: `paginationItem(String number)` |
| Локатор элемента уникален на странице | обычное поле |
| Не уникален (например, «Сбросить» и в фильтрах, и в тулбаре), но уникален внутри блока с устойчивым локатором | поле блока `filters = $x(...)` и поле от него `filtersSbrositButton = filters.$x(".//...")` |
| Ничего из этого | рабочий запасной локатор + `@UiElement(suggestedTestId = "...")` + `TODO`; в отчёте покрытия — кандидат на data-testid. Строки списка без id — одна коллекция с одним кандидатом |

Данные и надписи: в пассивном режиме одно место страницы с разным содержимым в разных визитах — это
данные (локатор без текста); до 3 разных надписей интерфейса в одном месте («Sign in» / «New Article») —
разные состояния, каждая своим полем. Значения вида `user27kk…`, uuid, числа и счётчики `(12)` в локаторы
не попадают. В записи элементы ищутся по тому, что одинаково во всех записях (текст кнопки, класс), а не по данным
(имя автора, счётчик). `locator-style: xpath` даёт весь код на `$x()`.

В пассивном режиме элемент, появившийся между командами (SPA, модалки), относится к странице, на
которой он появился, даже если тест уже ушёл на другой маршрут. С форками (`ui-coverage.run-id`)
каждый форк сохраняет снапшот в `inspector/raw/`, и результат собирается из всех форков сборки.

```java
@Page(url = "/orders.html")
public class OrdersPage {
    @UiElement(name = "Телефон")
    public final SelenideElement telefonInput = $x("//label[normalize-space()='Телефон']/following::input[1]");
    @UiElement(name = "Создать")
    public final SelenideElement createOrderButton = $("[data-testid=\"create-order\"]");
    // 3 similar elements
    @UiElement(name = "Открыть")
    public final ElementsCollection otkrytButtons = $$x("//button[normalize-space()='Открыть']");
    @UiElement(name = "Оценить")
    public final SelenideElement otsenitButton = $(shadowCss("button", "#rating"));
}
```

Стиль локаторов задаётся в том же конфиге, что и остальные настройки (`ui-coverage.yml`,
`application.yml`, `-Dui-coverage.inspector.locator-style=...`), в CLI — `--locator-style`:

| Значение | Что генерируется |
|---|---|
| `AUTO` | CSS; XPath — если CSS только структурный (класс/тег), а XPath находит элемент по тексту или `label` (пример выше) |
| `CSS` | Только `$()` / `$$()`. Хрупкий CSS получает `TODO` с подсказкой стабильного XPath; XPath — лишь когда CSS-локатора нет вовсе |
| `XPATH` | Только `$x()` / `$$x()`. Элементы в Shadow DOM остаются `shadowCss(...)`: XPath не проходит через shadow root |

```yaml
ui-coverage:
  inspector:
    enabled: true
    base-package: ru.myproject.pages
    locator-style: css
```

Если для страницы уже есть PageObject, в `elements.md` появляется раздел «Сравнение с PageObject»:
элементы, которых нет ни в одном поле (кандидаты на добавление), и поля, которые ни разу не нашлись
на странице. Существующий код не изменяется.

---

## Отчёты

После завершения TestNG suite в `target/ui-coverage/` появляются:

- **`report.json`** — машиночитаемый отчёт для CI и diff между прогонами.
- **`report.html`** — визуальный отчёт, один самодостаточный файл (данные и скриншоты внутри):
  скриншот каждой страницы с рамками элементов (зелёная — проверен, жёлтая — только взаимодействие,
  красная — не покрыт, серый пунктир — призрак), подсказка при наведении (локатор, `файл:строка`, тесты),
  фильтры по статусу и по тесту, таблица элементов, раздел «Тесты». Ссылка на страницу — `report.html#page=/orders/{id}`.
- **`screenshots/`** — скриншоты страниц (JPEG, один на шаблон страницы, при первом открытии).
- **`element-test-map.json`** — какие тесты трогают какие поля PageObject (с `файл:строка` поля).

Страница в отчёте подсвечивается зелёным при покрытии ≥ 80%, жёлтым при ≥ 50%, красным — ниже.

### Качество PageObject

Раздел `quality` в `report.json` и вкладка «Качество PO» в `report.html` (`report.html#quality`):

| Подсказка | Когда |
|---|---|
| Хрупкий локатор | `nth-of-type`/`nth-child`, индекс `.get(n)`, абсолютный/позиционный XPath, цепочка CSS длиннее 4 уровней, сгенерированные id/классы (`:r1:`, `ember12`, `css-1x2y3z`, CSS-модули) |
| Дубль | Несколько одиночных полей PageObject указывают на один элемент (коллекции `$$` не в счёт) |
| Мёртвое поле | Страница открывалась, а элемент ни разу не отрисовался |
| Кандидат в PageObject | Призраки, чаще всего используемые тестами, — с готовым селектором |

### Связь элементов с тестами

У каждого элемента в `report.json` есть `tests` (тест → `INTERACTED` / `VERIFIED`) и `declaredAt`
(`src/test/java/.../OrderPage.java:42`); у призраков — готовые `suggestedCss` / `suggestedXpath` для
PageObject. Раздел `tests` — обратный взгляд: какие страницы открыл и какие элементы тронул каждый тест.

**Какие тесты затронуло изменение PageObject** (по карте из последнего полного прогона):

```
java -cp <classpath> ru.negorkin.uicoverage.core.impact.ImpactedTests --format surefire \
     target/ui-coverage $(git diff --name-only origin/main)
# → CatalogTest#search+filter,OrderTest#submit
mvn test -Dtest="CatalogTest#search+filter,OrderTest#submit"
```

Без `--format` — по одному id теста на строку. Поля базовых классов привязаны к своему классу:
изменение `BasePage.java` затрагивает тесты, трогавшие поля `BasePage`.

### Сравнение с базовым прогоном (MR / PR)

Сравните `report.json` текущей ветки с отчётом основной ветки (сохраните его артефактом CI):

```
java -cp <classpath> ru.negorkin.uicoverage.core.diff.DiffReports \
     base/report.json target/ui-coverage/report.json --format md --out coverage-diff.md
```

Что показывает: потерянное покрытие (было покрыто — стало нет), новое покрытие, новые непокрытые поля
PageObject, новые призраки (с готовым селектором для PO), удалённые поля и изменение процентов.

- `--format md` — комментарий в MR/PR (например, через `gh pr comment --body-file coverage-diff.md`
  или GitLab API); `text` — одна строка для лога; `codequality` — отчёт GitLab Code Quality
  (`artifacts: reports: codequality:`), замечания привязаны к `файл:строка` поля PageObject.
- `--fail-on-regression` — код выхода 1, если покрытие ухудшилось.

То же как порог сборки:

```yaml
ui-coverage:
  thresholds:
    no-regression: true
    baseline: base/report.json   # нет файла — сравнение пропускается с предупреждением
```

Регрессия — потеряно покрытие хотя бы одного поля PageObject или снизился взвешенный процент
взаимодействия. В режиме форков проверку делает `MergeReports`.

### Allure

Добавьте `ui-coverage-allure` рядом с вашим адаптером Allure (`allure-testng`, `allure-junit5`…):

```xml
<dependency>
    <groupId>io.github.bigyman91</groupId>
    <artifactId>ui-coverage-allure</artifactId>
    <version>1.0.0</version>
    <scope>test</scope>
</dependency>
```

- у каждого теста — вложение **«UI coverage»**: какие страницы открыл и какие элементы тронул
  (взаимодействие / проверка, призраки — с готовым селектором);
- в конце прогона — результат **«UI coverage report»** (сьют «UI coverage») со сводкой и
  самодостаточным `report.html` во вложении; `failed`, если пороги покрытия не выполнены.
  При форках каждый форк добавляет такой результат с одним history id — Allure показывает их как
  повторы одного теста, последний (полный) — основной.

Отключение: `ui-coverage.allure.per-test=false`, `ui-coverage.allure.summary=false`.
Поддерживается **Allure Java 2.x**. В Allure 3.x изменился API жизненного цикла — модуль это
распознаёт, пишет предупреждение в лог и отключается, не мешая прогону.

### Параллельный запуск в нескольких JVM (surefire `forkCount`)

Задайте всем форкам общий `ui-coverage.run-id` — например, время сборки:

```xml
<properties>
    <maven.build.timestamp.format>yyyyMMddHHmmssSSS</maven.build.timestamp.format>
</properties>
...
<argLine>-Dui-coverage.run-id=${maven.build.timestamp}</argLine>
```

Каждый форк пишет `target/ui-coverage/raw/<pid>-<uuid>.json` и строит отчёт из всех снапшотов этого
`run-id` (под файловой блокировкой) — форк, завершившийся последним, оставляет полный отчёт.
Пороги в форках только логируются (ранний форк видит часть данных); проверяйте их шагом склейки:

```
java -cp <classpath> ru.negorkin.uicoverage.core.merge.MergeReports target/ui-coverage <run-id>
```

(код выхода 1 — пороги нарушены). Без `run-id` склейки нет — снапшоты прошлых сборок не подмешиваются.
Пример с двумя форками и шагом склейки отдельным запуском surefire — `ui-coverage-example-plain/pom.xml`.

---

## Структура проекта

```
ui-coverage-core/                 Доменная модель, нормализаторы, калькулятор, writers
ui-coverage-selenide/             selector-engine.js, слушатели, сканеры, фасад UiCoverage, загрузка конфига
ui-coverage-testng/               Интеграция с TestNG (ServiceLoader)
ui-coverage-junit5/               Интеграция с JUnit 5 (extension)
ui-coverage-inspector/            Инспектор элементов и генерация PageObject
ui-coverage-allure/               Интеграция с Allure 2.x (вложения к тестам, сводка прогона)
ui-coverage-spring-boot-starter/  Spring Boot autoconfiguration и @ConfigurationProperties
ui-coverage-test-fixtures/        Демо-страницы и локальный HTTP-сервер для примеров
ui-coverage-example/              Пример: TestNG + Spring
ui-coverage-example-plain/        Пример: TestNG без Spring
ui-coverage-example-junit5/       Пример: JUnit 5 без Spring
```

Сборка: `./mvnw verify` (нужен Chrome — браузерные тесты идут в headless-режиме).

---

## Ограничения

- **Вычисляемые селекторы**, кроме шаблонов записей (параметр внутри значения атрибута или текста), — `$("btn#" + id)`, `(//tr)[" + n + "]`, `parent()` / `closest()` — не извлекаются статически — поле попадает в инвентарь с типом `FIELD_NAME`, помечается `selectorResolution: dynamic` и не сопоставляется с DOM.
- **Базовые классы без исходников** (из jar) читаются через рефлексию: поля с `@FindBy` получают локатор, поля с `$(...)` в инициализаторе — только `dynamic` (инициализатор не виден без исходников).
- **Классы с полями Selenide без `@Page` / `@Fragment`** (и не являющиеся базовыми для размеченных) не считаются — они перечислены в отчёте в разделе «Unmapped PageObjects» и в логе (`page-objects.warn-on-unannotated`).
- **Shadow DOM:** поля с `shadowCss(...)` / `shadowDeepCss(...)` сопоставляются; DOM-скан покрытия сам в shadow roots не заходит — незадекларированные элементы внутри них не попадают в OBSERVED. **iframe:** cross-origin фреймы без собственного URL получают ключ `__unknown__::…` (родитель недоступен из фрейма).
- **Элементы, появившиеся после навигации** (модалки, SPA без смены URL) в режиме по умолчанию учитываются, только когда тест их коснулся; с `scan-on: EVERY_ACTION` — сразу после действия, которое их показало.
- **Накладные расходы:** ~3 мс на команду Selenide (одно обращение к браузеру). На синтетической локальной странице это ~22% времени прогона (`OverheadBenchmark` в `ui-coverage-example-plain`); на реальном приложении, где шаг теста длится сотни миллисекунд, — единицы процентов.
- **Визуальный отчёт:** скриншот всей страницы — только в Chrome (CDP), в остальных браузерах — видимая область; у коллекции `$$` рамка рисуется вокруг первого элемента (счётчик «тронуто N из M» — в подсказке и таблице); элементы, которых не было на странице при первом открытии (модалки), рамок не получают.
- **Allure 3.x** пока не поддерживается (см. раздел Allure).
