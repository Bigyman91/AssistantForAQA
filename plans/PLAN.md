# План развития UiAssistantForAQA

## Текущее состояние (MVP готов)

Библиотека покрытия UI автотестами для Selenide + TestNG (Spring Boot starter):
- знаменатель = PageObject-скан (JavaParser, `@Page`/`@UiElement`/`@Fragment`) + DOM-скан (`uicov/selector-engine.js`);
- числитель = `CoverageWebDriverListener` (VISITED / INTERACTED / VERIFIED);
- статусы COVERED / UNCOVERED_DECLARED / GHOST / NEVER_IN_DOM;
- отчёты JSON + HTML, пороги, нормализация URL.

Использование и конфигурация — в `README.md`.

### Известные проблемы MVP
- **Ключи PO и DOM совпадают только для `#id` и `data-testid`.** `$(".order-item")`, `[name=email]`,
  `[data-qa=x]`, `button#foo`, XPath → элемент одновременно UNCOVERED_DECLARED и GHOST.
- Без Spring-контекста нет ни слушателя, ни отчёта.
- Нет JUnit 5, нет склейки параллельных форков.

---

## Порядок работ

| Шаг | Что | Срок | Результат |
|---|---|---|---|
| 0 ✅ | Гигиена проекта | 0.5 дня | git + CI |
| 1 ✅ | Общий движок селекторов (`selector-engine.js`) | 2–3 дня | фундамент для шагов 2 и 3 |
| 2 | Корректное сопоставление PO ↔ DOM | ~1 нед | честный отчёт на любых селекторах |
| 3 | Инспектор + генерация PageObject | ~1 нед | связка «сгенерировал PO → видишь покрытие» → **v0.2** |
| 4 | Остаток ядра: производительность, без Spring, JUnit 5, форки | ~1–1.5 нед | применимо на любом проекте → **v0.3** |
| 5 | Ключевые фичи: визуальный отчёт, тест↔элемент, diff, Allure | 3–4 нед | **v1.0-кандидат** |
| 6 | Глубокие метрики | 3–5 нед | состояния, аналитика, Playwright |

Почему так: инспектор и сопоставление PO↔DOM используют одну и ту же браузерную логику
(вычисление CSS/XPath, уникальность, контейнеры). Инспектор до исправления сопоставления
генерировал бы PO, на которых отчёт покрытия показывает ложные GHOST/UNCOVERED.

---

## Шаг 0. Гигиена проекта — ✅ готово

- [x] `git init`, `.gitignore` (`target/`, `.idea/`, `.aiforopenide/`)
- [x] Удалить остаток шаблона Spring Boot: корневой `src/`
- [x] Maven Wrapper (`./mvnw`, Maven 3.9.11)
- [x] CI: `.github/workflows/ci.yml` — `./mvnw verify` + headless Chrome, отчёт покрытия как артефакт
      (не проверен на реальном раннере, пока нет удалённого репозитория)
- [x] SLF4J вместо `java.util.logging`, единый префикс `[UiCoverage]`

---

## Шаг 1. Общий движок селекторов — ✅ готово

`ui-coverage-selenide/src/main/resources/uicov/selector-engine.js` → `window.__uicov`,
Java-фасад `ru.negorkin.uicoverage.selenide.engine.SelectorEngine`
(+ `ScanOptions`, `ScanResult`, `ElementInfo`, `ContainerInfo`, `SelectorSuggestion`, `Locator`).

- Ленивая установка в документ с проверкой версии (хэш скрипта): после навигации или при
  устаревшей копии переустанавливается автоматически.
- `findAll / count / pointsTo` — CSS и XPath единообразно; `count = -1` для невалидного селектора.
- `describe(el)` — атрибуты (контракт с `ElementKeyResolver` сохранён), видимость, rect, контейнер.
- `suggest(el)` — лучшие CSS и XPath независимо, каждый проверен в браузере на «ровно этот элемент»:
  1. testid (`data-testid`, `data-test-id`, `data-qa`, `data-test`, `data-cy`)
  2. id (кроме сгенерированных: `:r1:`, `ember12`, `mat-input-3`, uuid, длинные числа)
  3. `name`, `aria-label`, `placeholder`, `title`, `alt`; `value` для submit/button
  4. текст `normalize-space()`; `contains()` для длинного текста / nbsp; кавычки через `concat()`
  5. label (`for` / обёртка / `aria-labelledby`)
  6. `href`, стабильные классы (мусорные `css-…`, `sc-…`, `jss…`, CSS-модули, state-классы отброшены),
     `input[type]`, тег
  7. скоуп контейнера (modal / form / section / nav …): якорь по testid / id / aria-label /
     заголовку → `//div[@role='dialog'][.//h2[normalize-space()='…']]//button[…]`
  8. fallback `fragile`: `(//…)[n]`, `nth-of-type`-путь, абсолютный XPath
- Shadow DOM: CSS внутри shadow root + цепочка хостов, XPath = null.
- `scan(opts)` — `ScanOptions.coverage(...)` (только видимые, без генерации) и
  `ScanOptions.inspector()` (скрытые модалки, Shadow DOM, селекторы); список модалок с заголовками.
- `DomInventoryScanner` переведён на движок; `inventory.js` / `inventory-single.js` удалены.

Тесты: `SelectorEngineTest` (21 тест, headless Chrome, `engine-fixture.html`), включая
инвариант «каждый сгенерированный CSS и XPath находит ровно свой элемент».

---

## Шаг 2. Корректное сопоставление PO ↔ DOM

### 2.1 Новая модель идентичности
- Идентичность PO-элемента = `declaredIn` (`ru.example.OrderPage#submitButton`), селектор — атрибут.
- `PageObjectRegistry`: `PageKey → List<PoElement>` (+ все `@Fragment` для любой страницы).

### 2.2 Сопоставление в браузере
- DOM-скан передаёт в браузер PO-селекторы текущей страницы; `selector-engine` находит узлы
  и помечает их маркером (`WeakMap` узел → PO-id).
- DOM-узел, совпавший с PO-селектором, мержится в PO-запись (`origins += DOM_SCAN`),
  отдельная DOM-запись не создаётся.
- При взаимодействии: маркер / `el.matches(poSelector)` → PO-ключ; иначе `ElementKeyResolver` → GHOST.
- `$$` — одна PO-запись, в отчёте «тронуто N из M».
- Цепочки `$(".form").$("button")`, `byText`/`withText`: JavaParser-сканер собирает список шагов,
  движок выполняет их последовательно. Неподдерживаемое → `selectorResolution: dynamic`.

### 2.3 `SelenideLogger` как основной источник событий
- `SelenideCoverageListener implements LogEventListener` — исходный селектор + команда
  без похода в браузер.
- `click/setValue/selectOption/press*/hover` → INTERACTED; `should*/getText/getValue/is*/exists` → VERIFIED.
- `WebDriverListener` — fallback для чистого Selenium; дедупликация (thread, element, command).

### 2.4 Отдельный origin для касаний
`markTouched` для неизвестного ключа сейчас ставит `DOM_SCAN`, даже если скан элемент не видел →
ввести `Origin.INTERACTION`.

**Готово:** интеграционный тест на `demo.html` с селекторами класс / `[name]` / `[data-qa]` /
`tag#id` / XPath / `byText` / цепочка / `$$` → корректные статусы, 0 ложных GHOST.

---

## Шаг 3. Инспектор + генерация PageObject

Новый модуль `ui-coverage-inspector` (зависит от `ui-coverage-selenide`).

### 3.1 Сбор элементов
- **Скан страницы:** все интерактивные элементы, включая скрытые в DOM модалки
  (`hidden: true`), Shadow DOM (рекурсивно по открытым `shadowRoot`).
- **Пассивный сбор при прогоне тестов:** `MutationObserver` фиксирует узлы, появлявшиеся
  между действиями → модалки-порталы (React/Vue/MUI/Ant), открытые тестами.
  Выгрузка в `output-dir/inspector/`.
- Группировка: страница → контейнер (page / modal «Заголовок» / form).
- Определение коллекций: один и тот же структурный селектор → N узлов → `$$`.
- *(Позже, опционально)* активный краулер: клик по `aria-haspopup`, `aria-controls`,
  `data-bs-toggle=modal` → скан → `Esc`. Только по флагу, с белым списком триггеров и
  чёрным списком по тексту («удалить», «оплатить», «выйти»).

### 3.2 Вывод
- `elements.json` — машиночитаемо (для отчёта покрытия и CI);
- `elements.md` / HTML-таблица: контейнер | имя | CSS | XPath | стабильность;
- **Java PageObject:**
  ```java
  @Page(url = "/orders/{id}")
  public class OrderPage {
      @UiElement(name = "Сохранить")
      private SelenideElement saveButton = $x("//button[normalize-space()='Сохранить']");
      private SelenideElement email = $("input[name=\"email\"]");
      private ElementsCollection orderItems = $$("[data-testid=\"order-item\"]");
  }

  @Fragment(of = "delete-order-dialog")
  public class DeleteOrderDialog { ... }
  ```
  - `@Page(url)` — из текущего URL через `UrlNormalizer`;
  - модалки → отдельные `@Fragment`-классы;
  - имена полей: testid / aria-label / текст → camelCase + суффикс по типу
    (`Button`, `Input`, `Link`, `Select`), транслитерация кириллицы, разрешение дублей;
  - предпочтение CSS, XPath — когда нужен текст/скоуп;
  - `fragile`-селекторы помечаются `// TODO: попросить data-testid`.

### 3.3 Работа с существующими PO
- Не перезаписывать: режим diff — «элементы на странице, которых нет в `OrderPage`»
  (кандидаты на добавление) и «поля `OrderPage`, не найденные на странице».
- Вывод в отдельный файл / консоль, существующий код не трогаем.

### 3.4 Запуск
- Из теста: `UiInspector.dump("orders")` / аннотация на тесте;
- Флагом прогона: `-Dui-coverage.inspector.enabled=true` (пассивный сбор);
- CLI: `java -jar ui-coverage-inspector.jar --url https://… --out ./generated`
  (открыть страницу, опционально логин-скрипт, скан).

**Готово:** на `demo.html` (с модалкой) генерируется PO, который компилируется, и
example-тест на нём даёт корректный отчёт покрытия без ложных GHOST.

---

## Шаг 4. Остаток ядра

### 4.1 Производительность
- Кеш `remoteWebElementId → ElementKey` на страницу (Selenide `should*` поллит элемент).
- Реально использовать `scan-on` (свойство есть, не подключено): NAVIGATION | EVERY_ACTION с дебаунсом;
  `MutationObserver` из шага 3 для SPA.
- Бенчмарк example-сьюта с покрытием и без → overhead ≤ 10–15%, контроль в CI.

### 4.2 Независимость от Spring
- Фасад `UiCoverage` в `ui-coverage-selenide`, собирает компоненты сам.
- Конфиг: `ui-coverage.yml` / `.properties` в classpath + `-Dui-coverage.*`.
- Spring-стартер — тонкий адаптер `UiCoverageProperties` → конфиг фасада.

### 4.3 JUnit 5 и разделение модулей
- `ui-coverage-junit5`: Extension, один отчёт на прогон через root `ExtensionContext.Store`.
- TestNG-интеграцию вынести в `ui-coverage-testng`.

### 4.4 Параллельные форки
- Каждый форк → `output-dir/raw/<uuid>.json`; `RawResultMerger` (union origins, max interaction, union тестов).
- Сборка отчёта: Maven-плагин `ui-coverage:report` или CLI `merge`.

### 4.5 Долги MVP
- `warn-on-unannotated` — свойство есть, не подключено.
- PO-классы без `@Page` и без override сейчас молча пропускаются → раздел «unmapped» в отчёте.
- Родители PO из jar (без исходников) → reflection-fallback для `@FindBy`.
- `WebDriverRunner.addListener` действует только на драйверы, созданные после регистрации —
  обработать уже запущенный драйвер.
- `interactionPercent` — среднее по страницам без весов; добавить взвешенный вариант и подписать в отчёте.

**Готово:** примеры TestNG+Spring, TestNG без Spring, JUnit 5; параллельный прогон
(2 форка) → один корректный отчёт.

---

## Шаг 5. Ключевые фичи

### 5.1 Визуальный отчёт
- Скриншот на `PageKey` + `boundingClientRect` элементов (из `selector-engine`).
- Оверлей: зелёный — VERIFIED, жёлтый — только INTERACTED, красный — UNCOVERED,
  серый пунктир — GHOST. Hover → имя поля, селектор, тесты.
- Self-contained HTML (данные JSON-инлайном), фильтры по статусу/странице/тесту.
- Опции: `report.screenshots`, сжатие, лимит размера.

### 5.2 Связь элемент ↔ тест
- `CoverageEntry` хранит `Set<testId>` (сейчас `CoverageRecorder.currentTestId` нигде не пишется).
- Отчёт в обе стороны; `element-test-map.json`; CLI `impacted --changed OrderPage.java`.
- Для непокрытых элементов — готовый селектор из инспектора.

### 5.3 Diff прогонов и CI
- `ui-coverage diff base.json current.json` → новые непокрытые, потерянное покрытие, новые GHOST.
- Markdown для комментария в MR/PR, формат Code Quality для GitLab.
- Порог `thresholds.no-regression: true`.

### 5.4 Allure
- `ui-coverage-allure`: HTML-отчёт и summary во вложения; per-test «покрытые элементы».
- Опционально — Allure-плагин с вкладкой.

### 5.5 iframe
- Скан при `switchTo().frame()`, `PageKey = page::frameSelector`.

---

## Шаг 6. Глубокие метрики

- **Покрытие состояний:** фиксировать `disabled`, `readonly`, `aria-invalid`, `checked`,
  `aria-expanded`, пустое/заполненное; `@UiElement(states = {...})` — ожидаемые состояния.
- **Вес по реальному использованию:** импорт аналитики (Яндекс.Метрика, GA4, Matomo);
  risk score = usage × (1 − coverage).
- **Playwright Java:** `ui-coverage-playwright`, PO-сканер для `page.locator(...)` / `getByTestId`.
- **Качество PO:** хрупкие селекторы, дубли (два поля → один узел), мёртвые поля,
  частые GHOST → кандидаты в PO.

---

## Целевая структура модулей

```
ui-coverage-core                 модель, нормализаторы, калькулятор, merge, diff, writers
ui-coverage-selenide             selector-engine.js, слушатели, DOM/PO-сканеры, фасад UiCoverage
ui-coverage-inspector            инспектор, генерация PageObject, CLI
ui-coverage-testng               TestNG-интеграция
ui-coverage-junit5               JUnit 5 extension
ui-coverage-allure               Allure-вложения
ui-coverage-spring-boot-starter  адаптер конфигурации
ui-coverage-maven-plugin         merge / report / diff
ui-coverage-playwright           (шаг 6)
ui-coverage-example              примеры: TestNG+Spring, TestNG без Spring, JUnit 5, инспектор
```
