# C3 — кампания J7

> **Historical Record:** This document is preserved strictly as archived historical evidence. Qwen arbitration, legacy stage gates, and frozen-contract bans recorded here are **retired** and do not govern active development. See [`AGENTS.md`](../AGENTS.md) for active policies and [`docs/ACCEPTANCE_STATUS.md`](ACCEPTANCE_STATUS.md) for current branch and verification status.

Использовать один и тот же JAR J7 и чистый HEAD сборки в минимальном профиле `Minecraft-AI-Core-C3-Minimal` во всех сессиях. Начинать каждую сессию с новой директории доказательств вне Git. Подготовка мира, команды наблюдения выхода и игровая последовательность CASE_01–15 описаны в [runbook J6](C3_J6_RUNTIME_RUNBOOK.md). Для J7 применяются поправки ниже.

| Сессия | Кейсы | Параметр `-CaseNumber` для Check и Start |
| --- | --- | --- |
| 1 | CASE_01–07 и CASE_12–15 | `(@(1..7) + @(12..15))` |
| 2 | CASE_08–11 и CASE_18–23 | `(@(8..11) + @(18..23))` |
| 3 | CASE_15, CASE_19, CASE_22, CASE_24–27 | `(@(15,19,22) + @(24..27))` |

- **CASE_03 и CASE_07.** После снятия фактов перехвата отпустить движение и нажать F9 один раз. Ожидаются `LOCAL_F9`, `NONE/NONE/IDLE` и epoch +1. F8 для возврата из обычного HUMAN_OVERRIDE не требуется.
- **CASE_06 и CASE_11.** Снимать диагностические позиции STOP по runbook J6. После отмены выждать минимум 20 активных мировых тиков перед новым START. Для CASE_11 сопоставить обе принятые команды и сохранённые `lastTask*` до нового терминала.
- **CASE_13 и CASE_14.** Сверять подтверждение по Stage B и неизменность истории. `proof_excluded_at_terminal` отмечает квитанции, не вошедшие в терминальную `delta`. Оракул и ограничения описаны в [SB-RISK-03](../KNOWN_ISSUES.md#sb-risk-03--происхождение-дропа-при-быстром-перезапуске).
- **CASE_15.** На титульном экране запустить `BeforeExit -GamePid <PID>` и дождаться `Exit observer armed` перед Quit Game. Зафиксировать метод выхода, фактический exit code и наличие crash report. При non-zero сохранить доступный post-main отчёт и сведения о потоках из него. Передача `-JcmdPath` отдельно включает предвыходной дамп.
- **CASE_19 и CASE_27.** Переназначить Sneak на кнопку мыши и проверить перехват при AGENT. На раздельных привязках Attack и Use проверить отсутствие latch. С активным GUARD на обычных привязках нажать физическое движение и проверить `HUMAN_OVERRIDE`, рост epoch, снятие движения Guard и отсутствие автовозобновления.
- **CASE_22.** Удерживать физический Use с поднятым щитом через F8. Зафиксировать серверное подтверждение блока после F8.
- **CASE_24.** В мире 26.3 gamerule мгновенного респавна имеет ID `minecraft:immediate_respawn`. Отдельно наблюдать смену жизни с задачей и без неё. Для активной задачи требуются `CANCELLED_BY_RESPAWN`, снятый маршрут, `NONE/AWAITING_EXPLICIT_COMMAND` и однократный рост epoch. В нейтральном состоянии без агента и Guard epoch остаётся прежним.
- **CASE_25.** Отменить A в середине ломания, запросить B до истечения settle-окна и проверить `REJECTED_PREVIOUS_TASK_SETTLING`. После settle проверить принятие B и отсутствие кредита дропа A в B.
- **CASE_26.** На Windows при AGENT и активном маршруте проверить два возврата из Alt+Tab. После нажатия и отпускания W вне фокуса первые пять тиков после возврата сохраняют epoch без `HUMAN_OVERRIDE`. При удержании W через возврат на первом тике с миром и игроком ожидаются `HUMAN_OVERRIDE`, epoch +1, `CANCELLED_BY_HUMAN` и остановка маршрута. Штатный `control_diag` в J7 событийный. Для проверки сырых состояний и каждого тика требуется отдельное наблюдение или согласование достаточных штатных маркеров.

После каждой сессии заполнить её `case-coverage.json` по фактам и выполнить Finish. При отсутствии записи BeforeExit пакет помечается `INCOMPLETE`, а причина сохраняется в `raw/finish-failure.json`. Для общей сводки вызвать Consolidate с `-Sessions` и новым `-RunDirectory`. Статус упаковки каждой сессии сохраняется в сводке. Маркеры из `raw/log-markers.json` помогают находить строки, оценка кейса остаётся ручной.
