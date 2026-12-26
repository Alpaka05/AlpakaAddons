package net.alpaka.addons.features.minimap

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * An island's map as a file: the voxels ([Voxel]) of each of its chunks, packed ([PackedChunk]).
 * The maps that ship with the mod (made by tools/BuildIslandMaps.py) and the ones it keeps of islands
 * the player walked through ([KnownMaps]) are the same kind of file.
 *
 * Gzipped, big endian: the magic number, the version, a number of the writer's own ([Content.base]),
 * how many chunks, and for each its x and z as shorts, its length and its bytes.
 */
object IslandMapFile {
    private const val MAGIC = 0x414C494D
    private const val VERSION = 1
    /** More than any island has: a file that says so is broken. */
    const val MAX_CHUNKS = 16384
    private const val MAX_CHUNK_BYTES = 1 shl 20

    class Content(@JvmField val base: Int, @JvmField val chunks: Map<Long, ByteArray>)

    /** Reads a file; throws an [IOException] for one that is not a map of this version. */
    fun read(input: InputStream): Content {
        val data = DataInputStream(BufferedInputStream(GZIPInputStream(input), 1 shl 16))
        if (data.readInt() != MAGIC) throw IOException("not an island map")
        val version = data.readInt()
        if (version != VERSION) throw IOException("island map of version $version")
        val base = data.readInt()
        val count = data.readInt()
        if (count !in 0..MAX_CHUNKS) throw IOException("$count chunks")
        val chunks = HashMap<Long, ByteArray>(count * 2)
        repeat(count) {
            val x = data.readShort().toInt()
            val z = data.readShort().toInt()
            val length = data.readInt()
            if (length !in 0..MAX_CHUNK_BYTES) throw IOException("a chunk of $length bytes")
            val chunk = ByteArray(length)
            data.readFully(chunk)
            if (!PackedChunk.isWhole(chunk)) throw IOException("chunk $x, $z is broken")
            chunks[ScanQueue.key(x, z)] = chunk
        }
        return Content(base, chunks)
    }

    fun write(output: OutputStream, content: Content) {
        val data = DataOutputStream(BufferedOutputStream(GZIPOutputStream(output), 1 shl 16))
        data.writeInt(MAGIC)
        data.writeInt(VERSION)
        data.writeInt(content.base)
        data.writeInt(content.chunks.size)
        for ((key, chunk) in content.chunks) {
            data.writeShort(ScanQueue.keyX(key))
            data.writeShort(ScanQueue.keyZ(key))
            data.writeInt(chunk.size)
            data.write(chunk)
        }
        data.close()
    }
}

/**
 * A chunk's voxels in a few kilobytes: the height it starts at (a short), then its 256 columns, row by
 * row from the north-west corner, each from the bottom up as runs of the same voxel. A column is the
 * number of its runs (seven bits a byte, the lowest first) and for each run its length less one and
 * its voxel. No bytes at all are a chunk without a block, which is not the same as an unknown one.
 *
 * What lies buried in rock is written as plain stone: the map never shows it, so what is in there is
 * not in the file either.
 */
object PackedChunk {
    @JvmField val EMPTY = ByteArray(0)

    fun pack(chunk: VoxelChunk): ByteArray {
        val height = chunk.maxY - chunk.minY
        var bottom = 0
        while (bottom < height && isEmptyLayer(chunk, bottom)) bottom++
        if (bottom == height) return EMPTY
        val out = ByteArrayOutputStream(4096)
        val start = chunk.minY + bottom
        out.write(start shr 8)
        out.write(start)
        val runs = ByteArray(height * 2)
        for (column in 0 until 256) {
            var used = 0
            var y = bottom
            // What is left after the last block is not written, so a run of air counts once another follows it.
            var end = 0
            while (y < height) {
                val voxel = shown(chunk, column, y)
                var length = 1
                while (length < 256 && y + length < height && shown(chunk, column, y + length) == voxel) length++
                runs[used++] = (length - 1).toByte()
                runs[used++] = voxel.toByte()
                if (voxel != Voxel.AIR) end = used
                y += length
            }
            var count = end / 2
            while (count > 127) {
                out.write(count and 127 or 128)
                count = count shr 7
            }
            out.write(count)
            out.write(runs, 0, end)
        }
        return out.toByteArray()
    }

    private fun at(chunk: VoxelChunk, column: Int, y: Int): Int = chunk.data[y * 256 + column].toInt() and 0xFF

    private fun isEmptyLayer(chunk: VoxelChunk, y: Int): Boolean {
        for (i in y * 256 until y * 256 + 256) if (chunk.data[i] != 0.toByte()) return false
        return true
    }

    /** The voxel to write: stone for rock with rock on all six sides. A chunk's edge counts as open. */
    private fun shown(chunk: VoxelChunk, column: Int, y: Int): Int {
        val voxel = at(chunk, column, y)
        if (Voxel.open(voxel) || Voxel.kind(voxel) == Voxel.FLUID) return voxel
        val x = column and 15
        val z = column shr 4
        if (x == 0 || x == 15 || z == 0 || z == 15 || y == 0 || (y + 1) * 256 >= chunk.data.size) return voxel
        val buried = closed(at(chunk, column - 1, y)) && closed(at(chunk, column + 1, y)) &&
            closed(at(chunk, column - 16, y)) && closed(at(chunk, column + 16, y)) &&
            closed(at(chunk, column, y - 1)) && closed(at(chunk, column, y + 1))
        return if (buried) Column.STONE_COLOR else voxel
    }

    /** Whether nothing shows behind it, underground included, where chests are taken away. */
    private fun closed(voxel: Int): Boolean = !Voxel.open(voxel) && Voxel.kind(voxel) != Voxel.TREASURE

    fun unpack(packed: ByteArray): VoxelChunk {
        if (packed.isEmpty()) return VoxelSnapshot.EMPTY
        val runs = Runs()
        var height = 0
        runs.start(packed)
        repeat(256) {
            runs.next()
            height = maxOf(height, runs.top - runs.minY)
        }
        val data = ByteArray(height * 256)
        runs.start(packed)
        for (column in 0 until 256) {
            runs.next()
            for (run in 0 until runs.count) {
                val voxel = runs.voxels[run]
                if (voxel == Voxel.AIR) continue
                for (y in runs.starts[run] until runs.starts[run + 1]) data[(y - runs.minY) * 256 + column] = voxel.toByte()
            }
        }
        return VoxelChunk(runs.minY, data)
    }

    /** Whether the bytes are a chunk from beginning to end, so that reading it later cannot fail. */
    fun isWhole(packed: ByteArray): Boolean {
        if (packed.isEmpty()) return true
        if (packed.size < 2) return false
        var at = 2
        repeat(256) {
            var count = 0
            var shift = 0
            while (true) {
                if (at >= packed.size || shift > 14) return false
                val byte = packed[at++].toInt()
                count = count or (byte and 127 shl shift)
                shift += 7
                if (byte >= 0) break
            }
            if (count > Runs.MAX) return false
            var height = 0
            repeat(count) { run ->
                if (at + run * 2 + 1 >= packed.size) return false
                height += (packed[at + run * 2].toInt() and 0xFF) + 1
            }
            if (height > Runs.MAX) return false
            at += count * 2
        }
        return at == packed.size
    }

    /** Goes through a packed chunk column by column. */
    class Runs {
        private var packed = EMPTY
        private var at = 0
        /** The height the chunk starts at. */
        @JvmField var minY = 0
        /** The runs of the current column: the height each starts at, one more for where the last ends, and its voxel. */
        @JvmField val starts = IntArray(MAX + 1)
        @JvmField val voxels = IntArray(MAX)
        @JvmField var count = 0
        /** The height the current column ends below. */
        val top: Int get() = starts[count]

        fun start(chunk: ByteArray) {
            packed = chunk
            minY = (chunk[0].toInt() shl 8) or (chunk[1].toInt() and 0xFF)
            at = 2
        }

        fun next() {
            count = 0
            var shift = 0
            while (true) {
                val byte = packed[at++].toInt()
                count = count or (byte and 127 shl shift)
                shift += 7
                if (byte >= 0) break
            }
            var y = minY
            for (run in 0 until count) {
                starts[run] = y
                y += (packed[at++].toInt() and 0xFF) + 1
                voxels[run] = packed[at++].toInt() and 0xFF
            }
            starts[count] = y
        }

        companion object {
            /** More layers, and so more runs, than any world is high. */
            const val MAX = 4096
        }
    }
}

/**
 * Scans a [PackedChunk] into a tile of the flat map, as [ChunkScanner] does with one the game has loaded.
 * Plants, which are not in a packed chunk, are missing from it.
 */
class PackedScanner : ColumnSource {
    private val runs = PackedChunk.Runs()
    private var run = 0
    private var underground = false

    override val minY: Int get() = runs.minY

    fun scan(packed: ByteArray, tile: MapTile, view: Int) {
        tile.view = view
        if (packed.isEmpty()) {
            tile.columns.fill(Column.EMPTY)
            return
        }
        underground = view != Column.SURFACE
        runs.start(packed)
        for (index in 0 until 256) {
            runs.next()
            run = (runs.count - 1).coerceAtLeast(0)
            tile.columns[index] = if (underground) Column.underground(this, view + ChunkScanner.UNDERGROUND_START)
            else Column.surface(this, runs.top - 1)
        }
    }

    /** The voxel at [y]. A scan goes down block by block, so the run is found next to the last one. */
    private fun voxel(y: Int): Int {
        if (y < runs.minY || y >= runs.top) return Voxel.AIR
        while (runs.starts[run] > y) run--
        while (runs.starts[run + 1] <= y) run++
        return runs.voxels[run]
    }

    override fun color(y: Int): Int {
        val voxel = voxel(y)
        return if (underground && Voxel.kind(voxel) == Voxel.TREASURE) Column.STONE_COLOR else Voxel.color(voxel)
    }

    override fun fluid(y: Int): Int {
        val voxel = voxel(y)
        return if (Voxel.kind(voxel) == Voxel.FLUID) Voxel.color(voxel) else 0
    }

    override fun solid(y: Int): Boolean {
        val voxel = voxel(y)
        return !Voxel.open(voxel) && Voxel.kind(voxel) != Voxel.FLUID && !(underground && Voxel.isChest(voxel))
    }

    override fun roof(y: Int): Boolean = solid(y)
}
