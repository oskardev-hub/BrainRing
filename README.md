<p align="center">
  <img src="docs/images/brainring.svg" width="100%" alt="BrainRing — кто первым нажал кнопку?">
</p>

<p align="center">
  <strong>Командная викторина с беспроводными кнопками</strong><br>
  Лампа определяет, кто нажал первым. Ведущий видит вопрос и таймер, а зал следит за счётом на проекторе.
</p>

<p align="center">
  <a href="https://github.com/oskardev-hub/BrainRing/releases/download/build-602-6db7c3fa/BrainRing-602.apk"><strong>Скачать APK</strong></a> ·
  <a href="https://github.com/oskardev-hub/BrainRing/releases/download/build-602-6db7c3fa/BrainRing-602.zip"><strong>Весь комплект 602</strong></a> ·
  <a href="#первый-раунд">Первый раунд</a> ·
  <a href="https://github.com/oskardev-hub/BrainRing/releases/latest">Последний выпуск</a>
</p>

<p align="center">
  <img src="docs/images/brainring-two-screens.gif" width="780" alt="Пульт ведущего и отдельный экран зала во время игры">
</p>

## Установка · 0.7.2 (602)

Перед обновлением **экспортируйте игры вместе с медиа**. Откройте APK на телефоне и выберите «Обновить». Сохраните установленное приложение, если Android сообщает о конфликте подписи. У сборки TEST другой сертификат.

| Устройство | Скачать | Как установить |
| --- | --- | --- |
| Телефон | [Android APK](https://github.com/oskardev-hub/BrainRing/releases/download/build-602-6db7c3fa/BrainRing-602.apk) | Откройте файл на телефоне |
| Лампа | [Лампа APP](https://github.com/oskardev-hub/BrainRing/releases/download/build-602-6db7c3fa/BrainRing_lamp_6db7c3fa78_USB_ONLY_APP_0x10000.bin) | USB · `0x10000` |
| Кнопка | [Кнопка APP](https://github.com/oskardev-hub/BrainRing/releases/download/build-602-6db7c3fa/BrainRing_button_6db7c3fa78_USB_ONLY_APP_0x10000.bin) | USB · `0x10000` |

> [!IMPORTANT]
> Образы для лампы и кнопки разные. Используйте APP при существующей разметке BrainRing. Все BIN этого выпуска предназначены только для USB.

<details>
<summary><strong>Чистая установка на ESP32-S3 · FULL</strong></summary>

Полный образ записывается с адреса <code>0x0</code> и может стереть настройки, игры и привязки. Проверьте модель платы перед записью.

- [Лампа FULL](https://github.com/oskardev-hub/BrainRing/releases/download/build-602-6db7c3fa/BrainRing_lamp_6db7c3fa78_USB_ONLY_FULL_0x0.bin) · `brainring_s3`
- [Кнопка FULL](https://github.com/oskardev-hub/BrainRing/releases/download/build-602-6db7c3fa/BrainRing_button_6db7c3fa78_USB_ONLY_FULL_0x0.bin) · `button_4led_s3`

</details>

[Инструкция по установке](https://github.com/oskardev-hub/BrainRing/releases/download/build-602-6db7c3fa/INSTALL-RU.txt) · [Контрольные суммы SHA-256](https://github.com/oskardev-hub/BrainRing/releases/download/build-602-6db7c3fa/SHA256SUMS.txt) · [Что изменилось в 602](https://github.com/oskardev-hub/BrainRing/releases/tag/build-602-6db7c3fa)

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

## Что важно для ведущего в 602

- **Оценка ответа.** Таймер и команда видны рядом с кнопками оценки. Если за время касания команда сменилась, пульт попросит проверить решение.
- **Связь с лампой.** Если подтверждение потерялось, веб-пульт сверяет счёт с лампой. Дождитесь результата перед повторной оценкой.
- **Заставки команд.** Видео можно пропустить ещё во время загрузки.

- **Два пульта.** Если другой ведущий уже изменил правила, проверьте обновлённые значения перед повторным сохранением.
- **Игра «Кнопки».** Если ваш сценарий занимает ID `knopky`, экспортируйте его и импортируйте копию с другим ID. Пульт защищает исходную игру от перезаписи.
- **Замена кнопки.** Новая кнопка наследует оформление своего слота. Старые прошивки не читают профили, сохранённые в новом формате.
- **Заводской сброс.** Сначала завершите партию. Сброс удаляет Wi-Fi, привязки, игры, историю и свои звуки. Для получения нового PIN понадобится USB-кабель с передачей данных.

## Проверки и исходники

[Сборка 602](https://github.com/oskardev-hub/BrainRing/actions/runs/49875442208) прошла проверки Android, игровой логики и браузерных сценариев. В симуляторе после 200 вопросов счёт совпал у лампы, на двух пультах и на экране зала. [При публикации](https://github.com/oskardev-hub/BrainRing/actions/runs/49878244748) Actions проверили подпись и содержимое APK, затем повторно скачали комплект и сверили контрольные суммы. Установка на телефон и работа с физическими кнопками, лампой и проектором ещё не проверены.

[Исходники 602](https://github.com/oskardev-hub/BrainRing/releases/download/build-602-6db7c3fa/BrainRing-source-6db7c3fa78.zip) · [Документация](docs/README.md) · [Формат игры](docs/arena/GAME-PACKAGE.md) · [Сборка и тесты](scripts/README.md)

<details>
<summary>Предыдущие версии и обслуживание</summary>

- [Выпуск 599](https://github.com/oskardev-hub/BrainRing/releases/tag/build-599-a68af64d) · [Выпуск 598](https://github.com/oskardev-hub/BrainRing/releases/tag/build-598-1c6e110b) · [Все выпуски](https://github.com/oskardev-hub/BrainRing/releases) · [Как вернуться к прошлой версии](docs/development/RELEASES-AND-ROLLBACK.md)
- [Архив 588](https://github.com/oskardev-hub/BrainRing/tree/archive/588) · [Коммит исходников](https://github.com/oskardev-hub/BrainRing/commit/c8333166ea1912211d0ea62da5d30b75a5490b85)
- Публикация в GitHub Releases не обновляет каталог Android. Проверяйте его отдельно. Каталог <code>server/</code> содержит исторический снимок.

</details>
