package net.alpaka.addons.features.rpghud

import kotlin.math.abs
import kotlin.math.exp

/**
 * How one bar's fill follows its value. The number in the bar is never animated - it shows the real
 * value at once - so only the fill moves: a loss drops fast, a gain flows in softly, which turns
 * Hypixel's once-a-second regeneration steps into a steady climb without guessing any value.
 *
 * A loss leaves a pale trail at the old fill that waits a moment and then catches up, showing how
 * big the hit or the cast was. A trail that is running is never restarted by the next hit and ends
 * after [MAX_TRAIL_MS] at the latest; restarting it kept the bar pale through a whole boss fight.
 *
 * Time comes in as a parameter, so the motion can be tested without a clock.
 */
class BarMotion {

    /** The fill as drawn, 0 to 1. */
    var fill = 0f
        private set

    /** Where the loss trail ends, 0 to 1, or 0 while there is none. */
    var trail = 0f
        private set

    private var started = false
    private var lastMs = 0L
    private var trailing = false
    private var trailSinceMs = 0L

    /** Puts the fill at [target] without any motion: the first value, and a change that is no gain or loss. */
    fun snap(target: Float, nowMs: Long) {
        fill = target.coerceIn(0f, 1f)
        trail = 0f
        trailing = false
        started = true
        lastMs = nowMs
    }

    /** One frame toward [target]. With [motion] off the fill simply is the target. */
    fun update(target: Float, nowMs: Long, motion: Boolean) {
        val goal = target.coerceIn(0f, 1f)
        if (!started || !motion) {
            snap(goal, nowMs)
            return
        }
        // A long gap (a loading screen, a paused game) is not animated across.
        val dt = (nowMs - lastMs).coerceIn(0L, MAX_STEP_MS) / 1000f
        lastMs = nowMs

        if (goal < fill - EPSILON) {
            if (!trailing) {
                trailing = true
                trail = fill
                trailSinceMs = nowMs
            }
            fill = approach(fill, goal, dt, LOSS_TAU)
        } else if (goal > fill + EPSILON) {
            fill = approach(fill, goal, dt, GAIN_TAU)
        } else {
            fill = goal
        }

        if (trailing) {
            val age = nowMs - trailSinceMs
            if (age > HOLD_MS) trail = approach(trail, fill, dt, TRAIL_TAU)
            if (trail <= fill + EPSILON || age > MAX_TRAIL_MS) {
                trailing = false
                trail = 0f
            }
        }
    }

    private fun approach(current: Float, goal: Float, dt: Float, tau: Float): Float {
        val next = current + (goal - current) * (1f - exp(-dt / tau))
        return if (abs(goal - next) < EPSILON) goal else next
    }

    companion object {
        /** Seconds for a loss to close about two thirds of its gap: fast, a hit must read at once. */
        const val LOSS_TAU = 0.06f
        /** The same for a gain: slow enough that one regeneration step a second reads as flow. */
        const val GAIN_TAU = 0.30f
        const val TRAIL_TAU = 0.14f
        /** How long the trail stands still before it follows. */
        const val HOLD_MS = 350L
        const val MAX_TRAIL_MS = 1000L
        private const val MAX_STEP_MS = 250L
        /** Less than a third of a screen pixel on the widest bar; below it a fill counts as arrived. */
        private const val EPSILON = 0.0005f
    }
}
