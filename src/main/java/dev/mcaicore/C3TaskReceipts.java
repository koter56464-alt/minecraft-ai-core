package dev.mcaicore;

/** C3 owns when receipts can be credited. The adapter owns Stage B verification. */
public interface C3TaskReceipts {
    C3TaskReceipts NONE = new C3TaskReceipts() { };

    default void withTerminalFence(Runnable terminal) { terminal.run(); }
    default void drain(CoreEngine.Token token, long activeWorldTick, boolean leaseValid) { }
    default void release(CoreEngine.Token token) { }
    default int pending(CoreEngine.Token token) { return 0; }
    default void discard(CoreEngine.Token token) { }
    default void settleDecision(CoreEngine.Token token, long activeWorldTick, int remaining, String reason) { }
}
