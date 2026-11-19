package dev.mcaicore;

/** Selects only the relevant checks under the existing portable assertion shim. */
public final class TargetedLedgerCheckRunner {
    @FunctionalInterface
    private interface Check { void run() throws Exception; }

    private record Case(String name, Check check) { }

    public static void main(String[] args) {
        var targeted = new Case("throwingOracleLeavesNoPartialBreakAndSameIdCanBeRetried",
                new DropProvenanceLedgerOracleFailureTest()::throwingOracleLeavesNoPartialBreakAndSameIdCanBeRetried);
        var regression = new Round5RegressionTest();
        var boundaries = new Round5AttackTest();
        Case[] cases = args.length == 1 && args[0].equals("--red")
                ? new Case[]{targeted}
                : new Case[]{targeted,
                    new Case("conflictingBreakReplayCannotReplaceOriginalLootCap",
                            regression::conflictingBreakReplayCannotReplaceOriginalLootCap),
                    new Case("identicalBreakReplayDoesNotReinvokeOracle",
                            regression::identicalBreakReplayDoesNotReinvokeOracle),
                    new Case("invalidOracleDoesNotAuthorizeEntity", regression::invalidOracleDoesNotAuthorizeEntity),
                    new Case("failedInventoryVerificationCannotCreditPickup",
                            regression::failedInventoryVerificationCannotCreditPickup),
                    new Case("linkDropRejectsItemMissingFromOracleExpectations",
                            boundaries::linkDropRejectsItemMissingFromOracleExpectations)};
        int failed = 0;
        for (Case test : cases) {
            try {
                test.check().run();
                System.out.println("PASS " + test.name());
            } catch (AssertionError | Exception failure) {
                failed++;
                System.out.println("FAIL " + test.name());
                failure.printStackTrace(System.out);
            }
        }
        System.out.printf("RESULT passed=%d failed=%d%n", cases.length - failed, failed);
        if (failed != 0) System.exit(1);
    }
}
