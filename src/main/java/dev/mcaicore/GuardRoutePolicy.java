package dev.mcaicore;

/**
 * Pure navigation-handoff decisions shared by the Fabric adapter and Java 21 tests.
 * A route accepted by HARD_HANDOFF must not be cancelled just because the
 * immediate hazard cleared before the player reached the verified retreat target.
 */
public final class GuardRoutePolicy {
    private GuardRoutePolicy() { }

    public static boolean preserveRetreat(GuardPlan current, GuardPlan next,
                                          boolean routeIssued, boolean atDestination) {
        return routeIssued && !atDestination
                && current.action() == GuardPlan.Action.RETREAT_TO_SAFE_ANCHOR
                && next.action() == GuardPlan.Action.NONE
                && (next.mode() == CoreEngine.GuardMode.SOFT_PAUSE
                    || next.mode() == CoreEngine.GuardMode.NONE);
    }

    public static boolean mayRestoreControl(boolean sensorsSafeForTwoTicks,
                                            boolean unresolvedRoute,
                                            boolean retreatInProgress,
                                            boolean atDestination) {
        return sensorsSafeForTwoTicks && !unresolvedRoute
                && (!retreatInProgress || atDestination);
    }
    /**
     * Sticky retreat ownership is independent of the latest sensor plan.
     * The guard plan can read SAFE while a verified retreat Baritone goal is
     * still in progress. This predicate never authorizes an unsafe destination.
     */
    public static boolean preserveActiveRetreat(boolean retreatActive, GuardPlan next,
                                               boolean routeIssued, boolean arrived,
                                               boolean destinationSafe) {
        return retreatActive && routeIssued && !arrived && destinationSafe
                && next.action() == GuardPlan.Action.NONE;
    }

    /**
     * Additive sticky ownership for active SEEK_AIR rescue: prevents EAT_FOOD or
     * transient SAFE/SEEK_AIR toggles from cancelling a progressing rescue route.
     */
    public static boolean preserveActiveRescue(boolean rescueActive, GuardPlan next,
                                               boolean routeIssued, boolean arrived) {
        return rescueActive && routeIssued && !arrived
                && (next.action() == GuardPlan.Action.NONE
                    || next.action() == GuardPlan.Action.SEEK_AIR
                    || next.action() == GuardPlan.Action.EAT_FOOD);
    }
}
