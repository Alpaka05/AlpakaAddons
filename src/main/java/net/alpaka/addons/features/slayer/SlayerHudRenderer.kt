package net.alpaka.addons.features.slayer

import java.util.Locale
import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.client.gui.HudPanel
import net.alpaka.addons.client.hud.HudBounds
import net.alpaka.addons.config.AlpakaConfig
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Draws the slayer session HUD: a stack of one-line statistics for the slayer currently being run.
 *
 * The HUD is deliberately absent unless a slayer quest is on the sidebar, so it never sits on screen
 * during unrelated play, and it only ever describes the one slayer in progress.
 *
 * Every figure shown is rebuilt on a timer rather than per frame - see [REBUILD_INTERVAL_MS]. Laying
 * the rows out means formatting numbers and measuring text, which at a few hundred frames a second is
 * a lot of work to redo for text that changes at most once a second.
 */
object SlayerHudRenderer {

    private const val LINE_HEIGHT = 10

    /** Gap between the label column and the value column, in unscaled pixels. */
    private const val LABEL_GAP = 5

    /**
     * Gap between the bold title and the pause note beside it, in unscaled pixels.
     *
     * Wider than [LABEL_GAP] on purpose. The title is the only bold row, and bold glyphs carry an
     * extra pixel of advance plus a second offset draw, so the same numeric gap that looks right
     * after a regular label reads as the pause note touching the word "Slayer". It is also its own
     * constant rather than reusing the label column, so the spacing no longer depends on whichever
     * stat label happens to be widest.
     */
    private const val TITLE_GAP = 14

    /** Height of one glyph row, used for the last line's contribution to the total height. */
    private const val GLYPH_HEIGHT = 9

    /**
     * How long a laid-out HUD is reused before being rebuilt.
     *
     * The session figures only move when a boss dies (see
     * [SlayerSessionTracker.Session.activeMsAtLastKill]); what still moves on its own is the Bear's
     * countdown and the Ham Radio's count. A quarter second is well inside "instant" for a reader
     * while cutting the work to a handful of rebuilds a second regardless of frame rate. A change to which lines are shown
     * bypasses this entirely and rebuilds at once, so ticking a box in the config is never laggy.
     */
    private const val REBUILD_INTERVAL_MS = 250L

    private const val COLOR_TITLE = 0xFFFFAA00.toInt()
    private const val COLOR_LABEL = 0xFFAAAAAA.toInt()
    private const val COLOR_VALUE = 0xFFFFFFFF.toInt()
    private const val COLOR_GOOD = 0xFF55FF55.toInt()
    private const val COLOR_PAUSED = 0xFFFF5555.toInt()
    private const val COLOR_WARN = 0xFFFFFF55.toInt()

    /**
     * One rendered row: a label, a value, and the color the value is drawn in.
     *
     * [spansColumns] marks a row that is prose rather than a label/value pair - the title and its
     * pause note. Such a row is laid out from its own width instead of the shared value column.
     */
    data class Line(
        val label: String,
        val value: String,
        val valueColor: Int,
        val spansColumns: Boolean = false
    )

    /**
     * A laid-out HUD, cached between rebuilds.
     *
     * Sizes are stored unscaled so a change to the HUD's scale - which the editor does on every
     * scroll notch - needs no rebuild, only a multiply.
     */
    private class Layout(
        val rows: List<Line>,
        val labelWidth: Int,
        val unscaledWidth: Int,
        val unscaledHeight: Int,
        /** Where each row's value starts, parallel to [rows]. Precomputed to keep drawing measure-free. */
        val valueXs: IntArray,
        /**
         * The rows as drawable Components, parallel to [rows].
         *
         * Built here rather than in the draw loop, which wrapped every label and value in a fresh
         * Component on every frame - up to eighteen throwaway objects a frame for text the cache
         * has already established does not change.
         */
        val labelTexts: Array<Component>,
        val valueTexts: Array<Component?>
    )

    private var cached: Layout? = null
    private var cachedAtMs = 0L
    private var cachedType: SlayerType? = null
    private var cachedPreview = false
    private var cachedToggles = 0
    private var cachedPauseReason: SlayerSessionTracker.PauseReason? = null
    /** The font the cached rows were measured in; a different one means every width is off. */
    private var cachedFont: Style? = null
    /** The Vengeance countdown as last laid out, in tenths of a second; it moves faster than the cache. */
    private var cachedVengeance = Long.MIN_VALUE

    /**
     * Which lines are switched on, as a bitmask.
     *
     * Compared against the cache so that toggling a line in the config takes effect on the very next
     * frame instead of up to [REBUILD_INTERVAL_MS] later.
     */
    private fun toggleMask(): Int {
        val cfg = AlpakaConfig.instance
        var mask = 0
        if (cfg.slayerHudShowTitle) mask = mask or (1 shl 0)
        if (cfg.slayerHudShowTotalXp) mask = mask or (1 shl 1)
        if (cfg.slayerHudShowSessionXp) mask = mask or (1 shl 2)
        if (cfg.slayerHudShowXpPerHour) mask = mask or (1 shl 3)
        if (cfg.slayerHudShowBossCount) mask = mask or (1 shl 4)
        if (cfg.slayerHudShowAvgBossTime) mask = mask or (1 shl 5)
        if (cfg.slayerHudShowBossesPerHour) mask = mask or (1 shl 6)
        if (cfg.slayerHudShowSessionTime) mask = mask or (1 shl 7)
        if (cfg.slayerHudShowSinceRngDrop) mask = mask or (1 shl 8)
        if (cfg.slayerHudShowBear) mask = mask or (1 shl 9)
        if (cfg.slayerHudBearBlazeOnly) mask = mask or (1 shl 10)
        if (cfg.slayerHudShowRadio) mask = mask or (1 shl 11)
        if (cfg.slayerHudShowVengeance) mask = mask or (1 shl 12)
        return mask
    }

    /** The current layout, rebuilding only when it has gone stale or its inputs changed. */
    private fun layout(type: SlayerType?, preview: Boolean): Layout {
        val now = System.currentTimeMillis()
        val toggles = toggleMask()
        val smoothFont = AlpakaConfig.instance.smoothOn(AlpakaConfig.instance.slayerHudSmoothFont)
        // Only the cache key: the rows themselves go through HudPanel.text like every other HUD's.
        // The style still names the face and its GUI-scale variant, so switching either rebuilds.
        val fontStyle = if (smoothFont) GuiFont.style() else Style.EMPTY

        // Pause state is part of the key rather than left to the timer, so clicking the HUD to hold
        // the clock reads back immediately instead of up to a quarter second later.
        val pauseReason = if (preview) null else SlayerSessionTracker.pauseReason()
        // The Vengeance line counts down in tenths, faster than REBUILD_INTERVAL_MS, so its own value is
        // part of the key: the layout is redone only when that tenth (or its colour) changes.
        val vengeance = vengeanceKey(type, preview)

        val existing = cached
        if (existing != null &&
            cachedType == type &&
            cachedPreview == preview &&
            cachedToggles == toggles &&
            cachedPauseReason == pauseReason &&
            cachedFont == fontStyle &&
            cachedVengeance == vengeance &&
            now - cachedAtMs < REBUILD_INTERVAL_MS
        ) {
            return existing
        }

        val rows = buildRows(type, preview)
        val font = Minecraft.getInstance().font

        val labelWidth: Int
        val width: Int
        val height: Int
        val valueXs: IntArray
        val labelTexts: Array<Component>
        val valueTexts: Array<Component?>
        if (rows.isEmpty() || font == null) {
            labelWidth = 0
            width = 0
            height = 0
            valueXs = IntArray(0)
            labelTexts = emptyArray()
            valueTexts = emptyArray()
        } else {
            // Spanning rows are excluded from the label column deliberately: the title is by far the
            // widest label, and letting it set the column pushed every stat value across the HUD to
            // clear a name none of them line up with.
            // Measured without concatenating a spacer onto every label, which would allocate a
            // throwaway string per row per rebuild.
            // Measured as the Components that are drawn, so a row in the menu font is measured in it.
            labelTexts = Array(rows.size) { HudPanel.text(Component.literal(rows[it].label), smoothFont) }
            // Each label measured once, for the column and for its own end below.
            val labelEnds = IntArray(rows.size) { font.width(labelTexts[it]) }
            var labelMax = 0
            for (index in rows.indices) {
                if (rows[index].spansColumns) continue
                val measured = labelEnds[index]
                if (measured > labelMax) labelMax = measured
            }
            labelWidth = if (labelMax > 0) labelMax + LABEL_GAP else 0

            valueXs = IntArray(rows.size)
            valueTexts = arrayOfNulls(rows.size)
            var widest = 0
            for (index in rows.indices) {
                val row = rows[index]
                val labelEnd = labelEnds[index]
                val valueX = if (row.spansColumns) labelEnd + TITLE_GAP else labelWidth
                valueXs[index] = valueX
                val valueText = if (row.value.isNotEmpty()) HudPanel.text(Component.literal(row.value), smoothFont) else null
                valueTexts[index] = valueText

                val rowWidth = if (valueText == null) labelEnd else valueX + font.width(valueText)
                if (rowWidth > widest) widest = rowWidth
            }
            width = widest
            height = (rows.size - 1) * LINE_HEIGHT + GLYPH_HEIGHT
        }

        val built = Layout(rows, labelWidth, width, height, valueXs, labelTexts, valueTexts)
        cached = built
        cachedAtMs = now
        cachedType = type
        cachedPreview = preview
        cachedToggles = toggles
        cachedPauseReason = pauseReason
        cachedFont = fontStyle
        cachedVengeance = vengeance
        return built
    }

    /**
     * Builds the rows for a slayer, honouring each line's own toggle.
     *
     * [preview] fills the rows with representative figures instead of live ones, so the HUD editor
     * has something to size and position against before a single boss has been killed.
     */
    private fun buildRows(type: SlayerType?, preview: Boolean): List<Line> {
        val cfg = AlpakaConfig.instance
        val rows = ArrayList<Line>(10)

        val shown = type ?: SlayerType.BLAZE
        val session = if (preview) null else SlayerSessionTracker.session(shown)

        if (cfg.slayerHudShowTitle) {
            // Naming the reason matters: "idle" and "left area" are states the player can fix, and a
            // bare "(paused)" for those would leave them guessing which one stopped the clock.
            // No leading space: the separation is TITLE_GAP now, so a space here would double it.
            val suffix = if (preview) "" else when (SlayerSessionTracker.pauseReason()) {
                SlayerSessionTracker.PauseReason.MANUAL -> "(paused)"
                SlayerSessionTracker.PauseReason.IDLE -> "(idle)"
                SlayerSessionTracker.PauseReason.OUTSIDE_AREA -> "(left area)"
                null -> ""
            }
            rows.add(
                Line(
                    "${shown.colorCode}§l${shown.display} Slayer",
                    suffix,
                    if (suffix.isEmpty()) COLOR_TITLE else COLOR_PAUSED,
                    spansColumns = true
                )
            )
        }

        if (cfg.slayerHudShowTotalXp) {
            val total = if (preview) 1_284_500L else SlayerXpTracker.totalXp(shown)
            rows.add(Line("Total XP", total?.let(::formatNumber) ?: "?", COLOR_VALUE))
        }

        if (cfg.slayerHudShowSessionXp) {
            val gained = if (preview) 12_650L else session?.xpGained ?: 0L
            rows.add(Line("Session XP", "+" + formatNumber(gained), COLOR_GOOD))
        }

        if (cfg.slayerHudShowXpPerHour) {
            val xpPerHour = if (preview) 41_250.0 else session?.xpPerHour()
            rows.add(Line("XP/hr", xpPerHour?.let { formatNumber(it.roundToLong()) } ?: "-", COLOR_VALUE))
        }

        if (cfg.slayerHudShowBossCount) {
            val count = if (preview) 24 else session?.bossCount ?: 0
            rows.add(Line("Bosses", count.toString(), COLOR_VALUE))
        }

        if (cfg.slayerHudShowAvgBossTime) {
            val avg = if (preview) 31_200L else session?.averageBossMs()
            rows.add(Line("Avg Boss", avg?.let(::formatSeconds) ?: "-", COLOR_VALUE))
        }

        if (cfg.slayerHudShowBossesPerHour) {
            val perHour = if (preview) 78.4 else session?.bossesPerHour()
            rows.add(Line("Bosses/hr", perHour?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "-", COLOR_VALUE))
        }

        if (cfg.slayerHudShowSessionTime) {
            // The clock as of the last kill, like every other figure here, so the row does not tick.
            val active = if (preview) 1_102_000L else session?.activeMsAtLastKill ?: 0L
            rows.add(Line("Session", formatDuration(active), COLOR_VALUE))
        }

        if (cfg.slayerHudShowSinceRngDrop) {
            val item = shown.rngDropItem
            if (item != null) {
                val since = if (preview) 28 else SlayerRngDropTracker.bossesSince(shown)
                rows.add(Line("Since ${shortItemName(item)}", since?.toString() ?: "-", COLOR_VALUE))
            }
        }

        // Smoldering Polarization, from the Re-heated Gummy Polar Bear. Best for Blaze, but the other
        // slayers profit too through Habanero Tactics, so it shows on every slayer unless asked not to.
        if (cfg.slayerHudShowBear && (!cfg.slayerHudBearBlazeOnly || shown == SlayerType.BLAZE)) {
            val time = if (preview) "1h 12m" else SmolderingPolarization.shownTime
            rows.add(
                when {
                    time != null -> Line("Bear", time, COLOR_GOOD)
                    SmolderingPolarization.unclear -> Line("Bear", "?", COLOR_VALUE)
                    else -> Line("Bear", "Inactive", COLOR_PAUSED)
                }
            )
        }

        // Blazetekk Ham Radio: only a Blaze item, and only shown while one is in the inventory.
        // Two players on the channel is the full buff, alone is half, three or more (red) is none.
        if (cfg.slayerHudShowRadio && shown == SlayerType.BLAZE && (preview || HamRadio.inInventory)) {
            val nearby = if (preview) 2 else HamRadio.nearby
            rows.add(
                when {
                    nearby == null -> Line("Radio", "?", COLOR_VALUE)
                    nearby <= 1 -> Line("Radio", "alone", COLOR_WARN)
                    nearby == 2 -> Line("Radio", "2 enjoyers", COLOR_GOOD)
                    else -> Line("Radio", "$nearby enjoyers", COLOR_PAUSED)
                }
            )
        }

        // Burning Vengeance: green while the shield has switched since the clock started, so the damage
        // will repeat; "Ready" while no clock runs and the next dagger hit starts one.
        if (cfg.slayerHudShowVengeance && shown == SlayerType.BLAZE && (preview || BurningVengeanceTimer.daggerInHotbar)) {
            val left = if (preview) 3_400L else BurningVengeanceTimer.remainingMs()
            rows.add(
                when {
                    left == null -> Line("Vengeance", "Ready", COLOR_VALUE)
                    preview || BurningVengeanceTimer.willRepeat() -> Line("Vengeance", formatTenths(left), COLOR_GOOD)
                    else -> Line("Vengeance", formatTenths(left), COLOR_VALUE)
                }
            )
        }

        return rows
    }

    /** What the Vengeance line shows, as a number: -1 while it is hidden or idle. */
    private fun vengeanceKey(type: SlayerType?, preview: Boolean): Long {
        if (preview || !AlpakaConfig.instance.slayerHudShowVengeance || (type ?: SlayerType.BLAZE) != SlayerType.BLAZE) return -1L
        if (!BurningVengeanceTimer.daggerInHotbar) return -2L
        val left = BurningVengeanceTimer.remainingMs() ?: return -3L
        return (left.coerceAtLeast(0L) / 100L) * 2L + if (BurningVengeanceTimer.willRepeat()) 1L else 0L
    }

    /** A countdown in seconds with one decimal, e.g. "3.4s". */
    private fun formatTenths(ms: Long): String =
        String.format(Locale.ROOT, "%.1fs", ms.coerceAtLeast(0L) / 1000.0)

    /**
     * The box the HUD was actually drawn in this frame, or null when it was not drawn. The chat's
     * click on the HUD is tested against this alone, so a click where nothing is shown always goes
     * to the chat.
     */
    @JvmStatic
    var lastDrawnBounds: HudBounds? = null
        private set

    /** Called every frame from the HUD hook. */
    @JvmStatic
    fun render(graphics: GuiGraphicsExtractor, @Suppress("UNUSED_PARAMETER") deltaTracker: DeltaTracker) {
        lastDrawnBounds = null
        val cfg = AlpakaConfig.instance
        if (!cfg.slayerHudEnabled) return

        val mc = Minecraft.getInstance()
        if (mc.gui.hud.isHidden() || mc.level == null || mc.player == null) return
        if (mc.gui.screen() != null && mc.gui.screen() !is ChatScreen) return

        // No quest on the sidebar means there is no slayer being run, and so nothing to report.
        val type = SlayerQuestDetector.currentOrRecent() ?: return

        // Only once the session has actually begun, and only on that slayer's own island. Separate
        // from the pause settings: those stop the clock, this decides whether the HUD exists.
        if (!SlayerSessionTracker.shouldShowHud(type)) return

        // Clamped so a GUI-scale change cannot leave the HUD off screen; the stored position is
        // untouched, so returning to the old scale restores it exactly.
        val screenWidth = mc.window.guiScaledWidth
        val screenHeight = mc.window.guiScaledHeight
        // Measured once through visiblePlacement for the position and the click target alike, where
        // visibleAnchorX, visibleAnchorY and visibleBounds would each measure the whole HUD again.
        // The editor places it through the same call, so its preview sits where the game draws it.
        val placement = SlayerHudElement.visiblePlacement(screenWidth, screenHeight)
        renderHud(graphics, placement.anchorX, placement.anchorY, cfg.slayerHudScale, type, preview = false)
        lastDrawnBounds = placement.box
    }

    /** Draws the HUD at an explicit position and size. Shared with the editor. */
    fun renderHud(
        graphics: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        scale: Float,
        type: SlayerType?,
        preview: Boolean
    ) {
        val font = Minecraft.getInstance().font ?: return
        val laid = layout(type, preview)
        if (laid.rows.isEmpty()) return

        graphics.pose().pushMatrix()
        graphics.pose().translate(x.toFloat(), y.toFloat())
        graphics.pose().scale(scale, scale)
        val blurred = AlpakaConfig.instance.blurOn(AlpakaConfig.instance.slayerHudBlur)
        if (blurred) {
            HudPanel.aroundText(graphics, laid.unscaledWidth, laid.unscaledHeight, scale)
        }
        val shadow = HudPanel.TEXT_SHADOW

        var top = 0
        for (index in laid.rows.indices) {
            val line = laid.rows[index]
            graphics.text(font, laid.labelTexts[index], 0, top, COLOR_LABEL, shadow)
            val valueText = laid.valueTexts[index]
            if (valueText != null) {
                graphics.text(font, valueText, laid.valueXs[index], top, line.valueColor, shadow)
            }
            top += LINE_HEIGHT
        }

        graphics.pose().popMatrix()
    }

    /** Width in scaled pixels, for the editor's bounding box. */
    fun width(@Suppress("UNUSED_PARAMETER") font: Font, type: SlayerType?, preview: Boolean, scale: Float): Int =
        ceil(layout(type, preview).unscaledWidth * scale).toInt()

    /** Height in scaled pixels, for the editor's bounding box. */
    fun height(type: SlayerType?, preview: Boolean, scale: Float): Int =
        ceil(layout(type, preview).unscaledHeight * scale).toInt()

    /**
     * Trims an item name down to something that fits a HUD label, e.g. "High Class Archfiend Dice"
     * becomes "Dice". Long RNG drop names would otherwise make the HUD wider than everything else
     * on it put together.
     */
    private fun shortItemName(item: String): String = item.substringAfterLast(' ')

    private fun formatNumber(value: Long): String {
        val digits = value.toString()
        val out = StringBuilder(digits.length + digits.length / 3)
        for ((index, ch) in digits.withIndex()) {
            if (index > 0 && (digits.length - index) % 3 == 0) out.append(',')
            out.append(ch)
        }
        return out.toString()
    }

    /** Boss times read best in seconds with one decimal, matching how the community quotes them. */
    private fun formatSeconds(ms: Long): String = String.format(Locale.ROOT, "%.1fs", ms / 1000.0)

    private fun formatDuration(ms: Long): String {
        val totalSeconds = (ms / 1000.0).roundToInt()
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) String.format(java.util.Locale.ROOT, "%dh %02dm", hours, minutes)
        else String.format(java.util.Locale.ROOT, "%dm %02ds", minutes, seconds)
    }
}
