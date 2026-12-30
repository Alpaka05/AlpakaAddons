package net.alpaka.addons.features.dopamine;

import net.alpaka.addons.features.dopamine.MiningRhythm.Break;
import net.alpaka.addons.features.dopamine.MiningRhythm.Grade;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MiningRhythmTest {

    private final MiningRhythm rhythm = new MiningRhythm();
    private long now = 1_000_000;

    private Break mine(String kind, long gap, long spent) {
        long start = now + gap;
        now = start + spent;
        return rhythm.broke(kind, start, now);
    }

    private void learn(String kind) {
        for (int i = 0; i < 6; i++) mine(kind, 50, 500);
    }

    @Test
    void learnsHowFastABlockBreaks() {
        assertEquals(Grade.LEARNING, mine("Jade", 50, 500).grade());
        learn("Jade");
        assertEquals(Grade.PERFECT, mine("Jade", 50, 520).grade());
        assertEquals(Grade.CLEAN, mine("Jade", 50, 610).grade());
        assertEquals(Grade.OK, mine("Jade", 50, 750).grade());
        assertEquals(Grade.SLOW, mine("Jade", 50, 1_200).grade());
    }

    @Test
    void everyKindHasItsOwnPace() {
        learn("Jade");
        assertEquals(Grade.LEARNING, mine("Jasper", 50, 900).grade());
        for (int i = 0; i < 4; i++) mine("Jasper", 50, 900);
        assertEquals(Grade.PERFECT, mine("Jasper", 50, 900).grade());
    }

    @Test
    void followsAFasterDrill() {
        learn("Jade");
        for (int i = 0; i < 16; i++) mine("Jade", 50, 250);
        assertEquals(Grade.SLOW, mine("Jade", 50, 500).grade());
    }

    @Test
    void flicksAreQuickSwitches() {
        assertFalse(mine("Jade", 0, 500).flick(), "nothing came before the first block");
        assertTrue(mine("Jade", 100, 500).flick());
        assertFalse(mine("Jade", 400, 500).flick());
        // With ping the next block is started before the last one is seen to break.
        assertTrue(mine("Jade", -200, 700).flick());
    }

    @Test
    void efficiencyIsBestAgainstSpent() {
        assertEquals(-1, rhythm.efficiency(now));
        learn("Jade");
        assertEquals(100, rhythm.efficiency(now));
        rhythm.startOver();
        // Half a second lost before every block that takes half a second, 150 ms of it forgiven.
        mine("Jade", 0, 500);
        for (int i = 0; i < 9; i++) mine("Jade", 650, 500);
        assertEquals(53, rhythm.efficiency(now), 1);
    }

    @Test
    void walkingToTheNextVeinIsNotTimed() {
        learn("Jade");
        mine("Jade", 6_000, 500);
        assertEquals(100, rhythm.efficiency(now));
    }

    @Test
    void efficiencyCoversTheLastMinute() {
        learn("Jade");
        assertEquals(-1, rhythm.efficiency(now + 61_000));
    }
}
