package dev.mcaicore;

/** Stage B additive interface. The Round 2 WorldPort methods remain unchanged. */
public interface GuardPort extends WorldPort {
    SafetyReading readSafety();
    void setSafetyRestored(boolean restored);
    void setGuardPlan(GuardPlan plan);
}
