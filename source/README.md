# Исходный код

**Действующее дерево:** [`588-2160063/arena02`](588-2160063/arena02/) (номера в имени каталога исторические, версию Android задаёт манифест). Его путь записан в [`CURRENT`](CURRENT); все проверки, сборка и CI берут путь оттуда. Разработка ведётся только в нём.

| Компонент | Папка | Описание |
| --- | --- | --- |
| Android | [android](588-2160063/arena02/android/) | Приложение, Bluetooth, настройки и интерфейс. Тесты: `test/` (JVM), `test-ui/` (Robolectric) |
| Лампа | [firmware/BrainRing](588-2160063/arena02/firmware/BrainRing/) | ESP32-S3, игровое ядро, BLE, Wi-Fi, эффекты, OTA, веб-пульт и экран зала (`web/`) |
| Кнопки | [firmware/WirelessButtons](588-2160063/arena02/firmware/WirelessButtons/) | ESP32-S3, ESP-NOW, ввод, свет, энергосбережение |
| Общий протокол | [firmware/WirelessCommon](588-2160063/arena02/firmware/WirelessCommon/) | Радиопротокол, совместимость и подписанные обновления |

Проверки и сборка: [scripts/README.md](../scripts/README.md).

Сгенерированные файлы (`OperatorPages.*`, `ArenaAssets.*`) в git не хранятся: их делают `scripts/check.py` и `scripts/build-all.sh` из исходников `web/`. Файлы `android/assets/arena-web-21600{51,52,53}.pack` — замороженные копии веб-пакетов старых выпусков, нужны для совместимости со старыми лампами; не менять.

[Архив до 588](https://github.com/oskardev-hub/BrainRing/tree/a0ff746363b333920f66b55d3910790c8569bc04/source/arena02) доступен в истории. Снимок сервера в server/brainring-ota относится к старым выпускам. Для воспроизведения его сценариев публикации используйте соответствующий исторический снимок целиком.
