<div align="center">

# BrainRing Arena

**Командные игры · Викторины · Беспроводные кнопки**

Игровая система на ESP32-S3 с Android-приложением, веб-пультом и зрительным экраном.

**0.4.0 (523)** · Лампа и кнопки **2160045** · 08.12.2026

[Скачать обновление](https://github.com/oskardev-hub/BrainRing/releases/latest) · [Руководство](docs/README.md) · [Исходники](source/README.md)

</div>

---

## Скачать BrainRing

| Устройство | Обновление APP | Полная установка FULL |
| :--- | :--- | :--- |
| **Android** | [BrainRing.apk](https://github.com/oskardev-hub/BrainRing/releases/download/v0.4.0-523/BrainRing.apk) | — |
| **Лампа ESP32-S3** | [Lamp_APP.bin](https://github.com/oskardev-hub/BrainRing/releases/download/v0.4.0-523/Lamp_APP.bin) | [Lamp_FULL.bin](https://github.com/oskardev-hub/BrainRing/releases/download/v0.4.0-523/Lamp_FULL.bin) |
| **Кнопка ESP32-S3** | [Button_APP.bin](https://github.com/oskardev-hub/BrainRing/releases/download/v0.4.0-523/Button_APP.bin) | [Button_FULL.bin](https://github.com/oskardev-hub/BrainRing/releases/download/v0.4.0-523/Button_FULL.bin) |

[Описание релиза](https://github.com/oskardev-hub/BrainRing/releases/tag/v0.4.0-523) · [Контрольные суммы SHA-256](https://github.com/oskardev-hub/BrainRing/releases/download/v0.4.0-523/SHA256SUMS.txt)

**APP** — USB-прошивка по адресу `0x10000`, только при совместимой разметке Flash. **FULL** — полная установка по адресу `0x0`; настройки и сопряжения могут быть потеряны. Для Android достаточно установить APK поверх предыдущей совместимой версии.

## Что умеет система

| | |
| :--- | :--- |
| **Классическая игра** | Первое нажатие, фальстарты, таймеры, свет и звук. |
| **Arena** | Сценарии, команды, баллы, правила, штрафы и история игры. |
| **Управление** | Android по Bluetooth и веб-пульт через локальную Wi-Fi сеть. |
| **Экран зрителей** | Отдельное окно для проектора или второго монитора. |
| **Беспроводные кнопки** | ESP-NOW, игровые эффекты, индикация питания и зарядки. |
| **Редактор сценариев** | Блоки, вопросы, импорт и экспорт JSON/JSONL. |

## Что нового в 0.4.0 (523)

- Локальный HTTPS для веб-пульта при настроенном сертификате.
- Размещение окна зрителей на втором дисплее при поддержке браузером.
- Конфигурация лампы с 4 МБ Flash, QSPI PSRAM и USB CDC.
- Android 523 с совместимой подписью; пересобрана кнопка 2160045.
- Отдельные APP и FULL образы для обоих устройств.

## Для разработчиков

| Раздел | Назначение |
| :--- | :--- |
| [source/](source/README.md) | Android, прошивки лампы и кнопок, компоненты ПК |
| [docs/](docs/README.md) | Руководство, архитектура, история и форматы сценариев |
| [scripts/](scripts/README.md) | Запуск проверок |
| [tests/](tests/) | Автоматизированные тесты |
| [tools/](tools/) | Инструменты релизов |
| [server/](server/README.md) | Код OTA-сервера и исторический снимок его конфигурации |

Готовые файлы находятся в **[Releases](https://github.com/oskardev-hub/BrainRing/releases/latest)**, а не вперемешку с исходниками. Исторические сборки и резервные копии доступны из [архива проекта](docs/history/README.md).

## Следующая сборка

В main готовятся Android 524 и прошивки 2160046. Выше ссылки на последний опубликованный релиз 523; файлы не заменяются без нового тега. См. [порядок сборки и проверки исходников](docs/arena/RELEASE_SOURCE_RU.md).

> Сборки 523/2160045 проверены по контрольным суммам; физическое тестирование этой версии не проводилось. USB-образы не заменяют подписанный OTA-пакет. Полное соответствие исходников main опубликованным сборкам 523 пока не подтверждено.
