package net.alpaka.addons.features.dungeonmap

import com.google.gson.JsonParser
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.level.block.Block
import java.io.InputStreamReader
import java.util.IdentityHashMap

/** A room as the table knows it: its name, Odin's room type, its secrets, and how many cells it spans. */
data class RoomInfo(val name: String, val type: String, val secrets: Int, val cells: Int = 1) {
    /** Rooms whose name says nothing the map's color does not already say. */
    val plain get() = type == "ENTRANCE" || type == "BLOOD" || type == "FAIRY"
}

/**
 * Which room stands in each 32-block cell of the dungeon, read from the loaded world, and how many
 * of its secrets have been found.
 *
 * A room is recognized by its center column: the blocks from y 140 down to the floor, hashed, give
 * a "core" that the room table maps to the room (a room whose center changes, like a puzzle being
 * solved, has several). The table and the hash are adapted from Odin (BSD-3, see CREDITS.md).
 *
 * Found secrets come off the action bar, which shows "3/5 Secrets" for the room the player stands
 * in, and a green checkmark on the map means all of them. Only the world and messages the client
 * already has are read; nothing is sent.
 */
object DungeonRooms {
    private const val CELLS = 36
    /** No room reaches higher. */
    private const val HIGHEST = 160
    /** The action bar may go on showing the last room's count for this long. */
    private const val STALE_TICKS = 30
    private val ROOM_SECRETS = Regex("(\\d+)/(\\d+) Secrets")

    private val table: Map<Int, RoomInfo> by lazy { loadTable() }
    private val cells = arrayOfNulls<RoomInfo>(CELLS)
    private val roofs = IntArray(CELLS)
    private val found = HashMap<String, Int>()
    private var current: RoomInfo? = null
    private var skipNext = false
    private var lastTotal = -1
    /** The last count the action bar showed, for whichever room. */
    private var lastShown: Pair<Int, Int>? = null
    /** What it showed when the player came into [current], and how long ago that was. */
    private var shownBefore: Pair<Int, Int>? = null
    private var ticksInRoom = 0
    /** The room whose count the action bar has shown since the player came into it. */
    private var heard: RoomInfo? = null
    /**
     * Block ids as strings. Cells without a room (the corners of a small floor) are scanned again
     * every second all run, 129 blocks each; a block's id never changes, so it is spelled out once.
     */
    private val blockIds = IdentityHashMap<Block, String>()

    /** The recognized room the player is standing in or over, for the map's header. */
    var here: RoomInfo? = null
        private set

    /** Changes whenever a room is recognized or a count changes, so labels are rebuilt. */
    var revision = 0
        private set

    /** The room in world cell [cell] (x + 6 * z, from the dungeon's north-west corner), once known. */
    fun room(cell: Int): RoomInfo? = cells.getOrNull(cell)

    fun found(room: RoomInfo): Int? = found[room.name]

    /** Whether [found] is up to date: a teammate may have found more in [room] while the player was elsewhere. */
    fun isFresh(room: RoomInfo) = heard === room

    /** The recognized room over this block, or null. */
    fun roomAt(blockX: Int, blockZ: Int): RoomInfo? {
        val x = (blockX + 201) shr 5
        val z = (blockZ + 201) shr 5
        return if (x in 0..5 && z in 0..5) cells[x + z * 6] else null
    }

    /** The cells recognized as [room] so far; it is complete once there are [RoomInfo.cells] of them. */
    fun cellsOf(room: RoomInfo): List<Int> = cells.indices.filter { cells[it] === room }

    /** The height of the roof over [cell]'s center, 0 while nothing is recognized there. */
    fun roof(cell: Int): Int = roofs[cell]

    /** Every room the table knows, once each. */
    fun known(): Collection<RoomInfo> = table.values.distinct()

    /** Whether the player is up on the roof over their cell rather than in its room. */
    fun onRoof(player: Player): Boolean {
        val x = (player.blockX + 201) shr 5
        val z = (player.blockZ + 201) shr 5
        return x in 0..5 && z in 0..5 && player.blockY > roofs[x + z * 6] - 10
    }

    /** The room table, by core. Several cores lead to the same room. */
    fun loadTable(): Map<Int, RoomInfo> {
        val stream = DungeonRooms::class.java.classLoader.getResourceAsStream("assets/alpaka/dungeonmap/rooms.json")
            ?: return emptyMap()
        val result = HashMap<Int, RoomInfo>()
        stream.use {
            val rooms = JsonParser.parseReader(InputStreamReader(it, Charsets.UTF_8)).asJsonObject.getAsJsonArray("rooms")
            for (element in rooms) {
                val room = element.asJsonObject
                val info = RoomInfo(room.get("name").asString, room.get("type").asString, room.get("secrets").asInt,
                    room.get("cells").asInt)
                for (core in room.getAsJsonArray("cores")) result[core.asInt] = info
            }
        }
        return result
    }

    /** Reads the center column of every cell not recognized yet whose chunk has arrived. */
    fun scan(level: Level) {
        val pos = BlockPos.MutableBlockPos()
        for (cell in 0 until CELLS) {
            if (cells[cell] != null) continue
            val x = cellCenter(cell % 6)
            val z = cellCenter(cell / 6)
            // The client level claims to have every chunk; its chunk cache knows which arrived.
            // Looked up once for the column rather than once per block of it; inside the build height
            // the chunk answers exactly what the level would.
            val chunk = level.chunkSource.getChunk(x shr 4, z shr 4, ChunkStatus.FULL, false) ?: continue
            val block = { y: Int ->
                val block = chunk.getBlockState(pos.set(x, y, z)).block
                blockIds.getOrPut(block) { BuiltInRegistries.BLOCK.getKey(block).toString() }
            }
            val (core, roof) = core(block)
            recognize(cell, table[core] ?: continue, highRoof(block) ?: roof)
        }
    }

    internal fun recognize(cell: Int, room: RoomInfo, roof: Int) {
        cells[cell] = room
        roofs[cell] = roof
        revision++
    }

    /**
     * Odin's core: [block] gives the block id at a height. Air above the roof counts as "0" per
     * layer, then every block down to the floor is written out except chests and oak planks (which
     * differ between copies of a room), and once two layers of bedrock lie below y 69 the rest is
     * padded. Returns the hash and the roof height.
     */
    fun core(block: (Int) -> String): Pair<Int, Int> {
        val column = StringBuilder(1024)
        var roof = 0
        var bedrock = 0
        for (y in 140 downTo 12) {
            val id = block(y)
            val air = isAir(id)
            if (roof == 0) {
                if (air || id == "minecraft:gold_block") {
                    column.append('0')
                    continue
                }
                roof = y
            }
            if (air && bedrock >= 2 && y < 69) {
                repeat(y - 11) { column.append('0') }
                break
            }
            if (id == "minecraft:bedrock") bedrock++
            else {
                bedrock = 0
                if (id == "minecraft:oak_planks" || id == "minecraft:trapped_chest" || id == "minecraft:chest") continue
            }
            // Block.toString() in 26.2, which is what the cores were hashed from.
            column.append("Block{").append(id).append('}')
        }
        return column.toString().hashCode() to roof
    }

    /** The roof of a room that reaches above the part [core] looks at (Supertall), or null. */
    fun highRoof(block: (Int) -> String): Int? =
        (HIGHEST downTo 141).firstOrNull { y -> block(y).let { !isAir(it) && it != "minecraft:gold_block" } }

    private fun isAir(id: String) = id == "minecraft:air" || id == "minecraft:cave_air" || id == "minecraft:void_air"

    /** World cell index 0..5 to the block at that cell's center; cell 0 spans -200 to -170. */
    fun cellCenter(index: Int) = -185 + 32 * index

    /** Follows which room the player is in, the way Odin does, so action bar counts go to it. */
    fun track(player: Player) = track(player.blockX, player.blockY, player.blockZ)

    internal fun track(blockX: Int, blockY: Int, blockZ: Int) {
        val x = (blockX + 201) shr 5
        val z = (blockZ + 201) shr 5
        val cell = x + z * 6
        val room = if (x in 0..5 && z in 0..5) cells[cell] else null
        if (room !== here) heard = null
        here = room
        ticksInRoom++
        if (room == null) return
        // Walking over a room's roof is not being in it.
        if (room === current || blockY > roofs[cell] - 10) return
        current = room
        skipNext = true
        shownBefore = lastShown
        ticksInRoom = 0
    }

    /**
     * Right after entering a room the action bar may still show the last room's count; one with the
     * same total as before is skipped then, and so is every repetition of the last room's in the
     * first [STALE_TICKS]: taking "3/3" along would finish the next room of three secrets for good.
     * A count is only taken if its total matches the room's, and only upwards, since secrets cannot
     * be lost. While the player is somewhere that has not been recognized yet, it is nobody's.
     */
    fun onActionBar(text: String) {
        val match = ROOM_SECRETS.find(text) ?: return
        val total = match.groupValues[2].toIntOrNull() ?: return
        val count = match.groupValues[1].toIntOrNull() ?: return
        val sameTotal = total == lastTotal
        lastTotal = total
        lastShown = count to total
        if (skipNext && sameTotal) {
            skipNext = false
            return
        }
        skipNext = false
        if (here == null || ticksInRoom < STALE_TICKS && lastShown == shownBefore) return
        val room = current ?: return
        if (room.secrets != total) return
        heard = room
        if ((found[room.name] ?: -1) >= count) return
        found[room.name] = count
        revision++
    }

    /** A green checkmark: every secret of [room] has been found. */
    fun complete(room: RoomInfo) {
        if (room.secrets > 0 && found[room.name] != room.secrets) {
            found[room.name] = room.secrets
            revision++
        }
    }

    fun reset() {
        cells.fill(null)
        roofs.fill(0)
        found.clear()
        current = null
        here = null
        skipNext = false
        lastTotal = -1
        lastShown = null
        shownBefore = null
        heard = null
        revision++
    }
}
