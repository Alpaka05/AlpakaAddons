package net.alpaka.addons.features.slayer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The Bear line's own countdown, for when the tab list does not name Smoldering Polarization. */
class BearTimerTest {
    private val second = 1_000L
    private val minute = 60 * second
    private val hour = 60 * minute

    /** Far from 0, as a real clock is. */
    private val now = 1_000_000L

    @Test
    fun readsTheTimeFromTheTabList() {
        assertEquals("4m 39s", BearTimer.tabTime("Smoldering Polarization I: 4m 39s"))
        assertEquals("3h", BearTimer.tabTime(" Smoldering Polarization I: 3h"))
        assertEquals("54m", BearTimer.tabTime("Smoldering Polarization I 54m"))
        assertNull(BearTimer.tabTime("Active Effects: (42)"))
        assertNull(BearTimer.tabTime("Glowing Mush Mixin I: 1h 33m"))
    }

    @Test
    fun knowsTheChatLines() {
        assertTrue(BearTimer.isBearEaten("You ate a Re-heated Gummy Polar Bear!"))
        assertFalse(BearTimer.isBearEaten("Party > Alpaka: You ate a Re-heated Gummy Polar Bear!"))
        assertTrue(BearTimer.isEffectsCleared("You cleared all of your active effects!"))
    }

    @Test
    fun aBearCountsWithoutTheTabList() {
        val timer = BearTimer()
        assertNull(timer.text())
        timer.ate(now)
        assertEquals("1h 0m", timer.text())
        timer.advance(18 * minute)
        assertEquals("42m", timer.text())
        timer.ate(now)
        assertEquals("1h 42m", timer.text())
        timer.advance(2 * hour)
        assertNull(timer.text())
    }

    @Test
    fun clearedEffectsEndIt() {
        val timer = BearTimer(hour)
        timer.clear()
        assertNull(timer.text())
    }

    @Test
    fun nothingIsKnownUntilSomethingTellsTheTime() {
        val timer = BearTimer()
        timer.advance(minute)
        assertFalse(timer.known)
        timer.follow("3h", now)
        assertTrue(timer.known)
        assertTrue(BearTimer().apply { ate(now) }.known)
        assertTrue(BearTimer().apply { clear() }.known)
        // Saved as over: off, not unknown.
        assertTrue(BearTimer(0L).known)
    }

    @Test
    fun knowsWhetherTheTabListNamesEveryEffect() {
        val two = listOf("Glowing Mush Mixin I: 1h 33m", "Celestial Mason Jar I: 3d", "Area: Crimson Isle")
        assertTrue(BearTimer.namesEveryEffect(two + "Active Effects: (2)"))
        assertFalse(BearTimer.namesEveryEffect(two + "Active Effects: (42)"))
        assertTrue(BearTimer.namesEveryEffect(listOf("No effects active. Drink Potions or splash them on the")))
        // The footer's count with one effect named, and a tab list that has not arrived yet.
        assertFalse(BearTimer.namesEveryEffect(listOf("You have 4 non-god effects.", "Fiesta Flask I 54m")))
        assertFalse(BearTimer.namesEveryEffect(emptyList()))
    }

    @Test
    fun theTabListOnlyCorrectsATimeOutsideItsRange() {
        val timer = BearTimer(42 * minute + 20 * second)
        timer.follow("42m", now)
        assertEquals(42 * minute + 20 * second, timer.remainingMs)
        timer.follow("40m", now)
        assertEquals(41 * minute, timer.remainingMs)
        timer.follow("1h 12m", now)
        assertEquals(72 * minute, timer.remainingMs)
        timer.follow("3h", now)
        assertEquals(3 * hour, timer.remainingMs)
    }

    @Test
    fun aBearIsNotTakenBackByATabListStillShowingTheOldTime() {
        val timer = BearTimer(10 * minute)
        timer.ate(now)
        timer.follow("10m", now + second)
        assertEquals(70 * minute, timer.remainingMs)
        timer.follow("10m", now + 11 * second)
        assertEquals(11 * minute, timer.remainingMs)
    }

    @Test
    fun writesTheTimeAsHypixelRoundsIt() {
        assertEquals("58s", BearTimer(58 * second).text())
        assertEquals("5m 57s", BearTimer(5 * minute + 57 * second).text())
        assertEquals("42m", BearTimer(42 * minute + 59 * second).text())
        assertEquals("1h 35m", BearTimer(95 * minute).text())
        assertEquals("3h", BearTimer(3 * hour + 59 * minute).text())
        assertEquals("45h", BearTimer(45 * hour).text())
        assertEquals("3d", BearTimer(72 * hour).text())
        assertNull(BearTimer(-5L).text())
    }

    /** Every line chat gets while the timer runs for [seconds], with the second it came at. */
    private fun BearTimer.run(seconds: Int, remind: Boolean = true): List<String> = (1..seconds).mapNotNull {
        advance(second)
        notice(now + it * second, remind)?.let { line -> "$it ${line.drop(2)}" }
    }

    @Test
    fun countsTheEndDownInChatAndRemindsAfter() {
        assertEquals(
            listOf(
                "60 Your Polar Bear runs out in 5 minutes.",
                "300 Your Polar Bear runs out in 1 minute.",
                "350 Your Polar Bear runs out in 10 seconds.",
                "351 Your Polar Bear runs out in 9 seconds.",
                "352 Your Polar Bear runs out in 8 seconds.",
                "353 Your Polar Bear runs out in 7 seconds.",
                "354 Your Polar Bear runs out in 6 seconds.",
                "355 Your Polar Bear runs out in 5 seconds.",
                "356 Your Polar Bear runs out in 4 seconds.",
                "357 Your Polar Bear runs out in 3 seconds.",
                "358 Your Polar Bear runs out in 2 seconds.",
                "359 Your Polar Bear runs out in 1 second.",
                "360 Your Polar Bear ran out!",
                "420 Your Polar Bear is inactive.",
                "480 Your Polar Bear is inactive.",
                "540 Your Polar Bear is inactive.",
            ),
            BearTimer(6 * minute).run(1200),
        )
    }

    @Test
    fun remindsOnlyDuringAQuestAndUntilTheNextBear() {
        val timer = BearTimer(2 * second)
        assertEquals(listOf("1 Your Polar Bear runs out in 1 second.", "2 Your Polar Bear ran out!"), timer.run(600, remind = false))
        assertEquals("§cYour Polar Bear is inactive.", timer.notice(now + 601 * second, remind = true))
        timer.ate(now + 602 * second)
        assertNull(timer.notice(now + 700 * second, remind = true))
        // The next end is counted down like the first.
        assertEquals("3300 Your Polar Bear runs out in 5 minutes.", timer.run(3300).single())
    }

    @Test
    fun aCorrectedTimeWarnsOnlyOnce() {
        val timer = BearTimer(5 * minute + second)
        assertEquals(1, timer.run(2).size)
        timer.follow("5m 3s", now)
        assertEquals(emptyList<String>(), timer.run(10))
        // Far less left than counted: the time that is really left, not the warning's own.
        val late = BearTimer(hour)
        assertNull(late.notice(now, true))
        late.follow("3m", now)
        assertEquals("§eYour Polar Bear runs out in 4 minutes.", late.notice(now + second, true))
    }

    @Test
    fun saysNothingAboutAnEffectThatIsOverOrWasCleared() {
        assertEquals(emptyList<String>(), BearTimer().run(300))
        assertEquals(emptyList<String>(), BearTimer(0L).run(300))
        val timer = BearTimer(hour)
        timer.notice(now, true)
        timer.clear()
        assertEquals(emptyList<String>(), timer.run(300))
    }

    @Test
    fun countsEveryLastSecondThoughTheTabListIsBehind() {
        val timer = BearTimer(12 * second)
        val said = ArrayList<String>()
        // Read about every fifth of a second, never evenly; the tab list refreshes every three seconds.
        var tab = "12s"
        var left = 12 * second
        var at = now
        while (left > -5 * second) {
            left -= 213
            at += 213
            timer.advance(213)
            if ((at - now) / 213 % 14 == 0L && left > 0) tab = "${left / second}s"
            timer.follow(tab, at)
            timer.notice(at, remind = false)?.let { said.add(it.drop(2)) }
        }
        // The first line is the one a login shortly before the end gets.
        val counted = listOf(12, 10, 9, 8, 7, 6, 5, 4, 3, 2).map { "Your Polar Bear runs out in $it seconds." }
        assertEquals(counted + "Your Polar Bear runs out in 1 second." + "Your Polar Bear ran out!", said)
    }
}
