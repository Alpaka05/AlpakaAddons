package net.alpaka.addons.features.minimap

/**
 * What waits to be scanned: whole chunks, when they arrive or have to be scanned again in another
 * view, and single columns, where a block changed.
 *
 * The work is done a little each tick (see [IslandMinimap]), nearest to the player first, so a
 * freshly joined island fills in from the middle of the map outwards and no tick pays for all of it.
 */
class ScanQueue {
    private val chunks = HashSet<Long>()
    /** Per chunk, a bit for each of its 256 columns that changed. */
    private val columns = LinkedHashMap<Long, LongArray>()

    /**
     * The queued chunks sorted by distance, kept between ticks: sorted again only when chunks were
     * queued or the player crossed into another chunk, not every time one is taken.
     */
    private var order = LongArray(0)
    private var orderAt = 0
    private var orderStale = true
    private var orderX = 0
    private var orderZ = 0

    /** Queues the whole chunk; it covers any column of it that was queued. */
    fun addChunk(chunkX: Int, chunkZ: Int) {
        val key = key(chunkX, chunkZ)
        if (chunks.add(key)) orderStale = true
        columns.remove(key)
    }

    /** Queues the column of the block at [x], [z]. */
    fun addColumn(x: Int, z: Int) {
        val key = key(x shr 4, z shr 4)
        if (key in chunks) return
        val bit = (z and 15) * 16 + (x and 15)
        val mask = columns.getOrPut(key) { LongArray(4) }
        mask[bit shr 6] = mask[bit shr 6] or (1L shl (bit and 63))
    }

    fun removeChunk(key: Long) {
        chunks.remove(key)
    }

    fun isEmpty(): Boolean = chunks.isEmpty() && columns.isEmpty()

    fun hasChunks(): Boolean = chunks.isNotEmpty()

    fun clear() {
        chunks.clear()
        columns.clear()
        order = LongArray(0)
        orderAt = 0
        orderStale = true
    }

    /**
     * Takes the queued chunk nearest to the chunk [chunkX], [chunkZ] and returns its [key], or
     * [NONE] when no chunk is queued.
     */
    fun pollNearest(chunkX: Int, chunkZ: Int): Long {
        if (chunks.isEmpty()) return NONE
        if (orderStale || chunkX != orderX || chunkZ != orderZ) {
            val keys = chunks.toLongArray()
            val distances = LongArray(keys.size) { distanceSq(keys[it], chunkX, chunkZ) }
            val sorted = keys.indices.sortedBy { distances[it] }
            order = LongArray(keys.size) { keys[sorted[it]] }
            orderAt = 0
            orderStale = false
            orderX = chunkX
            orderZ = chunkZ
        }
        while (orderAt < order.size) {
            val key = order[orderAt++]
            if (chunks.remove(key)) return key
        }
        return NONE
    }

    /** Takes every queued column: a chunk's key to the bits of its columns (bit z * 16 + x). */
    fun takeColumns(): Map<Long, LongArray> {
        if (columns.isEmpty()) return emptyMap()
        val taken = LinkedHashMap(columns)
        columns.clear()
        return taken
    }

    companion object {
        /** What [pollNearest] returns for an empty queue: the key of a chunk far beyond any world border. */
        const val NONE = Long.MIN_VALUE

        @JvmStatic
        fun key(chunkX: Int, chunkZ: Int): Long = (chunkX.toLong() shl 32) or (chunkZ.toLong() and 0xFFFFFFFFL)

        @JvmStatic
        fun keyX(key: Long): Int = (key shr 32).toInt()

        @JvmStatic
        fun keyZ(key: Long): Int = key.toInt()

        @JvmStatic
        fun distanceSq(key: Long, chunkX: Int, chunkZ: Int): Long {
            val dx = (keyX(key) - chunkX).toLong()
            val dz = (keyZ(key) - chunkZ).toLong()
            return dx * dx + dz * dz
        }

        /** Whether column [index] (z * 16 + x) is set in a mask [takeColumns] handed out. */
        @JvmStatic
        fun has(mask: LongArray, index: Int): Boolean = mask[index shr 6] and (1L shl (index and 63)) != 0L
    }
}

/**
 * Which way the map looks at the world: from the sky, or underground from the player's level.
 *
 * Underground means a roof over the player, in the Dwarven Mines, the Crystal Hollows, a cave or a
 * large building; from the sky those show only the roof. The view switches once the player has
 * been under a roof, or out from under one, for [holdTicks], so walking under a bridge or a market
 * stall does not flip the whole map back and forth. Underground, the view follows the player up
 * and down once they are [drift] blocks off the height it was taken at.
 */
class ViewChooser(private val holdTicks: Int = HOLD_TICKS, private val drift: Int = DRIFT) {
    /** [Column.SURFACE], or the height of the player's feet the underground view is taken from. */
    var view = Column.SURFACE
        private set

    private var decided = false
    private var pending = false
    private var pendingSince = -1

    /** Starts over, as on a new island: the next [update] decides at once. */
    fun reset() {
        view = Column.SURFACE
        decided = false
        pendingSince = -1
    }

    /**
     * Whether the player now stands under a roof ([roofed]) with their feet at [feetY]; [tick]
     * counts up. True when the view changed and the map has to be scanned again.
     */
    fun update(roofed: Boolean, feetY: Int, tick: Int): Boolean {
        if (!decided) {
            decided = true
            view = if (roofed) feetY else Column.SURFACE
            return true
        }
        val underground = view != Column.SURFACE
        if (roofed != underground) {
            if (pendingSince < 0 || pending != roofed) {
                pending = roofed
                pendingSince = tick
            }
            if (tick - pendingSince >= holdTicks) {
                pendingSince = -1
                view = if (roofed) feetY else Column.SURFACE
                return true
            }
            return false
        }
        pendingSince = -1
        if (underground && kotlin.math.abs(feetY - view) >= drift) {
            view = feetY
            return true
        }
        return false
    }

    companion object {
        /** A second. */
        const val HOLD_TICKS = 20
        const val DRIFT = 3
    }
}
