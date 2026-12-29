package net.alpaka.addons.features.dungeonmap

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class LeapMapTest {
    // Drawn at 100, 50 with 256 pixels: two screen pixels per map pixel.
    private val map = DungeonMapRenderer.LeapMap(100, 50, 2f, listOf(
        DungeonMapRenderer.LeapSpot(20f, 20f, "Archer", false, null),
        DungeonMapRenderer.LeapSpot(32f, 20f, "Healer", false, null),
        DungeonMapRenderer.LeapSpot(80f, 80f, "Me", true, null),
        DungeonMapRenderer.LeapSpot(60f, 60f, null, false, null),
    ))

    @Test
    fun `the closest teammate to the point is meant`() {
        assertEquals("Archer", map.nameAt(140.0, 90.0))
        assertEquals("Archer", map.nameAt(150.0, 90.0))
        assertEquals("Healer", map.nameAt(154.0, 90.0))
    }

    @Test
    fun `out of reach, the player and unnamed markers mean nobody`() {
        assertNull(map.nameAt(140.0, 110.0))
        assertNull(map.nameAt(260.0, 210.0))
        assertNull(map.nameAt(220.0, 170.0))
    }
}
