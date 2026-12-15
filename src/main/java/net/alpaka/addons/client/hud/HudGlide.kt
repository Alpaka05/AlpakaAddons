package net.alpaka.addons.client.hud

/**
 * HUDs sliding to a new place when the HUD layout changes, instead of jumping there.
 *
 * A glide is an offset from where a HUD now belongs back to where it was drawn before the change,
 * shrinking to nothing over [DURATION_MS]. [HudElement.visiblePlacement] and its siblings add it,
 * so every HUD glides without knowing about it: the game draws them there, the editor previews
 * them there, and the chat's clicks follow it. The settings themselves hold the new place from the
 * first frame on, so nothing in between is ever saved.
 *
 * Offsets are whole pixels, which keeps items on whole pixels while they move.
 */
object HudGlide {

    const val DURATION_MS = 320L

    private class Motion(val dx: Int, val dy: Int)

    private val motions = HashMap<String, Motion>()
    private var startMs = 0L

    /** Whether anything is gliding; the per-frame lookups stop here while nothing is. */
    @JvmStatic
    var active = false
        private set

    /** Where each HUD's anchor is drawn now, glide included: the start of the next glide. */
    @JvmStatic
    fun snapshot(screenWidth: Int, screenHeight: Int): Map<String, IntArray> {
        val drawn = HashMap<String, IntArray>()
        for (element in HudRegistry.ELEMENTS) {
            val placement = element.visiblePlacement(screenWidth, screenHeight)
            drawn[element.id] = intArrayOf(placement.anchorX, placement.anchorY)
        }
        return drawn
    }

    /**
     * Starts a glide for every HUD from where [before] has it to where its settings put it now.
     * [skip] are HUDs that only now appear; they show up at their place rather than slide in.
     */
    @JvmStatic
    fun start(before: Map<String, IntArray>, screenWidth: Int, screenHeight: Int, skip: Set<String>) {
        settle()
        for (element in HudRegistry.ELEMENTS) {
            if (element.id in skip) continue
            val from = before[element.id] ?: continue
            val placement = element.visiblePlacement(screenWidth, screenHeight)
            val dx = from[0] - placement.anchorX
            val dy = from[1] - placement.anchorY
            if (dx != 0 || dy != 0) motions[element.id] = Motion(dx, dy)
        }
        startMs = System.currentTimeMillis()
        active = motions.isNotEmpty()
    }

    /** Ends every glide at once, every HUD at its place. */
    @JvmStatic
    fun settle() {
        motions.clear()
        active = false
    }

    @JvmStatic
    fun offsetX(element: HudElement): Int = offset(element, true)

    @JvmStatic
    fun offsetY(element: HudElement): Int = offset(element, false)

    private fun offset(element: HudElement, horizontal: Boolean): Int {
        if (!active) return 0
        val motion = motions[element.id] ?: return 0
        val elapsed = System.currentTimeMillis() - startMs
        if (elapsed >= DURATION_MS) {
            settle()
            return 0
        }
        return remaining(if (horizontal) motion.dx else motion.dy, elapsed, DURATION_MS)
    }

    /**
     * How much of [distance] is left [elapsed] into a glide of [duration]: all of it at the start,
     * none at the end, easing out (fast first, gently into place), rounded to a whole pixel.
     */
    @JvmStatic
    fun remaining(distance: Int, elapsed: Long, duration: Long): Int {
        if (elapsed <= 0) return distance
        if (elapsed >= duration) return 0
        val t = elapsed.toDouble() / duration
        val left = (1.0 - t) * (1.0 - t) * (1.0 - t)
        // Rounded the same way in both directions, so a HUD gliding left moves as one gliding right.
        val pixels = Math.round(Math.abs(distance) * left).toInt()
        return if (distance < 0) -pixels else pixels
    }
}
