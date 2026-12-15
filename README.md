<h1 align="center">BrainRing</h1>

<p align="center"><b>Система для командных интеллектуальных игр</b><br>
Лампа ведёт игру, команды жмут беспроводные кнопки, ведущий управляет с ноутбука, зал смотрит на проектор.</p>

<p align="center">
  <a href="https://github.com/oskardev-hub/BrainRing/releases/latest"><b>⬇ Скачать последнюю версию</b></a>
</p>

<p align="center"><img src="docs/images/hall.jpg" width="820" alt="Экран зала"></p>

## Как это устроено

| Часть | Что делает |
| --- | --- |
| **Лампа** (ESP32‑S3) | Сердце игры: хранит игру и счёт, принимает нажатия кнопок, светится цветом команды, раздаёт пульт по Wi‑Fi |
| **Кнопки** | Беспроводные кнопки команд и кнопка ведущего |
| **Ноутбук** | Главный пульт ведущего в браузере + второе окно «Екран залу» для проектора. Тут же редактор игр и загрузка игры Миши |
| **Телефон** (Android) | Настройка лампы и кнопок, обновления, запасной пульт |

<p align="center"><img src="docs/images/pult.jpg" width="820" alt="Пульт ведущего на ноутбуке"></p>

## Установка за 3 шага

Всё нужное лежит в [последнем релизе](https://github.com/oskardev-hub/BrainRing/releases/latest): скачайте один архив `BrainRing-<версия>.zip`, внутри подробная инструкция `INSTALL-RU.txt`.

1. **Прошить лампу и кнопки** по USB: в Chrome откройте [esptool-js](https://espressif.github.io/esptool-js/), адрес `0x10000`, файлы `BrainRing_lamp_…bin` и `BrainRing_button_…bin`. Настройки сохраняются.
2. **Поставить приложение** `…RELEASE_KEY….apk` на телефон: встаёт поверх старой версии.
3. **Играть с ноутбука:** в Chrome откройте `http://brainring.local/arena`, введите 4 цифры из приложения («Налаштування → Пульт на комп’ютері»), нажмите «Екран залу» и перетащите окно на проектор.

> Сборки проходят автоматические проверки и игру в симуляторе. Проверку на настоящем оборудовании каждый раз проводите сами перед игрой с людьми.

## Где что лежит

| Папка | Что там |
| --- | --- |
| [`source/588-2160063/arena02`](source/588-2160063/arena02) | Весь рабочий код: [`android`](source/588-2160063/arena02/android), [`firmware/BrainRing`](source/588-2160063/arena02/firmware/BrainRing) (лампа, веб‑пульт и экран зала в `web/arena`), [`firmware/WirelessButtons`](source/588-2160063/arena02/firmware/WirelessButtons), [`firmware/WirelessCommon`](source/588-2160063/arena02/firmware/WirelessCommon) |
| [`docs`](docs) | Документация: [формат игры](docs/arena/GAME-PACKAGE.md), [дизайн](docs/design/DESIGN-TOKENS.md), [история проекта](docs/development/PROJECT-HISTORY.md), [журнал разработки](docs/development/DEV-JOURNAL.md) |
| [`scripts`](scripts) | Проверки и сборка: [`scripts/README.md`](scripts/README.md) |
| [`tools/release`](tools/release) | Подпись APK официальным ключом (ключ на GitHub не хранится) |
| [`tests`](tests), [`server`](server) | Общие тесты (обновления, сохранения) и старый сервер обновлений |

Старое описание выпусков 532–588: [`docs/history/README-588.md`](docs/history/README-588.md).

## Для разработчика

```bash
bash scripts/setup.sh          # инструменты один раз
python3 scripts/check.py       # проверки лампы, веба, кнопок
```

Каждый push в `main` проверяется и собирается в GitHub Actions. Релиз «Latest» публикуется вручную из `main`.
