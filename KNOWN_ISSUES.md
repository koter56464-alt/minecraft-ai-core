# Known limitations and release status

Stage B was accepted with a known shutdown risk. C3/J7 is closed for development under conditions. Physical input and receipt-boundary cases remain open for release. Sequential C4 has scoped development acceptance at the historical tag. The later pickup, HOME, N1, N2 and MCP changes are development candidates.

* **Human priority.** The client GameTest exercises mouse and rebound keyboard Attack during C3, rebound keyboard Use during SurvivalGuard, a server-credited shield block across F8, and a fresh F9 after overlapping stop and release inputs. It uses simulated Minecraft input events in an integrated world. Physical-device checks and held input across real focus changes remain open.
* **Provenance.** The open cross-task case is an old, untagged mining action that first enters the server break hook after the next task arms. The model credits the new task. Production reachability remains unproven. Tagged receipts have token and settlement checks.
* **Navigation and HOME.** The packaged native-navigation test observed a moving C4 route, simulated rebound Sneak takeover, route cancellation, cleared forced inputs and restoration of the break/place settings. HOME ground validation rejected a genuinely absent client chunk, and C3 terminated with zero credit when the server withdrew the player's chunk. The distinct S5 oak scan still needs an absent chunk within the scan radius and a fully supported HOME. S7 needs physical input. Native HOME completion and equivalence with older runtime artifacts remain open.
* **Scope.** Development targets a single-player integrated server and loaded terrain. Dedicated-server operation, autonomous Nether mining and compatibility outside the documented version set are unverified.
* **Shutdown.** The packaged client exits −8 after gameplay completes. A dependency-only control reproduced the failure. JFR attributed all four residual pool workers in the packaged baseline to Baritone. An upstream 26.3 CI build exited normally in the control fixture. Cache durability and release approval remain open. [Shutdown comparison and worker evidence](docs/shutdown-verification.md)

Run the registered client tests from the repository root with JDK 25 and `./fabric/gradlew -p fabric runClientGameTest`. Loom creates a disposable profile under `fabric/build/run/clientGameTest/`. The final run logged assertion-pass markers for human control, native navigation takeover, and HOME/C3 chunk residency. The client then exited `-8` and Gradle returned `1`. [Shutdown comparison](docs/shutdown-verification.md)

## Historical shutdown findings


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

J7 Session 3 reproduced exit `-8` following GUI Quit. The post-main report shows
four residual workers. Two have direct Baritone frames. A third ran the Baritone
cache-save runnable, and the fourth shares that worker's queue transferer in the
same dump. RB-2 remains open under the V1.1.1 checklist. Session 3 has no
pre-quit thread dump for cross-capture Java ID matching, and Quit-to-exit elapsed
time was 15.828 s against the 60 s keepAlive. The cache writes logged before
Watchdog do not establish full save durability. RB-3 remains an upstream residual
risk requiring owner sign-off.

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

В Session 3 отказ внутри settle и последующее принятие START подтверждены по журналу. Барьер применим только к tagged-пути с уже захваченным токеном A. Контрольная доставка того же события при активной A даёт A кредит. Untagged-контрпример имеет статус `MODEL_PROVEN`: старое действие без токена впервые входит в серверный `openBreak` после arm B и даёт B ложный кредит `confirmedDelta(B)=1` в модели. Достижимость не доказана на production-пути.

`CASE25_ITERATION_01=CLOSED_MODEL_ONLY`, `L2=NOT_REACHED`, `SB_RISK03=OPEN_UNPROVEN`. N6 остановлен до запуска по S3: закреплённый мод J7 имеет `environment: client`, а публикация `armedTask` и сверка квитанций требуют клиентского `IntegratedServer`. RB-1 открыт. CASE_25 остаётся открытым для релиза. См. [реестр J7](docs/C3_J7_RELEASE_GATES.md).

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
