# Турнирные проверки

> **Устарело с 15.12.2026.** Проверки и сборка теперь описаны в [scripts/README.md](../../scripts/README.md) (`scripts/check.py`, `scripts/build-all.sh`). Ниже — история для выпуска 533.

Основная переносимая проверка:

```sh
python3 scripts/check-tournament.py --jobs 4
```

Она включает проверки C++/Python, протоколов, радиоканала и соответствия встроенных страниц. Полноценные браузерные проверки запускаются отдельно: им нужны Node, установленный Playwright и совместимый исполняемый Chromium. Отсутствующий браузер не считается успешной проверкой.

## Настоящий браузер и модель лампы

Сначала соберите модель из текущих исходников. Путь результата можно выбрать в своём каталоге сборки:

```sh
mkdir -p build/tournament
g++ -std=c++17 -O2 -Isource/arena02/firmware/BrainRing/src/runtime \
  source/arena02/firmware/BrainRing/tools/lamp-sim/lamp_sim.cpp \
  -o build/tournament/lamp-sim
export BR_LAMP_SIM="$PWD/build/tournament/lamp-sim"
export BR_LOCAL_HELPER="$PWD/build/tournament/bible-arena-local"
(cd source/arena02/desktop/local && go build -o "$BR_LOCAL_HELPER" .)
```

`node` должен быть в PATH. Если Playwright установлен вне дерева проекта, задайте `NODE_PATH` на каталог `node_modules`, содержащий пакет `playwright`. `BR_CHROMIUM` указывает на совместимый исполняемый Chromium/Chrome Headless Shell. Когда используется штатная установка Playwright без этого переопределения, нужен подходящий `PLAYWRIGHT_BROWSERS_PATH` или обычный установленный кэш Playwright. Используйте браузер, установленный штатным установщиком соответствующей версии Playwright; прав чужого кэша менять не требуется.

```sh
python3 scripts/check-tournament.py --group browser --jobs 1 \
  --output reports/tournament-browser
```

Раннер сам создаёт две автономные страницы через канонический `operator_web_build.read_page`, включая season.js. Передавать модели необработанный `web/operator` не нужно: её небольшой HTTP-сервер не обслуживает отдельный season.js. Android использует тот же источник страниц через штатный export.

В браузерную группу входят девять настоящих сценариев:

- `operator_keyboard.e2e.cjs`: модальное окно проектора, SELECT и однократная команда с кнопки в фокусе.
- `operator_media_test.cjs`: File/IndexedDB/BroadcastChannel, подтверждение показа изображения, две вкладки, передача владения, reload, смена вопроса/экрана и очистка.
- `operator_confirmation_scope.cjs`: два пульта; старое подтверждение не применяется к новому вопросу или этапу.
- `operator_poll_race.cjs`: задержанные GET/POST, оба порядка ответов, потерянный ответ без повтора команды и последующий счёт.
- `operator_setup_options.e2e.cjs`: независимые черновики, конфликт двух ведущих, lost ACK, все лимиты времени, письменные ответы и запрет переходов с незаписанными полями.
- `classic_flow_e2e.cjs`: проверка кнопок, полный Classic-вопрос, вердикт, баллы, public views и reboot модели.
- `network_e2e.cjs`: hung-request deadline, один poll, stale hide, HTTP 503 и восстановление публичного экрана.
- `arena_e2e.cjs`: 36 обычных вопросов и 4 аукциона с ПК и телефонного viewport, карты, повтор запроса, перезагрузка, большие счета, скрытые данные, финал и возврат в Classic.
- `stage_e2e.cjs`: реальный локальный Go-помощник, показ/кнопки/счёт/медиа/финал и проверка связывания пульта с экраном.

Браузерная группа всегда выполняется последовательно: сценарии имеют общие вспомогательные порты. Логи каждого сценария и `results.json` сохраняются в выбранном каталоге отчёта. Переносимый набор сохраняет параллельный запуск через `--jobs`.

Эта модель исполняет настоящий ControllerCore/OperatorApi, но не моделирует физическое BLE, радио, flash или роутер. Android JVM/UI, сборки устройств, перенос медиадокументов из настоящего Android provider, внешний экран/звук и репетиция с оборудованием остаются отдельными проверками.

## Нативная связка Android, лампы и радиокнопок

Два Android UI-класса (`VirtualArenaUiTest`, `ArenaObserverTest`) используют отдельные процессы лампы и кнопок. Генератор собирает их из текущих `ControllerCore`, `WirelessRuntime` и `WirelessButtons/main.cpp`, используя SDK/stdin адаптеры и виртуальные часы:

```sh
python3 tools/build-native-ui-bridge.py build/tournament/virtual-lab --ubsan
python3 tests/native_ui_bridge_test.py build/tournament/virtual-lab
export BR_VIRTUAL_LAB="$PWD/build/tournament/virtual-lab"
```

Затем этот путь передаётся `source/arena02/android/run-ui-checks.py --all` вместе с Android/Robolectric dependency и runtime путями. Отсутствующий fixture явно завершает эти тесты ошибкой; он не заменяется модельным PASS и не пропускается.

`python3 tests/native_ui_bridge_test.py` без аргументов самостоятельно собирает временный fixture с UBSan. Этот вариант включён в обычный portable/CI gate. Он связывает два настоящих button setup/loop с настоящим receiver/Core, проверяет handshake, GPIO press, повтор DOWN, очередь, wrong/correct, баллы и следующий вопрос. Адаптер Core WRITE подтверждает admission; durable BLE ACK отдельно проверяет production runtime suite. Физические RF/GPIO/NVS этим стендом не измеряются.
