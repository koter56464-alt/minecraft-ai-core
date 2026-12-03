# J7 — реестр условий релиза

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
