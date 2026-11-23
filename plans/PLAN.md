# План развития UiAssistantForAQA

## Текущее состояние

Библиотека покрытия UI автотестами для Selenide (TestNG или JUnit 5, со Spring или без):
- знаменатель = PageObject-скан (JavaParser, `@Page`/`@UiElement`/`@Fragment`) + DOM-скан (`uicov/selector-engine.js`);
- поля PageObject находятся в браузере их собственными локаторами (любые селекторы, цепочки, `By`-хелперы);
- числитель = `CoverageWebDriverListener` + намерение команды Selenide (VISITED / INTERACTED / VERIFIED);
- статусы COVERED / UNCOVERED_DECLARED / NEVER_IN_DOM / GHOST / OBSERVED;
- отчёты JSON + HTML, пороги, нормализация URL.

Использование и конфигурация — в `README.md`.

### Открытые проблемы
- Накладные расходы ~3 мс на команду Selenide (~22% на синтетической локальной странице) — см. 4.1.
- Allure 3.x не поддерживается (изменён API жизненного цикла) — см. 5.4.
- DOM-скан покрытия не заходит в shadow roots; cross-origin фреймы без URL — `__unknown__::…`.

---

## Порядок работ

| Шаг | Что | Срок | Результат |
|---|---|---|---|
| 0 ✅ | Гигиена проекта | 0.5 дня | git + CI |
| 1 ✅ | Общий движок селекторов (`selector-engine.js`) | 2–3 дня | фундамент для шагов 2 и 3 |
| 2 ✅ | Корректное сопоставление PO ↔ DOM | ~1 нед | честный отчёт на любых селекторах |
| 3 ✅ | Инспектор + генерация PageObject | ~1 нед | связка «сгенерировал PO → видишь покрытие» → **v0.2** |
| 4 ✅ | Остаток ядра: производительность, без Spring, JUnit 5, форки | ~1–1.5 нед | применимо на любом проекте → **v0.3** |
| 5 ✅ | Ключевые фичи: визуальный отчёт, тест↔элемент, diff, Allure | 3–4 нед | **v1.0-кандидат** |
| 6 ✅ | Глубокие метрики | 3–5 нед | состояния, аналитика, качество PO (без Playwright) |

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

## Шаг 4. Остаток ядра — ✅ готово (кроме пакетной обработки касаний, см. 4.1)

### 4.2 Независимость от Spring — ✅
- Фасад `UiCoverage` (`ui-coverage-selenide`, пакет `runtime`): собирает компоненты,
  `start / testStarted / testFinished / finish`; один экземпляр на JVM.
- `UiCoverageConfig` + `UiCoverageConfigLoader`: `ui-coverage.yml` → `ui-coverage.properties` →
  `-Dui-coverage.*`; списки через запятую или `[0]`; ключи `pages.<класс>` сохраняют точки.
- Расширения через `ServiceLoader` (`UiCoverageExtension`) — так подключается инспектор.
- Spring-стартер — тонкий адаптер: `UiCoverageProperties.toConfig()` → `UiCoverage.install(...)`,
  компоненты как бины; рефлексивный мост к `ApplicationContext` удалён.
- Режим выбирается сам: со стартером в classpath ждём, пока Spring установит экземпляр;
  без него — создаём из конфига на первом тесте.

### 4.3 JUnit 5 и разделение модулей — ✅
- `ui-coverage-testng`: слушатель вынесен из selenide; регистрация через
  `META-INF/services/org.testng.ITestNGListener` (старые файлы `ISuiteListener`/`ITestListener`
  TestNG не подхватывал — работало только за счёт явного `<listener>` в testng.xml).
- `ui-coverage-junit5`: extension, отчёт в конце всего прогона (`CloseableResource` в root store);
  автодетект через `junit-platform.properties` или `@ExtendWith`.
- **Ломающее изменение:** стартер больше не тянет TestNG — модуль раннера добавляется явно (README).
- Примеры: `ui-coverage-example` (TestNG + Spring), `ui-coverage-example-plain` (TestNG, yml),
  `ui-coverage-example-junit5` (JUnit 5, properties); общие страницы — `ui-coverage-test-fixtures`.

### 4.4 Параллельные форки — ✅
- `InventorySnapshot` / `Snapshots` (core): снапшот на JVM, атомарная запись, чтение по run id,
  склейка (origins ∪, касания суммируются, глубина max), межпроцессная файловая блокировка.
- С `ui-coverage.run-id`: каждый форк пишет `raw/<pid>-<uuid>.json` и строит отчёт из всех
  снапшотов прогона под блокировкой. Без run id — поведение прежнее (не смешиваем со старыми сборками).
- Пороги в форках только логируются (ранний форк видит часть данных); `MergeReports` (CLI в core)
  склеивает и применяет пороги — коды выхода 0/1/2.
- `ui-coverage-example-plain`: 2 форка + отдельный запуск surefire как шаг склейки.

### 4.1 Производительность — ✅ частично
- Замер `OverheadBenchmark` (ручной, `ui-coverage-example-plain`): **28% → ~22%** на синтетической
  локальной странице; абсолютно **~3 мс на команду Selenide** (одно обращение к браузеру).
  Цель «≤ 10–15%» на этой странице не достигнута; на реальном приложении это единицы процентов.
- Сделано: URL из того же JS-вызова (`resolve` возвращает `location.href`, без `getCurrentUrl()`
  на касание; смена маршрута SPA видна из ответа), установка движка + вызов за одно обращение,
  облегчённое описание на горячем пути.
- `scan-on: EVERY_ACTION` подключён: флаг изменений DOM (`MutationObserver`) + `scanIfChanged`
  после взаимодействий — модалки/ленивый контент попадают в инвентарь без касания.
- **Не делается (решение от 2026-11-21: оставить как есть):** пакетная отложенная обработка касаний (одно
  обращение на несколько команд) — заметный выигрыш, но устаревший элемент в пакете валит весь
  вызов и теряет касания.
- **Не делалось сознательно:** кеш `id элемента → ключи` — в SPA кешированный элемент
  (например, шапка) засчитывался бы странице до смены маршрута.
- Контроль накладных расходов в CI — не делался: тайминги на общих раннерах шумные.

### 4.5 Долги MVP — ✅
- `warn-on-unannotated` подключён; классы с полями Selenide без маппинга (и не базовые для
  размеченных) → раздел «Unmapped PageObjects» в JSON/HTML, переживает склейку форков.
- Базовые классы из jar: поля через рефлексию — `@FindBy` (включая `how/using`) → локатор,
  `$(...)` → `dynamic`.
- **Найден и исправлен баг:** исходник родителя в пакете дочернего класса не находился без
  `base-packages` — его поля терялись.
- Уже открытый драйвер при старте — предупреждение в лог (переобернуть существующий драйвер нельзя).
- Взвешенный процент взаимодействий/проверок рядом со средним по страницам; из HTML убрано
  захардкоженное «threshold 60%».

### 4.6 CLI инспектора и `shadowCss` — ✅
- `InspectorCli` + `ui-coverage-inspector-<version>-cli.jar` (shade): `--url`, шаги `--do`
  (`click/type/open/wait/capture`), `--out/--package/--name/--headed`; коды 0/1/2.
  Попутно: CLI не ловил `ElementNotFound` Selenide (это `AssertionError`) — исправлено.
- `shadowCss(target, hosts...)` / `shadowDeepCss(target)`: новые шаги `PoLocator`, парсер, движок —
  сгенерированные инспектором `shadowCss`-поля теперь сопоставляются в покрытии.

### Прочее
- Версии Jackson унифицированы через BOM Spring Boot (были 2.17.2 + 2.19.0 вперемешку).
- Тестов: 168 (было 137 после шага 3).

### Осталось открытым
- DOM-скан покрытия не заходит в shadow roots (незадекларированные элементы там не видны как OBSERVED).
- iframe (шаг 5.5).

---

## Шаг 5. Ключевые фичи — ✅ готово

### 5.2 Связь элемент ↔ тест — ✅ (`4991d7d`)
- `CoverageEntry`: `tests` (testId → INTERACTED/VERIFIED), `declaredAt` (`файл:строка` поля PO),
  `suggestedCss/Xpath` для призраков (один запрос к браузеру на новый призрак).
- Отчёт: у элемента — тесты и источник; у страницы — открывавшие её тесты; раздел `tests`
  (страницы, тронутые элементы, призраки по каждому тесту). Всё переживает склейку форков.
- `element-test-map.json` + CLI `ImpactedTests` (список или `-Dtest=` для surefire) по изменённым файлам PO.
- Попутно: тест, открывший страницу без касаний, ронял построение отчёта; `finish()` больше не может
  уронить прогон из-за ошибки отчёта (падение — только по порогам).

### 5.1 Визуальный отчёт — ✅ (`dbdd65c`)
- При первом открытии страницы: скриншот всей страницы (Chrome/CDP, иначе видимая область), рамки
  элементов из того же скана; JPEG в `screenshots/`, лимит высоты и качество настраиваются.
- `report.html` переписан: самодостаточный (данные и картинки внутри), рамки по статусу
  (проверен / только взаимодействие / не покрыт / призрак), подсказка (локатор, `файл:строка`, тесты),
  фильтры по статусу и по тесту, таблица элементов, вкладка «Тесты», ссылки `#page=…`.
- `$$` — «тронуто N из M».
- Ограничения: у коллекции рамка у первого элемента; элементы, появившиеся после первого скана, без рамок.

### 5.3 Сравнение прогонов и CI — ✅ (`df7ac94`)
- `ReportDiff` / CLI `DiffReports`: потерянное и новое покрытие, новые непокрытые поля, новые призраки,
  удалённые поля, дельты процентов; форматы markdown (MR/PR), text, GitLab Code Quality (с `файл:строка`);
  `--fail-on-regression`.
- `thresholds.no-regression` + `thresholds.baseline` (в форках — через `MergeReports`).
- Готовый job в CI не добавлялся (получение базового отчёта зависит от CI-системы) — примеры в README.

### 5.4 Allure — ✅ (`a3b7b10`)
- `ui-coverage-allure` (Allure Java 2.x, scope provided): вложение «UI coverage» к каждому тесту
  (`TestLifecycleListener`), результат «UI coverage report» со сводкой и `report.html` в конце прогона
  (failed при невыполненных порогах, общий history id для форков).
- **Allure 3.x не поддерживается:** изменён API жизненного цикла (нет `scheduleTestCase`,
  статического `addAttachment`, введён `AllureExternalKey`). Модуль это распознаёт и отключается с
  предупреждением — проверено с `allure-testng` 3.1.1.
- Плагин-вкладка Allure не делался.

### 5.5 iframe — ✅
- `switchTo().frame / parentFrame / defaultContent` отслеживаются (`afterAnyTargetLocatorCall`).
- Фрейм со своим URL — своя страница; без своего URL (srcdoc/about:blank) — `родитель::селектор`.
- Скриншот и рамки — только с основной страницы.
- Попутно найдено и исправлено до коммита: срезание `#фрагмента` склеивало разные srcdoc-фреймы.

### Открыто после шага 5
- Allure 3.x — второй адаптер.
- Рамки для всех элементов коллекции и для элементов, появившихся после первого скана (модалки).
- Cross-origin фреймы без своего URL → `__unknown__::…`.

---

## Шаг 6. Глубокие метрики — ✅ готово (Playwright исключён решением пользователя)

### 6.1 Покрытие состояний — ✅ (`f46d5f7`)
- При каждом касании движок фиксирует состояние: `enabled/disabled`, `readonly`, `checked/unchecked`,
  `expanded/collapsed`, `empty/filled`, `invalid`, `hidden` (для клика — до клика).
- `@UiElement(states = {...})` — ожидаемые состояния (из исходников и через рефлексию); в отчёте —
  увиденные с уровнем, непроверенные (`expanded ✗`), сводка «Состояния N из M». Переживает форки.
- Попутно: **покрытие страниц считало страницы вне `known-pages`** («600%, 6 из 1») — исправлено,
  калькулятор получает список известных страниц (и через снапшоты), конструктор по числу ограничен 100%.

### 6.4 Качество PageObject — ✅ (`b1fa335`)
- Хрупкие локаторы (позиция, индекс, абсолютный/позиционный XPath, длинная цепочка CSS, сгенерированные
  id/классы), дубли (несколько одиночных полей → один узел, видит движок при скане), мёртвые поля
  (страница открывалась — элемент нет), кандидаты в PO (частые призраки с готовым селектором).
- `report.json → quality`, вкладка «Качество PO» (`#quality`).
- Призраки, впервые встреченные при касании, получают читаемое имя (текст/aria-label/placeholder).

### 6.2 Вес по реальному использованию — ✅
- CSV Яндекс.Метрики / GA4 / Matomo / простой — распознавание колонок по названиям, разделителя,
  BOM, «1 234», комментариев и итоговых строк; `ui-coverage.analytics.files`.
- Риск страницы = доля просмотров × (1 − покрытие); страницы с трафиком без тестов — весь риск;
  риск элемента = доля кликов, если не покрыт; «покрытие с учётом трафика».
- `report.json → usage`, карточка и вкладка «Риски» (`#risks`); работает и при склейке форков
  (`MergeReports` применяет аналитику по настройкам из снапшота).
- Не делалось: прямой импорт через API Метрики/GA4 (только выгрузки CSV).

### Не делалось
- Playwright Java — исключён решением пользователя.
- Адаптер Allure 3.x — исключён решением пользователя.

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
