package net.alpaka.addons.features.deathrecap

import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.client.gui.HudPanel
import net.alpaka.addons.client.gui.ModernGuiUtils
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.wheel.WheelMesh
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.Style
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Draws the death recap card:
 *
 *     ☠ Killed by Glacite Mutt                     Glacite Tunnels
 *     ┌────────────────────┐  -2,140 ❤   1.2s before
 *     │ health, 10 seconds │  -1,320 ❤   4.1s before
 *     └────────────────────┘  -900 ❤     at death
 *     Full health to 0 in 4.1s · Nearby: Glacite Mutt x2, Glacite Walker
 *
 * The title says what the death line said, the graph how the health went, the rows the biggest hits
 * and when they landed, and the last line how fast it went and what was around. The card is laid out
 * once per death, font and label ([Layout]) and only drawn per frame, while it is up.
 *
 * It looks like the mod's notices - the same glass, tint and flat text - since it is one: something
 * that happened, shown for a while and gone again.
 */
object DeathRecapRenderer {

    private const val PAD_X = 7
    private const val PAD_Y = 6
    private const val GLYPH = 9
    private const val ROW = 11
    private const val GRAPH_W = 100
    /** As tall as the three hit rows beside it. */
    private const val GRAPH_H = 3 * ROW - 2
    private const val COL_GAP = 10
    private const val GAP = 5
    /** Between the columns of a hit row. */
    private const val CELL_GAP = 6
    /** Between the title and the place right of it. */
    private const val RIGHT_GAP = 12
    private const val MIN_W = 200
    private const val MAX_W = 300
    /** How far the card drops in from above while it fades in. */
    private const val SLIDE = 6

    private const val SKULL = 0xFFFF5555.toInt()
    private const val TEXT = AlpakaStyle.HUD_TEXT
    private const val SOFT = AlpakaStyle.HUD_TEXT_SOFT
    private const val MUTED = 0xFF8E8E8E.toInt()
    private const val DAMAGE = 0xFFFF6B6B.toInt()
    private const val TAG = 0xFFFFB347.toInt()
    private const val LINE = 0xFFFF6B6B.toInt()
    private const val AREA = 0x38FF5555
    private const val DROP = 0xFFFFFFFF.toInt()
    private const val GRAPH_BG = 0x14FFFFFF
    private const val TICK = 0x40FFFFFF
    private const val BLUR_TINT = 0x8C000000.toInt()
    private const val PANEL = (0xE0 shl 24) or (AlpakaStyle.HUD_PANEL and 0xFFFFFF)

    /** The card laid out: its texts, built once, and where they go. */
    private class Layout(
        val recap: DeathRecap,
        val labelKey: Long,
        val style: Style,
        val generation: Int,
        val nearbyOn: Boolean,
        val width: Int,
        val height: Int,
        val title: Component,
        val right: Component?,
        val rightX: Int,
        val rows: List<Row>,
        val rowsX: Int,
        /** One line, or two when the speed and the mobs do not fit side by side. */
        val footer: List<Component>,
        val footerY: Int,
        /** The hits whose drops the graph draws brighter, by when they landed. */
        val highlighted: LongArray,
    )

    private class Row(val amount: Component?, val amountX: Int, val time: Component?, val timeX: Int,
                      val tag: Component?, val tagX: Int)

    private var cached: Layout? = null
    private var sample: DeathRecap? = null

    /** Called every frame from the HUD hook. */
    @JvmStatic
    fun render(graphics: GuiGraphicsExtractor) {
        val cfg = AlpakaConfig.instance
        if (!cfg.deathRecapEnabled) return
        val now = System.currentTimeMillis()
        val shown = DeathRecapFeature.shown(now) ?: return
        val mc = Minecraft.getInstance()
        if (mc.gui.hud.isHidden() || mc.level == null) return
        if (mc.gui.screen() != null && mc.gui.screen() !is ChatScreen) return
        val font = mc.font ?: return

        val layout = layout(font, shown.recap, shown.index, shown.count, shown.fromKey, now)
        val placement = DeathRecapHudElement.placement(layout.width, layout.height, mc.window.guiScaledWidth, mc.window.guiScaledHeight)
        draw(graphics, font, layout, placement[0], placement[1], DeathRecapHudElement.scale(), shown.visibility)
    }

    /** The card at an explicit place, for the HUD editor: the last death, or the sample before one. */
    fun renderPreview(graphics: GuiGraphicsExtractor, x: Int, y: Int, scale: Float) {
        val font = Minecraft.getInstance().font ?: return
        val layout = layout(font, previewRecap(), 0, 1, false, System.currentTimeMillis())
        draw(graphics, font, layout, x, y, scale, 1.0f)
    }

    /** The card's unscaled width and height as the editor's preview draws it. */
    fun previewSize(): IntArray {
        val font = Minecraft.getInstance().font ?: return intArrayOf(MIN_W + 2 * PAD_X, 70)
        val layout = layout(font, previewRecap(), 0, 1, false, System.currentTimeMillis())
        return intArrayOf(layout.width, layout.height)
    }

    /** The card's unscaled size while it is up in game, or null while it is not. */
    fun shownSize(): IntArray? {
        val shown = DeathRecapFeature.shown(System.currentTimeMillis()) ?: return null
        val font = Minecraft.getInstance().font ?: return null
        val layout = layout(font, shown.recap, shown.index, shown.count, shown.fromKey, System.currentTimeMillis())
        return intArrayOf(layout.width, layout.height)
    }

    private fun previewRecap(): DeathRecap {
        DeathRecapFeature.latest()?.let { return it }
        return sample ?: DeathRecapSample.recap(System.currentTimeMillis()).also { sample = it }
    }

    private fun draw(graphics: GuiGraphicsExtractor, font: Font, layout: Layout, x: Int, y: Int, scale: Float, shown: Float) {
        val cfg = AlpakaConfig.instance
        graphics.pose().pushMatrix()
        graphics.pose().translate(x.toFloat(), y - (1.0f - shown) * SLIDE * scale)
        graphics.pose().scale(scale, scale)
        if (cfg.blurOn(cfg.deathRecapBlur)) {
            // The panel fades as a whole, blur included, rather than through its tint alone.
            HudPanel.submit(graphics, 0, 0, layout.width, layout.height, scale, BLUR_TINT, shown)
        } else {
            ModernGuiUtils.drawPanelShadow(graphics, 0, 0, layout.width, layout.height, HudPanel.RADIUS, shown)
            ModernGuiUtils.drawRoundedRect(graphics, 0, 0, layout.width, layout.height, HudPanel.RADIUS, faded(PANEL, shown))
        }

        // Flat, as on a notice: the card's box gives the contrast a shadow would.
        val shadow = HudPanel.DENSE_PANEL_TEXT_SHADOW
        val white = faded(0xFFFFFFFF.toInt(), shown)
        graphics.text(font, layout.title, PAD_X, PAD_Y, white, shadow)
        layout.right?.let { graphics.text(font, it, layout.rightX, PAD_Y, white, shadow) }

        val bodyY = PAD_Y + GLYPH + GAP
        drawGraph(graphics, layout, PAD_X, bodyY, scale, shown)
        for ((i, row) in layout.rows.withIndex()) {
            val rowY = bodyY + i * ROW + 1
            row.amount?.let { graphics.text(font, it, layout.rowsX + row.amountX, rowY, white, shadow) }
            row.time?.let { graphics.text(font, it, layout.rowsX + row.timeX, rowY, white, shadow) }
            row.tag?.let { graphics.text(font, it, layout.rowsX + row.tagX, rowY, white, shadow) }
        }
        for ((i, line) in layout.footer.withIndex()) graphics.text(font, line, PAD_X, layout.footerY + i * ROW, white, shadow)
        graphics.pose().popMatrix()
    }

    /**
     * The health as steps, the way the action bar reported it: flat while it held, straight down or
     * up where it changed. The drops of the listed hits are drawn brighter, so the eye finds them.
     */
    private fun drawGraph(graphics: GuiGraphicsExtractor, layout: Layout, gx: Int, gy: Int, scale: Float, shown: Float) {
        ModernGuiUtils.drawRoundedRect(graphics, gx, gy, GRAPH_W, GRAPH_H, 2, faded(GRAPH_BG, shown))
        val recap = layout.recap
        val window = recap.windowMs.toFloat()
        // A tick every two seconds along the bottom, to place "1.2s before" on the graph.
        for (second in 2..8 step 2) {
            val tx = gx + GRAPH_W - (second * 1000 / window * GRAPH_W).roundToInt()
            graphics.fill(tx, gy + GRAPH_H - 2, tx + 1, gy + GRAPH_H, faded(TICK, shown))
        }
        if (!recap.hasHealth()) return

        val mesh = WheelMesh(1.0f / (Minecraft.getInstance().window.guiScale.toFloat() * scale))
        val top = gy + 1.5f
        val bottom = (gy + GRAPH_H).toFloat()
        val span = bottom - top
        fun xOf(offset: Long): Float = gx + ((offset + window) / window).coerceIn(0.0f, 1.0f) * GRAPH_W
        fun yOf(value: Float): Float = bottom - (value / recap.top).coerceIn(0.0f, 1.0f) * span

        val steps = recap.steps
        val area = faded(AREA, shown)
        for (i in 0 until steps.size - 1) {
            val x0 = xOf(steps[i].offsetMs)
            val x1 = xOf(steps[i + 1].offsetMs)
            if (x1 <= x0) continue
            val y = yOf(steps[i].value)
            mesh.quad(x0, y, area, x0, bottom, area, x1, bottom, area, x1, y, area)
        }
        val line = faded(LINE, shown)
        val drop = faded(DROP, shown)
        for (i in 0 until steps.size - 1) {
            val x0 = xOf(steps[i].offsetMs)
            val x1 = xOf(steps[i + 1].offsetMs)
            val y0 = yOf(steps[i].value)
            val y1 = yOf(steps[i + 1].value)
            if (x1 > x0) bar(mesh, x0, y0 - 0.5f, x1, y0 + 0.5f, line)
            val bright = steps[i + 1].offsetMs in layout.highlighted
            val half = if (bright) 0.7f else 0.5f
            bar(mesh, x1 - half, minOf(y0, y1) - 0.5f, x1 + half, maxOf(y0, y1) + 0.5f, if (bright) drop else line)
        }
        mesh.submit(graphics)
    }

    /** An axis-aligned bar with feathered edges, so a line between pixels stays smooth. */
    private fun bar(mesh: WheelMesh, x0: Float, y0: Float, x1: Float, y1: Float, color: Int) {
        mesh.convexPolygon(floatArrayOf(x0, y0, x1, y0, x1, y1, x0, y1), color)
    }

    private fun layout(font: Font, recap: DeathRecap, index: Int, count: Int, fromKey: Boolean, now: Long): Layout {
        val cfg = AlpakaConfig.instance
        val smooth = cfg.smoothOn(cfg.deathRecapSmoothFont)
        val style = if (smooth) GuiFont.style() else Style.EMPTY
        val generation = AlpakaStyle.fontGeneration
        val labelKey = if (fromKey) labelKey(index, count, now - recap.timeMs) else -1L
        val nearbyOn = recap.mobs != null
        val old = cached
        if (old != null && old.recap === recap && old.labelKey == labelKey && old.style == style &&
            old.generation == generation && old.nearbyOn == nearbyOn) return old
        val built = build(font, recap, labelKey, style, generation, index, count, fromKey, now)
        cached = built
        return built
    }

    /**
     * What the label right of the title depends on, as a number: the place while the card shows a
     * death as it happens, its position and age once the key brought it back. The age is counted in
     * seconds for the first minute and in minutes after, as it is written.
     */
    private fun labelKey(index: Int, count: Int, ageMs: Long): Long {
        val seconds = (ageMs / 1000L).coerceAtLeast(0L)
        val age = if (seconds < 60) seconds else 60 + seconds / 60
        return (index.toLong() shl 48) or (count.toLong() shl 40) or age
    }

    private fun build(font: Font, recap: DeathRecap, labelKey: Long, style: Style, generation: Int,
                      index: Int, count: Int, fromKey: Boolean, now: Long): Layout {
        fun text(s: String, color: Int): MutableComponent = text(s, color, style)

        // Title: the skull, the line's words, the killer in Hypixel's color for it.
        val line = recap.line
        val title = text("☠ ", SKULL)
        if (line.killer() != null) {
            title.append(text(line.titleLead(), SOFT))
            title.append(text(line.killer(), if (recap.killerColor != 0) recap.killerColor else TEXT))
        } else {
            title.append(text(line.title(), TEXT))
        }
        val titleW = font.width(title)

        val rightText = if (fromKey) "${index + 1}/$count · ${age(now - recap.timeMs)}" else recap.place
        val right = rightText?.let { text(it, MUTED) }
        val rightW = right?.let { font.width(it) } ?: 0

        // The hit rows, in three columns: amount right-aligned, then when, then what else.
        val amounts = ArrayList<Component>()
        val times = ArrayList<Component>()
        val tags = ArrayList<Component?>()
        for (hit in recap.hits) {
            amounts.add(text(amount(recap, hit.amount), DAMAGE))
            times.add(text(if (hit.fatal) "at death" else before(-hit.offsetMs), MUTED))
            tags.add(if (hit.tag == HitTag.NONE) null else text(hit.tag.label, TAG))
        }
        val rows = ArrayList<Row>()
        var rowsW: Int
        if (amounts.isEmpty()) {
            val note = text(if (recap.hasHealth()) "No hits seen" else "No health seen before it", MUTED)
            rows.add(Row(note, 0, null, 0, null, 0))
            rowsW = font.width(note)
        } else {
            val amountW = amounts.maxOf { font.width(it) }
            val timeW = times.maxOf { font.width(it) }
            val tagX = amountW + CELL_GAP + timeW + CELL_GAP
            rowsW = amountW + CELL_GAP + timeW
            for (i in amounts.indices) {
                val tag = tags[i]
                if (tag != null) rowsW = max(rowsW, tagX + font.width(tag))
                rows.add(Row(amounts[i], amountW - font.width(amounts[i]), times[i], amountW + CELL_GAP, tag, tagX))
            }
        }

        val inner = (max(max(titleW, GRAPH_W + COL_GAP + rowsW), MIN_W)).coerceAtMost(MAX_W)
        // The place only where it fits beside the title; the title is what matters.
        val showRight = right != null && titleW + RIGHT_GAP + rightW <= max(inner, MIN_W)
        val innerW = if (showRight) max(inner, titleW + RIGHT_GAP + rightW).coerceAtMost(MAX_W) else inner

        val footer = footer(font, recap, style, innerW)
        val footerY = PAD_Y + GLYPH + GAP + GRAPH_H + GAP
        val height = (if (footer.isNotEmpty()) footerY + (footer.size - 1) * ROW + GLYPH else footerY - GAP) + PAD_Y
        val width = innerW + 2 * PAD_X
        return Layout(
            recap, labelKey, style, generation, recap.mobs != null, width, height, title,
            if (showRight) right else null, width - PAD_X - rightW, rows, PAD_X + GRAPH_W + COL_GAP,
            footer, footerY, LongArray(recap.hits.size) { recap.hits[it].offsetMs },
        )
    }

    /**
     * How fast it went, and what was around: "Full health to 0 in 4.1s · Nearby: Glacite Mutt x2".
     * The mobs get a line of their own when both do not fit on one; a line still too long is cut
     * with an ellipsis.
     */
    private fun footer(font: Font, recap: DeathRecap, style: Style, width: Int): List<Component> {
        val speed = ArrayList<Pair<String, Int>>()
        if (recap.hasHealth() && recap.peak > 0.0f) {
            val from = if (recap.peak >= recap.maxHealth * 0.99f) "Full health" else amountPlain(recap, recap.peak)
            speed.add(from to TEXT)
            if (recap.fallMs < 100L) {
                speed.add(" to 0 at once" to SOFT)
            } else {
                speed.add(" to 0 in " to SOFT)
                speed.add(seconds(recap.fallMs) to TEXT)
            }
        }
        val nearby = ArrayList<Pair<String, Int>>()
        val mobs = recap.mobs
        if (mobs != null) {
            nearby.add("Nearby: " to SOFT)
            if (mobs.isEmpty()) {
                nearby.add("none in sight" to MUTED)
            } else {
                mobs.forEachIndexed { i, mob ->
                    if (i > 0) nearby.add(", " to MUTED)
                    nearby.add(mob.name() to TEXT)
                    if (mob.count() > 1) nearby.add(" x${mob.count()}" to MUTED)
                }
                if (recap.moreMobs > 0) nearby.add(" +${recap.moreMobs}" to MUTED)
            }
        }
        if (speed.isEmpty() || nearby.isEmpty()) {
            val only = speed.ifEmpty { nearby }
            return if (only.isEmpty()) emptyList() else listOf(fit(font, only, style, width))
        }
        val both = speed + listOf(" · " to MUTED) + nearby
        if (both.sumOf { (s, color) -> font.width(text(s, color, style)) } <= width) return listOf(fit(font, both, style, width))
        return listOf(fit(font, speed, style, width), fit(font, nearby, style, width))
    }

    private fun text(s: String, color: Int, style: Style): MutableComponent =
        Component.literal(s).withStyle(style.withColor(color and 0xFFFFFF))

    /** The parts as one line, cut to the width with an ellipsis. */
    private fun fit(font: Font, parts: List<Pair<String, Int>>, style: Style, width: Int): Component {
        fun text(s: String, color: Int): MutableComponent = text(s, color, style)
        val ellipsis = text("…", MUTED)
        val ellipsisW = font.width(ellipsis)
        val out = Component.empty()
        var used = 0
        for ((s, color) in parts) {
            val piece = text(s, color)
            val w = font.width(piece)
            if (used + w <= width) {
                out.append(piece)
                used += w
                continue
            }
            // The part that fits, then the ellipsis.
            var cut = s.length
            while (cut > 0 && used + font.width(text(s.substring(0, cut).trimEnd(), color)) + ellipsisW > width) cut--
            if (cut > 0) out.append(text(s.substring(0, cut).trimEnd(), color))
            out.append(ellipsis)
            break
        }
        return out
    }

    /** "-2,140 ❤", or "-35%" without SkyBlock's numbers. */
    private fun amount(recap: DeathRecap, value: Float): String = "-" + amountPlain(recap, value)

    private fun amountPlain(recap: DeathRecap, value: Float): String =
        if (recap.absolute) String.format(Locale.US, "%,d ❤", value.roundToInt()) else "${value.roundToInt()}%"

    /** "1.2s before". */
    private fun before(ms: Long): String = seconds(ms) + " before"

    /** "1.2s", "12s" from ten seconds on. */
    private fun seconds(ms: Long): String {
        val s = ms / 1000.0
        return if (s < 10.0) String.format(Locale.ROOT, "%.1fs", s) else "${s.roundToInt()}s"
    }

    /** "12s ago", "3m ago", "2h ago". */
    private fun age(ms: Long): String {
        val seconds = (ms / 1000L).coerceAtLeast(0L)
        return when {
            seconds < 60 -> "${seconds}s ago"
            seconds < 3600 -> "${seconds / 60}m ago"
            else -> "${seconds / 3600}h ago"
        }
    }

    /** A color with its alpha scaled by how far in the card is; never below what the font draws as transparent. */
    private fun faded(color: Int, shown: Float): Int {
        val alpha = ((color ushr 24) * shown).roundToInt().coerceIn(4, 255)
        return (alpha shl 24) or (color and 0xFFFFFF)
    }
}
