# Турнирные проверки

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
```

`node` должен быть в PATH. Если Playwright установлен вне дерева проекта, задайте `NODE_PATH` на каталог `node_modules`, содержащий пакет `playwright`. `BR_CHROMIUM` указывает на совместимый исполняемый Chromium/Chrome Headless Shell. Когда используется штатная установка Playwright без этого переопределения, нужен подходящий `PLAYWRIGHT_BROWSERS_PATH` или обычный установленный кэш Playwright. Используйте браузер, установленный штатным установщиком соответствующей версии Playwright; прав чужого кэша менять не требуется.

```sh
python3 scripts/check-tournament.py --group browser --jobs 1 \
  --output reports/tournament-browser
```

Раннер сам создаёт две автономные страницы через канонический `operator_web_build.read_page`, включая season.js. Передавать модели необработанный `web/operator` не нужно: её небольшой HTTP-сервер не обслуживает отдельный season.js. Android использует тот же источник страниц через штатный export.

В браузерную группу входят четыре настоящих сценария:

- `operator_keyboard.e2e.cjs`: модальное окно проектора, SELECT и однократная команда с кнопки в фокусе.
- `operator_media_test.cjs`: File/IndexedDB/BroadcastChannel, подтверждение показа изображения, две вкладки, передача владения, reload, смена вопроса/экрана и очистка.
- `operator_confirmation_scope.cjs`: два пульта; старое подтверждение не применяется к новому вопросу или этапу.
- `operator_poll_race.cjs`: задержанные GET/POST, оба порядка ответов, потерянный ответ без повтора команды и последующий счёт.

По умолчанию сценарии используют разные loopback-порты. Если явно задан единый `BR_SIM_PORT`, раннер выполняет их последовательно. Логи каждого сценария и `results.json` сохраняются в выбранном каталоге отчёта.

Эта модель исполняет настоящий ControllerCore/OperatorApi, но не моделирует физическое BLE, радио, flash или роутер. Android JVM/UI, сборки устройств, перенос медиадокументов из настоящего Android provider, внешний экран/звук и репетиция с оборудованием остаются отдельными проверками.
