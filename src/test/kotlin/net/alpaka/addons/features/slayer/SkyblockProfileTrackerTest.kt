package net.alpaka.addons.features.slayer

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** The profile the command wheel goes by before Hypixel confirms it. Chat lines are from real logs. */
class SkyblockProfileTrackerTest {
    private val t0 = 1_000_000L

    private fun likely(now: Long) = SkyblockProfileTracker.likelyFor("acc", onHypixel = false, { emptyList() }, now)

    @AfterEach
    fun forget() = SkyblockProfileTracker.clear()

    @Test
    fun onlyHypixelsOwnLineStartsASwitch() {
        assertEquals("peach", SkyblockProfileTracker.switchingTo("Switching to profile Peach..."))
        assertNull(SkyblockProfileTracker.switchingTo("Your profile was changed to: Peach (Co-op)"))
        assertNull(SkyblockProfileTracker.switchingTo("[318] Someone: Switching to profile Peach..."))
    }

    @Test
    fun aSwitchCountsFromItsFirstLineButIsNotFiledYet() {
        SkyblockProfileTracker.onSwitchStarted("acc", "peach", t0)
        assertEquals("peach", likely(t0 + 11_000))
        assertNull(SkyblockProfileTracker.currentFor("acc"), "what is filed per profile waits for the confirmation")
        assertNull(SkyblockProfileTracker.likelyFor("other", onHypixel = false, { emptyList() }, t0))
    }

    @Test
    fun aSwitchThatIsNeverConfirmedIsGivenUp() {
        SkyblockProfileTracker.onSwitchStarted("acc", "peach", t0)
        assertNull(likely(t0 + 60_000))
    }

    @Test
    fun aLateLineOfTheOldProfileDoesNotEndTheSwitch() {
        SkyblockProfileTracker.onSwitchStarted("acc", "peach", t0)
        SkyblockProfileTracker.onAnnounced("You are playing on profile: Kiwi", "kiwi")
        assertEquals("peach", likely(t0 + 1_000))
        SkyblockProfileTracker.onAnnounced("Your profile was changed to: Peach (Co-op)", "peach")
        assertNull(likely(t0 + 5_000), "from here on the announced profile counts")
    }

    @Test
    fun theTabListNamesTheProfile() {
        assertEquals("kiwi", SkyblockProfileTracker.fromTabLines(listOf("Players (12)", "Area: Hub", "Profile: Kiwi")))
        assertEquals("peach", SkyblockProfileTracker.fromTabLines(listOf(" Profile: Peach ♲")))
        assertNull(SkyblockProfileTracker.fromTabLines(listOf("Area: Hub", "Profile: ")))
    }
}
