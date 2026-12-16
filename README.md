<p align="center">
  <img src="docs/images/brainring.svg" width="100%" alt="BrainRing — кто первым нажал кнопку?">
</p>

<p align="center">
  <strong>Командная викторина с беспроводными кнопками</strong><br>
  Лампа определяет, кто нажал первым. Ведущий видит вопрос и таймер, а зал следит за счётом на проекторе.
</p>

<p align="center">
  <a href="https://github.com/oskardev-hub/BrainRing/releases/download/build-599-a68af64d/BrainRing-599.apk"><strong>Скачать APK</strong></a> ·
  <a href="https://github.com/oskardev-hub/BrainRing/releases/download/build-599-a68af64d/BrainRing-599.zip"><strong>Весь комплект 599</strong></a> ·
  <a href="#первый-раунд">Первый раунд</a> ·
  <a href="https://github.com/oskardev-hub/BrainRing/releases/latest">Последний выпуск</a>
</p>

<p align="center">
  <img src="docs/images/brainring-two-screens.gif" width="780" alt="Пульт ведущего и отдельный экран зала во время игры">
</p>

## Установка · 0.6.9 (599)

Если обновляетесь с 598, **экспортируйте важные игры** и установите APK поверх официальной версии. Заводской сброс для обновления не нужен.

| Устройство | Скачать | Как установить |
| --- | --- | --- |
| Телефон | [Android APK](https://github.com/oskardev-hub/BrainRing/releases/download/build-599-a68af64d/BrainRing-599.apk) | Откройте файл на телефоне |
| Лампа | [Лампа APP](https://github.com/oskardev-hub/BrainRing/releases/download/build-599-a68af64d/BrainRing_lamp_28b24aa0aa_USB_ONLY_APP_0x10000.bin) | USB · `0x10000` |
| Кнопка | [Кнопка APP](https://github.com/oskardev-hub/BrainRing/releases/download/build-599-a68af64d/BrainRing_button_28b24aa0aa_USB_ONLY_APP_0x10000.bin) | USB · `0x10000` |

> [!IMPORTANT]
> Образы для лампы и кнопки разные. Используйте APP при существующей разметке BrainRing. Все BIN этого выпуска предназначены только для USB.

<details>
<summary><strong>Чистая установка на ESP32-S3 · FULL</strong></summary>

Полный образ записывается с адреса <code>0x0</code> и может стереть настройки, игры и привязки. Проверьте модель платы перед записью.

- [Лампа FULL](https://github.com/oskardev-hub/BrainRing/releases/download/build-599-a68af64d/BrainRing_lamp_28b24aa0aa_USB_ONLY_FULL_0x0.bin) · `brainring_s3`
- [Кнопка FULL](https://github.com/oskardev-hub/BrainRing/releases/download/build-599-a68af64d/BrainRing_button_28b24aa0aa_USB_ONLY_FULL_0x0.bin) · `button_4led_s3`

</details>

[Инструкция по установке](https://github.com/oskardev-hub/BrainRing/releases/download/build-599-a68af64d/INSTALL-RU.txt) · [Контрольные суммы SHA-256](https://github.com/oskardev-hub/BrainRing/releases/download/build-599-a68af64d/SHA256SUMS.txt) · [Что изменилось в 599](https://github.com/oskardev-hub/BrainRing/releases/tag/build-599-a68af64d)

## Первый раунд

1. **Подключите лампу.** Соедините телефон с лампой по Bluetooth. Подключите ноутбук и лампу к одной сети Wi-Fi.
2. **Откройте пульт.** Перейдите на [brainring.local/arena](http://brainring.local/arena). При первом входе сравните четыре цифры на ноутбуке и телефоне. Если они совпадают, нажмите «Дозволити» на телефоне.
3. **Подготовьте зал.** Выберите игру, нажмите «Екран залу» и перенесите новое окно на проектор. Оставьте пульт на ноутбуке.
4. **Проверьте кнопки.** Проведите пробный раунд. Убедитесь, что пульт показывает первую нажавшую команду, а счёт после решения ведущего совпадает на обоих экранах.

<p align="center"><img src="docs/images/brainring-round.gif" width="720" alt="Путь нажатия от кнопки команды через лампу к ведущему"></p>

### Что видят ведущий и зал

| Пульт ведущего | Экран зала |
| --- | --- |
| [![Управление игрой](docs/images/pult.jpg)](docs/images/pult.jpg) | [![Игровое поле на проекторе](docs/images/hall.jpg)](docs/images/hall.jpg) |
| Вопросы, таймер и решение по ответу | Игровое поле и счёт команд |

В настройках оформления веб-пульта выберите «Авто · за сезоном» или закрепите одну тему. Доступны снежная, весенняя, летняя, осенняя и классическая темы. Выбор сохраняется в текущем браузере.

<details>
<summary>Архивная демонстрация интерфейса 592</summary>

<img src="docs/images/brainring-tour.gif" width="780" alt="Обзор пульта и зала в версии 592">

</details>

## Что важно для ведущего в 599

- **Два пульта.** Если другой ведущий уже изменил правила, проверьте обновлённые значения перед повторным сохранением.
- **Игра «Кнопки».** Если ваш сценарий занимает ID `knopky`, экспортируйте его и импортируйте копию с другим ID. Пульт защищает исходную игру от перезаписи.
- **Замена кнопки.** Новая кнопка наследует оформление своего слота. Старые прошивки не читают профили, сохранённые в новом формате.
- **Заводской сброс.** Сначала завершите партию. Сброс удаляет Wi-Fi, привязки, игры, историю и свои звуки. Для получения нового PIN понадобится USB-кабель с передачей данных.

## Проверки и исходники

[Сборка 599](https://github.com/oskardev-hub/BrainRing/actions/runs/49740652012) прошла 104 проверки кода, 15 браузерных сценариев, 60 JVM-программ и 102 метода Robolectric. [Сводка проверок](https://github.com/oskardev-hub/BrainRing/releases/download/build-599-a68af64d/CHECKS.txt) включает пробную партию из 60 вопросов в симуляторе. На физических устройствах эта сборка ещё не проверена.

[Исходники 599](https://github.com/oskardev-hub/BrainRing/releases/download/build-599-a68af64d/BrainRing-source-28b24aa0aa.zip) · [Документация](docs/README.md) · [Формат игры](docs/arena/GAME-PACKAGE.md) · [Сборка и тесты](scripts/README.md)

<details>
<summary>Предыдущие версии и обслуживание</summary>

- [Выпуск 598](https://github.com/oskardev-hub/BrainRing/releases/tag/build-598-1c6e110b) · [Все выпуски](https://github.com/oskardev-hub/BrainRing/releases) · [Как вернуться к прошлой версии](docs/development/RELEASES-AND-ROLLBACK.md)
- [Архив 588](https://github.com/oskardev-hub/BrainRing/tree/archive/588) · [Коммит исходников](https://github.com/oskardev-hub/BrainRing/commit/c8333166ea1912211d0ea62da5d30b75a5490b85)
- Публикация в GitHub Releases не обновляет каталог Android. Проверяйте его отдельно. Каталог <code>server/</code> содержит исторический снимок.

</details>
