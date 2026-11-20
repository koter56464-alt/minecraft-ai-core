package dev.mcaicore;

@FunctionalInterface
public interface BlockValidationPort {
    /** Returns null for an unknown block. */
    Block lookup(String blockId);

    record Block(boolean isAir, float destroySpeed) { }
}
