package net.alpaka.addons.features.minimap

import net.alpaka.addons.client.gui.MenuAnimations
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.PlayerFaceExtractor
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.data.AtlasIds
import net.minecraft.resources.Identifier
import net.minecraft.util.ARGB
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import kotlin.math.PI

/**
 * How the full map looks: Minecraft's own map, large. Its paper, the marks on it, the compass, the items
 * for buttons, the names and the lettering are all the game's own pictures, so a resource pack that
 * changes a map changes this one too, and every edge is on whole pixels.
 *
 * On purpose nothing like the mod's other windows ([net.alpaka.addons.client.gui.AlpakaStyle]):
 * opening it is meant to feel like taking out a map.
 */
object MapSheet {
    /** What the buttons beside the map show. */
    enum class Icon { MODEL, FLAT, PLAYER, ZOOM_IN, ZOOM_OUT, NPCS, WAYPOINTS, CLOSE }

    /** Writing on the paper, in the gray of the game's own windows. */
    const val INK = 0xFF404040.toInt()
    const val INK_FAINT = 0xB0404040.toInt()
    /** Writing on black, as in tooltips and the chat's suggestions. */
    const val WHITE = 0xFFFFFFFF.toInt()
    const val GRAY = 0xFFAAAAAA.toInt()
    const val YELLOW = 0xFFFFFF55.toInt()
    const val BLACK = 0xFF000000.toInt()
    /** What names on a map are written on. */
    private const val SHADE = 0x80000000.toInt()

    /** How large a pixel of the paper is, in GUI pixels. */
    private const val PIXEL = 2
    /** The paper's picture is this many pixels square; this many at its edge are torn. */
    private const val PAPER = 64
    private const val TORN = 8

    /** From the screen's edges to the paper. */
    private const val SIDE = 10
    private const val TOP = 8
    /** The smallest screen the map is laid out for. */
    private const val MIN_W = 260
    private const val MIN_H = 200

    const val BUTTON = 16
    const val COMPASS = 48
    const val LABEL_H = 11
    const val FIELD_W = 104
    const val FIELD_H = 14
    /** A mark on the map: eight pixels square, like the game's, each as large as the paper's. */
    const val MARK = 16

    private const val RISE_MS = 260f
    private const val REVEAL_FROM_MS = 160f
    private const val REVEAL_MS = 380f

    private val PAPER_PICTURE = vanilla("textures/map/map_background.png")
    private val VILLAGER = vanilla("textures/entity/villager/villager.png")
    private val HIGHLIGHT_BACK = vanilla("container/slot_highlight_back")
    private val HIGHLIGHT_FRONT = vanilla("container/slot_highlight_front")
    private val CHECKMARK = vanilla("icon/checkmark")
    private val SEARCH = vanilla("icon/search")
    private val TEXT_FIELD = vanilla("widget/text_field")
    private val TEXT_FIELD_ACTIVE = vanilla("widget/text_field_highlighted")
    private val SCROLLER = vanilla("widget/scroller")
    private val COMPASSES = Array(32) { vanilla("item/compass_%02d".format(it)) }

    private fun vanilla(path: String): Identifier = Identifier.withDefaultNamespace(path)

    /** The marks Minecraft puts on its maps; those in white take on a color. */
    enum class Mark(file: String) {
        PLAYER("player"), BANNER("white_banner"), RED_BANNER("red_banner"), TARGET("target_x"), RED_X("red_x");

        val picture: Identifier = vanilla("textures/map/decorations/$file.png")
    }

    /** Where everything is on a screen of this size. The map itself is mapX, mapY, mapW, mapH. */
    class Layout(width: Int, height: Int) {
        // Even sizes, for whole pixels of paper.
        private val w = width.coerceAtLeast(MIN_W) / 2 * 2
        private val h = height.coerceAtLeast(MIN_H) / 2 * 2
        val left = (width - w) / 2 + SIDE
        val top = (height - h) / 2 + TOP
        val right = left + w - 2 * SIDE
        val bottom = top + h - 2 * TOP
        val buttonX = left + 8
        val mapX = left + 32
        val mapY = top + 26
        val mapW = right - 12 - mapX
        val mapH = bottom - 22 - mapY
        val originX = mapX + mapW / 2f
        val originY = mapY + mapH / 2f
        val compassX = mapX + mapW - 8 - COMPASS
        val compassY = mapY + mapH - 6 - COMPASS
        /** The line under the map, for what is under the mouse and how to use it. */
        val lineY = mapY + mapH + 6
        /** The strip over the map: its name, the search and the cross that closes it. */
        val closeX = mapX + mapW - BUTTON
        val closeY = top + 7
        val fieldX = closeX - 6 - FIELD_W
        val fieldY = closeY + 1
        /** Where what lies on the map begins and ends: clear of the frayed edge. */
        val insideLeft = mapX + 8
        val insideBottom = mapY + mapH - 8
        fun buttonY(index: Int) = mapY + 4 + index * (BUTTON + 4)

        /** A screen position as the camera counts it, -1 to 1 across and down the map. */
        fun across(x: Double): Float = ((x - originX) / (mapW / 2.0)).toFloat()
        fun down(y: Double): Float = ((y - originY) / (mapH / 2.0)).toFloat()
        fun onMap(x: Double, y: Double) = x >= mapX && y >= mapY && x < mapX + mapW && y < mapY + mapH
    }

    // ---------------------------------------------------------------------------------- opening

    /** How far below its place the paper still is, as it is taken out: a part of the screen's height, 1 to 0. */
    fun below(openedMs: Long, nowMs: Long, mode: MenuAnimations.Mode = MenuAnimations.current()): Float {
        val left = 1f - progress(openedMs, nowMs, 0f, RISE_MS, mode)
        return left * left * left
    }

    /** How much of the island is drawn by now, 0 to 1: it appears pixel by pixel, as a new map fills. */
    fun revealed(openedMs: Long, nowMs: Long, mode: MenuAnimations.Mode = MenuAnimations.current()): Float =
        progress(openedMs, nowMs, REVEAL_FROM_MS, REVEAL_MS, mode)

    private fun progress(openedMs: Long, nowMs: Long, from: Float, length: Float, mode: MenuAnimations.Mode): Float =
        if (!mode.enabled()) 1f else (((nowMs - openedMs) / mode.durationScale - from) / length).coerceIn(0f, 1f)

    // ------------------------------------------------------------------------------------ paper

    /** The game's map paper at any size: its torn edges stay as they are and repeat along the sides. */
    fun paper(g: GuiGraphicsExtractor, l: Layout) {
        val rows = spans((l.bottom - l.top) / PIXEL)
        val columns = spans((l.right - l.left) / PIXEL)
        val inner = PAPER - 2 * TORN
        for (i in rows.indices step 3) {
            for (j in columns.indices step 3) {
                // In the middle there is only paper, one piece is enough.
                if (rows[i + 1] == TORN && columns[j + 1] == TORN) {
                    if (i == 3 && j == 3) piece(g, l, TORN, TORN, TORN, TORN, columns[columns.size - 3] - TORN, rows[rows.size - 3] - TORN, inner, inner)
                    continue
                }
                piece(g, l, columns[j], rows[i], columns[j + 1], rows[i + 1], columns[j + 2], rows[i + 2], columns[j + 2], rows[i + 2])
            }
        }
    }

    /** [length] pixels of paper as pieces of its picture, three numbers each: where to, where from, how long. */
    fun spans(length: Int): IntArray {
        val inner = PAPER - 2 * TORN
        val out = ArrayList<Int>()
        fun add(to: Int, from: Int, size: Int) { out.add(to); out.add(from); out.add(size) }
        add(0, 0, TORN)
        var at = TORN
        while (at < length - TORN) {
            val size = minOf(inner, length - TORN - at)
            add(at, TORN, size)
            at += size
        }
        add(length - TORN, PAPER - TORN, TORN)
        return out.toIntArray()
    }

    private fun piece(g: GuiGraphicsExtractor, l: Layout, x: Int, y: Int, u: Int, v: Int, w: Int, h: Int, uw: Int, vh: Int) {
        if (w <= 0 || h <= 0) return
        g.blit(RenderPipelines.GUI_TEXTURED, PAPER_PICTURE, l.left + x * PIXEL, l.top + y * PIXEL, u.toFloat(), v.toFloat(),
            w * PIXEL, h * PIXEL, uw, vh, PAPER, PAPER)
    }

    /** The island's name, written large on the paper over the map: in its middle, or left of the search where that is in the way. */
    fun title(g: GuiGraphicsExtractor, font: Font, l: Layout, name: String) {
        val room = l.fieldX - 8 - l.mapX
        val large = font.width(name) * 2 <= room
        val shown = if (large) name else fit(font, name, room)
        val size = if (large) 2 else 1
        val w = font.width(shown) * size
        g.pose().pushMatrix()
        g.pose().translate(titleX(l, w).toFloat(), (l.closeY + BUTTON / 2 - 4 * size + size / 2).toFloat())
        g.pose().scale(size.toFloat(), size.toFloat())
        g.text(font, shown, 0, 0, INK, false)
        g.pose().popMatrix()
    }

    fun titleX(l: Layout, w: Int): Int {
        val middle = (l.left + l.right - w) / 2
        return if (middle + w <= l.fieldX - 8) middle else maxOf(l.mapX, (l.mapX + l.fieldX - 8 - w) / 2)
    }

    // ------------------------------------------------------------------------------------ marks

    /**
     * One of the game's marks with its middle at [x], [y], turned [degrees] clockwise from upright, at
     * whole screen pixels.
     */
    fun mark(g: GuiGraphicsExtractor, mark: Mark, x: Float, y: Float, toScreen: Float, color: Int = WHITE, degrees: Float = 0f) {
        g.pose().pushMatrix()
        g.pose().translate(Math.round(x * toScreen) / toScreen, Math.round(y * toScreen) / toScreen)
        if (degrees != 0f) g.pose().rotate(Math.toRadians(degrees.toDouble()).toFloat())
        picture(g, mark, -MARK / 2, -MARK / 2, MARK, color)
        g.pose().popMatrix()
    }

    private fun picture(g: GuiGraphicsExtractor, mark: Mark, x: Int, y: Int, size: Int, color: Int = WHITE) =
        g.blit(RenderPipelines.GUI_TEXTURED, mark.picture, x, y, 0f, 0f, size, size, 8, 8, 8, 8, color)

    /** The compass, its needle to the north of a map turned by [yaw]. */
    fun compass(g: GuiGraphicsExtractor, l: Layout, yaw: Float) {
        val sprite = Minecraft.getInstance().atlasManager.getAtlasOrThrow(AtlasIds.ITEMS).getSprite(COMPASSES[needle(yaw)])
        g.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, l.compassX, l.compassY, COMPASS, COMPASS)
    }

    /** Which of the compass's pictures points north on a map turned by [yaw]: the first points down, the others go on clockwise. */
    fun needle(yaw: Float): Int = Math.floorMod(Math.round(16 - yaw / (2 * PI) * 32), 32).toInt()

    // ---------------------------------------------------------------------------------- buttons

    /** A button: an item lying on the paper. [on] ones have a check mark, those switched [off] are faint with a red X. */
    fun button(g: GuiGraphicsExtractor, font: Font, x: Int, y: Int, icon: Icon, hovered: Boolean, on: Boolean, off: Boolean) {
        if (hovered) g.blitSprite(RenderPipelines.GUI_TEXTURED, HIGHLIGHT_BACK, x - 4, y - 4, 24, 24)
        val color = if (off) 0x70FFFFFF else WHITE
        when (icon) {
            Icon.MODEL -> g.fakeItem(ItemStack(Items.GRASS_BLOCK), x, y)
            Icon.FLAT -> g.fakeItem(ItemStack(Items.FILLED_MAP), x, y)
            Icon.PLAYER -> Minecraft.getInstance().player?.let { PlayerFaceExtractor.extractRenderState(g, it.skin, x, y, BUTTON) }
            Icon.ZOOM_IN, Icon.ZOOM_OUT -> {
                // The sign where the game counts a stack.
                val spyglass = ItemStack(Items.SPYGLASS)
                g.fakeItem(spyglass, x, y)
                g.itemDecorations(font, spyglass, x, y, if (icon == Icon.ZOOM_IN) "+" else "-")
            }
            Icon.NPCS -> {
                g.blit(RenderPipelines.GUI_TEXTURED, VILLAGER, x, y, 8f, 10f, 16, 16, 8, 8, 64, 64, color)
                g.blit(RenderPipelines.GUI_TEXTURED, VILLAGER, x + 6, y + 10, 26f, 2f, 4, 6, 2, 3, 64, 64, color)
            }
            Icon.WAYPOINTS -> picture(g, Mark.RED_BANNER, x, y, 16, color)
            Icon.CLOSE -> picture(g, Mark.RED_X, x, y, 16)
        }
        if (on) g.blitSprite(RenderPipelines.GUI_TEXTURED, CHECKMARK, x + 9, y + 9, 9, 8)
        if (off) picture(g, Mark.RED_X, x + 9, y + 9, 8)
        if (hovered) g.blitSprite(RenderPipelines.GUI_TEXTURED, HIGHLIGHT_FRONT, x - 4, y - 4, 24, 24)
    }

    // ----------------------------------------------------------------------------------- labels

    fun labelWidth(font: Font, text: String): Int = font.width(text) + 3

    /** A name as the game writes it on maps, its top left corner at [x], [y]. */
    fun label(g: GuiGraphicsExtractor, font: Font, x: Int, y: Int, text: String, color: Int = WHITE) {
        shade(g, x, y, labelWidth(font, text))
        g.text(font, text, x + 2, y + 2, color, false)
    }

    /** What names are written on, [w] wide. */
    fun shade(g: GuiGraphicsExtractor, x: Int, y: Int, w: Int) = g.fill(x, y, x + w, y + LABEL_H, SHADE)

    /** A bar as long as [blocks] blocks are on the map, with its lower left corner at [x], [bottom]. */
    fun scaleBar(g: GuiGraphicsExtractor, font: Font, x: Int, bottom: Int, blocks: Int, length: Int) {
        val text = "$blocks blocks"
        val y = bottom - LABEL_H
        shade(g, x, y, length + font.width(text) + 10)
        val bar = y + 4
        g.fill(x + 3, bar, x + 3 + length, bar + 4, BLACK)
        for (part in 0..2 step 2) g.fill(x + 4 + (length - 2) * part / 4, bar + 1, x + 4 + (length - 2) * (part + 1) / 4, bar + 3, WHITE)
        g.text(font, text, x + length + 8, y + 2, WHITE, false)
    }

    /** The roundest number of blocks whose bar is at most [most] long at [scale] GUI pixels a block. */
    fun barBlocks(scale: Float, most: Int): Int = BAR_BLOCKS.lastOrNull { it * scale <= most } ?: BAR_BLOCKS[0]

    /** The cross at the end of a label, [x], [y] its corner. */
    fun smallCross(g: GuiGraphicsExtractor, x: Int, y: Int, hovered: Boolean) =
        picture(g, Mark.RED_X, x, y, 8, if (hovered) WHITE else 0xC0FFFFFF.toInt())

    // ----------------------------------------------------------------------------------- search

    /** The field to write a name in, with its spyglass. */
    fun field(g: GuiGraphicsExtractor, l: Layout, active: Boolean) {
        g.blitSprite(RenderPipelines.GUI_TEXTURED, if (active) TEXT_FIELD_ACTIVE else TEXT_FIELD, l.fieldX, l.fieldY, FIELD_W, FIELD_H)
        g.blitSprite(RenderPipelines.GUI_TEXTURED, SEARCH, l.fieldX + 2, l.fieldY + 1, 12, 12)
    }

    /** The box around a tooltip, around a list of that size. */
    fun box(g: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int) = TooltipRenderUtil.extractTooltipBackground(g, x, y, w, h, null)

    fun scroller(g: GuiGraphicsExtractor, x: Int, y: Int, h: Int) = g.blitSprite(RenderPipelines.GUI_TEXTURED, SCROLLER, x, y, 3, h)

    /** [text], cut short with an ellipsis where it is wider than [most]. */
    fun fit(font: Font, text: String, most: Int): String {
        if (font.width(text) <= most) return text
        var length = text.length
        while (length > 1 && font.width(text.take(length).trimEnd() + "...") > most) length--
        return text.take(length).trimEnd() + "..."
    }

    /** [color] without what it lets through. */
    fun solid(color: Int): Int = ARGB.opaque(color)

    private val BAR_BLOCKS = intArrayOf(2, 5, 10, 20, 50, 100, 200, 500, 1000)
}
