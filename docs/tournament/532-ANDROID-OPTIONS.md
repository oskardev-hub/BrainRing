# Android 532: карта действующих экранов и опций

Проверка ведётся по production-коду, унаследованному от 531, и требованиям `docs/development/BRAINRING_WORK_REQUIREMENTS.md` / Work ADR. Это матрица поведения, а не утверждение о проверке на физическом оборудовании. Статус исполняемых тестов и оставшиеся ограничения приведены ниже. Исходники Java находятся в `source/arena02/android/src/com/quizbuzzer/kolyademo/`.

## Общий контракт

Лампа владеет подключённой игрой и настройками оборудования. Телефон хранит подтверждённый кэш, локальные заметки и отдельную тренировку. Постановка пакета в очередь не равна сохранению. Для новых редакторов света ожидаются соответствующий ACK и свежий readback; для WLED первая половина `0x49` лишь подготавливает данные, а `0x4a` завершает сохранение. ACK настроек лампы выдаётся после успешной durable-записи с проверкой чтением. Отмена/ошибка не должны публиковать черновик как подтверждённое состояние.

`MainActivity` получает единственный транспорт через `SessionRepository.Lease`. Источник UI — `ControllerSnapshot`, `ControllerEvents`, `TeamRosterState`. `MiniBle`/`BleTransactions` сериализуют GATT, ACK, повторы, проверки последовательности и восстановление. Смена поколения BLE делает старый редактор/импорт недействительным; изменение на другой лампе требует повторного открытия. Фон приложения не ставит подключённую игру на паузу. Локальная тренировка при уходе в фон приостанавливается.

## Навигация, запуск и подключение

| Экран / действие | UI → обработчик / транспорт | Подтверждение, сохранение, отказ |
|---|---|---|
| Первый запуск / «Підключити пристрій» | `DeviceScreen.connectionView` → `startMiniScan` → `SessionRepository.scan` | Android 6–11: location для BLE scan; Android 12+: Nearby devices. Отказ объясняется и даёт системные настройки. Нет автоматического изменения игры. |
| Bluetooth выключен | `ACTION_REQUEST_ENABLE`, request 82 | После успешного результата повторяется поиск; отказ показан, очереди установки не запускаются. |
| Автопоиск при первом запуске | `MainActivity.autoConnectOnLaunch` | Только foreground, уже выданные разрешения, включённый Bluetooth, отсутствующее активное соединение/тренировка. Один контроллер выбирается автоматически, несколько — списком. |
| Запомненный контроллер | `rememberConnected`, `reconnectSaved` | Адрес запоминается после готовой синхронизированной сессии; ручное отключение не переоткрывает соединение. |
| Повтор соединения | `DeviceScreen.miniOptions` → `restartConnection` | Старый GATT закрывается, выполняется новое соединение и полное чтение. Старые callbacks отбрасываются по сессии. |
| Другой контроллер | Явное отключение → scan → выбор | Не переносит старые команды и локальную игру на новую лампу. Редакторы аппаратных параметров проверяют поколение. |
| Отмена подключения / отключение | `disconnectByUser` | Снимает pending scan/reconnect, останавливает относящиеся к соединению transfer-состояния; игра на лампе автономна. |
| Возврат из фона / пересоздание Activity | `resume/pause/detachUi`, `ConnectionService` | Сессия переиспользуется через lease. GATT-deadline приостановлен в фоне; возврат читает реальное состояние. Пакеты старой Activity не управляют новой. |
| Нижняя навигация | Игра / Команды / Настройки; история — отдельная страница | Восстанавливаются страница/секция/scroll. Несохранённые игровые правила обрабатываются в игровом разделе. |
| Настройки: Игра / Устройство / Как играть | `SettingsScreen.settingsView` | Игровые параметры отдельно от оборудования и справки. |
| «Тренування без контролера» | Welcome → `MainActivity.trainingOptions` → `QuizGameScreen` | Отдельный local rehearsal, явный вход, импорт/экспорт и хранение описаны в игровой матрице. |
| Справка и DEBUG | `DeviceScreen.guide`, `KnowledgeBase`, `SettingsScreen.showDebug` | Справка без управляющих пакетов. DEBUG читает BRD1 при MTU ≥247; копирование — только явной кнопкой. Ошибка/недоступность не меняет игру. |

## Wi-Fi лампы

Реальный путь: Настройки → Устройство → Wi-Fi → `WifiScreen`; пакеты `0x66`, ответы `0x67`, модель `WifiSettings`. Пароль не сохраняется в preferences телефона.

| Опция | Запрос | Readback / ошибка |
|---|---|---|
| Текущий статус | op0; polling только foreground и свободного BLE | Disabled / idle / joining / online / failed / scanning, IP, RSSI, шаг подключения, причина. Capability по реальному `FirmwareVersion.build`, включая ACCESS_USB. |
| Поиск 2,4 ГГц | op5, затем op6 частями | Generation scan, deadline, до 8 результатов; сбор полных SSID, дедупликация по имени, сортировка по RSSI. Прерванный игрой scan имеет отдельное сообщение. |
| Сохранённый SSID | op7, три фрагмента | Не подставляется как окончательный до всех частей. Пароль readback не выдаётся. |
| Выбор защищённой сети | Отдельный парольный диалог → `WifiSettings.save` | Проверка SSID/пароля до очереди; password dialog остаётся при ошибке. |
| Скрытая сеть | Ручные SSID/пароль, «Підключатися до роутера» | op1–3, chunking; успешность только после ACK очереди, совпадения SSID и enabled в свежем статусе. |
| Открытая сеть | Явное «Мережа без пароля» | Не трактует случайный пустой пароль как открытую сеть. |
| Показать пароль | Локальное изменение отображения | Нет отдельной отправки; autofill отключён. При успехе/закрытии очищаются поля. |
| Повторить подключение | op8 enabled1 | Использует сохранённый на лампе пароль. Неверные credentials/переговоры и отсутствие DHCP различаются, когда прошивка сообщает шаг. |
| Изменить пароль | Новый ввод → save | Не заменяет пароль пустой строкой без явной открытой сети. |
| Отключить Wi-Fi | op8 enabled0 | Игра и BLE продолжаются; подтверждение enabled0. |
| Забыть сеть | Подтверждение → op4 | Подтверждение пустого SSID и enabled0. Ошибка хранения/отказ прошивки оставляет введённые значения для исправления. |
| Доступ компьютера | Переход в `ArenaScreen` | LAN URL и разрешение доступа относятся к разделу Arena, не к паролю Wi-Fi. |
| Соединение потеряно во время ввода | Generation guard во всех send/receive | Старый пароль/черновик не отправится другой BLE-сессии; требуется повторно открыть Wi-Fi. |

## Радиокнопки и проводные входы

`WirelessScreen` → `WirelessProtocol`, запрос `0x6a`, ответы roster `0x6b`, options `0x6d`, stage style `0x6e`, версии `0x72`. Привязки и параметры сохраняет лампа; сама кнопка применяет их после следующего радиообмена.

| Опция | Packet / значения | Подтверждение / ограничения |
|---|---|---|
| Список кнопок / обновить | op0 | Цикл до 128 слотов, bounded ожидание; возраст данных явно показан. Не выдаёт старый cached status за online. |
| Роль / добавить / заменить | op1, slot или 255, team0…31/host32 | Действующая привязка проверяется по MAC+BLE generation. При изменении состава список ролей нужно открыть заново. |
| Отменить привязку | op2 | State readback: pairing / success / timeout / persistence error / cancelled / unbound. |
| Отвязать | Подтверждение → op3 | Проверка выбранной кнопки повторяется в финальном callback; новый occupant того же слота не удаляется старым диалогом. |
| Режим входов | op7: wired1 / wireless2 | Только две реально поддерживаемые опции. Старый «Auto0» не представлен как рабочая функция. |
| Прочитать параметры кнопки | op6 | Не открывает редактирование до ответа; timeout предлагает разбудить кнопку. |
| Enable / idle / press / blocked effects | op4,13 байт профиля | Эффекты 0…7 или 0…12 согласно версиям лампы и выбранной кнопки; matching readback перед закрытием. |
| Яркость / скорость / длительность | op4 | Для актуальных fixed-brightness кнопок явно показаны игровой 20% / Eco0%; старый регулируемый профиль сохраняет свой предел. Speed/duration минимум 1. |
| Подтяжка входа радиокнопки | op4: pull-up1 / pull-down2 / disabled3 | Gate по обеим версиям и MAC. Нет ложного включения функции по чужой версии слота. |
| Сон | op4: timeout5/10 секунд | Текст объясняет поведение во время игры, связь и защиту аккумулятора. Физические токи/пороговые измерения требуют bench. |
| HEX блокировки | op4 RGB | Шесть hex-символов; ошибка остаётся в поле. |
| Эффект для 16 игровых этапов | op12 read / op11 write | Enable override, effect, brightness, speed, duration, RGB. Matching style readback, MAC+generation, timeout; readback означает сохранение на лампе, не мгновенную доставку спящей кнопке. |
| Версия / батарея / Eco / сон | roster + version | При старых данных «последние данные»/unknown; не обещает точный процент от напряжения. |
| Диагностика кнопки | op15 + BRD1 read | Только доступная capability; bounded capture, не тест нажатия и не изменение игры. |
| Подтяжка проводных входов лампы | op14 read / op13 write, token | GPIO8/9/6/7/2, LOW press; disabled / 3,3 В pull-up. Matching token+mode, persistence/rejection codes, retry bounded; capability build≥2160041 по действительным строкам. |

## Команды

| Опция | Команда | Поведение |
|---|---|---|
| Название | `0x4e` chunked UTF-8 через `TeamNames` | Ограничения длины/UTF-8 до отправки. В suite-пути UI не меняет подтверждённое имя до readback; остаётся открыт при отказе/timeout. |
| Цвет | `0x6e` kind1 | Палитра, цветовой круг и точный #RRGGBB. В suite-пути ожидание подтверждённого roster, без широкого пакета игровых правил. |
| Участвует в игре | `0x6e` kind1 | Хотя бы одна активная команда при редактировании. Стадия разрешается firmware; для старого редактора/изменившейся команды guard. Arena start дополнительно требует минимум 2 активных в пульте. |
| Две команды финала | `0x6e` kind3,32-битная mask | Ровно 2, snapshot/roster подтверждает состав; UI не объявляет локальный черновик принятой командой. |
| Добавить команду | `0x6e` kind2,count | Состав обновляет authoritative count. Classic1…32; Arena2…12 и stage restrictions сохраняет firmware, без тихого усечения. |
| Удалить / drag to trash / accessibility action | `0x6e` kind4 или legacy count | `SessionRepository` связывает ожидаемое удаление с индексом/count/generation, применяет только подтверждённый roster. Ошибка привязок/стадии не уничтожает локальные данные. |
| Локальные блокировки/пропуск/±1 | Только rehearsal | Не открываются как самостоятельное управление физической игрой телефона. Local game persistence описана отдельно. |

### Граница совместимости со старыми контроллерами

Актуальная прошивка предоставляет suite roster и проходит подтверждаемый путь выше. В `TeamScreen` сохранены три ветви `!suiteSupported()` для старых контроллеров: выбор финалистов, цвет и имя/участие. Они используют прежний полный state-пакет и предварительно обновляют телефонный кэш. Это не тот же контракт, что у нового suite-редактора. Общий транспорт после обычного NACK и ошибки durable-записи теперь перечитывает authoritative конфигурацию на том же GATT; при невозможности чтения не сообщает успешное сохранение. Регрессии текущего продукта проверяют suite-путь, отдельно transport NACK/readback и прежние модельные ветви; физическая совместимость с ранними прошивками не заявляется.

## Свет и индикаторы

| Опция | Packet/API | Подтверждение / сохранение |
|---|---|---|
| Эффекты игры для 10 событий | Общий `EffectEditor(false)` | Копия черновика; только изменённые сцены → пары 0x49/0x4a. Не отправляет `state()` с чужими rules/цветами/mode. |
| Каталог / поиск WLED | `WledCatalog.ids`, metadata controls | Доступный каталог зависит от capability; видны только поддерживаемые controls. 2D и audio-simulation ограничения написаны в UI. |
| Speed/intensity/custom1/2/custom3 | profile0x49/0x4a | 0…255, custom3 0…31. Не смешиваются с классическими таймерами. |
| Яркость каждого профиля | profile brightness1…100 | Главный коэффициент классической лампы фиксирован 100; это рабочая яркость конкретного эффекта. |
| Автоматический цвет события/команды / RGB1…3 | profile + colour picker/HEX | Sentinel0 только для автоматического цвета события; точный RGB проверяется. |
| Palette / reverse / mirror / options | 0x4a и flags0x49 | Полная новая пара staging+commit даже для изменений только extra controls. |
| Default текущего эффекта | Локальная копия defaults | Применяется только после Save; отмена не отправляет команду. |
| Обычный светильник | Новый доступный пункт Устройство → «Світильник · WLED» | Ранее `LampScreen.show()` не вызывался действующей навигацией. Теперь профиль можно открыть без неявного запуска лампы. |
| On/off, cycle, interval5…120 с | `0x48` параметры с сохранением текущего mode | Не переключает Arena в lamp mode при сохранении профиля. Cycle реально выполняется лампой, не таймером телефона. |
| Явный режим светильника | Отдельная кнопка + подтверждение →0x48 mode1 | Нужен ACK и mode snapshot. Активная Arena отказывает; нет optimistic local success. |
| «До гри» | `returnToQuiz`, scoped handshake/readback | Использует общий подтверждаемый возврат, не голый `lampCommand(false)`. |
| Подтверждение WLED | `DeviceSettingsRequest` | Durable ACK полного изменения → отдельный свежий 0x4b и при необходимости 0x48. Timeout/NACK сохраняет редактор. Кэш записывается по readback. |
| Играющие индикаторы команд | `IndicatorSettingsEditor` | Effect0…2,speed1…100,master100. Новая capability `wiredIndicatorSettings:1`+READ characteristic0x23. |
| Безопасный indicator write | RX0x74 v4 format1; p3effect,p4speed,p5=100; READ0x74 | Не содержит score/rules/roster. Matching ACK+fresh readback. Legacy fallback только для classic raw0x47 с points>0; Arena предлагает обновление. |
| Arena native hydration | Incoming0x46 seconds3…4 и 0x47 points0 | Это реальный внутренний readback Arena, не новый диапазон Classic UI. Ранее штатная синхронизация отвергала такую конфигурацию. |

## Звук

`SoundUi` → `0x60`, ответы `0x61`; события 16, upload mono unsigned PCM8kHz до 24000samples. `SoundImport` ограничивает декодирование тремя секундами/15 секундным deadline, `SoundPcm` готовит выбранный отрезок.

| Опция | Команда | Readback / отказ |
|---|---|---|
| Открыть / перечитать | op5 | Первое сохранение, test, import/delete недоступны до свежего чтения именно текущей BLE-сессии. Defaults больше не могут затереть реальную конфигурацию быстрым нажатием Save. |
| Enable / громкость 0…100 | op0 | Глобальный черновик не сбрасывается произвольным readback во время редактирования. |
| Событие / silent,default,file | op0 event+mode | Выбор события сохраняет несохранённые mode drafts; file mode требует реально существующий файл. |
| Save | op0 + status/readback | UI ждёт освобождения ACK-очереди и совпадающего ответа, не показывает «сохранено» в момент enqueue. |
| Прослушать на лампе | Save→op6 event | Очередь сохраняет порядок; отказ конфигурации прекращает связанные audio-команды. Тест не воспроизводится телефоном. |
| Выбор файла | `ACTION_OPEN_DOCUMENT audio/*`, request73 | Недоступный picker обрабатывается. Cancel очищает pending intent. Результат связан с BLE generation и не отправляется новой лампе. |
| Длительность 100…3000 мс | Локальная подготовка PCM | До передачи; ограниченный worker. |
| Upload | op1 begin + op2 chunks + op3 finish, CRC32 | Прогресс подтверждённых блоков; ошибка/потеря связи требует явного повтора, не автозагрузки в другую сессию. |
| Cancel | token отмены decoder + interrupt; op4 transfer cancel | Даже decoder, завершившийся после cancel, не начинает upload. |
| Удаление файла | Подтверждение →op7 event | Повторная проверка сессии в confirm callback; live fileMask/readback отражает результат. |
| Закрытие Activity | cancel import worker, удалить callbacks | Завершившийся поздно decoder не меняет уничтоженный экран. Уже принятая лампой операция остаётся ответственностью transport. |

## MagicQ / Art-Net

`ArtNetScreen` → `0x64`, ответы `0x65`, `ArtNetSettings`. Состояние лампы не равно доказанной доставке света в MagicQ: это явно указано на экране.

| Опция | Команда | Readback / ограничения |
|---|---|---|
| Initial read / refresh | op0 indices255,254,0…15 | Save доступен после global+RGB, event edit после нужного event. Refresh явно отбрасывает локальный черновик. |
| Enable, target IPv4, unicast/broadcast | op1 | Проверка IPv4; unicast выбранный ПК / broadcast текущая LAN. Нет мнимого ArtPoll discovery. |
| Universe0…32767 | op1 | Тот же Universe задаётся в MagicQ. |
| RGB fixtures1…165 | op1 with markerA5, read254 | RGB начинается с channel17; совпадающие global+RGB readback и ACK перед success. |
| Pulse50…5000 мс | op1 | Не задержка RGB, а длина сигнала события. |
| Event channel0…512,value0…255,pulse/hold | op2 | Channel0 выключает; перекрытие RGB запрещено. Рекомендуются 1…16; прошивка сохраняет собственные ограничения стадии. |
| Название сцены | Локальная заметка preferences | Не команда MagicQ; сохраняется только после подтверждения соответствующего event mapping. |
| Test saved event / clear outputs | op3 /op4 | Не меняет игру, счёт или правила. Тестирует сохранённую mapping. |
| Save while status arrives | Global/event drafts и pending packets | Несовпадающий или пришедший до ACK readback не подменяет черновик и не объявляет success. NACK/timeout сохраняют введённые значения. |
| Background/session change | Foreground polling + generation guard | Не накапливает initial-read запросы в фоне; новый контроллер требует нового редактора. |

## Игровые экраны, Arena, история и обновления

Отдельная подробная матрица: [532-ANDROID-GAME-OPERATIONS.md](532-ANDROID-GAME-OPERATIONS.md). Покрывает Classic rules, тренировку/import/export, Arena chooser/console, историю/undo, results и все update/maintenance/recovery ветки. Обе матрицы вместе составляют inventory Android, а не две альтернативные реализации.

## Проверки и границы

Финальный запуск 532 завершён на замороженных production-исходниках: **632 уникальных UI-вызова, 0 ошибок**, и **60/60 JVM-программ**. Полный набор из 78 runnable-классов дал **622/622 PASS** на реальных Robolectric runtime SDK 23/26/32/35/36; отдельный запуск `ActivityModernTest` и `BleFrameworkContractTest` на настоящем SDK 37 дал **10/10 PASS**. Между этими итоговыми группами нет пересечения по SDK. Compile API 37 и runtime SDK учитываются отдельно; унаследованные результаты 531 не включены в эти числа.

Обе интеграции с внешними процессами кнопок и лампы включены в 622 и прошли: каждая передала 20 реальных радио-кадров через текущие production-исходники. Их SDK/GPIO/NVS адаптеры остаются симуляцией окружения. Целевые regressions также проверяют настоящие Arena config bytes, отсутствие широкого settings-пакета при WLED save, ACK+readback, indicator contract, audio readiness/cancel/reconnect, stale role/unbind, Art-Net event-draft после старого ответа и team edit до readback. Отдельные отрицательные проверки доказывают, что storage NACK не превращается в успех при совпадающем ответе из RAM, а подключённые игровые правила остаются отдельным черновиком до подтверждённого чтения контроллера.

Свежие resources/production Java/D8/alignment собраны с настоящим API 37. SHA всех 134 Java-файлов совпадают между финальным APK и манифестами двух UI-запусков; SHA тестовых исходников также проверены после завершения. Итоговый `BrainRing_Android_0.4.0_532_UNSIGNED-NOT-INSTALLABLE.apk` имеет размер 558333 байта и SHA256 `c3e4cbacdedd2284c8782c141695a60ef57019358f73019afee34201dbe0baa0`. Это **неподписанный, неустановочный артефакт проверки сборки**; он не заменяет обновление с действующим сертификатом. Android assets побайтно соответствуют финальному canonical web, `OperatorPages.cpp` SHA256 `e70f713a8a0ba25e575bfca126606e8bb8302c831b310b5b60cd52cc71970f54`.

Физическая проверка необходима для BLE/OEM background, радио 128 кнопок, GPIO pullups, реального звука/усилителя, цвета/геометрии ленты, MagicQ/UDP и подключения к venue router. Установочный APK с прежней подписью остаётся отдельным release gate; успешный Java/UI тест подпись и установку не заменяет. Auto input0 не добавлен: текущая прошивка не поддерживает такой режим. Яркость игровых радиокнопок 20% / Eco0 и общий master100 не заменены выдуманными регулируемыми параметрами.


### Воспроизводимый полный запуск UI

`run-ui-checks.py --list` показывает все runnable-классы, включая унаследованные тесты. `--all` или `BR_TESTS=all` выбирает полный набор; обычный default остаётся коротким историческим smoke-набором. Runner сохраняет `ui-checks-manifest.json` (классы, зависимости, compile/resource APK, runtime SDK filter) и `ui-checks-command.json` с точной командой JUnit. `BR_UI_BUILD_DIR` отделяет классы и результаты каждого запуска, поэтому параллельные группы не перезаписывают друг друга.

Проверенная матрица использует две официальные версии Robolectric: 4.16.1 для SDK 23/26/32/35/36 и 4.18.1 для SDK 37. У 4.16.1 нет API 37; у 4.18.1 уже нет API 23. SDK не подменяется другим номером. Зависимости и instrumented Android JAR должны быть предварительно установлены в соответствующие каталоги. `ui-checks-manifest.json` фиксирует точные исходники, зависимости, resource APK и native fixture, а `ui-checks-command.json` позволяет повторить соответствующий запуск. Итоговые журналы называются `ui-532-all.log`, `ui-532-sdk37.log` и `jvm-532-release.log`; сводка — `532-android-validation-summary.json`.

```sh
# Сначала из корня репозитория собрать настоящие native peers:
python tools/build-native-ui-bridge.py /path/to/native-lab --ubsan
python tests/native_ui_bridge_test.py /path/to/native-lab

# Затем в source/arena02/android, с подготовленными публичными SDK/dependencies:
BR_TESTS=all BR_TEST_SDKS=23,26,32,35,36 \
  BR_TEST_DEPS=/path/to/robolectric-4.16.1-deps \
  BR_RUNTIME_DIR=/path/to/robolectric-4.16.1-runtime \
  BR_COMPILE_API=/path/to/android-37.jar \
  BR_RESOURCE_APK=/path/to/current-532-base.apk \
  BR_UI_BUILD_DIR=/path/to/ui-all \
  BR_SIGNED_FIXTURE=/path/to/BrainRing_2160037_SIGNED_ARCHIVE.brota \
  BR_VIRTUAL_LAB=/path/to/native-lab python run-ui-checks.py

BR_TESTS=ActivityModernTest,BleFrameworkContractTest BR_TEST_SDKS=37 \
  BR_TEST_DEPS=/path/to/robolectric-4.18.1-deps \
  BR_RUNTIME_DIR=/path/to/robolectric-4.18.1-runtime \
  BR_COMPILE_API=/path/to/android-37.jar \
  BR_RESOURCE_APK=/path/to/current-532-base.apk \
  BR_UI_BUILD_DIR=/path/to/ui-modern python run-ui-checks.py
```

`BR_SIGNED_FIXTURE` — исторический публичный подписанный пакет с закреплённым SHA256; production ECDSA и хеши образов проверяются настоящим кодом. Это не новый образ и не источник закрытого ключа. `BR_VIRTUAL_LAB` нужен двум трёхкомпонентным интеграционным тестам: `tools/build-native-ui-bridge.py` собирает настоящие текущие исходники лампы и кнопок в `tests/lamp_bridge` и `tests/sender`; их отсутствие — явная ошибка prerequisite, не скрытый skip и не замена Android-моделью. Границы SDK/NVS/GPIO адаптеров и проверяемого durable ACK описаны в `tests/native-ui/README.md`. Trace наблюдателя пишется в `BR_PREVIEW_DIR`.

Для GATT unit/integration UI тестов `ReadableGattShadow` моделирует только принятие read-запроса платформой, поскольку базовый Robolectric не реализует `BluetoothGatt.readCharacteristic`. Ответ затем явно поступает через production callback при реально открытом read gate. Это проверка жизненного цикла/очередей, не доказательство работы физического радио.
