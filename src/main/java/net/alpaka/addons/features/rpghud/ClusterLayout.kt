package net.alpaka.addons.features.rpghud

/**
 * Where the parts of the RPG HUD's block stand around the hotbar: one panel that holds the bars,
 * the inventory's rows and the hotbar, a panel beside it for the pet and the armor, and next to
 * that the place of the held item's card.
 *
 * Everything hangs on the one thing that cannot move: vanilla's hotbar, 182 wide at the bottom
 * middle with a slot every 20 pixels. The inventory's rows continue that grid upward, the bars lie
 * across the panel's top, and the slots beside the block stand next to the rows they belong to:
 *
 * ```
 *  ┌ XP ──────┬ Mana ──────┐ ┌─────┐ ┌───────────┐
 *  │ Health                │ │ Pet │ │   held    │
 *  │ inventory row         │ │ Head│ │   item    │
 *  │ inventory row         │ │ Body│ │ its name  │
 *  │ inventory row         │ │ Legs│ │ what else │
 *  │ hotbar                │ │ Feet│ │           │
 *  └───────────────────────┘ └─────┘ └───────────┘
 * ```
 *
 * Without the inventory the panel is the bars on the hotbar, the pet and the armor lie in a row
 * beside the hotbar, and the card is a strip: the held item with its name beside it, on the screen's
 * bottom or, where there is no room beside the block, on the block. Only whole pixels come out of
 * here, which is what an item needs to be drawn cleanly.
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
    /** Between any two panels of the block. */
    const val GAP = 2
    /** The bars' part of the panel: the inset, two rows of bars and the gap between them. */
    const val BARS_HEIGHT = 23
    /** The inventory's rows on the block's own hotbar, whose first slot row follows them directly. */
    const val ROWS_HEIGHT = ROWS * PITCH
    /**
     * What vanilla may draw right of the hotbar, measured from the hotbar's edge: the offhand slot
     * of a left-handed player, and the attack indicator when it is set to the hotbar.
     */
    const val OFFHAND_WIDTH = 29
    const val ATTACK_INDICATOR_WIDTH = 24
    /** The inventory as a panel of its own, as it shows above the block when it only peeks in. */
    const val INVENTORY_HEIGHT = ROWS_HEIGHT + 2
    const val ARMOR_SLOTS = 4
    /** One slot with the panel's inset around its item. */
    const val SLOT = 16 + 2 * INSET
    /** The held item's card beside the block; above the block it is as wide as the block. */
    const val INFO_WIDTH = 138
    /** The card's text stands this far inside its edges, and its lines this far apart. */
    const val INFO_PAD = 4
    const val INFO_LINE = 10
    /** The picture is the held item at twice an item's size. As a strip the card has the name beside it. */
    const val INFO_PICTURE = 32
    const val INFO_TEXT_GAP = 5
    const val INFO_BASE_HEIGHT = INFO_PICTURE + 2 * INSET
    /** Beside a block up to this tall the picture's row is the block's height, so the two end on one line. */
    private const val INFO_BASE_STRETCH = 50
    /**
     * The card as a column, beside a block with everything on it: the picture, the name under it
     * and room for what else there is to say. The picture is no larger than in the strip, so the
     * column holds six lines of text: a name of two and four more. Further lines stand above the
     * picture, in room the column grows by.
     */
    const val INFO_COLUMN_HEIGHT = BARS_HEIGHT + ROWS_HEIGHT + HOTBAR_HEIGHT
    /** The column's picture stands this far under its top edge, and the text this far under the picture. */
    const val INFO_COLUMN_TOP = 6
    const val INFO_COLUMN_GAP = 3

    /** How tall the column is for [rows] lines of text under its picture. */
    fun columnHeight(rows: Int): Int =
        INFO_COLUMN_TOP + INFO_PICTURE + INFO_COLUMN_GAP + maxOf(rows, 0) * INFO_LINE - 1 + INSET

    /** How many lines of text a column [height] tall holds under its picture. */
    fun columnRows(height: Int): Int = (height - columnHeight(0)) / INFO_LINE

    /**
     * How many of [rows] lines of text find no place under the picture of a column [frame] tall.
     * Those go above the picture, and the column grows upward by as many lines: what already
     * stands in the frame stays where it is.
     */
    fun columnOver(frame: Int, rows: Int): Int = maxOf(rows - columnRows(frame), 0)

    /**
     * How many of [shown] lines stand under a name of [nameRows] lines in a column [frame] tall;
     * the rest, the last ones, stand above the picture. A message of several lines ([entry] says
     * which message a line belongs to) goes above the picture as a whole rather than with its end
     * over its beginning, where the [spare] lines of room above the frame allow that.
     */
    inline fun columnUnder(frame: Int, spare: Int, nameRows: Int, shown: Int, entry: (Int) -> Int): Int {
        val most = shown - columnOver(frame, nameRows + shown)
        var under = most
        while (under in 1 until shown && entry(under) == entry(under - 1)) under--
        return if (shown - under <= spare) under else most
    }

    /**
     * How tall the strip is: the picture's row, [base] tall, where there is a held item, and
     * [lines] above it.
     */
    fun stripHeight(base: Int, lines: Int): Int {
        val text = if (lines > 0) INFO_PAD + lines * INFO_LINE - 1 else 0
        return when {
            base > 0 -> text + base
            lines > 0 -> text + INSET
            else -> 0
        }
    }

    class Box(val x0: Int, val y0: Int, val x1: Int, val y1: Int) {
        val width get() = x1 - x0
        val height get() = y1 - y0
        fun overlaps(other: Box) = x0 < other.x1 && other.x0 < x1 && y0 < other.y1 && other.y0 < y1
    }

    /**
     * @property panel the block's main panel, or null where there is nothing of the block's to hold
     * @property barsY the top of the bars' part of the panel, or -1 while the bars are placed freely
     * @property gridY the first inventory row's items, or -1 without the rows
     * @property divider the line between the hotbar and the rows above it, or -1
     * @property itemsX the first hotbar item, and the first of every inventory row
     * @property side the panel of the pet's and the armor's slots, or null
     * @property petX the pet's item, or -1 without its slot
     * @property top the highest edge of the block in the screen's middle; what is written or shown
     *   above the block starts over it
     * @property infoX the left edge of the held item's card
     * @property infoWidth how wide the card is
     * @property infoAbove the card found no room beside the block and stands above it
     * @property infoColumn the block beside the card is tall enough for the card as a column
     * @property infoBase how tall the picture's row is where the card is a strip
     */
    class Result(
        val panel: Box?, val barsY: Int, val gridY: Int, val divider: Int, val itemsX: Int, val hotbarY: Int,
        val side: Box?, val armorX: IntArray, val armorY: IntArray, val petX: Int, val petY: Int,
        val top: Int, val infoX: Int, val infoWidth: Int, val infoAbove: Boolean, val infoColumn: Boolean,
        val infoBase: Int, private val screenHeight: Int,
    ) {
        /** How wide a line of the card's text may be. */
        val infoTextWidth: Int get() = infoWidth - 2 * INFO_PAD

        /** How wide the name may be beside the strip's picture. */
        val infoNameWidth: Int get() = infoWidth - INSET - INFO_PICTURE - INFO_TEXT_GAP - INFO_PAD

        /** How tall the column's frame is: from the block's top edge to the screen's bottom. */
        val infoFrame: Int get() = screenHeight - top

        /** How many lines fit above the column's frame, under the screen's top. */
        val infoSpare: Int get() = maxOf(screenHeight - GAP - infoFrame, 0) / INFO_LINE

        /** The card stands on the screen's bottom beside the block, or on the block where it is above it. */
        private val infoBottom: Int get() = if (infoAbove) top - GAP else screenHeight

        /**
         * How many lines fit on the card before it would leave the screen's top: as a column under
         * a name of [nameRows] lines, as a strip over a picture's row [base] tall (0 without one).
         * More than these cannot be shown anywhere, and the last ones are what comes and goes.
         */
        fun infoLines(column: Boolean, nameRows: Int, base: Int): Int {
            val room = infoBottom - GAP
            val lines = when {
                column -> columnRows(infoFrame) + infoSpare - nameRows
                room < stripHeight(base, 1) -> 0
                else -> (room - stripHeight(base, 1)) / INFO_LINE + 1
            }
            return maxOf(lines, 0)
        }

        /**
         * The card's box for content [contentHeight] tall. It stands on the screen's bottom beside
         * the block, or on the block where it is above it. As a [column] it is a frame as tall as
         * the block, in which the picture and the name have their place and the lines theirs; more
         * lines than the frame holds make it taller upward, and stand above the picture. As a strip
         * it is as tall as its content, which is built upward from the picture's row. Either way
         * nothing that stands on the card moves for a line that comes or goes.
         */
        fun info(contentHeight: Int, column: Boolean): Box {
            val bottom = infoBottom
            val height = if (column) maxOf(contentHeight, screenHeight - top) else contentHeight
            return Box(infoX, bottom - height, infoX + infoWidth, bottom)
        }
    }

    /**
     * @param hotbar whether the block draws the hotbar's panel, in place of vanilla's texture
     * @param inventory whether the inventory's rows stand on the hotbar as part of the block
     * @param bars whether the bars are docked: a part of the panel, across its top
     * @param reserved how far right of the hotbar vanilla draws something of its own; what stands
     *   beside the block starts after it
     */
    fun lay(
        width: Int, height: Int, hotbar: Boolean, inventory: Boolean, bars: Boolean, armor: Boolean, pet: Boolean,
        reserved: Int = 0,
    ): Result {
        val left = width / 2 - HOTBAR_WIDTH / 2
        val right = left + HOTBAR_WIDTH
        val hotbarTop = height - HOTBAR_HEIGHT
        val hotbarY = height - 19

        // The panel's parts, upward from the hotbar. On the block's own hotbar they follow it
        // directly; over vanilla's they end a gap above it - flush on it the two looks would touch,
        // and vanilla's selection frame reaches a pixel above the hotbar - with an inset of their own.
        var edge = if (hotbar) hotbarTop else hotbarTop - GAP
        var closed = hotbar
        var gridY = -1
        if (inventory) {
            edge -= if (closed) ROWS_HEIGHT else INVENTORY_HEIGHT
            closed = true
            gridY = edge + INSET
        }
        var barsY = -1
        if (bars) {
            edge -= if (closed) BARS_HEIGHT else BARS_HEIGHT + INSET
            closed = true
            barsY = edge
        }
        val panel = when {
            hotbar -> Box(left, edge, right, height)
            closed -> Box(left, edge, right, hotbarTop - GAP)
            else -> null
        }
        val top = panel?.y0 ?: hotbarTop

        val sideX = right + reserved + GAP
        val armorX = IntArray(ARMOR_SLOTS)
        val armorY = IntArray(ARMOR_SLOTS)
        var petX = -1
        var petY = -1
        var side: Box? = null
        val slots = (if (pet) 1 else 0) + (if (armor) ARMOR_SLOTS else 0)
        if (slots > 0) {
            val rowWidth = (slots - 1) * PITCH + SLOT
            if (slots > 1 && (inventory || sideX + rowWidth > width)) {
                // A column: the boots by the hotbar and the rest upward, each piece by an inventory
                // row where there are rows, and the pet on top - by the bars, when those are docked.
                // A screen too narrow for the row gets the same column.
                var y = hotbarY
                if (armor) {
                    for (i in 0 until ARMOR_SLOTS) {
                        armorX[i] = sideX + INSET
                        armorY[i] = if (inventory && i < ROWS) gridY + i * PITCH else hotbarY - (ARMOR_SLOTS - 1 - i) * PITCH
                    }
                    y = armorY[0]
                }
                if (pet) {
                    petX = sideX + INSET
                    petY = if (inventory) y - BARS_HEIGHT else y - PITCH
                    y = petY
                }
                side = Box(sideX, y - INSET, sideX + SLOT, height)
            } else {
                // A row beside the hotbar: the pet first, then the armor from head to feet.
                var x = sideX + INSET
                if (pet) {
                    petX = x
                    petY = hotbarY
                    x += PITCH
                }
                if (armor) {
                    for (i in 0 until ARMOR_SLOTS) {
                        armorX[i] = x + i * PITCH
                        armorY[i] = hotbarY
                    }
                }
                side = Box(sideX, hotbarTop, sideX + rowWidth, height)
            }
        }

        val beside = (side?.x1 ?: (right + reserved)) + GAP
        val infoAbove = beside + INFO_WIDTH > width
        return Result(
            panel, barsY, gridY, if (hotbar && inventory) hotbarTop else -1, left + INSET, hotbarY,
            side, armorX, armorY, petX, petY, top,
            if (infoAbove) left else beside, if (infoAbove) HOTBAR_WIDTH else INFO_WIDTH, infoAbove,
            !infoAbove && height - top >= INFO_COLUMN_HEIGHT,
            if (!infoAbove && height - top in INFO_BASE_HEIGHT..INFO_BASE_STRETCH) height - top else INFO_BASE_HEIGHT, height,
        )
    }
}
