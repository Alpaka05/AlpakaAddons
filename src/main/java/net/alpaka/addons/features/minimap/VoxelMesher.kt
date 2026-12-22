package net.alpaka.addons.features.minimap

/**
 * One flat, one-colored rectangle of the 3D map, packed into a Long, so a chunk that was walked out
 * of sight costs a few kilobytes to remember.
 *
 * It lies on a side ([face]) of the block [x], [y], [z] (x and z within the chunk) and spans [width]
 * by [height] blocks: x by z on top, x by y on the north and south sides, z by y on the west and
 * east ones. [ao] holds how open each of its four corners is, 0 (a deep corner) to 3, two bits each,
 * in the order (0,0), (1,0), (1,1), (0,1).
 */
object VoxelQuad {
    const val TOP = 0
    const val NORTH = 1
    const val SOUTH = 2
    const val WEST = 3
    const val EAST = 4

    /** The color as it is. */
    const val PLAIN = 0
    /** Rock cut through: the edge of the known map, and underground the rock at the height of the cut. */
    const val CUT = 1
    /** Water, one to four levels deep. */
    const val WATER = 2

    /** Every corner open. */
    const val OPEN = 0xFF

    @JvmStatic
    fun pack(x: Int, y: Int, z: Int, face: Int, width: Int, height: Int, color: Int, shade: Int, ao: Int): Long =
        x.toLong() or (z.toLong() shl 4) or ((y + 2048).toLong() shl 8) or (face.toLong() shl 20) or
            ((width - 1).toLong() shl 23) or ((height - 1).toLong() shl 27) or (color.toLong() shl 31) or
            (shade.toLong() shl 37) or (ao.toLong() shl 41)

    @JvmStatic fun x(quad: Long): Int = (quad and 15).toInt()
    @JvmStatic fun z(quad: Long): Int = (quad shr 4 and 15).toInt()
    @JvmStatic fun y(quad: Long): Int = (quad shr 8 and 0xFFF).toInt() - 2048
    @JvmStatic fun face(quad: Long): Int = (quad shr 20 and 7).toInt()
    @JvmStatic fun width(quad: Long): Int = (quad shr 23 and 15).toInt() + 1
    @JvmStatic fun height(quad: Long): Int = (quad shr 27 and 15).toInt() + 1
    @JvmStatic fun color(quad: Long): Int = (quad shr 31 and 63).toInt()
    @JvmStatic fun shade(quad: Long): Int = (quad shr 37 and 15).toInt()
    @JvmStatic fun ao(quad: Long): Int = (quad shr 41 and 0xFF).toInt()
    /** How open the corner [corner] is, 0 to 3. */
    @JvmStatic fun ao(quad: Long, corner: Int): Int = ao(quad) shr (corner * 2) and 3
}

/**
 * Turns a chunk's voxels into the few rectangles of it that can be seen from outside.
 *
 * Fair play decides what those are. Air counts as seen when the sky is straight above it, or when it
 * is within [SPREAD] steps of such air, which reaches under roofs, trees and bridges and a little
 * way into a doorway. Only sides that face seen air are made. So a cave the player never opened is
 * not in the picture at all, however the map is turned, and where the known map ends its edge is
 * closed with plain rock instead of showing a cut through what lies in the ground.
 *
 * Underground ([cut] given) everything from the cut up is taken away and the cut takes the sky's
 * place. Rock at the cut shows as plain rock, and so does every wall: what they are made of, ore and
 * gemstones above all, is not told, nor are chests.
 *
 * The camera never looks up (see [VoxelCamera]), so undersides are left out.
 *
 * Not for more than one thread at a time: it keeps its work arrays.
 */
class VoxelMesher {
    private var bottom = 0
    private var layers = 0
    private var voxels = ByteArray(0)
    private var seen = ByteArray(0)
    /** Each column's lowest layer open straight up to the sky. */
    private val sky = IntArray(AREA)
    private val missing = BooleanArray(AREA)
    private var queue = IntArray(1024)
    private var mask = IntArray(0)
    private var out = LongArray(1024)
    private var count = 0

    /**
     * The rectangles of the chunk in the middle of [chunks], three by three from the north-west (index
     * (dz + 1) * 3 + dx + 1), with null for one that is not known. [cut] is the height the map is cut
     * at underground, or [Column.SURFACE].
     */
    fun mesh(chunks: Array<VoxelChunk?>, cut: Int): LongArray {
        count = 0
        val own = chunks[4] ?: return LongArray(0)
        val underground = cut != Column.SURFACE
        var low = Int.MAX_VALUE
        var high = Int.MIN_VALUE
        for (chunk in chunks) if (chunk != null && chunk.data.isNotEmpty()) {
            low = minOf(low, chunk.minY)
            high = maxOf(high, chunk.maxY)
        }
        if (own.data.isEmpty() || low > high) return LongArray(0)
        // From the sky a layer of air on top, so every column has somewhere to start.
        val top = if (underground) cut else high + 1
        bottom = if (underground) maxOf(low, cut - MAX_DROP) else low
        layers = top - bottom
        if (layers <= 0) return LongArray(0)
        read(chunks)
        lookDown(underground)
        spread()
        tops(underground)
        for (face in VoxelQuad.NORTH..VoxelQuad.EAST) sides(face, underground)
        return out.copyOf(count)
    }

    private fun read(chunks: Array<VoxelChunk?>) {
        val size = layers * AREA
        if (voxels.size < size) {
            voxels = ByteArray(size)
            seen = ByteArray(size)
        }
        java.util.Arrays.fill(seen, 0, size, UNSEEN)
        java.util.Arrays.fill(voxels, 0, size, 0)
        for (z in 0 until SIDE) for (x in 0 until SIDE) {
            val bx = x - BORDER
            val bz = z - BORDER
            val column = z * SIDE + x
            val chunk = chunks[((bz shr 4) + 1) * 3 + (bx shr 4) + 1]
            missing[column] = chunk == null
            if (chunk == null) continue
            val from = maxOf(bottom, chunk.minY)
            val to = minOf(bottom + layers, chunk.maxY)
            var source = (from - chunk.minY) * 256 + (bz and 15) * 16 + (bx and 15)
            var target = (from - bottom) * AREA + column
            for (y in from until to) {
                voxels[target] = chunk.data[source]
                source += 256
                target += AREA
            }
        }
    }

    private fun voxel(index: Int): Int = voxels[index].toInt() and 0xFF

    /** Marks the air straight under the sky, or under the cut. */
    private fun lookDown(underground: Boolean) {
        for (column in 0 until AREA) {
            sky[column] = layers
            if (missing[column]) continue
            var y = layers - 1
            if (underground) {
                // A ceiling a block or two lower than here is taken off, as on the flat map; what is
                // still solid below that is a wall.
                var skipped = 0
                while (skipped <= Column.MAX_CEILING && y - skipped >= 0 && isRock(voxel((y - skipped) * AREA + column))) skipped++
                if (skipped > Column.MAX_CEILING || y - skipped < 0) continue
                for (i in 0 until skipped) voxels[(y - i) * AREA + column] = 0
                // Chests are not there underground, over the whole height looked at.
                for (i in 0..y) if (isChest(voxel(i * AREA + column))) voxels[i * AREA + column] = 0
            }
            while (y >= 0 && Voxel.open(voxel(y * AREA + column))) {
                seen[y * AREA + column] = 0
                y--
            }
            sky[column] = y + 1
        }
    }

    private fun isRock(voxel: Int): Boolean = !Voxel.open(voxel) && Voxel.kind(voxel) != Voxel.FLUID
    private fun isChest(voxel: Int): Boolean = Voxel.kind(voxel) == Voxel.TREASURE && Voxel.color(voxel) == WOOD

    /** Spreads the seen air sideways and under things, [SPREAD] steps far. */
    private fun spread() {
        var tail = 0
        for (z in 0 until SIDE) for (x in 0 until SIDE) {
            val column = z * SIDE + x
            // Only where a neighbor's sky ends higher is there anything beside this column to spread into.
            val reach = if (x == 0 || z == 0 || x == SIDE - 1 || z == SIDE - 1) layers
            else maxOf(maxOf(sky[column - 1], sky[column + 1]), maxOf(sky[column - SIDE], sky[column + SIDE]))
            for (y in sky[column] until minOf(reach, layers)) tail = push(y * AREA + column, tail)
        }
        var head = 0
        while (head < tail) {
            val at = queue[head++]
            val step = seen[at] + 1
            if (step > SPREAD) continue
            val column = at % AREA
            val x = column % SIDE
            val z = column / SIDE
            if (x > 0) tail = step(at - 1, step, tail)
            if (x < SIDE - 1) tail = step(at + 1, step, tail)
            if (z > 0) tail = step(at - SIDE, step, tail)
            if (z < SIDE - 1) tail = step(at + SIDE, step, tail)
            if (at >= AREA) tail = step(at - AREA, step, tail)
            if (at + AREA < layers * AREA) tail = step(at + AREA, step, tail)
        }
    }

    private fun step(at: Int, step: Int, tail: Int): Int {
        if (seen[at] != UNSEEN || missing[at % AREA] || !Voxel.open(voxel(at))) return tail
        seen[at] = step.toByte()
        return push(at, tail)
    }

    private fun push(at: Int, tail: Int): Int {
        if (tail == queue.size) queue = queue.copyOf(tail * 2)
        queue[tail] = at
        return tail + 1
    }

    private fun isSeen(at: Int): Boolean = seen[at] != UNSEEN

    /** Whether something solid stands at the place, for the soft shadow in corners. */
    private fun blocks(at: Int): Int {
        if (at < 0 || at >= layers * AREA) return 0
        return if (isRock(voxel(at))) 1 else 0
    }

    private fun corner(side1: Int, side2: Int, diagonal: Int): Int = if (side1 + side2 == 2) 0 else 3 - side1 - side2 - diagonal

    /** The four corners of a face whose outer neighbor is [at], [u] and [v] the steps along its width and height. */
    private fun corners(at: Int, u: Int, v: Int): Int {
        val left = blocks(at - u)
        val right = blocks(at + u)
        val down = blocks(at - v)
        val up = blocks(at + v)
        return corner(left, down, blocks(at - u - v)) or (corner(right, down, blocks(at + u - v)) shl 2) or
            (corner(right, up, blocks(at + u + v)) shl 4) or (corner(left, up, blocks(at - u + v)) shl 6)
    }

    // ------------------------------------------------------------------------------------- faces

    /** A face in the work mask: 0 for none, else its color, shade and corners. */
    private fun entry(color: Int, shade: Int, ao: Int): Int = (1 shl 30) or (color shl 12) or (shade shl 8) or ao

    private fun tops(underground: Boolean) {
        mask(256)
        for (y in 0 until layers) {
            var any = false
            for (z in 0 until 16) for (x in 0 until 16) {
                val at = y * AREA + (z + BORDER) * SIDE + x + BORDER
                val voxel = voxel(at)
                var entry = 0
                if (!Voxel.open(voxel)) {
                    if (y == layers - 1) {
                        entry = if (Voxel.kind(voxel) == Voxel.FLUID) entry(Voxel.color(voxel), fluidShade(at), VoxelQuad.OPEN)
                        else entry(Column.STONE_COLOR, VoxelQuad.CUT, VoxelQuad.OPEN)
                    } else if (isSeen(at + AREA)) {
                        val above = voxel(at + AREA)
                        val color = when {
                            Voxel.kind(above) == Voxel.COVER -> Voxel.color(above)
                            underground && Voxel.kind(voxel) == Voxel.TREASURE -> Column.STONE_COLOR
                            else -> Voxel.color(voxel)
                        }
                        entry = entry(color, fluidShade(at), corners(at + AREA, 1, SIDE))
                    }
                }
                mask[z * 16 + x] = entry
                if (entry != 0) any = true
            }
            if (any) merge(16, 16) { u, v, w, h, e -> add(u, bottom + y, v, VoxelQuad.TOP, w, h, e) }
        }
    }

    /** Water by its depth, in four levels; anything else plain. */
    private fun fluidShade(at: Int): Int {
        if (voxel(at) != Column.WATER_COLOR or Voxel.FLUID) return VoxelQuad.PLAIN
        var depth = 1
        var below = at - AREA
        while (depth < 7 && below >= 0 && Voxel.kind(voxel(below)) == Voxel.FLUID) {
            depth++
            below -= AREA
        }
        return VoxelQuad.WATER + when { depth >= 7 -> 3; depth >= 4 -> 2; depth >= 2 -> 1; else -> 0 }
    }

    private fun sides(face: Int, underground: Boolean) {
        val out = when (face) { VoxelQuad.NORTH -> -SIDE; VoxelQuad.SOUTH -> SIDE; VoxelQuad.WEST -> -1; else -> 1 }
        val alongX = face == VoxelQuad.NORTH || face == VoxelQuad.SOUTH
        mask(16 * layers)
        for (slice in 0 until 16) {
            var any = false
            for (u in 0 until 16) {
                val x = if (alongX) u else slice
                val z = if (alongX) slice else u
                val column = (z + BORDER) * SIDE + x + BORDER
                val edge = missing[column + out]
                val floor = if (edge) lowest(column) else 0
                val ground = if (edge) lowestSeen(column) else 0
                for (y in 0 until layers) {
                    val at = y * AREA + column
                    val voxel = voxel(at)
                    var entry = 0
                    if (edge && (y < ground || Voxel.open(voxel))) {
                        // The end of the known map: closed with plain rock, whatever is or is not there.
                        if (y >= floor && !isSeen(at)) {
                            entry = if (Voxel.kind(voxel) == Voxel.FLUID) entry(Voxel.color(voxel), VoxelQuad.PLAIN, VoxelQuad.OPEN)
                            else entry(Column.STONE_COLOR, VoxelQuad.CUT, VoxelQuad.OPEN)
                        }
                    } else if (!Voxel.open(voxel) && (edge || isSeen(at + out))) {
                        val color = if (underground && Voxel.kind(voxel) != Voxel.FLUID) Column.STONE_COLOR else Voxel.color(voxel)
                        val ao = if (edge) VoxelQuad.OPEN else corners(at + out, if (alongX) 1 else SIDE, AREA)
                        entry = entry(color, VoxelQuad.PLAIN, ao)
                    }
                    mask[y * 16 + u] = entry
                    if (entry != 0) any = true
                }
            }
            if (any) merge(16, layers) { u, v, w, h, e ->
                add(if (alongX) u else slice, bottom + v, if (alongX) slice else u, face, w, h, e)
            }
        }
    }

    /** The column's lowest block, or above every layer for an empty one. */
    private fun lowest(column: Int): Int {
        for (y in 0 until layers) if (!Voxel.open(voxel(y * AREA + column))) return y
        return layers
    }

    /** The column's lowest seen air, or above every layer for one without any. */
    private fun lowestSeen(column: Int): Int {
        for (y in 0 until layers) if (isSeen(y * AREA + column)) return y
        return layers
    }

    private fun mask(size: Int) {
        if (mask.size < size) mask = IntArray(size)
    }

    /**
     * Joins equal faces of the mask into rectangles of at most 16 by 16. Faces with a soft shadow join
     * only along the way it stays the same, so it is drawn as it would be block by block.
     */
    private inline fun merge(width: Int, height: Int, emit: (Int, Int, Int, Int, Int) -> Unit) {
        for (v in 0 until height) {
            var u = 0
            while (u < width) {
                val entry = mask[v * width + u]
                if (entry == 0) {
                    u++
                    continue
                }
                val c0 = entry and 3
                val c1 = entry shr 2 and 3
                val c2 = entry shr 4 and 3
                val c3 = entry shr 6 and 3
                var w = 1
                if (c0 == c1 && c3 == c2) while (u + w < width && w < 16 && mask[v * width + u + w] == entry) w++
                var h = 1
                if (c0 == c3 && c1 == c2) {
                    grow@ while (v + h < height && h < 16) {
                        for (i in 0 until w) if (mask[(v + h) * width + u + i] != entry) break@grow
                        h++
                    }
                }
                for (j in 0 until h) for (i in 0 until w) mask[(v + j) * width + u + i] = 0
                emit(u, v, w, h, entry)
                u += w
            }
        }
    }

    private fun add(x: Int, y: Int, z: Int, face: Int, width: Int, height: Int, entry: Int) {
        if (count == out.size) out = out.copyOf(count * 2)
        out[count++] = VoxelQuad.pack(x, y, z, face, width, height, entry shr 12 and 63, entry shr 8 and 15, entry and 0xFF)
    }

    companion object {
        /** How far the seen air reaches under a roof or into an opening, in blocks. */
        const val SPREAD = 6
        /** Underground, nothing further below the cut than this is looked at. */
        const val MAX_DROP = 60

        /** The neighbors' blocks that can matter to a chunk: as far as the seen air spreads, and one more for its faces. */
        private const val BORDER = SPREAD + 1
        private const val SIDE = 16 + 2 * BORDER
        private const val AREA = SIDE * SIDE
        private const val UNSEEN: Byte = Byte.MAX_VALUE
        /** The map color of a chest. */
        private const val WOOD = 13
    }
}
