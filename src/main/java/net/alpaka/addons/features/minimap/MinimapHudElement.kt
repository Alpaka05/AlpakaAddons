package net.alpaka.addons.features.minimap

import java.util.Locale
import net.alpaka.addons.client.hud.HudBounds
import net.alpaka.addons.client.hud.HudDefaults
import net.alpaka.addons.client.hud.HudElement
import net.alpaka.addons.config.AlpakaConfig
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import kotlin.math.roundToInt

/** Editor handle for the Island Minimap. */
object MinimapHudElement : HudElement {
    private const val MIN_SCALE = 0.5f
    private const val MAX_SCALE = 3f

    override val id = "island_minimap"
    override val name = "Island Minimap"
    override val settingsOptionId = "island_minimap"
    override val isFeatureEnabled get() = AlpakaConfig.instance.islandMinimapEnabled

    /** While the stored x is [HudDefaults.RIGHT_EDGE_X], the x that keeps the map against the right edge. */
    override var anchorX: Int
        get() = x(width())
        set(value) { AlpakaConfig.instance.islandMinimapX = value }
    override var anchorY: Int
        get() = AlpakaConfig.instance.islandMinimapY
        set(value) { AlpakaConfig.instance.islandMinimapY = value }

    override fun bounds(): HudBounds {
        val width = width()
        val x = x(width)
        val y = AlpakaConfig.instance.islandMinimapY
        return HudBounds(x, y, x + width, y + Math.round(MinimapRenderer.height() * scaleValue()))
    }

    private fun width(): Int = Math.round(MinimapRenderer.SIZE * scaleValue())

    private fun x(width: Int): Int {
        val stored = AlpakaConfig.instance.islandMinimapX
        if (stored != HudDefaults.RIGHT_EDGE_X) return stored
        return Minecraft.getInstance().window.guiScaledWidth - width - HudDefaults.RIGHT_EDGE_MARGIN
    }

    override fun adjustScale(notches: Double) {
        val raw = (scaleValue() + notches.toFloat() * 0.1f).coerceIn(MIN_SCALE, MAX_SCALE)
        AlpakaConfig.instance.islandMinimapScale = (raw * 100f).roundToInt() / 100f
    }

    override fun reset() {
        AlpakaConfig.instance.islandMinimapX = HudDefaults.ISLAND_MINIMAP_X
        AlpakaConfig.instance.islandMinimapY = HudDefaults.ISLAND_MINIMAP_Y
        AlpakaConfig.instance.islandMinimapScale = 1f
    }

    override fun render(graphics: GuiGraphicsExtractor, x: Int, y: Int) = MinimapRenderer.draw(graphics, x, y, true)

    override fun scaleValue() = AlpakaConfig.instance.islandMinimapScale.coerceIn(MIN_SCALE, MAX_SCALE)
    override fun scaleLabel(): String = String.format(Locale.ROOT, "%.2fx", scaleValue())
}
