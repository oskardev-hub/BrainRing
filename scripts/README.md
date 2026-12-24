# Проверки и сборка

Всё работает с действующим деревом исходников, которое названо в одном файле: [`source/CURRENT`](../source/CURRENT) (сейчас `source/588-2160063/arena02`). Чтобы перенести дерево, достаточно поменять эту строку.

## Один раз: инструменты

```bash
bash scripts/setup.sh        # закреплённые minifier/zopfli (npm) и Python-пакеты
```

Нужны Python 3.10+, Node.js 20+, npm, g++ с C++17 и `libssl-dev`.

## Проверки

```bash
python3 scripts/check.py                 # лампа, веб, радио, общие (OTA, сохранения, мост)
python3 scripts/check.py browser         # симулятор лампы + Chromium (нужен Playwright)
python3 scripts/check.py android         # JVM-тесты Android (после сборки APK)
python3 scripts/check.py all --list      # список всех проверок
python3 scripts/check.py --shard 1/2     # первая половина; вторую запускайте рядом с другими --port-base и --output
```

| Группа | Что проверяет |
| --- | --- |
| `lamp` | Нативные C++ и Python тесты прошивки лампы (`firmware/BrainRing/tests`) |
| `web` | Встроенные страницы пульта и экрана зала: генерация детерминирована, юнит-тесты Node |
| `radio` | Кнопки и радио: `firmware/WirelessCommon/tests/run_all.py` |
| `shared` | Подписанные обновления, миграции сохранений, мост радио для Android (`tests/`) |
| `browser` | Сценарии в Chromium против симулятора лампы. Перед запуском: `npm ci --prefix scripts/browser && npx --prefix scripts/browser playwright install chromium`, `NODE_PATH=scripts/browser/node_modules` |
| `android` | JVM-модели Bluetooth, протокола и хранения (`android/run-jvm-model-tests.sh`) |

Журналы каждой проверки и `results.json` пишутся в `reports/checks/`. При двух одновременных браузерных прогонах задайте второму другой диапазон: `python3 scripts/check.py browser --port-base 20400 --output reports/browser-second`.

Для диагностики GATT после сборки APK можно запустить только тесты настоящего транспорта с подменой Bluetooth Android:
```bash
export BR_COMPILE_API=/путь/к/android.jar BR_TEST_DEPS=/путь/к/test-deps
python3 "$(cat source/CURRENT)/android/run-focused-ble-check.py"
```
В папке зависимостей нужны `android-all-15-robolectric-12650502.jar` и `json.jar`. Проверки не используют физическое радио.

**Известные отказы** записаны в [`known-failing.txt`](known-failing.txt) (и для Android в `android/test/KNOWN-FAILING.txt`) с владельцем и причиной. Они всё равно запускаются: падение не ломает CI, а если такая проверка начала проходить, CI падает, чтобы строку убрали. Новую поломку туда не прячут.

## Сборка всего, что ставится на устройства

```bash
BR_THROWAWAY_KEY=1 bash scripts/build-all.sh     # или BR_SIGNING_KEYSTORE=... для своего ключа
```

Результат в `dist/`: образ лампы, образ кнопки (оба APP, прошивать по USB с адреса 0x10000), APK, `SHA256SUMS.txt`, `BUILD-INFO.txt`. Нужны PlatformIO, JDK 17+ и Android SDK (platform android-37). Части можно выбрать: `BR_BUILD="web lamp buttons android"`. Для повторной сборки указывайте новый путь, например `BR_DIST=dist-next`. Скрипт не дописывает в существующую папку, чтобы старые APK и BIN не попали в новые контрольные суммы.

- Боевой ключ подписи в репозитории не хранится и не создаётся. APK с тестовым ключом помечен `LOCAL_KEY`: ставится только на телефон без официального приложения и не обновляет его.
- Рядом лежит `*_UNSIGNED_*.apk` — те же байты до подписи. Владелец подписывает его официальным ключом на своём сервере: `bash tools/release/sign-apk.sh <файл>` (решение владельца 15.12: ключ не покидает сервер). Скрипт проверяет пакет, официальный сертификат и что versionCode больше последнего выпущенного.
- Образы прошивок из этой сборки — для разработки и USB. Через OTA их не рассылают (см. `AGENTS.md`).

`scripts/prepare-588.sh BrainRing.apk` — отдельная сверка: доказывает, что дерево 588 воспроизводит встроенные страницы опубликованного APK 588 байт в байт.

## CI

[`.github/workflows/ci.yml`](../.github/workflows/ci.yml) на каждый PR и на `main`:

1. проверки `lamp web radio shared`;
2. браузерные сценарии;
3. сборка APK с одноразовым ключом, JVM- и Robolectric-тесты Android;
4. сборка лампы и кнопок PlatformIO;
5. общий архив `BrainRing-build-<commit>` со всеми файлами и контрольными суммами (вкладка Actions → запуск → Artifacts).

Зелёный CI означает «собирается и проходит тесты на компьютере». Это не испытание на настоящих лампе, кнопках и телефоне.
