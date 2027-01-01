package net.alpaka.addons.features.dps

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The window, the fight's figures and its end, on millisecond times. */
class DpsFightTest {

    private val delta = 1e-6

    /** A fight with [amount] every [everyMs] from 0 to [untilMs], with a 3-second window. */
    private fun steady(amount: Long, everyMs: Long, untilMs: Long): DpsFight {
        val fight = DpsFight(0L, 3_000L)
        var time = 0L
        while (time <= untilMs) {
            fight.record(time, amount, false)
            time += everyMs
        }
        return fight
    }

    @Test
    fun currentDpsIsTheWindowsDamagePerSecond() {
        // 100k every 250 ms is 400k a second; at 10 s the window holds the hits after 7 s, twelve of them.
        val fight = steady(100_000L, 250L, 10_000L)
        assertEquals(400_000.0, fight.currentDps(10_000L), delta)
    }

    @Test
    fun theWindowLetsOldHitsGo() {
        val fight = steady(100_000L, 250L, 10_000L)
        // 1.5 s after the last hit only the hits after 8.5 s are left: six of them.
        assertEquals(200_000.0, fight.currentDps(11_500L), delta)
        // A whole window later nothing is.
        assertEquals(0.0, fight.currentDps(13_000L), delta)
    }

    @Test
    fun earlyInTheFightItDividesByTheTimeSoFar() {
        val fight = DpsFight(0L, 3_000L)
        fight.record(0L, 1_000_000L, true)
        // One second at least: a single opening hit reads as its damage per second, not as infinity.
        assertEquals(1_000_000.0, fight.currentDps(0L), delta)
        fight.record(2_000L, 1_000_000L, false)
        // Two million in the two seconds so far, not in a window that has not passed yet.
        assertEquals(1_000_000.0, fight.currentDps(2_000L), delta)
    }

    @Test
    fun averageRunsFromTheFirstHitToTheLast() {
        val fight = DpsFight(0L, 3_000L)
        fight.record(0L, 3_000_000L, false)
        fight.record(10_000L, 2_000_000L, false)
        assertEquals(10_000L, fight.durationMs())
        assertEquals(500_000.0, fight.averageDps(), delta)
    }

    @Test
    fun aFightOfOneHitAveragesOverOneSecond() {
        val fight = DpsFight(5_000L, 3_000L)
        fight.record(5_000L, 750_000L, false)
        assertEquals(0L, fight.durationMs())
        assertEquals(750_000.0, fight.averageDps(), delta)
    }

    @Test
    fun peakIsTheBestFullWindow() {
        val fight = DpsFight(0L, 3_000L)
        // A slow start, a burst of 9M between 4 and 6 s, then slow again.
        var time = 0L
        while (time <= 12_000L) {
            val burst = time in 4_000L..6_000L
            fight.record(time, if (burst) 1_000_000L else 100_000L, burst)
            time += 250L
        }
        // The best 3-second window: 5 s of it hold the nine burst hits, the rest slow ones.
        val best = (9 * 1_000_000L + 3 * 100_000L) / 3.0
        assertEquals(best, fight.peakDps(), 1.0)
        assertTrue(fight.peakDps() > fight.averageDps())
    }

    @Test
    fun aFightShorterThanTheWindowPeaksAtItsAverage() {
        val fight = DpsFight(0L, 3_000L)
        fight.record(0L, 400_000L, false)
        fight.record(1_000L, 400_000L, false)
        fight.record(2_000L, 400_000L, false)
        assertEquals(fight.averageDps(), fight.peakDps(), delta)
    }

    @Test
    fun theFightEndsOnlyAfterTheQuietTime() {
        val fight = DpsFight(0L, 3_000L)
        fight.record(0L, 1_000L, false)
        fight.record(4_000L, 1_000L, false)
        assertFalse(fight.isOver(9_000L, 5_000L), "exactly five quiet seconds is not over yet")
        assertTrue(fight.isOver(9_001L, 5_000L))
        // A gap shorter than the quiet time keeps it one fight.
        assertEquals(4_000L, fight.durationMs())
    }

    @Test
    fun countsHitsCritsAndTheBiggestHit() {
        val fight = DpsFight(0L, 3_000L)
        fight.record(0L, 120_000L, false)
        fight.record(100L, 4_145_735L, true)
        fight.record(200L, 373_116L, false)
        fight.record(300L, 0L, false)
        assertEquals(3, fight.hits)
        assertEquals(1, fight.crits)
        assertEquals(4_145_735L, fight.biggestHit)
        assertEquals(120_000L + 4_145_735L + 373_116L, fight.total)
    }

    @Test
    fun liveBarsAreHalfSecondsUpToNowWithNothingBeforeTheStart() {
        val fight = DpsFight(1_000L, 3_000L)
        fight.record(1_000L, 10L, false)
        fight.record(1_400L, 5L, false)
        fight.record(1_600L, 7L, false)
        fight.record(2_700L, 3L, false)
        val bars = DoubleArray(6)
        fight.liveBars(2_800L, 6, bars)
        // Bars of the fight: 0 (1.0-1.5 s) 15, 1 (1.5-2.0 s) 7, 2 quiet, 3 (2.5-3.0 s) 3; the first two are before it.
        assertArrayEquals(doubleArrayOf(-1.0, -1.0, 15.0, 7.0, 0.0, 3.0), bars, delta)
    }

    @Test
    fun theWholeFightsBarsKeepItsDamage() {
        val fight = steady(100_000L, 250L, 9_750L)
        val bars = fight.fightBars(7)
        // Each bar is damage per half second; times the bars' length in half seconds it is the total.
        val perBar = 20.0 / 7
        assertEquals(fight.total.toDouble(), bars.sum() * perBar, 1.0)
        // A steady fight is a flat graph.
        for (bar in bars) assertEquals(200_000.0, bar, 1.0)
    }

    @Test
    fun aLongFightsGraphCoarsensButKeepsItsDamage() {
        // Twenty minutes of hits, far more half seconds than the graph keeps.
        val fight = steady(50_000L, 500L, 1_200_000L)
        assertTrue(fight.seriesBucketMs > DpsFight.BUCKET_MS)
        val bars = fight.fightBars(30)
        val buckets = (fight.durationMs() / fight.seriesBucketMs + 1).toDouble()
        assertEquals(fight.total.toDouble(), bars.sum() * buckets / 30, fight.total * 0.01)
    }

    @Test
    fun resampleSpreadsFewValuesOverMoreParts() {
        val parts = resample(longArrayOf(10L, 20L), 2, 4)
        assertArrayEquals(doubleArrayOf(10.0, 10.0, 20.0, 20.0), parts, delta)
    }

    @Test
    fun resampleSumsManyValuesIntoFewerParts() {
        val parts = resample(longArrayOf(1L, 2L, 3L, 4L, 5L, 6L), 6, 3)
        // Each part is the mean of the two values it covers.
        assertArrayEquals(doubleArrayOf(1.5, 3.5, 5.5), parts, delta)
    }
}
