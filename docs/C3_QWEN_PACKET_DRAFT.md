# Minecraft AI Core — C3 Final Evidence Package

**20.11.2026, МСК.** `run5=PASS` для подтверждённого дропа и повторного taskId. `C3_ACCEPTANCE=PENDING_QWEN`. `MAX_RADIUS=PENDING_QWEN`. C4 ожидает решения Qwen.

## Идентификация

- Ветка `stage-c`, кодовый HEAD `ae1699bd04fbe0718738dcc7c70d1e800213c63f`. До работы `git status --porcelain` пуст. Основа пакета — `16519705ac403d0784c820ca6c19a9e8a7cce01a`, [локальный протокол](C3_MANUAL_PROTOCOL_DRAFT.md) и [аудит радиуса](C3_MAX_RADIUS_AUDIT.md).
- **J5** — SHA-256 `a69e3c93bd925f8e8e182148c2bd566fe8605bea8baffd0ddf24689d60926849`. Совпали `fabric/build/libs/mcaicore-0.3.0-dev.jar` и установленный JAR в `mods` профиля `Minecraft-AI-Core-local`. Предыдущая запись сборки и установки связывает J5 с `ae1699b`. Трасса run5 соответствует исправленному коду. Сессия не содержит хэша загруженных классов.
- **FROZEN Stage B** — SHA-256 `08f5339f4c8c1bec2787ac2f62ea6032bc41114d10a7191773428f4fcd960df4` для обеих сохранённых копий в `B09-canonical-run-01/mods` и `Watchdog-canonical-run-01/mods`.
- **Ранний кандидат C3-2** — `07058f4ce31ea1a56801d84baa86ead58932a469`, SHA-256 сохранённого JAR `a67fb41d4df443bdb9b6b199dd04e9d71a7a4b945af0668406f94edd9e25db59`. Фактически загруженный JAR и соответствующий commit каждого run1–4 — **NOT VERIFIED**. Run4 предшествует `ae1699b` и воспроизводит симптомы родительского кода.
- **run1** — первый журнал серии с командами C3, архив Modrinth `2026-11-20-2.log.gz`, старт в 20:38:36. SHA-256 распакованных байтов `13207f6b0c4ade39d90ab0e029ce36edbbe24365e4799b2668fd5a97aef5992d`. Совпадение с отдельным файлом `c3_manual_run1.log` — **NOT VERIFIED**.
- **run2** — `c3_manual_run2.log`, SHA-256 `7d0a853b3e7975a07bf40450d5087e21773f56cbaa2b10e541a86883e5e11dca`, совпал с распакованным `2026-11-20-3.log.gz`. **run3** — `c3_manual_run3.log`, SHA-256 `80bfe55b2803235aba0eb451f476b55f766efe7c2ce4421e60aa539710a4fa77`. Хэш распакованного журнала той же сессии `2026-11-20-4.log.gz` отличается. Строки run3 взяты из именованной копии.
- **run4** — `c3_manual_run4.log`, SHA-256 `8ed4489d393858fda1911deed49db1f27f7e547c8f288c5ecf9ced34c353c04a`, совпал с распакованным `2026-11-20-5.log.gz`. **run5** — байтовая копия `latest.log` в `Desktop/c3_manual_run5.log` рядом с локальным run4. SHA-256 исходника и копии `8ca33e74519383f1de4add9b5263e83eb992e5abacd592e664928c60f7a41056`. Raw logs хранятся вне Git.

## Матрица ручных сценариев

Нумерация §7.2 следует локальному протоколу. Сверка с полным оригиналом Qwen — **NOT VERIFIED**. PASS относится к поведению, видимому в конкретном журнале.

| Case | Expected | Observed | Result | Log | Git commit | JAR SHA | Evidence lines |
| --- | --- | --- | --- | --- | --- | --- | --- |
| §7.2 №1 · движение при START | Повторяемый отказ, прежний epoch | `c3-reuse`: REJECTED_HUMAN_INPUT_ACTIVE, retryable=true, 0→0 | PASS | run3 | NOT VERIFIED | NOT VERIFIED | 939–944 |
| §7.2 №2 · повтор START | Тот же ID принят, задача у AGENT | `c3-reuse` принят, 0→1, RUNNING | PASS | run3 | NOT VERIFIED | NOT VERIFIED | 946–957 |
| §7.2 №3 · ручной перехват AGENT | Отмена, AGENT→HUMAN, epoch +1 | `c3-stop-ok`: маршрут активен, затем HUMAN_OVERRIDE, 4→5, taskStopped=true, CANCELLED_BY_HUMAN, маршрут снят | PASS | run2 | NOT VERIFIED | NOT VERIFIED | 1060–1089 |
| §7.2 №4 · GUARD | GUARD_REVOKE останавливает задачу | `c3-guard`: AGENT→GUARD, 3→4, PROTECT_TOOL, CANCELLED_BY_GUARD | PASS | run1 | NOT VERIFIED | NOT VERIFIED | 1162–1189 |
| §7.2 №5 · GUARD_RELEASE и F9 | GUARD→NONE, ожидание команды, F9→IDLE | `c3-human2`: 7→8, AWAITING_EXPLICIT_COMMAND, маршрут снят, LOCAL_F9 8→9, IDLE | PASS | run1 | NOT VERIFIED | NOT VERIFIED | 1205–1246 |
| §7.2 №12 · STOP активного пути | STOP принят, маршрут и движение остановлены | `c3-stop-clean`: pathing=true до STOP, ACCEPTED 3→4, CANCELLED_BY_STOP/route_check, подтверждено 12, все флаги Baritone false после STOP. Канонический вход и визуальная остановка не подтверждены | NOT VERIFIED | run4 | NOT VERIFIED | NOT VERIFIED | 966–974, 1004, 1011–1021 |
| Esc / pause | activeWorldTick стоит при Esc, после растёт | Косвенный разрыв времени и тиков. Открытый Esc и paused=true не зафиксированы | NOT VERIFIED | run2 | NOT VERIFIED | NOT VERIFIED | 1070, 1089, 1097 |
| F6 в HUMAN hold / WRONG_OWNER | START отклонён, epoch прежний | После F8 отказ с автоматически сформированным ID, 16→16. Источник именно F6 отдельно не помечен | PASS для отказа, F6 NOT VERIFIED | run1 | NOT VERIFIED | NOT VERIFIED | 1389–1397 |
| F8 при активной задаче | HUMAN_STOP отзывает AGENT и защёлкивает hold | LOCAL_F8, 1→2, taskStopped=true, EMERGENCY_STOP, маршрут снят, следующий START отклонён | PASS | run3 | NOT VERIFIED | NOT VERIFIED | 993–1016 |
| F9 при EMERGENCY_STOP | HUMAN_RELEASE снимает hold, IDLE | LOCAL_F9, HUMAN→NONE, 16→17, hold=NONE, IDLE | PASS | run1 | NOT VERIFIED | NOT VERIFIED | 1389–1397 |
| Отказы · stale epoch / недопустимая цель | Отказы без смены epoch | STALE_EPOCH при 0 против 15, INVALID_TARGET при epoch=15 | PASS | run1 | NOT VERIFIED | NOT VERIFIED | 1359, 1386 |
| Отказы · STOP с чужим ID / RENEW без владельца | TASK_MISMATCH / WRONG_OWNER, epoch прежний | STOP для `c3-reuse/mcaicore` отклонён при epoch=1, два RENEW отклонены при owner=NONE и epoch=15. Успешный RENEW в игре не подтверждён | PASS для отказов | run3 / run1 | NOT VERIFIED | NOT VERIFIED | run3:976–982, run1:1316–1320 |
| Duplicate taskId и сохранение результата | Повтор отклонён, прежний итог сохранён | `c3-drop`: REJECTED_DUPLICATE_TASK_ID, retryable=false, 2→2, прежний COMPLETED_CONFIRMED и delta=1 | PASS | run5 | ae1699b | J5 | 952, 958, 962 |
| FINALIZING_DROPS до исправления | Дождаться квитанции, сохранить возможность перехвата | `c3-drop-ok`: на 1154 доступность false, затем связанный дроп и на 1155 COMPLETED_UNCONFIRMED/NO_PENDING_DROPS | FAIL | run4 | NOT VERIFIED | NOT VERIFIED | 949–956 |
| FINALIZING_DROPS после исправления | Сервер связал дроп, квитанция зачтена, итог подтверждён | `c3-drop`: PLANNING→RUNNING→FINALIZING_DROPS, spawn/link, CREDITED, COMPLETED_CONFIRMED/CONFIRMED_DROPS, mined=1/delta=1 | PASS | run5 | ae1699b | J5 | 933, 937–955, 962 |
| Ручной перехват в FINALIZING_DROPS | Реальный ввод отзывает AGENT в фазе | inputReady=true и humanOverrideAvailable=true, перехвата в фазе не наблюдалось | NOT VERIFIED | run5 | ae1699b | J5 | 947–952 |
| Принятый STOP → новый START | Новый START сохраняет прежний lastTask до нового терминала | STOP принят, связанного нового START и проверки прежнего lastTask нет | NOT VERIFIED | run4 | NOT VERIFIED | NOT VERIFIED | 1014–1021 |

## Run5 и WARN/ERROR

Сессия `5d3999f2-a71d-41c8-9ecf-d40abe6c18c9`. В 21:48:04 статус IDLE, epoch=0, owner=NONE, hold=NONE, activeWorldTick=156 (933). В 21:48:11 START `c3-drop` принят, retryable=false, epoch=1 (937). PLANNING на guardTick=1685 (941), RUNNING на 1692 (944), FINALIZING_DROPS на 1699 (947).

В FINALIZING_DROPS `humanOverrideAvailable=true`, `inputReady=true`, `agentTaskActive=true`, `baritoneActive=false`, `clientTick=2135` (947). Это наблюдение доступности механизма. Фактического ручного перехвата в этой фазе в run5 не было.

Server thread записал `integrated_block_spawn` с `trusted_scope=true` и `integrated_block_ledger_linked` для одного `minecraft:cobblestone` (949–950). Render thread зачёл ту же сущность через `integrated_pickup`, `attribution=CREDITED`, `confirmedTargetCount=1` (951). Терминал `COMPLETED_CONFIRMED / CONFIRMED_DROPS` содержит `lastTaskMined=1`, `lastTaskConfirmedDelta=1`, epoch=2. Тиковый снимок фиксирует guardTick=1709 (952–955). `NO_PENDING_DROPS` отсутствует. В 21:48:17 повтор отклонён и epoch остался 2 (958). В 21:48:23 `dev status` сохранил итог при activeWorldTick=527 (962).

По заголовкам записей **155 WARN, 16 ERROR**, из них **0 WARN/ERROR с маркером MCAICORE**. Все 16 ERROR перечислены ниже.

- Litematica — `Failed to complete load early`, `NullPointerException` в стеке загрузки моделей (611–617).
- EMF — 12 ошибок `model attempted creation more than 64 times` (639–653).
- Xaero World Map — `io exception while checking versions: Online mod data expired` (679).
- SkinShuffle / skin preset — `Failed to apply skin preset due to null` (930).
- `Client shutdown watchdog #1` — `Negative index in crash report handler (3/10)` в 21:48:44 (1040), после терминала и `MCAICORE route_cancelled reason=stop_all_movement` в 21:48:27 (1034). Причина сообщения и штатность выхода — **NOT VERIFIED**. Событие оставляет вопрос атрибуции SB-RISK-02 открытым.

## Автоматические доказательства и границы

- Текущие `build/test-results/test/TEST-*.xml`: 144 теста, **143 passed, 0 failures, 0 errors, 1 skipped** в `StageDPendingTest`. Предыдущая запись сборки содержит эту же сводку и хэш J5. Исторический `c3-evidence.zip` относится к `07058f4` и содержит 141 passed / 1 skipped. Новых запусков тестов, сборок или Minecraft при подготовке пакета не было.
- Просмотр `src/main` и `fabric/src` и добавленных строк `bcd053b..ae1699b`: **0 новых прямых созданий Thread и 0 новых Executor**. Совпадения относятся к существующим `ThreadLocal` и `Thread.currentThread()`, типу Baritone `IPathExecutor` и локальному `C3DevCommands.submit()`. Число потоков зависимостей в игровом процессе — **NOT VERIFIED**.
- В `bcd053b..ae1699b` пуст diff по ledger, provenance gate и batch, `fabric/src/main`, проверенным документам и тестам Stage B. Канонические JAR B-09 и Watchdog совпали с FROZEN SHA. B-09 и Watchdog в рамках пакета не запускались. Финальный коммит ограничен этим Markdown-файлом.
- C3 включает локальные dev-команды, владение и epoch, клиентскую интеграцию MineProcess и финализацию с существующим Stage B. Внешний LLM-оркестратор и его управляющий интерфейс относятся к C4. Полный §7.2, исходная матрица ADV Qwen и перенос ранних ручных PASS на J5 — **NOT VERIFIED**. C4 ожидает арбитража.

## Арбитраж maxRadius

`FabricBaritonePort.startMine()` фиксирует центр в `player.blockPosition()` при принятом START. Метрика — включительная XYZ-сфера на целочисленных координатах блоков (Δx² + Δy² + Δz² ≤ radius²). RENEW центр не переносит. Диапазон 1–64, локальный дефолт 8. Реализация `FabricBaritonePort` совпадает между `07058f4` и `ae1699b`.

`IMineProcess.mine(0, target)` получает тип блока и количество, без пространственного фильтра C3. Адаптер проверяет наблюдаемые текущую позицию, текущий/следующий путь при смене исполнителя и начало атаки. Внешний кандидат либо обход вне сферы для внутренней цели могут дать `PATH_FAILED / MAX_RADIUS_EXCEEDED`. Такой отказ не устанавливает наличие или отсутствие цели внутри сферы. Проверки дискретны и покрывают начало атаки, а покрытие каждого продолжения survival-разрушения отсутствует.

| Вариант | Изменение | Последствия для C4 |
| --- | --- | --- |
| A | Сохранить текущую XYZ-сферу и `PATH_FAILED / MAX_RADIUS_EXCEEDED` как границу наблюдаемого пути, позиции и атак | Совместимый формат команды. C4 различает пространственный отказ и отсутствие цели, учитывает возможные ложные отказы и дискретные проверки |
| B | Удалить параметр и контракт радиуса | Нужны переход и версионирование START, CLI, снимка и порта. Пространственное ограничение C3 исчезает |
| C | Реально ограничить отбор целей | Нужны координатный поиск и отдельные правила для обхода, видимости, незагруженных чанков и отсутствия кандидатов. Потребуются отдельная реализация и валидация |

**Рекомендация к решению Qwen — Variant A.** В старом аудите вариант C рекомендован, если нормативный контракт требует ограничения отбора целей. Просьба явно утвердить операционную семантику A до использования `maxRadius` в C4. **Статус PENDING_QWEN.** [Аудит maxRadius](C3_MAX_RADIUS_AUDIT.md).

## Вопросы Qwen

1. Принять ли Stage C3 как `ACCEPTED` на основании представленных доказательств?
2. Утвердить ли `maxRadius` Variant A?
3. Есть ли блокирующие замечания для открытия C4?
4. Разрешён ли переход к реализации Stage C4 после принятия C3?
