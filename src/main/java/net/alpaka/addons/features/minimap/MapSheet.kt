package net.alpaka.addons.features.minimap

import net.alpaka.addons.client.gui.AlpakaGuiElementSink
import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.client.gui.MenuAnimations
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import net.minecraft.resources.Identifier
import org.joml.Matrix3x2f
import kotlin.math.cos
import kotlin.math.sin

/**
 * How the full map looks: a parchment that unrolls between two rods, with a border, a ribbon that
 * carries the island's name, a compass rose, stamps for buttons and paper labels.
 *
 * On purpose nothing like the mod's other windows ([net.alpaka.addons.client.gui.AlpakaStyle]):
 * opening it is meant to feel like opening a map. The shapes are worked out by the `core/map_sheet`
 * shader, the icons and the rose are pictures from `tools/BuildMapArt.py`, and it is lettered in its
 * own typefaces (Almendra for the ribbon, Alegreya for the rest), whichever the menus use.
 */
object MapSheet {
    /** Pictures in map_icons.png, in its order. */
    enum class Icon { MODEL, FLAT, PLAYER, ZOOM_IN, ZOOM_OUT, NPCS, WAYPOINTS, CLOSE, FLAG_EDGE, FLAG, CROSS_EDGE, CROSS, OFF, SEARCH }

    const val INK = 0xFF3C2414.toInt()
    const val INK_FAINT = 0xB03C2414.toInt()
    const val RED = 0xFF9E2A21.toInt()
    private const val CREAM = 0xFFF8E9C6.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()

    // How far the parts reach past their shape, for their shadows: the numbers in map_sheet.fsh.
    private const val SHEET_REACH = 10f
    private const val ROLL_REACH = 10f
    private const val RIBBON_REACH = 4f
    private const val STAMP_REACH = 3f
    private const val LABEL_REACH = 2f

    /** From the screen's edges to the middle of the rolls, and to the parchment's top and bottom. */
    private const val SIDE = 18
    private const val TOP = 14
    private const val ROLL = 6f
    /** The border's width: the map begins inside it. */
    private const val BORDER = 5
    /** The smallest screen the map is laid out for. */
    private const val MIN_W = 260
    private const val MIN_H = 190

    const val STAMP = 18
    const val ROSE = 54f
    /** Where the letter N stands, from the rose's middle. */
    private const val NORTH = 28f
    /** Half the width of the seal the N is on. */
    private const val SEAL = 6.5f
    const val LABEL_H = 13
    private const val UNROLL_MS = 520f

    private val ICONS = Identifier.fromNamespaceAndPath("alpaka", "textures/gui/map_icons.png")
    private val ROSE_PICTURE = Identifier.fromNamespaceAndPath("alpaka", "textures/gui/map_rose.png")
    private const val ICON_CELL = 48
    private const val ROSE_CELL = 192

    private val textStyles = arrayOfNulls<Style>(3)
    private val titleStyles = arrayOfNulls<Style>(3)

    /** Where everything is on a screen of this size. The map itself is mapX, mapY, mapW, mapH. */
    class Layout(width: Int, height: Int) {
        private val w = width.coerceAtLeast(MIN_W)
        private val h = height.coerceAtLeast(MIN_H)
        val left = (width - w) / 2 + SIDE
        val top = (height - h) / 2 + TOP
        val right = left + w - 2 * SIDE
        val bottom = top + h - 2 * TOP
        val borderX = left + 16
        val borderY = top + 18
        val borderW = right - left - 32
        val borderH = bottom - top - 38
        val mapX = borderX + BORDER
        val mapY = borderY + BORDER
        val mapW = borderW - 2 * BORDER
        val mapH = borderH - 2 * BORDER
        val originX = mapX + mapW / 2f
        val originY = mapY + mapH / 2f
        val roseX = mapX + mapW - 36f
        val roseY = mapY + mapH - 36f
        /** The line under the map, for what is under the mouse and how to use it. */
        val lineY = borderY + borderH + 4
        val stampX = mapX + 6
        val closeX = mapX + mapW - 6 - STAMP
        fun stampY(index: Int) = mapY + 6 + index * (STAMP + 4)

        /** A screen position as the camera counts it, -1 to 1 across and down the map. */
        fun across(x: Double): Float = ((x - originX) / (mapW / 2.0)).toFloat()
        fun down(y: Double): Float = ((y - originY) / (mapH / 2.0)).toFloat()
        fun onMap(x: Double, y: Double) = x >= mapX && y >= mapY && x < mapX + mapW && y < mapY + mapH
    }

    /** How far the map is unrolled, 0 to 1, for one opened at [openedMs]. */
    fun unrolled(openedMs: Long, nowMs: Long, mode: MenuAnimations.Mode = MenuAnimations.current()): Float {
        if (!mode.enabled()) return 1f
        val t = ((nowMs - openedMs) / (UNROLL_MS * mode.durationScale)).coerceIn(0f, 1f)
        val left = 1f - t
        return 1f - left * left * left
    }

    /** How far the rolls are from the middle, [unrolled] of the way to the sides. */
    fun rollAt(l: Layout, unrolled: Float): Float = ROLL + ((l.right - l.left) / 2f - ROLL) * unrolled

    // ------------------------------------------------------------------------------------ parts

    fun paper(g: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, l: Layout, scale: Float) {
        part(g, sink, MapSheetRenderState.SHEET, l.left.toFloat(), l.top.toFloat(), l.right.toFloat(), l.bottom.toFloat(), SHEET_REACH, WHITE, scale)
    }

    fun border(g: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, l: Layout, scale: Float) {
        part(g, sink, MapSheetRenderState.BORDER, l.borderX.toFloat(), l.borderY.toFloat(),
            (l.borderX + l.borderW).toFloat(), (l.borderY + l.borderH).toFloat(), 0f, WHITE, scale)
    }

    /** The two rolls; they are thick with the map still on them until it is [unrolled]. */
    fun rolls(g: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, l: Layout, unrolled: Float, scale: Float) {
        val middle = (l.left + l.right) / 2f
        val away = rollAt(l, unrolled)
        val thick = 1f - unrolled
        val half = ROLL + 4f * thick
        val color = (Math.round(thick * 255f) shl 24) or 0xFFFFFF
        for (side in -1..1 step 2) {
            val x = middle + side * away
            part(g, sink, MapSheetRenderState.ROLL, x - half, l.top - 9f, x + half, l.bottom + 9f, ROLL_REACH, color, scale)
        }
    }

    /** The lines that run over an old sea chart from its compass rose, turned with the rose. */
    fun rays(g: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, l: Layout, yaw: Float, scale: Float) {
        val pose = Matrix3x2f(g.pose())
        val scissor = sink.`alpaka$currentScissor`()
        val length = (l.mapW + l.mapH).toFloat()
        for (i in 0 until 16) {
            val angle = i * Math.PI / 8 - yaw
            sink.`alpaka$submitElement`(MapMarkRenderState(pose, l.roseX, l.roseY, l.roseX + (sin(angle) * length).toFloat(),
                l.roseY - (cos(angle) * length).toFloat(), 0.3f, if (i % 4 == 0) RAY_MAIN else RAY, scale, scissor))
        }
    }

    /** The rose, [yaw] the way the map is turned; [hovered] while a click would turn it back. */
    fun rose(g: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, font: Font, l: Layout, yaw: Float, hovered: Boolean, scale: Float) {
        val size = if (hovered) ROSE * 1.06f else ROSE
        g.pose().pushMatrix()
        g.pose().translate(l.roseX, l.roseY)
        g.pose().rotate(-yaw)
        g.pose().scale(size / ROSE_CELL, size / ROSE_CELL)
        g.blit(RenderPipelines.GUI_TEXTURED, ROSE_PICTURE, -ROSE_CELL / 2, -ROSE_CELL / 2, 0f, 0f, ROSE_CELL, ROSE_CELL, ROSE_CELL, ROSE_CELL)
        g.pose().popMatrix()
        val x = l.roseX - sin(yaw) * NORTH
        val y = l.roseY - cos(yaw) * NORTH
        val north = text("N")
        // On a small seal of its own, to stand out from the island under it.
        part(g, sink, MapSheetRenderState.STAMP, x - SEAL, y - SEAL, x + SEAL, y + SEAL, STAMP_REACH, INK and 0xFFFFFF, scale)
        g.pose().pushMatrix()
        g.pose().translate(x - font.width(north) / 2f, y - 4f)
        g.text(font, north, 0, 0, RED, false)
        g.pose().popMatrix()
    }

    /** The ribbon over the border with the island's name. */
    fun ribbon(g: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, font: Font, l: Layout, name: String, scale: Float) {
        val most = l.right - l.left - 110
        var shown = name
        while (shown.length > 1 && font.width(title(shown)) > most) shown = shown.dropLast(1)
        if (shown != name) shown = shown.dropLast(1).trimEnd() + "…"
        val title = title(shown)
        val w = font.width(title)
        val half = (w / 2 + 30).coerceAtLeast(70)
        val middle = (l.left + l.right) / 2
        val top = l.borderY - 10
        part(g, sink, MapSheetRenderState.RIBBON, (middle - half).toFloat(), top.toFloat(), (middle + half).toFloat(), top + 24f, RIBBON_REACH, RED, scale)
        g.text(font, title, middle - w / 2 + 1, top + 10, 0x90301008.toInt(), false)
        g.text(font, title, middle - w / 2, top + 9, CREAM, false)
    }

    /**
     * A button: a stamp with an icon. [pressed] ones are filled with red, those switched [off] are faint
     * and crossed out.
     */
    fun stamp(g: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, x: Int, y: Int, icon: Icon, hovered: Boolean, pressed: Boolean,
              off: Boolean, scale: Float) {
        val grow = if (hovered) 1f else 0f
        val ring = (if (hovered || pressed) RED else INK) and 0xFFFFFF
        val fill = if (pressed) 0xE8 else if (hovered) 0x18 else 0
        part(g, sink, MapSheetRenderState.STAMP, x - grow, y - grow, x + STAMP + grow, y + STAMP + grow, STAMP_REACH, (fill shl 24) or ring, scale)
        val color = if (pressed) CREAM else if (off) 0x703C2414 else if (hovered) RED else INK
        val size = STAMP - 6f + grow
        val at = (STAMP - size) / 2f
        icon(g, icon, x + at, y + at, size, color)
        if (off) icon(g, Icon.OFF, x + at, y + at, size, RED)
    }

    fun icon(g: GuiGraphicsExtractor, icon: Icon, x: Float, y: Float, size: Float, color: Int) {
        g.pose().pushMatrix()
        g.pose().translate(x, y)
        g.pose().scale(size / ICON_CELL, size / ICON_CELL)
        g.blit(RenderPipelines.GUI_TEXTURED, ICONS, 0, 0, (icon.ordinal * ICON_CELL).toFloat(), 0f, ICON_CELL, ICON_CELL,
            ICON_CELL, ICON_CELL, ICON_CELL * Icon.entries.size, ICON_CELL, color)
        g.pose().popMatrix()
    }

    fun labelWidth(font: Font, text: String): Int = font.width(text(text)) + 10

    /** A paper label with its top left corner at [x], [y]. */
    fun label(g: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, font: Font, x: Int, y: Int, text: String, scale: Float) {
        val content = text(text)
        slip(g, sink, x, y, font.width(content) + 10, LABEL_H, scale)
        g.text(font, content, x + 5, y + 3, INK, false)
    }

    /** A bar as long as [blocks] blocks are on the map, on a label with its lower left corner at [x], [bottom]. */
    fun scaleBar(g: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, font: Font, x: Int, bottom: Int, blocks: Int, length: Int, scale: Float) {
        val content = text("$blocks blocks")
        val y = bottom - LABEL_H
        slip(g, sink, x, y, length + font.width(content) + 15, LABEL_H, scale)
        val bar = y + 5
        g.fill(x + 5, bar, x + 5 + length, bar + 3, INK)
        for (part in 1..3 step 2) g.fill(x + 5 + length * part / 4, bar + 1, x + 5 + length * (part + 1) / 4 - (if (part == 3) 1 else 0), bar + 2, CREAM)
        g.text(font, content, x + length + 10, y + 3, INK, false)
    }

    /** The roundest number of blocks whose bar is at most [most] long at [scale] GUI pixels a block. */
    fun barBlocks(scale: Float, most: Int): Int = BAR_BLOCKS.lastOrNull { it * scale <= most } ?: BAR_BLOCKS[0]

    /** The paper of a label, of any size. */
    fun slip(g: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, x: Int, y: Int, w: Int, h: Int, scale: Float) =
        part(g, sink, MapSheetRenderState.LABEL, x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), LABEL_REACH, WHITE, scale)

    private fun part(g: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, kind: Int, x0: Float, y0: Float, x1: Float, y1: Float,
                     reach: Float, color: Int, scale: Float) {
        sink.`alpaka$submitElement`(MapSheetRenderState.rect(Matrix3x2f(g.pose()), kind, x0 - reach, y0 - reach, x1 + reach, y1 + reach,
            color, scale, sink.`alpaka$currentScissor`()))
    }

    // ------------------------------------------------------------------------------------- text

    fun text(text: String): Component = Component.literal(text).withStyle(GuiFont.styleOf("map_text", textStyles))

    /** [text], cut short with an ellipsis where it is wider than [most]. */
    fun fit(font: Font, text: String, most: Int): Component {
        var shown = text(text)
        var length = text.length
        while (length > 1 && font.width(shown) > most) shown = text(text.take(--length).trimEnd() + "…")
        return shown
    }

    private fun title(text: String): Component = Component.literal(text).withStyle(GuiFont.styleOf("map_title", titleStyles))

    private const val RAY = 0x263C2414
    private const val RAY_MAIN = 0x4A3C2414
    private val BAR_BLOCKS = intArrayOf(2, 5, 10, 20, 50, 100, 200, 500, 1000)
}
