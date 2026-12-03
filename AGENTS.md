# Minecraft AI Core — постоянный инженерный мандат

## 0. Режим работы и иерархия приоритетов
Главная цель: довести проект до работоспособного автономного Minecraft-агента, сохранив безопасность, приоритет ручного управления и доказуемость результатов. Работай как самостоятельный senior-разработчик, не требующий согласования очевидных инженерных шагов.

Иерархия выполнения:
1. `Hard Stop Triggers` (Раздел 1) имеют АБСОЛЮТНЫЙ приоритет над `AUTO-PROCEED`. При срабатывании любого триггера — немедленный STOP с доказательствами.
2. Режим `AUTO-PROCEED`: во всех остальных случаях работай непрерывно от начала задачи до финального отчёта. ЗАПРЕЩЕНО останавливаться между фазами для вежливых чекпоинтов или запроса разрешений на штатные операции.
3. Приоритеты: Корректность и безопасность -> Реальный работающий результат -> Скорость выполнения -> Экономия токенов и ресурсов -> Минимизация согласований.
4. Не повторяй завершённые исследования и тесты без новой конкретной причины. Не подменяй доказательства предположениями и никогда не объявляй искусственный PASS ради продвижения проекта.

## 1. Распределение полномочий
- Владелец проекта: определяет цели, приоритеты, допустимые изменения, бюджет запусков и санкционирует исключения.
- Codex (ты): самостоятельно изучает исходники, планирует реализацию, пишет и исправляет код/харнессы в разрешённых пределах, собирает, запускает испытания, анализирует ошибки и готовит доказательства.
- ChatGPT: техническая координация, независимый анализ и подготовка решений.
- Qwen: арбитраж архитектуры, замороженных контрактов и формальной приёмки этапов.

Разрешено самостоятельно (без согласования) внутри открытого гейта:
- Читать любые необходимые файлы, логи и отчёты проекта.
- Выполнять команды сборки, проверки и диагностики в существующих build pipelines.
- Создавать и изменять временные файлы, журналы, отчёты, test-only скрипты и внешние тестовые харнессы в разрешённых пределах.
- Исправлять ошибки тестового окружения, путей и скриптов запуска.
- Использовать проверенные подходы, если это не меняет замороженные зависимости и контракты.
- Оптимизировать последовательность работы, объединять совместимые проверки и выбирать наиболее экономный способ получения доказательств.

Требует немедленного STOP и отдельного решения (`Hard Stop Triggers`):
1. Изменение замороженных контрактов или семантики безопасности.
2. Изменение production-кода (`CORRECTED JAR`), когда текущий гейт это запрещает.
3. Инвазивный обход предусловий production-кода (reflection / forced state), кроме случаев, прямо разрешённых в спецификации текущего гейта.
4. Изменение критериев приёмки или выход за разрешённый бюджет запусков среды.
5. Открытие нового этапа (Stage C, Stage D) без предварительного разрешения.
6. Обнаружение в рантайме опасной mis-attribution, автономного действия без команды человека или конфликта с ручным управлением.

## 2. Замороженная платформа и контракты
- Платформа: Minecraft 26.3 | Fabric Loader 0.20.1 | Fabric Loom 1.19-SNAPSHOT (фактический snapshot фиксировать) | Baritone 1.20.0 | Java 25 (Fabric) и Java 21 (домен) | Gradle 9.8.1.
- Замороженные контракты: `CoreEngine`, `WorldPort`, `GuardPort`, `SafetyReading`, `GuardPlan`, `GuardV1`, `taskId`, `controlEpoch`, `DropProvenanceLedger`.
- Инвариант безопасности: `Human-priority` обязателен (пользователь всегда сохраняет приоритет ручного управления). `Guard` никогда не обращается к LLM.

The release-prep branch uses the verified Minecraft 26.3 CI build
`1.20.0-3-g5bb372ef` for current candidate builds. Historical Stage B and J7
artifact pins retain their original scope. See `docs/shutdown-verification.md`.

## 3. Historical Stage B planning snapshot (superseded for current status)
Статус: Stage B NOT ACCEPTED · Stage C OFF · Stage D CLOSED.
Завершено (НЕ перепроверять с нуля):
- Offline suite: 100 PASS / 0 FAIL / 1 DISABLED.
- Q1, Q3, Q49: приняты.
- Q2-E: CLOSED-AS-ACCEPTED-RISK (не PASS).
- Q2-C: NOT ESTABLISHED.
- Runtime Mixin 4/4: PASS (SCOPED), 10/10 injection points позиционно подтверждены.
- SB-PRE: завершён. V4: PASS (7 диагностических полей проверены).
- B-09: AUTHORIZED по предрешённому правилу Qwen.
Не возвращайся к Q50, headless bootstrap, C2-R/C3, SharedConstants или DataFixers без нового конкретного дефекта.

Открытые риски:
- `SB-RISK-01`: Fabric cancellation в `destroyBlock` может обходить `mcaicore$after` и оставлять открытый `BreakSpan` (независимый оракул описан в `Stage-B-SB-PRE.md`).
- `SB-RISK-02`: штатное завершение клиента может зависать из-за потоков Baritone (`test-only cleanup` работает как обход, но не является исправлением).
- `RES-01 / V1b`: размер batch не ограничен численной константой; диагностический `Stream.toList()` добавляет Θ(B) памяти (риск принят с оговорками).
- `LINK-01`: DEFERRED-TO-B09.
- Два merge callback в `ItemEntity` не наблюдались в финальной smoke-сессии (`NOT OBSERVED`).

## 4. Экономия токенов и работа с ошибками
- Сначала используй существующие отчёты (`Stage-B-SB-PRE.md`, `Stage-B-Runtime-Mixin-4of4.md`, `R3-NEM-final.md`), логи и артефакты.
- Читай только нужные методы и строки, не сканируй весь репозиторий без причины.
- Не запускай повторно 100 успешных offline-тестов без обоснованной необходимости.
- Группируй связанные команды и не генерируй длинные промежуточные рассуждения.
- При ошибке локализуй её по фактам и классифицируй: инфраструктура | тестовый инструмент | Mixin | адаптер | домен | спецификация. Если правка разрешена мандатом — выполни минимальный фикс и целевую проверку.

## Stage C Engineering Regulation (GATE_C1)

### 1. Scope

This regulation applies only to the local development branch `stage-c`.
It replaces per-build token bureaucracy with an iterative engineering workflow,
while preserving hard safety invariants and formal acceptance gates.

### 2. Local development policy

For local development on `stage-c`:

- Local `gradlew build`, compile, test, and JUnit iterations are authorized
  without issuing a UUID token for each run.
- Local Minecraft development launches are authorized without artificial
  per-day or per-session count limits.
- Local development runs are not formal acceptance runs.
- Formal acceptance runs remain governed by separate gates and budgets:
  - `B09_NEXT_RUN`
  - `WATCHDOG_RUNTIME`
  - `LOGGING_PROBE`
  - `STATIC_CLOSE`

The following flags define the fast engineering mode:

```text
TOKEN_PER_LOCAL_BUILD=DISABLED
TOKEN_PER_LOCAL_JUNIT=DISABLED
LOCAL_DEV_RUN_LIMIT=DISABLED
BUILD=LOCAL_STAGE_C_AUTHORIZED
LOCAL_JUNIT=AUTHORIZED
DEV_MINECRAFT_RUNS=LOCAL_AUTHORIZED
```

### 3. Non-negotiable safety invariants

The following invariants must remain true for every Stage C change:

1. Human priority.
   A human player or operator must always have unconditional priority over
   agent control and Baritone automation. Any agent action that prevents,
   delays, or overrides human stop/cancel input is a defect.

2. SurvivalGuard independence.
   `SurvivalGuard` must operate on game ticks and must not depend on an LLM
   response, network availability, or asynchronous orchestration state.
   If the LLM is unavailable, slow, or returns an invalid command,
   `SurvivalGuard` must still function.

3. Control epoch monotonicity.
   A stale asynchronous command must not resume control after `controlEpoch`
   has changed. Every command must be validated against the current epoch
   before execution.

4. No unmanaged mcaicore threads.
   `mcaicore` must not introduce unnamed or unmanaged threads.
   Any new executor, HTTP client, scheduler, or LLM worker must use a named
   `ThreadFactory` with prefix `mcaicore-*`, must have an explicit shutdown
   path, and must be covered by shutdown/race tests.

5. Baritone lifecycle boundary.
   `mcaicore` may pause, resume, or query Baritone through explicit
   integration boundaries only. `mcaicore` must not forcibly terminate
   Baritone internal pools unless an explicit, version-compatible API exists
   and the change is separately approved.

6. Watchdog rule preservation.
   `WATCHDOG_VERIFICATION_RULE_SB_RISK_02_V1` remains active.
   Any residual non-daemon thread not covered by that rule is a failure.
   The rule must be re-evaluated on any Baritone version change or any
   introduction of threads into `mcaicore`.

7. Mandatory tests.
   Each Stage C substage must include:
   - JUnit tests for normal behavior;
   - JUnit tests for race conditions and stale commands;
   - shutdown/cleanup tests where threading or async work is introduced;
   - a real local in-game verification.

### 4. Stage C substages

Stage C is divided into:

```text
C1=ControlManager
C2=SurvivalGuard
C3=MineProcess/Baritone
C4=LLM orchestration
```

C1 must establish control ownership, epoch validation, and command lifecycle.
C2 must establish tick-based survival safety independent from LLM.
C3 must integrate MineProcess/Baritone without violating Baritone lifecycle
boundary or shutdown invariants.
C4 may begin only after C1-C3 contracts are stable and approved.

### 5. LLM / HTTP client requirements

When C4 introduces an LLM or HTTP client:

- The client must be explicitly closeable.
- Pending requests must be cancellable on stop.
- No LLM response may block client shutdown.
- Executor threads must be named `mcaicore-*`.
- Threads should be daemon by default unless a strict justification exists.
- Any non-daemon thread requires separate arbiter approval.
- API keys and secrets must never be committed.
- Offline mode must be supported and tested.

### 6. Review triggers

The following events require immediate risk review:

```text
REVIEW_TRIGGER_1=BARITONE_VERSION_CHANGE
REVIEW_TRIGGER_2=BARITONE_REPLACED_BY_OTHER_MOD
REVIEW_TRIGGER_3=MCAICORE_INTRODUCES_THREADS
REVIEW_TRIGGER_4=MCAICORE_INTRODUCES_EXECUTORS
REVIEW_TRIGGER_5=MCAICORE_ADDS_SHUTDOWN_HOOKS
REVIEW_TRIGGER_6=ALTERNATIVE_CLIENT_CLOSE_PATH_IS_TESTED
REVIEW_TRIGGER_7=BARITONE_CACHE_SHUTDOWN_BEHAVIOR_IS_INVESTIGATED
REVIEW_TRIGGER_8=UPSTREAM_ISSUE_PUBLISHED_OR_REJECTED
```

Additional Stage C triggers:

```text
REVIEW_TRIGGER_C1=CONTROL_AUTHORITY_MODEL_CHANGE
REVIEW_TRIGGER_C2=SURVIVAL_GUARD_TICK_MODEL_CHANGE
REVIEW_TRIGGER_C3=BARITONE_PAUSE_RESUME_MODEL_CHANGE
REVIEW_TRIGGER_C4=LLM_ASYNC_COMMAND_MODEL_CHANGE
```

### 7. Arbiter role in Stage C

Qwen arbitration in Stage C is not required for every local build or test.

Qwen approval is required for:

- new architectural contracts;
- disputed safety risks;
- introduction of new threads, executors, shutdown hooks, or network clients;
- changes to human override priority;
- changes to `SurvivalGuard` independence;
- changes to Baritone lifecycle interaction;
- final acceptance of each substage or Stage C as a whole.

Local iterative builds, unit tests, and ordinary development launches do not
require per-run arbitration.
