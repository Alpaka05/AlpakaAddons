package net.alpaka.addons.features.waypoints

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class IslandsTest {
    @Test
    fun `the island is the tab list's area`() {
        assertEquals("Crystal Hollows", Islands.fromTabLines(listOf("Players (12)", " Area: Crystal Hollows ", "Server: mini12A")))
        assertEquals("Private Island", Islands.fromTabLines(listOf("Area: Private Island")))
    }

    @Test
    fun `a dungeon run names itself in place of the area`() {
        assertEquals("Catacombs", Islands.fromTabLines(listOf("Party (5)", "Dungeon: Catacombs")))
    }

    @Test
    fun `without the widget there is no island`() {
        assertNull(Islands.fromTabLines(listOf("Players (12)", "Area: ", "Profile: Apple")))
        assertNull(Islands.fromTabLines(emptyList()))
    }

    @Test
    fun `Skytils' island ids are the tab list's names`() {
        assertEquals("Crystal Hollows", Islands.fromSkytils("crystal_hollows"))
        assertEquals("Dwarven Mines", Islands.fromSkytils("mining_3"))
        assertEquals("Private Island", Islands.fromSkytils("dynamic"))
        assertNull(Islands.fromSkytils("somewhere_new"))
        assertNull(Islands.fromSkytils(null))
    }

    @Test
    fun `Galatea and Moonglade Marsh are one island`() {
        assertEquals("Moonglade Marsh", Islands.fromTabLines(listOf("Area: Galatea")))
        assertEquals("Moonglade Marsh", Islands.fromTabLines(listOf("Area: Moonglade Marsh")))
        assertEquals("Moonglade Marsh", Islands.fromSkytils("foraging_2"))
        assertEquals("Moonglade Marsh", Islands.currentName("Galatea"))
        assertEquals("Hub", Islands.currentName("Hub"))
    }

    @Test
    fun `newer islands and Kuudra's old id are known`() {
        assertEquals("Torrhus Canyon", Islands.fromSkytils("foraging_3"))
        assertEquals("Lotus Atoll", Islands.fromSkytils("lotus_atoll"))
        assertEquals("Kuudra", Islands.fromSkytils("kuudra"))
        assertEquals("Kuudra", Islands.fromSkytils("instanced"))
        assertTrue("Critter Safari" in Islands.names)
        assertFalse("Galatea" in Islands.names)
    }

    @Test
    fun `just after a warp the tab list is not trusted yet`() {
        val hollows = listOf("Area: Crystal Hollows")
        Islands.update(true, true, hollows, 0)
        Islands.update(false, true, hollows, Islands.SETTLE_MS)
        assertEquals("Crystal Hollows", Islands.current())
        assertTrue(Islands.isKnown())

        // Warped to the Hub, the tab list still names the Crystal Hollows for a moment.
        Islands.update(true, true, hollows, 10_000)
        assertEquals(Islands.EVERYWHERE, Islands.current())
        assertFalse(Islands.isKnown())
        Islands.update(false, true, hollows, 10_500)
        assertEquals(Islands.EVERYWHERE, Islands.current())
        Islands.update(false, true, listOf("Area: Hub"), 10_000 + Islands.SETTLE_MS)
        assertEquals("Hub", Islands.current())
        assertTrue(Islands.isKnown())
    }

    @Test
    fun `a new lobby of the same island is a new world`() {
        val hollows = listOf("Area: Crystal Hollows")
        Islands.update(true, true, hollows, 0)
        Islands.update(false, true, hollows, Islands.SETTLE_MS)
        val before = Islands.world()
        Islands.update(true, true, hollows, 20_000)
        Islands.update(false, true, hollows, 20_000 + Islands.SETTLE_MS)
        assertEquals("Crystal Hollows", Islands.current())
        assertEquals(before + 1, Islands.world())
        // The tab list read again in the same world changes nothing.
        Islands.update(false, true, hollows, 30_000)
        assertEquals(before + 1, Islands.world())
    }

    @Test
    fun `outside SkyBlock is its own place, and a missing line keeps the island`() {
        Islands.update(true, false, null, 0)
        assertEquals(Islands.OUTSIDE, Islands.current())
        assertTrue(Islands.isKnown())
        Islands.update(true, true, listOf("Area: Hub"), 1_000)
        Islands.update(false, true, listOf("Area: Hub"), 1_000 + Islands.SETTLE_MS)
        Islands.update(false, true, listOf("Players (20)"), 5_000)
        assertEquals("Hub", Islands.current())
    }
}
