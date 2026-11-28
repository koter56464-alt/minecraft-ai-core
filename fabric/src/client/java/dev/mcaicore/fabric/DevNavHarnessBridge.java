package dev.mcaicore.fabric;

import dev.mcaicore.C4OakMission;
import dev.mcaicore.ControlManager;
import dev.mcaicore.CoreEngine;
import dev.mcaicore.StatusSnapshot;
import net.minecraft.client.Minecraft;

/**
 * Optional development-only bridge loaded only when {@code -Dmcaicore.navHarness=true}
 * and the {@code dev} source set is packaged into a test derivative.
 */
interface DevNavHarnessBridge {
    void registerCommands();

    void onNewSession(Minecraft client, CoreEngine engine, ControlManager control,
                      C4FabricExecution execution, C4OakMission oakMission, C4Commands c4Commands);

    void onTick(long tick, StatusSnapshot snapshot, boolean integrated, boolean paused);

    void onControlRevoked(String reason);

    void onDisconnect();

    boolean isActive();
}
