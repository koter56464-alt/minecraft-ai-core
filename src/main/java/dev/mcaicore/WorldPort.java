package dev.mcaicore;

import java.util.Map;

/**
 * Domain adapter. The real Fabric/Baritone adapter MUST implement these methods;
 * compiling this interface does not establish Minecraft integration.
 */
public interface WorldPort {
    /** Complete task-start inventory snapshot (including non-target items). */
    Map<String, Integer> inventorySnapshot();
    int inventoryCount(String itemId);
    boolean hasUsablePickaxe();

    /** True only after the Guard has independently rechecked safety. */
    boolean isGuardSafetyRestored();

    /** Cancel only task navigation, never the Guard's own movement. */
    void stopTaskMovement();

    /** Must issue Baritone's actual pause request, not just pause the planner. */
    void pauseTaskMovement();

    /** Unpause or construct a NEW route after verifying all task preconditions. */
    void resumeOrReplanTaskMovement();

    /** Physical emergency stop: cancel ALL Baritone movement, including Guard. */
    void stopAllMovement();

    void performGuardStep();
}
