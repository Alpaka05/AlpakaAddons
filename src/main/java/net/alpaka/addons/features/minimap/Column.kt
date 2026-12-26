package net.alpaka.addons.features.minimap

/** One column of blocks, read from the top down. */
interface ColumnSource {
    /** The lowest block of the world; below it there is nothing to read. */
    val minY: Int

    /** The vanilla map color id of the block at [y]; 0 for one a map leaves out (air, glass, barriers). */
    fun color(y: Int): Int

    /** The map color id of the fluid in the block at [y] (water, lava, a waterlogged block), or 0. */
    fun fluid(y: Int): Int

    /** Whether the block at [y] is solid: something stood on, not walked through. */
    fun solid(y: Int): Boolean

    /** Whether the block at [y] makes a roof over someone below it; leaves do not. */
    fun roof(y: Int): Boolean
}

/**
 * What a column of the map shows: the height of its top block, that block's map color, and for
 * water how deep it is. Scanned either from the sky down, as a vanilla map does, or underground
 * from the player's level down.
 */
object Column {
    /** Nothing in the column at all: the void around an island. */
    const val VOID = 0
    const val GROUND = 1
    const val WATER = 2
    /** Underground: solid rock at the player's level. */
    const val ROCK = 3

    /** The view a tile was scanned in when it was scanned from the sky. */
    const val SURFACE = Int.MIN_VALUE

    /** Vanilla's map color id for water, the one color that is shaded by depth. */
    const val WATER_COLOR = 12
    /** Rock without a color of its own (a barrier wall, say) is drawn as stone. */
    const val STONE_COLOR = 11

    /** Water deeper than this looks the same, and is not counted further; it fits the 6 bits [pack] keeps. */
    const val MAX_DEPTH = 63

    /**
     * Underground, how many solid blocks from the top of a scan down are taken as a low ceiling
     * rather than a wall: the scan starts just over the player's head, so two blocks reach down to
     * their head. A column still solid below that is a wall at the player's level.
     */
    const val MAX_CEILING = 2
    /** Underground, a drop deeper than this counts as a pit with nothing to show. */
    const val MAX_DROP = 48

    /**
     * Where a scan ends, packed into one Int: the height (signed, 16 bits), the map color id
     * (8 bits) and the kind with the water depth (8 bits).
     */
    @JvmStatic
    fun pack(height: Int, color: Int, kind: Int, depth: Int): Int =
        (height shl 16) or ((color and 0xFF) shl 8) or ((kind and 3) shl 6) or depth.coerceIn(0, MAX_DEPTH)

    @JvmStatic fun height(packed: Int): Int = packed shr 16
    @JvmStatic fun color(packed: Int): Int = packed shr 8 and 0xFF
    @JvmStatic fun kind(packed: Int): Int = packed shr 6 and 3
    @JvmStatic fun depth(packed: Int): Int = packed and 0x3F

    @JvmField val EMPTY = pack(0, 0, VOID, 0)

    /**
     * The column as a vanilla map shows it: the first block from [top] down that has a map color.
     * Water shows as water with its depth; what is under it does not show.
     */
    @JvmStatic
    fun surface(source: ColumnSource, top: Int): Int {
        var y = top
        val min = source.minY
        while (y >= min && source.color(y) == 0 && source.fluid(y) == 0) y--
        if (y < min) return EMPTY
        return visible(source, y)
    }

    /**
     * The column underground, a slice at the player's level seen from [top], the block just over
     * their head: a low ceiling there is skipped, then the open space under it, and what is left is
     * the floor, as far down as a pit goes. A column still solid at the player's head
     * ([MAX_CEILING]) is a wall and drawn as plain rock, whatever it is made of: what lies inside
     * the rock is not shown, and neither is a cave beneath it. One that drops further than
     * [MAX_DROP] blocks shows nothing.
     *
     * Plants, torches and rails are walked through and do not count as a floor, so a mine's floor
     * shows as the stone it is rather than as its rails.
     */
    @JvmStatic
    fun underground(source: ColumnSource, top: Int): Int {
        var y = top
        val min = source.minY
        while (y >= min && source.solid(y) && source.fluid(y) == 0) {
            if (top - y >= MAX_CEILING) return pack(top, STONE_COLOR, ROCK, 0)
            y--
        }
        val open = y
        while (y >= min && !source.solid(y) && source.fluid(y) == 0) {
            if (open - y >= MAX_DROP) return EMPTY
            y--
        }
        if (y < min) return EMPTY
        // A solid block a map leaves out (glass, a barrier) is drawn as stone; it is still a floor.
        if (source.fluid(y) == 0 && source.color(y) == 0) return pack(y, STONE_COLOR, GROUND, 0)
        return visible(source, y)
    }

    /** The block at [y] as a map draws it: its color, or for a fluid the fluid's color and its depth. */
    private fun visible(source: ColumnSource, y: Int): Int {
        val fluid = source.fluid(y)
        if (fluid == 0) return pack(y, source.color(y), GROUND, 0)
        if (fluid != WATER_COLOR) return pack(y, fluid, GROUND, 0)
        var depth = 1
        val min = source.minY
        while (depth < MAX_DEPTH && y - depth >= min && source.fluid(y - depth) != 0) depth++
        return pack(y, WATER_COLOR, WATER, depth)
    }

    /**
     * Whether there is a roof over someone whose head is at [headY]: a block that keeps the sky
     * off within [reach] blocks above it. Leaves are not a roof, so a forest does not count.
     */
    @JvmStatic
    fun roofed(source: ColumnSource, headY: Int, reach: Int): Boolean {
        for (y in headY + 1..headY + reach) if (source.roof(y)) return true
        return false
    }
}
