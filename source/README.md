# Исходный код

| Компонент | Папка | Описание |
| --- | --- | --- |
| Android | [arena02/android](arena02/android/) | Приложение, Bluetooth, настройки и пользовательский интерфейс |
| Лампа | [arena02/firmware/BrainRing](arena02/firmware/BrainRing/) | ESP32-S3, игровое ядро, BLE, Wi-Fi, эффекты и OTA |
| Кнопки | [arena02/firmware/WirelessButtons](arena02/firmware/WirelessButtons/) | ESP32-S3, ESP-NOW, ввод, свет, энергосбережение |
| Общий протокол | [arena02/firmware/WirelessCommon](arena02/firmware/WirelessCommon/) | Радиопротокол, совместимость и подписанные обновления |
| ПК и веб | [arena02/desktop](arena02/desktop/) | Компоненты классического пульта и проверки зрительного экрана |

Пути `source/arena02/` сохранены для совместимости существующих сборочных скриптов, тестов и относительных include. Эта папка содержит код, а не установочные файлы. Готовые версии: [Releases](https://github.com/oskardev-hub/BrainRing/releases/latest).

Канонический действующий веб-пульт и экран зала: [web/operator](arena02/firmware/BrainRing/web/operator/). Встроенные страницы генерируются `operator_web_build.py`; Android использует проверяемый экспорт этих же страниц. Основа: [архитектура 531](../docs/tournament/531-ARCHITECTURE.md); текущая карта опций и подготовка: [руководство 532](../docs/tournament/532-TOURNAMENT.md).
