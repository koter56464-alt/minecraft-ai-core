package dev.mcaicore.fabric;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class C3PlayerLifeTest {
    @Test
    void initialPlayerAndTransientNullDoNotInvalidateTheSameLife() {
        var life = new C3PlayerLife();
        var first = new Object();
        assertFalse(life.observe(null, false));
        assertFalse(life.observe(first, true));
        assertFalse(life.observe(null, false));
        assertFalse(life.observe(first, true));
        assertTrue(life.observe(new Object(), true));
        life.reset();
        assertFalse(life.observe(first, true));
    }

    @Test
    void observesBothDeathAndReplacementWithoutReobservingTheSameDeadPlayer() {
        var life = new C3PlayerLife();
        var first = new Object();
        life.observe(first, true);
        assertTrue(life.observe(first, false));
        assertFalse(life.observe(first, false));
        assertTrue(life.observe(new Object(), true));
    }
}
