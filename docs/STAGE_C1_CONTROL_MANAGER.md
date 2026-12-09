# Stage C1 · ControlManager

> **Historical Record:** This document is preserved strictly as archived historical evidence. Qwen arbitration, legacy stage gates, and frozen-contract bans recorded here are **retired** and do not govern active development. See [`AGENTS.md`](../AGENTS.md) for active policies and [`docs/ACCEPTANCE_STATUS.md`](ACCEPTANCE_STATUS.md) for current branch and verification status.

Приоритет управления — `HUMAN > GUARD > AGENT > BARITONE`. Агент получает разрешение на работу (`Lease`), привязанное к сессии, `taskId` и `controlEpoch`. Baritone исполняет навигацию без собственного разрешения. `CoreEngine` хранит единственный счётчик эпохи. Он растёт при смене полномочий или завершении разрешённой работы в рамках сессии. Новая игровая сессия получает отдельный идентификатор.

`dispatch` проверяет разрешение и выполняет команду под той же блокировкой, что и переходы управления. После отзыва старый обработчик больше не вызывается. Повторные stop, cancel, revoke и release с теми же условиями не меняют эпоху. Клиент обрабатывает F8 до остальных клавиш и до тика Guard. F9 снимает ручную блокировку, после чего для новой задачи требуется отдельное F6.

| Событие | Переход | Эффект |
|---|---|---|
| F6 в безопасном состоянии без активной задачи | `NONE → AGENT` | Новый `taskId` и новая эпоха. F6 запускает учёт добычи. |
| Пауза или перехват Guard | `AGENT → GUARD` | Старая эпоха отзывается. Если человек не отменил задачу, после восстановления безопасности агент получает новую эпоху. |
| Команда Baritone `#stop`, `#cancel`, `#forcecancel` или `#pause` при активной или приостановленной задаче | `AGENT/GUARD → HUMAN` | Отменённая задача переходит в `BLOCKED` сразу или после выхода Guard. Guard продолжает проверять безопасность по тикам. |
| Физическая клавиша движения при задаче агента и активной навигации Baritone | `AGENT → HUMAN` | Маршрут отменяется, эпоха увеличивается. |
| F8 | `любой владелец → HUMAN` | Аварийная блокировка `EMERGENCY_STOPPED` и остановка всей навигации. |
| F9 | `HUMAN → NONE/GUARD` | Снимается ручная блокировка. Отменённая задача не возобновляется. |
| Добровольное освобождение или завершение задачи | `AGENT → NONE` | Эпоха увеличивается, старое разрешение теряет силу. |

## Ручная проверка в Minecraft · 2–3 минуты

Используйте отдельный одиночный мир, ровную свободную площадку и исправную кирку. Сверяйте `MCAICORE control` и `control_transition` в `latest.log`.

1. Нажмите F6 и увидьте `AGENT / RUNNING`. Введите `#stop` с настроенным префиксом Baritone. Ожидается `HUMAN / CANCELLED`, задача `BLOCKED` и рост эпохи. Повторите `#stop` и F6. Эпоха сохраняется, F6 отклоняется.
2. Нажмите F9 и проверьте, что задача остаётся остановленной. Нажмите F6, задайте короткий безопасный маршрут через `#goto <x> <y> <z>` и нажмите W во время движения. Ожидается `HUMAN_OVERRIDE`, прекращение маршрута и сохранение ручного управления.
3. Нажмите F9 и F6, снова задайте короткий маршрут, откройте инвентарь и нажмите F8. Ожидаются остановка маршрута и `EMERGENCY_STOPPED`. Повторите F8 и проверьте, что эпоха сохраняется. Закройте инвентарь, нажмите F9, затем F6 и проверьте запуск новой задачи.

## Диагностика входа в мир · C1-OBS-01

Клавиши регистрируются при инициализации мода. Fabric `JOIN` отмечает `worldJoinTick`. При первом клиентском тике с игроком и миром клиент создаёт или восстанавливает сессию, обрабатывает ввод и вызывает Guard. Счётчик `renderTick` обновляется при завершении основного прохода рендера мира.

`control_diag` фиксирует фокус ввода (`inputReady` означает активное окно без экрана или оверлея), состояние Guard и полномочия на перехват. `firstInputTick` и `lastKeyEventTick` отмечают ввод, замеченный на клиентском тике. `inputLatencyTicks` измеряет интервал от JOIN до первого замеченного ввода и включает время реакции игрока. Значение `-1` означает, что нужная отметка ещё отсутствует.

Для проверки войдите в отдельный мир и сразу нажмите W после появления HUD. Сравните `world_join` и первые строки `control_diag` в `latest.log`. Если управление задерживается, отметьте, в какой момент `inputReady` стало `true` и появился `firstInputTick`.

## Ручной прогон C1 · 19 ноября 2026

Вырезка из `Minecraft-AI-Core-local/logs/latest.log`, 22:48:02–22:48:07. F9 сняла ручную блокировку, Home запустила задачу, затем физический ввод отменил маршрут и задачу.

```text
[22:48:02] [Render thread/WARN]: MCAICORE control_transition kind=HUMAN_RELEASE from=HUMAN to=NONE controlEpoch=9->10 taskStopped=false reason=LOCAL_F9
[22:48:02] [Render thread/INFO]: MCAICORE control owner=NONE hold=NONE controlEpoch=10 status=BLOCKED guardMode=NONE
[22:48:02] [Render thread/INFO]: MCAICORE guard_diag from=NONE to=NONE reason=SAFE latch=false attempts=0 rawAir=300 mappedAir=300 health=20.0 food=20 headInWater=false plan=NONE:NONE:SAFE controlEpoch=10 baritone=goalActive=true,pathing=true,issued=false
[22:48:02] [Render thread/INFO]: MCAICORE status=BLOCKED elapsedTicks=9 mined=0 controlEpoch=10 reason=HUMAN_MANUAL_INPUT
[22:48:03] [Render thread/INFO]: MCAICORE control owner=AGENT hold=NONE controlEpoch=11 status=RUNNING guardMode=NONE
[22:48:03] [Render thread/INFO]: MCAICORE guard_diag from=NONE to=NONE reason=SAFE latch=false attempts=0 rawAir=300 mappedAir=300 health=20.0 food=20 headInWater=false plan=NONE:NONE:SAFE controlEpoch=11 baritone=goalActive=true,pathing=true,issued=false
[22:48:03] [Render thread/INFO]: MCAICORE status=RUNNING elapsedTicks=1 mined=0 controlEpoch=11 reason=null
[22:48:07] [Render thread/INFO]: MCAICORE route_cancelled reason=stop_task_movement
[22:48:07] [Render thread/WARN]: MCAICORE control_transition kind=HUMAN_OVERRIDE from=AGENT to=HUMAN controlEpoch=11->12 taskStopped=true reason=HUMAN_MANUAL_INPUT
[22:48:07] [Render thread/INFO]: MCAICORE control owner=HUMAN hold=CANCELLED controlEpoch=12 status=BLOCKED guardMode=NONE
[22:48:07] [Render thread/INFO]: MCAICORE guard_diag from=NONE to=NONE reason=SAFE latch=false attempts=0 rawAir=300 mappedAir=300 health=20.0 food=20 headInWater=false plan=NONE:NONE:SAFE controlEpoch=12 baritone=goalActive=false,pathing=false,issued=false
[22:48:07] [Render thread/INFO]: MCAICORE status=BLOCKED elapsedTicks=71 mined=0 controlEpoch=12 reason=HUMAN_MANUAL_INPUT
```
