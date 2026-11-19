package dev.mcaicore;

import java.util.Objects;
import java.util.function.Supplier;

/** Client-tick safety policy. All sensor decisions and actions share the control lock. */
public final class SurvivalGuard {
    public static final int MAX_SEEK_AIR_TICKS = 100;
    private static final int RECOVERY_TICKS = 2;

    public record Reading(SafetyReading safety, boolean burning, boolean submerged,
                          float health, boolean criticalMiningTool) { }

    public record TickResult(GuardPlan plan, boolean threatPresent,
                             ControlManager.Transition transition) { }

    private final ControlManager control;
    private final GuardPort world;
    private final Supplier<Reading> read;
    private GuardPlan appliedPlan = GuardPlan.SAFE;
    private boolean seekAirLatch;
    private int airRecoveryTicks;
    private int seekAirTicks;
    private int safeTicks;

    public SurvivalGuard(ControlManager control, GuardPort world, Supplier<Reading> read) {
        this.control = Objects.requireNonNull(control);
        this.world = Objects.requireNonNull(world);
        this.read = Objects.requireNonNull(read);
    }

    public TickResult tick(Runnable tickTask, boolean humanMovement) {
        return control.tick(() -> tickLocked(tickTask, humanMovement));
    }

    private TickResult tickLocked(Runnable tickTask, boolean humanMovement) {
        ControlManager.Transition transition = null;
        if (humanMovement && control.owner() == ControlManager.Authority.GUARD) {
            transition = control.onHumanInput(true, false);
        }
        Reading reading = read.get();
        if (!reading.safety().connected()) return new TickResult(GuardPlan.SAFE, false, transition);
        updateAirLatch(reading);
        GuardPlan plan = evaluate(reading);
        boolean threatPresent = plan.action() != GuardPlan.Action.NONE;
        var owner = control.owner();
        if (owner == ControlManager.Authority.HUMAN) {
            appliedPlan = GuardPlan.SAFE;
            safeTicks = 0;
            return new TickResult(plan, threatPresent, transition);
        }

        if (threatPresent) {
            safeTicks = 0;
            if (owner != ControlManager.Authority.GUARD) {
                if (humanMovement) return new TickResult(plan, true, null);
                seekAirTicks = 0;
                transition = control.acquireSurvivalGuard(plan.reason());
                appliedPlan = GuardPlan.SAFE;
            }
        } else if (owner == ControlManager.Authority.GUARD) {
            safeTicks++;
            if (safeTicks >= RECOVERY_TICKS) {
                transition = control.releaseSurvivalGuard("SAFETY_RESTORED");
                appliedPlan = GuardPlan.SAFE;
                return new TickResult(plan, false, transition);
            }
        } else {
            tickTask.run();
            return new TickResult(plan, false, null);
        }

        if (plan.action() == GuardPlan.Action.SEEK_AIR) {
            if (seekAirTicks >= MAX_SEEK_AIR_TICKS) {
                plan = active(GuardPlan.Action.HALT_AND_ALERT, "SEEK_AIR_TICK_LIMIT");
            } else {
                seekAirTicks++;
            }
        }
        world.setSafetyRestored(false);
        if (!plan.equals(appliedPlan)) {
            world.setGuardPlan(plan);
            appliedPlan = plan;
        }
        // On recovery, the existing action is left in a safe adapter state.
        if (threatPresent) world.performGuardStep();
        return new TickResult(plan, threatPresent, transition);
    }

    public void worldDisconnected() {
        control.runLocked(() -> {
            appliedPlan = GuardPlan.SAFE;
            seekAirLatch = false;
            airRecoveryTicks = 0;
            seekAirTicks = 0;
            safeTicks = 0;
            control.worldDisconnected();
        });
    }

    public boolean isSeekAirLatchActive() { return seekAirLatch; }

    private void updateAirLatch(Reading reading) {
        SafetyReading safety = reading.safety();
        if (reading.submerged() && safety.maximumAir() > 0
                && safety.air() <= Math.min(120, safety.maximumAir() / 2)) {
            seekAirLatch = true;
            airRecoveryTicks = 0;
        } else if (seekAirLatch) {
            if (!reading.submerged() && safety.maximumAir() > 0 && safety.air() >= safety.maximumAir()) {
                if (++airRecoveryTicks >= RECOVERY_TICKS) {
                    seekAirLatch = false;
                    seekAirTicks = 0;
                }
            } else {
                airRecoveryTicks = 0;
            }
        }
    }

    private GuardPlan evaluate(Reading reading) {
        SafetyReading safety = reading.safety();
        if (safety.inLava() || reading.burning()) {
            return active(safety.safeAnchorKnown() ? GuardPlan.Action.ESCAPE_LAVA
                    : GuardPlan.Action.HALT_AND_ALERT, "LAVA_OR_FIRE");
        }
        if (seekAirLatch) return active(GuardPlan.Action.SEEK_AIR, "LOW_AIR");
        if (reading.health() <= 6 || (safety.food() <= 6 && !safety.hasFood())) {
            return active(safety.safeAnchorKnown() ? GuardPlan.Action.RETREAT
                    : GuardPlan.Action.HALT_AND_ALERT, reading.health() <= 6 ? "LOW_HEALTH" : "STARVING");
        }
        if (safety.food() <= 12 && safety.hasFood()) {
            return active(GuardPlan.Action.EAT_FOOD, "LOW_FOOD");
        }
        if (reading.criticalMiningTool()) {
            return active(GuardPlan.Action.PROTECT_TOOL, "CRITICAL_TOOL_DURABILITY");
        }
        if (safety.returnHomeRequested() && !safety.atHome()) {
            return active(safety.homeKnown() ? GuardPlan.Action.RETURN_HOME
                    : GuardPlan.Action.HALT_AND_ALERT, "RETURN_HOME_REQUESTED");
        }
        return GuardPlan.SAFE;
    }

    private static GuardPlan active(GuardPlan.Action action, String reason) {
        return new GuardPlan(CoreEngine.GuardMode.ACTIVE, action, reason);
    }
}
