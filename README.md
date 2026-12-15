<h1 align="center">BrainRing</h1>

<p align="center"><strong>Командная викторина с беспроводными кнопками</strong><br>
Ведущий управляет игрой с ноутбука, команды отвечают кнопками, зал видит игру на проекторе.</p>

<p align="center">
  <a href="https://github.com/oskardev-hub/BrainRing/releases/download/build-592-d0b3db5c/BrainRing-592.apk"><strong>⬇ Android APK</strong></a> ·
  <a href="https://github.com/oskardev-hub/BrainRing/releases/download/build-592-d0b3db5c/BrainRing-592.zip"><strong>⬇ Весь комплект</strong></a> ·
  <a href="#быстрый-старт">Как начать</a>
</p>

<p align="center">
  <img src="docs/images/brainring-tour.gif" width="780" alt="BrainRing: пульт ведущего на ноутбуке и отдельный экран для зала">
</p>

## Скачать · 0.6.2 (592)

**592 — основная версия.** Выберите один файл:

| Если вам нужно… | Скачайте |
| --- | --- |
| Установить или обновить приложение на Android | [**BrainRing-592.apk**](https://github.com/oskardev-hub/BrainRing/releases/download/build-592-d0b3db5c/BrainRing-592.apk) |
| Настроить весь комплект с нуля | [**BrainRing-592.zip**](https://github.com/oskardev-hub/BrainRing/releases/download/build-592-d0b3db5c/BrainRing-592.zip): APK, прошивки для лампы и кнопок, инструкция |

[Все файлы 592](https://github.com/oskardev-hub/BrainRing/releases/tag/build-592-d0b3db5c) · [Инструкция по установке](https://github.com/oskardev-hub/BrainRing/releases/download/build-592-d0b3db5c/INSTALL-RU.txt)

## Быстрый старт

**Один раз:** подключите лампу и кнопки по [инструкции](https://github.com/oskardev-hub/BrainRing/releases/download/build-592-d0b3db5c/INSTALL-RU.txt). Приложение помогает с настройкой и может служить запасным пультом.

**Перед игрой:**

1. Подключите ноутбук к той же Wi-Fi сети, что и лампа. Откройте [`brainring.local/arena`](http://brainring.local/arena).
2. Если нужен код входа, откройте на Android «Налаштування → Пульт на комп’ютері» и введите четыре цифры. Выберите или загрузите игру в пульте.
3. Нажмите **«Екран залу»** и перенесите новое окно на проектор. Пульт с вопросами, таймером и счётом оставьте на ноутбуке.

## Как проходит раунд

У каждой команды своя кнопка. Лампа принимает нажатия и определяет, кто нажал первым. Ведущий видит, кому дать право ответа.

<p align="center">
  <img src="docs/images/brainring-round.gif" width="780" alt="Схема раунда: нажатие идёт от кнопки к лампе, затем результат отображается на пульте">
</p>

**Ноутбук** показывает ведущему управление игрой. **Проектор** показывает залу отдельный экран с игровым полем.

<p align="center">
  <img src="docs/images/brainring-two-screens.gif" width="780" alt="Слева настоящий пульт BrainRing, справа отдельный экран для проектора">
</p>

<details>
<summary>Открыть крупные скриншоты без анимации</summary>

<p><img src="docs/images/pult.jpg" width="780" alt="Пульт ведущего в браузере"></p>
<p><img src="docs/images/hall.jpg" width="780" alt="Экран зала для проектора"></p>

</details>

## Прошивки и история

- **Прошивки 592:** [лампа USB](https://github.com/oskardev-hub/BrainRing/releases/download/build-592-d0b3db5c/BrainRing-Lamp-592-USB.bin) · [кнопки USB](https://github.com/oskardev-hub/BrainRing/releases/download/build-592-d0b3db5c/BrainRing-Buttons-592-USB.bin) · [SHA-256](https://github.com/oskardev-hub/BrainRing/releases/download/build-592-d0b3db5c/SHA256-592.txt). Эти BIN только для USB, не для обновления по воздуху.
- **Проверки 592:** автотесты и симулятор пройдены. Перед мероприятием проведите пробный раунд на своих кнопках, лампе и проекторе.
- **Исходники 592:** [точный тег `build-592-d0b3db5c`](https://github.com/oskardev-hub/BrainRing/tree/build-592-d0b3db5c) · [архив исходников](https://github.com/oskardev-hub/BrainRing/releases/download/build-592-d0b3db5c/BrainRing-592-Source.zip).
- **Архив 588:** [старый APK и OTA](https://github.com/oskardev-hub/BrainRing/releases/tag/v0.4.0-537) · [точный коммит исходников `c833316`](https://github.com/oskardev-hub/BrainRing/commit/c8333166ea1912211d0ea62da5d30b75a5490b85) · [ветка `archive/588`](https://github.com/oskardev-hub/BrainRing/tree/archive/588).

[Документация](docs/README.md) · [Формат игры](docs/arena/GAME-PACKAGE.md) · [Сборка и проверки](scripts/README.md) · [Как вернуться к прошлой версии](docs/development/RELEASES-AND-ROLLBACK.md)
