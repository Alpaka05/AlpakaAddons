package net.alpaka.addons.features.deathrecap

import net.alpaka.addons.client.hud.HudBounds
import net.alpaka.addons.client.hud.HudDefaults
import net.alpaka.addons.client.hud.HudElement
import net.alpaka.addons.client.hud.clampShift
import net.alpaka.addons.config.AlpakaConfig
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Editor handle for the death recap card. The anchor is the card's top-left corner; while the
 * stored x is [HudDefaults.CENTERED_X] the card is centered on the screen.
 *
 * The editor shows the last death, or a sample one before the first, since the card itself is only
 * up for a few seconds after a death.
 */
object DeathRecapHudElement : HudElement {

    private const val MIN_SCALE = 0.5f
    private const val MAX_SCALE = 2.0f
    private const val SCALE_PER_NOTCH = 0.1

    override val id: String = "death_recap"
    override val name: String = "Death Recap"

    override val isFeatureEnabled: Boolean
        get() = AlpakaConfig.instance.deathRecapEnabled

    override val settingsOptionId: String = "death_recap"

    override var anchorX: Int
        get() = x(previewWidth())
        set(value) { AlpakaConfig.instance.deathRecapX = value }

    override var anchorY: Int
        get() = AlpakaConfig.instance.deathRecapY
        set(value) { AlpakaConfig.instance.deathRecapY = value }

    /** The card's size, within the editor's limits whatever the file says. */
    fun scale(): Float = AlpakaConfig.instance.deathRecapScale.coerceIn(MIN_SCALE, MAX_SCALE)

    private fun scaled(size: Int): Int = ceil(size * scale()).toInt()

    private fun previewWidth(): Int = scaled(DeathRecapRenderer.previewSize()[0])

    override fun bounds(): HudBounds {
        val size = DeathRecapRenderer.previewSize()
        val width = scaled(size[0])
        val height = scaled(size[1])
        val x = x(width)
        val y = AlpakaConfig.instance.deathRecapY
        return HudBounds(x, y, x + width, y + height)
    }

    /** The stored x, or the one that centers a card [width] wide while the default is kept. */
    private fun x(width: Int): Int {
        val stored = AlpakaConfig.instance.deathRecapX
        if (stored != HudDefaults.CENTERED_X) return stored
        return (Minecraft.getInstance().window.guiScaledWidth - width) / 2
    }

    /**
     * Where the card goes in game for its unscaled [width] and [height]: the stored place, nudged on
     * screen like every HUD's (see [HudElement.visibleBounds]). Measured for the card actually up,
     * which may be wider or narrower than the editor's preview.
     */
    fun placement(width: Int, height: Int, screenWidth: Int, screenHeight: Int): IntArray {
        val w = scaled(width)
        val h = scaled(height)
        val x = x(w)
        val y = AlpakaConfig.instance.deathRecapY
        return intArrayOf(x + clampShift(x, x + w, screenWidth), y + clampShift(y, y + h, screenHeight))
    }

    override fun adjustScale(notches: Double) {
        val cfg = AlpakaConfig.instance
        val raw = (scale() + (notches * SCALE_PER_NOTCH).toFloat()).coerceIn(MIN_SCALE, MAX_SCALE)
        cfg.deathRecapScale = (raw * 100.0f).roundToInt() / 100.0f
    }

    override fun reset() {
        val cfg = AlpakaConfig.instance
        cfg.deathRecapX = HudDefaults.DEATH_RECAP_X
        cfg.deathRecapY = HudDefaults.DEATH_RECAP_Y
        cfg.deathRecapScale = 1.0f
    }

    override fun render(graphics: GuiGraphicsExtractor, x: Int, y: Int) {
        DeathRecapRenderer.renderPreview(graphics, x, y, scale())
    }

    override fun scaleValue(): Float = AlpakaConfig.instance.deathRecapScale

    override fun scaleLabel(): String = String.format(Locale.ROOT, "%.2fx", AlpakaConfig.instance.deathRecapScale)
}
