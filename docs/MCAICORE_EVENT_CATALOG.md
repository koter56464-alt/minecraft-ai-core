# MCAICORE_EVENT_CATALOG

| Маркер | Уровень | Условие, при котором событие штатное |
| --- | --- | --- |
| `control_transition` | WARN | Ожидаемый переход HUMAN, GUARD или освобождение управления. Сверять причину, владельца и эпоху с кейсом. |
| `emergency_stopped expected_event=true` | WARN | Запланированное нажатие F8. При `sensor_containment_emergency` проверять первичную ошибку. |
| `home_rejected`, `local_home_rejected` | WARN | Кейс намеренно предлагает неподходящий якорь или недоступный мир. |
| `sensor_normalized` | WARN | Контрольный кейс датчика заведомо подаёт отрицательное значение воздуха. |
| `guard_unresolved`, `eat_timeout` | WARN / ERROR | Кейс явно проверяет защитный отказ без безопасного пути или успешного приёма еды. |
| `proof_rejected`, `proof_quarantined`, `consumption_quarantined`, `inventory_anomaly` | WARN | Кейс намеренно создаёт рассогласование, а инвентарь и итог проверены на отсутствие ошибочного подтверждения. |

`sensor_containment_emergency`, `route_replan_blocked`, `proof_queue_overflow` и другие непредвиденные MCAICORE WARN/ERROR требуют разбора. Наличие маркера в каталоге не делает его штатным для произвольного прогона.
