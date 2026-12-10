# J7 — реестр условий релиза

> **Historical Record:** This document is preserved strictly as archived historical evidence. Qwen arbitration, legacy stage gates, and frozen-contract bans recorded here are **retired** and do not govern active development. See [`AGENTS.md`](../AGENTS.md) for active policies and [`docs/ACCEPTANCE_STATUS.md`](ACCEPTANCE_STATUS.md) for current branch and verification status.

## December 8 development integration

**Development integration passed. Release acceptance remains open.** The clean local baseline was `f7e410c`. Changes through `e071ca2` correct evidence collection and make the standalone Quit probe reproducible. The production JAR matches the December 3 packaged candidate byte for byte.

| Gate | Candidate disposition | Evidence still needed for release |
|---|---|---|
| P0 / RB-2, JVM shutdown | The automated Loom suite exited 0 on December 8. The same packaged core and pinned Baritone previously exited 0 after ordinary GUI Quit. | The original J7 artifact retains its CASE_15 disposition and V1.1.1 sign-off requirements. |
| RB-3, final-world cache | Open. Normal Quit lost the marked Baritone region on both the released and candidate dependencies. Explicit save recovered the beacon at (5, −59, 5). | Upstream fix or reviewed lifecycle decision, followed by ordinary Quit and fresh-process readback. The upstream 26.3 branch still points to the pinned commit. |
| RB-1, CASE_25 | Open. The integrated normal handoff credited B for its own block. The handoff with A's tagged drop added one item to inventory and zero to B's credit. | Independent identification of an action issued under A that first enters server destruction after B arms, or the documented owner risk decision. Server destruction samples the currently armed token. The model admits cross-credit. |
| RB-4 / RB-5 / RB-6 and C4 S7 | Pending physical input. Simulated takeover, shield blocking and F8/F9 arbitration passed. | Physical rebound Attack/Use/Sneak, takeover from GUARD, shield through F8, fresh F9, interruption of C4 and the first five ticks after genuine focus return with W released and held. |
| RB-7 / RB-8 | Mechanically closed on their historical J7 evidence. | Formal C3 final, C4 and overall Stage C acceptance retain their recorded dispositions. |

### December 8 verification

| Check | Result |
|---|---|
| Java 21 domain clean build | 192 passed, 1 previously disabled Stage D replay test. |
| Java 25 Fabric clean production build | 106 passed. GameTest classes and standalone GUI probe built. Gradle 9.8.1, Loom 1.19.7. |
| Full registered client GameTest suite | All six entrypoints completed on a non-interactive test desktop, exit 0. Eight scenario markers cover human takeover, unloaded oak, native cancellation, chunk residency, mining pickup, the 16-log HOME return and both handoffs. |
| Offline subset | 121 passed, 1 disabled. These overlap the domain suite. |
| Evidence collector | Current three-mod profile passed preflight. The previous Baritone failed candidate preflight. A synthetic incomplete session rejected a CASE_15 pass at Finish. Consolidate rejected both an incomplete pass and a complete-labeled pass lacking an archived exit record. |
| Dependency installation | The authenticated upstream CI download passed the installer's SHA-256 check. The pinned source recipe remains available after archive expiry. |

Production JAR SHA-256 `ae0b0d4da6d98d272169a9c51783754c74910ac9bb03508d2f75547c2c4e1e68`. Standalone GUI probe SHA-256 `2d10fc0fd00db22a4d28b48310ea53fe0c283552a1a15bdd0af8fe0e0498d3d0`. The latter now also reproduces with Windows CRLF checkout enabled. December 8 Loom console SHA-256 `74563571bea216eed1e3970134e3a6b48b5487f581e9f11d78a8b411d37ac3f7`. The ordinary GUI and cache readback evidence comes from December 3. [Packaged evidence manifest](verification/release-prep-continuation.json) · [Shutdown comparison](shutdown-verification.md)

For candidate manual evidence, pass `-ReleaseCandidate` to `tools/C3-Evidence.ps1 -Action Check` and `-Action Start`, with the prepared minimal profile, loader JAR, full build commit, expected core SHA-256 and case numbers. The collector checks the clean checkout, core JAR, pinned Baritone, Fabric API and Loader. Later actions read the recorded session. Omit the switch for the original J7 profile on `stage-c`. CASE_15 requires an observed process exit before it can pass.

## Historical J7 register

Решение Qwen разрешает использовать J7 как замороженную основу разработки. J7 release остаётся `NOT_ACCEPTED`, Stage C не принята целиком, `STATIC_CLOSE=NOT_AUTHORIZED`.

`CODE_HEAD_AT_BUILD=4ce7caff0a52c513f99fc8b425a9ef01cc88d05a`

`J7_JAR_SHA256=db80aaa4206a6bb1c23e4c020fc3d32b14f545385f316c1f6603194e2153979b`

| ID | Наблюдение | Остаток для релиза |
|---|---|---|
| RB-1 | CASE_25 STOP/settle подтверждён в S3. Барьер применим только к tagged-пути. Untagged-контрпример — `MODEL_PROVEN`, достижимость не доказана на production-пути. | `OPEN_UNPROVEN`. N6 остановлен по S3 до запуска, `L2=NOT_REACHED`, CASE_25 остаётся открытым для релиза. |
| RB-2 | CASE_15. Два прямых стека Baritone и две связанные атрибуции по сообщению исполнителя и идентичности очереди. | Открыт по V1.1.1. Нет второй выборки Java ID. Elapsed 15,828 с меньше keepAlive 60 с. |
| RB-3 | GUI Quit, exit `-8`, post-main Watchdog. Логированные операции сохранения завершились до Watchdog, полнота записи на диск не проверена. | Подпись владельца по upstream residual risk. |
| RB-4 | CASE_19+27, перехват AGENT виден в S2, сырые события Attack/Use и привязка Sneak неразличимы. | `BLOCKED_HUMAN_INPUT`. Нужен физический ввод на перепривязках и перехват активного GUARD. |
| RB-5 | CASE_22, модель очистки Use подтверждена JUnit. | `BLOCKED_HUMAN_INPUT`. Нужен физический Use через F8 с серверным подтверждением блока щитом. |
| RB-6 | CASE_26(a), автономная проба не выполнена. CASE_26(b), удержание W через возврат фокуса не наблюдалось. | `BLOCKED_HUMAN_INPUT` для (b). Для (a) разрешена проверка смены фокуса без движения при безопасном runtime и достаточном наблюдении первых пяти тиков. |
| RB-7 | 17 XML исходного прогона на J7 JAR: 160 PASS, 0 FAIL, 1 SKIPPED. Манифест также покрывает CASE_18/20/21A/23 и оба целевых теста A2. | Механически закрыт. SHA, HEAD и отсутствие production diff зафиксированы в `closure-record.json`. |
| RB-8 | `KNOWN_ISSUES.md` и этот реестр отражают tagged/untagged, границу модели, недоказанную достижимость и физические условия. | Механически закрыт. Diff и SHA зафиксированы в `closure-record.json`. |

December 3 release-prep follow-up. The candidate passed normal pickup and tagged cross-task pickup checks on the integrated server. The late untagged server entry remains open. The pinned upstream CI build exited normally through both the development suite and the ordinary client GUI. The marked final-world cache region was absent after ordinary Quit on both dependencies. The isolated no-key focus experiment moved native Win32 focus without a Minecraft focus-loss observation. The historical J7 evidence and sign-off requirements retain their original scope. [Current release report](../OVERNIGHT_REPORT.md)

Физические доказательства привязаны к проверенному JAR. Правки сенсора ввода, очистки клавиш или обработки фокуса аннулируют покрытие RB-4/5/6. Программная инъекция ввода не засчитывается. Внешний HID требует отдельного решения и отдельной маркировки доказательств.

Stage B и production J7 заморожены. `WATCHDOG_RUNTIME=STOP`, `B09_NEXT_RUN=STOP`, `LOGGING_PROBE=STOP` с узким исключением атрибуции. Лимиты Watchdog и B09 сохранены. Этот реестр не разрешает патчи Baritone, принудительное завершение его пула, push или объединение C4 с J7.
