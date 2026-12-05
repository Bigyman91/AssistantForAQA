# Выпуск версии

Публикация идёт в [Maven Central](https://central.sonatype.com) через Central Portal.
Артефакты: `io.github.bigyman91:ui-coverage-*`. Примеры и фикстуры не публикуются.

## Что нужно один раз

1. **Подтвердить namespace** `io.github.bigyman91` в Central Portal: он привязан к GitHub-аккаунту
   `Bigyman91`, подтверждение — через вход в Central Portal под этим аккаунтом.
2. **GPG-ключ** с опубликованным на keyservers открытым ключом:
   ```
   gpg --gen-key                      # RSA 4096, без истечения или с большим сроком
   gpg --keyserver keyserver.ubuntu.com --send-keys <KEY_ID>
   ```
3. **Токен Central Portal** (`https://central.sonatype.com/usertoken`) — пара username/password
   для servers с id `central` в `~/.m2/settings.xml`:
   ```xml
   <server>
     <id>central</id>
     <username>token-user</username>
     <password>token-password</password>
   </server>
   ```
4. **Secrets в GitHub** — `CENTRAL_USERNAME`, `CENTRAL_PASSWORD`, `GPG_PRIVATE_KEY`, `GPG_PASSPHRASE`.

## Порядок

1. Обновить версию во всех `pom.xml` (родитель и модули) и в `README.md`:
   ```
   ./mvnw versions:set -DnewVersion=X.Y.Z -DgenerateBackupPoms=false
   ```
2. Дописать раздел в `CHANGELOG.md`.
3. Прогнать полную сборку: `./mvnw verify` (нужен Chrome; GPG не требуется).
4. Закоммитить и поставить тег, совпадающий с версией:
   ```
   git commit -am "Release X.Y.Z"
   git tag vX.Y.Z
   git push origin main --tags
   ```
5. Workflow `Release` проверит, что тег совпадает с `project.version`, соберёт, подпишет
   и загрузит бандл в Central Portal.
6. В Central Portal нажать **Publish** у загруженного deployment — только после этого артефакты
   появляются в Maven Central (индексация занимает до нескольких часов).

## Локальная публикация вручную

```
./mvnw -P release deploy -Dgpg.passphrase=...
```

`autoPublish=false`: команда только загружает бандл, публикация подтверждается в UI.

## Что не публикуется

- `ui-coverage-example*` и `ui-coverage-test-fixtures` — `<skipPublishing>true</skipPublishing>`
  в их pom (иначе в Центр ушли бы четыре пустых jar).
- `ui-coverage-inspector-<version>-cli.jar` — shade собирает его в `target/`, но не прикрепляет
  к проекту (`outputFile` вместо `shadedArtifactAttached`). Это ~37 МБ, 95% веса бандла;
  кладите файл вложениями к GitHub Release после сборки.

## Проверка после публикации

```
curl -sI https://repo1.maven.org/maven2/io/github/bigyman91/ui-coverage-testng/X.Y.Z/ui-coverage-testng-X.Y.Z.pom
```
