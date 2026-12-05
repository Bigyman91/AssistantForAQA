# Changelog

Формат — [Keep a Changelog](https://keepachangelog.com/ru/1.1.0/), версии — [SemVer](https://semver.org/lang/ru/).

## [1.0.0] — 2026-12-03

Первый публичный релиз. Библиотека встраивается в существующие Selenide-тесты и строит отчёт
о покрытии UI в JSON и HTML.

### Ядро покрытия
- PageObject-скан на JavaParser (`@Page`, `@UiElement`, `@Fragment`) + DOM-скан браузера —
  два источника знаменателя.
- Сопоставление PageObject ↔ DOM в браузере через общий движок селекторов (`selector-engine.js`):
  любые CSS/XPath, цепочки Selenide, `By`-хелперы, `@FindBy`, `shadowCss`.
- Намерение команды: `VISITED` / `INTERACTED` / `VERIFIED`; статусы `COVERED`,
  `UNCOVERED_DECLARED`, `NEVER_IN_DOM`, `GHOST`, `OBSERVED`.
- Нормализация URL: шаблоны `{id}`, `aliases` у `@Page`, хеш-роутинг (`#/path`), iframe.
- Покрытие состояний элементов (`enabled`, `checked`, `expanded`, `empty`, `invalid`, `hidden`),
  ожидаемые состояния — `@UiElement(states = …)`.
- Отчёты: JSON, самодостаточный HTML со скриншотами и рамками элементов, пороги и
  `no-regression` против базового прогона.

### Интеграции
- `ui-coverage-testng` и `ui-coverage-junit5` — автоподключение через `ServiceLoader`,
  без изменения кода тестов.
- `ui-coverage-spring-boot-starter` — `@ConfigurationProperties` и автоконфигурация;
  без Spring конфигурация читается из `ui-coverage.yml` / `ui-coverage.properties` / `-D`.
- `ui-coverage-allure` — вложение покрытия к каждому тесту и сводка прогона (Allure 2.x).
- Склейка отчётов из параллельных JVM (`forkCount`), CLI `MergeReports`, `DiffReports`,
  `ImpactedTests`.

### Инспектор
- Сбор элементов страницы (включая скрытые модалки, портал-модалки и Shadow DOM) с генерацией
  стабильных селекторов и Selenide PageObject; сравнение со существующими PageObject.
- Запуск из теста (`UiInspector.dump`), пассивно (`ui-coverage.inspector.enabled=true`)
  и из CLI (`ui-coverage-inspector-1.0.0-cli.jar` — собирается модулем, прилагается к GitHub Release).

### Известные ограничения
- Allure 3.x не поддерживается (изменён API жизненного цикла).
- DOM-скан не заходит в shadow roots: незадекларированные элементы там не попадают в `OBSERVED`.
- Накладные расходы ~3 мс на команду Selenide (~22% на синтетической странице, единицы процентов
  на реальном приложении).
- Cross-origin iframe без собственного URL получает ключ `__unknown__::…`.
