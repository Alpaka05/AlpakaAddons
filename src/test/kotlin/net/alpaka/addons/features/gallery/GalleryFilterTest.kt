package net.alpaka.addons.features.gallery

import net.alpaka.addons.features.gallery.GalleryFilter.Period
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** The gallery's filters: by kind, island and date, with days counted on the player's own clock. */
class GalleryFilterTest {

    private val zone = ZoneId.of("Europe/Berlin")

    /** Wednesday, 16 December 2026, ten past nine in the evening, in Berlin. */
    private val now = at(2026, 12, 16, 21, 10)

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun entry(base: String, kind: MomentKind?, timeMs: Long, island: String = "") =
        GalleryEntry(base, kind, base, timeMs = timeMs, island = island)

    private fun matches(filter: GalleryFilter, entry: GalleryEntry) = filter.matches(entry, now, zone)

    @Test
    fun everythingByDefault() {
        val entries = listOf(
            entry("a", MomentKind.DROP, at(2020, 1, 1)),
            entry("b", null, at(2026, 12, 16)),
            entry("c", MomentKind.LEVEL_UP, at(2026, 6, 1), "Hub"),
        )
        assertEquals(entries, GalleryFilter().apply(entries, now, zone))
    }

    @Test
    fun byKind() {
        val drops = GalleryFilter(kind = MomentKind.DROP)
        assertTrue(matches(drops, entry("a", MomentKind.DROP, now)))
        assertFalse(matches(drops, entry("b", MomentKind.PERSONAL_BEST, now)))
        // A picture without its JSON has no kind and only shows under all of them.
        assertFalse(matches(drops, entry("c", null, now)))
    }

    @Test
    fun byIsland() {
        val hub = GalleryFilter(island = "Hub")
        assertTrue(matches(hub, entry("a", MomentKind.DROP, now, "Hub")))
        assertFalse(matches(hub, entry("b", MomentKind.DROP, now, "Crimson Isle")))
        val unknown = GalleryFilter(island = GalleryFilter.UNKNOWN_ISLAND)
        assertTrue(matches(unknown, entry("c", MomentKind.DROP, now, "")))
        assertFalse(matches(unknown, entry("d", MomentKind.DROP, now, "Hub")))
    }

    @Test
    fun todayStartsAtTheLocalMidnight() {
        val today = GalleryFilter(period = Period.TODAY)
        assertTrue(matches(today, entry("a", MomentKind.DROP, at(2026, 12, 16, 0, 0))))
        assertTrue(matches(today, entry("b", MomentKind.DROP, at(2026, 12, 16, 21, 9))))
        assertFalse(matches(today, entry("c", MomentKind.DROP, at(2026, 12, 15, 23, 59))))
    }

    @Test
    fun lastSevenDaysAreTodayAndTheSixBefore() {
        val week = GalleryFilter(period = Period.WEEK)
        assertTrue(matches(week, entry("a", MomentKind.DROP, at(2026, 12, 10, 0, 1))))
        assertFalse(matches(week, entry("b", MomentKind.DROP, at(2026, 12, 9, 23, 59))))
        // A picture from a clock set ahead is no picture of the last days.
        assertFalse(matches(week, entry("c", MomentKind.DROP, at(2026, 12, 17, 8, 0))))
    }

    @Test
    fun lastThirtyDays() {
        val month = GalleryFilter(period = Period.MONTH)
        assertTrue(matches(month, entry("a", MomentKind.DROP, at(2026, 11, 17))))
        assertFalse(matches(month, entry("b", MomentKind.DROP, at(2026, 11, 16))))
    }

    @Test
    fun thisYear() {
        val year = GalleryFilter(period = Period.YEAR)
        assertTrue(matches(year, entry("a", MomentKind.DROP, at(2026, 1, 1, 0, 0))))
        assertFalse(matches(year, entry("b", MomentKind.DROP, at(2025, 12, 31, 23, 59))))
    }

    @Test
    fun filtersTogether() {
        val filter = GalleryFilter(MomentKind.LEVEL_UP, "Dungeon Hub", Period.WEEK)
        assertTrue(matches(filter, entry("a", MomentKind.LEVEL_UP, at(2026, 12, 14), "Dungeon Hub")))
        assertFalse(matches(filter, entry("b", MomentKind.DROP, at(2026, 12, 14), "Dungeon Hub")))
        assertFalse(matches(filter, entry("c", MomentKind.LEVEL_UP, at(2026, 12, 14), "Hub")))
        assertFalse(matches(filter, entry("d", MomentKind.LEVEL_UP, at(2026, 11, 14), "Dungeon Hub")))
    }

    @Test
    fun islandListIsSortedWithUnknownLast() {
        val entries = listOf(
            entry("a", MomentKind.DROP, now, "The End"),
            entry("b", MomentKind.DROP, now, ""),
            entry("c", MomentKind.DROP, now, "crimson Isle"),
            entry("d", MomentKind.DROP, now, "The End"),
            entry("e", MomentKind.DROP, now, "Catacombs"),
        )
        assertEquals(listOf("Catacombs", "crimson Isle", "The End", GalleryFilter.UNKNOWN_ISLAND), GalleryFilter.islands(entries))
        assertEquals(emptyList<String>(), GalleryFilter.islands(emptyList()))
    }
}
