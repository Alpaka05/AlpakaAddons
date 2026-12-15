package net.alpaka.addons.features.sessionrecap

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SkillXpCounterTest {

    private val counter = SkillXpCounter()

    private fun read(bar: String): Double = RecapParse.skillReadings(bar).sumOf { counter.read(it) }

    @Test
    fun theSameLineSentAgainCountsOnce() {
        assertEquals(10.9, read("+10.9 Combat (313,937.1/600,000)"), 1e-9)
        // Hypixel repeats the action bar about twice a second for a few seconds.
        repeat(6) { assertEquals(0.0, read("+10.9 Combat (313,937.1/600,000)")) }
        assertEquals(10.9, read("+10.9 Combat (313,948/600,000)"), 1e-6)
    }

    @Test
    fun severalKillsBetweenTwoLinesCountInFull() {
        read("+10.9 Combat (313,937.1/600,000)")
        // Three kills, but the action bar only showed the last one's gain.
        assertEquals(32.7, read("+10.9 Combat (313,969.8/600,000)"), 1e-6)
    }

    @Test
    fun aLevelUpBetweenTwoLines() {
        read("+20 Combat (599,990/600,000)")
        assertEquals(30.0, read("+30 Combat (20/700,000)"), 1e-9)
    }

    @Test
    fun aMaxedSkillCountsWhatTheLineSays() {
        read("+207.2 Hunting (5,183,244/0)")
        assertEquals(207.2, read("+207.2 Hunting (5,183,451.2/0)"), 1e-6)
    }

    @Test
    fun percentagesWithTheLevelKnown() {
        counter.level("Farming", 35)
        read("+2 Farming (12.40%)")
        // Level 35 to 36 takes 1.8M XP: 0.05% of it.
        assertEquals(900.0, read("+2 Farming (12.45%)"), 1e-6)
        assertFalse("Farming" in counter.approximate)
    }

    @Test
    fun percentagesAcrossALevelUp() {
        counter.level("Farming", 35)
        read("+2 Farming (99.90%)")
        // The rest of level 35 (0.1% of 1.8M) and the start of 36 (0.1% of 1.9M).
        assertEquals(3_700.0, read("+2 Farming (0.10%)"), 1e-6)
        // The counter moved on to level 36 by itself.
        assertEquals(1_900.0, read("+2 Farming (0.20%)"), 1e-6)
    }

    @Test
    fun percentagesWithoutTheLevelAreApproximate() {
        assertEquals(2.0, read("+2 Farming (1.01%)"))
        assertEquals(2.0, read("+2 Farming (1.02%)"))
        assertTrue("Farming" in counter.approximate)
    }

    @Test
    fun aProfileSwitchStartsAfresh() {
        read("+10.9 Combat (313,937.1/600,000)")
        counter.rebase()
        // Another profile's Combat: no difference to the last one, just what the line says.
        assertEquals(5.0, read("+5 Combat (1,000/50,000)"))
    }

    @Test
    fun skillsAreCountedApart() {
        read("+10.9 Combat (313,937.1/600,000)")
        read("+30 Runecrafting (969/1000)")
        assertEquals(10.9, read("+10.9 Combat (313,948/600,000)"), 1e-6)
        assertEquals(15.0, read("+15 Runecrafting (984/1000)"), 1e-9)
    }
}
