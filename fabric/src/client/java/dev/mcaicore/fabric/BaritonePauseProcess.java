package dev.mcaicore.fabric;

import baritone.api.IBaritone;
import baritone.api.process.IBaritoneProcess;
import baritone.api.process.PathingCommand;
import baritone.api.process.PathingCommandType;

/** Baritone v1.20.0's documented REQUEST_PAUSE mechanism, not a chat command. */
public final class BaritonePauseProcess implements IBaritoneProcess {
    private final IBaritone baritone;
    private boolean paused;

    public BaritonePauseProcess(IBaritone baritone) {
        this.baritone = baritone;
        baritone.getPathingControlManager().registerProcess(this);
    }

    public void setPaused(boolean paused) { this.paused = paused; }
    @Override public boolean isActive() { return paused; }
    @Override public PathingCommand onTick(boolean calcFailed, boolean isSafeToCancel) {
        baritone.getInputOverrideHandler().clearAllKeys();
        return new PathingCommand(null, PathingCommandType.REQUEST_PAUSE);
    }
    @Override public boolean isTemporary() { return true; }
    @Override public void onLostControl() { }
    @Override public double priority() { return DEFAULT_PRIORITY + 10; }
    @Override public String displayName0() { return "Minecraft AI Core safety pause"; }
}
