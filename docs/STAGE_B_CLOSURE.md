# Stage B Closure & GATE_C0 Baseline

> **Historical Record:** This document is preserved strictly as archived historical evidence. Qwen arbitration, legacy stage gates, and frozen-contract bans recorded here are **retired** and do not govern active development. See [`AGENTS.md`](../AGENTS.md) for active policies and [`docs/ACCEPTANCE_STATUS.md`](ACCEPTANCE_STATUS.md) for current branch and verification status.

```text
STAGE_B=ACCEPTED_WITH_KNOWN_RISK
SB-RISK-02=UPSTREAM_SUSPECTED_ACCEPTED_RISK
ROOT_CAUSE=UPSTREAM_SUSPECTED
OWNERSHIP=BARITONE_API_FABRIC_1_20_0_SUSPECTED
MCAICORE_DIRECT_THREAD_CREATION=NOT_FOUND
MCAICORE_INDIRECT_TRIGGER=NOT_EXCLUDED
EXCLUSIVE_UPSTREAM_PROOF=PENDING_RUNTIME_REPRO_WITHOUT_MCAICORE
DISPOSITION=ACCEPTED_RISK
REVIEW_REQUIRED_ON_BARITONE_VERSION_CHANGE=YES
STAGE_C=READY_GATE_C0
GATE_C0=DOC_BASELINE_AND_POLICY_FREEZE
UPSTREAM_ISSUE_PUBLISH=BLOCKED_PENDING_REPRO
UPSTREAM_ISSUE_DRAFT=READY
UPSTREAM_ISSUE_STATE=NOT_PUBLISHED
BARITONE_1214_READONLY_ANALYSIS=AUTHORIZED
BARITONE_1214_COMPATIBILITY_MEMO=DRAFT
BARITONE_1214_RUNTIME_VERIFICATION=NOT_PERFORMED
CANONICAL_JAR_PATH=fabric\build\libs\mcaicore-0.3.0-dev.jar
CANONICAL_JAR_SHA256=08f5339f4c8c1bec2787ac2f62ea6032bc41114d10a7191773428f4fcd960df4
PRE_GATE_C0_HEAD=1a52dc12e953d2bedbe946234b88b305b5aff0a5
PRE_GATE_C0_STATUS_LINE_COUNT=69
PRE_GATE_C0_STATUS_SHA256=00376a82faae3bf00ed40106e72b41c81bdce8e30c6a7829d49a50df9a814877
B09_CONSUMED=1
B09_REMAINING=2
WATCHDOG_CONSUMED=1
WATCHDOG_REMAINING=1
```

WATCHDOG_VERIFICATION_RULE_SB_RISK_02_V1

### Правило

Остаточные non-daemon потоки могут быть понижены до уровня `WARN` только при одновременном выполнении всех условий:

1. В classpath присутствует строго `baritone-api-fabric-1.20.0.jar`. Любая другая версия Baritone требует пересмотра правила.

2. Остаточные потоки принадлежат пулу вида `pool-<N>-thread-<M>`, но понижение не выполняется по одному только имени пула.

3. В стеках этих потоков присутствуют кадры `baritone.*` и/или достоверно определяется, что очередь/исполнитель происходит из `baritone.a.a()`.

4. Для `mcaicore` сохраняется инвариант `MCAICORE_DIRECT_THREAD_CREATION_COUNT=0` либо, если в будущем потоки появятся, они должны быть:
   - явно именованы через `ThreadFactory` с префиксом `mcaicore-*`;
   - иметь явный жизненный цикл;
   - иметь явный shutdown/hook/stop-путь;
   - не быть non-daemon без документированной причины.

5. Любой другой остаточный non-daemon поток, не подпадающий под это правило, трактуется как `FAIL`.

### Запрещённые упрощения

Запрещается считать допустимым тихий `PASS`, если:
- имя потока просто совпадает с `pool-4-thread-*`;
- в дампе нет кадров `baritone.*`;
- версия Baritone изменена;
- поток не имеет явной атрибуции;
- `mcaicore` начал создавать потоки без отдельного решения арбитра.
