# Последовательное выполнение C4

> **Historical Record:** This document is preserved strictly as archived historical evidence. Qwen arbitration, legacy stage gates, and frozen-contract bans recorded here are **retired** and do not govern active development. See [`AGENTS.md`](../AGENTS.md) for active policies and [`docs/ACCEPTANCE_STATUS.md`](ACCEPTANCE_STATUS.md) for current branch and verification status.

Основание — решение Qwen «C3 / J7 / C4 / Next Stage», §§5–12.
Изолированная ветка C4 использует существующую атомарную операцию «16 дубовых брёвен и возвращение к HOME».

## Контракт очереди

Встроенный MCP Fabric передаёт команды через имеющийся авторизованный loopback-мост command.run.
Рабочие команды принимаются только от консоли интегрированного сервера. Для смены состояния используются существующий клиентский тик и монитор ControlManager.

| Команда после mcaicore-c4-bridge | Семантика |
| --- | --- |
| sequence-status | Сессия, текущая эпоха, очередь, состояние агрегата и последний результат команды. |
| sequence open SESSION EPOCH COMMAND_ID SEQUENCE_ID | Получить аренду C4. Получение меняет эпоху. Перед постановкой задач прочитать sequence-status. |
| sequence enqueue SESSION EPOCH COMMAND_ID TASK_ID RADIUS | Поставить существующую локально планируемую oak-миссию в FIFO. Фиксированный радиус 1–16. |
| sequence run SESSION EPOCH COMMAND_ID SEQUENCE_ID | Запечатать подготовленную очередь и разрешить исполнение. |
| sequence stop SESSION EPOCH COMMAND_ID SEQUENCE_ID | Остановить текущую задачу, отозвать аренду и очистить очередь. |
| sequence-history INDEX | Терминальная запись задачи по индексу с нуля. |

QUEUED_FOR_VALIDATION означает приём в почтовый буфер. Результат фактической проверки на клиентском тике доступен по COMMAND_ID в sequence-status и журнале.
Проверки идут в порядке rate limit → schema → session/epoch → commandId → owner → status → readiness → физический ввод.
STOP действует и при потере готовности, пока адресована действительная аренда. Буфер моста ограничен 16 командами и 16 запросами за секунду. Очередь ограничена 16 задачами, история идемпотентности — 1024 уникальными TASK_ID за игровую сессию.
На подготовку очереди отведена действующая величина LEASE_TICKS (600 активных мировых тиков).

Аренда C4 охватывает последовательность, каждый arm получает отдельный токен задачи. Epoch фиксируется при submit. Возрастает при получении и отзыве аренды. Ротация токена после успешного терминала проходит внутри одного владения и сохраняет эпоху. Любой её инкремент инвалидирует весь FIFO. HUMAN, GUARD, respawn, потеря готовности, STOP и неуспех задачи прерывают последовательность без автоматического возобновления. Удержание физического Attack или Use входит в проверку C4.

Задача освобождает токен после drain и записи терминала. Перед следующим arm действуют 20 активных мировых тиков settle, отсутствие неподтверждённых квитанций старого токена и положительное наблюдение, что клиент не ломает блок. Неизвестное состояние блокирует arm. Esc не расходует settle. Если экран Esc одновременно снимает inputReady, очередь отменяется по P7. Таймаут никогда не разрешает arm. Внешняя работа Baritone препятствует выдаче нового маршрута. maxRadius остаётся OBSERVED_BOUNDARY_V1.

## Агрегированный provenance

SESSION_CONFIRMED_TOTAL монотонен до смены игровой сессии. Источник — результат CREDITED существующего InventoryProvenanceGate после сверки серверной квитанции и клиентского инвентаря. Перед arm запоминается агрегат. Успех требует выполнения действий, ожидаемого прироста агрегата, сохранения проверок инвентаря, прихода к HOME и безопасного терминала. confirmedDelta сохраняется в истории с ATTRIBUTION_UNVERIFIED.

Ключ квитанции состоит из ID сущности, предмета и серверного перехода инвентаря before/after. Ключ независим от taskId, поэтому повтор при смене токена не увеличивает агрегат. Разные подтверждённые частичные подборы одной сущности учитываются по разным переходам. Неоднозначность, повтор внутри пачки или заполнение журнала дедупликации (65 536 ключей) делают учёт недоступным до следующей сессии. Сохранённая сумма остаётся доступной, последовательность прекращается по fail-closed. Stage B остаётся замороженным. SB-RISK-03 остаётся OPEN_UNPROVEN.

## Реестр J7 и статусы

Лимит Qwen — зарегистрированные приёмочные сессии Consolidate. Факт 3/3, NOT_EXCEEDED. Влияние на доказательства отсутствует. Нижеприведённые времена — 21.11.2026, МСК.

| Запись | Время запуска | Run ID / PID | Итог |
| --- | --- | --- | --- |
| S1 | 14:53 | 75de168d-ef73-453e-b44d-9b9184fd7ff5 / 24248 | COMPLETE. |
| S1_SUBRUN_01 | 15:02 | Run ID и PID UNKNOWN. Профильный лог 2026-11-21-5.log.gz. | declared_parent_session=S1. CASE 03, 07, 12 (DEV_CMD). В лимит отдельно не входит. |
| S2 | 15:21 | b9f2ce09-85bd-4f72-98f3-ed0f389d70ce / UNKNOWN | INCOMPLETE, CLASS_A_LIMITED. |
| S3 | 17:45 | f7cf2d03-af54-4318-8023-87793595997f / 19252 | COMPLETE. |

Пин всех четырёх записей по решению Qwen — J7 4ce7caff0a52c513f99fc8b425a9ef01cc88d05a, SHA-256 JAR db80aaa4206a6bb1c23e4c020fc3d32b14f545385f316c1f6603194e2153979b.
SHA-256 ротации S1_SUBRUN_01 — 7024a24e501d1df4b393b5615012fd8c1f40b6da0a3beeaa25f408069f1fdca7. Строки 188–190, 428–433, 527–545. SHA-256 исторического снимка CASE 12 — dc52b9ad37452173fd1ffd3d1c0a6dcadb4a6d130098a1157eb33f0bc09d388e. Два снимка относятся к одному процессу.
Запуски в 12:42/12:52 имеют формальный статус UNKNOWN и не зарегистрированы. Запуск 12:59 относится к J6. C4 dev, JUnit и read-only проверки не расходуют лимит J7.

C3_ENGINEERING_STATUS=ACCEPTED, C3_FINAL_STATUS=FINAL_ACCEPTANCE_DENIED, C3_DISPOSITION=CLOSED_FOR_DEVELOPMENT / OPEN_FOR_RELEASE.
J7_DEV_ACCEPTANCE=ACCEPTED, J7_RELEASE_ACCEPTANCE=NOT_ACCEPTED, C4_DEV_BASELINE=ACCEPTED, C4_ACCEPTANCE=NOT_GRANTED, STAGE_C_ACCEPTANCE=NOT_GRANTED.

| Остаточный пункт | Статус |
| --- | --- |
| RB-1 / SB-RISK-03 | OPEN_UNPROVEN. CASE 25 CLOSED_AS_RESEARCH. Для релиза нужна подпись владельца (OPT-C) или отдельное решение. |
| RB-2 / RB-3 | Неполная атрибуция по V1.1.1 в историческом реестре J7. CASE 15, захват CLOSED. Чистый выход NOT_PROVEN, подпись residual risk отсутствует. |
| RB-4/5/6 | OPEN. Физический ввод CASE 19+27, CASE 22 (Use и серверный блок щитом), CASE 26 (Alt+Tab, 26(a) NOT_RUN). |
| S7 / V2 / Watchdog C4 | S7 REQUIRED, BLOCKED_HUMAN_INPUT. Два исторических UNKNOWN_OWNER. Watchdog C4 NOT_VERIFIED. |
| S5 | INCONCLUSIVE. Отсутствие чанков не наблюдалось в целевом игровом скане. |
| CASE 21A | CLOSED по правилу Qwen. Отдельный bound-JUnit PASS на замороженном J7 JAR подтвердил pending до F8, инвалидацию, отсутствие arm на прежнем дедлайне и допуск нового явного START после F9. |
| Прочие CASE | 10, 12, 21B–D, 23 и дефект #6 CLOSED. 23 runtime NOT_VERIFIED при двух bound-JUnit PASS, допускается Qwen. 16 и физический W в 20 PENDING_EVIDENCE. 17 SUPERSEDED_BY_CASE_18. 24 CLOSED (REPORTED). |

## M2 — перенос доказательств C4

Diff 6eed8abc11bbbfb0bfab187d0f937059bdcf3bcf..b1deae9022d0851844ba141a3a7f3ede929315c0 содержит два файла, +11/−1.
В коде изменён только предикат C4FabricExecution.loaded: ClientLevel.hasChunk заменён на клиентский источник чанков. Строки алгоритма выбора цели, сегментной математики, endpoint, HOME tolerance и терминалов не изменились. Предикат может изменить набор проверяемых позиций при незагруженных чанках.
Механическая проверка C4_EVIDENCE_TRANSFER выполнена. S1–S4 и S6 сохраняются как scoped evidence неизменённых путей из 6eed8ab для b1deae9. Происхождение PASS остаётся прежним. Для последовательной сборки этот перенос не является её игровым прогоном. S5 и S7 сохраняют собственные гейты.

On the December 3 candidate the radius-16 production scan observed 2,359 absent
positions while HOME remained safe. The hidden oak stayed intact on the server
and the task ended with zero credit. This closes the missing S5 development
observation on this candidate. See the [release report](../OVERNIGHT_REPORT.md).
