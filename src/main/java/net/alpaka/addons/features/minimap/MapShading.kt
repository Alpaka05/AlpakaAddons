package net.alpaka.addons.features.minimap

/**
 * How a scanned column becomes one pixel of the map.
 *
 * The color is the one a vanilla map gives the column's top block. Vanilla then picks one of three
 * brightness levels by comparing the column's height with its northern neighbor's; here the light
 * is graded instead and falls from the north-west, over the steps to both the western and the
 * northern neighbor, the way a relief map is shaded: a slope that faces the light is brighter, one
 * that turns away from it darker, so hills, cliffs and stairs read at a glance. Water gets darker
 * the deeper it is, as on a vanilla map, but without the checkerboard.
 *
 * Brightness is a factor out of 255, on vanilla's scale: its four levels are 135, 180, 220 and 255.
 */
object MapShading {
    /** The light on flat ground: vanilla's normal level. */
    const val FLAT = 220
    private const val DARKEST = 135
    private const val BRIGHTEST = 255
    /** What one block of rise or fall towards the light is worth. */
    private const val STEP = 14

    /** The light on water one block deep, and how much each further block takes off, down to [DEEPEST]. */
    private const val SHALLOW = 255
    private const val PER_DEPTH = 9
    private const val DEEPEST = 170

    /** Floors below the player's level fade towards this, a little more for every block further down. */
    private const val FAR_BELOW = 150
    private const val PER_BLOCK_BELOW = 6

    /** Solid rock at the player's level, underground: plain stone, kept dark so the open floors stand out. */
    const val ROCK_LIGHT = 92

    /**
     * The light on a column [h] blocks high whose western neighbor is [west] and northern neighbor
     * [north] blocks high.
     */
    @JvmStatic
    fun slopeLight(h: Int, west: Int, north: Int): Int {
        val rise = (h - west) + (h - north)
        return (FLAT + rise * STEP).coerceIn(DARKEST, BRIGHTEST)
    }

    /** The light on water [depth] blocks deep. */
    @JvmStatic
    fun waterLight(depth: Int): Int = (SHALLOW - (depth - 1).coerceAtLeast(0) * PER_DEPTH).coerceAtLeast(DEEPEST)

    /**
     * How much of the light is left on a floor at [floorY] seen from a player standing at
     * [standingY], underground: a floor at their feet or above keeps it all, a pit loses some.
     */
    @JvmStatic
    fun belowLight(floorY: Int, standingY: Int): Int {
        val below = standingY - 1 - floorY
        if (below <= 0) return 255
        return (255 - below * PER_BLOCK_BELOW).coerceAtLeast(FAR_BELOW)
    }

    /** [rgb] with every channel scaled by [light] out of 255; the result is opaque. */
    @JvmStatic
    fun shade(rgb: Int, light: Int): Int {
        val r = (rgb shr 16 and 0xFF) * light / 255
        val g = (rgb shr 8 and 0xFF) * light / 255
        val b = (rgb and 0xFF) * light / 255
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * The pixel for one column of a tile, opaque, or 0 for a column with nothing in it. [rgb] is its
     * map color, [west] and [north] the heights beside it (its own height where a neighbor is not
     * known yet, so an unknown edge reads as flat). [standingY] is where the underground view was
     * taken from, or [Column.SURFACE].
     */
    @JvmStatic
    fun pixel(rgb: Int, kind: Int, h: Int, west: Int, north: Int, depth: Int, standingY: Int): Int {
        val light = when (kind) {
            Column.VOID -> return 0
            Column.ROCK -> ROCK_LIGHT
            Column.WATER -> waterLight(depth)
            else -> slopeLight(h, west, north)
        }
        val below = if (standingY == Column.SURFACE || kind == Column.ROCK) 255 else belowLight(h, standingY)
        return shade(rgb, light * below / 255)
    }

    // ----------------------------------------------------------------------- the ring's alpha tag

    /**
     * A pixel as the ring texture keeps it. The texture holds 64 by 64 chunks and wraps around, so
     * the same texel stands for a chunk and for every chunk 64 chunks away from it. Its alpha says
     * which of those it was written for: the top bit that it holds anything at all, then the chunk's
     * place in the wrap in x and in z, three bits each. The shader draws a texel only where that
     * matches the block it is drawing, so a chunk left over from further away never shows up in the
     * wrong place. An empty column stays 0, which the shader leaves see-through.
     */
    @JvmStatic
    fun tag(argb: Int, chunkX: Int, chunkZ: Int): Int {
        if (argb ushr 24 == 0) return 0
        val tag = 0x80 or (wrap(chunkX) shl 3) or wrap(chunkZ)
        return (tag shl 24) or (argb and 0xFFFFFF)
    }

    /** The chunk's place in the ring's wrap, as [tag] writes it and the shader reads it back. */
    @JvmStatic
    fun wrap(chunk: Int): Int = (chunk shr TileRing.CHUNK_BITS) and 7

    /**
     * Whether a texel holding [pixel] is drawn at the block [blockX], [blockZ]: the shader's own
     * test, written out for the tests.
     */
    @JvmStatic
    fun shows(pixel: Int, blockX: Int, blockZ: Int): Boolean {
        val alpha = pixel ushr 24
        if (alpha < 0x80) return false
        return (alpha shr 3 and 7) == wrap(blockX shr 4) && (alpha and 7) == wrap(blockZ shr 4)
    }
}
