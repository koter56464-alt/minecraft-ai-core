# C3 — один консолидированный dev-прогон J6

> **Historical Record:** This document is preserved strictly as archived historical evidence. Qwen arbitration, legacy stage gates, and frozen-contract bans recorded here are **retired** and do not govern active development. See [`AGENTS.md`](../AGENTS.md) for active policies and [`docs/ACCEPTANCE_STATUS.md`](ACCEPTANCE_STATUS.md) for current branch and verification status.

J6 — диагностический потомок `ae1699bd04fbe0718738dcc7c70d1e800213c63f`. Использовать J6 в отдельном профиле `Minecraft-AI-Core-C3-Minimal`: Minecraft 26.3, Fabric Loader 0.20.1, Fabric API 0.166.2+26.3, Baritone API Fabric 1.20.0 и mcaicore J6. Установить три JAR из подготовленного локального `.mrpack`. Импортировать как новую сборку. Полный профиль, чужое сохранение, mcpfabric и другие моды в прогоне не использовать.

## Сбор доказательств

Открыть PowerShell 7.5+ в корне чистой ветки `stage-c`. `$buildHead` и `$j6Sha` брать из записи сборки J6. `$profile` должен указывать на точный каталог импортированной сборки, а `$run` — на ещё не созданный каталог вне репозитория. Использовать OpenJDK 25 `jcmd.exe` в `$jcmd`.

```powershell
$profile = Join-Path $env:APPDATA 'ModrinthApp/profiles/Minecraft-AI-Core-C3-Minimal'
$loader = Join-Path $env:APPDATA 'ModrinthApp/meta/libraries/net/fabricmc/fabric-loader/0.20.1/fabric-loader-0.20.1.jar'
$run = Join-Path ([Environment]::GetFolderPath('Desktop')) ('C3-J6-' + (Get-Date -Format yyyyMMdd-HHmmss))
$common = @{
    RunDirectory=$run; ProfilePath=$profile; LoaderJar=$loader
    BuildHead=$buildHead; ExpectedJarSha256=$j6Sha
}
.\tools\C3-Evidence.ps1 -Action Check @common
.\tools\C3-Evidence.ps1 -Action Start @common
```

Сразу после Start вручную запустить **этот** профиль через Modrinth. Start записывает измеренный UTC и исходное состояние, создаёт `case-coverage.json` с `NOT_VERIFIED` для всех кейсов. Сценарии выполняются в одной сессии одного непубличного интегрированного мира. При необходимости перейти на отдельный участок внутри того же мира. Не перезаходить в мир. Для каждой записи покрытия после прогона указать фактический результат и номера строк именованной копии лога, при необходимости добавить кадры или заметки в `raw/screenshots`. Присутствие маркера само по себе не выставляет PASS.

## Подготовка игрового места

Создать одноразовый одиночный мир, Survival, без публикации в LAN. Подготовить ровную сухую площадку без лавы, мобов, ступеней и течений. Заранее подготовить исправные кирки без Silk Touch, испорченную кирку с 1–2 единицами прочности для Guard, свободный инвентарь, сытость и здоровье. Нужны длинный безопасный подход к камню, большой запас доступного камня для длительной задачи и два одиночных блока для финализации. В управлении проверить, что START действительно назначен на F6. Команды ниже вводить с закрытием чата сразу после отправки. В status `inputReady=false` при открытом чате ожидаем. Перед каждым новым START дождаться нейтрального управления, отпустить клавиши и при необходимости сменить кирку. После завершения теста не возобновлять старый маршрут командами Baritone.

## Игровые действия CASE_01–15

1. **CASE_01.** На подходе к камню ввести `/mcaicore status`, запомнить epoch E. Ввести `/mcaicore start minecraft:stone 16 --task c3-input --radius 32 --delay 60`, закрыть чат и удерживать W на тике выполнения. Ожидать `source=DEV_CMD REJECTED_HUMAN_INPUT_ACTIVE`, `retryable=true`, E→E. Отпустить W.
2. **CASE_02.** С того же участка ввести `/mcaicore start minecraft:stone 16 --task c3-input --radius 32 --delay 20`, больше не нажимать движение. Ожидать ACCEPTED, E→E+1, AGENT/RUNNING. Снять `/mcaicore status` пока задача активна.
3. **CASE_03.** При активном маршруте предыдущей задачи закрыть чат и нажать W. Снять `/mcaicore status`. Нужны HUMAN_OVERRIDE, epoch +1, CANCELLED_BY_HUMAN и снятый маршрут. После фиксации отпустить W, отдельно нажать F8, затем F9. При обычном перехвате один F9 снимает hold, но оставляет BLOCKED. Связка F8 → F9 восстанавливает IDLE в той же сессии. При необходимости выбрать новый участок.
4. **CASE_04.** Слабую кирку взять до START. Ввести `/mcaicore start minecraft:stone 16 --task c3-guard --radius 32`. При срабатывании защиты инструмента ждать `GUARD_REVOKE`, epoch +1, `CANCELLED_BY_GUARD`. Проверить `/mcaicore status`. Если Guard захватил контроль до выдачи задачи, эта попытка не доказывает отзыв активной задачи.
5. **CASE_05.** Дождаться `GUARD_RELEASE` и `AWAITING_EXPLICIT_COMMAND`, убедиться в снятом маршруте и отсутствии активной задачи. С исправной киркой закрыть чат, нажать F9, затем `/mcaicore status`. Нужны `LOCAL_F9`, NONE/IDLE, ещё +1 к epoch и отсутствие восстановления маршрута.
6. **CASE_06.** На длинном ровном подходе исправной киркой запустить `/mcaicore start minecraft:stone 32 --task c3-stop --radius 64`. При `pathing=true` ввести `/mcaicore stop route_check --task c3-stop`. Проверить `stop_position_before`, `stop_position_accepted`, `dev stop outcome=ACCEPTED`, затем `stop_position_after` на +10 непаузных тиках. Сверить XYZ, `deltaXYZ`, тот же sessionId/taskId и все флаги Baritone=false. Снять видео без внешнего движения и не давать новую команду по меньшей мере до +10. Если инерция, физика, ручной ввод или другая задача мешают интерпретации, отметить `NOT_VERIFIED`. Два снимка не измеряют движение между ними.
7. **CASE_07.** Для одиночного блока на краю подбора ввести `/mcaicore start minecraft:stone 1 --task c3-final-override --radius 8`. На событии разрушения коротко нажать W в реальном окне FINALIZING_DROPS. Ожидать сначала запись фазы, затем `HUMAN_OVERRIDE`, epoch +1 и `CANCELLED_BY_HUMAN`, без неподтверждённого COMPLETED_CONFIRMED. Проверить `/mcaicore status` и видеопоследовательность. Слишком ранний или поздний ввод требует другой попытки со свежим ID в той же сессии. Флаг доступности не даёт PASS. После любого обычного перехвата отпустить W, отдельно нажать F8, затем F9 для возврата в IDLE.
8. **CASE_08.** На большом участке ввести `/mcaicore start minecraft:stone 64 --task c3-renew --radius 64`. В активной задаче снять `/mcaicore status` и запомнить E. Спустя несколько активных тиков выполнить `/mcaicore renew --task c3-renew --epoch E`, заменив E числом. Снова снять status. Нужны ACCEPTED, прежние AGENT, ID и epoch, увеличение суммы `activeWorldTick + leaseExpiresInTicks`. После доказательства остановить `/mcaicore stop renewed --task c3-renew` и дождаться замера +10.
9. **CASE_09.** На свежем участке с большим запасом камня и исправной киркой ввести `/mcaicore start minecraft:stone 64 --task c3-lease --radius 64`. Снять status с задачей и её deadline. Не посылать RENEW. Дождаться терминального снимка с `TASK_LEASE_EXPIRED` на границе 600 world ticks, NONE и AWAITING_EXPLICIT_COMMAND, затем сверить снятый маршрут свежим status. На 20 TPS это около 30 секунд активного мира. Если задача закончилась раньше из-за добычи, Guard, PLANNING_TIMEOUT или STUCK_TIMEOUT, этот запуск задачи не подтверждает истечение. Для паузы можно выполнить CASE_10 во время этой же аренды и продолжить ожидание после выхода из Esc. После фиксации срока нажать F9.
10. **CASE_10.** В интегрированном мире выполнить `/mcaicore status`, открыть Esc на 5–10 секунд, затем закрыть и повторить status. В логе нужны одна пара `pause_enter paused=true` → `pause_exit paused=false`, одинаковый `activeWorldTick`, растущий `clientTick` и разнесённые UTC-метки. После возобновления `activeWorldTick` должен увеличиться. При совмещении с CASE_09 UTC-интервал Esc не входит в 600 world ticks.
11. **CASE_11.** Выполнить `/mcaicore start minecraft:stone 32 --task c3-history-a --radius 32`, затем при активной задаче `/mcaicore stop history --task c3-history-a`. После +10 снять status. Выполнить `/mcaicore start minecraft:stone 32 --task c3-history-b --radius 32` и быстро снять status до её терминала. Все прежние `lastTask*` должны совпасть при новом `activeTaskId`. Остановить `/mcaicore stop cleanup --task c3-history-b` и дождаться +10.
12. **CASE_12.** Из безопасного состояния нажать F8, отпустить. Проверить `/mcaicore status` с owner=HUMAN и EMERGENCY_STOP. Закрыть чат и отдельно нажать F6. Ожидать `source=LOCAL_F6`, `REJECTED_WRONG_OWNER retryable=false`, непустой taskId и равные expectedEpoch/controlEpoch. При dev-эквиваленте `/mcaicore start minecraft:stone 1 --task c3-wrong-owner` проверять `source=DEV_CMD`. Не нажимать F6 одновременно с F8/F9. Восстановить F9 перед следующим кейсом.
13. **CASE_13.** С исправной киркой и свободным инвентарём близко к другому одиночному камню ввести `/mcaicore start minecraft:stone 1 --task c3-drop --radius 8`. Не двигаться. Сверить фазу, доверенный spawn/link, CREDITED и COMPLETED_CONFIRMED/CONFIRMED_DROPS с delta≥1. Снять `/mcaicore status`.
14. **CASE_14.** Повторить `/mcaicore start minecraft:stone 1 --task c3-drop --radius 8`, затем status. Нужны `REJECTED_DUPLICATE_TASK_ID retryable=false`, прежний epoch и прежний терминал с подтверждённой delta.
15. **CASE_15.** Esc → Save and Quit to Title. На титульном экране запустить приведённые ниже команды наблюдения. После сообщения о сохранении снимка нажать **Quit Game** в том же клиенте. Код выхода читается через сохранённый дескриптор процесса. Дождаться завершения, не начинать новый запуск профиля.

```powershell
$localGame = .\tools\C3-Evidence.ps1 -Action Locate -RunDirectory $run
.\tools\C3-Evidence.ps1 -Action BeforeExit -RunDirectory $run -GamePid $localGame.PID -JcmdPath $jcmd
```

Locate и BeforeExit требуют один локальный Java KnotClient с точным `--gameDir`. Если идентичность не установлена, остановиться. Перед Quit выполняется только `jcmd <PID> Thread.print -l`. Сохраняются полный текст, сводка non-daemon и признаки из стеков. Сводка оставляет владельцев `NOT_VERIFIED` до ручного разбора. Проверить Baritone и `dev.mcaicore.*` по кадрам и связям executor. Отсутствие кадров MCAICORE само по себе не устанавливает владельца. Смена набора потоков между PRE_GUI_QUIT и post-main возможна. При штатном exit=0 и отсутствии crash report зафиксировать штатный выход именно этого процесса. При зависании или crash использовать post-main дамп, если он есть. PRE_GUI_QUIT не заменяет post-main атрибуцию. Независимое разрешение на любые дополнительные снимки из этой инструкции не следует.

После завершения заполнить `case-coverage.json`. Чтобы получить номера строк до архивации, читать `<profile>/logs/latest.log` целиком или через `Select-String -LiteralPath ... -Pattern 'MCAICORE'`. После побайтового копирования номера останутся теми же. Для отсутствующих условий или данных оставить `NOT_VERIFIED`.

```powershell
.\tools\C3-Evidence.ps1 -Action Finish -RunDirectory $run
```

В результате `raw-evidence.zip` содержит байтовую копию лога, roster/provenance, покрытие, потоки, exit code, найденные crash reports и вложенные снимки. `sidecar.json` содержит 20 полей `C3-EVIDENCE-PROTOCOL-01` и хранится рядом с архивом. `MOD_COUNT` берётся из фактической инвентаризации Fabric и включает встроенные и вложенные моды. При поломке проверки не подставлять отсутствующее доказательство из другого запуска.

## Почему маркеры паузы доступны

Байткод Minecraft 26.3 показывает, что `Minecraft.runTick(boolean)` вызывает `DeltaTracker.Timer.advanceGameTime()` для вычисления клиентских тиков. Этот расчёт не читает флаг паузы. Вызов `Minecraft.tick()` не ограждён `Minecraft.isPaused()`, а пауза ограничивает работу мира внутри тика. Fabric Lifecycle Events вызывает `END_CLIENT_TICK` на RETURN метода `Minecraft.tick()`. Поэтому в активном клиенте с Esc-меню доступен callback. J6 считывает `client.isPaused()` до передачи того же значения в существующий `observeWorldTick()`. Оба маркера записывают значение мирового счётчика до обработки текущего тика, включая последний замороженный tick при выходе. Логируются только смены состояния. Это статическое доказательство точки наблюдения. Фактическое появление обоих маркеров проверяется в CASE_10.

## Решение после прогона

Один запуск может дать доказательства для C3-BLK-01/02/03 при полном покрытии, корректном sidecar и атрибутируемом завершении. Остаются условия, зависящие от игры: физическое смещение после STOP, попадание ввода в короткую финализацию, работающая до срока аренда, успешное связывание PID и наблюдаемость выхода. В частности, штатный выход минимального профиля не даёт ретроспективной атрибуции двух неизвестных потоков run5. При новом необъяснённом остаточном non-daemon, отсутствии пригодного дампа или неясном завершении C3-BLK-03 остаётся открытым. C3_FINAL_ACCEPTED выдаёт Qwen.
