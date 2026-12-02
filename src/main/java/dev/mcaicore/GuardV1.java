package dev.mcaicore;

import java.util.Objects;

/**
 * Stage B supervisory policy. Call once per client tick, BEFORE the CoreEngine tick.
 * No claim of invulnerability or fixed response latency.
 * Air and lava take priority over food; food over optional return home.
 */
public final class GuardV1 {
    private final CoreEngine engine;
    private final GuardPort port;
    private GuardPlan previousPlan = GuardPlan.SAFE;
    private int consecutivelySafe;
    private boolean seekAirLatch;

    public GuardV1(CoreEngine engine, GuardPort port) {
        this.engine = Objects.requireNonNull(engine);
        this.port = Objects.requireNonNull(port);
    }

    public GuardPlan tick() {
        if (engine.controlOwner() == ControlOwner.HUMAN) {
            port.setSafetyRestored(false);
            // stopAllMovement() resets the adapter's plan to SAFE. Discard the
            // cached plan too, or F9 followed by the SAME hazard skips
            // setGuardPlan() and leaves a Guard handoff without an action.
            previousPlan = GuardPlan.SAFE;
            consecutivelySafe = 0;
            seekAirLatch = false;
            if (engine.status() == CoreEngine.Status.EMERGENCY_STOPPED) return GuardPlan.SAFE;
            // Report the observed hazard during ordinary manual control without commanding the adapter.
            return evaluate(Objects.requireNonNull(port.readSafety(), "safety sensors"));
        }
        SafetyReading reading = Objects.requireNonNull(port.readSafety(), "safety sensors");
        GuardPlan plan = evaluate(reading);
        if (plan.action() == GuardPlan.Action.SEEK_AIR) {
            seekAirLatch = true;
        }
        if (seekAirLatch) {
            if (!reading.connected() || reading.inLava()) {
                seekAirLatch = false;
                consecutivelySafe = 0;
            } else {
                boolean qualifying = reading.air() >= reading.maximumAir() && reading.maximumAir() > 0;
                consecutivelySafe = qualifying ? Math.min(consecutivelySafe + 1, 2) : 0;
                if (consecutivelySafe >= 2) {
                    // P1-3: clear latch BEFORE choosing the next action.
                    seekAirLatch = false;
                    plan = evaluate(reading);
                } else {
                    plan = hard(GuardPlan.Action.SEEK_AIR, "LOW_AIR");
                }
            }
        } else {
            if (plan.mode() == CoreEngine.GuardMode.NONE) {
                consecutivelySafe = Math.min(consecutivelySafe + 1, 2);
            } else {
                consecutivelySafe = 0;
            }
        }
        port.setSafetyRestored(reading.connected() && consecutivelySafe >= 2);

        { // Always-on Guard: even IDLE/completed tasks may need rescue.
            CoreEngine.GuardMode before = engine.guardMode();
            if (plan.mode() == CoreEngine.GuardMode.HARD_HANDOFF
                    && before != CoreEngine.GuardMode.HARD_HANDOFF) {
                engine.hardHandoffToGuard();
            } else if (plan.mode() == CoreEngine.GuardMode.SOFT_PAUSE
                    && before == CoreEngine.GuardMode.NONE) {
                engine.softPauseForGuard();
            }
            if (engine.guardMode() != before || !plan.equals(previousPlan)) port.setGuardPlan(plan);
        }
        previousPlan = plan;
        engine.tick();
        return plan;
    }

    public boolean isSeekAirLatchActive() { return seekAirLatch; }

    public static GuardPlan evaluate(SafetyReading s) {
        if (!s.connected()) return hard(GuardPlan.Action.HALT_AND_ALERT, "WORLD_NOT_READY");
        if (s.inLava()) {
            return s.safeAnchorKnown()
                    ? hard(GuardPlan.Action.RETREAT_TO_SAFE_ANCHOR, "IN_LAVA")
                    : hard(GuardPlan.Action.HALT_AND_ALERT, "IN_LAVA_NO_SAFE_ANCHOR");
        }
        if (s.air() <= Math.min(120, s.maximumAir() / 2) && s.maximumAir() > 0) {
            return hard(GuardPlan.Action.SEEK_AIR, "LOW_AIR");
        }
        if (s.lavaNearby()) return soft(GuardPlan.Action.NONE, "LAVA_NEARBY");
        if (s.food() <= 6 && !s.hasFood()) {
            return s.homeKnown()
                    ? hard(GuardPlan.Action.RETURN_HOME, "STARVING_NO_FOOD")
                    : hard(GuardPlan.Action.HALT_AND_ALERT, "STARVING_NO_FOOD_OR_HOME");
        }
        if (s.food() <= 12 && s.hasFood()) return soft(GuardPlan.Action.EAT_FOOD, "LOW_FOOD");
        if (s.returnHomeRequested() && !s.atHome()) {
            return s.homeKnown()
                    ? hard(GuardPlan.Action.RETURN_HOME, "RETURN_HOME_REQUESTED")
                    : hard(GuardPlan.Action.HALT_AND_ALERT, "HOME_UNKNOWN");
        }
        // Pickaxe validity is a task precondition in the frozen CoreEngine.tick().
        return GuardPlan.SAFE;
    }

    private static GuardPlan hard(GuardPlan.Action action, String reason) {
        return new GuardPlan(CoreEngine.GuardMode.HARD_HANDOFF, action, reason);
    }
    private static GuardPlan soft(GuardPlan.Action action, String reason) {
        return new GuardPlan(CoreEngine.GuardMode.SOFT_PAUSE, action, reason);
    }
}
