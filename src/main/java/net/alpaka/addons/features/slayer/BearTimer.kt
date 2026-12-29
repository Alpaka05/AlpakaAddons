package net.alpaka.addons.features.slayer

/**
 * Counts down Smoldering Polarization while the tab list does not name it; see [SmolderingPolarization].
 *
 * Holds only the time and the rules for it, so they can be tested without the game.
 */
internal class BearTimer(savedMs: Long? = null) {

    /** Milliseconds left, 0 when the effect is not active or nothing is known about it. */
    var remainingMs: Long = maxOf(0L, savedMs ?: 0L)
        private set

    /** Whether anything ever told how long the effect lasts; until then 0 left does not mean it is off. */
    var known: Boolean = savedMs != null
        private set

    /** Until when the tab list may still show the time from before the last bear. */
    private var tabBehindUntilMs = 0L

    /** Time the effect ran down for. */
    fun advance(elapsedMs: Long) {
        remainingMs = maxOf(0L, remainingMs - elapsedMs)
    }

    /** A bear adds its hour to whatever is left. */
    fun ate(nowMs: Long) {
        remainingMs += BEAR_MS
        known = true
        tabBehindUntilMs = nowMs + TAB_LAG_MS
    }

    fun clear() {
        remainingMs = 0L
        known = true
    }

    /**
     * Moves the timer into the range the tab list's time stands for: "42m" is anything from 42 up to
     * 43 minutes, "3h" anything from 3 up to 4 hours. Inside that range the timer knows better.
     */
    fun follow(tabTime: String, nowMs: Long) {
        val units = UNIT.findAll(tabTime).toList()
        if (units.isEmpty()) return
        val least = units.sumOf { (it.groupValues[1].toLongOrNull() ?: return) * unitMs(it.groupValues[2]) }
        val most = least + unitMs(units.last().groupValues[2])
        known = true
        if (remainingMs < least) {
            remainingMs = least
        } else if (remainingMs > most && nowMs >= tabBehindUntilMs) {
            remainingMs = most
        }
    }

    /**
     * The time left as Hypixel's tab list rounds it, so the line does not change its look when the
     * effect drops out of the list; null when inactive.
     */
    fun text(): String? {
        val seconds = remainingMs / 1000
        val minutes = seconds / 60
        val hours = minutes / 60
        return when {
            seconds <= 0 -> null
            minutes < 1 -> "${seconds}s"
            minutes < 6 -> "${minutes}m ${seconds % 60}s"
            hours < 1 -> "${minutes}m"
            hours < 2 -> "${hours}h ${minutes % 60}m"
            hours < 48 -> "${hours}h"
            else -> "${hours / 24}d"
        }
    }

    companion object {
        const val BEAR_MS = 60 * 60_000L

        /** How long the tab list gets to catch up with a bear just eaten. */
        private const val TAB_LAG_MS = 10_000L

        private val UNIT = Regex("(\\d+)([dhms])")
        private val TAB_LINE = Regex("Smoldering Polarization I+:?\\s+(?<time>(?:\\d+[dhms]\\s*)+)")

        private val EFFECT_COUNT = Regex("^Active Effects: \\(?(\\d+)\\)?")
        private val ANY_EFFECT = Regex("^[\\w\\-' ]+ [IVXLC]+:? (?:\\d+[dhms]\\s*)+$")

        /**
         * Whether the tab list names every active effect, so that one it does not name is off: it
         * says there are none, or the widget lists as many as it counts. Lines are cleaned ones.
         */
        fun namesEveryEffect(lines: List<String>): Boolean {
            if (lines.any { it.startsWith("No effects active") }) return true
            val count = lines.firstNotNullOfOrNull { EFFECT_COUNT.find(it) }?.groupValues?.get(1)?.toIntOrNull() ?: return false
            return lines.count { ANY_EFFECT.matches(it) } >= count
        }

        /** The time in a tab list line that names the effect, color codes stripped, or null for any other line. */
        fun tabTime(line: String): String? = TAB_LINE.find(line)?.groups?.get("time")?.value?.trim()

        fun isBearEaten(chatLine: String): Boolean = chatLine.startsWith("You ate a Re-heated Gummy Polar Bear!")

        fun isEffectsCleared(chatLine: String): Boolean = chatLine.startsWith("You cleared all of your active effects!")

        private fun unitMs(unit: String): Long = when (unit) {
            "d" -> 86_400_000L
            "h" -> 3_600_000L
            "m" -> 60_000L
            else -> 1_000L
        }
    }
}
