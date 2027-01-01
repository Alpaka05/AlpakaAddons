package net.alpaka.addons.features.minimap

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VoxelMesherTest {
    private val mesher = VoxelMesher()

    private val grass = 1
    private val sand = 2
    private val ore = 30
    private val wood = 13

    /** A chunk from height 0 up, [height] high, filled by [voxel] (x, y, z). */
    private fun chunk(height: Int, voxel: (Int, Int, Int) -> Int): VoxelChunk {
        val data = ByteArray(height * 256)
        for (y in 0 until height) for (z in 0 until 16) for (x in 0 until 16) data[y * 256 + z * 16 + x] = voxel(x, y, z).toByte()
        return VoxelChunk(0, data)
    }

    private val empty = chunk(16) { _, _, _ -> Voxel.AIR }

    /** [own] with the same chunk [around] it on every side. */
    private fun mesh(own: VoxelChunk, around: VoxelChunk? = empty, cut: Int = Column.SURFACE): LongArray =
        mesher.mesh(Array(9) { if (it == 4) own else around }, cut)

    private fun LongArray.faces(face: Int) = filter { VoxelQuad.face(it) == face }
    private fun LongArray.area(face: Int) = faces(face).sumOf { VoxelQuad.width(it) * VoxelQuad.height(it) }
    /** Whether a face lies on that side of the block. */
    private fun LongArray.covers(face: Int, x: Int, y: Int, z: Int) = find(face, x, y, z) != null
    private fun LongArray.find(face: Int, x: Int, y: Int, z: Int): Long? = faces(face).firstOrNull {
        val u = if (face == VoxelQuad.WEST || face == VoxelQuad.EAST) z - VoxelQuad.z(it) else x - VoxelQuad.x(it)
        val v = if (face == VoxelQuad.TOP) z - VoxelQuad.z(it) else y - VoxelQuad.y(it)
        val slice = when (face) {
            VoxelQuad.TOP -> y == VoxelQuad.y(it)
            VoxelQuad.WEST, VoxelQuad.EAST -> x == VoxelQuad.x(it)
            else -> z == VoxelQuad.z(it)
        }
        slice && u in 0 until VoxelQuad.width(it) && v in 0 until VoxelQuad.height(it)
    }

    @Test
    fun `a quad keeps what is packed into it`() {
        val quad = VoxelQuad.pack(15, -64, 7, VoxelQuad.EAST, 16, 3, 61, VoxelQuad.WATER + 3, 0b11_00_10_01)
        assertEquals(15, VoxelQuad.x(quad))
        assertEquals(-64, VoxelQuad.y(quad))
        assertEquals(7, VoxelQuad.z(quad))
        assertEquals(VoxelQuad.EAST, VoxelQuad.face(quad))
        assertEquals(16, VoxelQuad.width(quad))
        assertEquals(3, VoxelQuad.height(quad))
        assertEquals(61, VoxelQuad.color(quad))
        assertEquals(VoxelQuad.WATER + 3, VoxelQuad.shade(quad))
        assertEquals(listOf(1, 2, 0, 3), (0..3).map { VoxelQuad.ao(quad, it) })
        assertEquals(319, VoxelQuad.y(VoxelQuad.pack(0, 319, 0, 0, 1, 1, 0, 0, 0)))
    }

    @Test
    fun `a single block has a top and four sides, and no underside`() {
        val quads = mesh(chunk(16) { x, y, z -> if (x == 5 && y == 4 && z == 9) grass else Voxel.AIR })
        assertEquals(5, quads.size)
        assertEquals(setOf(0, 1, 2, 3, 4), quads.map { VoxelQuad.face(it) }.toSet())
        for (quad in quads) {
            assertEquals(listOf(5, 4, 9), listOf(VoxelQuad.x(quad), VoxelQuad.y(quad), VoxelQuad.z(quad)))
            assertEquals(grass, VoxelQuad.color(quad))
            assertEquals(VoxelQuad.OPEN, VoxelQuad.ao(quad))
        }
    }

    @Test
    fun `flat ground is one rectangle`() {
        val ground = chunk(16) { _, y, _ -> if (y < 4) grass else Voxel.AIR }
        val quads = mesh(ground, ground)
        assertEquals(1, quads.size)
        assertEquals(256, quads.area(VoxelQuad.TOP))
        assertEquals(3, VoxelQuad.y(quads[0]))
    }

    @Test
    fun `different colors are not joined`() {
        val ground = chunk(16) { x, y, _ -> if (y >= 4) Voxel.AIR else if (x < 8) grass else sand }
        val quads = mesh(ground, ground)
        assertEquals(setOf(grass, sand), quads.map { VoxelQuad.color(it) }.toSet())
        assertEquals(256, quads.area(VoxelQuad.TOP))
        assertEquals(2, quads.size)
    }

    @Test
    fun `a cave nobody can see into is not in the mesh`() {
        val solid = chunk(16) { _, y, _ -> if (y < 14) grass else Voxel.AIR }
        val cave = chunk(16) { x, y, z ->
            if (y >= 14 || x in 4..10 && y in 3..6 && z in 4..10) Voxel.AIR else grass
        }
        assertEquals(mesh(solid, solid).toList(), mesh(cave, solid).toList())
    }

    @Test
    fun `the look into an opening ends after a few steps`() {
        // A tunnel along x at the bottom of a cliff: open ground for x under 2, rock with a hole beyond.
        val hill = { x: Int, y: Int, z: Int -> if (y == 0 || x >= 2 && y < 12 && !(y == 1 && z == 8)) grass else Voxel.AIR }
        val own = chunk(16, hill)
        val wall = chunk(16) { _, y, _ -> if (y < 12) grass else Voxel.AIR }
        val quads = mesh(own, wall)
        assertTrue(quads.covers(VoxelQuad.TOP, 2, 0, 8))
        assertTrue(quads.covers(VoxelQuad.TOP, 1 + VoxelMesher.SPREAD, 0, 8))
        assertFalse(quads.covers(VoxelQuad.TOP, 2 + VoxelMesher.SPREAD, 0, 8))
    }

    @Test
    fun `where the known map ends the ground is closed with plain rock`() {
        // Ore in the ground at the very edge.
        val own = chunk(16) { x, y, _ -> if (y >= 8) Voxel.AIR else if (x == 0 && y == 3) ore else grass }
        val around = Array<VoxelChunk?>(9) { own }
        around[3] = null
        val quads = mesher.mesh(around, Column.SURFACE)
        assertEquals(16 * 8, quads.area(VoxelQuad.WEST))
        for (quad in quads.faces(VoxelQuad.WEST)) {
            assertEquals(VoxelQuad.CUT, VoxelQuad.shade(quad))
            assertEquals(Column.STONE_COLOR, VoxelQuad.color(quad))
        }
        assertEquals(0, quads.area(VoxelQuad.EAST))
    }

    @Test
    fun `neighbors that are the same height leave no wall between them`() {
        val low = chunk(16) { _, y, _ -> if (y < 4) grass else Voxel.AIR }
        val high = chunk(16) { _, y, _ -> if (y < 6) grass else Voxel.AIR }
        val chunks = Array<VoxelChunk?>(9) { high }
        chunks[5] = low
        val quads = mesher.mesh(chunks, Column.SURFACE)
        assertEquals(0, quads.area(VoxelQuad.WEST))
        assertEquals(16 * 2, quads.area(VoxelQuad.EAST))
    }

    @Test
    fun `water is shaded by its depth`() {
        fun shade(depth: Int): Int {
            val pool = chunk(16) { _, y, _ -> if (y >= 12) Voxel.AIR else if (y >= 12 - depth) Column.WATER_COLOR or Voxel.FLUID else sand }
            return VoxelQuad.shade(mesh(pool, pool).single())
        }
        assertEquals(listOf(0, 1, 2, 3), listOf(1, 3, 5, 9).map { shade(it) - VoxelQuad.WATER })
    }

    @Test
    fun `a carpet colors the block under it`() {
        val room = chunk(16) { _, y, _ -> if (y < 4) grass else if (y == 4) ore or Voxel.COVER else Voxel.AIR }
        val quad = mesh(room, room).single()
        assertEquals(ore, VoxelQuad.color(quad))
        assertEquals(3, VoxelQuad.y(quad))
    }

    @Test
    fun `corners next to a wall are darker`() {
        val step = chunk(16) { x, y, _ -> if (y < 4 || x >= 8 && y < 6) grass else Voxel.AIR }
        val quads = mesh(step, step)
        val beside = quads.find(VoxelQuad.TOP, 7, 3, 8)!!
        assertEquals(listOf(3, 1, 1, 3), (0..3).map { VoxelQuad.ao(beside, it) })
        assertEquals(VoxelQuad.OPEN, VoxelQuad.ao(quads.find(VoxelQuad.TOP, 4, 3, 8)!!))
    }

    /** Rock up to 30 with a corridor along x, three high, whose floor is at 9, and things in its walls. */
    private fun mine(extra: (Int, Int, Int) -> Int?): VoxelChunk = chunk(32) { x, y, z ->
        extra(x, y, z) ?: if (y >= 30 || y in 10..12 && z in 6..9) Voxel.AIR else Column.STONE_COLOR
    }

    @Test
    fun `underground shows the corridor from above, cut at the ceiling`() {
        val own = mine { _, _, _ -> null }
        val quads = mesh(own, own, 13)
        assertEquals(16 * 4, quads.faces(VoxelQuad.TOP).filter { VoxelQuad.y(it) == 9 }.sumOf { VoxelQuad.width(it) * VoxelQuad.height(it) })
        // The rock on both sides, as a plain surface at the cut.
        val rock = quads.faces(VoxelQuad.TOP).filter { VoxelQuad.y(it) == 12 }
        assertEquals(16 * 12, rock.sumOf { VoxelQuad.width(it) * VoxelQuad.height(it) })
        assertTrue(rock.all { VoxelQuad.shade(it) == VoxelQuad.CUT })
        assertTrue(quads.all { VoxelQuad.y(it) in 9..12 })
    }

    @Test
    fun `underground tells nothing of what is in the walls`() {
        val plain = mine { _, _, _ -> null }
        val rich = mine { x, y, z -> if (z == 5 && x in 3..5 && y in 10..12) ore or Voxel.TREASURE else if (z == 10 && x == 8 && y == 11) ore else null }
        assertEquals(mesh(plain, plain, 13).toList(), mesh(rich, plain, 13).toList())
    }

    @Test
    fun `underground tells nothing of chests and gemstones on the floor`() {
        val plain = mine { _, _, _ -> null }
        val chest = mine { x, y, z -> if (x == 4 && y == 10 && z == 7) wood or Voxel.TREASURE else null }
        assertEquals(mesh(plain, plain, 13).toList(), mesh(chest, plain, 13).toList())
        val gem = mine { x, y, z -> if (x == 4 && y == 9 && z == 7) ore or Voxel.TREASURE else null }
        assertTrue(mesh(gem, plain, 13).all { VoxelQuad.color(it) == Column.STONE_COLOR })
    }

    @Test
    fun `underground leaves out a cave of another level`() {
        val plain = mine { _, _, _ -> null }
        val other = mine { _, y, z -> if (y in 2..4 && z in 6..9) Voxel.AIR else null }
        assertEquals(mesh(plain, plain, 13).toList(), mesh(other, other, 13).toList())
    }

    @Test
    fun `an empty or missing chunk has no mesh`() {
        assertEquals(0, mesh(VoxelSnapshot.EMPTY).size)
        assertEquals(0, mesher.mesh(arrayOfNulls(9), Column.SURFACE).size)
    }

    @Test
    fun `a mesh is the same whatever was made before it`() {
        val hill = chunk(48) { x, y, z -> if (y < 8 + x + z) grass else Voxel.AIR }
        val first = mesh(hill, hill).toList()
        mesh(chunk(96) { _, y, _ -> if (y % 3 == 0) ore else Voxel.AIR }, null)
        assertEquals(first, mesh(hill, hill).toList())
    }
}
