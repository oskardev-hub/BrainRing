# Подпись выпуска 629: запрос для сеанса с доступом к серверу владельца

Владелец 24.12.2026 в 17:02 UTC ответил «Да, публикуй» на вопрос, выкладывать ли в Latest сразу, без проверки на лампе. Вопрос прямо называл подпись приложения 629 и прошивки 2160072 и пометку «на железе не проверено».

Нужны две подписи. Публиковать ничего не нужно, ни на GitHub, ни в каталоге `brainring-ota` на сервере.

## Вход

Закрытый черновик `build-629-fb3e3157` в `oskardev-hub/BrainRing` (id 496404017), коммит `fb3e31573eaa7a4e8611634aabf2373fb5fabc93`, ветка `main`, прогон Actions 51631092564. Скачать на сервер напрямую и сверить SHA-256:

```text
5dd541bdcd859c0cd7acdc8e803a6231d0b4c499d5f4fc6e985334147fe142d1  BrainRing_Android_0.7.29_629_UNSIGNED_fb3e31573e.apk
0032dee1532908eec937c5128384f25bb90302c9b433c150c17f789e2520c573  BrainRing_lamp_fb3e31573e_USB_ONLY_APP_0x10000.bin
9b88bb3acfeecbb9c5029935da458b7abfeb76809d857f66ad687adfbfd19f4c  BrainRing_button_fb3e31573e_USB_ONLY_APP_0x10000.bin
```

Не совпало хотя бы одно: остановиться и сообщить.

## 1. Приложение

`tools/release/sign-apk.sh <…_UNSIGNED_…apk>` с `BR_LAST_PUBLISHED_CODE=628`. Как для 628: ключ не покидает сервер. Сертификат SHA-256 `85b8d0700bac8d823403d4060d61a70f754279c4e423d0db92af60f988d498df`, пакет `com.quizbuzzer.kolyademo.brainring`, versionCode 629. Результат назвать `BrainRing-629.apk`. Содержимое, кроме подписи, должно совпасть с входом.

## 2. Прошивка 2160072

- Исходники: `git archive` коммита `fb3e315`, каталог `source/588-2160063/arena02/firmware`. `tools/release_gate.py inspect` должен дать `source_sha256` = `ee898a364e040052bed0213f28f29c80c1f9c864cf9cfe8c140adc7e5259a789`.
- Убедиться, что номер 2160072 на сервере ещё не подписан с другими байтами. Если подписан, остановиться.
- Прочитать действующее правило тестовых пакетов на сервере (`policy.py status`). В копии из репозитория срок кончился 11.12.2026, но 2160070 вышел тестовым 19.12. Если правило сейчас не разрешает тестовый пакет, остановиться и сообщить. Правило, срок и проверку не менять.
- Подписать тем же способом, что 2160070: тестовый пакет с согласия владельца. Запись честная: `decision` = `owner-authorized-test`, `owner_authorized_publication` = true, `hardware_tested` = **false**. Ни одной проверки на устройстве не было, `release_gate.py approve --confirm-real-device-tests` не использовать.
- Проверки для записи: на компьютере 121 из 121, 18 сценариев подписанного OTA, сборка ESP32, Chromium и тесты Android прошли. Прогоны 51629465435 и 51631092564.
- Собрать пакет: `tools/release_gate.py bundle --approval <manifest> --public-key server/brainring-ota/approval-public.pem --lamp <APP лампы> --button <APP кнопки> --output BrainRing-suite.brota`. Команда сама сверит подпись и образы. Ожидаемый размер: 266 + 1676480 + 790848 = 2467594 байта.
- `publish_candidate.py` целиком не запускать: он не только подписывает, но и публикует в каталог сервера.

## Что вернуть

Ветка от коммита `fb3e315`, например `claude/release-629-signed`, где добавлены ровно два файла (`git add -f`, расширения в `.gitignore`):

```text
release-upload/BrainRing-629.apk
release-upload/BrainRing-suite.brota
```

И сообщение: имя ветки, SHA-256 обоих файлов, что сказало правило сервера. Ключи, пароли и журналы сервера в ветку не класть. Не запускать «Update release files» и не менять Latest: это сделает сеанс, который готовит выпуск.
