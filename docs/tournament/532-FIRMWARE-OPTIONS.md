# Firmware 532: действующие команды, настройки и подтверждение результата

Дата сверки: 2026-12-10. Это карта исполняемого кода кандидата 532 / 2160049, а не обещание физической приёмки. Android описан отдельно в [532-ANDROID-OPTIONS.md](532-ANDROID-OPTIONS.md), игровые экраны — в [532-ANDROID-GAME-OPERATIONS.md](532-ANDROID-GAME-OPERATIONS.md). Настоящий документ фиксирует сторону контроллера, включая ограничения, которые клиент обязан учитывать.

В таблицах **R** — `source/arena02/firmware/BrainRing/src/runtime/`, **C** — `source/arena02/firmware/WirelessCommon/`. Пути тестов приведены в разделе проверки. Формат BLE 4, последовательность, checksum, существующие UUID и signed OTA сохранены. Обычные настройки и игровая сессия не меняют managed checkpoint ABI в этом проходе.

## 1. Владелец состояния и значение ACK

Авторитет игры — лампа. Android и браузер отправляют команды и отображают подтверждённое состояние. Отключение телефона не останавливает автономную игру, таймеры, радио, свет или звук. Для Classic действие связывается с текущим вопросом/командой/фазой; Arena дополнительно проверяет свою revision. Глобальные экранные действия не должны превращаться в игровые переходы.

Обычный BLE пакет — 20 байт: opcode, версия 4, payload, sequence LE16 в байтах 17–18, XOR в байте 19. Проверяются текущая BLE epoch, подписка/владение и порядок. Core/game receipt и вспомогательная очередь настроек — разные протоколы: нельзя считать любой вспомогательный ACK бессрочной игровой квитанцией после reboot.

| Изменение | Когда его можно считать принятым | Readback и восстановление |
|---|---|---|
| Core, правила, команды, имена, цвета, WLED, новый `0x74` | `SettingsRuntime` посылает ожидающий ACK после проверенной записи общей сессии; не после одного изменения RAM | `SessionProgress` содержит настройки, весь roster, Classic/receipt/journal и Arena; одна CRC/generation выбирает целый снимок |
| `0x49` — первая половина WLED | ACK подтверждает только staging; изменение ещё не сохранено | Завершить `0x4a`, дождаться его ACK и свежего `0x4b`; disconnect удаляет незавершённый draft |
| Wi-Fi commit / forget / enable | Immutable `SettingsWork` записан и прочитан обратно, затем применён; ACK привязан к исходной epoch | 104-байтный `WifiConfig`; restart/rejoin после успеха; пароль не возвращается |
| Звук / Art-Net / одиночная radio-настройка | Handler проверил запись и readback собственного хранилища | Следом читать соответствующий `0x61`, `0x65`, `0x6d`, `0x6e`, `0x6f` |
| Radio `0x6a:4`: основные параметры + подтяжка | **Одна подтверждённая запись журнала BOP1** содержит полный целевой набор, слот и MAC | RAM/readback сразу показывают целевой набор. Старые два ключа дописываются идемпотентно; reboot повторяет незавершённый перенос |
| Параметры физической беспроводной кнопки | ACK лампы означает сохранённую конфигурацию лампы | `configConfirmed` в radio status — отдельное подтверждение digest от самой кнопки; offline-кнопка применит сохранённое при связи |
| Preview / scan / pairing / check | ACK означает принятие действия | Завершение и результат подтверждаются состоянием; ACK не означает, что сеть найдена, физическая кнопка привязалась или звук уже воспроизведён |

Клиентское окно сохранения ждёт matching ACK и свежий matching readback. Поздний кадр другой операции или предыдущей BLE epoch не является подтверждением нового draft.

**Стабильная Core-фаза** для настроек, требующих паузы: чтение `0`, результат `4`, финал `7`, либо режим светильника. Это не равно разрешению Classic менять правила Arena: дополнительный owner guard действует и в Arena Setup. `managedHeld` блокирует обычные управляющие пакеты; остаётся предусмотренное read-only исключение `0x62:0`. Radio/Wi-Fi также соблюдают координатор транспорта и maintenance leases.

## 2. Core, аппаратные параметры и свет

Основные источники: `R/ControllerProtocol.h`, `R/BleServer.cpp`, `R/ControllerCore.h`, `R/EffectProfile.h`, `R/RuntimeLoop.cpp`, `R/SettingsRuntime.cpp`.

| Пакет / опция | Допустимые значения и эффект | Ограничение / чтение |
|---|---|---|
| `0x43` | RGB24 первых четырёх команд | Для всех 32 команд есть `0x6e:1`; цвет не сбрасывает историю счёта |
| `0x46`, 10 старых эффектов | ID `0…219`; скорость `1…100`; brightness legacy `20…100`, действующий master нормализован к `100` | Во время вопроса можно менять только presentation, сохраняя wait/answer/autoAdvance; в Arena то же правило действует **на всех стадиях**, включая Setup |
| `0x46`, Classic таймеры | Ожидание `0…120` с; ответ `0` либо `5…300` с; autoAdvance — bit7 speed | Изменение игровых полей только в стабильном Classic. Readback Arena может законно содержать ответ `3`/`4` с: это настройка Arena, не допустимый Classic write |
| `0x47`, Classic правила | Попытки `0…255` (`0` без лимита); очередь bool; wrongMode `0/1`; цена ответа `1…20`; штраф `0…20`; максимум вопросов `0…500`; цель `0…9999` | Игровые изменения только в стабильном Classic; **весь mixed пакет запрещён при активной Arena**. Readback Arena имеет `points=0`, его нельзя отправлять обратно как Classic rules |
| `0x47`, участие/фальстарт | Первые четыре бита activeMask; нельзя выключить последнюю активную команду; falseStart flags `0…3`, штраф `1…20` | Полная 32-битная маска — `0x6e:3`; структурные изменения запрещены после Arena Setup |
| `0x47`, старые индикаторы | Эффект `0…2`, скорость `1…100` (legacy `0→45`), brightness фактически `100` | Совместимость для старого Classic клиента. Новый UI использует отдельный `0x74` |
| **`0x74`**, wired indicator | Format `1`, effect `0…2`, speed `1…100`, brightness **100**; reserved bytes `6…16=0` | Независим от очков, маски, фаз и таймеров. Работает во время ответа Arena без смены game generation; durable ACK |
| `0x48`, светильник | Mode/on bool, effect `0…219`, brightness `1…100`, speed `1…100`, cycle bool, interval `5…120` с, два RGB24 | Явный переход в Lamp только из стабильного Classic и после `a_exit`. Сохранение неактивного Lamp preset с mode=false разрешено без остановки игры. Cycle/interval реально обрабатываются Core.tick |
| `0x49`, WLED main | Scene `0…10`, FX `<220` кроме `53,142,169,170,171`; speed/intensity `0…255`; brightness `1…100`; flags `0…7`; три RGB24 | Первая половина draft. Выбор профиля не означает включение Lamp |
| `0x4a`, WLED extra | Тот же scene/FX; palette `0…71`; c1/c2 `0…255`; c3 `0…31`; options `0…7` | Атомарно завершает main; extra без draft допустим только для того же уже сохранённого FX. Клиент посылает обе половины для каждой изменённой сцены |
| `0x4b` read | Полный снимок 11 профилей, 222 байта | Читать после ACK; нельзя считать локально выбранный palette/options сохранённым до этого |
| `0x4c` | LED pin `10` или `48`; count `1…2048`, для pin48 только `1`; порядок RGB/GRB `0/1` | Меняет только аппаратные поля. Остальные legacy поля MiniState не являются разрешением переписать игру |

Новый индикаторный READ UUID: `91510023-19aa-4410-b503-74da6065c010`. Он возвращает `0x74` с sequence0 и checksum. Metadata `wiredIndicatorSettings:1` публикуется только при создании характеристики. Клиент проверяет capability и characteristic; старый клиент сохраняет старый `0x47` контракт. Размер metadata с текущим release, максимальным IPv4 и обоими uint32 diagnostic полями — до 448 байт, ниже ограничения 512 байт Android parser.

Яркость игрового света регулируется WLED профилем сцены. Фиксированный master100 и ограниченная яркость определённых сборок физических кнопок — разные уровни; нельзя добавлять общий процент, который renderer затем игнорирует.

## 3. Команды, команды участников и счёт

Источники: `R/ControllerProtocol.h`, `R/TeamRuntime.cpp`, `R/ClassicOperator.h`, `R/CommandIngress.h`, `R/ScoreHistoryWire.h`.

| Пакет / команда | Поведение | Дополнительные условия |
|---|---|---|
| `0x4e` | Имя: до96 UTF-8 байт и до24 codepoints, ordered chunks по12 байт | Меняется только после последнего валидного chunk. Rename сохраняет счёт и journal. Поток `0x71` обновляет уже подключённый телефон и начинает имя заново при rename посреди передачи |
| `0x6e:0` | Запрос team info | `0x70`/`0x71`; индекс должен существовать |
| `0x6e:1` | Цвет RGB24 + active bool одной команды | Последняя активная команда не отключается. После Arena Setup active должен остаться прежним; цвет можно менять |
| `0x6e:2` | Resize `1…32` Classic, `2…12` Arena Setup | Только стабильная фаза; radio bindings не должны ссылаться на удаляемые команды; никакого молчаливого урезания 32→12 |
| `0x6e:3` | 32-битная ненулевая activeMask в пределах roster | Стабильная фаза, Arena только Setup |
| `0x6e:4` | Удаление по индексу с ожидаемым teamCount | Нельзя удалить последнюю команду Classic/уменьшить Arena ниже2; нельзя сдвинуть действующую radio-привязку |
| `0x55:0/1` | Short/long контекстное действие ведущего | Classic phase dispatch; Arena допускает только действия текущего Live вопроса. Hint wait не превращается в Next, а long hold не завершает турнир |
| `0x55:2` | Симуляция team press | Только Mini pin48, существующая команда и разрешённая текущая фаза; не общий обход физических входов |
| `0x55:3/5/6/7` | Restart / Finish / Skip / Undo | Scope/owner/фаза проверяются. Arena закрывается через Arena coordinator; Undo только допустимая последняя score-компенсация |
| `0x55:4` | Remote enable bool | Подключение UI не даёт ему право воспроизводить старую игру поверх лампы |
| `0x53` read | Старые четыре signed16 score, question | Значения ограничены до signed16 без wrap; packet layout сохранён |
| `0x73` notification | Четыре LE signed32, marker18=1 | Initial subscribe/reconnect и повторное обновление восстанавливают полный счёт после пропущенного notify |
| `0x70` notification | Каждый участник: full signed32, marker18=1, цвет/active/attempt/очередь/фаза | До32 команд; signed16 legacy часть также сохранена |
| Private score history | BJ2: 270 байт, entry16; BJ1 читается миграторами | Последние16 score entries; Undo не откатывает карточки, порядок вопросов, таймер или весь матч. Old UDP history v1 не изображает широкий delta неверным signed16 |

Авторитетный счёт и delta: `−2147483647…2147483647`; операции проверяют 64-битный промежуточный результат **до** изменения состояния. `INT_MIN` исключён для обратимой компенсации. Стандартный полный Arena может законно достигать163200, поэтому старое ограничение9999/32767 нельзя использовать в новой authoritative модели. Ручная корректировка также сохраняется вместе с receipt и журналом.

## 4. Проводные и беспроводные кнопки

Источники: `R/WirelessRuntime.cpp`, `R/WirelessOptionsTransaction.h`, `R/WiredPull.h`, `C/ButtonOptions.h`, `C/ButtonEffects.h`, `C/GameIndicator.h`, `C/ButtonRoster.h`, production `WirelessButtons/src/main.cpp`.

| `0x6a` op | Настройка / действие | Значения, результат и ограничения |
|---|---|---|
| `0` | Статус слота | `0…127`; MAC, role, online, battery age, power/config flags; отдельный `0x72` содержит release/boot/age |
| `1` | Начать pairing | Slot `0…127` или `255` auto; role `0…teamCount−1` либо HOST32; только стабильная фаза; окно30 с и текущая epoch |
| `2` | Отменить pairing | Сбрасывает token; допустимо и при ожидающем переносе options journal |
| `3` | Unbind | Только стабильная фаза; проверенная roster запись до замены RAM; сбрасывает telemetry/hold. Во время pending options запрещено |
| `4` | Основные13 байт options | Enable bool; idle/press/blocked effects `0…12`; brightness `0…100`; speed `1…100`; duration `1…100` ×100мс; pull; wake/sleep bytes `5…255` с; blocked RGB24 |
| `4`, compatibility | Расширенные эффекты и pull | FX8…12 требуют подтверждённый button release≥2160028; изменение pull — ≥2160035. Pull0/1 нормализуется к PullUp1, PullDown2, PullOff3 |
| `4`, transaction | Slot appearance + physical pull | `opt<slot>` сохраняет legacy pull1, `p<MAC>` — физический pull. BOP1 журнал сохраняет обе идентичности, не меняет binding. Новая операция/pair/unpair/resize ждут flush; текущие запросы чтения разрешены |
| `5` | Legacy OTA wake | Только стабильная фаза, свежая батарея3600…4500мВ. Это не unsigned firmware upload и не замена signed updater |
| `6` | Read options | Bound slot, ответ `0x6d`, включая input mode; данные лампы доступны при offline кнопке |
| `7` | Источник входов | **1 wired / 2 wireless**. Auto0 не является действующим selectable mode и отклоняется; boot также нормализует старое0 к wireless2 |
| `8` | Legacy suite entry | Текущая production `startSuiteUpdate` возвращает false; новый UI не открывает устаревший unsigned маршрут |
| `9/10` | Запись/чтение трёх старых stage profiles | Reading/Waiting/Pressed, effect `0…12`, brightness `0…100`, speed/duration `1…100`, mirror bool; write stable, team-bound slot; `0x6f` readback |
| `11/12` | Запись/чтение16 stage styles | Override bool, effect `0…12`, brightness `0…100`, speed/duration `1…100`, RGB24. Team **и HOST**; marker/table version сохраняются; `0x6e` readback. Передача stage protocol требует button≥2160030 |
| `13/14` | Проводная GPIO pull write/read | `0 Off / 1 Up`; stable-only write; apply+storage с rollback при ошибке. Correlated `0x6b` содержит WiredPull marker и token |
| `15` | Сбор диагностики кнопки | Стабильная фаза, свежий bound/online button с нужной diagnostic release, отсутствие maintenance; ring/page export, не изменение gameplay |

Привязка подтверждается CLAIM, сохранённым roster и состоянием pairing, а не ACK команды1. Повторный CLAIM не вызывает второй press. Physical overflow отменяет неоднозначный batch/host gesture, требует отпускания перед новым игровым нажатием. Old boot/round/wake frames отсекаются.

BOP1 содержит25 байт payload (`magic/version`, pending, slot, MAC6, options13). Два `BRJ1` слота `op_tx0/op_tx1` по37 байт добавляют generation и CRC. Commitpoint — проверенный pending record; legacy записи и clear marker идут после него. При отказе replicas целевая RAM не откатывается и ACK не превращается в ложный reject. Boot применяет target поверх legacy и повторяет перенос; idle retry выполняется с интервалом не меньше1с. Если внешняя старая прошивка изменила roster, slot appearance остаётся у слота, pull у исходного MAC. Legacy записи читаются без нового журнала; partition не стирается. Неизвестный валидный journal format блокирует мутации вместо попытки истолковать его как новый формат.

В сборках кнопок с fixed-brightness telemetry общий brightness не является доступным регулятором: UI показывает действующее ограничение. Sleep/wake работают по фактическому игровому контексту и состоянию батареи; пользовательский timeout не отменяет защиту от критического разряда. Проверка GPIO, питания и реальной яркости остаётся физической приёмкой.

## 5. Wi-Fi, доступ браузера и сеть

Источники: `R/NetworkControl.cpp`, `R/WifiConfig.h`, `R/SettingsWork.h`, `R/RadioCoordinator.h`, `R/OperatorWeb.cpp`.

| `0x66` op | Поведение | Ограничения / подтверждение |
|---|---|---|
| `0` | Статус router/IP/error/scan | Публикуется собственный snapshot; не содержит пароль |
| `1/2/3` | Begin/chunk/commit Wi-Fi | SSID1…32 байта, пароль пустой либо8…63 байта или64 hex; chunks≤12, expected offset/epoch; upload timeout15с; стабильная фаза |
| `4` | Forget | Проверенная запись пустого config; после неё disconnect/restart |
| `5` | Scan | Stable, без конкурирующего upload/restart/scan/maintenance; максимум8 различных видимых SSID, сильнейшие; pending/error явные |
| `6` | Scan result chunks | Index в актуальном списке, part0…2; generation не смешивать между scan |
| `7` | Сохранённый SSID | Part0…2; пароль не читается |
| `8` | Enable/disable | Bool, stable, без scan; settings worker commit, затем изменение подключения |
| `9` | Browser access pages | Страницы0…3/служебные254/255; текущий код доступа/поступившие запросы |
| `10` | Решение browser access | Проверяется конкретный request ID и операция allow/deny; не общий обход авторизации |

Нормальный браузерный путь — существующая LAN организаторов, numeric IP и `brainring.local`, когда mDNS доступен. Сканирование и новая ассоциация не стартуют во время активного вопроса; уже установленная связь не выключается только из-за его начала. Maintenance управляет физическим радио/channel через RadioCoordinator. Недоступный mDNS не означает, что numeric IP не работает.

## 6. Звук

Источники: `R/AudioRuntime.cpp`, `R/SoundAudio.h`, `R/SoundProtocol.h`, `R/SoundCueRouting.h`.

| Пакет / op | Опция | Ограничение / результат |
|---|---|---|
| `0x60:0` | Enable, output pin, volume, mode одного события | Enable bool; volume0…100; event0…15; mode0 mute /1 builtin /2 clip; mode2 требует существующий файл; проверенная persist, rollback при отказе |
| Pins | PWM output | Только3,4,5,11,13…18,21,38…44,47; наличие/подключение усилителя проверяется на устройстве |
| `0x60:1/2/3` | Begin/data/commit clip | Mono unsigned PCM8kHz,1…24000байт (до3с); CRC32; sequential12-byte chunks; begin/commit только stable; temp/backup/rename, затем settings persist |
| `0x60:4` | Abort / stop | Удаляет незавершённый upload и останавливает звук; disconnect отменяет только принадлежащий телефону upload |
| `0x60:5` | Query | `0x61` config/file mask; read job может временно занимать общий audio buffer |
| `0x60:6` | Preview | Существующий event0…15, без активного upload; это явный пользовательский preview |
| `0x60:7` | Delete clip | Сохранение нового file mask/mode с восстановлением backup при отказе |
| `0x62:0` | Legacy startup/query | Только чтение, допустимое maintenance-исключение |
| `0x62:1/2` | Явно Quiz / Lamp, marker A5 | Только stable Classic, **не при Arena ownership**. Новый startup уже unlocked; это не скрытая активация продукта |

16 событий включают четыре winner группы: команды1/5/9… используют одну группу,2/6/10… следующую. Это реальный общий контракт Sound/Art-Net, а не обещание32 независимых клипов. Автоматические режимные/телефонные события12/13/15 заглушены звуковым routing; явный Preview остаётся возможен. Rename, WLED save и score correction не переигрывают winner/open/final sound. Реальная повторная попытка той же команды после verdict воспроизводит новое событие.

## 7. Art-Net и DMX

Источники: `R/ArtNetRuntime.cpp`, `R/ArtNetModel.h`, `R/ArtNetRgb.h`.

| `0x64` op | Опция | Диапазон / действие |
|---|---|---|
| `0` | Read global/event/fixtures | Index255 global,254 fixtures,0…15 event; `0x65` reply |
| `1` | Global output / route | Enable bool, targetIPv4 (первый октет1…223), universe0…32767, pulse50…5000мс, broadcast bool; optional markerA5 и fixtures1…165; live change разрешён, persist/readback до ACK |
| `2` | Event mapping | Event0…15; channel0 отключён либо1…512; value0…255; hold bool; write stable |
| `3` | Test event | Stable, enabled, mapped, online; использует сохранённое mapping, не меняет счёт |
| `4` | Очистить события | Очищает event queue/held DMX; continuous RGB остаётся отдельным выводом |

Это ArtDmx/UDP6454 на выбранный адрес или broadcast текущей подсети. Автоматический ArtPoll discovery не является действующей UI опцией. RGB fixtures используют каналы17…511; конфликт event mapping с ними отключает RGB и возвращает conflict state. Output cadence ограничен40Hz; неподтверждённая локальная отправка не уничтожает новый event преждевременно, просроченная очередь не проигрывается залпом. Maintenance очищает старые held cues. Winner routing охватывает все32 команды теми же четырьмя группами, что звук.

## 8. Web/Android Arena: полный действующий command surface

Источники: `R/OperatorApi.h`, `R/OperatorWeb.cpp`, `R/ArenaTournament.h`; актуальные страницы — `/arena/console`, `/arena/public`, API v2. Dormant generic JSONL editor/schema не заменяет этот исполняемый tournament engine.

| Команды | Действующий смысл / admission |
|---|---|
| `open`, `correct`, `wrong`, `next`, `skip`, `finish`, `restart`, `undo` | Classic действия с проверкой game context. При Arena только разрешённые Live действия проходят coordinator |
| `quiz`, `lamp` | Явная смена режима только при Arena Off; не маскирует сохранение пресета |
| `show_scores`, `hide_scores`, `screen_game`, `splash`, `audience` | Управление проекцией, не изменение вопроса/результата |
| `check_on`, `check_off` | Проверка кнопок только в стабильном контексте; завершается при игровом переходе; не начисляет очки |
| `a_enter`, `a_exit`, `a_defaults`, `a_start`, `a_restart` | Enter валидирует2…12 реальных команд; Defaults толькоSetup; Start дополнительно≥2active и согласованный board; Restart толькоFinal; revision не откатывается |
| `a_teams`, `a_team`, `a_cat`, `a_rules` | Roster/категории/структура толькоSetup; разрешённые live timers через `a_rules`; изменения сохраняются общей session |
| `a_chooser`, `a_pick`, `a_cancel` | Выбор active команды и несыгранной клетки текущего блока; отмена только подходящей ещё не начатой операции |
| `a_hint`, `a_close`, `a_pastor`, `a_extend` | Управление текущим видом вопроса; нельзя выдать hint после итогового award или открыть новый Core round в hint wait |
| `a_buy`, `a_use` | Только допустимые shop/card окна; остаток/деньги/active team/target проверяются; повторное использование Guard/Double/Pastor не создаёт вторую выгоду |
| `a_wstart`, `a_wentry`, `a_wjudge` | Written/Closest/Sequence; signed32 input; judgement после срока; inactive team не получает award; допустимые ties учитываются |
| `a_stake`, `a_bidding`, `a_bid`, `a_sold`, `a_ajudge`, `a_nobid` | Auction state machine; ставка0…положительный score, шаг либо all-in; bid count1…99 растёт; award/penalty только соответствующему winner, проверка переполнения до mutation |
| `a_next`, `a_hide`, `a_reveal`, `a_adjust` | Следующий допустимый этап; hide flag bool; reveal явный; signed32 correction со стабильным team identity и журналом |

### Настраиваемые правила Arena

| Поля | Диапазоны | Когда применимо |
|---|---|---|
| `perRound`, `breakAfter`, `auctionRound` | 1…12,1…20,2…20 | Setup; если auction есть, число обычных клеток равно `(auctionRound−1)×perRound`, break раньше auction |
| `pastorLastRound`, `shopA`, `shopB` | 0…20 | Setup; 0 отключает соответствующее round window |
| `cardsPerTeam`, `cardPrice` | 0…8;0…5000 с шагом50 | Setup; покупка дополнительно проверяет доступность колоды и деньги |
| `deckGuard`, `deckDouble`, `deckPastor` | Каждый0…8 | Setup |
| `pressSeconds`, `answerSeconds`, `pastorSeconds` | 5…120,3…120,5…120 | Разрешённые timing keys11…13; изменение будущего лимита не является самовольным перезапуском уже принятого ответа |
| `writeSeconds`, `auctionSeconds`, `breakMinutes` | 5…180,5…180,1…60 | Timing keys14…16; UI показывает действующий таймер и подтверждённые правила отдельно |
| `guardQuestions`, `secondRound`, `stakeStep`, `hideLastAuction` | 1…5;bool;10/50/100;bool | Setup |
| Category | 10 категорий ×4 клетки; kind Buzz/Ladder/Closest/Sequence/Auction; block1…3; values0…2000 шаг10; имя<64байта и≤24codepoints | Auction iff block3; не более одной auction category. Без auction проходят все40 обычных клеток |
| Team | Имя≤64UTF-8байта/24codepoints,RGB24,participation bool | Web `a_team` толькоSetup; нельзя выключить последнюю active. BLE rename96байт — отдельный совместимый транспортный предел |

Если есть оба обычных блока, число клеток первого согласуется с `breakAfter×perRound`. Конфигурация с пропущенными/недостижимыми обычными клетками не принимается на Start. Структура не «чинится» молчаливым удалением команд или обрезанием board.

## 9. Maintenance, диагностика и границы восстановления

Signed maintenance остаётся на `0xb7`/`0xb8`, nonce/sequence и операциях16…41. Старые unsigned операции не открываются. Signed envelope, digest, role и anti-rollback floor не ослаблены; `ACCESS_USB` не превращается в допустимый signed OTA артефакт по совпадению номера версии. Каталог/подпись/реальное обновление проверяются отдельным release gate.

Обычный reboot выбирает последнюю цельную session, восстанавливает имена/настройки/счёт/Arena и безопасную игровую фазу. Он не обещает продолжить прерванный физический контакт или точный остаток активного таймера. BRGAME03 maintenance checkpoint отдельно удерживает Core+Arena и корректирует timers после плановой паузы. GPIO/radio события, queued presses и проигрываемый звук не являются содержимым ordinary score journal.

Медиа зрительского экрана принадлежат браузеру и origin/устройству презентации. Файлы изображений/видео не загружаются в ESP32 как часть session recovery. Звуковые PCM файлы лампы — отдельное LittleFS хранилище. Архив полного турнира и 16-entry score Undo — разные возможности.

## 10. Исправления и подтверждённая проверка этого прохода

| Исправленный дефект | Проверка настоящего пути |
|---|---|
| Lamp editor / legacy startup могли приостановить Arena между клетками | `BrainRing/tests/arena_ble_runtime_test.py`, `audio_ingress_runtime_test.py`, `operator_api_test.cpp`: реальные handlers, stable Arena стадии, mode/query/retry/epoch и Classic fallback |
| Индикаторный editor переписывал mixed Classic rules с Arena points0 | `0x74` independent admission + `classic_recovery_runtime_test.py`: ACK ждёт storage, failure/retry, cold restore, score/phase/journal неизменны |
| Art-Net winner после4-й команды отсутствовал; presentation generation повторяла звуковые/DMX cues | `artnet_runtime_test.py`: 32 реальных team presses и rename; `sound_routing_test.cpp`: actual rename/WLED saves, повторная попытка после verdict и final correction |
| Частичное radio сохранение base/pull при отказе второго ключа | `WirelessCommon/tests/wireless_options_runtime_test.py`: **178 byte-cut случаев** с настоящими ingress/boot, новый/чередующийся journal, разные постоянные отказы, ACK/target/retry, внешний rebind и сохранение обеих идентичностей; UBSan |
| Host custom stage editor всегда отвергался из-за role+1 | Тот же runtime test: actual op11/op12, save/read/reboot дляHOST32; malformed duplicate не индексирует за пределами таблицы |
| Имя менялось на лампе, но не на уже подключённом телефоне | `wide_score_runtime_test.py`: actual chunked0x4e rename после hydration и во время0x71 transfer; UBSan |
| Classic mixed rules могли пройти в Arena Setup | `arena_ble_runtime_test.py`: валидные0x47 и изменяющий timing0x46 запрещены во всех активных стадиях;0x74 и presentation preset остаются доступны |
| Правка press timer во время чтения начинала следующий Open со старым лимитом | `tournament_integrity_test.cpp`: новое значение доOpen, неизменный active countdown/+15, новый лимит следующей клетки, неизменный active answer и новый следующий answer; UBSan |

Дополнительно повторно прошли `WirelessCommon/tests/current_receiver_test.py` и `full_radio_runtime_test.py`. Последний связывает настоящий production sender setup/loop с controller receiver: press/loss/retry/channel reconnect/maintenance hold/RX overflow/critical battery/diagnostic relay. Периферия и storage в этих тестах подменены; это не физическая RF/GPIO/flash wear приёмка.

Существующие регрессии покрывают прочие строки: `wled_profiles_test`, `settings_record_test`, `settings_storage_test`, `settings_replicas_test`, `session_progress_test`, `session_recovery_runtime_test`, `protocol_branches_test`, `names_test`, `false_start_rules_test`, `scoped_ble_test`, `score_journal_test`, `score_history_ble_test`, `audio_runtime_test`, `sound_test`, `network_runtime_test`, `wifi_config_test`, `wifi_reason_test`, `artnet_test`, `artnet_rgb_test`, `artnet_scaling_test`, `wired_pull_test`, `wired_pull_outbox_test`, `arena_tournament_test`, `tournament_integrity_test`, `arena_host_runtime_test`, `browser_access_test`, `radio_coordinator_test`. Их общий результат532 фиксируется главным интеграционным прогоном; результат531 не подставляется вместо нового прогона.

Полный source gate — `scripts/check-tournament.py`; Android JVM/UI, реальный browser, ESP32 builds и подпись идут отдельно. На момент подготовки этой матрицы ни лампа, ни кнопка не прошиты; physical tournament acceptance и production OTA не выполнены.
