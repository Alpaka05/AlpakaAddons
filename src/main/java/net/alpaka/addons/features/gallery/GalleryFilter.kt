package net.alpaka.addons.features.gallery

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Which pictures the gallery shows: one kind of moment or all, one island or all, and how far
 * back. Days are the player's own, in [zone]: "Today" starts at their midnight.
 */
data class GalleryFilter(
    val kind: MomentKind? = null,
    val island: String? = null,
    val period: Period = Period.ALL,
) {
    enum class Period(val label: String) {
        ALL("All Time"),
        TODAY("Today"),
        WEEK("Last 7 Days"),
        MONTH("Last 30 Days"),
        YEAR("This Year"),
    }

    fun matches(entry: GalleryEntry, nowMs: Long, zone: ZoneId): Boolean {
        if (kind != null && entry.kind != kind) return false
        if (island != null && islandOf(entry) != island) return false
        if (period == Period.ALL) return true
        val day = LocalDate.ofInstant(Instant.ofEpochMilli(entry.timeMs), zone)
        val today = LocalDate.ofInstant(Instant.ofEpochMilli(nowMs), zone)
        return when (period) {
            Period.ALL -> true
            Period.TODAY -> day == today
            // Counted in days, so "Last 7 Days" is today and the six before it.
            Period.WEEK -> !day.isAfter(today) && day.isAfter(today.minusDays(7))
            Period.MONTH -> !day.isAfter(today) && day.isAfter(today.minusDays(30))
            Period.YEAR -> day.year == today.year
        }
    }

    fun apply(entries: List<GalleryEntry>, nowMs: Long, zone: ZoneId): List<GalleryEntry> =
        entries.filter { matches(it, nowMs, zone) }

    companion object {
        /** What the island filter calls a picture taken where no island was known. */
        const val UNKNOWN_ISLAND = "Unknown"

        fun islandOf(entry: GalleryEntry): String = entry.island.ifBlank { UNKNOWN_ISLAND }

        /** The islands the pictures were taken on, for the island filter's list, by name. */
        fun islands(entries: List<GalleryEntry>): List<String> =
            entries.map(::islandOf).distinct().sortedWith(compareBy({ it == UNKNOWN_ISLAND }, { it.lowercase() }))
    }
}
