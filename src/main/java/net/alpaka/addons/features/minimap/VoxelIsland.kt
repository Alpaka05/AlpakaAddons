package net.alpaka.addons.features.minimap

import net.alpaka.addons.AlpakaAddons
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.level.chunk.LevelChunk
import net.minecraft.world.level.chunk.status.ChunkStatus
import java.util.concurrent.ConcurrentLinkedQueue

/** A chunk of the 3D map: its rectangles, and the heights they lie between. */
class VoxelMesh(@JvmField val chunkX: Int, @JvmField val chunkZ: Int, @JvmField val quads: LongArray) {
    @JvmField val minY: Int = quads.minOfOrNull { VoxelQuad.y(it) } ?: 0
    @JvmField val maxY: Int = quads.maxOfOrNull {
        VoxelQuad.y(it) + if (VoxelQuad.face(it) == VoxelQuad.TOP) 1 else VoxelQuad.height(it)
    } ?: 0
}

/**
 * What the 3D map knows of the island: a mesh for each chunk seen or known beforehand ([KnownMaps]), at most as many as the flat map
 * keeps ([TileRing]) and thrown away at the same moments.
 *
 * A chunk is copied on the game's thread, which costs microseconds, and turned into a mesh on
 * [MapWorker]'s thread. That happens once its neighbors had a moment to arrive,
 * since a mesh depends on them, and again some time after its blocks changed.
 *
 * From the sky this runs along while playing, so the map holds everything walked past by the time it
 * is opened. Underground it only runs while the map is open: the picture is cut at the player's
 * height there, and would have to be made anew with every few steps up or down.
 */
object VoxelIsland {
    /** How long a chunk waits for its neighbors, and one with changed blocks for more changes, in ticks. */
    private const val SETTLE = 10
    private const val CHANGE_WAIT = 60
    private const val CHANGE_WAIT_OPEN = 10
    /** How many chunks may be with the worker at once. */
    private const val IN_FLIGHT = 12
    /** How many chunk copies are kept: enough that a chunk is not copied again for each of its neighbors. */
    private const val SNAPSHOTS = 192
    /** The cut is at the ceiling over the player, at least this far over their feet, and at most that far. */
    private const val CUT_LOW = 2
    private const val CUT_HIGH = 12
    /** How far the player climbs or falls underground before the open map is cut anew. */
    private const val CUT_DRIFT = 6

    private class Result(val generation: Int, val mesh: VoxelMesh?)

    private val slots = arrayOfNulls<VoxelMesh>(TileRing.CHUNKS * TileRing.CHUNKS)
    /** Chunk to the tick it may be made in. */
    private val pending = HashMap<Long, Int>()
    private val snapshots = object : LinkedHashMap<Long, VoxelSnapshot>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, VoxelSnapshot>): Boolean = size > SNAPSHOTS
    }
    private val results = ConcurrentLinkedQueue<Result>()
    private val mesher = VoxelMesher()

    private var level: ClientLevel? = null
    /** The island as it is known beforehand, for the chunks the game has not loaded. */
    private var land: KnownMaps.Island? = null
    /** Counts up with every start over; read by the worker, which drops what is left of the last one. */
    @Volatile private var generation = 0
    private var inFlight = 0
    private var ticks = 0
    private var open = false

    /** The height the meshes are cut at, or [Column.SURFACE]. */
    var cut = Column.SURFACE
        private set
    private var cutFeet = 0

    /** Counts up whenever a mesh came or went, so the picture is drawn again. */
    var version = 0
        private set

    /** Whether there is anything to do: from the sky always, underground while the map is open. */
    private val working: Boolean get() = level != null && (open || cut == Column.SURFACE)

    /** Whether chunks are still being made. */
    fun busy(): Boolean = working && (inFlight > 0 || pending.isNotEmpty())

    /** Whether no chunk is made yet. */
    fun isEmpty(): Boolean = slots.all { it == null }

    fun forEach(action: (VoxelMesh) -> Unit) {
        for (mesh in slots) if (mesh != null) action(mesh)
    }

    /** Starts over, for a new island ([current]) or a switch between the sky and the underground view. */
    fun start(current: ClientLevel, newCut: Int, feet: Int) {
        forget()
        level = current
        land = null
        cut = newCut
        cutFeet = feet
    }

    /** Lets go of everything. */
    fun stop() {
        if (level == null) return
        forget()
        level = null
        land = null
        cut = Column.SURFACE
    }

    private fun forget() {
        generation++
        inFlight = 0
        slots.fill(null)
        pending.clear()
        snapshots.clear()
        results.clear()
        version++
    }

    fun running(): Boolean = level != null

    /** The map was opened or closed; true when the loaded chunks have to be queued ([chunkLoaded]) for it. */
    fun setOpen(now: Boolean): Boolean {
        if (now == open) return false
        open = now
        if (cut == Column.SURFACE) return false
        if (!now) pending.clear()
        return now
    }

    /** Whether the picture is cut at another height than the player's by now; [ceiling] as [cutFor] takes it. */
    fun drifted(feet: Int): Boolean = cut != Column.SURFACE && kotlin.math.abs(feet - cutFeet) >= CUT_DRIFT

    /** Cuts at a new height from now on; what is there stays until it is made anew. */
    fun cutAt(newCut: Int, feet: Int) {
        cut = newCut
        cutFeet = feet
    }

    /** The cut for a player whose feet are at [feet] and whose ceiling is at [ceiling] (far up for none near). */
    fun cutFor(feet: Int, ceiling: Int): Int = ceiling.coerceIn(feet + CUT_LOW, feet + CUT_HIGH)

    /** How high over the feet a ceiling matters to the cut. */
    const val CEILING_REACH = CUT_HIGH

    fun chunkLoaded(chunkX: Int, chunkZ: Int) {
        if (!working) return
        snapshots.remove(ScanQueue.key(chunkX, chunkZ))
        // The neighbors closed their edge towards it, or have not been made yet and wait for it.
        for (dz in -1..1) for (dx in -1..1) {
            val key = ScanQueue.key(chunkX + dx, chunkZ + dz)
            if (dx == 0 && dz == 0 || key in pending || known(chunkX + dx, chunkZ + dz)) pending[key] = ticks + SETTLE
        }
    }

    /** Makes every chunk of [island] too, whether the game has it loaded or not. */
    fun landKnown(island: KnownMaps.Island) {
        land = island
        if (!working) return
        for (key in island.keys()) pending.putIfAbsent(key, ticks)
    }

    fun chunkUnloaded(chunkX: Int, chunkZ: Int) {
        val key = ScanQueue.key(chunkX, chunkZ)
        if (land?.has(key) != true) pending.remove(key)
    }

    fun blockChanged(x: Int, z: Int) {
        if (!working) return
        val wait = if (open) CHANGE_WAIT_OPEN else CHANGE_WAIT
        val chunkX = x shr 4
        val chunkZ = z shr 4
        snapshots.remove(ScanQueue.key(chunkX, chunkZ))
        pending.putIfAbsent(ScanQueue.key(chunkX, chunkZ), ticks + wait)
        // At a chunk's edge the neighbor's faces change with it.
        if (x and 15 == 0) changed(chunkX - 1, chunkZ, wait)
        if (x and 15 == 15) changed(chunkX + 1, chunkZ, wait)
        if (z and 15 == 0) changed(chunkX, chunkZ - 1, wait)
        if (z and 15 == 15) changed(chunkX, chunkZ + 1, wait)
    }

    private fun changed(chunkX: Int, chunkZ: Int, wait: Int) {
        if (known(chunkX, chunkZ)) pending.putIfAbsent(ScanQueue.key(chunkX, chunkZ), ticks + wait)
    }

    private fun known(chunkX: Int, chunkZ: Int): Boolean {
        val mesh = slots[TileRing.slot(chunkX, chunkZ)] ?: return false
        return mesh.chunkX == chunkX && mesh.chunkZ == chunkZ
    }

    fun tick() {
        ticks++
    }

    /** Takes in what the worker made and hands it the next chunks, nearest to [chunkX], [chunkZ] first. */
    fun work(chunkX: Int, chunkZ: Int) {
        val current = level ?: return
        while (true) {
            val result = results.poll() ?: break
            if (result.generation != generation) continue
            inFlight--
            val mesh = result.mesh ?: continue
            slots[TileRing.slot(mesh.chunkX, mesh.chunkZ)] = mesh
            version++
        }
        if (!working) return
        if (pending.isEmpty()) {
            if (inFlight == 0 && snapshots.isNotEmpty()) snapshots.clear()
            return
        }
        while (inFlight < IN_FLIGHT) {
            var best = ScanQueue.NONE
            var bestDistance = Long.MAX_VALUE
            for ((key, ready) in pending) {
                if (ready > ticks) continue
                val distance = ScanQueue.distanceSq(key, chunkX, chunkZ)
                if (distance < bestDistance) {
                    bestDistance = distance
                    best = key
                }
            }
            if (best == ScanQueue.NONE) return
            pending.remove(best)
            submit(current, best, chunkX, chunkZ)
        }
    }

    private fun submit(current: ClientLevel, key: Long, playerX: Int, playerZ: Int) {
        val chunkX = ScanQueue.keyX(key)
        val chunkZ = ScanQueue.keyZ(key)
        if (chunkAt(current, chunkX, chunkZ) == null) {
            if (land?.has(key) != true) return
            // Never in the place of something nearer, should the known land be larger than the map's memory.
            val there = slots[TileRing.slot(chunkX, chunkZ)]
            if (there != null && (there.chunkX != chunkX || there.chunkZ != chunkZ) &&
                ScanQueue.distanceSq(ScanQueue.key(there.chunkX, there.chunkZ), playerX, playerZ) <= ScanQueue.distanceSq(key, playerX, playerZ)) return
        }
        val around = Array(9) { snapshot(current, chunkX + it % 3 - 1, chunkZ + it / 3 - 1) }
        val madeFor = generation
        val height = cut
        inFlight++
        MapWorker.execute {
            if (madeFor != generation) return@execute
            val mesh = try {
                VoxelMesh(chunkX, chunkZ, mesher.mesh(Array(9) { around[it]?.voxels() }, height))
            } catch (e: Exception) {
                AlpakaAddons.LOGGER.warn("Island Minimap: chunk {}, {} could not be made into 3D", chunkX, chunkZ, e)
                null
            }
            results.add(Result(madeFor, mesh))
        }
    }

    private fun snapshot(current: ClientLevel, chunkX: Int, chunkZ: Int): VoxelSnapshot? {
        val key = ScanQueue.key(chunkX, chunkZ)
        snapshots[key]?.let { return it }
        val chunk = chunkAt(current, chunkX, chunkZ)
        val made = if (chunk != null) VoxelSnapshot(chunk) else VoxelSnapshot(land?.get(key) ?: return null)
        return made.also { snapshots[key] = it }
    }

    private fun chunkAt(current: ClientLevel, chunkX: Int, chunkZ: Int): LevelChunk? =
        current.chunkSource.getChunk(chunkX, chunkZ, ChunkStatus.FULL, false)
}
