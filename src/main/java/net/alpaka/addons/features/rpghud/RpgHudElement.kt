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
 * Editor handle for the RPG HUD's bars. See [RpgHudRenderer] for the drawing.
 *
 * Docked, the bars are a part of the block around the hotbar ([RpgCluster]): their place comes from
 * the screen and their size from the hotbar's grid, so there is nothing a drag or the scroll wheel
 * could write to. As with the Inventory HUD, dragging releases them - from where they stand, so they
 * do not jump - and Reset docks them again.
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
        // Docked, the bars were drawn unscaled; they leave at the size they had.
        cfg.rpgHudScale = 1.0f
        cfg.rpgHudDocked = false
    }

    override fun bounds(): HudBounds {
        val cfg = AlpakaConfig.instance
        if (cfg.rpgHudDocked) {
            val place = RpgCluster.layout()
            val x = place.itemsX - ClusterLayout.INSET
            return HudBounds(x, place.barsY, x + RpgHud.WIDTH, place.barsY + RpgHud.HEIGHT)
        }
        val width = (RpgHud.WIDTH * cfg.rpgHudScale).roundToInt()
        val height = ceil(RpgHud.PANEL_HEIGHT * cfg.rpgHudScale).toInt()
        return HudBounds(cfg.rpgHudX, cfg.rpgHudY, cfg.rpgHudX + width, cfg.rpgHudY + height)
    }

    override fun adjustScale(notches: Double) {
        val cfg = AlpakaConfig.instance
        if (cfg.rpgHudDocked) return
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
        RpgHudRenderer.draw(graphics, x, y, RpgHud.scale(), sample = !RpgHud.active())
    }

    override fun scaleValue(): Float = RpgHud.scale()

    override fun scaleLabel(): String =
        if (RpgHud.docked()) "Docked" else String.format(Locale.ROOT, "%.2fx", AlpakaConfig.instance.rpgHudScale)
}
