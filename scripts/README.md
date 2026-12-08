# Скрипты проверок

Запускать из корня репозитория:

```bash
bash scripts/check-architecture.sh
bash scripts/check-web-public.sh
bash scripts/check-session-repository.sh
bash scripts/check-session-activity.sh
```

Часть проверок использует существующие серверные зависимости Android SDK/JDK и тестового окружения. Сборочные скрипты компонентов находятся рядом с соответствующими исходниками в [source/](../source/README.md). Старый скрипт сборки Android 501 не используется для новых версий и сохранён в [архиве](../docs/history/README.md).
