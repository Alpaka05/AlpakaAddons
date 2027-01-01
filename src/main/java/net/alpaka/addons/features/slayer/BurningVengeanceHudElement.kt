package net.alpaka.addons.features.slayer

import java.util.Locale
import net.alpaka.addons.client.gui.HudPanel
import net.alpaka.addons.client.hud.HudBounds
import net.alpaka.addons.client.hud.HudDefaults
import net.alpaka.addons.client.hud.HudElement
import net.alpaka.addons.config.AlpakaConfig
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Editor handle for the Burning Vengeance countdown. */
object BurningVengeanceHudElement : HudElement {

    private const val MIN_SCALE = 0.5f
    private const val MAX_SCALE = 3.0f
    private const val SCALE_PER_NOTCH = 0.1

    /** Breathing room around the text, so the guide box does not sit on the glyphs. */
    private const val TEXT_MARGIN = 2

    override val id: String = "burning_vengeance"
    override val name: String = "Burning Vengeance"

    override val isFeatureEnabled: Boolean
        get() = AlpakaConfig.instance.burningVengeanceEnabled

    override val settingsOptionId: String = "burning_vengeance"

    /** While the stored x is [HudDefaults.CENTERED_X], the x that centers the line on screen. */
    override var anchorX: Int
        get() = x(lineWidth())
        set(value) { AlpakaConfig.instance.burningVengeanceHudX = value }

    override var anchorY: Int
        get() = AlpakaConfig.instance.burningVengeanceHudY
        set(value) { AlpakaConfig.instance.burningVengeanceHudY = value }

    override fun bounds(): HudBounds {
        val cfg = AlpakaConfig.instance
        val scale = cfg.burningVengeanceHudScale
        val width = lineWidth()
        val x = x(width)
        val margin = HudPanel.margin(cfg.blurOn(cfg.burningVengeanceHudBlur), scale, TEXT_MARGIN)
        return HudBounds(
            x - margin,
            cfg.burningVengeanceHudY - margin,
            x + width + margin,
            cfg.burningVengeanceHudY + BurningVengeanceHudRenderer.height(scale) + margin,
        )
    }

    private fun lineWidth(): Int {
        val font = Minecraft.getInstance().font
        return ceil(BurningVengeanceHudRenderer.width(font) * AlpakaConfig.instance.burningVengeanceHudScale).toInt()
    }

    private fun x(width: Int): Int {
        val stored = AlpakaConfig.instance.burningVengeanceHudX
        if (stored != HudDefaults.CENTERED_X) return stored
        return (Minecraft.getInstance().window.guiScaledWidth - width) / 2
    }

    override fun adjustScale(notches: Double) {
        val cfg = AlpakaConfig.instance
        val raw = (cfg.burningVengeanceHudScale + (notches * SCALE_PER_NOTCH).toFloat()).coerceIn(MIN_SCALE, MAX_SCALE)
        cfg.burningVengeanceHudScale = (raw * 100.0f).roundToInt() / 100.0f
    }

    override fun reset() {
        val cfg = AlpakaConfig.instance
        cfg.burningVengeanceHudX = HudDefaults.BURNING_VENGEANCE_X
        cfg.burningVengeanceHudY = HudDefaults.BURNING_VENGEANCE_Y
        cfg.burningVengeanceHudScale = 1.0f
    }

    override fun render(graphics: GuiGraphicsExtractor, x: Int, y: Int) {
        BurningVengeanceHudRenderer.renderHud(graphics, x, y, AlpakaConfig.instance.burningVengeanceHudScale, preview = true)
    }

    override fun scaleValue(): Float = AlpakaConfig.instance.burningVengeanceHudScale

    override fun scaleLabel(): String = String.format(Locale.ROOT, "%.2fx", AlpakaConfig.instance.burningVengeanceHudScale)
}
