package dev.mcaicore;

@FunctionalInterface
public interface BlockValidationPort {
    /** Returns null for an unknown block. */
    Block lookup(String blockId);

    record Block(boolean isAir, float destroySpeed, String targetItemId) {
        public Block(boolean isAir, float destroySpeed) { this(isAir, destroySpeed, null); }
    }
}
