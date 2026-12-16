<h1 align="center">BrainRing</h1>

<p align="center"><strong>Командная викторина с беспроводными кнопками</strong><br>
Ведущий управляет игрой с ноутбука, команды отвечают кнопками, зал видит игру на проекторе.</p>

<p align="center">
  <a href="https://github.com/oskardev-hub/BrainRing/releases/download/build-593-bf667630/BrainRing-593.apk"><strong>⬇ Android APK</strong></a> ·
  <a href="https://github.com/oskardev-hub/BrainRing/releases/latest"><strong>⬇ Весь комплект (последний выпуск)</strong></a> ·
  <a href="#быстрый-старт">Как начать</a>
</p>

<p align="center">
  <img src="docs/images/brainring-tour.gif" width="780" alt="BrainRing: пульт ведущего на ноутбуке и отдельный экран для зала">
</p>

## Скачать · 0.6.3 (593)

**Android 593** входит и в [тестовый выпуск 594](https://github.com/oskardev-hub/BrainRing/releases/tag/build-594-148f132c). Ниже приведены файлы комплекта 593. Новые выпуски всегда на странице [последнего выпуска](https://github.com/oskardev-hub/BrainRing/releases/latest).

| Если вам нужно… | Скачайте |
| --- | --- |
| Установить или обновить приложение на Android | [**BrainRing-593.apk**](https://github.com/oskardev-hub/BrainRing/releases/download/build-593-bf667630/BrainRing-593.apk) |
| Прошить лампу по USB | [лампа, программа (0x10000)](https://github.com/oskardev-hub/BrainRing/releases/download/build-593-bf667630/BrainRing_lamp_bf667630c3_USB_ONLY_APP_0x10000.bin) или [лампа, полный образ (0x0, сбрасывает настройки)](https://github.com/oskardev-hub/BrainRing/releases/download/build-593-bf667630/BrainRing_lamp_bf667630c3_USB_ONLY_FULL_0x0.bin) |
| Прошить кнопки по USB | [кнопки, программа (0x10000)](https://github.com/oskardev-hub/BrainRing/releases/download/build-593-bf667630/BrainRing_button_bf667630c3_USB_ONLY_APP_0x10000.bin) или [кнопки, полный образ (0x0)](https://github.com/oskardev-hub/BrainRing/releases/download/build-593-bf667630/BrainRing_button_bf667630c3_USB_ONLY_FULL_0x0.bin) |

[Все файлы 593](https://github.com/oskardev-hub/BrainRing/releases/tag/build-593-bf667630) · [Инструкция по установке](https://github.com/oskardev-hub/BrainRing/releases/download/build-593-bf667630/INSTALL-RU.txt) · [SHA-256](https://github.com/oskardev-hub/BrainRing/releases/download/build-593-bf667630/SHA256SUMS.txt)

## Быстрый старт

**Один раз:** подключите лампу и кнопки по [инструкции](https://github.com/oskardev-hub/BrainRing/releases/download/build-593-bf667630/INSTALL-RU.txt). Приложение помогает с настройкой и может служить запасным пультом.

**Перед игрой:**

1. Подключите ноутбук к той же Wi-Fi сети, что и лампа. Откройте [`brainring.local/arena`](http://brainring.local/arena).
2. При первом входе пульт покажет четырёхзначный код. На телефоне, подключённом к лампе по Bluetooth, проверьте, что код тот же, и нажмите «Дозволити». Выберите или загрузите игру в пульте.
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

- **Прошивки 593:** только для USB, не для обновления по воздуху. Образ «программа» пишется по адресу 0x10000 и сохраняет настройки; «полный образ» пишется с 0x0 и сбрасывает настройки.
- **Проверки:** выпуск публикуется только после успеха всех автоматических проверок (компьютер, браузер, Android, прошивки); их итог лежит рядом в `CHECKS.txt`. Это не испытание на оборудовании: перед мероприятием проведите пробный раунд на своих кнопках, лампе и проекторе.
- **Исходники 593:** [точный тег `build-593-bf667630`](https://github.com/oskardev-hub/BrainRing/tree/build-593-bf667630) · [архив исходников](https://github.com/oskardev-hub/BrainRing/releases/download/build-593-bf667630/BrainRing-source-bf667630c3.zip).
- **Прошлый выпуск 592:** [все файлы](https://github.com/oskardev-hub/BrainRing/releases/tag/build-592-d0b3db5c).
- **Архив 588:** [старый APK и OTA](https://github.com/oskardev-hub/BrainRing/releases/tag/v0.4.0-537) · [точный коммит исходников `c833316`](https://github.com/oskardev-hub/BrainRing/commit/c8333166ea1912211d0ea62da5d30b75a5490b85) · [ветка `archive/588`](https://github.com/oskardev-hub/BrainRing/tree/archive/588).

[Документация](docs/README.md) · [Формат игры](docs/arena/GAME-PACKAGE.md) · [Сборка и проверки](scripts/README.md) · [Как вернуться к прошлой версии](docs/development/RELEASES-AND-ROLLBACK.md)
