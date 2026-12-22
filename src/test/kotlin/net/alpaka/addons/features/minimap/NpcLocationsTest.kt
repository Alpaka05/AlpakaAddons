package net.alpaka.addons.features.minimap

import net.alpaka.addons.features.waypoints.Islands
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.StringReader

class NpcLocationsTest {
    @Test
    fun `a list is read by island`() {
        val npcs = NpcLocations.parse(StringReader("""{"Hub": [["Agnes", 11, 76, -1], ["Bo", 1, 2, 3]], "The Park": []}"""))
        assertEquals(setOf("Hub", "The Park"), npcs.keys)
        val agnes = npcs.getValue("Hub")[0]
        assertEquals("Agnes 11 76 -1", "${agnes.name} ${agnes.x} ${agnes.y} ${agnes.z}")
    }

    @Test
    fun `the list that ships fits the mod's islands`() {
        val npcs = NpcLocationsTest::class.java.getResourceAsStream("/assets/alpaka/minimap/npcs.json")!!
            .reader().use(NpcLocations::parse)
        assertTrue(npcs.getValue("Hub").size > 50)
        for ((island, list) in npcs) {
            assertTrue(island in Islands.names, island)
            assertTrue(list.isNotEmpty(), island)
            for (npc in list) {
                assertTrue(npc.name.isNotBlank() && '§' !in npc.name, "$island ${npc.name}")
                assertTrue(npc.y in -64..320, "$island ${npc.name}")
            }
        }
    }
}
