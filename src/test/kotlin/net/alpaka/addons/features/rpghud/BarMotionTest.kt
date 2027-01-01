package net.alpaka.addons.features.rpghud

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BarMotionTest {

    /** Runs [motion] toward [target] in 60 fps frames from [fromMs] for [forMs]; returns the end time. */
    private fun run(motion: BarMotion, target: Float, fromMs: Long, forMs: Long): Long {
        var now = fromMs
        while (now < fromMs + forMs) {
            now += 16
            motion.update(target, now, true)
        }
        return now
    }

    @Test
    fun theFirstValueIsThereAtOnce() {
        val motion = BarMotion()
        motion.update(0.8f, 1000, true)
        assertEquals(0.8f, motion.fill)
        assertEquals(0f, motion.trail)
    }

    @Test
    fun aLossDropsFastAndLeavesATrailThatCatchesUp() {
        val motion = BarMotion()
        motion.update(0.8f, 1000, true)
        var now = run(motion, 0.5f, 1000, 200)
        assertTrue(motion.fill < 0.52f, "the fill is nearly down after 200 ms, was ${motion.fill}")
        assertEquals(0.8f, motion.trail, "the trail still stands at the old value")
        now = run(motion, 0.5f, now, 1000)
        assertEquals(0.5f, motion.fill)
        assertEquals(0f, motion.trail, "the trail is gone after a second")
    }

    @Test
    fun furtherHitsDoNotRestartTheTrail() {
        val motion = BarMotion()
        motion.update(1f, 0, true)
        var now = 0L
        var target = 1f
        // A hit every 200 ms for three seconds: the trail must still end about a second after the first.
        var trailEndedAt = -1L
        while (now < 3000) {
            if (now % 200 == 0L) target = (target - 0.05f).coerceAtLeast(0f)
            now += 16
            motion.update(target, now, true)
            if (trailEndedAt < 0 && now > 100 && motion.trail == 0f) trailEndedAt = now
        }
        assertTrue(trailEndedAt in 1..(BarMotion.MAX_TRAIL_MS + 32), "ended at $trailEndedAt")
    }

    @Test
    fun aGainFlowsInWithoutATrail() {
        val motion = BarMotion()
        motion.update(0.2f, 0, true)
        var now = run(motion, 0.6f, 0, 100)
        assertTrue(motion.fill > 0.2f && motion.fill < 0.45f, "still on the way after 100 ms, was ${motion.fill}")
        assertEquals(0f, motion.trail)
        now = run(motion, 0.6f, now, 3000)
        assertEquals(0.6f, motion.fill)
    }

    @Test
    fun withoutMotionTheFillIsTheValue() {
        val motion = BarMotion()
        motion.update(0.9f, 0, false)
        motion.update(0.3f, 16, false)
        assertEquals(0.3f, motion.fill)
        assertEquals(0f, motion.trail)
    }

    @Test
    fun aSnapLeavesNoTrail() {
        val motion = BarMotion()
        motion.update(0.9f, 0, true)
        motion.snap(0.4f, 16)
        motion.update(0.4f, 32, true)
        assertEquals(0.4f, motion.fill)
        assertEquals(0f, motion.trail)
    }

    @Test
    fun theActionBarIsTheAuthorityAndSmallDisagreementIsIgnored() {
        val model = HealthModel()
        assertEquals(-1, model.health)
        model.onShare(0.78f)
        model.onBar(9_734, 12_480)
        // Vanilla's share times the maximum would be 9,734.4 or a little off; it is not asked.
        model.onShare(0.78f)
        assertEquals(9_734, model.health)
        // Regeneration: a small change of the share does not override the server's number.
        model.onShare(0.79f)
        assertEquals(9_734, model.health)
    }

    @Test
    fun aBigHitShowsAtOnceAndIsNotCountedTwice() {
        // Vanilla first, then the action bar with the same hit.
        val first = HealthModel()
        first.onShare(1f)
        first.onBar(1_000, 1_000)
        first.onShare(0.8f)
        assertEquals(800, first.health)
        assertEquals(1_000, first.barHealth, "the number waits for the server")
        first.onBar(800, 1_000)
        assertEquals(800, first.health)

        // The action bar first, vanilla's packet a tick later: still 800, not 600.
        val second = HealthModel()
        second.onShare(1f)
        second.onBar(1_000, 1_000)
        second.onBar(800, 1_000)
        second.onShare(1f)
        assertEquals(800, second.health, "a share that has not changed yet does not undo the hit")
        second.onShare(0.8f)
        assertEquals(800, second.health)
    }

    @Test
    fun healthAboveTheMaximumIsKeptWhileTheHeartsAreFull() {
        val model = HealthModel()
        model.onShare(0.9f)
        model.onBar(16_723, 12_480)
        assertEquals(4_243, model.aboveMax)
        model.onShare(1f)
        assertEquals(16_723, model.health, "full hearts say nothing about what lies above")
        // The hearts dropping means the part above is gone.
        model.onShare(0.5f)
        assertEquals(6_240, model.health)
        assertEquals(0, model.aboveMax)
    }

    @Test
    fun underAShieldBelowTheMaximumTheHeartsDoNotSpeakForTheWhole() {
        val model = HealthModel()
        model.onShare(1f, shielded = true)
        model.onBar(9_000, 12_480)
        // The hearts fall to the health under the shield; the action bar's 9,000 counts both.
        model.onShare(0.48f, shielded = true)
        assertEquals(9_000, model.health)
        // The number is no longer gold, so the shield is gone and a big change counts again.
        model.onShare(0.30f, shielded = false)
        assertEquals(3_744, model.health)
    }

    @Test
    fun aChangedMaximumIsReportedAndAResetForgets() {
        val model = HealthModel()
        assertEquals(false, model.onBar(1_000, 1_000))
        assertEquals(false, model.onBar(900, 1_000))
        assertEquals(true, model.onBar(900, 1_400))
        model.reset()
        assertEquals(false, model.known)
        assertEquals(false, model.onBar(900, 1_400))
    }
}
