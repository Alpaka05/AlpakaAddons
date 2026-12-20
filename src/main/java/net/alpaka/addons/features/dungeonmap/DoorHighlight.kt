package net.alpaka.addons.features.dungeonmap

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.blockoverlay.BlockOverlayRenderTypes
import net.alpaka.addons.features.slayer.SlayerDropTracker
import net.alpaka.addons.utils.AlpakaPerf
import net.alpaka.addons.utils.DungeonState
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import java.util.Locale

/**
 * Wither and blood doors during the clear: red while nobody has the key, green once the team has
 * one. A door is drawn until its blocks are gone.
 *
 * Which doors are wither or blood doors comes from the Magical Map, which draws them black and
 * red between two rooms; whether the team holds a key comes from the chat. Fill and outline are
 * drawn through walls, so the next door can be found from anywhere in the room.
 *
 * `/alpakadebug doors` prints what the feature reads, for a door that is not marked.
 */
object DoorHighlight {
    /** A door between two cells, by its block in the middle of the doorway at floor height. */
    class Door(val x: Int, val z: Int, val blood: Boolean)

    /** The gap between two neighbouring cells: its middle on the map, and the doorway's middle in the world. */
    internal class Gap(val px: Int, val py: Int, val worldX: Int, val worldZ: Int)

    /**
     * What a door's blocks have shown so far. A door counts as opened once it was seen closed and
     * then stayed empty for [OPEN_CHECKS] checks in a row: a single read of air, or a door the map
     * places where there never was one, does not drop it for the rest of the run.
     */
    internal class Watch {
        var closedSeen = false
            private set
        private var emptyChecks = 0

        /** One look at the loaded doorway; true once the door has been opened. */
        fun update(empty: Boolean): Boolean {
            if (!empty) {
                closedSeen = true
                emptyChecks = 0
                return false
            }
            return closedSeen && ++emptyChecks >= OPEN_CHECKS
        }
    }

    // "[MVP+] Name has obtained Wither Key!", "A Wither Key was picked up!", "Name opened a WITHER door!"
    private val KEY = Regex("""^(?:(?:\[[^\]]+] )?\w{1,16} has obtained|A) (Wither|Blood) Key(?: was picked up)?!?$""")
    private val WITHER_OPENED = Regex("""^(?:\[[^\]]+] )?\w{1,16} opened a WITHER door!$""")
    private const val BLOOD_OPENED = "The BLOOD DOOR has been opened!"
    private const val FLOOR = 69
    private const val LINE_WIDTH = 3.5f
    private const val WITHER_INK = 119
    private const val BLOOD_INK = 18
    /** Pixels of a 3x3 sample that must show a door's color; one stray pixel is no door. */
    private const val MIN_HITS = 2
    private const val OPEN_CHECKS = 2

    var doors: List<Door> = emptyList()
        private set
    var witherKeys = 0
        private set
    var bloodKey = false
        private set
    private var mapRevision = -1
    /** Doors seen open, so a map that still draws one does not bring it back. */
    private val opened = HashSet<Long>()
    private val watches = HashMap<Long, Watch>()
    private var ticks = 0

    @JvmStatic
    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
        ClientReceiveMessageEvents.GAME.register { message, overlay -> onGameMessage(message, overlay) }
        // A key or door line another mod hides still counts. Fabric hands a line to one of the two, never both.
        ClientReceiveMessageEvents.GAME_CANCELED.register { message, overlay -> onGameMessage(message, overlay) }
        LevelRenderEvents.COLLECT_SUBMITS.register { context ->
            // Every frame everywhere; nothing to time without a door.
            if (doors.isEmpty()) return@register
            val t = AlpakaPerf.begin(AlpakaPerf.Section.LEVEL_OVERLAYS)
            try {
                submit(context)
            } finally {
                AlpakaPerf.end(AlpakaPerf.Section.LEVEL_OVERLAYS, t)
            }
        }
    }

    private fun onGameMessage(message: Component, overlay: Boolean) {
        if (!overlay && AlpakaConfig.instance.dungeonDoorHighlight && DungeonState.inDungeon() && !inBossRoom()) {
            onChat(SkyblockUtils.cleanColor(message.string))
        }
    }

    /**
     * The chat's boss line, or where the player stands for one who rejoined mid-boss and missed it,
     * as the solvers decide it. Named in full: this package has a DungeonRooms of its own.
     */
    private fun inBossRoom(): Boolean = net.alpaka.addons.features.dungeon.room.DungeonRooms.inBossRoom()

    internal fun onChat(text: String) {
        val line = text.trim()
        val key = KEY.matchEntire(line)
        when {
            key != null -> if (key.groupValues[1] == "Wither") witherKeys++ else bloodKey = true
            WITHER_OPENED.matches(line) -> witherKeys = (witherKeys - 1).coerceAtLeast(0)
            line == BLOOD_OPENED -> bloodKey = false
        }
    }

    private fun tick(mc: Minecraft) {
        val active = AlpakaConfig.instance.dungeonDoorHighlight && DungeonState.inDungeon() &&
            !inBossRoom() && SkyblockUtils.isOnSkyblock()
        if (!active || mc.level == null) {
            if (doors.isNotEmpty()) doors = emptyList()
            mapRevision = -1
            return
        }
        // The doors change with the map; their blocks are checked twice a second.
        val snapshot = DungeonMapFeature.snapshot
        if (snapshot.revision != mapRevision) {
            mapRevision = snapshot.revision
            doors = find(snapshot.colors, DungeonMapFeature.calibration).filter { BlockPos.asLong(it.x, 0, it.z) !in opened }
        }
        if (++ticks % 10 != 0 || doors.isEmpty()) return
        val level = mc.level ?: return
        val pos = BlockPos.MutableBlockPos()
        doors = doors.filter { door ->
            // An unloaded door is kept for later.
            if (!level.chunkSource.hasChunk(door.x shr 4, door.z shr 4)) return@filter true
            val key = BlockPos.asLong(door.x, 0, door.z)
            val open = watches.getOrPut(key, ::Watch).update(doorwayEmpty(level, door.x, door.z, pos))
            if (open) opened += key
            !open
        }
    }

    /**
     * Whether the doorway's middle column is air at head and chest height. Those two blocks are
     * inside the door whether it starts at the floor or one block above it, and free once it opened.
     */
    private fun doorwayEmpty(level: ClientLevel, x: Int, z: Int, pos: BlockPos.MutableBlockPos): Boolean =
        level.getBlockState(pos.set(x, FLOOR + 1, z)).isAir && level.getBlockState(pos.set(x, FLOOR + 2, z)).isAir

    /**
     * The wither and blood doors on the map: a gap between two neighbouring cells that Hypixel drew
     * black (119) or blood red (18). The 3x3 pixels around the gap's middle are read rather than
     * the middle alone, so a grid a pixel off still finds the door; all of them lie inside the gap.
     */
    internal fun find(colors: ByteArray?, calibration: DungeonMapCalibration): List<Door> {
        if (colors == null || !calibration.ready) return emptyList()
        val result = ArrayList<Door>()
        for (gap in gaps(calibration)) {
            when (doorInk(sample(colors, gap))) {
                WITHER_INK -> result += Door(gap.worldX, gap.worldZ, false)
                BLOOD_INK -> result += Door(gap.worldX, gap.worldZ, true)
            }
        }
        return result
    }

    /** Every gap of the 6x6 room grid, on the map and in the world. */
    internal fun gaps(calibration: DungeonMapCalibration): List<Gap> {
        val result = ArrayList<Gap>(60)
        for (z in 0 until 6) for (x in 0 until 6) {
            val worldX = DungeonRooms.cellCenter(x)
            val worldZ = DungeonRooms.cellCenter(z)
            if (x < 5) {
                val px = (calibration.cellX(x) + calibration.cellX(x + 1)) / 2f
                result += Gap(px.toInt(), calibration.cellY(z).toInt(), worldX + 16, worldZ)
            }
            if (z < 5) {
                val py = (calibration.cellY(z) + calibration.cellY(z + 1)) / 2f
                result += Gap(calibration.cellX(x).toInt(), py.toInt(), worldX, worldZ + 16)
            }
        }
        return result
    }

    /** The 3x3 map colors around a gap's middle, row by row; -1 off the map. */
    internal fun sample(colors: ByteArray, gap: Gap): IntArray = IntArray(9) { i ->
        val x = gap.px + i % 3 - 1
        val y = gap.py + i / 3 - 1
        if (x !in 0 until DungeonMapPixels.SIDE || y !in 0 until DungeonMapPixels.SIDE) -1
        else colors[y * DungeonMapPixels.SIDE + x].toInt() and 255
    }

    /** The door color most of a sample shows, if at least [MIN_HITS] pixels show it; otherwise 0. */
    internal fun doorInk(sample: IntArray): Int {
        val wither = sample.count { it == WITHER_INK }
        val blood = sample.count { it == BLOOD_INK }
        return when {
            wither >= MIN_HITS && wither >= blood -> WITHER_INK
            blood >= MIN_HITS -> BLOOD_INK
            else -> 0
        }
    }

    private fun submit(context: LevelRenderContext) {
        val shown = doors
        if (shown.isEmpty()) return
        val cfg = AlpakaConfig.instance
        val camera = context.levelState().cameraRenderState.pos
        val camX = camera.x
        val camY = camera.y
        val camZ = camera.z
        val colors = shown.map { if (if (it.blood) bloodKey else witherKeys > 0) cfg.dungeonDoorOpenableColor else cfg.dungeonDoorLockedColor }
        val poseStack = context.poseStack()
        val out = context.submitNodeCollector()
        out.submitCustomGeometry(poseStack, BlockOverlayRenderTypes.noDepthQuads()) { pose, buffer ->
            shown.forEachIndexed { i, door -> box(door, camX, camY, camZ) { x0, y0, z0, x1, y1, z1 -> fill(buffer, pose, colors[i], x0, y0, z0, x1, y1, z1) } }
        }
        out.submitCustomGeometry(poseStack, BlockOverlayRenderTypes.noDepthLines()) { pose, buffer ->
            shown.forEachIndexed { i, door ->
                val opaque = colors[i] or (0xFF shl 24)
                box(door, camX, camY, camZ) { x0, y0, z0, x1, y1, z1 -> edges(buffer, pose, opaque, x0, y0, z0, x1, y1, z1) }
            }
        }
    }

    /**
     * The door's 3x4x3 blocks, just outside their faces, relative to the camera. Taken relative in
     * double precision first: far from the origin a float cannot hold a block position finely.
     */
    private inline fun box(door: Door, camX: Double, camY: Double, camZ: Double,
                           draw: (Float, Float, Float, Float, Float, Float) -> Unit) {
        val grow = 0.002
        draw((door.x - 1 - grow - camX).toFloat(), (FLOOR - grow - camY).toFloat(), (door.z - 1 - grow - camZ).toFloat(),
            (door.x + 2 + grow - camX).toFloat(), (FLOOR + 4 + grow - camY).toFloat(), (door.z + 2 + grow - camZ).toFloat())
    }

    private fun fill(buffer: VertexConsumer, pose: PoseStack.Pose, argb: Int,
                     x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float) {
        // The see-through quad type does not cull faces, so one winding per side is enough.
        quad(buffer, pose, argb, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1)
        quad(buffer, pose, argb, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0)
        quad(buffer, pose, argb, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0)
        quad(buffer, pose, argb, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1)
        quad(buffer, pose, argb, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0)
        quad(buffer, pose, argb, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1)
    }

    private fun quad(buffer: VertexConsumer, pose: PoseStack.Pose, argb: Int,
                     ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float,
                     cx: Float, cy: Float, cz: Float, dx: Float, dy: Float, dz: Float) {
        buffer.addVertex(pose, ax, ay, az).setColor(argb)
        buffer.addVertex(pose, bx, by, bz).setColor(argb)
        buffer.addVertex(pose, cx, cy, cz).setColor(argb)
        buffer.addVertex(pose, dx, dy, dz).setColor(argb)
    }

    private fun edges(buffer: VertexConsumer, pose: PoseStack.Pose, argb: Int,
                      x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float) {
        for (y in floatArrayOf(y0, y1)) {
            line(buffer, pose, argb, x0, y, z0, x1, y, z0)
            line(buffer, pose, argb, x0, y, z1, x1, y, z1)
            line(buffer, pose, argb, x0, y, z0, x0, y, z1)
            line(buffer, pose, argb, x1, y, z0, x1, y, z1)
        }
        for (x in floatArrayOf(x0, x1)) for (z in floatArrayOf(z0, z1)) line(buffer, pose, argb, x, y0, z, x, y1, z)
    }

    /** One line; the line shader needs its direction as the normal and a width on every vertex. */
    private fun line(buffer: VertexConsumer, pose: PoseStack.Pose, argb: Int,
                     x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float) {
        var nx = x1 - x0
        var ny = y1 - y0
        var nz = z1 - z0
        val length = Math.sqrt((nx * nx + ny * ny + nz * nz).toDouble()).toFloat()
        nx /= length
        ny /= length
        nz /= length
        buffer.addVertex(pose, x0, y0, z0).setColor(argb).setNormal(pose, nx, ny, nz).setLineWidth(LINE_WIDTH)
        buffer.addVertex(pose, x1, y1, z1).setColor(argb).setNormal(pose, nx, ny, nz).setLineWidth(LINE_WIDTH)
    }

    @JvmStatic
    fun reset() {
        doors = emptyList()
        witherKeys = 0
        bloodKey = false
        mapRevision = -1
        opened.clear()
        watches.clear()
    }

    /**
     * `/alpakadebug doors`: what the feature reads, in chat, and every gap of the grid in the log.
     * Worked out now, whether or not the option is on; it only reads the map and blocks.
     */
    @JvmStatic
    fun printDebug() {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        val level = mc.level ?: return
        val cfg = AlpakaConfig.instance
        say("§6--- Door Highlight ---")
        say("§7Option §f${yes(cfg.dungeonDoorHighlight)}§7 · SkyBlock §f${yes(SkyblockUtils.isOnSkyblock())}" +
            "§7 · floor §f${DungeonState.floor ?: "none"}§7 · boss room §f${yes(inBossRoom())}")
        val snapshot = DungeonMapFeature.snapshot
        val calibration = DungeonMapFeature.calibration
        val colors = snapshot.colors
        say("§7Map: " + if (colors == null) "§cnot read" else "§frevision ${snapshot.revision}")
        say("§7Grid: §f${calibration.describe()}")
        say("§7Keys: wither §f$witherKeys§7 · blood §f${yes(bloodKey)}")
        val found = find(colors, calibration)
        say("§7On the map §f${found.size}§7 · marked §f${doors.size}§7 · opened §f${opened.size}")
        val pos = BlockPos.MutableBlockPos()
        for (door in found) {
            val key = BlockPos.asLong(door.x, 0, door.z)
            val state = when {
                key in opened -> "§aopened"
                doors.any { it.x == door.x && it.z == door.z } -> "§cmarked"
                else -> "§enot marked yet"
            }
            val seen = if (watches[key]?.closedSeen == true) "seen closed" else "not seen closed"
            say("§7 ${if (door.blood) "Blood" else "Wither"} §f${door.x}, ${door.z}§7 · $state§7 · $seen · ${column(level, door.x, door.z, pos)}")
        }
        if (colors == null || !calibration.ready) return
        val gaps = gaps(calibration)
        // The gap the player stands nearest, pixel by pixel: what is read for the door in front of them.
        val near = gaps.minBy { (it.worldX - player.x) * (it.worldX - player.x) + (it.worldZ - player.z) * (it.worldZ - player.z) }
        say("§7Nearest gap §f${near.worldX}, ${near.worldZ}§7 at map §f${near.px}, ${near.py}§7: §f" +
            pixels(sample(colors, near)) + "§7 · " + column(level, near.worldX, near.worldZ, pos))
        AlpakaAddons.LOGGER.info("[door highlight] grid: {}", calibration.describe())
        for (gap in gaps) {
            AlpakaAddons.LOGGER.info("[door highlight] gap {}, {} at map {}, {}: {} | {}", gap.worldX, gap.worldZ,
                gap.px, gap.py, pixels(sample(colors, gap)), column(level, gap.worldX, gap.worldZ, pos))
        }
        say("§7All 60 gaps are in the log (\"[door highlight]\").")
    }

    private fun pixels(sample: IntArray) = sample.toList().chunked(3).joinToString(" / ") { it.joinToString(" ") }

    /** The doorway's middle column from the floor up, as block ids; "unloaded" before its chunk arrived. */
    private fun column(level: ClientLevel, x: Int, z: Int, pos: BlockPos.MutableBlockPos): String {
        if (!level.chunkSource.hasChunk(x shr 4, z shr 4)) return "unloaded"
        return (FLOOR until FLOOR + 4).joinToString(" ") { y ->
            BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos.set(x, y, z)).block).path
        }.let { String.format(Locale.ROOT, "y %d-%d: %s", FLOOR, FLOOR + 3, it) }
    }

    private fun yes(value: Boolean) = if (value) "yes" else "no"

    private fun say(text: String) = SlayerDropTracker.sendModMessage(text)
}
