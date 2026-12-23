package net.alpaka.addons.features.minimap

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPOutputStream
import kotlin.random.Random

class IslandMapFileTest {
    private val water = Voxel.FLUID or Column.WATER_COLOR
    private val chest = Voxel.TREASURE or 13
    private val gemstone = Voxel.TREASURE or 20

    private fun chunk(minY: Int, height: Int, voxel: (Int, Int, Int) -> Int): VoxelChunk {
        val data = ByteArray(height * 256)
        for (y in 0 until height) for (z in 0 until 16) for (x in 0 until 16) data[y * 256 + z * 16 + x] = voxel(x, y, z).toByte()
        return VoxelChunk(minY, data)
    }

    /** Hills with ore and gemstones in them, caves, ponds, snow and chests. */
    private fun land(seed: Int, minY: Int = -20): VoxelChunk {
        val random = Random(seed)
        val heights = IntArray(256) { 20 + random.nextInt(6) + (it and 15) / 3 }
        return chunk(minY, 48) { x, y, z ->
            val top = heights[z * 16 + x]
            when {
                y < 3 -> Voxel.AIR
                y in 9..12 && x in 3..11 && z in 2..13 -> if (y == 9 && random.nextInt(9) == 0) chest else Voxel.AIR
                y < top -> when (random.nextInt(12)) { 0 -> 30; 1 -> gemstone; else -> 11 }
                y == top -> if (x > 12) water else 1
                y == top + 1 && x < 4 -> Voxel.COVER or 8
                else -> Voxel.AIR
            }
        }
    }

    private fun VoxelChunk.assertShowsLike(other: VoxelChunk) {
        for (cut in listOf(Column.SURFACE, -8, -9, 2)) {
            val around = Array<VoxelChunk?>(9) { if (it == 1) null else land(100 + it) }
            val mesher = VoxelMesher()
            val expected = mesher.mesh(around.clone().also { it[4] = other }, cut)
            assertTrue(expected.isNotEmpty())
            assertArrayEquals(expected, mesher.mesh(around.clone().also { it[4] = this }, cut), "cut at $cut")
        }
    }

    @Test
    fun `a packed chunk looks the same from every height`() {
        for (seed in 0 until 5) {
            val chunk = land(seed)
            PackedChunk.unpack(PackedChunk.pack(chunk)).assertShowsLike(chunk)
        }
    }

    @Test
    fun `what is buried in rock is not in the file`() {
        val chunk = chunk(0, 8) { x, y, z -> if (x == 5 && y == 4 && z == 5) 30 else if (x == 9 && y == 4 && z == 9) gemstone else 10 }
        val back = PackedChunk.unpack(PackedChunk.pack(chunk))
        assertEquals(Column.STONE_COLOR, back.get(5, 4, 5))
        assertEquals(Column.STONE_COLOR, back.get(9, 4, 9))
        assertEquals(10, back.get(5, 7, 5))
        assertEquals(10, back.get(0, 4, 5))
    }

    @Test
    fun `heights and long columns are kept`() {
        val tower = chunk(-64, 384) { x, y, _ -> if (x == 3) (if (y < 300) 11 else if (y % 2 == 0) 5 else 6) else if (y == 70) 1 else 0 }
        val back = PackedChunk.unpack(PackedChunk.pack(tower))
        for (y in -64 until 320) for (x in 0 until 16) assertEquals(tower.get(x, y, 0), back.get(x, y, 0), "$x $y")
    }

    @Test
    fun `an empty chunk has no bytes`() {
        assertEquals(0, PackedChunk.pack(chunk(0, 32) { _, _, _ -> 0 }).size)
        assertEquals(0, PackedChunk.pack(VoxelSnapshot.EMPTY).size)
        assertEquals(0, PackedChunk.unpack(PackedChunk.EMPTY).data.size)
    }

    @Test
    fun `the flat map reads a packed chunk as it would the blocks`() {
        val chunk = land(7)
        val packed = PackedChunk.pack(chunk)
        for (view in listOf(Column.SURFACE, -11, -10, -6, 0, 6, 20)) {
            val tile = MapTile(0, 0)
            PackedScanner().scan(packed, tile, view)
            for (index in 0 until 256) {
                val source = Blocks(PackedChunk.unpack(packed), index, view != Column.SURFACE)
                val expected = if (view == Column.SURFACE) Column.surface(source, 60)
                else Column.underground(source, view + ChunkScanner.UNDERGROUND_START)
                assertEquals(expected, tile.columns[index], "column $index from $view")
            }
        }
    }

    /** A column of a chunk, read block by block. */
    private class Blocks(private val chunk: VoxelChunk, private val index: Int, private val underground: Boolean) : ColumnSource {
        override val minY get() = chunk.minY
        private fun voxel(y: Int) = chunk.get(index and 15, y, index shr 4)
        override fun color(y: Int) =
            if (underground && Voxel.kind(voxel(y)) == Voxel.TREASURE) Column.STONE_COLOR else Voxel.color(voxel(y))
        override fun fluid(y: Int) = if (Voxel.kind(voxel(y)) == Voxel.FLUID) Voxel.color(voxel(y)) else 0
        override fun solid(y: Int) = !Voxel.open(voxel(y)) && Voxel.kind(voxel(y)) != Voxel.FLUID &&
            !(underground && Voxel.isChest(voxel(y)))
        override fun roof(y: Int) = solid(y)
    }

    private fun file(chunks: Map<Long, ByteArray>, base: Int = 0): ByteArray =
        ByteArrayOutputStream().also { IslandMapFile.write(it, IslandMapFile.Content(base, chunks)) }.toByteArray()

    @Test
    fun `a file keeps its chunks`() {
        val chunks = mapOf(ScanQueue.key(-48, 3) to PackedChunk.pack(land(1)), ScanQueue.key(7, -200) to PackedChunk.EMPTY)
        val back = IslandMapFile.read(ByteArrayInputStream(file(chunks, -5)))
        assertEquals(-5, back.base)
        assertEquals(chunks.keys, back.chunks.keys)
        for ((key, chunk) in chunks) assertArrayEquals(chunk, back.chunks[key])
    }

    @Test
    fun `a broken file is refused`() {
        val whole = PackedChunk.pack(land(1))
        assertTrue(PackedChunk.isWhole(whole))
        assertTrue(PackedChunk.isWhole(PackedChunk.EMPTY))
        assertFalse(PackedChunk.isWhole(whole.copyOf(whole.size - 1)))
        assertFalse(PackedChunk.isWhole(whole.copyOf(whole.size + 1)))
        assertFalse(PackedChunk.isWhole(byteArrayOf(1)))
        fun refused(bytes: ByteArray) = assertThrows(IOException::class.java) { IslandMapFile.read(ByteArrayInputStream(bytes)) }
        refused(file(mapOf(1L to whole.copyOf(40))))
        refused(file(mapOf(1L to whole)).let { it.copyOf(it.size / 2) })
        refused(byteArrayOf())
        refused(ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(ByteArray(64)) } }.toByteArray())
    }
}
