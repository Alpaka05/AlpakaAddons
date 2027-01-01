package net.alpaka.addons.features.minimap

/** A block of a [FakeColumn]: its map color, the color of a fluid in it, and how it stands. */
data class FakeBlock(val color: Int, val fluid: Int = 0, val solid: Boolean = true, val roof: Boolean = solid)

/** A column of blocks for the scans, built from the bottom up; everything above is air. */
class FakeColumn(override val minY: Int = 0) : ColumnSource {
    private val blocks = HashMap<Int, FakeBlock>()

    fun set(y: Int, block: FakeBlock) = apply { blocks[y] = block }

    fun fill(from: Int, to: Int, block: FakeBlock) = apply { for (y in from..to) blocks[y] = block }

    override fun color(y: Int): Int = blocks[y]?.color ?: 0
    override fun fluid(y: Int): Int = blocks[y]?.fluid ?: 0
    override fun solid(y: Int): Boolean = blocks[y]?.solid ?: false
    override fun roof(y: Int): Boolean = blocks[y]?.roof ?: false

    companion object {
        // Vanilla's map color ids, as MapColor numbers them.
        const val GRASS = 1
        const val SAND = 2
        const val FIRE = 4
        const val PLANT = 7
        const val DIRT = 10
        const val STONE = 11
        const val WATER = 12
        const val WOOD = 13
        const val COLOR_PINK = 20

        val stone = FakeBlock(STONE)
        val dirt = FakeBlock(DIRT)
        val grass = FakeBlock(GRASS)
        val sand = FakeBlock(SAND)
        /** A gemstone block: a color a map would show, inside a wall where nobody sees it. */
        val gemstone = FakeBlock(COLOR_PINK)
        val water = FakeBlock(0, fluid = WATER, solid = false, roof = false)
        val lava = FakeBlock(0, fluid = FIRE, solid = false, roof = false)
        val flower = FakeBlock(PLANT, solid = false, roof = false)
        val leaves = FakeBlock(PLANT, solid = true, roof = false)
        val log = FakeBlock(WOOD)
        /** Glass and barriers: solid, but a map leaves them out. */
        val glass = FakeBlock(0)
    }
}
