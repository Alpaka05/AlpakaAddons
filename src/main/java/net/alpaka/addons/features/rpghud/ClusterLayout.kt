package net.alpaka.addons.features.rpghud

/**
 * Where the parts of the RPG HUD's block stand around the hotbar: the panel under the hotbar (and
 * the inventory, when that is up for good), the place of the bars above it, and the armor and pet
 * slots to the right.
 *
 * Everything hangs on the one thing that cannot move: vanilla's hotbar, 182 wide at the bottom
 * middle with a slot every 20 pixels. The inventory rows continue that grid upward, the armor slots
 * stand next to its rows, and the pet's slot is exactly as tall as the bars it stands beside, so the
 * whole block is one rectangle with the same gap between all of its parts:
 *
 * ```
 *  [ XP        ][ Mana       ] [Pet ]
 *  [ Health                  ] [    ]
 *  [ inventory row           ] [Head]
 *  [ inventory row           ] [Body]
 *  [ inventory row           ] [Legs]
 *  [ hotbar                  ] [Feet]
 * ```
 *
 * Without the inventory the bars come down onto the hotbar and the armor lies next to it in a row,
 * or stays a column where the screen is too narrow for the row.
 * Only whole pixels come out of here, which is what an item needs to be drawn cleanly.
 */
object ClusterLayout {

    /** From one hotbar slot to the next, and so from one slot of the block to the next. */
    const val PITCH = 20
    const val HOTBAR_WIDTH = 182
    const val HOTBAR_HEIGHT = 22
    /** An item's face stands this far inside the panel that holds its slot. */
    const val INSET = 3
    const val COLUMNS = 9
    const val ROWS = 3
    /** Between any two parts of the block. */
    const val GAP = 2
    /** The two rows of bars, and the pet's slot beside them. */
    const val BARS_HEIGHT = 22
    /**
     * What vanilla may draw right of the hotbar, measured from the hotbar's edge: the offhand slot
     * of a left-handed player, and the attack indicator when it is set to the hotbar.
     */
    const val OFFHAND_WIDTH = 29
    const val ATTACK_INDICATOR_WIDTH = 24
    /** The inventory as a panel of its own, as it shows above the block when it only peeks in. */
    const val INVENTORY_HEIGHT = ROWS * PITCH + 2
    const val ARMOR_SLOTS = 4

    class Box(val x0: Int, val y0: Int, val x1: Int, val y1: Int) {
        val width: Int get() = x1 - x0
        val height: Int get() = y1 - y0
        fun overlaps(other: Box): Boolean = x0 < other.x1 && other.x0 < x1 && y0 < other.y1 && other.y0 < y1
    }

    /**
     * @param panel the dark panel the block draws itself: under the hotbar, the inventory, or both
     *   as one; null when it draws neither
     * @param divider the line between the inventory's rows and the hotbar inside [panel], or -1
     * @param gridY the top of the first inventory row's items, or -1 without the inventory
     * @param bars where the docked bars go
     * @param armorX the armor items' places, head to feet
     */
    class Result(
        val panel: Box?, val divider: Int, val itemsX: Int, val hotbarY: Int, val gridY: Int, val bars: Box,
        val armor: Box?, val armorX: IntArray, val armorY: IntArray,
        val pet: Box?, val petX: Int, val petY: Int,
    )

    /**
     * @param hotbar whether the block draws the hotbar's panel, in place of vanilla's texture
     * @param inventory whether the inventory's rows stand on the hotbar as part of the block
     * @param reserved how far right of the hotbar vanilla draws something of its own; the slots
     *   beside the block start after it
     */
    fun lay(
        width: Int, height: Int, hotbar: Boolean, inventory: Boolean, armor: Boolean, pet: Boolean, reserved: Int = 0,
    ): Result {
        val left = width / 2 - HOTBAR_WIDTH / 2
        val right = left + HOTBAR_WIDTH
        val hotbarTop = height - HOTBAR_HEIGHT
        val hotbarY = height - 19
        // On the block's own hotbar the rows keep its pitch, so the panel grows by exactly a slot
        // per row. Over vanilla's hotbar they are a panel of their own, a gap above it: flush on it
        // the two looks would touch, and vanilla's selection frame reaches a pixel above the hotbar.
        val gridTop = if (hotbar) hotbarTop - ROWS * PITCH else hotbarTop - GAP - INVENTORY_HEIGHT
        val top = if (inventory) gridTop else hotbarTop

        val panel = when {
            hotbar -> Box(left, top, right, height)
            inventory -> Box(left, gridTop, right, gridTop + INVENTORY_HEIGHT)
            else -> null
        }
        val bars = Box(left, top - GAP - BARS_HEIGHT, right, top - GAP)

        val sideX = right + reserved + GAP
        val slot = HOTBAR_HEIGHT
        var armorBox: Box? = null
        val armorX = IntArray(ARMOR_SLOTS)
        val armorY = IntArray(ARMOR_SLOTS)
        // The pet's slot stands beside the bars, or on top of an armor column that reaches higher.
        var petTop = bars.y0
        if (armor) {
            val rowWidth = (ARMOR_SLOTS - 1) * PITCH + slot
            if (inventory || sideX + rowWidth > width) {
                // A column: head by the inventory's first row, feet by the hotbar. A screen too
                // narrow for a row beside the hotbar gets the same column, which is one slot wide.
                val columnTop = if (inventory) gridTop else hotbarTop - ROWS * PITCH
                armorBox = Box(sideX, columnTop, sideX + slot, height)
                for (i in 0 until ARMOR_SLOTS) {
                    armorX[i] = sideX + INSET
                    armorY[i] = if (i < ROWS) columnTop + INSET + i * PITCH else hotbarY
                }
                petTop = columnTop - GAP - slot
            } else {
                // No rows to stand next to: a row beside the hotbar.
                armorBox = Box(sideX, hotbarTop, sideX + rowWidth, height)
                for (i in 0 until ARMOR_SLOTS) {
                    armorX[i] = sideX + INSET + i * PITCH
                    armorY[i] = hotbarY
                }
            }
        }
        val petBox = if (pet) Box(sideX, petTop, sideX + slot, petTop + slot) else null
        return Result(
            panel, if (hotbar && inventory) hotbarTop else -1, left + INSET, hotbarY,
            if (inventory) gridTop + INSET else -1, bars,
            armorBox, armorX, armorY, petBox, sideX + INSET, petTop + INSET,
        )
    }
}
