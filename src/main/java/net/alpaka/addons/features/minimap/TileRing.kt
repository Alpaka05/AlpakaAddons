package net.alpaka.addons.features.minimap

import java.util.BitSet

/** What the map knows about one chunk: a [Column] for each of its 16 by 16 columns. */
class MapTile(@JvmField val chunkX: Int, @JvmField val chunkZ: Int) {
    /** Packed [Column]s, row by row from the north-west corner: index z * 16 + x. */
    @JvmField val columns = IntArray(256) { Column.EMPTY }

    /** The view it was scanned in: [Column.SURFACE], or the height the player stood at underground. */
    @JvmField var view = Column.SURFACE
}

/**
 * The map's memory of an island: a tile for each chunk seen, at most 64 by 64 chunks of them, in
 * the same arrangement as the texture that draws them.
 *
 * A chunk's tile lives in slot (chunk x mod 64, chunk z mod 64), so the memory wraps around like
 * the texture does: going further than 64 chunks from a place makes room by forgetting it. That
 * caps what the map keeps, about a kilometre square, which covers every island but the largest
 * from end to end. Leaving the island forgets everything at once ([clear]).
 *
 * A tile that changed is drawn into the texture again, and so are its eastern and southern
 * neighbors, whose edge columns are shaded against it.
 */
class TileRing {
    private val slots = arrayOfNulls<MapTile>(CHUNKS * CHUNKS)
    private val dirty = BitSet(CHUNKS * CHUNKS)

    /** How many tiles are kept. */
    var size = 0
        private set

    /** The tile of the chunk, or null if the map has not seen it (or has forgotten it again). */
    fun get(chunkX: Int, chunkZ: Int): MapTile? {
        val tile = slots[slot(chunkX, chunkZ)] ?: return null
        return if (tile.chunkX == chunkX && tile.chunkZ == chunkZ) tile else null
    }

    /** The tile of the chunk, made empty if there is none; it takes the slot from any chunk that held it. */
    fun claim(chunkX: Int, chunkZ: Int): MapTile {
        val slot = slot(chunkX, chunkZ)
        val old = slots[slot]
        if (old != null && old.chunkX == chunkX && old.chunkZ == chunkZ) return old
        if (old == null) size++
        return MapTile(chunkX, chunkZ).also { slots[slot] = it }
    }

    /** The tile in the chunk's slot, its own or another chunk's. */
    fun occupant(chunkX: Int, chunkZ: Int): MapTile? = slots[slot(chunkX, chunkZ)]

    /** The tile changed and is drawn again, with the neighbors whose edges are shaded against it. */
    fun changed(chunkX: Int, chunkZ: Int, east: Boolean = true, south: Boolean = true) {
        if (get(chunkX, chunkZ) == null) return
        dirty.set(slot(chunkX, chunkZ))
        if (east && get(chunkX + 1, chunkZ) != null) dirty.set(slot(chunkX + 1, chunkZ))
        if (south && get(chunkX, chunkZ + 1) != null) dirty.set(slot(chunkX, chunkZ + 1))
    }

    /** Whether any tile waits to be drawn into the texture. */
    fun hasChanges(): Boolean = !dirty.isEmpty

    /** Takes up to [max] tiles that wait to be drawn. */
    fun takeChanged(max: Int, out: MutableList<MapTile>) {
        var slot = dirty.nextSetBit(0)
        while (slot >= 0 && out.size < max) {
            dirty.clear(slot)
            slots[slot]?.let { out.add(it) }
            slot = dirty.nextSetBit(slot + 1)
        }
    }

    /** Every tile, for scanning them again in another view. */
    fun forEach(action: (MapTile) -> Unit) {
        for (tile in slots) if (tile != null) action(tile)
    }

    /** Forgets everything. */
    fun clear() {
        slots.fill(null)
        dirty.clear()
        size = 0
    }

    /** The packed [Column] at the block column [x], [z], or null where no tile is known. */
    fun column(x: Int, z: Int): Int? {
        val tile = get(x shr 4, z shr 4) ?: return null
        return tile.columns[(z and 15) * 16 + (x and 15)]
    }

    /**
     * The tile's 256 pixels as the texture keeps them (see [MapShading.tag]), shaded with the
     * neighbors this ring knows. [palette] gives a map color id's RGB.
     */
    fun pixels(tile: MapTile, palette: IntArray, out: IntArray) {
        val west = get(tile.chunkX - 1, tile.chunkZ)
        val north = get(tile.chunkX, tile.chunkZ - 1)
        val columns = tile.columns
        for (z in 0 until 16) {
            for (x in 0 until 16) {
                val column = columns[z * 16 + x]
                val kind = Column.kind(column)
                val h = Column.height(column)
                val w = when {
                    x > 0 -> columns[z * 16 + x - 1]
                    west != null -> west.columns[z * 16 + 15]
                    else -> column
                }
                val n = when {
                    z > 0 -> columns[(z - 1) * 16 + x]
                    north != null -> north.columns[15 * 16 + x]
                    else -> column
                }
                val color = palette[Column.color(column)]
                val pixel = MapShading.pixel(color, kind, h, neighborHeight(w, h), neighborHeight(n, h),
                    Column.depth(column), tile.view)
                out[z * 16 + x] = MapShading.tag(pixel, tile.chunkX, tile.chunkZ)
            }
        }
    }

    /** A neighbor's height for the shading; an empty neighbor (the island's edge) counts as level ground. */
    private fun neighborHeight(neighbor: Int, own: Int): Int =
        if (Column.kind(neighbor) == Column.VOID) own else Column.height(neighbor)

    companion object {
        const val CHUNK_BITS = 6
        /** Chunks along each side of the ring. */
        const val CHUNKS = 1 shl CHUNK_BITS
        /** Texels along each side of the texture: one per block. */
        const val TEXELS = CHUNKS * 16

        @JvmStatic
        fun slot(chunkX: Int, chunkZ: Int): Int = ((chunkZ and (CHUNKS - 1)) shl CHUNK_BITS) or (chunkX and (CHUNKS - 1))
    }
}
