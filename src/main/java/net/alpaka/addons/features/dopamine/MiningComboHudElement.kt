package net.alpaka.addons.features.dopamine

import net.alpaka.addons.client.hud.HudBounds
import net.alpaka.addons.client.hud.HudDefaults
import net.alpaka.addons.client.hud.HudElement
import net.alpaka.addons.config.AlpakaConfig
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Editor handle for the mining combo. The box is the panel alone; the feed goes under or over it,
 * wherever there is room, so it never keeps the panel away from an edge.
 */
object MiningComboHudElement : HudElement {

    private const val DEFAULT_SCALE = 1.0f
    private const val MIN_SCALE = 0.5f
    private const val MAX_SCALE = 3.0f
    private const val SCALE_PER_NOTCH = 0.1

    override val id: String = "mining_combo"
    override val name: String = "Mining Combo"

    override val isFeatureEnabled: Boolean
        get() = AlpakaConfig.instance.dopamineMiningEnabled && AlpakaConfig.instance.dopamineComboHud

    override val settingsOptionId: String = "dopamine_mining"

    /** While the stored x is [HudDefaults.CENTERED_X], the place left of the crosshair; see [HudDefaults.MINING_COMBO_X]. */
    override var anchorX: Int
        get() {
            val stored = AlpakaConfig.instance.dopamineHudX
            if (stored != HudDefaults.CENTERED_X) return stored
            return Minecraft.getInstance().window.guiScaledWidth / 2 - HudDefaults.MINING_COMBO_GAP - width()
        }
        set(value) { AlpakaConfig.instance.dopamineHudX = value }

    override var anchorY: Int
        get() = AlpakaConfig.instance.dopamineHudY
        set(value) { AlpakaConfig.instance.dopamineHudY = value }

    private fun width(): Int = ceil(MiningComboHud.WIDTH * AlpakaConfig.instance.dopamineHudScale).toInt()

    override fun bounds(): HudBounds {
        val x = anchorX
        val y = anchorY
        return HudBounds(x, y, x + width(), y + ceil(MiningComboHud.HEIGHT * AlpakaConfig.instance.dopamineHudScale).toInt())
    }

    override fun adjustScale(notches: Double) {
        val cfg = AlpakaConfig.instance
        val raw = (cfg.dopamineHudScale + (notches * SCALE_PER_NOTCH).toFloat()).coerceIn(MIN_SCALE, MAX_SCALE)
        cfg.dopamineHudScale = (raw * 100.0f).roundToInt() / 100.0f
    }

    override fun reset() {
        val cfg = AlpakaConfig.instance
        cfg.dopamineHudX = HudDefaults.MINING_COMBO_X
        cfg.dopamineHudY = HudDefaults.MINING_COMBO_Y
        cfg.dopamineHudScale = DEFAULT_SCALE
    }

    override fun render(graphics: GuiGraphicsExtractor, x: Int, y: Int) {
        MiningComboHud.renderSample(graphics, x, y, AlpakaConfig.instance.dopamineHudScale)
    }

    override fun scaleValue(): Float = AlpakaConfig.instance.dopamineHudScale

    override fun scaleLabel(): String = String.format(Locale.ROOT, "%.2fx", AlpakaConfig.instance.dopamineHudScale)
}
