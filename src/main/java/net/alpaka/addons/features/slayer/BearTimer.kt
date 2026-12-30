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

    /** What the tab list said last, to tell a new time from one it has not refreshed yet. */
    private var lastTabTime: String? = null

    /** Whether the last seconds are running, which chat counts down one by one. */
    val ending: Boolean get() = remainingMs in 1..LAST_SECONDS_MS

    /** The last of [WARN_AT_MS] chat was told about, so that a corrected time does not warn twice. */
    private var warnedAtMs = Long.MAX_VALUE

    /** Whether the effect was active when [notice] last looked. */
    private var wasActive = remainingMs > 0L
    private var remindersLeft = 0
    private var lastNoticeMs = 0L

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

    /** The player took the effects off, so there is nothing to tell them. */
    fun clear() {
        remainingMs = 0L
        known = true
        wasActive = false
    }

    /**
     * What chat has to say now, or null. A single line is easily missed between the slayer messages,
     * so the end is counted down, the last seconds one by one, and [remind]ed of a few times after.
     */
    fun notice(nowMs: Long, remind: Boolean): String? {
        if (remainingMs > 0L) {
            wasActive = true
            if (remainingMs > WARN_AT_MS.first() + MINUTE_MS) warnedAtMs = Long.MAX_VALUE
            val due = WARN_AT_MS.lastOrNull { remainingMs <= it } ?: return null
            if (due >= warnedAtMs) return null
            warnedAtMs = due
            return "§eYour Polar Bear runs out in ${inWords()}."
        }
        if (wasActive) {
            wasActive = false
            warnedAtMs = Long.MAX_VALUE
            remindersLeft = REMINDERS
            lastNoticeMs = nowMs
            return "§cYour Polar Bear ran out!"
        }
        if (!remind || remindersLeft == 0 || nowMs - lastNoticeMs < MINUTE_MS) return null
        remindersLeft--
        lastNoticeMs = nowMs
        return "§cYour Polar Bear is inactive."
    }

    /** The time left for a sentence: whole minutes, or seconds in the last one. */
    private fun inWords(): String {
        val seconds = (remainingMs + 999) / 1000
        val minutes = (seconds + 30) / 60
        return when {
            seconds < 55 -> if (seconds == 1L) "1 second" else "$seconds seconds"
            else -> if (minutes == 1L) "1 minute" else "$minutes minutes"
        }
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
        // Hypixel refreshes the list every few seconds. Until then a time in seconds is an old one, and
        // going back to it would hold the countdown up, as would a small correction at the very end.
        val old = tabTime == lastTabTime && units.last().groupValues[2] == "s"
        lastTabTime = tabTime
        if (remainingMs < least) {
            val slight = remainingMs <= LAST_SECONDS_MS && least - remainingMs <= TAB_BEHIND_MS
            if (!old && !slight) remainingMs = least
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
        private const val MINUTE_MS = 60_000L
        const val BEAR_MS = 60 * MINUTE_MS

        private const val LAST_SECONDS_MS = 10_000L

        /** How far the tab list may be behind in the last seconds without moving the timer back. */
        private const val TAB_BEHIND_MS = 2_000L

        /** How long before the end chat says so, longest first. */
        private val WARN_AT_MS = listOf(5 * MINUTE_MS, MINUTE_MS) + (LAST_SECONDS_MS downTo 1_000L step 1_000L)

        /** How often chat says once more, a minute apart, that the effect is over. */
        private const val REMINDERS = 3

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
