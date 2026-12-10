# Скрипты проверок

Запускать из корня репозитория:

```bash
bash scripts/check-architecture.sh
bash scripts/check-web-public.sh
bash scripts/check-session-repository.sh
bash scripts/check-session-activity.sh
```

Часть проверок использует существующие серверные зависимости Android SDK/JDK и тестового окружения. Сборочные скрипты компонентов находятся рядом с соответствующими исходниками в [source/](../source/README.md). Старый скрипт сборки Android 501 не используется для новых версий и сохранён в [архиве](../docs/history/README.md).

## Турнирный регрессионный набор 533

`python3 scripts/check-tournament.py` запускает C++/runtime-проверки лампы, сохранения, страницы пульта, радио и подписанные OTA/миграции. Требования: Python 3, g++ с C++17, OpenSSL development headers, Python cryptography, Node.js20+ и npm. До проверки выполнить `npm ci --ignore-scripts --prefix source/arena02/firmware/BrainRing` и `python3 -m pip install -r source/arena02/firmware/BrainRing/tools/requirements-web.txt`. Закреплённые версии minifier и Zopfli нужны для проверки точных встроенных страниц. Используйте тот же Python или его virtualenv, которым запускаете проверки. Можно выбрать `--group host|web|radio|native`, `--jobs 4`, `--output PATH`. Каждый тест сохраняет журнал и итоговый `results.json`; любой отказ завершает проверку ненулевым кодом.

Настоящие браузерные сценарии запускаются отдельно: `--group browser`. Нужны собранные из текущего кода `BR_LAMP_SIM` (с OpenSSL `-lcrypto`) и `BR_LOCAL_HELPER`, Playwright и совместимый исполняемый Chromium (`BR_CHROMIUM`). Двенадцать сценариев включают полный fixed турнир с двумя ведущими, экраном зала, помощником ПК, настоящий generic editor→controller→history, регрессии533 и переходы «поле → вопрос → ответ → то же поле». Страницы экспортируются тем же minifier, что firmware и Android. Базовые команды приведены в [TOURNAMENT-CHECKS.md](../docs/development/TOURNAMENT-CHECKS.md), результаты базового выпуска — [533-BUILD.md](../docs/tournament/533-BUILD.md).

Android: `source/arena02/android/build-arena-apk.sh`, затем `run-jvm-model-tests.sh` с `BR_TEST_DEPS` и `BR_R_JAVA_DIR`; полный список UI — `run-ui-checks.py --list`, запуск всех классов — `--all`. Подмножества SDK задаются `--sdks`, отдельные каталоги сборки — `BR_UI_BUILD_DIR`. Robolectric 4.16.1 покрывает SDK23/26/32/35/36; SDK37 требует отдельного набора 4.18.1, который уже не поддерживает SDK23. Runtime/dependencies должны соответствовать выбранному набору; неподдерживаемая версия не считается успешной проверкой. Сборка требует установленного Android SDK. Для выпуска используется существующий утверждённый ключ; новый ключ не создаётся автоматически для обхода несовместимости подписи.

CI запускает переносимый набор на main. Он не прошивает устройства и не разрешает production OTA. Перед турниром выполните [аппаратную приёмку](../docs/tournament/533-TOURNAMENT.md).
