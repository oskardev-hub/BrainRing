# Исходный код

**Действующее дерево:** [`588-2160063/arena02`](588-2160063/arena02/) (Android 588, лампа и кнопки 2160063). Его путь записан в [`CURRENT`](CURRENT); все проверки, сборка и CI берут путь оттуда. Разработка ведётся только в нём.

| Компонент | Папка | Описание |
| --- | --- | --- |
| Android | [android](588-2160063/arena02/android/) | Приложение, Bluetooth, настройки и интерфейс. Тесты: `test/` (JVM), `test-ui/` (Robolectric) |
| Лампа | [firmware/BrainRing](588-2160063/arena02/firmware/BrainRing/) | ESP32-S3, игровое ядро, BLE, Wi-Fi, эффекты, OTA, веб-пульт и экран зала (`web/`) |
| Кнопки | [firmware/WirelessButtons](588-2160063/arena02/firmware/WirelessButtons/) | ESP32-S3, ESP-NOW, ввод, свет, энергосбережение |
| Общий протокол | [firmware/WirelessCommon](588-2160063/arena02/firmware/WirelessCommon/) | Радиопротокол, совместимость и подписанные обновления |

Проверки и сборка: [scripts/README.md](../scripts/README.md).

Сгенерированные файлы (`OperatorPages.*`, `ArenaAssets.*`) в git не хранятся: их делают `scripts/check.py` и `scripts/build-all.sh` из исходников `web/`. Файлы `android/assets/arena-web-21600{51,52,53}.pack` — замороженные копии веб-пакетов старых выпусков, нужны для совместимости со старыми лампами; не менять.

[`arena02`](arena02/) — старое дерево (выпуски до 588). Не собирается и не проверяется, оставлено для истории и будет убрано отдельным шагом. Готовые версии: [Releases](https://github.com/oskardev-hub/BrainRing/releases/latest).
