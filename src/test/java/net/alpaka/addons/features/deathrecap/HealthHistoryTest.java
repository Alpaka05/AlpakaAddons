package net.alpaka.addons.features.deathrecap;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HealthHistoryTest {

    @Test
    void keepsTheNewestOnceFull() {
        HealthHistory history = new HealthHistory(4);
        for (int i = 0; i < 6; i++) history.add(i * 50L, 100 - i, 100, HealthHistory.SKYBLOCK, HitTag.NONE);
        assertEquals(4, history.size());
        HealthHistory.Window all = history.window(Long.MIN_VALUE, Long.MAX_VALUE);
        assertArrayEquals(new long[] {100, 150, 200, 250}, all.times());
        assertArrayEquals(new float[] {98, 97, 96, 95}, all.health());
        assertEquals(250L, history.newestTime());
    }

    @Test
    void aWindowIsOldestFirstAndInclusive() {
        HealthHistory history = new HealthHistory(8);
        for (int i = 0; i < 8; i++) history.add(1000 + i * 50L, i, 10, 0, HitTag.NONE);
        HealthHistory.Window window = history.window(1100, 1250);
        assertArrayEquals(new long[] {1100, 1150, 1200, 1250}, window.times());
        assertArrayEquals(new float[] {2, 3, 4, 5}, window.health());
        assertEquals(0, history.window(5000, 6000).size());
    }

    @Test
    void aWindowAcrossTheWrap() {
        HealthHistory history = new HealthHistory(5);
        for (int i = 0; i < 12; i++) history.add(i, i, 20, 0, HitTag.NONE);
        HealthHistory.Window window = history.window(8, 11);
        assertArrayEquals(new long[] {8, 9, 10, 11}, window.times());
    }

    @Test
    void flagsAndTagsComeAlong() {
        HealthHistory history = new HealthHistory(4);
        history.add(1, 50, 100, HealthHistory.SKYBLOCK, HitTag.LAVA);
        history.add(2, 40, 100, 0, HitTag.NONE);
        HealthHistory.Window window = history.window(0, 10);
        assertTrue(window.skyblock(0));
        assertFalse(window.skyblock(1));
        assertEquals(HitTag.LAVA, window.tag(0));
        assertEquals(HitTag.NONE, window.tag(1));
        assertArrayEquals(new float[] {100, 100}, window.max());
    }

    @Test
    void clearForgetsEverything() {
        HealthHistory history = new HealthHistory(4);
        history.add(1, 1, 1, 0, HitTag.NONE);
        history.clear();
        assertEquals(0, history.size());
        assertEquals(0L, history.newestTime());
        assertEquals(0, history.window(Long.MIN_VALUE, Long.MAX_VALUE).size());
        history.add(7, 3, 4, 0, HitTag.NONE);
        assertArrayEquals(new long[] {7}, history.window(0, 10).times());
    }

    @Test
    void aRingNeedsRoom() {
        assertThrows(IllegalArgumentException.class, () -> new HealthHistory(1));
    }

    @Test
    void damageTypes() {
        assertEquals(HitTag.LAVA, HitTag.ofDamageType("lava"));
        assertEquals(HitTag.FIRE, HitTag.ofDamageType("on_fire"));
        assertEquals(HitTag.FALL, HitTag.ofDamageType("fall"));
        assertEquals(HitTag.VOID, HitTag.ofDamageType("fell_out_of_world"));
        assertEquals(HitTag.NONE, HitTag.ofDamageType("generic"));
        assertEquals(HitTag.NONE, HitTag.ofDamageType("mob_attack"));
        assertEquals(HitTag.NONE, HitTag.ofDamageType(null));
        assertEquals(HitTag.NONE, HitTag.ofOrdinal(-1));
        assertEquals(HitTag.NONE, HitTag.ofOrdinal(999));
        assertEquals(HitTag.VOID, HitTag.ofOrdinal(HitTag.VOID.ordinal()));
    }
}
