package net.alpaka.addons.features.dps

import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.client.gui.HudPanel
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.market.Coins
import net.alpaka.addons.features.slayer.SlayerTimer
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import net.minecraft.util.ARGB
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Draws the DPS meter: a title with the current DPS, a graph of the last seconds, and the fight's
 * average, peak, total, time and biggest hit, each as the player picked. Once a fight ends the same
 * card shows its summary - the whole fight's graph and its figures - and then fades out.
 *
 * Like the slayer HUD, the text is laid out a few times a second rather than every frame: the
 * figures are hard to read faster than that anyway, and laying out means formatting and measuring.
 */
object DpsHudRenderer {

    /** What the HUD shows: the editor's sample, the fight going on, or the last one's summary. */
    enum class Mode { PREVIEW, LIVE, SUMMARY }

    private const val LINE_HEIGHT = 10
    private const val GLYPH_HEIGHT = 9
    private const val LABEL_GAP = 12
    private const val TITLE_GAP = 4

    /** The graph: where it starts under the title, how tall it is and the gap to the rows. */
    private const val GRAPH_TOP = 12
    private const val GRAPH_HEIGHT = 14
    private const val GRAPH_GAP = 4

    /** Each bar is two pixels wide with one between, so the bars read as bars at every GUI scale. */
    private const val BAR_WIDTH = 2
    private const val BAR_PITCH = 3

    /** The narrowest the HUD gets with the graph on, so the graph always spans a few seconds. */
    private const val MIN_GRAPH_WIDTH = 90

    private const val REBUILD_INTERVAL_MS = 250L

    private const val COLOR_TITLE = 0xFFFFAA00.toInt()
    private const val COLOR_LABEL = 0xFFAAAAAA.toInt()
    private const val COLOR_VALUE = 0xFFFFFFFF.toInt()
    private const val COLOR_NOTE = 0xFF8A8A8A.toInt()

    /** Below this alpha the font treats the color as opaque, so faded text is left out instead. */
    private const val MIN_TEXT_ALPHA = 8

    private class Row(val label: Component, val value: Component, val valueWidth: Int)

    /** A laid-out HUD. Sizes are unscaled, so a change of the HUD's scale needs no new layout. */
    private class Layout(
        val title: Component,
        val note: Component?,
        val noteX: Int,
        val titleValue: Component,
        val titleValueWidth: Int,
        /** The graph's bars from 0 to 1, oldest first; -1 for a bar from before the fight. Null without a graph. */
        val bars: DoubleArray?,
        /** Whether older bars fade, as in the running graph; the summary's whole fight does not. */
        val fadeOlder: Boolean,
        val rows: List<Row>,
        val rowsTop: Int,
        val width: Int,
        val height: Int,
    )

    private var cached: Layout? = null
    private var cachedAtMs = 0L
    private var cachedMode: Mode? = null
    private var cachedFight: DpsFight? = null
    private var cachedKey = 0
    private var cachedFont: Style? = null

    /**
     * The width the HUD has had since the fight or the settings last changed. It only grows, so the
     * card does not twitch at the edge each time a number gets a digit shorter.
     */
    private var steadyWidth = 0

    /** The editor's sample fight: a slayer boss of half a minute, made once. */
    private val sample: DpsFight by lazy { sampleFight() }

    /** Which mode the HUD is in now: the fight going on, else the summary while it is up, else the sample. */
    @JvmStatic
    fun mode(nowMs: Long): Mode = when {
        DpsMeter.fight != null -> Mode.LIVE
        DpsMeter.summaryOpacity(nowMs) > 0f -> Mode.SUMMARY
        else -> Mode.PREVIEW
    }

    /** Called every frame from the HUD hook. */
    @JvmStatic
    fun render(graphics: GuiGraphicsExtractor) {
        val cfg = AlpakaConfig.instance
        if (!cfg.dpsMeterEnabled) return
        val mc = Minecraft.getInstance()
        if (mc.gui.hud.isHidden() || mc.level == null || mc.player == null) return
        if (mc.gui.screen() != null && mc.gui.screen() !is ChatScreen) return

        val now = System.currentTimeMillis()
        val mode = mode(now)
        if (mode == Mode.PREVIEW) return
        val opacity = if (mode == Mode.SUMMARY) DpsMeter.summaryOpacity(now) else 1f

        val placement = DpsHudElement.visiblePlacement(mc.window.guiScaledWidth, mc.window.guiScaledHeight)
        renderHud(graphics, placement.anchorX, placement.anchorY, cfg.dpsMeterHudScale, mode, opacity)
    }

    /** Draws the HUD with its top-left corner at [x], [y]. Shared with the editor. */
    fun renderHud(graphics: GuiGraphicsExtractor, x: Int, y: Int, scale: Float, mode: Mode, opacity: Float) {
        if (opacity <= 0f) return
        val font = Minecraft.getInstance().font ?: return
        val cfg = AlpakaConfig.instance
        val laid = layout(mode)

        graphics.pose().pushMatrix()
        graphics.pose().translate(x.toFloat(), y.toFloat())
        graphics.pose().scale(scale, scale)

        if (cfg.blurOn(cfg.dpsMeterHudBlur)) {
            HudPanel.submit(graphics, -HudPanel.PAD_X, -HudPanel.PAD_Y, laid.width + HudPanel.PAD_X,
                laid.height + HudPanel.PAD_Y, scale, HudPanel.TINT, opacity)
        }

        val textAlpha = (opacity * 255f).roundToInt()
        if (textAlpha >= MIN_TEXT_ALPHA) {
            val shadow = HudPanel.TEXT_SHADOW
            graphics.text(font, laid.title, 0, 0, faded(COLOR_TITLE, textAlpha), shadow)
            laid.note?.let { graphics.text(font, it, laid.noteX, 0, faded(COLOR_NOTE, textAlpha), shadow) }
            graphics.text(font, laid.titleValue, laid.width - laid.titleValueWidth, 0, faded(COLOR_VALUE, textAlpha), shadow)

            var top = laid.rowsTop
            for (row in laid.rows) {
                graphics.text(font, row.label, 0, top, faded(COLOR_LABEL, textAlpha), shadow)
                graphics.text(font, row.value, laid.width - row.valueWidth, top, faded(COLOR_VALUE, textAlpha), shadow)
                top += LINE_HEIGHT
            }
        }

        laid.bars?.let { drawGraph(graphics, it, laid.width, laid.fadeOlder, cfg.dpsMeterGraphColor, opacity) }
        graphics.pose().popMatrix()
    }

    /**
     * The bars, from the bottom up, each fading from the graph color at its top to a third of it at
     * its foot, with a lighter pixel on top. Under them a dotted line marks the graph's floor, so a
     * quiet stretch still reads as part of the fight.
     */
    private fun drawGraph(graphics: GuiGraphicsExtractor, bars: DoubleArray, width: Int, fadeOlder: Boolean, color: Int, opacity: Float) {
        val count = bars.size
        if (count == 0) return
        val span = count * BAR_PITCH - (BAR_PITCH - BAR_WIDTH)
        val left = (width - span) / 2
        val floor = GRAPH_TOP + GRAPH_HEIGHT
        val rgb = color and 0xFFFFFF
        val cap = lighten(rgb)
        for (i in 0 until count) {
            val value = bars[i]
            if (value < 0.0) continue
            val x0 = left + i * BAR_PITCH
            val x1 = x0 + BAR_WIDTH
            val age = if (fadeOlder && count > 1) 0.45f + 0.55f * i / (count - 1) else 1f
            val strength = age * opacity
            graphics.fill(x0, floor - 1, x1, floor, ARGB.color(alpha(0.22f * strength), rgb))
            val height = if (value > 0.0) maxOf(1, (value * GRAPH_HEIGHT).roundToInt()) else 0
            if (height == 0) continue
            val top = floor - height
            if (height > 1) {
                graphics.fillGradient(x0, top + 1, x1, floor, ARGB.color(alpha(0.9f * strength), rgb), ARGB.color(alpha(0.3f * strength), rgb))
            }
            graphics.fill(x0, top, x1, top + 1, ARGB.color(alpha(strength), cap))
        }
    }

    private fun alpha(strength: Float): Int = (strength.coerceIn(0f, 1f) * 255f).roundToInt()

    private fun faded(color: Int, alpha: Int): Int = ARGB.color(alpha, color and 0xFFFFFF)

    /** The color a third of the way to white, for the bars' tops. */
    private fun lighten(rgb: Int): Int {
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        return ((r + (255 - r) / 3) shl 16) or ((g + (255 - g) / 3) shl 8) or (b + (255 - b) / 3)
    }

    /** The settings the layout depends on besides the mode and the fight, as one number. */
    private fun settingsKey(): Int {
        val cfg = AlpakaConfig.instance
        var key = cfg.dpsMeterCount
        if (cfg.dpsMeterShowGraph) key = key or (1 shl 4)
        if (cfg.dpsMeterShowAverage) key = key or (1 shl 5)
        if (cfg.dpsMeterShowPeak) key = key or (1 shl 6)
        if (cfg.dpsMeterShowTotal) key = key or (1 shl 7)
        if (cfg.dpsMeterShowTime) key = key or (1 shl 8)
        if (cfg.dpsMeterShowBiggestHit) key = key or (1 shl 9)
        return key
    }

    /** The current layout, laid out again when it went stale or what it shows changed. */
    private fun layout(mode: Mode): Layout {
        val now = System.currentTimeMillis()
        val fight = when (mode) {
            Mode.LIVE -> DpsMeter.fight
            Mode.SUMMARY -> DpsMeter.lastFight
            Mode.PREVIEW -> null
        } ?: sample
        val key = settingsKey()
        val cfg = AlpakaConfig.instance
        val smooth = cfg.smoothOn(cfg.dpsMeterHudSmoothFont)
        val fontStyle = if (smooth) GuiFont.style() else Style.EMPTY

        val existing = cached
        val sameShape = cachedMode == mode && cachedFight === fight && cachedKey == key && cachedFont == fontStyle
        if (existing != null && sameShape && (mode == Mode.SUMMARY || mode == Mode.PREVIEW || now - cachedAtMs < REBUILD_INTERVAL_MS)) {
            return existing
        }
        if (!sameShape) steadyWidth = 0

        val built = build(mode, fight, if (mode == Mode.PREVIEW) fight.lastHitMs else now, smooth)
        cached = built
        cachedAtMs = now
        cachedMode = mode
        cachedFight = fight
        cachedKey = key
        cachedFont = fontStyle
        return built
    }

    private fun build(mode: Mode, fight: DpsFight, nowMs: Long, smooth: Boolean): Layout {
        val cfg = AlpakaConfig.instance
        val font = Minecraft.getInstance().font
        fun text(value: String): Component = HudPanel.text(Component.literal(value), smooth)
        val around = cfg.dpsMeterCount == DpsAttribution.COUNT_AROUND_YOU

        val title: String
        val titleValue: String
        val note: String?
        if (mode == Mode.SUMMARY) {
            title = "Last Fight"
            titleValue = SlayerTimer.format(fight.durationMs())
            note = if (around) "(around you)" else if (fight.othersNear) "(others near)" else null
        } else {
            title = if (around) "DPS Around You" else "DPS"
            titleValue = Coins.compact(fight.currentDps(nowMs))
            note = if (!around && fight.othersNear) "(others near)" else null
        }

        val titleText = text(title)
        val noteText = note?.let(::text)
        val valueText = text(titleValue)
        val titleWidth = font.width(titleText)
        val noteX = titleWidth + TITLE_GAP
        val noteWidth = noteText?.let { font.width(it) + TITLE_GAP } ?: 0
        val titleValueWidth = font.width(valueText)
        var width = titleWidth + noteWidth + LABEL_GAP + titleValueWidth

        val rows = ArrayList<Row>(5)
        fun row(label: String, value: String) {
            val valueComponent = text(value)
            rows.add(Row(text(label), valueComponent, font.width(valueComponent)))
        }
        if (cfg.dpsMeterShowAverage) row("Average", Coins.compact(fight.averageDps()))
        if (cfg.dpsMeterShowPeak) row("Peak", Coins.compact(fight.peakDps()))
        if (cfg.dpsMeterShowTotal) row("Total", Coins.compact(fight.total.toDouble()))
        // The summary's title already says how long the fight was.
        if (cfg.dpsMeterShowTime && mode != Mode.SUMMARY) row("Time", SlayerTimer.format(fight.durationMs()))
        if (cfg.dpsMeterShowBiggestHit) row("Biggest Hit", Coins.compact(fight.biggestHit.toDouble()))
        for (row in rows) width = maxOf(width, font.width(row.label) + LABEL_GAP + row.valueWidth)

        val graph = cfg.dpsMeterShowGraph
        if (graph) width = maxOf(width, MIN_GRAPH_WIDTH)
        width = maxOf(width, steadyWidth)
        steadyWidth = width

        val bars = if (graph) {
            val count = (width + BAR_PITCH - BAR_WIDTH) / BAR_PITCH
            val values = if (mode == Mode.SUMMARY) fight.fightBars(count) else DoubleArray(count).also { fight.liveBars(nowMs, count, it) }
            normalize(values)
        } else {
            null
        }

        val rowsTop = if (graph) GRAPH_TOP + GRAPH_HEIGHT + GRAPH_GAP else LINE_HEIGHT + 2
        val height = when {
            rows.isNotEmpty() -> rowsTop + (rows.size - 1) * LINE_HEIGHT + GLYPH_HEIGHT
            graph -> GRAPH_TOP + GRAPH_HEIGHT
            else -> GLYPH_HEIGHT
        }
        return Layout(titleText, noteText, noteX, valueText, titleValueWidth, bars, mode != Mode.SUMMARY, rows, rowsTop, width, height)
    }

    /** The bars as shares of the highest one; a bar from before the fight stays -1. */
    private fun normalize(values: DoubleArray): DoubleArray {
        var max = 0.0
        for (value in values) if (value > max) max = value
        if (max <= 0.0) return values
        for (i in values.indices) if (values[i] > 0.0) values[i] = values[i] / max
        return values
    }

    /** Unscaled width and height, for the editor's box. */
    fun width(mode: Mode): Int = layout(mode).width

    fun height(mode: Mode): Int = layout(mode).height

    /** The box's size on screen at [scale]. */
    fun scaledWidth(mode: Mode, scale: Float): Int = ceil(width(mode) * scale).toInt()

    fun scaledHeight(mode: Mode, scale: Float): Int = ceil(height(mode) * scale).toInt()

    /**
     * Half a minute on a slayer boss: steady hits four times a second with a crit now and then, the
     * odd big ability hit, and a slow start while the boss spawns. Seeded, so the editor shows the
     * same picture every time.
     */
    private fun sampleFight(): DpsFight {
        val random = java.util.Random(26L)
        val start = 0L
        val fight = DpsFight(start, 3_000L)
        var time = start
        while (time <= 28_700L) {
            val ramp = (0.35 + time / 9_000.0).coerceAtMost(1.0)
            val crit = random.nextInt(4) == 0
            val base = 160_000.0 + random.nextInt(90_000)
            val amount = (base * ramp * (if (crit) 2.6 else 1.0)).toLong()
            fight.record(time, amount, crit)
            if (random.nextInt(18) == 0) fight.record(time, 1_400_000L + random.nextInt(900_000), true)
            time += 250L
        }
        return fight
    }
}
