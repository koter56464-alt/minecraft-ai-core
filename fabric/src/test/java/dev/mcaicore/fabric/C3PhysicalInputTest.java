package dev.mcaicore.fabric;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class C3PhysicalInputTest {
    @Test
    void readsOnlyTheBoundSdlButtonFromThePhysicalMask() {
        int leftAndRight = 0b101;
        assertTrue(C3PhysicalInput.isMouseDown(1, leftAndRight));
        assertTrue(C3PhysicalInput.isMouseDown(3, leftAndRight));
        assertFalse(C3PhysicalInput.isMouseDown(2, leftAndRight));
        assertFalse(C3PhysicalInput.isMouseDown(3, 0));
        assertFalse(C3PhysicalInput.isMouseDown(0, -1));
        assertFalse(C3PhysicalInput.isMouseDown(33, -1));
    }

    @Test
    void guardReleaseMirrorsCurrentPhysicalUseOnlyWhileItOwnsASyntheticHold() {
        var override = new C3PhysicalInput.FoodUseOverride();
        var writes = new ArrayList<Boolean>();
        override.release(() -> { throw new AssertionError("no synthetic hold"); }, writes::add);
        override.hold(writes::add);
        override.release(() -> true, writes::add);
        override.release(() -> false, writes::add);
        override.hold(writes::add);
        override.release(() -> false, writes::add);
        assertEquals(List.of(true, true, true, false), writes);
    }
}
