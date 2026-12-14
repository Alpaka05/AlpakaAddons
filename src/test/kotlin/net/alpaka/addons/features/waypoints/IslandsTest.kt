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
}
