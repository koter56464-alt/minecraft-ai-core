# C3 — условия финальной приёмки и готовность J5

> **Historical Record:** This document is preserved strictly as archived historical evidence. Qwen arbitration, legacy stage gates, and frozen-contract bans recorded here are **retired** and do not govern active development. See [`AGENTS.md`](../AGENTS.md) for active policies and [`docs/ACCEPTANCE_STATUS.md`](ACCEPTANCE_STATUS.md) for current branch and verification status.

Актуальное решение Qwen: C3_ENGINEERING_STATUS=ACCEPTED, C3_FINAL_STATUS=FINAL_ACCEPTANCE_DENIED.
Ниже сохранена историческая готовность J5. [Реестр J7 и действующие release-гейты](C4_SEQUENTIAL_EXECUTION.md#реестр-j7-и-статусы).

Решение Qwen, переданное владельцем 20.11.2026. `C3=ACCEPTED_WITH_CONDITIONS`, `C3_FINAL_ACCEPTANCE=PENDING`. Кодовый HEAD `ae1699bd04fbe0718738dcc7c70d1e800213c63f`, исходный docs HEAD пакета `bc2a85d59bf60599440f5896d42e2b95043368dc`, J5 SHA-256 `a69e3c93bd925f8e8e182148c2bd566fe8605bea8baffd0ddf24689d60926849`. [Исторический пакет](https://github.com/koter56464-alt/minecraft-ai-core/blob/932460e7b4533069c8b95f3d15359006a4c1e7e1/docs/C3_QWEN_PACKET_DRAFT.md) сохраняет состояние до решения.

| Условие | Статус |
| --- | --- |
| C3-BLK-01 | OPEN. Один консолидированный прогон CASE_01–14 на J5 в минимальном профиле с валидным sidecar и согласованными оракулами. |
| C3-BLK-02 | ADOPTED_IN_DOCS. Протокол ниже обязателен. Применение на следующем прогоне ещё не наблюдалось. |
| C3-BLK-03 / C3-OBS-02 | OPEN. Список потоков и exit code восстановлены. Атрибуция двух остаточных non-daemon потоков не подтверждена. |
| C3-CARRY-01 | История сохранена. Авторитетный run3 — именованная копия. Источник run1 остаётся неатрибутированным. Ретроисправление не требуется. |
| C3-CARRY-02 / C3-CARRY-03 | Манифест тестов ниже. Документация C2 сверена. [C2 acceptance](STAGE_C2_ACCEPTANCE.md) |
| maxRadius | VARIANT_A_APPROVED / OBSERVED_BOUNDARY_V1. [Решение и ограничения](C3_MAX_RADIUS_AUDIT.md) |
| C4 | IMPLEMENTATION AUTHORIZED, ACCEPTANCE GATED_ON_C3_FINAL. Runtime с mcpfabric закрыт до baseline C3-BLK-03, инвентаризации C4-RISK-01 и утверждения правила V2 Qwen. |

Классы Qwen. **A** — runtime, связанный с JAR и commit (исторический run5 принят Qwen как A). **B** — подтверждающее поведение без привязки к сборке (run1–4, без переноса на J5 и без зачёта для FINAL). **C** — автоматические доказательства, связанные со сборкой (JUnit 143/0/1). **D** — статическое read-only доказательство (diff, аудит `maxRadius`, текущая матрица готовности).

## C3-EVIDENCE-PROTOCOL-01

Один sidecar на прогон, вне Git, рядом с именованной копией лога. Обязателен для всех будущих ручных прогонов C3/C4. Использовать следующие поля:

```text
RUN_ID=<UUID прогона>
SESSION_ID=<идентификатор сессии из игрового лога>
UTC_START=<дата и время начала ISO 8601 UTC с Z>
UTC_END=<дата и время завершения ISO 8601 UTC с Z>
GIT_HEAD=<полный SHA проверяемого HEAD>
GIT_STATUS_PORCELAIN_EMPTY=<yes/no>
JAR_PATH=<абсолютный путь установленного JAR в mods>
JAR_SHA256=<SHA-256 установленного JAR>
BUILD_LIBS_JAR_SHA256=<SHA-256 JAR в fabric/build/libs>
JAR_MATCH=<yes/no>
MOD_COUNT=<общее число записей MOD_LIST>
MOD_LIST=<список id и версий с указанием источника, включая версию Loader>
PROFILE_NAME=<точное имя профиля>
LOG_SOURCE_PATH=<абсолютный путь latest.log>
LOG_COPY_PATH=<абсолютный путь именованной копии>
LOG_SHA256=<SHA-256 latest.log>
LOG_COPY_SHA256=<SHA-256 именованной копии>
ARCHIVE_PATH=<абсолютный путь архива или N/A>
ARCHIVE_SHA256=<SHA-256 архива или N/A>
CASE_COVERAGE=<список CASE_ID, результат, строки журнала и ссылки на дополнительные снимки>
```

1. До запуска зафиксировать HEAD, фактический результат `git status --porcelain`, связь кода со сборкой и хэши обоих JAR. Для документационного потомка J5 явно указать связь `GIT_HEAD` с build HEAD `ae1699b` и приложить проверку отсутствия кодового diff. Для CLASS_A требуется совпадение JAR из `mods` и `build/libs` с зафиксированной сборкой. Отдельный хэш загруженных классов не требуется.
2. Для C3 использовать `MINIMAL_ATTRIBUTABLE`: J5, Baritone API Fabric 1.20.0, Fabric API и Fabric Loader. Исключить mcpfabric и остальные сторонние моды. Зафиксировать список и число, включая правило учёта вложенных модулей Fabric API, и сверить со стартовым логом Loader.
3. После завершения побайтово скопировать `latest.log` и сверить два хэша. При расхождении архива и именованной копии авторитетна именованная копия. Расхождение записать явно. Если архив создаётся, посчитать SHA-256 готового файла и держать sidecar с этим полем снаружи архива.
4. Отсутствие обязательного поля переводит прогон в CLASS_B. Поля архива остаются в sidecar и помечаются `N/A`, если архива нет. Для C3-BLK-01 все CASE_01–14 должны наблюдаться в одном журнале. Необъяснённый MCAICORE-маркированный WARN/ERROR означает FAIL. Штатные записи, в том числе `emergency_stopped`, отмечаются в покрытии.

## C3-CARRY-02 — манифест JUnit

| Проверка J7 | Тест |
| --- | --- |
| Порядок drain, терминал, release | `dev.mcaicore.StageC3ExternalTaskTest#terminalDrainsThroughStageBThenRecordsBeforeReleasingTheToken` |
| Граница аренды | `dev.mcaicore.StageC3ExternalTaskTest#leaseDeadlineKeepsEarlierCreditAndExcludesNewlyDrainedProof` |
| Запоздавшая репликация | `dev.mcaicore.StageC3ExternalTaskTest#proofThatHasNotReplicatedIsExcludedFromTheTerminalDelta` |
| Отзыв при смене жизни | `dev.mcaicore.StageC3ExternalTaskTest#respawnRevokesOnceButAnIdleLifeChangeDoesNotAdvanceEpoch` |
| Пауза и чужой токен | `dev.mcaicore.StageC3ExternalTaskTest#settleFreezesInPauseAndIgnoresReceiptsForAnyOtherToken` |
| Верхний предел settle | `dev.mcaicore.StageC3ExternalTaskTest#settleQuarantinesOnlyTheRevokedTokenAtItsHardLimit` |
| Перехват GUARD и F9 | `dev.mcaicore.StageC3ExternalTaskTest#guardRevocationAndPhysicalOverrideUseOneF9Reset` |

Подготовка игрового прогона приведена в [runbook J7](C3_J7_RUNTIME_RUNBOOK.md).

Точные имена сверены по исходникам `ae1699b`, утверждениям внутри тестов и сохранённым `build/test-results/test/TEST-*.xml`. Проверки выполнены ранее. Здесь тесты не запускались.

| Контракт | Класс#метод | Что проверяет |
| --- | --- | --- |
| renew-success | `dev.mcaicore.StageC3ExternalTaskTest#renewOwnsTheOnlyCommandCacheAndChecksReadinessBeforeTask` | ACCEPTED, lease=600, прежние owner и epoch. |
| renew при финализации | `dev.mcaicore.StageC3FinalizingDropsTest#finalizationRemainsEligibleForRenewAndStop` | RENEW и STOP допустимы в FINALIZING_DROPS. RENEW не меняет epoch. |
| lease-expiry | `dev.mcaicore.StageC3ExternalTaskTest#renewItselfExpiresAtBoundaryAndF9AcknowledgesAwaiting` | На границе 600 тиков RENEW отклонён, TASK_LEASE_EXPIRED, маршрут отменён, F9 возвращает IDLE. |
| lease-expiry на тике без RENEW | `dev.mcaicore.StageC3ExternalTaskTest#tickExpiresLeaseAndAwaitingAllowsASeparateExplicitStart` | Тик движка завершает задачу по сроку, возможен отдельный START. |
| epoch-before-commandId | `dev.mcaicore.StageC3ExternalTaskTest#renewOwnsTheOnlyCommandCacheAndChecksReadinessBeforeTask` | Старый epoch при уже принятом commandId даёт STALE_EPOCH. С актуальным epoch тот же ID даёт DUPLICATE_COMMAND. |
| duplicate-taskId | `dev.mcaicore.StageC3ExternalTaskTest#taskRingKeepsMostRecent64AcceptedIdsAndIgnoresRejections` | Повтор 64 принятых ID отклонён. Отклонённый ID не резервируется. |
| radius-limits | `dev.mcaicore.StageC3ExternalTaskTest#validatesTargetCountRadiusAndAirOrUnbreakableBlocks` и `dev.mcaicore.StageC3ExternalTaskTest#validatesSessionEpochCommandOwnerStatusWorldInputAndTaskInOrder` | 0 и 65 отклонены, 1 и 64 приняты. Это проверка валидации параметра. |
| CONFIRMED | `dev.mcaicore.StageC3FinalizingDropsTest#pickupBeforeReceiptAndMissingEntityKeepsTokenThroughTickFour`, `dev.mcaicore.StageC3FinalizingDropsTest#delayedEntityAndReceiptSurviveFourEmptyReplicationTicks`, `dev.mcaicore.StageC3FinalizingDropsTest#confirmationAlreadyPresentAtEntryCompletesImmediately` | Засчитанная квитанция приводит к COMPLETED_CONFIRMED с delta=1, включая задержку и квитанцию при входе. |
| UNCONFIRMED | `dev.mcaicore.StageC3FinalizingDropsTest#absentDropAndNoInventoryGainCanFinishEarly` и `dev.mcaicore.StageC3FinalizingDropsTest#observedPickupWithNoReceiptWaitsFifteenUnpausedTicksEvenIfInventoryFalls` | COMPLETED_UNCONFIRMED с delta=0 для NO_PENDING_DROPS и после тайм-аута без квитанции. |

## C3-BLK-03 — атрибуция C3-OBS-02

Источники в `%APPDATA%/ModrinthApp/profiles/Minecraft-AI-Core-local`:

- `logs/latest.log`, SHA-256 `8ca33e74519383f1de4add9b5263e83eb992e5abacd592e664928c60f7a41056`. Сессия `5d3999f2-a71d-41c8-9ecf-d40abe6c18c9`, отмена маршрута 21:48:27 (строка 1034), сообщение watchdog в 21:48:44 (1040).
- `crash-reports/crash-2026-11-20_21.48.44-client.txt`, SHA-256 `ce724852f9d196e26b0b91773a1588f59ef34b62fd5fe325de1aa3b21c2bea94`. `Client shutdown from post-main`, стек watchdog (5–10), дамп потоков (21 и далее), Baritone 1.20.0 (1419). В профиле также присутствовал mcpfabric (1559).
- `logs/launcher_log.txt`, SHA-256 `21fe0b506384e2a4e5d499e329f147d6c936f57892b42b23bf75e9e0064018a6`. Строка 936 связывает сессию, 1037 — отмену, 1043 — сообщение watchdog. Строка 1050 содержит **exit code `0xfffffff8`** (−8 при знаковом 32-битном представлении). Выход был аварийным.

Полный список заголовков без флага `daemon` в дампе:

| Поток | Доказательство | Классификация V1 |
| --- | --- | --- |
| DestroyJavaVM (463) | RUNNABLE, строка 24, без прикладного стека | Координатор завершения JVM. Отдельно от четырёх worker-потоков. |
| pool-11-thread-1 (292) | WAITING, `baritone.o$a.run`, 27–41 | WARN / SB-RISK-02. |
| pool-11-thread-2 (293) | TIMED_WAITING, `baritone.o.b` и `baritone.o$$Lambda`, 76–88 | WARN / SB-RISK-02. |
| pool-11-thread-3 (398) | WAITING, `SynchronousQueue.take` → `ThreadPoolExecutor.getTask`, 46–58 | NOT_VERIFIED по владельцу. Исключение V1 не подтверждено. |
| pool-11-thread-4 (399) | WAITING, тот же Java-стек и тот же объект ожидания, 61–73 | NOT_VERIFIED по владельцу. Исключение V1 не подтверждено. |

Байткод Baritone 1.20.0 связывает `baritone.o` с `baritone.a.a()`, а его executor использует `SynchronousQueue`. Общий префикс и форма двух пустых Java-стеков совместимы с этим пулом. В дампе нет идентичности executor, связывающей эти два worker с Baritone. Их нельзя понизить до WARN по имени. При применении V1 к приёмке это остаточные non-daemon вне подтверждённого исключения, поэтому **V1 FAIL по критерию допуска остаточных потоков**. Владелец двух потоков остаётся NOT_VERIFIED.

В собранном дампе нет кадров `dev.mcaicore.*` и нет non-daemon стеков, атрибутированных Litematica, EMF, Xaero или SkinShuffle. Ошибки этих модов в run5 остаются отдельным наблюдением полного модпака. Причина сбоя формирования отчёта и полная атрибуция завершения — **NOT_VERIFIED**. Для C3-BLK-03 нужен **CASE_15** в минимальном профиле без mcpfabric: штатный GUI-выход, exit code, наличие crash report и список non-daemon. Дамп run5 уже содержит список потоков, поэтому jstack сейчас не нужен. Один узкий снимок применим лишь при отсутствии списка в новом отчёте в рамках разрешения Qwen. Если список есть, но владелец снова не установлен, результат остаётся NOT_VERIFIED.

## C3-BLK-01 — готовность J5 к CASE_01–14

Нумерация по §4.1 решения Qwen. Проверены код `ae1699b` и методы из J5 через `javap`. READY означает наличие входа и доступного оракула. Это статическая оценка, без игрового PASS.

| Case | J5 | Оракул и ограничения |
| --- | --- | --- |
| CASE_01 · START при вводе | READY | Отложенный `/mcaicore start ... --task <id> --delay <ticks>` с закрытым чатом на тике исполнения. `REJECTED_HUMAN_INPUT_ACTIVE retryable=true`, одинаковый epoch. |
| CASE_02 · START после отпускания | READY | Повторить тот же taskId без ввода. `dev start outcome=ACCEPTED`, epoch +1, AGENT и RUNNING в `control_diag` или status. |
| CASE_03 · физический перехват AGENT | READY | Физический WASD/Jump/Sneak. `control_transition kind=HUMAN_OVERRIDE`, epoch +1. Status показывает `CANCELLED_BY_HUMAN` и снятый маршрут. |
| CASE_04 · GUARD отменяет задачу | READY | При активной задаче `GUARD_REVOKE`, epoch +1, `CANCELLED_BY_GUARD`. После восстановления status без активной задачи и маршрута. |
| CASE_05 · GUARD_RELEASE и F9 | READY | `GUARD_RELEASE` и `AWAITING_EXPLICIT_COMMAND`, затем `HUMAN_RELEASE reason=LOCAL_F9`, NONE/IDLE, ещё +1 к epoch. |
| CASE_06 · STOP активного пути и позиция | GAP | `/mcaicore stop <reason> --task <id>`, `pathing=true` до и все флаги false после через status, `dev stop outcome=ACCEPTED`. Нет XYZ в `StatusSnapshot`, `control_diag` и `guard_diag`. Нужны кадры ванильного F3 с координатами до/на STOP и после, лучше непрерывное видео с командой и контрольными снимками. Учитывать точность отображаемых координат. |
| CASE_07 · ввод в FINALIZING_DROPS | READY | Сценарий с реально наблюдаемым окном ожидания дропа. Нужны FINALIZING_DROPS до перехода, физический ввод в окне, `HUMAN_OVERRIDE` и status с `CANCELLED_BY_HUMAN`. `humanOverrideAvailable=true` недостаточно. При завершении в том же тике проба не доказывает перехват. |
| CASE_08 · успешный RENEW | READY | `/mcaicore renew --task <id> --epoch <E>`. Status до и после с теми же taskId, AGENT и epoch. Сравнить deadline как `activeWorldTick + leaseExpiresInTicks`, потому что счётчик после RENEW может уже быть ниже 600. |
| CASE_09 · lease expiry без RENEW | READY | Оставить задачу активной 600 непаузных world ticks. `c3_terminal` содержит `TASK_LEASE_EXPIRED`, NONE, `AWAITING_EXPLICIT_COMMAND`. Свежий status подтверждает снятый маршрут. Подготовить задачу с незавершённой целью и непрерывным прогрессом. PLANNING_TIMEOUT (120), STUCK_TIMEOUT (60 без прогресса), Guard и ранний терминал не годятся для этого кейса. |
| CASE_10 · явная пауза Esc | GAP | J5 читает `Minecraft.isPaused()`, часы стоят в `CoreEngine.observeWorldTick()`. `/mcaicore status` печатает `paused` и `activeWorldTick`, но в открытом Esc команда недоступна. Автоматического снимка с обоими полями при входе в паузу нет. Видео и status до/после дают косвенную проверку. До прогона нужен согласованный оракул явного `paused=true`. |
| CASE_11 · STOP → новый START | READY | Status после принятого STOP и после принятого START с новым ID до нового терминала. Сравнить все `lastTask*` при отличающемся `activeTaskId`. |
| CASE_12 · WRONG_OWNER с источником | GAP | F6 и dev START пишут одинаковый префикс `MCAICORE dev start` без поля source. Снять F6 с видимым вводом на видео или явно задать источник через запись ввода dev-команды с уникальным `--task` и тем же ID в логе. Нужен status с HUMAN и отказ `REJECTED_WRONG_OWNER retryable=false` при прежнем epoch. |
| CASE_13 · подтверждённые дропы | READY | `integrated_block_spawn` / `integrated_block_ledger_linked`, `integrated_pickup attribution=CREDITED`, `c3_terminal` с `COMPLETED_CONFIRMED` и delta≥1. Повторить в минимальном профиле. |
| CASE_14 · повтор taskId | READY | `REJECTED_DUPLICATE_TASK_ID retryable=false`, epoch прежний, status сохраняет предыдущий терминал. |

Предстартовые пробелы. Для CASE_06 подготовить позиционную фиксацию, для CASE_12 — наблюдаемое доказательство источника. Для CASE_10 J5 штатно не выдаёт требуемый явный снимок из открытого Esc. Реальный прогон, правка кода и новые пробы в рамках этого аудита не выполнялись.
