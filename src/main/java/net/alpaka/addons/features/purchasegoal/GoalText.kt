package net.alpaka.addons.features.purchasegoal

import java.util.Locale
import kotlin.math.abs

/** The short words the HUD and the menu use for times and changes. */
internal object GoalText {
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR

    /** A span of play: "45m", "3h 20m", "2d 5h". Under a minute is "1m": an ETA of "0m" reads as reached. */
    fun duration(ms: Long): String {
        val minutes = maxOf(1L, (ms + MINUTE / 2) / MINUTE)
        if (minutes < 60) return "${minutes}m"
        val hours = minutes / 60
        if (hours < 48) return if (minutes % 60 == 0L) "${hours}h" else "${hours}h ${minutes % 60}m"
        val days = hours / 24
        return if (days >= 1000) "999d+" else if (hours % 24 == 0L) "${days}d" else "${days}d ${hours % 24}h"
    }

    /** How long ago something was seen: "just now", "5m ago", "2h ago", "3d ago". */
    fun ago(ms: Long): String = when {
        ms < MINUTE -> "just now"
        ms < HOUR -> "${ms / MINUTE}m ago"
        ms < DAY -> "${ms / HOUR}h ago"
        else -> "${ms / DAY}d ago"
    }

    /** A price change as a share: "4.2%", "12%"; one decimal below ten percent. */
    fun percent(share: Double): String {
        val p = abs(share) * 100.0
        return if (p < 9.95) String.format(Locale.ROOT, "%.1f%%", p) else String.format(Locale.ROOT, "%.0f%%", p)
    }

    /** Below this a price counts as unchanged: the Bazaar moves by a coin or two all the time. */
    const val STEADY = 0.0005
}
