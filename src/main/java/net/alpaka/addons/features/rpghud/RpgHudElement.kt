package net.alpaka.addons.features.rpghud

import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt
import net.alpaka.addons.client.hud.HudBounds
import net.alpaka.addons.client.hud.HudDefaults
import net.alpaka.addons.client.hud.HudElement
import net.alpaka.addons.config.AlpakaConfig
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Editor handle for the RPG HUD's bars and chips. See [RpgHudRenderer] for the drawing.
 *
 * Docked, the block sits centered right above the experience bar and its place comes from the
 * screen, so there is nothing a drag could write to. As with the Inventory HUD, dragging releases it
 * - from where it stands, so it does not jump - and Reset docks it again.
 */
object RpgHudElement : HudElement {

    private const val MIN_SCALE = 0.75f
    private const val MAX_SCALE = 2.0f
    private const val SCALE_PER_NOTCH = 0.05

    override val id: String = "rpg_hud"
    override val name: String = "RPG HUD"

    override val isFeatureEnabled: Boolean
        get() = AlpakaConfig.instance.rpgHudEnabled

    override val settingsOptionId: String = "rpg_hud_enabled"

    override var anchorX: Int
        get() = bounds().x0
        set(value) {
            undock()
            AlpakaConfig.instance.rpgHudX = value
        }

    override var anchorY: Int
        get() = bounds().y0
        set(value) {
            undock()
            AlpakaConfig.instance.rpgHudY = value
        }

    private fun undock() {
        val cfg = AlpakaConfig.instance
        if (!cfg.rpgHudDocked) return
        val current = bounds()
        cfg.rpgHudX = current.x0
        cfg.rpgHudY = current.y0
        cfg.rpgHudDocked = false
    }

    override fun bounds(): HudBounds {
        val cfg = AlpakaConfig.instance
        val width = (RpgHud.WIDTH * cfg.rpgHudScale).roundToInt()
        val height = ceil(RpgHud.HEIGHT * cfg.rpgHudScale).toInt()
        if (cfg.rpgHudDocked) {
            val window = Minecraft.getInstance().window
            val x = (window.guiScaledWidth - width) / 2
            val y = window.guiScaledHeight - RpgHud.DOCK_BOTTOM - height
            return HudBounds(x, y, x + width, y + height)
        }
        return HudBounds(cfg.rpgHudX, cfg.rpgHudY, cfg.rpgHudX + width, cfg.rpgHudY + height)
    }

    override fun adjustScale(notches: Double) {
        val cfg = AlpakaConfig.instance
        val raw = (cfg.rpgHudScale + (notches * SCALE_PER_NOTCH).toFloat()).coerceIn(MIN_SCALE, MAX_SCALE)
        cfg.rpgHudScale = (raw * 100.0f).roundToInt() / 100.0f
    }

    override fun reset() {
        val cfg = AlpakaConfig.instance
        cfg.rpgHudX = HudDefaults.RPG_HUD_X
        cfg.rpgHudY = HudDefaults.RPG_HUD_Y
        cfg.rpgHudScale = 1.0f
        cfg.rpgHudDocked = true
    }

    override fun render(graphics: GuiGraphicsExtractor, x: Int, y: Int) {
        // Outside SkyBlock there is no action bar; sample values give the box something to show.
        RpgHudRenderer.draw(graphics, x, y, AlpakaConfig.instance.rpgHudScale, sample = !RpgHud.active())
    }

    override fun scaleValue(): Float = AlpakaConfig.instance.rpgHudScale

    override fun scaleLabel(): String = String.format(Locale.ROOT, "%.2fx", AlpakaConfig.instance.rpgHudScale)
}
