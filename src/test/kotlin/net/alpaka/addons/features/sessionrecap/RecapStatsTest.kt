package net.alpaka.addons.features.sessionrecap

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class RecapStatsTest {

    private fun session(start: Long, minutes: Long, account: String = "a"): SessionRecord = SessionRecord().also {
        it.startMs = start
        it.endMs = start + minutes * 60_000L
        it.accountId = account
    }

    private fun point(minute: Int, net: Double) = SessionRecord.CoinPoint().also {
        it.minute = minute
        it.net = net
    }

    private fun drop(name: String, tier: String, price: Double? = null, count: Int = 1, minute: Int = 0) =
        SessionRecord.Drop().also {
            it.name = name
            it.tier = tier
            it.price = price
            it.count = count
            it.minute = minute
        }

    @Test
    fun theBestHour() {
        val r = session(1_000_000L, 130)
        r.coinTimeline = mutableListOf(point(30, 1e6), point(90, 5e6), point(120, 5.5e6))
        // From minute 60 the hour takes in both jumps: 5.5M - 1M.
        assertEquals(60 to 4.5e6, RecapStats.bestHour(r, r.durationMs()))
    }

    @Test
    fun noBestHourInAShortSessionOrALosingOne() {
        val short = session(1_000_000L, 55)
        short.coinTimeline = mutableListOf(point(10, 1e6))
        assertNull(RecapStats.bestHour(short, short.durationMs()))
        val losing = session(1_000_000L, 120)
        losing.coinTimeline = mutableListOf(point(10, -1e6), point(100, -2e6))
        assertNull(RecapStats.bestHour(losing, losing.durationMs()))
    }

    @Test
    fun theBiggestDropByPriceElseByTier() {
        val r = session(1_000_000L, 60)
        r.drops = mutableListOf(drop("Enchanted Diamond", "RARE", 2_000.0, count = 64), drop("Judgement Core", "CRAZY RARE", 98e6),
            drop("Summoning Eye", "CRAZY RARE"))
        // Many of a cheap item are not one big drop.
        assertEquals("Judgement Core", RecapStats.biggestDrop(r)!!.name)

        val unpriced = session(1_000_000L, 60)
        unpriced.drops = mutableListOf(drop("Fine Citrine Gemstone", "RARE"), drop("Hamster Wheel", "VERY RARE", minute = 20),
            drop("Summoning Eye", "CRAZY RARE", minute = 40))
        assertEquals("Summoning Eye", RecapStats.biggestDrop(unpriced)!!.name)

        val common = session(1_000_000L, 60)
        common.drops = mutableListOf(drop("Fine Citrine Gemstone", "RARE"), drop("Cropie", "RARE", 22_000.0, count = 14))
        assertNull(RecapStats.biggestDrop(common))
    }

    @Test
    fun dropsInOrder() {
        val r = session(1_000_000L, 60)
        r.drops = mutableListOf(drop("Fine Citrine Gemstone", "RARE", count = 3), drop("Hamster Wheel", "VERY RARE", 100_000.0, 9),
            drop("Summoning Eye", "CRAZY RARE"), drop("Judgement Core", "CRAZY RARE", 98e6))
        assertEquals(listOf("Judgement Core", "Hamster Wheel", "Summoning Eye", "Fine Citrine Gemstone"),
            RecapStats.sortedDrops(r).map { it.name })
    }

    @Test
    fun changesAgainstTheLastSession() {
        assertEquals(20.0, RecapStats.change(1_200.0, 1_000.0)!!, 1e-9)
        assertEquals(-50.0, RecapStats.change(500.0, 1_000.0)!!, 1e-9)
        // Up from a loss is up.
        assertEquals(150.0, RecapStats.change(500.0, -1_000.0)!!, 1e-9)
        assertNull(RecapStats.change(500.0, 0.0))
        assertNull(RecapStats.change(null, 1_000.0))
        assertEquals("+20%", RecapStats.percent(20.4))
        assertEquals("-8%", RecapStats.percent(-7.6))
        assertEquals("±0%", RecapStats.percent(0.3))
    }

    @Test
    fun ratesNeedAFewMinutes() {
        assertEquals(2e6, RecapStats.perHour(1e6, 30 * 60_000L)!!, 1e-6)
        assertNull(RecapStats.perHour(1e6, 4 * 60_000L))
    }

    @Test
    fun islandsByTimeWithTheSmallOnesTogether() {
        val r = session(1_000_000L, 100)
        r.islands = linkedMapOf("Hub" to 30 * 60_000L, "Garden" to 60 * 60_000L, "Dark Auction" to 60_000L,
            "Gold Mine" to 60_000L, SessionRecord.OUTSIDE to 60_000L)
        val shares = RecapStats.islandShares(r)
        assertEquals(listOf("Garden", "Hub", SessionRecord.OUTSIDE, RecapStats.OTHER), shares.map { it.first })
        assertEquals(2 * 60_000L, shares.last().second)
        assertEquals(92 * 60_000L, RecapStats.skyblockMs(r))
    }

    @Test
    fun theSessionBeforeOnTheSameAccount() {
        val now = session(10_000_000_000L, 90)
        val before = session(9_000_000_000L, 60)
        val older = session(8_000_000_000L, 60)
        val otherAccount = session(9_500_000_000L, 60, account = "b")
        val tooShort = session(9_800_000_000L, 2)
        val later = session(11_000_000_000L, 60)
        val history = listOf(later, now, tooShort, otherAccount, before, older)
        assertSame(before, RecapStats.previous(now, history))
        assertNull(RecapStats.previous(older, history))
    }

    @Test
    fun durationsAndRunTimes() {
        assertEquals("2h 14m", RecapStats.duration(134 * 60_000L))
        assertEquals("45m", RecapStats.duration(45 * 60_000L))
        assertEquals("2h", RecapStats.duration(120 * 60_000L))
        assertEquals("<1m", RecapStats.duration(30_000L))
        assertEquals("02m 50s", RecapStats.runTime(170))
    }
}
