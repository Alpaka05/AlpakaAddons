package net.alpaka.addons.features.minimap

import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.AlpakaKeyBinds
import net.alpaka.addons.client.AlpakaKeyCategory
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.waypoints.Islands
import net.alpaka.addons.utils.DungeonState
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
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
 * Only terrain, the player's own markers and, on the full map, the places of NPCs from a list
 * ([NpcLocations]) are on it: no entities, no other players, no mobs. The terrain comes from blocks
 * the client already has, and where it has none from a map of the island made beforehand ([KnownMaps]).
 *
 * The work is spread out so a frame never pays for it: a chunk is scanned when it arrives and a
 * column when a block in it changes ([ScanQueue]), a little each tick within [BUDGET_NANOS],
 * nearest first; what changed goes into the ring texture ([MapTexture]) once per frame, a bounded
 * number of tiles at a time. Drawing the map is then one quad. What the map knows is capped by
 * the ring ([TileRing]) and forgotten on every change of island, and the texture is given back
 * whenever the map is off. The full map in 3D ([IslandMapScreen]) has its own copy of the island,
 * [VoxelIsland], fed from here with the same chunks.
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
    private val packedScanner = PackedScanner()
    /** The island as it is known beforehand, once that is read. */
    private var land: KnownMaps.Island? = null
    /** Chunks that arrived and are not yet compared with what is known of the island. */
    private val unread = LinkedHashSet<Long>()
    /** The tick the island got its name in. */
    private var namedAt = 0
    private val chooser = ViewChooser()

    /** For the screenshot tour, which has no SkyBlock scoreboard: runs the map in singleplayer. */
    @JvmField var devForce = false

    private var active = false
    /** Whether the full map is open. */
    private var mapOpen = false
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
    /** How many chunks each tick are copied to be remembered, and how often what is new is saved, in ticks. */
    private const val REMEMBER_PER_TICK = 6
    /**
     * How long the island has to have had its name before its chunks are remembered, in ticks: the tab list
     * can name the last island for a moment after a change, and what is remembered under it would stay there.
     */
    private const val REMEMBER_AFTER = 100
    private const val SAVE_EVERY = 1200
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
            if (active && unloaded === level) {
                val key = ScanQueue.key(chunk.pos.x(), chunk.pos.z())
                if (land?.has(key) != true) queue.removeChunk(key)
                unread.remove(key)
                VoxelIsland.chunkUnloaded(chunk.pos.x(), chunk.pos.z())
            }
        }
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
        ClientLifecycleEvents.CLIENT_STOPPING.register { KnownMaps.stopping() }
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
        VoxelIsland.blockChanged(pos.x, pos.z)
        if (ring.get(pos.x shr 4, pos.z shr 4) != null) queue.addColumn(pos.x, pos.z)
    }

    private fun chunkLoaded(loaded: ClientLevel, chunk: LevelChunk) {
        if (!active || loaded !== level) return
        queue.addChunk(chunk.pos.x(), chunk.pos.z())
        unread.add(ScanQueue.key(chunk.pos.x(), chunk.pos.z()))
        VoxelIsland.chunkLoaded(chunk.pos.x(), chunk.pos.z())
    }

    /** The full map opened or closed. While it is open the 3D island is kept up to date underground too. */
    fun setMapOpen(open: Boolean) {
        mapOpen = open
        val current = level
        val player = Minecraft.getInstance().player
        val requeue = VoxelIsland.setOpen(open)
        if (!active || current == null || player == null) return
        if (open && !VoxelIsland.running()) startVoxels(current, player)
        else if (requeue) recut(current, player)
    }

    /** A frame of the full map in 3D: chunks go to it and come back faster than once a tick. */
    fun voxelFrame() {
        val player = Minecraft.getInstance().player ?: return
        if (active) VoxelIsland.work(Mth.floor(player.x) shr 4, Mth.floor(player.z) shr 4)
    }

    /** Keeps the 3D island going while the map is in 3D, or open, where a click turns it 3D. */
    private fun voxels(current: ClientLevel, player: Player) {
        val wanted = (AlpakaConfig.instance.islandMinimapFull3d || mapOpen) && !VoxelPicture.failed()
        if (!wanted) {
            VoxelIsland.stop()
            return
        }
        if (!VoxelIsland.running()) startVoxels(current, player)
        else if (mapOpen && VoxelIsland.drifted(Mth.floor(player.y))) recut(current, player)
        VoxelIsland.tick()
        VoxelIsland.work(Mth.floor(player.x) shr 4, Mth.floor(player.z) shr 4)
    }

    private fun startVoxels(current: ClientLevel, player: Player) {
        VoxelIsland.start(current, voxelCut(current, player), Mth.floor(player.y))
        sweep(current, player, VoxelIsland::chunkLoaded)
        land?.let(VoxelIsland::landKnown)
    }

    /** Underground, cuts the 3D island at the player's height; what is there stays until each chunk is done. */
    private fun recut(current: ClientLevel, player: Player) {
        VoxelIsland.cutAt(voxelCut(current, player), Mth.floor(player.y))
        sweep(current, player, VoxelIsland::chunkLoaded)
        land?.let(VoxelIsland::landKnown)
    }

    /** Where the 3D island is cut: nowhere from the sky, at the ceiling over the player underground. */
    private fun voxelCut(current: ClientLevel, player: Player): Int {
        if (chooser.view == Column.SURFACE) return Column.SURFACE
        val feet = Mth.floor(player.y)
        val x = Mth.floor(player.x)
        val z = Mth.floor(player.z)
        var ceiling = feet + 2
        chunkAt(current, x shr 4, z shr 4)?.let { chunk ->
            scanner.chunk(chunk)
            scanner.column(x and 15, z and 15)
            while (ceiling < feet + VoxelIsland.CEILING_REACH && !scanner.roof(ceiling)) ceiling++
            scanner.release()
        }
        return VoxelIsland.cutFor(feet, ceiling)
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
        if (name != null) {
            if (island == null) namedAt = ticks
            island = name
            if (land == null) KnownMaps.open(name)?.let(::landKnown)
        }
        remember(current)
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
        voxels(current, player)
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
        forgetLand()
        sweep(current, player) { x, z -> unread.add(ScanQueue.key(x, z)) }
        chooseView(current, player, true)
    }

    private fun forgetLand() {
        land = null
        unread.clear()
        KnownMaps.close()
    }

    /** What is known of the island beforehand has been read: all of it goes onto the map. */
    private fun landKnown(known: KnownMaps.Island) {
        land = known
        queueLand()
        if (VoxelIsland.running()) VoxelIsland.landKnown(known)
    }

    private fun queueLand() {
        for (key in land?.keys() ?: return) queue.addChunk(ScanQueue.keyX(key), ScanQueue.keyZ(key))
    }

    /** Compares the chunks that arrived with what is known of the island, a few each tick, and keeps what is new. */
    private fun remember(current: ClientLevel) {
        val known = land ?: return
        if (ticks % SAVE_EVERY == 0) KnownMaps.save()
        if (ticks - namedAt < REMEMBER_AFTER) return
        val waiting = unread.iterator()
        var left = REMEMBER_PER_TICK
        while (left > 0 && waiting.hasNext()) {
            val key = waiting.next()
            waiting.remove()
            val chunk = chunkAt(current, ScanQueue.keyX(key), ScanQueue.keyZ(key)) ?: continue
            val snapshot = VoxelSnapshot(chunk)
            MapWorker.execute { known.saw(key, PackedChunk.pack(snapshot.voxels())) }
            left--
        }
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
        forgetLand()
        MapTexture.release()
        VoxelIsland.stop()
    }

    /**
     * Looks at the roof over the player and switches between the sky and the underground view
     * when [ViewChooser] says so. Going under or out from under a roof forgets the map, which was
     * of the other view; a new height underground scans every chunk there is to read again, nearest first,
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
            sweep(current, player, queue::addChunk)
            queueLand()
            // Begun anew by [voxels], cut for the new view.
            VoxelIsland.stop()
        } else {
            val readable = ArrayList<MapTile>()
            ring.forEach {
                if (chunkAt(current, it.chunkX, it.chunkZ) != null || land?.has(ScanQueue.key(it.chunkX, it.chunkZ)) == true) readable.add(it)
            }
            for (tile in readable) queue.addChunk(tile.chunkX, tile.chunkZ)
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

    /** Hands [queue] every chunk the game holds around the player: those loaded before the map started. */
    private inline fun sweep(current: ClientLevel, player: Player, queue: (Int, Int) -> Unit) {
        val reach = Minecraft.getInstance().options.renderDistance().get() + 3
        val cx = Mth.floor(player.x) shr 4
        val cz = Mth.floor(player.z) shr 4
        for (x in cx - reach..cx + reach) for (z in cz - reach..cz + reach) {
            if (chunkAt(current, x, z) != null) queue(x, z)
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
            val chunk = chunkAt(current, chunkX, chunkZ)
            if (chunk != null) {
                scanner.scan(chunk, ring.claim(chunkX, chunkZ), view)
            } else {
                val packed = land?.get(key) ?: continue
                // Never in the place of something nearer, should the known land be larger than the ring.
                val there = ring.occupant(chunkX, chunkZ)
                if (there != null && (there.chunkX != chunkX || there.chunkZ != chunkZ) &&
                    ScanQueue.distanceSq(ScanQueue.key(there.chunkX, there.chunkZ), px, pz) <= ScanQueue.distanceSq(key, px, pz)) continue
                packedScanner.scan(packed, ring.claim(chunkX, chunkZ), view)
            }
            ring.changed(chunkX, chunkZ)
            done++
        }
    }
}
