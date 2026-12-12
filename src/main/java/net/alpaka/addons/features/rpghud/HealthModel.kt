package net.alpaka.addons.features.rpghud

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The player's SkyBlock health between two action bars.
 *
 * Hypixel sends the number about once a second, too slow for a big hit to show when it lands. The
 * vanilla health - what the hearts would draw - arrives at once, but only as a share of the maximum
 * and on its own packet, a tick before or after the action bar that reports the same hit.
 *
 * So the action bar's number is the authority, and vanilla only gets a say in one case: when its
 * share changes and share times maximum lies more than [BIG_CHANGE] of the maximum away from the
 * number shown. Both sources give the whole value, never a difference, so a hit both of them report
 * is not counted twice whichever arrives first; and the threshold keeps the two from taking turns
 * over a few points of rounding, which showed as a flickering number while regenerating.
 */
class HealthModel {

    /**
     * The health the bar's fill shows, absorption included, or -1 before the first action bar: the
     * action bar's number, or vanilla's estimate after a big change.
     */
    var health = -1
        private set

    /** The last number the action bar itself gave. The text in the bar shows only this, never an estimate. */
    var barHealth = -1
        private set
    var max = -1
        private set

    /** Vanilla's share at the last look, to tell a change from a value that merely disagrees. */
    private var lastShare = Float.NaN

    val known: Boolean get() = max > 0

    /** What lies above the maximum: Hypixel's way of showing absorption. Not the whole shield. */
    val aboveMax: Int get() = if (known) (health - max).coerceAtLeast(0) else 0

    /**
     * A new action bar. True when the maximum changed (a gear swap), which is no gain or loss and
     * must not leave a trail.
     */
    fun onBar(health: Int, max: Int): Boolean {
        val maxChanged = this.max > 0 && this.max != max
        this.health = health
        this.barHealth = health
        this.max = max
        return maxChanged
    }

    /**
     * Vanilla health over vanilla maximum, once a tick. [shielded] is the action bar saying that
     * absorption is up: the hearts then hold only the health under the shield, so below the
     * maximum their share says nothing about the whole and is not taken for it.
     */
    fun onShare(share: Float, shielded: Boolean = false) {
        val changed = !lastShare.isNaN() && abs(share - lastShare) > SHARE_NOISE
        lastShare = share
        if (!changed || !known) return
        if (shielded && health <= max) return
        // With health above the maximum the hearts are full and say nothing about the part above.
        if (health > max && share >= 1f - SHARE_NOISE) return
        val estimate = (share * max).roundToInt().coerceIn(0, max)
        if (abs(estimate - health) > BIG_CHANGE * max) health = estimate
    }

    fun reset() {
        health = -1
        barHealth = -1
        max = -1
        lastShare = Float.NaN
    }

    private companion object {
        /** Float noise in the share; anything smaller is not a change. */
        const val SHARE_NOISE = 0.001f
        /** The part of the maximum vanilla has to disagree by before it overrides the action bar. */
        const val BIG_CHANGE = 0.03f
    }
}
