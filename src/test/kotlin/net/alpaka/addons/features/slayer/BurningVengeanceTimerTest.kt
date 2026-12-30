package net.alpaka.addons.features.slayer

import net.alpaka.addons.features.slayer.BurningVengeanceTimer.DURATION_MS
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The Burning Vengeance clock, with the timings measured in the Hypixel fight logs. */
class BurningVengeanceTimerTest {

    @Test
    fun knowsTheDaggersWithTheAbility() {
        assertTrue(BurningVengeanceTimer.isVengeanceDagger("FIREDUST_DAGGER"))
        assertTrue(BurningVengeanceTimer.isVengeanceDagger("BURSTFIRE_DAGGER"))
        assertTrue(BurningVengeanceTimer.isVengeanceDagger("STARRED_HEARTFIRE_DAGGER"))
        assertFalse(BurningVengeanceTimer.isVengeanceDagger("STARRED_HEARTMAW_DAGGER"))
        assertFalse(BurningVengeanceTimer.isVengeanceDagger(null))
    }

    @Test
    fun theFirstHitStartsTheClockAndLaterHitsDoNotRestartIt() {
        val clock = BurningVengeanceTimer.Clock()
        assertNull(clock.remainingMs(0))
        clock.onHit(1_000)
        clock.onHit(1_200)
        clock.onHit(4_000)
        assertEquals(DURATION_MS - 3_000, clock.remainingMs(4_000))
    }

    @Test
    fun aShieldSwitchDuringTheClockMeansTheDamageRepeats() {
        // Fight of 2026-12-30 17:57: first hit 1.30 s, shield to Spirit at 4.00 s, number at 7.35 s.
        val clock = BurningVengeanceTimer.Clock()
        clock.onShield(41, "ASHEN")
        clock.onHit(1_300)
        clock.onShield(41, "ASHEN")
        assertFalse(clock.switched)
        clock.onShield(41, "SPIRIT")
        assertTrue(clock.switched)
        assertEquals(1_300 + DURATION_MS - 7_000, clock.remainingMs(7_000))
    }

    @Test
    fun aSwitchBeforeTheHitDoesNotCount() {
        val clock = BurningVengeanceTimer.Clock()
        clock.onShield(41, "ASHEN")
        clock.onShield(41, "SPIRIT")
        clock.onHit(5_000)
        clock.onShield(41, "SPIRIT")
        assertFalse(clock.switched)
    }

    @Test
    fun anotherTagIsNotASwitch() {
        // The boss comes back from its demons with a new shield tag; that is not a switch.
        val clock = BurningVengeanceTimer.Clock()
        clock.onShield(41, "SPIRIT")
        clock.onHit(0)
        clock.onShield(77, "ASHEN")
        assertFalse(clock.switched)
    }

    @Test
    fun theClockRunsOutAndTheNextHitStartsANewOne() {
        val clock = BurningVengeanceTimer.Clock()
        clock.onHit(0)
        assertNull(clock.remainingMs(DURATION_MS))
        clock.onHit(DURATION_MS + 50)
        assertEquals(DURATION_MS, clock.remainingMs(DURATION_MS + 50))
    }

    @Test
    fun theNumberEndsTheClockEarly() {
        val clock = BurningVengeanceTimer.Clock()
        clock.onShield(41, "ASHEN")
        clock.onHit(0)
        clock.onShield(41, "SPIRIT")
        clock.onProc()
        assertNull(clock.remainingMs(6_000))
        assertFalse(clock.switched)
    }
}
