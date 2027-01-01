package net.alpaka.addons.features.dps

import net.alpaka.addons.client.gui.HudPanel
import net.alpaka.addons.client.hud.HudBounds
import net.alpaka.addons.client.hud.HudDefaults
import net.alpaka.addons.client.hud.HudElement
import net.alpaka.addons.config.AlpakaConfig
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import java.util.Locale
import kotlin.math.roundToInt

/** Editor handle for the DPS meter. */
object DpsHudElement : HudElement {

    private const val DEFAULT_SCALE = 1.0f
    private const val MIN_SCALE = 0.5f
    private const val MAX_SCALE = 3.0f
    private const val SCALE_PER_NOTCH = 0.1

    /**
     * How far from the right and bottom edges the HUD keeps while its x is [HudDefaults.RIGHT_X] and
     * its y [HudDefaults.BOTTOM_Y]: the left HUDs' 10.
     */
    private const val EDGE_MARGIN = 10

    /** Breathing room around the text, so the guide box does not sit on the glyphs. */
    private const val TEXT_MARGIN = 2

    override val id: String = "dps_meter"
    override val name: String = "DPS Meter"

    override val isFeatureEnabled: Boolean
        get() = AlpakaConfig.instance.dpsMeterEnabled

    override val settingsOptionId: String = "dps_meter"

    /** While the stored x is [HudDefaults.RIGHT_X], the x that puts the HUD against the right edge. */
    override var anchorX: Int
        get() = x(scaledWidth())
        set(value) { AlpakaConfig.instance.dpsMeterHudX = value }

    /** While the stored y is [HudDefaults.BOTTOM_Y], the y that puts the HUD against the bottom edge. */
    override var anchorY: Int
        get() = y(scaledHeight())
        set(value) { AlpakaConfig.instance.dpsMeterHudY = value }

    override fun bounds(): HudBounds {
        val cfg = AlpakaConfig.instance
        val scale = cfg.dpsMeterHudScale
        val mode = DpsHudRenderer.mode(System.currentTimeMillis())
        val width = DpsHudRenderer.scaledWidth(mode, scale)
        val height = DpsHudRenderer.scaledHeight(mode, scale)
        val x = x(width)
        val y = y(height)
        val margin = HudPanel.margin(cfg.blurOn(cfg.dpsMeterHudBlur), scale, TEXT_MARGIN)
        return HudBounds(x - margin, y - margin, x + width + margin, y + height + margin)
    }

    private fun scaledWidth(): Int =
        DpsHudRenderer.scaledWidth(DpsHudRenderer.mode(System.currentTimeMillis()), AlpakaConfig.instance.dpsMeterHudScale)

    private fun scaledHeight(): Int =
        DpsHudRenderer.scaledHeight(DpsHudRenderer.mode(System.currentTimeMillis()), AlpakaConfig.instance.dpsMeterHudScale)

    /** The stored x, or the one that puts a HUD [width] wide against the right edge while the default is kept. */
    private fun x(width: Int): Int {
        val stored = AlpakaConfig.instance.dpsMeterHudX
        if (stored != HudDefaults.RIGHT_X) return stored
        return Minecraft.getInstance().window.guiScaledWidth - width - EDGE_MARGIN
    }

    /**
     * The stored y, or the one that puts a HUD [height] tall against the bottom edge while the default
     * is kept. The bottom stays put when the summary drops the Time row; the top moves.
     */
    private fun y(height: Int): Int {
        val stored = AlpakaConfig.instance.dpsMeterHudY
        if (stored != HudDefaults.BOTTOM_Y) return stored
        return Minecraft.getInstance().window.guiScaledHeight - height - EDGE_MARGIN
    }

    override fun adjustScale(notches: Double) {
        val cfg = AlpakaConfig.instance
        val raw = (cfg.dpsMeterHudScale + (notches * SCALE_PER_NOTCH).toFloat()).coerceIn(MIN_SCALE, MAX_SCALE)
        cfg.dpsMeterHudScale = (raw * 100.0f).roundToInt() / 100.0f
    }

    override fun reset() {
        val cfg = AlpakaConfig.instance
        cfg.dpsMeterHudX = HudDefaults.DPS_METER_X
        cfg.dpsMeterHudY = HudDefaults.DPS_METER_Y
        cfg.dpsMeterHudScale = DEFAULT_SCALE
    }

    override fun render(graphics: GuiGraphicsExtractor, x: Int, y: Int) {
        val now = System.currentTimeMillis()
        val mode = DpsHudRenderer.mode(now)
        // The editor shows the summary at full strength while it fades in the game.
        DpsHudRenderer.renderHud(graphics, x, y, AlpakaConfig.instance.dpsMeterHudScale, mode, 1f)
    }

    override fun scaleValue(): Float = AlpakaConfig.instance.dpsMeterHudScale

    override fun scaleLabel(): String = String.format(Locale.ROOT, "%.2fx", AlpakaConfig.instance.dpsMeterHudScale)
}
