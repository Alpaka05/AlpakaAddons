package net.alpaka.addons.features.dungeonsecrets

import net.minecraft.world.level.block.Rotation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class RoomPlacementTest {
    private fun cell(x: Int, z: Int) = x + 6 * z

    /** A room's shape in its own frame, turned and put on the grid: its cells and where its clay is. */
    private class Placed(val cells: List<Int>, val clayX: Int, val clayZ: Int)

    /** Block coordinates of the frame's origin so the turned room lies on the grid from cell (1, 1). */
    private fun place(shape: List<Pair<Int, Int>>, rotation: Rotation): Placed {
        fun turn(x: Int, z: Int) = when (rotation) {
            Rotation.NONE -> x to z
            Rotation.CLOCKWISE_90 -> -z to x
            Rotation.CLOCKWISE_180 -> -x to -z
            Rotation.COUNTERCLOCKWISE_90 -> z to -x
        }
        // Cell centers relative to the clay are 15 + 32 * n along each axis.
        val centers = shape.map { (x, z) -> turn(15 + 32 * x, 15 + 32 * z) }
        val minX = centers.minOf { it.first }
        val minZ = centers.minOf { it.second }
        val clayX = -185 + 32 - minX
        val clayZ = -185 + 32 - minZ
        return Placed(centers.map { (x, z) -> cell((x - minX) / 32 + 1, (z - minZ) / 32 + 1) }, clayX, clayZ)
    }

    private val shapes = mapOf(
        "1x1" to listOf(0 to 0),
        "1x2" to listOf(0 to 0, 1 to 0),
        "1x3" to listOf(0 to 0, 1 to 0, 2 to 0),
        "1x4" to listOf(0 to 0, 1 to 0, 2 to 0, 3 to 0),
        "2x2" to listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1),
        // The missing cell is the room's own north-east.
        "L" to listOf(0 to 0, 0 to 1, 1 to 1),
    )

    @Test
    fun `finds every shape in every rotation by its clay`() {
        for ((name, shape) in shapes) for (rotation in Rotation.entries) {
            val placed = place(shape, rotation)
            val frame = RoomPlacement.find(placed.cells, listOf(90, 80)) { x, y, z -> x == placed.clayX && z == placed.clayZ && y == 80 }
            assertEquals(rotation, frame?.rotation(), "$name $rotation")
            assertEquals(placed.clayX to placed.clayZ, frame!!.originX() to frame.originZ(), "$name $rotation")
            assertEquals(80, frame.roofY())
        }
    }

    @Test
    fun `the block of a mark lies in the cell it was written for`() {
        val placed = place(shapes.getValue("L"), Rotation.CLOCKWISE_90)
        val frame = RoomPlacement.find(placed.cells, listOf(80)) { x, _, z -> x == placed.clayX && z == placed.clayZ }!!
        for ((x, z) in shapes.getValue("L")) {
            val at = frame.toWorld(15 + 32 * x, 70, 15 + 32 * z)
            assertEquals(true, cell((at.x + 201) shr 5, (at.z + 201) shr 5) in placed.cells)
        }
    }

    @Test
    fun `waits for a chunk that has not arrived`() {
        for (shape in shapes.values) {
            val placed = place(shape, Rotation.NONE)
            assertNull(RoomPlacement.find(placed.cells, listOf(80)) { _, _, _ -> null })
        }
    }

    @Test
    fun `without clay a larger room takes its likeliest corner and a 1x1 none`() {
        val row = RoomPlacement.find(listOf(cell(1, 1), cell(2, 1)), listOf(80)) { _, _, _ -> false }
        assertEquals(Rotation.NONE, row?.rotation())
        assertNull(RoomPlacement.find(listOf(cell(1, 1)), listOf(80)) { _, _, _ -> false })
    }

    @Test
    fun `a room is placed by its corner while its far cells are missing`() {
        for ((name, shape) in shapes - "1x1") for (rotation in Rotation.entries) {
            val placed = place(shape, rotation)
            val whole = RoomPlacement.find(placed.cells, listOf(80)) { x, _, z -> x == placed.clayX && z == placed.clayZ }!!
            // A block of it in the roof at an inner corner, with stone around it, is not the one.
            val inner = 31 + whole.originX() - if (whole.originX() < -153 + 32 * 0 + 1) 0 else 62
            fun roof(x: Int, y: Int, z: Int) = when {
                x == placed.clayX && z == placed.clayZ -> RoomPlacement.Roof.CLAY
                x == inner && z == placed.clayZ -> RoomPlacement.Roof.CLAY
                kotlin.math.abs(x - inner) <= 1 -> RoomPlacement.Roof.OTHER
                else -> RoomPlacement.Roof.AIR
            }
            val first = whole.cellX() + 6 * whole.cellZ()
            assertEquals(whole, RoomPlacement.early(listOf(first), listOf(80), ::roof), "$name $rotation")
            assertNull(RoomPlacement.early(placed.cells - first, listOf(80), ::roof), "$name $rotation")
            assertNull(RoomPlacement.early(listOf(first), listOf(80)) { x, y, z -> roof(x, y, z).takeIf { it == RoomPlacement.Roof.CLAY } })
        }
    }

    @Test
    fun `cells that form no room and unknown roofs give nothing`() {
        assertNull(RoomPlacement.find(emptyList(), listOf(80)) { _, _, _ -> true })
        assertNull(RoomPlacement.find(listOf(cell(0, 0), cell(2, 2)), listOf(80)) { _, _, _ -> true })
        assertNull(RoomPlacement.find(listOf(cell(0, 0)), listOf(0)) { _, _, _ -> true })
    }
}
