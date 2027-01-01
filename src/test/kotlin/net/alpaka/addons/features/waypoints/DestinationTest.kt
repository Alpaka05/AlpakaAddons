package net.alpaka.addons.features.waypoints

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DestinationTest {
    @AfterEach
    fun clear() = Destination.clear()

    private fun banker() = Destination.set("Banker", -29, 73, -38, "Hub")

    @Test
    fun `it is shown on its island only`() {
        banker()
        assertEquals("Banker", Destination.on("Hub")?.name)
        assertNull(Destination.on("The Park"))
        assertTrue(Destination.isAt(-29, 73, -38, "Hub"))
        assertFalse(Destination.isAt(-29, 73, -38, "The Park"))
        assertFalse(Destination.isAt(-29, 74, -38, "Hub"))
    }

    @Test
    fun `it ends at the place, not above or below it`() {
        banker()
        Destination.update("Hub", 0.0, 73.0, 0.0)
        assertNotNull(Destination.waypoint)
        Destination.update("Hub", -28.5, 90.0, -37.5)
        assertNotNull(Destination.waypoint)
        Destination.update("Hub", -26.0, 73.0, -37.5)
        assertNull(Destination.waypoint)
    }

    @Test
    fun `a place on another island waits for the player`() {
        Destination.set("Fetchur", 84, 225, -119, "Dwarven Mines")
        Destination.update("Hub", 84.5, 225.0, -118.5)
        Destination.update(Islands.EVERYWHERE, 84.5, 225.0, -118.5)
        assertNotNull(Destination.waypoint)
        Destination.update("Dwarven Mines", 0.0, 200.0, 0.0)
        assertNotNull(Destination.waypoint)
        Destination.update("Dwarven Mines", 84.0, 225.0, -117.0)
        assertNull(Destination.waypoint)
    }

    @Test
    fun `leaving the island ends it, a new lobby does not`() {
        banker()
        Destination.update("Hub", 0.0, 73.0, 0.0)
        Destination.update(Islands.OUTSIDE, 0.0, 73.0, 0.0)
        Destination.update(Islands.EVERYWHERE, 0.0, 73.0, 0.0)
        Destination.update("Hub", 5.0, 73.0, 0.0)
        assertNotNull(Destination.waypoint)
        Destination.update("The Park", 0.0, 73.0, 0.0)
        assertNull(Destination.waypoint)
    }
}
