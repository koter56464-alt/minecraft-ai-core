# Приёмка Stage C2 и подготовка C3

> **Historical Record:** This document is preserved strictly as archived historical evidence. Qwen arbitration, legacy stage gates, and frozen-contract bans recorded here are **retired** and do not govern active development. See [`AGENTS.md`](../AGENTS.md) for active policies and [`docs/ACCEPTANCE_STATUS.md`](ACCEPTANCE_STATUS.md) for current branch and verification status.

`C2=ACCEPTED` на `HEAD=0e93ee113c4f9187bb942316b651907ca9ed4289` (диапазон `1dcc4ac..0e93ee1`). Эта запись фиксирует решение о приёмке, переданное владельцем.

- `C2_DOC_CARRYOVER_01=CLOSED`
- `C1-TECHDEBT-01=CLOSED`
- `C1-OBS-01=CLOSED` по приёмке диагностики готовности ввода. Запись не устанавливает причину ранее наблюдавшейся задержки.

## Принятый локальный артефакт C2

| Файл | SHA-256 | mtime (МСК, UTC+03:00) |
| --- | --- | --- |
| `fabric/build/libs/mcaicore-0.3.0-dev.jar` | `e65182c9d9630a62456bff71426985fbe59c9f31efa54af1cdc40ba75e3e5905` | `2026-11-19T23:10:27.7740940+03:00` |
| `<profile>/mods/mcaicore-0.3.0-dev.jar` | `e65182c9d9630a62456bff71426985fbe59c9f31efa54af1cdc40ba75e3e5905` | `2026-11-19T23:10:27.7740940+03:00` |

**C3-CARRY-03 / C2_DOC_CARRYOVER_01 — CLOSED по документации.** Исторический `C2_DEV_JAR_SHA256=e65182c9d9630a62456bff71426985fbe59c9f31efa54af1cdc40ba75e3e5905` зафиксирован в коммите `bcd053b` и независимо встречается в сохранённом `outputs/c3-evidence/game-jar-hashes.json` за 20.11.2026 для копии Modrinth. `C2_DEV_JAR_PHYSICAL=NOT_AVAILABLE` в проверенных локальных каталогах. Указанные в таблице пути исторические, сейчас на них J5. Повторно вычислить хэш C2 по бинарнику не удалось. Перечень `CoreEngine.Status` сверен по исходникам `0e93ee1`. Семантика F8/F9 того же HEAD приведена ниже.

Канонический JAR Stage B остаётся **FROZEN** с SHA-256 `08f5339f4c8c1bec2787ac2f62ea6032bc41114d10a7191773428f4fcd960df4`. Артефакт C2 не заменяет канонический Stage B, даже если имя и относительный путь совпадают. См. [закрытие Stage B](STAGE_B_CLOSURE.md).

## Фактические enum на 0e93ee1

- `CoreEngine.Status` — `IDLE`, `RUNNING`, `GUARD_PAUSED`, `GUARD_HANDOFF`, `COMPLETED`, `TIMEOUT_STOPPED`, `BLOCKED`, `EMERGENCY_STOPPED`, `GUARD_ACTIVE`, `AWAITING_EXPLICIT_COMMAND`.
- `CoreEngine.GuardMode` — `NONE`, `SOFT_PAUSE`, `HARD_HANDOFF`, `ACTIVE`, `OVERRIDDEN`.
- `ControlManager.Authority` — `NONE`, `BARITONE`, `AGENT`, `GUARD`, `HUMAN`. `ownerLocked()` возвращает `HUMAN` при ненулевом удержании, затем проверяет режим Guard, затем действующий токен задачи. `BARITONE` присутствует в enum, но метод не выдаёт его как владельца.
- `ControlManager.HumanHold` — `NONE`, `CANCELLED`, `EMERGENCY_STOP`.
- `ControlManager.AcquireOutcome` — `GRANTED`, `REJECTED_HUMAN_HOLD`, `REJECTED_GUARD`, `REJECTED_BUSY`.
- `ControlManager.TransitionKind` — `HUMAN_OVERRIDE`, `HUMAN_CANCEL`, `HUMAN_STOP`, `HUMAN_RELEASE`, `AGENT_RELEASE`, `GUARD_REVOKE`, `GUARD_ACQUIRE`, `GUARD_RELEASE`, `NOOP`.

## Факт C2 (реализовано в 0e93ee1)

| Событие | Непосредственный результат |
| --- | --- |
| F8 | `HUMAN_STOP`, `owner=HUMAN`, `hold=EMERGENCY_STOP`, `status=EMERGENCY_STOPPED`, эпоха +1, остановка движения. `guardMode=OVERRIDDEN` при исходном `ACTIVE` или `OVERRIDDEN`, иначе `NONE`. Повторный F8 не меняет эпоху. Клиент может повторно остановить независимый маршрут Baritone. |
| F9 из `EMERGENCY_STOPPED` | В рамках текущей сессии это единственный игровой выход из аварийного удержания. `HUMAN_RELEASE`, `owner=NONE`, `hold=NONE`, `status=IDLE`, `guardMode=NONE`, эпоха +1, токен задачи отсутствует. Новая игровая сессия создаёт отдельный `ControlManager`. |
| F9 после ручного перехвата Guard | Из `HUMAN / CANCELLED / BLOCKED / OVERRIDDEN` в `NONE / NONE / AWAITING_EXPLICIT_COMMAND / NONE`, эпоха +1. При обычной отмене с `guardMode=NONE` F9 снимает удержание и повышает эпоху, оставляя `status=BLOCKED`. |
| `GUARD_RELEASE` после восстановления | `owner=NONE`, `hold=NONE`, `status=AWAITING_EXPLICIT_COMMAND`, `guardMode=NONE`, эпоха +1. Старая задача и маршрут не возобновляются. |
| F9 в уже нейтральном `AWAITING_EXPLICIT_COMMAND` | `humanRelease()` возвращает `NOOP` при `hold=NONE`. Статус и эпоха сохраняются. Успешный отдельный локальный запуск переводит движок в `AGENT / RUNNING` с новым токеном и эпохой +1. |

В таблице приведён результат самого перехода. После обработки клавиш Fabric вызывает `SurvivalGuard.tick()`. При сохраняющейся угрозе Guard может снова захватить управление уже на тике F9. Старт, нажатый одновременно с F8 или F9, в этом тике пропускается. Отдельная попытка локального старта при действующем аварийном удержании возвращает `REJECTED_HUMAN_HOLD`.

## Следствие для контракта C3 (целевое поведение, в C2 ещё не реализовано)

- Внешний `start` при `EMERGENCY_STOPPED` и `owner=HUMAN` должен возвращать `REJECTED_WRONG_OWNER` (non-retryable).
- По `C3_C4_Q1=Variant B` состояние `AWAITING_EXPLICIT_COMMAND` снимается локальным F9 или явным запуском. В C2 успешный явный запуск уже меняет статус. F9 в этом нейтральном состоянии даёт `NOOP`, поэтому поведение F9 из Variant B остаётся целью C3.

## Локальные точки запуска для ручных проверок C3 §7.2 №1–5

- В C2 единственный игровой вход без RPC — привязка `key.mcaicore.start`, по умолчанию **F6**, в проверенном профиле `Minecraft-AI-Core-local` — **Home**. `MinecraftAiCoreClient.onInitializeClient()` регистрирует клавишу и `END_CLIENT_TICK`. `onTick()` вызывает `connectedTick()`, который после тика Guard вызывает `ControlManager.acquireMining("minecraft:diamond", 10, 2400)`, а при успехе — `InventoryProvenanceGate.onTaskAccepted()`.
- В C1 (`deae56e`) та же привязка вызывала `ControlManager.acquireMining()`. В Stage B (`0fa2c8b`) `MinecraftAiCoreClient.onTick()` вызывал `CoreEngine.tryStartMining("minecraft:diamond", 10, 2400)` напрямую, до появления `ControlManager.Authority.AGENT`.
- `CoreEngine.tryStartMining()` и его совместимый метод `startMining()` — доменные методы. Отдельных точек входа из игры для них нет. Поиск по `src/main` и `fabric/src` не выявил отладочной чат-команды или другого игрового хука, который получает `AGENT` или запускает `MineProcess` для его задачи. Клавиша выдаёт тестовую задачу учёта добычи. Запуск маршрута и физическая добыча этим входом не предусмотрены.
