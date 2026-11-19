package dev.mcaicore;

/** Navigation requests are interpreted ONLY by a trusted, client-side adapter. */
public record GuardPlan(CoreEngine.GuardMode mode, Action action, String reason) {
    public enum Action {
        NONE, RETREAT_TO_SAFE_ANCHOR, SEEK_AIR, EAT_FOOD, RETURN_HOME,
        HALT_AND_ALERT, ESCAPE_LAVA, RETREAT, PROTECT_TOOL
    }
    public static final GuardPlan SAFE = new GuardPlan(
            CoreEngine.GuardMode.NONE, Action.NONE, "SAFE");
}
