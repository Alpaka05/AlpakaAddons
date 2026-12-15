package net.alpaka.addons.features.minimap

import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.AlpakaKeyBinds
import net.alpaka.addons.client.AlpakaKeyCategory
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.waypoints.Islands
import net.alpaka.addons.utils.DungeonState
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.util.Mth
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.chunk.LevelChunk
import net.minecraft.world.level.chunk.status.ChunkStatus

/**
 * Island Minimap: a map of the island around the player, drawn from the chunks the game has
 * loaded, the way a vanilla map colors them.
 *
 * Only terrain and the player's own markers are on it: no entities, no other players, no mobs.
 * Everything comes from blocks the client already has.
 *
 * The work is spread out so a frame never pays for it: a chunk is scanned when it arrives and a
 * column when a block in it changes ([ScanQueue]), a little each tick within [BUDGET_NANOS],
 * nearest first; what changed goes into the ring texture ([MapTexture]) once per frame, a bounded
 * number of tiles at a time. Drawing the map is then one quad. What the map knows is capped by
 * the ring ([TileRing]) and forgotten on every change of island, and the texture is given back
 * whenever the map is off.
 *
 * Not in dungeons, where the Dungeon Map shows the floor.
 */
object IslandMinimap {
    @JvmField var MAP_KEY: KeyMapping? = null
    @JvmField var ZOOM_KEY: KeyMapping? = null

    /** What the map knows of the island; read by the HUD and the full map. */
    @JvmField val ring = TileRing()

    private val queue = ScanQueue()
    private val scanner = ChunkScanner()
    private val chooser = ViewChooser()

    /** For the screenshot tour, which has no SkyBlock scoreboard: runs the map in singleplayer. */
    @JvmField var devForce = false

    private var active = false
    private var level: ClientLevel? = null
    private var island: String? = null
    private var ticks = 0
    private var zone: String? = null

    /** How long a tick may spend scanning: a millisecond, about 2% of the tick. */
    private const val BUDGET_NANOS = 1_000_000L
    /** And at most this many whole chunks, however fast they go. */
    private const val MAX_CHUNKS_PER_TICK = 48
    /** How many changed tiles go into the texture each frame. */
    private const val UPLOADS_PER_FRAME = 64
    /** How often the roof over the player is looked at, in ticks. */
    private const val ROOF_EVERY = 4
    /** The roof is looked for over the player and this many blocks to each side. */
    private const val ROOF_SPREAD = 3
    /** How many of the five places looked at must be under a roof for the map to go underground. */
    private const val ROOF_NEEDED = 4

    @JvmStatic
    fun register() {
        MAP_KEY = key("key.alpaka.island_minimap")
        ZOOM_KEY = key("key.alpaka.island_minimap_zoom")
        ClientChunkEvents.CHUNK_LOAD.register { loaded, chunk -> chunkLoaded(loaded, chunk) }
        ClientChunkEvents.CHUNK_UNLOAD.register { unloaded, chunk ->
            if (active && unloaded === level) queue.removeChunk(ScanQueue.key(chunk.pos.x(), chunk.pos.z()))
        }
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
    }

    /** Unbound until the player picks a key, like every key of the mod. */
    private fun key(name: String): KeyMapping = AlpakaKeyBinds.register(
        KeyMapping(name, InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.value, AlpakaKeyCategory.CATEGORY))

    private fun pressed(key: KeyMapping?): Boolean {
        var pressed = false
        while (key != null && key.consumeClick()) pressed = true
        return pressed
    }

    /** Whether the map is running: switched on, on a SkyBlock island that is not a dungeon. */
    @JvmStatic
    fun isActive(): Boolean = active

    /** The view the map shows: [Column.SURFACE], or the height of the feet it was taken at underground. */
    @JvmStatic
    fun view(): Int = chooser.view

    /** The line under the map: the island and the zone the sidebar names. */
    @JvmStatic
    fun location(): String? = MapLocation.label(Islands.current().takeIf { Islands.isKnown() }, zone)

    /** Draws what changed into the texture; called while drawing, at most [UPLOADS_PER_FRAME] tiles a frame. */
    @JvmStatic
    fun upload() {
        if (active) MapTexture.upload(ring, UPLOADS_PER_FRAME)
    }

    /** A block changed in [changed]: its column is scanned again (from the block-update hook). */
    @JvmStatic
    fun blockChanged(changed: ClientLevel, pos: BlockPos) {
        if (!active || changed !== level) return
        if (ring.get(pos.x shr 4, pos.z shr 4) != null) queue.addColumn(pos.x, pos.z)
    }

    private fun chunkLoaded(loaded: ClientLevel, chunk: LevelChunk) {
        if (active && loaded === level) queue.addChunk(chunk.pos.x(), chunk.pos.z())
    }

    private fun tick(mc: Minecraft) {
        // Drained while switched off too, so a press from then does nothing once it is on.
        val open = pressed(MAP_KEY)
        val zoom = pressed(ZOOM_KEY)
        val cfg = AlpakaConfig.instance
        val player = mc.player
        val current = mc.level
        if (!cfg.islandMinimapEnabled || player == null || current == null ||
            !(devForce || SkyblockUtils.isOnSkyblock()) || DungeonState.inDungeon()) {
            if (active) stop()
            return
        }
        ticks++
        Islands.refresh(mc, ticks % 10 == 0)
        // A known island that turns into another without a new world is a new island all the same.
        val name = Islands.current().takeIf { Islands.isKnown() && it != Islands.EVERYWHERE }
        if (!active || current !== level || name != null && island != null && name != island) start(current, player)
        if (name != null) island = name
        if (ticks % 10 == 0 && cfg.islandMinimapLocation) zone = MapLocation.zone(SkyblockUtils.getSidebarLines())

        if (mc.gui.screen() == null) {
            if (open) mc.gui.setScreen(IslandMapScreen(null))
            if (zoom) {
                cfg.islandMinimapZoom = MapGeometry.nextZoom(cfg.islandMinimapZoom)
                AlpakaConfig.save()
            }
        }
        if (ticks % ROOF_EVERY == 0) chooseView(current, player, false)
        work(current, player)
    }

    /** Starts over on a new island or in a new world: nothing of the last one is kept. */
    private fun start(current: ClientLevel, player: Player) {
        active = true
        level = current
        island = null
        zone = null
        ring.clear()
        queue.clear()
        MapTexture.clear()
        chooser.reset()
        chooseView(current, player, true)
    }

    private fun stop() {
        active = false
        level = null
        island = null
        zone = null
        ring.clear()
        queue.clear()
        chooser.reset()
        scanner.release()
        MapTexture.release()
    }

    /**
     * Looks at the roof over the player and switches between the sky and the underground view
     * when [ViewChooser] says so. Going under or out from under a roof forgets the map, which was
     * of the other view; a new height underground scans the loaded chunks again, nearest first,
     * while the old picture stays until each is done.
     */
    private fun chooseView(current: ClientLevel, player: Player, fresh: Boolean) {
        val feet = Mth.floor(player.y)
        val roofed = AlpakaConfig.instance.islandMinimapUnderground && roofed(current, player, feet + 1)
        val before = chooser.view
        if (!chooser.update(roofed, feet, ticks) && !fresh) return
        if (fresh || (before == Column.SURFACE) != (chooser.view == Column.SURFACE)) {
            if (!fresh) {
                ring.clear()
                queue.clear()
                MapTexture.clear()
            }
            sweep(current, player)
        } else {
            val loaded = ArrayList<MapTile>()
            ring.forEach { if (chunkAt(current, it.chunkX, it.chunkZ) != null) loaded.add(it) }
            for (tile in loaded) queue.addChunk(tile.chunkX, tile.chunkZ)
        }
    }

    /** Whether most of the places around the player are under a roof (see [Column.roofed]). */
    private fun roofed(current: ClientLevel, player: Player, headY: Int): Boolean {
        val x = Mth.floor(player.x)
        val z = Mth.floor(player.z)
        var covered = 0
        for (i in 0 until 5) {
            val sx = x + if (i == 1) ROOF_SPREAD else if (i == 2) -ROOF_SPREAD else 0
            val sz = z + if (i == 3) ROOF_SPREAD else if (i == 4) -ROOF_SPREAD else 0
            val chunk = chunkAt(current, sx shr 4, sz shr 4) ?: continue
            scanner.chunk(chunk)
            scanner.column(sx and 15, sz and 15)
            if (Column.roofed(scanner, headY, scanner.top - headY)) covered++
        }
        scanner.release()
        return covered >= ROOF_NEEDED
    }

    /** Queues every chunk the game holds around the player: those loaded before the map started. */
    private fun sweep(current: ClientLevel, player: Player) {
        val reach = Minecraft.getInstance().options.renderDistance().get() + 3
        val cx = Mth.floor(player.x) shr 4
        val cz = Mth.floor(player.z) shr 4
        for (x in cx - reach..cx + reach) for (z in cz - reach..cz + reach) {
            if (chunkAt(current, x, z) != null) queue.addChunk(x, z)
        }
    }

    private fun chunkAt(current: ClientLevel, chunkX: Int, chunkZ: Int): LevelChunk? =
        current.chunkSource.getChunk(chunkX, chunkZ, ChunkStatus.FULL, false)

    /** Scans what is queued, changed columns first, then whole chunks nearest first, within the budget. */
    private fun work(current: ClientLevel, player: Player) {
        if (queue.isEmpty()) return
        val deadline = System.nanoTime() + BUDGET_NANOS
        for ((key, mask) in queue.takeColumns()) {
            val chunkX = ScanQueue.keyX(key)
            val chunkZ = ScanQueue.keyZ(key)
            val tile = ring.get(chunkX, chunkZ) ?: continue
            val chunk = chunkAt(current, chunkX, chunkZ) ?: continue
            scanner.scan(chunk, tile, mask)
            ring.changed(chunkX, chunkZ)
        }
        val px = Mth.floor(player.x) shr 4
        val pz = Mth.floor(player.z) shr 4
        val view = chooser.view
        var done = 0
        while (done < MAX_CHUNKS_PER_TICK && System.nanoTime() < deadline) {
            val key = queue.pollNearest(px, pz)
            if (key == ScanQueue.NONE) break
            val chunkX = ScanQueue.keyX(key)
            val chunkZ = ScanQueue.keyZ(key)
            val chunk = chunkAt(current, chunkX, chunkZ) ?: continue
            scanner.scan(chunk, ring.claim(chunkX, chunkZ), view)
            ring.changed(chunkX, chunkZ)
            done++
        }
    }
}
