package net.alpaka.addons.features.slayer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** The HUD's rates and session time only move when a boss dies, not while the clock runs between kills. */
class SlayerSessionStatsTest {

    @Test
    fun noRatesBeforeTheFirstKill() {
        val session = SlayerSessionTracker.Session()
        session.activeMs = 120_000L
        assertNull(session.bossesPerHour())
        assertNull(session.xpPerHour())
        assertEquals(0L, session.activeMsAtLastKill)
    }

    @Test
    fun ratesHoldStillBetweenKills() {
        val session = SlayerSessionTracker.Session()
        session.activeMs = 60_000L
        session.recordKill()
        session.xpGained += 500L

        assertEquals(60.0, session.bossesPerHour()!!, 1e-9)
        assertEquals(30_000.0, session.xpPerHour()!!, 1e-9)

        // A minute and a half of grinding later, nothing on the HUD has moved.
        session.activeMs = 150_000L
        assertEquals(60.0, session.bossesPerHour()!!, 1e-9)
        assertEquals(30_000.0, session.xpPerHour()!!, 1e-9)
        assertEquals(60_000L, session.activeMsAtLastKill)

        // The next kill takes a new reading.
        session.activeMs = 180_000L
        session.recordKill()
        session.xpGained += 500L
        assertEquals(40.0, session.bossesPerHour()!!, 1e-9)
        assertEquals(20_000.0, session.xpPerHour()!!, 1e-9)
        assertEquals(180_000L, session.activeMsAtLastKill)
    }
}
