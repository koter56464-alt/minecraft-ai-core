# Known Issues

SB-RISK-02: Baritone 1.20.0 shutdown thread retention

With baritone-api-fabric-1.20.0 present, quitting to title through the standard
GUI path may leave Baritone's static non-daemon ThreadPoolExecutor workers alive
after Minecraft post-main has completed. In the Minecraft 26.3 release client,
this can cause ClientShutdownWatchdog to terminate the JVM after approximately
15 seconds with EXIT_CODE=-8 and create a crash-*-client.txt report.

Evidence from jstack dumps attributes the residual non-daemon threads to
pool-4-thread-1..3 and Baritone frames such as baritone.o$a.run and baritone.o.b.
Static analysis of mcaicore-0.3.0-dev.jar found no direct thread creation
mechanisms inside mcaicore.

This is accepted as an upstream-suspected residual risk of the Baritone 1.20.0
dependency. It does not prove that mcaicore cannot indirectly participate in
activating or retaining the pool. It also does not guarantee the completion of
Baritone asynchronous cache writes during shutdown.

Re-evaluation is required if Baritone is updated, replaced, patched, or if
mcaicore introduces any executor, thread factory, shutdown hook, or lifecycle
management affecting client shutdown.

## Evidence Boundaries

### 3.1. Статическая проверка `mcaicore`

Разрешено утверждать:
> В `mcaicore-0.3.0-dev.jar` и исходных деревьях `src/main`, `fabric/src` не обнаружено прямых механизмов создания потоков или управления жизненным циклом JVM-потоков: `new Thread`, `Executors`, `ThreadPoolExecutor`, `ScheduledThreadPoolExecutor`, `ForkJoinPool`, `CompletableFuture`, `Timer`, `ThreadFactory`, `ExecutorService`, `addShutdownHook` и родственные конструкции не найдены. Байткод-проверка всех 67 классов канонического JAR также не выявила соответствующих вызовов.

Обязательная оговорка:
> Это исключает обнаруженные прямые механизмы создания потоков в `mcaicore`, но само по себе не исключает косвенную инициализацию исполнительных механизмов внутри зависимостей, включая Baritone, через события, классы интеграции или загрузку зависимых библиотек.

### 3.2. Атрибуция остаточных потоков

Разрешено утверждать:
> По данным `jstack`-дампов, остаточные non-daemon потоки `pool-4-thread-1..3` содержат кадры `baritone.o$a.run`, `baritone.o.b` и ожидают в `ThreadPoolExecutor.getTask` / `LinkedBlockingQueue.take` / `SynchronousQueue.take`. Статический анализ `baritone-api-fabric-1.20.0.jar` сопоставляет этот пул со статическим `ThreadPoolExecutor`, создаваемым в `baritone.a.a()`.

Обязательная оговорка:
> Атрибуция к пулу Baritone подтверждена статически и по дампам потоков с высокой уверенностью. Однако независимый runtime-прогон без `mcaicore` не выполнялся, поэтому нельзя считать строго доказанным, что `mcaicore` не участвует в активации или удержании этого пула через интеграционные события.

### 3.3. Поведение ванильного `ClientShutdownWatchdog`

Разрешено утверждать:
> Для релизного клиентского JAR Minecraft 26.3 подтверждено, что после штатного пути `exitWorldAndClose()` в `Main.class` безусловно запускается `ClientShutdownWatchdog` с таймаутом около 15 секунд, записью `crash-*-client.txt` и завершением процесса с кодом `-8`.

Обязательная оговорка:
> Поведение при альтернативных путях закрытия клиента, например через window close callback, а также полнота сброса асинхронных кешей Baritone в этих сценариях отдельно в runtime не тестировались.

### 3.4. Фикс в ветке Baritone 1.21.4

Разрешено упоминать:
> В исходниках ветки Baritone 1.21.4 присутствует изменение, связанное с использованием `ThreadFactory` и `setDaemon(true)` для потоков с именами вида `Baritone-*`. Это согласуется с гипотезой о том, что аналогичная проблема признана или исправляется в более новых ветках.

Обязательная оговорка:
> Совместимость этого фикса с `baritone-api-fabric-1.20.0`, а также его влияние на завершение фоновых записей кешей Baritone отдельно не проверялись.

## SB-RISK-03 — происхождение дропа при быстром перезапуске

Гейт provenance Stage B остаётся замороженным. C3 дренирует квитанции текущего `taskToken`, записывает терминал с подтверждённой `delta` и освобождает токен. Квитанции, которые к терминалу не прошли сверку с клиентским инвентарём, исключаются с маркером `proof_excluded_at_terminal`. В `PickupProof` отсутствуют серверный тик подбора и позиция исходного блока. Поэтому допуск определяется клиентским `activeWorldTick` дренажа и результатом Stage B. При `activeWorldTick >= leaseDeadline` новые зачёты прекращаются, прежняя подтверждённая `delta` сохраняется.

После отмены новый START ждёт минимум 20 активных мировых тиков и проверяет остаток только по токену отменённой задачи. На 100-м активном тике остаток этого токена помещается в карантин, и этот гейт перестаёт блокировать START. Esc не расходует окно. Эти меры сужают окно смешения событий при быстром перезапуске. `COMPLETED_CONFIRMED` подтверждает согласованный подбор по Stage B, но не даёт абсолютной гарантии происхождения при быстром перезапуске или проверки позиции исходного блока.

## Mandatory Review Triggers

REVIEW_TRIGGER_1=BARITONE_VERSION_CHANGE
REVIEW_TRIGGER_2=BARITONE_REPLACED_BY_OTHER_MOD
REVIEW_TRIGGER_3=MCAICORE_INTRODUCES_THREADS
REVIEW_TRIGGER_4=MCAICORE_INTRODUCES_EXECUTORS
REVIEW_TRIGGER_5=MCAICORE_ADDS_SHUTDOWN_HOOKS
REVIEW_TRIGGER_6=ALTERNATIVE_CLIENT_CLOSE_PATH_IS_TESTED
REVIEW_TRIGGER_7=BARITONE_CACHE_SHUTDOWN_BEHAVIOR_IS_INVESTIGATED
REVIEW_TRIGGER_8=UPSTREAM_ISSUE_PUBLISHED_OR_REJECTED

Особенно важно:
- при обновлении Baritone правило `WATCHDOG_VERIFICATION_RULE_SB_RISK_02_V1` автоматически перестаёт действовать;
- при появлении любого потока `mcaicore-*` статус `MCAICORE_DIRECT_THREAD_CREATION_COUNT=0` аннулируется и требует отдельного арбитражного решения.
