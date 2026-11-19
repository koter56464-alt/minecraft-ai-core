package dev.mcaicore;

import java.util.Objects;

/**
 * Keeps ONE existing CoreEngine, Guard and mutable WorldPort across a temporary
 * client-world disconnect. The game adapter must independently verify that the
 * newly connected world is the same before calling resumed(); a different world
 * must instantiate a NEW session, never silently reuse the old task.
 *
 * No task budget is spent while disconnected. Paths and cached anchors are NOT
 * persisted: Stage C must replan any navigation after HARD_HANDOFF.
 */
public final class SessionContinuity {
    private final CoreEngine engine;
    private final GuardV1 guard;
    private final WorldPort world;
    private boolean disconnected;

    public SessionContinuity(CoreEngine engine, GuardV1 guard, WorldPort world) {
        this.engine = Objects.requireNonNull(engine);
        this.guard = Objects.requireNonNull(guard);
        this.world = Objects.requireNonNull(world);
    }

    public void disconnectedTick() {
        if (!disconnected) {
            // Entering a menu must first physically cancel the old Baritone path,
            // and then revoke all pre-disconnect command tokens.
            world.stopAllMovement();
            engine.hardHandoffToGuard();
            disconnected = true;
        }
        // Sensor 'connected=false' keeps the Guard in HANDOFF. Even if the
        // client tick fires in menus, CoreEngine elapsedTicks cannot advance.
        guard.tick();
    }

    /** Only AFTER same-world/session verification by the caller. */
    public void resumed() { disconnected = false; }

    public GuardPlan connectedTick() {
        if (disconnected) throw new IllegalStateException("world identity not verified");
        return guard.tick();
    }

    public boolean isDisconnected() { return disconnected; }
}
