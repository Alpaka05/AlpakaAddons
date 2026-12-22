package net.alpaka.addons.features.slayer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The cocoon lines, color codes already stripped: the old boss line, the new wording, and a miniboss. */
class SlayerCocoonLineTest {

    @Test
    void theOldBossLineStillCounts() {
        assertTrue(SlayerDropTracker.isBossCocooned("  YOU COCOONED YOUR SLAYER BOSS"));
    }

    @Test
    void theNewWordingCountsForABossName() {
        assertTrue(SlayerDropTracker.isBossCocooned("CAUGHT! You cocooned an Inferno Demonlord IV!"));
        assertEquals(SlayerType.BLAZE, SlayerDropTracker.cocoonedBoss("CAUGHT! You cocooned an Inferno Demonlord IV!"));
        assertEquals(SlayerType.BLAZE, SlayerDropTracker.cocoonedBoss("CAUGHT! You cocooned the Inferno Demonlord!"));
        assertEquals(SlayerType.ZOMBIE, SlayerDropTracker.cocoonedBoss("  CAUGHT! You cocooned a Revenant Horror V!"));
        assertEquals(SlayerType.VAMPIRE, SlayerDropTracker.cocoonedBoss("CAUGHT! You cocooned your Riftstalker Bloodfiend III!"));
    }

    @Test
    void aMinibossIsNoBoss() {
        assertFalse(SlayerDropTracker.isBossCocooned("CAUGHT! You cocooned a Kindleheart Demon!"));
        assertNull(SlayerDropTracker.cocoonedBoss("CAUGHT! You cocooned a Kindleheart Demon!"));
        assertNull(SlayerDropTracker.cocoonedBoss("CAUGHT! You cocooned a Tarantula Vermin!"));
        assertNull(SlayerDropTracker.cocoonedBoss("CAUGHT! You cocooned a Sven Alpha!"));
    }
}
