<p align="center">
  <img src="docs/images/brainring.svg" width="920" alt="BrainRing: игра начинается с кнопки">
</p>

<h1 align="center">Игра начинается с кнопки</h1>

<p align="center">
  Лампа определяет, кто нажал первым. Ведущий видит вопрос, ответ и таймер,<br>
  а зал следит за игрой на отдельном экране.
</p>

<p align="center">
  <a href="https://github.com/oskardev-hub/BrainRing/releases/download/build-610-121ed6ad/BrainRing-610.apk"><strong>Скачать APK&nbsp;610</strong></a>
  &nbsp;·&nbsp; <a href="https://github.com/oskardev-hub/BrainRing/releases/download/build-610-121ed6ad/BrainRing-610.zip"><strong>Полный ZIP&nbsp;610</strong></a>
  &nbsp;·&nbsp; <a href="docs/development/RELEASE-HISTORY.md">Все&nbsp;версии</a>
</p>
<p align="center"><sub>Android 0.7.10 · <a href="https://github.com/oskardev-hub/BrainRing/releases/latest">Страница последнего выпуска</a> · Для скачивания войдите в GitHub с доступом к репозиторию</sub></p>
<p align="center"><a href="#установка">Установка</a> · <a href="#первый-раунд">Первый раунд</a> · <a href="#документация">Документация</a></p>

<p align="center">
  <a href="docs/images/brainring-hall-608.png"><img src="docs/images/brainring-hall-608.png" width="780" alt="Экран зала BrainRing 608: вопрос, центральный таймер и выделенная команда «Варта»"></a>
</p>
<p align="center"><sub>Экран зала 608 · кадр из демонстрационного раунда в Chromium</sub></p>

<details>
<summary>Посмотреть раунд в движении · 6 секунд</summary>

<p align="center">
  <img src="docs/images/brainring-hall-608.gif" width="760" alt="Экран зала 608: заставка, вопрос, приём ответов и подсветка первой нажавшей команды">
</p>

</details>

## Установка

В версии 610 «Пізніше» откладывает напоминание только для показанных версий. Если старое приложение ещё скрывает обновление, откройте «Оновлення» и запустите проверку вручную. Для изменения напоминаний достаточно обновить Android-приложение.

| Что нужно | Как установить |
| --- | --- |
| **Android** | [Скачайте APK 610](https://github.com/oskardev-hub/BrainRing/releases/download/build-610-121ed6ad/BrainRing-610.apk). Сначала экспортируйте игры вместе с медиа. Откройте APK и выберите «Обновить». При ошибке подписи не удаляйте рабочее приложение. |
| **Лампа или кнопка · USB APP** | [Откройте список образов и инструкций](docs/development/RELEASE-HISTORY.md#прошивки-и-исходники). Берите файл именно своего устройства. USB APP подходит только при совместимой разметке и активном слоте `app0`. Если не уверены, не прошивайте. Это не OTA. |
| **Чистая установка · USB FULL** | FULL может стереть игры, настройки и привязки. Используйте только для чистой установки или восстановления, после резервной копии. |

В [полном ZIP 610](https://github.com/oskardev-hub/BrainRing/releases/download/build-610-121ed6ad/BrainRing-610.zip) есть APK, отдельные образы лампы и кнопок, исходники, инструкция и SHA-256. [Что изменилось в 610](docs/development/releases/610.md) · [Проверить файлы без установки](docs/development/VERIFY-UPDATE-RU.md).

## Первый раунд

### Только кнопки

Подключите телефон к лампе по Bluetooth и выберите «Лише кнопки». Читайте свои вопросы вслух: лампа определит первую нажавшую команду. Ноутбук и Wi-Fi не нужны.

### Игра с вопросами и экраном зала

1. **Подключите комплект.** Соедините телефон с лампой по Bluetooth. Ноутбук и лампа должны быть в одной Wi-Fi-сети.
2. **Откройте пульт.** На ноутбуке перейдите на [brainring.local/arena](http://brainring.local/arena) или введите адрес лампы из приложения. Нажмите «Запросити доступ», сравните цифры и подтвердите на телефоне.
3. **Подготовьте зал.** Нажмите «Екран залу» и перенесите это окно на проектор. Если в игре есть медиа, добавьте их в окно зала и проверьте звук. Пульт оставьте перед собой.
4. **Сыграйте вопрос.** Ведущий открывает кнопки, видит первую команду и оценивает ответ. Зал видит вопрос, таймер и счёт; ответ появляется только по команде ведущего.

<p align="center">
  <a href="docs/images/brainring-pult-608.png"><img src="docs/images/brainring-pult-608.png" width="780" alt="Пульт BrainRing 608 после оценки: решение ведущего, счёт и отдельная кнопка показа ответа"></a>
</p>
<p align="center"><sub>Веб-пульт 608 · «Показати відповідь» отдельно от оценки</sub></p>

<p align="center">
  <img src="docs/images/brainring-round.gif" width="780" alt="Схема раунда: кнопка команды, лампа, решение ведущего, счёт на экране зала">
</p>

<details>
<summary>Демонстрации прежних версий · 607 и 592</summary>

<p align="center">
  <img src="docs/images/brainring-hall-607.gif" width="680" alt="Демонстрация 607: таймер остаётся на месте, карточка ответившей команды подсвечивается">
</p>
<p align="center"><sub>Экран зала 607</sub></p>

<p align="center">
  <img src="docs/images/brainring-tour.gif" width="780" alt="Архивный обзор пульта и зала в версии 592">
</p>
<p align="center"><sub>Обзор 592</sub></p>

</details>

## Документация

- [Все версии: APK, ZIP, USB-образы и исходники](docs/development/RELEASE-HISTORY.md)
- [Руководства и обслуживание](docs/README.md) · [Возврат к прошлым исходникам](docs/development/RELEASES-AND-ROLLBACK.md)
- [Формат игры](docs/arena/GAME-PACKAGE.md) · [Примеры сценариев](docs/arena/examples/) · [Сборка и тесты](scripts/README.md)

Перед мероприятием проведите раунд на своём комплекте, включая перезапуск и проверку звука. Автотесты и симуляторы не заменяют живую репетицию.
