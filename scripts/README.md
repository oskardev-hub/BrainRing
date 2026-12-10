# Скрипты проверок

Запускать из корня репозитория:

```bash
bash scripts/check-architecture.sh
bash scripts/check-web-public.sh
bash scripts/check-session-repository.sh
bash scripts/check-session-activity.sh
```

Часть проверок использует существующие серверные зависимости Android SDK/JDK и тестового окружения. Сборочные скрипты компонентов находятся рядом с соответствующими исходниками в [source/](../source/README.md). Старый скрипт сборки Android 501 не используется для новых версий и сохранён в [архиве](../docs/history/README.md).

## Турнирный регрессионный набор 531

`python3 scripts/check-tournament.py` запускает C++/runtime-проверки лампы, сохранения, страницы пульта, радио и подписанные OTA/миграции. Требования: Python 3, g++ с C++17, OpenSSL development headers, Python cryptography, Node.js. Можно выбрать `--group host|web|radio|native`, `--jobs 4`, `--output PATH`. Каждый тест сохраняет журнал и итоговый `results.json`; любой отказ завершает проверку ненулевым кодом.

Настоящие браузерные сценарии запускаются отдельно: `--group browser`. Нужны собранный `BR_LAMP_SIM`, Playwright и совместимый исполняемый Chromium; точные команды и границы проверки приведены в [TOURNAMENT-CHECKS.md](../docs/development/TOURNAMENT-CHECKS.md).

Android: `source/arena02/android/build-arena-apk.sh`, затем `run-jvm-model-tests.sh` с `BR_TEST_DEPS` и `BR_R_JAVA_DIR`; дополнительные UI-проверки — `run-ui-checks.py`. Сборка требует установленного Android SDK. Для выпуска используется существующий утверждённый ключ; новый ключ не создаётся автоматически для обхода несовместимости подписи.

CI запускает переносимый набор на main. Он не прошивает устройства и не разрешает production OTA. Перед турниром выполните [аппаратную приёмку](../docs/tournament/531-TOURNAMENT.md).
