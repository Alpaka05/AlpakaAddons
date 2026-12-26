package net.alpaka.addons.features.dungeonsecrets

import net.alpaka.addons.features.dungeon.room.RoomFrame

/**
 * The [RoomFrame] of a dungeon room of any shape. The frame of a 1x1 room is told by which of its
 * four corners carries the blue terracotta; a larger room has it in a corner too, but only some of
 * its corners can be the one:
 *
 *  - a room in a row (1x2, 1x3, 1x4) has its long side along its own X, so lying east-west it starts
 *    in the north-west or south-east, and lying north-south in the north-east or south-west;
 *  - a 2x2 room can start in any of its four outer corners;
 *  - an L has its missing cell in its own north-east, so where the gap is leaves exactly one corner.
 *
 * Room data of Odin, Dungeon Rooms Mod, Skyblocker and Secret Routes Mod is all written in this frame.
 * Pure: the world is asked through [clayAt], so every shape is unit-tested in RoomPlacementTest.
 */
object RoomPlacement {
    /** A corner the frame may start in: the cell it belongs to, and the block. */
    data class Corner(val cellX: Int, val cellZ: Int, val x: Int, val z: Int)

    enum class Dir(val dx: Int, val dz: Int) { NW(-15, -15), NE(15, -15), SE(15, 15), SW(-15, 15) }

    /**
     * The corners the frame of the room over [cells] (x + 6 * z) can start in, the likeliest first;
     * empty for cells that form none of Hypixel's room shapes.
     */
    fun corners(cells: Collection<Int>): List<Corner> {
        val set = cells.toSet()
        if (set.isEmpty()) return emptyList()
        val minX = set.minOf { it % 6 }
        val maxX = set.maxOf { it % 6 }
        val minZ = set.minOf { it / 6 }
        val maxZ = set.maxOf { it / 6 }
        val width = maxX - minX + 1
        val depth = maxZ - minZ + 1
        fun corner(dir: Dir): Corner {
            val x = if (dir.dx < 0) minX else maxX
            val z = if (dir.dz < 0) minZ else maxZ
            return Corner(x, z, RoomFrame.centre(x) + dir.dx, RoomFrame.centre(z) + dir.dz)
        }
        return when {
            width * depth == set.size -> when {
                width == 1 && depth == 1 -> Dir.entries.map(::corner)
                depth == 1 -> listOf(corner(Dir.NW), corner(Dir.SE))
                width == 1 -> listOf(corner(Dir.NE), corner(Dir.SW))
                width == 2 && depth == 2 -> Dir.entries.map(::corner)
                else -> emptyList()
            }
            width == 2 && depth == 2 && set.size == 3 -> listOf(corner(when {
                minZ * 6 + maxX !in set -> Dir.NW
                maxZ * 6 + maxX !in set -> Dir.NE
                maxZ * 6 + minX !in set -> Dir.SE
                else -> Dir.SW
            }))
            else -> emptyList()
        }
    }

    /** What is at a block of a roof, as far as [early] asks. */
    enum class Roof { CLAY, AIR, OTHER }

    /**
     * The frame of a room of which only [cells] have been recognized so far, or null while it cannot
     * be told: the far end of a long room arrives late. The room's shape is of no help yet, but the
     * terracotta that marks its corner sticks out, with nothing or more of it on all four sides,
     * while a block of it in the roof has its neighbors. [roofAt] is null where no chunk has arrived.
     */
    fun early(cells: Collection<Int>, roofs: Collection<Int>, roofAt: (Int, Int, Int) -> Roof?): RoomFrame? {
        val heights = roofs.filter { it > 0 }.distinct()
        val frames = ArrayList<RoomFrame>()
        for (cell in cells) for (dir in Dir.entries) for (y in heights) {
            val x = RoomFrame.centre(cell % 6) + dir.dx
            val z = RoomFrame.centre(cell / 6) + dir.dz
            if (roofAt(x, y, z) != Roof.CLAY) continue
            if (SIDES.any { (dx, dz) -> roofAt(x + dx, y, z + dz).let { it == null || it == Roof.OTHER } }) continue
            frames += RoomFrame.of(cell % 6, cell / 6, x, z, y)
        }
        return frames.singleOrNull()
    }

    private val SIDES = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)

    /**
     * The frame of the room over [cells], or null while it cannot be told. [roofs] are the heights
     * its cells' roofs were found at; the terracotta sits at one of them. [clayAt] says whether a
     * block is blue terracotta, or null when its chunk has not arrived.
     *
     * If every corner was looked at and none has it, a larger room still gets its likeliest corner,
     * which is what Odin goes by without looking; a 1x1 room gives no such hint.
     */
    fun find(cells: Collection<Int>, roofs: Collection<Int>, clayAt: (Int, Int, Int) -> Boolean?): RoomFrame? {
        val corners = corners(cells)
        val heights = roofs.filter { it > 0 }.distinct()
        if (corners.isEmpty() || heights.isEmpty()) return null
        var unknown = false
        for (corner in corners) for (y in heights) {
            when (clayAt(corner.x, y, corner.z)) {
                true -> return RoomFrame.of(corner.cellX, corner.cellZ, corner.x, corner.z, y)
                null -> unknown = true
                false -> {}
            }
        }
        if (unknown || cells.size == 1) return null
        val likeliest = corners[0]
        return RoomFrame.of(likeliest.cellX, likeliest.cellZ, likeliest.x, likeliest.z, heights[0])
    }
}
