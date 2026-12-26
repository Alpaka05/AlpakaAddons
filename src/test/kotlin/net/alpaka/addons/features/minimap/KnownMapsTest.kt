package net.alpaka.addons.features.minimap

import net.alpaka.addons.features.waypoints.Islands
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class KnownMapsTest {
    @TempDir
    lateinit var folder: Path

    /** The islands whose maps ship with the mod (tools/BuildIslandMaps.py). */
    private val shipped = listOf("Hub", "The Park", "Moonglade Marsh", "Spider's Den", "The End", "Crimson Isle",
        "Dwarven Mines", "Backwater Bayou", "Jerry's Workshop", "Dungeon Hub")

    private val here = ScanQueue.key(3, -4)

    private fun packed(color: Int): ByteArray =
        PackedChunk.pack(VoxelChunk(60, ByteArray(256) { color.toByte() }))

    @Test
    fun `the maps that ship are whole and fit into the map's memory`() {
        for (island in shipped) {
            assertTrue(island in Islands.names, island)
            assertTrue(KnownMaps.canKnow(island), island)
            val map = KnownMaps.load(island, folder)
            assertFalse(map.isEmpty(), island)
            val x = map.keys().map(ScanQueue::keyX)
            val z = map.keys().map(ScanQueue::keyZ)
            assertTrue(x.max() - x.min() < TileRing.CHUNKS, "$island is ${x.max() - x.min() + 1} chunks wide")
            assertTrue(z.max() - z.min() < TileRing.CHUNKS, "$island is ${z.max() - z.min() + 1} chunks long")
        }
    }

    @Test
    fun `the NPCs stand on the ground of the maps that ship`() {
        val npcs = KnownMapsTest::class.java.getResourceAsStream("/assets/alpaka/minimap/npcs.json")!!
            .reader().use(NpcLocations::parse)
        for (island in shipped) {
            val map = KnownMaps.load(island, folder)
            val standing = npcs.getValue(island).count { npc ->
                val chunk = map.get(ScanQueue.key(npc.x shr 4, npc.z shr 4))?.let(PackedChunk::unpack) ?: return@count false
                (npc.y - 2..npc.y).any { chunk.get(npc.x and 15, it, npc.z and 15) != Voxel.AIR }
            }
            assertTrue(standing >= 0.75 * npcs.getValue(island).size, "$island: $standing of ${npcs.getValue(island).size}")
        }
    }

    @Test
    fun `an island without a map is remembered`() {
        val first = KnownMaps.load("The Rift", folder)
        assertTrue(first.isEmpty())
        first.save(folder)
        assertFalse(Files.exists(folder.resolve("the_rift.map")), "nothing seen, nothing written")
        first.saw(here, packed(1))
        first.saw(ScanQueue.key(4, -4), PackedChunk.EMPTY)
        first.save(folder)
        val second = KnownMaps.load("The Rift", folder)
        assertEquals(setOf(here, ScanQueue.key(4, -4)), second.keys())
        assertArrayEquals(packed(1), second.get(here))
        second.saw(here, packed(2))
        second.save(folder)
        assertArrayEquals(packed(2), KnownMaps.load("The Rift", folder).get(here))
        assertEquals(listOf("the_rift.map"), folder.toFile().list()!!.toList())
    }

    @Test
    fun `what was seen goes over the map that ships, and only that is written`() {
        val hub = KnownMaps.load("Hub", folder)
        val before = hub.keys().size
        val spot = ScanQueue.key(0, 0)
        hub.saw(spot, hub.get(spot)!!.clone())
        hub.save(folder)
        assertFalse(Files.exists(folder.resolve("hub.map")), "nothing new, nothing written")
        hub.saw(spot, packed(5))
        hub.saw(ScanQueue.key(900, 900), PackedChunk.EMPTY)
        hub.save(folder)
        assertEquals(1, Files.newInputStream(folder.resolve("hub.map")).use(IslandMapFile::read).chunks.size)
        val again = KnownMaps.load("Hub", folder)
        assertEquals(before, again.keys().size)
        assertArrayEquals(packed(5), again.get(spot))
    }

    @Test
    fun `what was seen before a newer map shipped is dropped`() {
        val old = IslandMapFile.Content(1234, mapOf(ScanQueue.key(0, 0) to packed(5)))
        Files.newOutputStream(folder.resolve("hub.map")).use { IslandMapFile.write(it, old) }
        assertFalse(packed(5).contentEquals(KnownMaps.load("Hub", folder).get(ScanQueue.key(0, 0))))
    }

    @Test
    fun `a broken file starts a new map`() {
        Files.write(folder.resolve("the_rift.map"), byteArrayOf(1, 2, 3))
        assertTrue(KnownMaps.load("The Rift", folder).isEmpty())
    }

    @Test
    fun `islands that change or belong to somebody are not remembered`() {
        for (island in listOf("Private Island", "Garden", "Crystal Hollows", "Mineshaft", "Catacombs", "Kuudra",
            Islands.EVERYWHERE, Islands.OUTSIDE, "Nowhere")) assertFalse(KnownMaps.canKnow(island), island)
        assertTrue(KnownMaps.canKnow("The Rift"))
    }

    @Test
    fun `files are named after the island`() {
        assertEquals("spiders_den.map", KnownMaps.fileName("Spider's Den"))
        assertEquals("the_farming_islands.map", KnownMaps.fileName("The Farming Islands"))
        assertEquals(Islands.names.size, Islands.names.map(KnownMaps::fileName).toSet().size)
    }
}
