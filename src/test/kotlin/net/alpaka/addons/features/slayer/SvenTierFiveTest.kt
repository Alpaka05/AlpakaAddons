package net.alpaka.addons.features.slayer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Wolf Slayer after SkyBlock 0.28: Tier V's "Packmaster Soul" and the Restless Cave. */
class SvenTierFiveTest {

    @Test
    fun questLinesReadAsWolf() {
        assertEquals(SlayerType.WOLF, SlayerType.fromScoreboardLine("Sven Packmaster IV"))
        assertEquals(SlayerType.WOLF, SlayerType.fromScoreboardLine("Sven Packmaster V"))
        assertEquals(SlayerType.WOLF, SlayerType.fromScoreboardLine("Packmaster Soul"))
    }

    @Test
    fun tierFiveIsReadWithOrWithoutANumeral() {
        assertEquals(4, SlayerQuestDetector.parseTier("Sven Packmaster IV"))
        assertEquals(5, SlayerQuestDetector.parseTier("Sven Packmaster V"))
        assertEquals(5, SlayerQuestDetector.parseTier("Packmaster Soul"))
        assertEquals(5, SlayerQuestDetector.parseTier("Packmaster Soul V"))
        assertEquals(0, SlayerQuestDetector.parseTier("Sven Packmaster"))
    }

    @Test
    fun tierFiveNameTagIsTheBoss() {
        assertTrue(SlayerBossNameTag.isBoss("[Lv500] ☠ Packmaster Soul 41.2M/60M❤", SlayerType.WOLF.bossNames))
        assertTrue(SlayerBossNameTag.isBoss("☠ Sven Packmaster IV 1.5M❤", SlayerType.WOLF.bossNames))
        // The wolves farmed to summon it carry neither the skull nor a tier.
        assertFalse(SlayerBossNameTag.isBoss("[Lv88] Pack Enforcer 50k/500k❤", SlayerType.WOLF.bossNames))
    }

    @Test
    fun restlessCaveIsAWolfArea() {
        assertTrue(SlayerType.WOLF.isTrackerArea(" ⏣ Restless Cave"))
        assertTrue(SlayerType.WOLF.isSlayerArea("Restless Cave"))
        assertTrue(SlayerType.WOLF.isTrackerArea(" ⏣ Howling Cave"))
        assertFalse(SlayerType.WOLF.isTrackerArea(" ⏣ Moonglade Marsh"))
    }
}
