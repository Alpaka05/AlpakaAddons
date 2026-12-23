package net.alpaka.addons.features.minimap

import net.alpaka.addons.features.waypoints.Islands
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.StringReader
import javax.imageio.ImageIO

class NpcLocationsTest {
    @Test
    fun `a list is read by island`() {
        val npcs = NpcLocations.parse(StringReader("""{"Hub": [["Agnes", 11, 76, -1, 7], ["Bo", 1, 2, 3, 0]], "The Park": []}"""))
        assertEquals(setOf("Hub", "The Park"), npcs.keys)
        val agnes = npcs.getValue("Hub")[0]
        assertEquals("Agnes 11 76 -1 7", "${agnes.name} ${agnes.x} ${agnes.y} ${agnes.z} ${agnes.head}")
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

    @Test
    fun `every NPC that ships has a face`() {
        val heads = NpcLocationsTest::class.java.getResourceAsStream("/assets/alpaka/minimap/npc-heads.png")!!.use(ImageIO::read)
        assertEquals(NpcHeads.COLUMNS * NpcHeads.FACE, heads.width)
        assertEquals(NpcHeads.HEIGHT, heads.height)
        val npcs = NpcLocationsTest::class.java.getResourceAsStream("/assets/alpaka/minimap/npcs.json")!!
            .reader().use(NpcLocations::parse).values.flatten()
        for (npc in npcs) {
            val left = npc.head % NpcHeads.COLUMNS * NpcHeads.FACE
            val top = npc.head / NpcHeads.COLUMNS * NpcHeads.FACE
            assertTrue(npc.head >= 0 && top < heads.height, npc.name)
            for (y in 0 until NpcHeads.FACE) for (x in 0 until NpcHeads.FACE) {
                assertEquals(0xFF, heads.getRGB(left + x, top + y) ushr 24, npc.name)
            }
        }
        // Most have a face of their own; the first one stands in for those whose skin is not known.
        assertTrue(npcs.count { it.head == 0 } < npcs.size / 6)
    }

    @Test
    fun `a face's pixels are whole screen pixels and grow with the map`() {
        assertEquals(1, NpcHeads.pixel(0.25f, 1f))
        assertEquals(2, NpcHeads.pixel(0.25f, 2f))
        assertEquals(4, NpcHeads.pixel(12f, 2f))
        for (gui in 1..6) {
            var last = 0
            for (step in 1..48) {
                val pixel = NpcHeads.pixel(step / 4f, gui.toFloat())
                assertTrue(pixel >= last)
                last = pixel
            }
        }
    }
}
