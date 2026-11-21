# План развития UiAssistantForAQA

## Текущее состояние

Библиотека покрытия UI автотестами для Selenide + TestNG (Spring Boot starter):
- знаменатель = PageObject-скан (JavaParser, `@Page`/`@UiElement`/`@Fragment`) + DOM-скан (`uicov/selector-engine.js`);
- поля PageObject находятся в браузере их собственными локаторами (любые селекторы, цепочки, `By`-хелперы);
- числитель = `CoverageWebDriverListener` + намерение команды Selenide (VISITED / INTERACTED / VERIFIED);
- статусы COVERED / UNCOVERED_DECLARED / NEVER_IN_DOM / GHOST / OBSERVED;
- отчёты JSON + HTML, пороги, нормализация URL.

Использование и конфигурация — в `README.md`.

### Открытые проблемы
- Без Spring-контекста нет ни слушателя, ни отчёта (шаг 4.2).
- Нет JUnit 5, нет склейки параллельных форков (шаги 4.3, 4.4).
- Элементы, появившиеся после навигации (модалки, SPA), не попадают в DOM-скан покрытия, пока их не тронули (шаг 4.1;
  у инспектора уже есть `MutationObserver` — можно переиспользовать).

---

## Порядок работ

| Шаг | Что | Срок | Результат |
|---|---|---|---|
| 0 ✅ | Гигиена проекта | 0.5 дня | git + CI |
| 1 ✅ | Общий движок селекторов (`selector-engine.js`) | 2–3 дня | фундамент для шагов 2 и 3 |
| 2 ✅ | Корректное сопоставление PO ↔ DOM | ~1 нед | честный отчёт на любых селекторах |
| 3 ✅ | Инспектор + генерация PageObject | ~1 нед | связка «сгенерировал PO → видишь покрытие» → **v0.2** |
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

## Шаг 2. Корректное сопоставление PO ↔ DOM — ✅ готово

### 2.1 Локаторы PageObject и реестр
- `PoLocator` (core): цепочка шагов CSS / XPATH / INDEX с семантикой Selenide
  (`$` — первый матч, `$$` — все, `.get(n)/.first()/.last()` — индекс).
- `SelenideLocatorParser`: `$`, `$$`, `$x`, `$$x`, `element(s)`, `Selenide.$`, цепочки `.$/.$$/.find/.findAll/.$x/.$$x`,
  `.first/.last/.get(n)`, `.as()`; `byText`, `withText`, `byTagAndText`, `withTagAndText`, `byAttribute`, `byId`,
  `byName`, `byClassName`, `byCssSelector`, `byXpath`, `byTitle`, `byValue`, `byTagName`, `byLinkText`,
  `byPartialLinkText`, `By.*`; `@FindBy` (css, id, xpath, name, className, tagName, linkText, partialLinkText).
  Константы, конкатенация, `parent()/closest()` → `dynamic`.
- `PageObjectRegistry`: `PageKey → List<PageObjectElement>`; для живой страницы — её поля + все `@Fragment`.
- **Отклонение от плана:** ключ инвентаря остался `(PageKey, Selector)` (селектор = литерал локатора,
  для цепочки — `a >> b`), а не `declaredIn`. Корректность обеспечивает сопоставление в браузере,
  а модель отчёта и тесты ядра не пришлось ломать.

### 2.2 Сопоставление в браузере
- `selector-engine.js`: `locate(steps)`, `matchLocators`, `resolve(el, locators)`.
- DOM-скан: отрисованное поле PO → `DOM_SCAN` на его собственной записи; интерактивные элементы,
  покрытые хоть одним локатором PO, не создают отдельных DOM-записей.
- Касание: элемент засчитывается **всем** полям, которые на него указывают (`$$(".buy")` и
  `$$(".buy").get(1)`); если ни одному — ключ по атрибутам → GHOST.
- `<option>` без собственного локатора засчитывается своему `<select>`.

### 2.3 Намерение команды Selenide
- `SelenideCoverageListener` (per-thread `SelenideLogger`) + `SelenideCommandContext`: стек команд,
  классификация `click/setValue/selectOption/press*/hover/...` → INTERACTED,
  `should*/getText/val()/is*/exists/...` → VERIFIED, `scrollTo/highlight/...` → не считается,
  пользовательские шаги прозрачны.
- **Найден и исправлен баг MVP:** любой клик через Selenide записывался как VERIFIED
  (Selenide вызывает `isDisplayed()` перед кликом).
- Дедупликация: элемент считается один раз за команду (поллинг `should*`).
- Команды, которые Selenide выполняет через JS мимо слушателя (`selectOption`, `getText` у `<select>`):
  засчитывается последний найденный в команде элемент (`afterFindElement`).
- Вне команд Selenide (чистый Selenium) — классификация по методу WebDriver;
  `getDomAttribute/getDomProperty` ловятся через `beforeAnyWebElementCall`.

### 2.4 Статусы
- `Origin.INTERACTION`: касание больше не выдаёт себя за DOM-скан.
- Новый статус `OBSERVED` (только DOM, не задекларирован, не тронут) — раньше такие элементы
  ошибочно получали `COVERED`.
- В отчёте: `locator` (как написано в PO) и `collection`.

### Тесты
- `SelenideLocatorParserTest` (32), `SelenideCommandContextTest` (19), `SelectorEngineTest` (25, из них 4 на локаторы).
- `CatalogCoverageTest` (example): класс, `[name]`, `[data-qa]`, `tag#id`, цепочка, `$$`, `.get(1)`, `$x`,
  `byText`, `selectOption`, never-rendered → все статусы верны, ровно 1 GHOST (реально неучтённая кнопка).
- `DemoCoverageTest`: клик = INTERACTED, чтение = VERIFIED, 6/10 тронуто.

### Осталось (перенесено)
- `$$` — «тронуто N из M» → шаг 5.1 (визуальный отчёт).
- `@Fragment` покрыт кодом (`forPage` + `GLOBAL`), но без интеграционного теста → шаг 3 (инспектор генерирует фрагменты).

---

## Шаг 3. Инспектор + генерация PageObject — ✅ готово (кроме CLI)

Модуль `ui-coverage-inspector` (зависит от `ui-coverage-selenide`), пакет `ru.negorkin.uicoverage.inspector`.

### 3.1 Сбор элементов
- `UiInspector.capture(driver)` — полный скан (`ScanOptions.inspector()`): видимые и скрытые в DOM
  элементы (закрытые модалки), открытый Shadow DOM, список модалок с заголовками.
- `UiInspector.drain(driver)` — элементы, появившиеся между действиями: `selector-engine.js`
  `observe()/drainObserved()` (`MutationObserver`) описывает узел и строит селекторы **в момент
  появления** → портал-модалка, открытая и закрытая тестом, всё равно попадает в результат.
  При смене URL `drain` делает полный `capture`.
- Группировка: страница → контейнер (страница / навигация / форма / модалка «Заголовок»).
- Коллекции: элементы, различимые только индексом (`(//button[…])[n]`), → одно `ElementsCollection`.
- *(Не делалось, опционально)* активный краулер по `aria-haspopup` / `data-bs-toggle`.

### 3.2 Вывод (`InspectionWriter`)
- `elements.json`, `elements.md` (таблицы по контейнерам, стабильность, «в PageObject»).
- `PageObjectGenerator`: `@Page`-класс + `@Fragment` на каждую модалку; `@UiElement(name)`;
  CSS по умолчанию, XPath — когда CSS лишь структурный (class/type/tag), а текст/label
  однозначны; `$(shadowCss(...))` для Shadow DOM; `// TODO: fragile locator` для хрупких.
- `Names`: транслитерация, camelCase, суффиксы `Button/Link/Input/Checkbox/Radio/Select/
  Textarea/Tab/MenuItem/Switch/Element`, дедупликация; у `<select>` имя не из текста опций.

### 3.3 Сравнение с существующими PageObject
- Локаторы из `PageObjectRegistry` сверяются в браузере при скане и при появлении узла.
- `PageInspection.undeclaredElements()` — кандидаты на добавление;
  `missingFields()` — поля PO страницы, ни разу не найденные. Раздел в `elements.md`.

### 3.4 Запуск
- Из теста: `UiInspector.dump("orders")` → `target/ui-inspector/orders/`.
- Пассивно: `ui-coverage.inspector.enabled=true` → `UiInspectorAutoConfiguration`
  (`UiInspector`, `InspectorWebDriverListener`, `InspectorRunListener`).
- Расширяемость selenide-модуля: TestNG-слушатель регистрирует **все** бины `WebDriverListener`
  и вызывает бины `RunFinishedListener` в конце прогона — инспектор подключается без зависимости
  selenide → inspector.
- **CLI не сделан** (`java -jar … --url`) → перенесён в шаг 4.

### Тесты
- `NamesTest` (6), `PageObjectGeneratorTest` (7) — без браузера.
- `UiInspectorAutoConfigurationTest` (2) — бины только при `inspector.enabled=true`.
  Попутно: в стартере не запускались TestNG-тесты (surefire выбирал JUnit Platform) — исправлено.
- `InspectorTest` (example, `orders.html`: навигация, форма с label и сгенерированным id,
  таблица одинаковых строк, скрытая модалка, портал-модалка, Shadow DOM):
  пассивный сбор → генерация → **компиляция javac** → каждый локатор находит элемент →
  скан покрытия на сгенерированных PO: **0 непокрытых интерактивных элементов, 0 GHOST**,
  `@Fragment` попадает на `__global__` и виден DOM-сканом; сравнение с `CatalogPage`;
  `UiInspector.dump(...)`.
- **Найден и исправлен баг покрытия (нестабильный `DemoCoverageTest`):** при перезагрузке страницы
  посреди команды (submit формы) элемент устаревал, и `resolveElements` записывал фантомное касание
  `CSS:unknown`. Теперь неразрешимый элемент не записывается (Selenide повторит команду).
  Регрессия: `DomInventoryScannerTest.staleElementAfterReloadResolvesToNothing`.
- Отличие от критерия плана: проверка на отдельной `orders.html`, а не на `demo.html`
  (на `demo.html` завязаны ожидания `DemoCoverageTest`).

### Известные ограничения
- Коллекция по индексному XPath может захватить одноимённый элемент вне группы
  (например, кнопку «Удалить» в модалке) — генератор работает офлайн и не перепроверяет базу.
- Поля с `shadowCss` компилируются, но парсер локаторов покрытия их пока не понимает (`dynamic`).
- Элемент может задвоиться, если между захватами у него сменился лучший XPath
  (уникальность изменилась из-за появившихся элементов).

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

### 4.6 CLI инспектора (из шага 3)
- `java -jar ui-coverage-inspector.jar --url https://… --out ./generated`: открыть страницу,
  опционально логин-скрипт, `capture` + запись. Сейчас есть только `UiInspector.dump(...)` из теста.
- `shadowCss(...)` в парсере локаторов покрытия.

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
