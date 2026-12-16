# Android 532: игровые действия, файлы, обновление и восстановление

Статус: инвентаризация и исправления рабочего дерева 532. База — опубликованный исходный код 531 (`6669fc70eaea6d8d2cd02255dfb6190f107aaff7`). Эта матрица описывает достижимые действия и их фактические контракты; наличие обработчика или успешная компиляция не заменяют проверку оборудования.

Смежные настройки, соединение, свет, звук, команды и входы описаны в [532-ANDROID-OPTIONS.md](532-ANDROID-OPTIONS.md). Канонические требования — [BRAINRING_WORK_REQUIREMENTS.md](../development/BRAINRING_WORK_REQUIREMENTS.md). Идентичность APK, разрешение OTA и реальные артефакты определяются итоговым выпуском отдельно.

## 1. Границы ответственности

* Подключённая лампа владеет счётом, вопросом, таймером, очередью и турнирными правилами. Android отправляет намерение и читает подтверждённое состояние.
* Нативная вкладка «Гра» и её правила относятся к Classic. Современный пульт Arena использует те же канонические HTML-страницы, что браузер компьютера, через ограниченный LAN-адаптер.
* «Тренування без контролера» — отдельная Classic-модель телефона и отдельное хранилище `rehearsal`. Она не подменяет игру на лампе, не проверяет ESP-NOW и не является универсальным редактором сценариев Arena.
* Принятый BLE write, записанный файл прошивки и согласованный перезапуск — разные стадии. Для установки нужен последующий readback; для APK нужен системный установщик и проверенная подпись текущей линии приложения.

## 2. Подтверждённые пробелы, закрытые в 532

| До исправления | Изменение | Где проверяется |
|---|---|---|
| `localMode` восстанавливался из состояния Activity, но у тренировки не было действительного пользовательского входа | Вход с экрана подключения; продолжить, начать заново, импортировать, экспортировать, выйти | `RehearsalScreenTest`, реальный маршрут `DeviceScreen → MainActivity → QuizGameScreen` |
| JSON игры можно было экспортировать, но не импортировать как отдельную тренировку | Ограниченный читатель UTF-8, схема версий 1–5, обязательный состав, целые числа и границы, подтверждение замены, пауза активных таймеров | `RehearsalFileTest`; UI-импорт и отмена |
| Ошибка локального сохранения правил оставляла изменённую модель в памяти | В тренировке detached candidate, `game`, backup и очистка старого draft-cache коммитятся вместе; только затем публикуется модель | `failedRuleCommitKeepsLiveModelUndoAndDraftForRetry` |
| Connected Apply и быстрый лимит вопросов публиковали правила до ACK; storage NACK мог оставить ложный текущий mirror | Отдельный сохранённый draft по MAC; только `0x46/0x47` через текущий lease; Game и backup меняются только от authoritative readback. Pending/частичный отказ остаётся draft, явный повтор допустим | `ConnectedRules532Test`: NACK, ACK без readback, повтор той же команды, чужая лампа, Activity replacement, rollback preference cache, dashboard, новая игра |
| `SharedPreferences.commit(false)` мог уже заменить in-memory map | При отказе коммита writer возвращает предыдущие game/backup и затронутый legacy draft-cache; ошибка не объявляется успехом | `failedCommitRestoresAndroidsAlreadyMutatedPreferenceCache` |
| Новая локальная игра и выход из тренировки игнорировали результат обязательного сохранения | Счёт/история не очищаются до успешного коммита; выход оставляет тренировку открытой при ошибке | `failedNewGameCommitDoesNotEraseScoresOrHistory`, `failedDurableSaveLeavesPracticeEntryAndExitUnchanged` |
| Открытое подтверждение полного local undo могло отменить более позднее действие | Проверяется идентичность показанной модели и конкретного undo-state | `HostGameFlowTest.undoConfirmationCannotUndoANewerAction` |
| Часть уже реализованных Classic-правил не имела контролов | Доступны штраф за ошибку, поведение после ошибки, лимит вопросов, целевой счёт, автоматический переход; timeout automation явно ограничена тренировкой | `ClassicRulesOptionsTest`; существующие `GameTest`, `GameBranchesTest`, packet tests |
| Редактор названия Classic-вопроса существовал без входа | Действие «Назва питання» между вопросами в тренировке, scoped confirmation и сохранение до публикации | `QuizGameScreen.editQuestion` |
| Текст ошибки предлагал подписанный файл, но `SignedFirmwareUploader.pick` не имел production UI caller | Действие `.brota` в дополнительных параметрах; отдельное подтверждение, повторная проверка канала, подписи и типа; USB gate сохранён | `SignedFileEntryTest`, `SignedFirmwareFileTest` |
| Чтение `.brota` из зависшего document provider удерживало update operation без возможности отмены | Диалог чтения с отменой, предел 20 секунд, освобождение operation и закрытие stream вне UI thread; смена контроллера до окончания чтения не показывает пригодный кандидат | `SignedFileEntryTest.slowDocumentCanBeCancelledWithoutBleOrLateCandidate`, `slowDocumentDeadlineReleasesOperationWithoutBle` |
| Выгрузка журнала выполняла документный I/O на UI thread | Асинхронный `ACTION_CREATE_DOCUMENT` result; успех только после write/flush/close; отмена ничего не пишет; ошибка закрытия provider не объявляется успехом | `RehearsalScreenTest.exportUsesChosenDocumentAndCancelledExportDoesNothing`, `failedProviderCloseIsNotReportedAsSaved` |
| Процент загрузки максимально разрешённого APK мог переполнить `int` | Промежуточное умножение выполняется в `long` | `AppInstaller.download`, прежняя проверка размера/хеша/подписи сохранена |

## 3. Нативная Classic-игра: UI → действие → подтверждение

Основной источник — [QuizGameScreen.java](https://github.com/oskardev-hub/BrainRing/tree/a0ff746363b333920f66b55d3910790c8569bc04/source/arena02/android/src/com/quizbuzzer/kolyademo/QuizGameScreen.java). Для лампы цепочка проходит через `SessionRepository.gameCommand`, `MiniBle.command`, `MiniPacket.command`, `BleTransactions`; для тренировки — через `Game` и отдельный persistence domain.

| Достижимое действие | Обработчик / контракт | Подтверждение и ограничения | Ошибка, отмена, восстановление |
|---|---|---|---|
| Открыть ответы, следующий вопрос, продолжить, новая игра | Primary-action по текущей фазе; controller command 0/3 либо локальные `open/next/resume` | Кнопка соответствует Reading/Done/Paused/GameOver; подключённый клиент не пересчитывает счёт | Busy/rejected/stale command не считается выполненным; readback обновляет фазу |
| Правильно / неправильно | `judge`; controller 0/1; local `decide(expectedWinner, expectedRound)` | Scoped board revision на современной лампе; debounce и ожидаемый ответчик на телефоне | Смена команды/вопроса не позволяет оценить старый ответ; чужой remote-mode объясняется текстом |
| Нажать команду на экране | `tap` | Local press в тренировке; controller debug press 2 только на поддержанном debug pin; иначе физическая кнопка | UI прямо просит физическую кнопку, когда виртуальный ввод не разрешён |
| Пауза / продолжить / +10 секунд | Локальные `pause/resume/addTime` | Только отдельная тренировка; дополнительное время ограничено моделью | Для подключённого контроллера меню «Пауза й скасування» объясняет доступные действия и отличие от коррекции счёта |
| Отменить последнее локальное действие | `confirmUndo → Game.undo` | Одна конкретная предыдущая модель, перенос таймеров относительно нового времени, освобождение held inputs | Устаревшее подтверждение не отменяет новое действие; controller score undo описан отдельно |
| Пропустить вопрос | `confirmFinish`; controller 6 / local `skip` | Подтверждение привязано к Game, GATT и вопросу; штрафы сохраняются | Сменившийся или уже завершённый вопрос не пропускается повторно |
| Завершить игру / показать результаты | End-match confirmation; controller 5 / local `endGame` | Счёт сохраняется, новые ответы прекращаются; показ результатов отдельный от новой игры | Отмена не меняет игру; старое подтверждение проверяет контекст |
| Новая игра со старыми либо изменёнными правилами | `confirmNewGame → resetGame` | Для лампы — только разрешённая фаза результатов; локально — явное подтверждение удаления счёта и истории | При невалидном draft или отказе сохранения прежняя локальная игра остаётся; на лампе подтверждение не заменяет ACK |
| Количество вопросов на главном экране | `questionLimitOptions` | 0–500, только между вопросами или после игры. Connected — тот же `ControllerRulesDraft.submit`, local — подтверждённый phone save | Диалог привязан к Game/GATT/local-mode. NACK не публикует запрошенное значение; ошибка локального save возвращает прежние game/draft значения |
| Название вопроса | `editQuestion` из local game menu | До 200 символов; только local и редактируемая фаза; проверка модели и номера вопроса | Отмена и ошибочная запись не меняют вопрос; живой controller текст этим путём не подменяется |
| Очередь ответов | `showOrder` | Только отображение текущей очереди/попыток | Пустой список имеет явный текст; никаких команд сортировки не отправляется |
| История / завершить тренировку / отключить контроллер | Game-actions menu | История открывает соответствующий источник; exit ждёт save; disconnect сохраняет игру на лампе | Отключение явное; восстановление связи не является новой игрой |

Фазы `Reading`, `Arming`, `Open`, `Won`, `Done`, `Paused`, `Expired`, `GameOver` покрываются существующими детерминированными model tests. Истечение таймера не превращает решение ведущего в автоматический штраф на лампе. Полное локальное undo и controller-компенсация счёта — разные действия с разными обещаниями интерфейса.

## 4. Все доступные Classic-правила

Источник — [SettingsScreen.java](https://github.com/oskardev-hub/BrainRing/tree/a0ff746363b333920f66b55d3910790c8569bc04/source/arena02/android/src/com/quizbuzzer/kolyademo/SettingsScreen.java): `rulesView`, `modeField`, `validRules`, `applyRules`. Draft остаётся в полях и saved Activity state, пока оператор не нажал «Зберегти»; он не считается подтверждённой конфигурацией лампы.

| Контрол | Граница / значения | Runtime и readback |
|---|---|---|
| Ожидание кнопки | 0–120 с; 0 без ограничения | `Game.waitSeconds`; controller effects/config `0x46` |
| Время ответа + presets | 5–300 с; presets 15/30/45/60 | `seconds`; `0x46` |
| Действие после таймера | Ведущий / неправильный ответ / завершить без ответа | Только local `timeoutMode`; на лампе automation controls disabled с объяснением |
| Попыток на вопрос | 0–255; 0 без ограничения | `attemptLimit`; `0x47` |
| Баллов за ответ | 1–20 | `points`; `0x47` |
| Штраф за неправильный ответ | 0–20 | `wrongPenalty`; `0x47` |
| После ошибки | Следующая попытка / завершить вопрос | `wrongMode`; `0x47` |
| Очередь ответов | On/off | `useQueue`; `0x47`; при завершении после ошибки очередь не передаёт вопрос |
| Пропуск за фальстарт | On/off | `falseStartBlock`; `0x47` |
| Снять баллы за фальстарт + размер | On/off и 1–20 | `falseStartPoint/falseStartPenalty`; `0x47` |
| Вопросов в игре | 0–500 | `maxQuestions`; `0x47`; тот же параметр доступен на главной |
| Баллов для победы | 0–9999 | `targetScore`; `0x47` |
| Автоматический переход | On/off | `autoAdvance`; `0x46`; переводит к чтению, не открывает приём кнопок |
| Звуки тренировки на телефоне | On/off, только local | Локальный `Game.sound`; не объявляется настройкой звука лампы |

При активном вопросе сохранённый на экране draft сохраняется, но изменение игровых правил запрещено. Пустое числовое поле, превышение диапазона или невалидный radio mode не проходят `validRules`. Отказ storage не меняет Game/undo и оставляет draft для повторной попытки. После отправки настроек лампе UI показывает ожидание ACK/readback; NACK очищает отвергнутую очередь и запускает обновление состояния.

Все четыре connected-входа — кнопка сохранения, сохранение при навигации, «сохранить и начать новую игру» и быстрый dashboard limit — проходят через `ControllerRulesDraft.submit → SessionRepository.sendRules`. На лампу идут только gameplay/config кадры `0x46/0x47`; Apply не записывает заодно lamp-mode, цвета, WLED-профили или output. Уже ожидающая транзакция не может быть обойдена новой игрой. Отдельный draft сохраняется с MAC контроллера и восстанавливается после замены Activity без автоматического повтора команды. Hydration другой лампы не наследует этот draft. ACK сам по себе не публикует candidate: подтверждение требует обоих свежих config-кадров после завершения pending writes.

Проверка всех production callers (`applyRules`, `sendControllerSettings`, `sendSettings`, `sendRules`, `.state`) и присваиваний полей правил выполнена после последней правки. Остальные прямые записи правил принадлежат local rehearsal/reset либо входящим codecs. Три оставшихся full-state вызова находятся в legacy fallback `TeamScreen` для старой прошивки без suite support; они не являются путём сохранения Classic-правил и описываются в общей матрице Android options. На текущем контроллере команды состава/цвета используют отдельный team protocol.

**Arena ownership:** у старого native BLE snapshot нет отдельного достоверного флага Arena. Нельзя определять владельца по случайному значению `points=0` или таймеру 3/4 с. UI называет раздел Classic и отправляет правила через штатный контракт; firmware 532 отвергает mixed Classic `0x47` и изменение игровых таймеров `0x46` во всех active-Arena стадиях, включая Setup. Arena rules меняются через `a_rules` в её пульте. Реальное rejected/readback состояние важнее оптимистичного телефонного draft. При создании новой Classic-тренировки из турнирного mirror несовместимые points/seconds заменяются явно указанными значениями 1/30.

## 5. Тренировка и пользовательские файлы

Источники: [RehearsalScreen.java](https://github.com/oskardev-hub/BrainRing/tree/a0ff746363b333920f66b55d3910790c8569bc04/source/arena02/android/src/com/quizbuzzer/kolyademo/RehearsalScreen.java), [RehearsalFile.java](https://github.com/oskardev-hub/BrainRing/tree/a0ff746363b333920f66b55d3910790c8569bc04/source/arena02/android/src/com/quizbuzzer/kolyademo/RehearsalFile.java), `GameCodec`, `GameRepository`, `GamePersistence`.

| Действие | Путь и данные | Пустой / ошибочный / отменённый / сменившийся контекст |
|---|---|---|
| Продолжить | Ordered read `rehearsal` primary → last-good backup; существующая migration codec | Нет сохранения — явное предложение начать/импортировать; повреждение оставляет recovery copies; чужая/retired lease не публикует результат |
| Новое тренирование | Подтверждение; detached roster/rules; нулевой счёт; atomic `saveRules` перед `publish` | Live backup и live prefs не заменяются; отказ записи сохраняет старое тренирование |
| Выбрать файл | `ACTION_OPEN_DOCUMENT`, `application/json`, request 886 | Отмена и URI отсутствует — без изменения игры; picker failure объясняется |
| Проверить файл | Worker, максимум 1 MiB, строгий UTF-8; BOM допустим; глубина JSON ≤8; запрещён trailing garbage | Неполная команда, дубликат очереди, неверный score/type/version/range, вложенный undo или неизвестный формат отклоняются; длинная диагностика ограничена |
| Подтвердить импорт | Preview количества команд и вопроса; затем atomic candidate save | Отмена не меняет ни текущий Game, ни сохранённый файл; новая Activity/retired operation не публикует старый callback |
| Медленное чтение | Отдельный отменяемый progress dialog; 20-секундный UI deadline | Cancel/timeout инвалидирует operation, закрывает доступный stream вне UI; поздний ответ провайдера игнорируется |
| Состояние активного вопроса | Канонический `GameCodec` переносит relative timer offsets; активные фазы открываются paused | Held inputs освобождаются; импорт не порождает remote press/score/config commands |
| Экспорт | `GameCodec` v5, включая все 32 int32 score, rules, history и одну undo-модель; `ACTION_CREATE_DOCUMENT` request 71 | Snapshot готов до picker; cancel ничего не пишет; success только после закрытия output; retired Activity не получает поздний toast |
| Выход | Синхронная проверка сохранения тренировки; возврат `localBackup` | При отказе записи остаётся local; reconnect лампы выполняется отдельно и читает её актуальное состояние |

JSON тренировки не является controller score-history JSON, `.brota`, generic Arena scenario или media package. Импорт этих других форматов не должен молча сбрасывать или преобразовывать матч. Тренировка не отправляет свои баллы лампе при последующем подключении.

## 6. История, коррекция и результаты

Источник — [JournalScreen.java](https://github.com/oskardev-hub/BrainRing/tree/a0ff746363b333920f66b55d3910790c8569bc04/source/arena02/android/src/com/quizbuzzer/kolyademo/JournalScreen.java), `ControllerScoreHistory`, `MiniBle.undoScore`.

| UI | Источник истины / действие | ACK/readback/recovery |
|---|---|---|
| Счёт всех команд | Текущий Game mirror; int32 и anti-narrowing telemetry | Поздний legacy-clamped frame не уменьшает ранее подтверждённый wide score |
| Локальный журнал | До 150 событий, фильтры «Усі / Відповіді / Система» | Пустая история и пустой фильтр объясняются отдельно |
| Журнал старой лампы | Только события, наблюдавшиеся телефоном | UI прямо сообщает, что история может быть неполной |
| Современный журнал счёта | `BJ1/BJ2` controller read, последние 16 entries | Проверяются current board revision и durable bit; несвежие данные перечитываются |
| «Скасувати останню зміну балів» | Компенсация конкретной durable операции, command 7 | Подтверждение повторно проверяет history identity и revision; затем readback. Таймер, попытки и вопрос не отматываются |
| Экспорт controller history | Snapshot именно подтверждённого history JSON | Смена history/revision до picker запрещает экспорт устаревшего набора; file write вынесен из UI thread |
| Подсчёт результатов | Лампа при подключении, Game при local | Широкие счета не сортируются через int16; новая игра всегда отдельное подтверждение |

## 7. Arena и адреса/публичный экран

Источники: [ArenaScreen.java](https://github.com/oskardev-hub/BrainRing/tree/a0ff746363b333920f66b55d3910790c8569bc04/source/arena02/android/src/com/quizbuzzer/kolyademo/ArenaScreen.java), [ArenaModernConsole.java](https://github.com/oskardev-hub/BrainRing/tree/a0ff746363b333920f66b55d3910790c8569bc04/source/arena02/android/src/com/quizbuzzer/kolyademo/ArenaModernConsole.java), `ArenaOperatorLan`, канонические `web/operator/console.html` и `public.html`.

| Достижимый участок | Native handler / remote contract | Отказ и восстановление |
|---|---|---|
| Запрос браузера, разрешить/отклонить, позже | `ArenaScreen.ask/decide`; BrowserAccessFrame request identity | Подтверждение относится к конкретному запросу; очередь, пустой список, отказ команды и обновление после reconnect отображаются |
| Отозвать одного/всех | `confirmRevocation`, explicit confirmation | Игра продолжается; браузер снова должен авторизоваться |
| Адрес пульта/зала, copy | Реальный LAN status + mDNS URL и запасной IP | Нет сети — инструкция подключить лампу к Wi-Fi; перенос адреса не запускает матч |
| Пульт на этом телефоне | BLE fresh-IP lookup, bounded ожидание, manual private IPv4, сохранённый адрес | Cancel не открывает старую лампу; stale target callback не меняет новый пульт; есть переход к Wi-Fi settings |
| Pair/вход, обновление состояния, команды/выход | `Bridge.request`; только `/arena/api/v2/{pair,state,cmd,logout,public}` | Bounded body/reply/queue и timeouts; target/address/cookie scoped; публичная WebView read-only |
| Classic через канонический web | `act(open/correct/wrong/next/skip/finish/undo)` согласно текущим capabilities | Board revision, busy, stale confirmation и retry реализованы канонической страницей/лампой |
| Arena setup/chooser/grid | `a_enter/a_teams/a_rules/a_start/a_chooser/a_pick` | Setup draft и roster validation; неверная/уже сыгранная клетка, wrong block или stage отвергаются сервером |
| Buzzer, письменные, ставки/торги | Семейства `a_*`, в том числе `a_wentry/a_wjudge/a_stake/a_bid/a_sold/a_nobid` | Форма зависит от стадии; числовые значения и конкретная команда проверяются до запроса и контроллером |
| Карты, корректировка, history/undo, break/final | `a_buy/a_use/a_pastor/a_adjust/a_extend/a_reveal/a_restart/a_exit` и соответствующие canonical actions | Цена/target/stage и captured state подтверждаются; hidden public fields не превращаются в authority клиента |
| Публичный экран на внешнем дисплее | `Bridge.showPublic → Presentation` | Нет подходящего дисплея — явное сообщение; отключение уничтожает audience WebView; operator и audience не смешивают write permissions |
| Локальные изображения/видео | `OperatorMediaPicker`, MIME whitelist, document-scoped callback | Cancel completes once; reload/destroy/address switch отзывают callback; неподходящий URI/type не передаётся WebView |

`ArenaConsole.show()` из старой реализации не имеет production caller: его старые export/editor функции не доказывают наличие возможности в современном пульте. Универсальный scenario editor/import/export из ANDROID-02 оценивается по канонической странице и реальному firmware contract отдельно. Native `OperatorMediaPicker` не выдаёт write/file-system access; generic browser MODE_SAVE специально не поддерживается. Если каноническая страница добавляет JSON download/file-save, нужен отдельный проверенный Android host contract, а не расширение доступа WebView к файлам.

## 8. Каталог, APK, прошивки, обслуживание

Источники: `SoftwareUpdateScreen`, `OtaNotice`, `ManualUpdatePlan`, `AppInstaller`, `SignedFirmwareUploader`, `LocalWifiUpdater`, `ManagedUpdateScreen`, `CheckpointRecovery`, `FirmwareBleLink`, `OtaCommandJournal`.

| Пользовательское действие / состояние | Фактическая цепочка | Подтверждение / отмена / ошибка |
|---|---|---|
| Открыть обновления / проверить | Независимые lamp, app, buttons states | Открытие меню не включает maintenance и не начинает установку. Catalog error не равен «актуально» |
| Компонентные карточки | `componentPanel`, `buttonPanel` | Installed/current/unknown/disconnected/USB/recovery различаются; неизвестная версия кнопки не выдумывается |
| Обновить всё | Captured targets → `ManualUpdatePlan.begin` | Сначала нужный APK, затем stage/install/reboot readback lamp, затем button cache/send/version evidence |
| APK загрузить | Допустимый release source, bounded size, SHA256 | Не больше MAX_BYTES; недокачка/лишние байты/timeout/hash mismatch не попадают в установщик |
| APK установить / разрешение Android | Package + versionCode + established certificate; system install intent | Отказ разрешения завершает именно текущую транзакцию; HANDED_OFF не объявляет приложение установленным; после возврата проверяется версия |
| Повторный вход/Activity recreation во время APK | Process-owned job и persisted pending descriptor | Старые worker callbacks не меняют новое задание; испорченный pending APK повторно не запускается |
| Подготовить прошивку через телефон | `LocalWifiUpdater`: signed envelope, exact image/role, exclusive ATT setup, local transfer | До связи/разрешения hotspot/idle нельзя объявить stage success; подпись и admission лампа проверяет независимо |
| Передать официальный `.brota` | Advanced → confirmation → system picker → `SignedFirmwareFile` → signed uploader | Строго подтверждённый OTA2 channel; ACCESS_USB и unknown закрыты с объяснением. Raw BIN/FULL/unsigned bundle не допускаются |
| Отмена signed-file picker/load/transfer | Ticket до picker, явный cancel, контролируемый abort после пакета | Cancel освобождает lane; retired picker result просит выбрать заново; неподписанный/битый файл не приобретает write lane |
| Файл успешно подготовлен | Подтверждённые metadata/hash/write state | Это ещё не перезапуск; повторный запуск/установка отдельные действия |
| Восстановить работу контроллера | Managed state probe; stages 8/10 и health-ready flags | Восстановление checkpoint возможно и на USB firmware; это не даёт ей OTA-канал |
| Установить / перезапустить | Prepare checkpoint, activation token, WAL до external command, op24 | ACK означает принятую активацию, не доказанный boot. Потерянный ACK отображается как непроверенный результат; нет слепого повторного commit |
| Продолжить held checkpoint | Только после verified boot/state | Unknown/incompatible checkpoint остаётся held; обычный approved OTA path может auto-resume после health, UI этого не переименовывает в обязательное manual Continue |
| Recovery без сохранённого плана телефона | `CheckpointRecovery`: read-only nonce16/status17 | Контекст GATT/nonce/version проверяется; окно открывается только foreground и без конкурирующего dialog |
| «Відкат прошивки» | Catalog recovery pointer привязан к установленному выпуску; новый signed sequence | Это восстановительный выпуск с новым sequence, а не снятие rollback floor. Отмена подтверждения не переносит файл |
| Обновить конкретную кнопку | Fresh MAC-bound row/version, требуемая батарея, captured target | Чужой MAC, stale age, неизвестная версия или низкий заряд не становятся success; итог доказывается версией/boot evidence |
| Ожидание кнопок / retry / отменить ожидание | Durable target plan + journal; controller update statuses | Cancel observation не утверждает остановку контроллера; pending/unconfirmed per-device outcome сохраняется |
| Disconnect/смена лампы | Controller address/version/operation guards | Пакет, confirmation и receipts не переносятся автоматически на другую лампу |

Достижимые signed OTA-команды используют `0xb7`/`FirmwareBleLink` с nonce, sequence, ACK и readback. Исторические `SuiteUpdater.legacyPicker` и unsigned `0x6a op8` не открыты пользователю. Старый `SignedFirmwareUploader.download` также не имеет production caller; новая файловая кнопка не активирует его старый сетевой URL.

Текущий production APK signer остаётся за ранее описанным approval block. Этот проход не искал ключи, не менял подпись и не заменял идентичность приложения. Кандидат USB/unsigned не представляется OTA-approved или installable upgrade.

## 9. Проверки и пределы доказательства

На момент передачи этого Android-раздела:

* Штатный `run-jvm-model-tests.sh`: **60 model programs PASS**, 0 failed. Включены controller/packet/persistence/OTA fault suites и новый rehearsal test.
* После последней проверки глубины/BOM/trailing-data: targeted `RehearsalFileTest` — **58 checks PASS**.
* После обновления встроенной справки: `KnowledgeBaseTest` — **10 categories, 46 articles, 180 checks PASS**.
* Изолированный Robolectric gate игровых экранов и операций: **80/80 PASS** (`game-fixes-2.log`), включая `RehearsalScreenTest`, `ClassicRulesOptionsTest`, `HostGameFlowTest`, native journal refresh, APK lifecycle/catalog/coordinator, `OtaFault475Test` и `ActivitySmokeTest` на API 23/32/35.
* Следующий gate на конечной реализации signed-file loading: **55/55 PASS** (`game-ota-fixtures-1.log`) — `OtaCommandJournalTest`, `LegacyMigrationUiTest`, `SignedFileEntryTest`, `ManagedUpdateUiTest`. Наборы частично перекрываются: числа не складываются в количество уникальных тестов. Новые собственные UI-классы содержат 14 rehearsal, 8 signed-file, 4 Classic-rules и 3 host-game проверки.
* Connected rules/NACK и соседние сценарии: **61/61 PASS** (`connected-rules-1.log`); реальная замена Activity отдельно **6/6 PASS** (`connected-rules-final.log`). Последний gate после проверки всех UI callers — **56/56 PASS** (`game-callers-final.log`), включает уже **9** `ConnectedRules532Test`, dashboard, native host game, local rules/rehearsal, `ActivitySmokeTest` на API 23/32/35 и две следующие native-интеграции.
* `VirtualArenaUiTest` и `ArenaObserverTest`: **обе PASS** на восстановленном [native adapter](../../tools/build-native-ui-bridge.py). Реальные Android views управляют текущим `ControllerCore` через stdio BLE-frame adapter; два отдельных процесса выполняют текущий `WirelessButtons/src/main.cpp`, пакеты принимает текущий `WirelessRuntime.cpp`. Пройдены press, duplicate DOWN, очередь двух команд, wrong/correct, переход вопроса, авторитетный счёт и история; каждый сценарий передал 20 radio frames. Observer сохранил дерево действительных Android views для игровых фаз, вкладок и меню. Это SDK/stdio simulation; она не заменяет NimBLE, NVS, RF или power-cut испытание оборудования.
* Исторические package/version assertions приведены к текущей идентичности; PAUSED Looper явно исполняет listener после клика. GATT fixture моделирует только принятие read-запроса и затем подаёт явные удалённые ответы через production state machine. Это исправление тестовой среды, не подмена ACK или изменение production transport.
* Подписанные тесты используют неизменённый архив 2160037 с SHA256 `afd2338d88d24858b2a3044ced40f95ba0b7e44a5df8c41f68aa0ed68fe45fd6`; production проверяет ECDSA и хеши обеих APP. Публичный Android certificate извлечён из точного опубликованного APK529 и совпадает с установленной линией. Происхождение и переносимые входы описаны в [test-fixtures/README.md](https://github.com/oskardev-hub/BrainRing/tree/a0ff746363b333920f66b55d3910790c8569bc04/source/arena02/android/test-fixtures/README.md). Новых подписей и OTA approvals не создавалось.
* `Details480Test` preview fixture теперь создаёт действительное undo-действие, а не только строку его заголовка.

Физическая проверка остаётся отдельной: реальный Android file provider/permissions, rotate/process recreation на целевом телефоне, BLE reconnect/MTU, две лампы с разной идентичностью, внешний дисплей, live radio buttons, питание во время записи, настоящий APK update тем же сертификатом и approved signed OTA. Модельные и UI-тесты не подменяют эти результаты.

## 10. Короткий приёмочный маршрут на телефоне

1. Без лампы открыть реальный вход тренировки; пустое продолжение, новая игра, все Classic rules, ответ/ошибка/очередь/пауза/undo/результаты.
2. Экспортировать, отменить и импортировать тот же JSON; проверить 32 команды и счёт выше 32767; импорт активной игры должен открыться paused. Повреждённый файл и отмена не заменяют сохранение.
3. Выйти, подключить лампу и убедиться, что её счёт читается с контроллера, а тренировочный не отправлен ему. В Classic проверить ACK/readback правил и компенсирующий score undo.
4. Войти в Arena с телефона и второго браузера: chooser, обе доски, все типы вопросов, карты/ставки, корректировка, пауза между раундами, hidden/public results, выход. Classic rule write во время Arena должен получить отказ без смены правил турнира.
5. Открыть updates на disconnected/unknown/USB/approved channel. На USB файловое OTA объясняет ограничение. Отменённый picker и плохой `.brota` не отправляют firmware; подготовленный файл не перезагружает лампу автоматически.
6. На отдельно разрешённом signed release проверить recovery/activation/lost-ACK/reconnect и каждую кнопку по MAC/новой версии; APK — только с установленным production signer. Не использовать турнирный матч как первую проверку установки.
