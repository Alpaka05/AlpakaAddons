package net.alpaka.addons.features.purchasegoal

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EarningsTest {
    private val start = 1_000_000_000_000L
    private val bucket = Earnings.BUCKET_MS

    /** [nets] bucket by bucket, each a full bucket of play, starting at [from]. */
    private fun played(nets: List<Double>, from: Long = start): Earnings {
        val earnings = Earnings()
        nets.forEachIndexed { i, net ->
            val at = from + i * bucket
            earnings.add(net, at)
            earnings.addActive(bucket, at)
        }
        return earnings
    }

    private fun pace(earnings: Earnings, now: Long): Double {
        val estimate = earnings.estimate(now)
        assertTrue(estimate is Earnings.Estimate.Pace, "expected a pace, got $estimate")
        return (estimate as Earnings.Estimate.Pace).coinsPerHour
    }

    @Test
    fun `says it is collecting data before a quarter of an hour of play`() {
        val earnings = played(listOf(5e6, 5e6))
        assertEquals(Earnings.Estimate.Collecting(2 * bucket), earnings.estimate(start + 3 * bucket))
        assertEquals(Earnings.Estimate.Collecting(0), Earnings().estimate(start))
    }

    @Test
    fun `a steady income is its pace`() {
        val earnings = played(List(24) { 1e6 })
        assertEquals(12e6, pace(earnings, start + 24 * bucket), 1.0)
    }

    @Test
    fun `one large purchase does not stop the clock`() {
        val nets = MutableList(24) { 1e6 }
        nets[10] = -500e6
        val earnings = played(nets)
        // The purchase counts like a typical bucket's movement (1M), not like half a billion.
        assertEquals(11e6, pace(earnings, start + 24 * bucket), 1.0)
    }

    @Test
    fun `costs that come back all the time count in full`() {
        val nets = List(24) { if (it % 2 == 0) 3e6 else -1e6 }
        val earnings = played(nets)
        assertEquals(12e6, pace(earnings, start + 24 * bucket), 1.0)
    }

    @Test
    fun `a sale of a whole hour's drops counts in full`() {
        val nets = List(24) { if (it % 12 == 11) 60e6 else 0.0 }
        val earnings = played(nets)
        assertEquals(60e6, pace(earnings, start + 24 * bucket), 1.0)
    }

    @Test
    fun `losing coins over the window is no pace`() {
        val earnings = played(List(24) { -1e6 })
        assertEquals(Earnings.Estimate.NoGain, earnings.estimate(start + 24 * bucket))
        assertEquals(Earnings.Estimate.NoGain, played(List(6) { 0.0 }).estimate(start + 6 * bucket))
    }

    @Test
    fun `only the newest two hours of play count`() {
        val earnings = played(List(24) { 50e6 } + List(24) { 1e6 })
        assertEquals(12e6, pace(earnings, start + 48 * bucket), 1.0)
    }

    @Test
    fun `play from long ago is left out`() {
        val earnings = played(List(24) { 1e6 })
        val later = start + Earnings.MAX_AGE_MS + 24 * bucket + 1
        assertEquals(Earnings.Estimate.Collecting(0), earnings.estimate(later))
        earnings.prune(later)
        assertTrue(earnings.buckets.isEmpty())
    }

    @Test
    fun `idle time does not count but its coins do`() {
        val earnings = Earnings()
        earnings.addActive(15 * 60_000L, start)
        // Coins from a sale that came in while standing idle: no play time to go with them.
        earnings.add(3e6, start + 3_600_000L)
        assertEquals(12e6, pace(earnings, start + 3_600_000L), 1.0)
    }

    @Test
    fun `play is split over buckets as they fill`() {
        val earnings = Earnings()
        earnings.addActive(12 * 60_000L, start)
        assertEquals(listOf(bucket, bucket, 2 * 60_000L), earnings.buckets.map { it.activeMs })
        assertTrue(earnings.buckets.size <= Earnings.MAX_BUCKETS)
        earnings.addActive(Earnings.MAX_BUCKETS * bucket * 2, start)
        assertEquals(Earnings.MAX_BUCKETS, earnings.buckets.size)
    }

    @Test
    fun `the ETA is what is left over the pace`() {
        assertEquals(2 * 3_600_000L, Earnings.etaMs(24e6, 12e6))
        assertEquals(0L, Earnings.etaMs(0.0, 12e6))
        assertEquals(Long.MAX_VALUE, Earnings.etaMs(1e6, 0.0))
    }

    @Test
    fun `durations read short`() {
        assertEquals("1m", GoalText.duration(10_000L))
        assertEquals("45m", GoalText.duration(45 * 60_000L))
        assertEquals("3h 20m", GoalText.duration(200 * 60_000L))
        assertEquals("2h", GoalText.duration(2 * 3_600_000L))
        assertEquals("2d 5h", GoalText.duration(53 * 3_600_000L))
        assertEquals("999d+", GoalText.duration(Long.MAX_VALUE / 2))
        assertEquals("just now", GoalText.ago(30_000L))
        assertEquals("2h ago", GoalText.ago(2 * 3_600_000L + 5_000L))
        assertEquals("4.2%", GoalText.percent(0.042))
        assertEquals("12%", GoalText.percent(-0.12))
    }
}
