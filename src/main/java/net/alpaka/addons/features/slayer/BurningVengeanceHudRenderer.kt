package net.alpaka.addons.features.slayer

import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.client.gui.HudPanel
import net.alpaka.addons.config.AlpakaConfig
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import java.util.Locale
import kotlin.math.ceil

/**
 * Draws the Burning Vengeance countdown: "Vengeance 3.4s", green once the shield has switched so the
 * damage will repeat, white while it has not, and "Ready" while no countdown runs and the next dagger
 * hit starts one. Shown while a dagger with the ability is in the hotbar during a Blaze slayer quest,
 * and by default only once the boss has spawned.
 *
 * Like the boss timer it is one short line, so its text is only rebuilt when the shown tenth, the
 * colour or the font changes.
 */
object BurningVengeanceHudRenderer {

    private const val GLYPH_HEIGHT = 9
    private const val LABEL = "Vengeance"
    private const val LABEL_GAP = 5

    private const val COLOR_LABEL = 0xFFAAAAAA.toInt()
    private const val COLOR_WAITING = 0xFFFFFFFF.toInt()
    private const val COLOR_REPEATS = 0xFF55FF55.toInt()

    /** The preview in the HUD editor: a countdown that will repeat. */
    private const val PREVIEW_MS = 3_400L

    private var labelStyle: Style? = null
    private var labelText: Component? = null

    private var valueKey = Long.MIN_VALUE
    private var valueStyle: Style? = null
    private var valueText: Component? = null

    private fun label(smooth: Boolean): Component {
        val style = if (smooth) GuiFont.style() else Style.EMPTY
        val cached = labelText
        if (cached != null && style == labelStyle) return cached
        val built = HudPanel.text(Component.literal(LABEL), smooth)
        labelStyle = style
        labelText = built
        return built
    }

    /** The value's text; [remainingMs] null means "Ready". */
    private fun value(remainingMs: Long?, smooth: Boolean): Component {
        val key = remainingMs?.let { it.coerceAtLeast(0L) / 100L } ?: -1L
        val style = if (smooth) GuiFont.style() else Style.EMPTY
        val cached = valueText
        if (cached != null && key == valueKey && style == valueStyle) return cached
        val text = if (remainingMs == null) "Ready" else String.format(Locale.ROOT, "%.1fs", key / 10.0)
        val built = HudPanel.text(Component.literal(text), smooth)
        valueKey = key
        valueStyle = style
        valueText = built
        return built
    }

    /** Called every frame from the HUD hook. */
    @JvmStatic
    fun render(graphics: GuiGraphicsExtractor) {
        val cfg = AlpakaConfig.instance
        if (!cfg.burningVengeanceEnabled || !BurningVengeanceTimer.daggerInHotbar) return
        // Before the boss there is no shield to switch, so the countdown has nothing to say.
        if (cfg.burningVengeanceOnlyBoss && !SlayerQuestDetector.inBossFight) return
        val mc = Minecraft.getInstance()
        if (mc.gui.hud.isHidden() || mc.level == null || mc.player == null) return
        if (mc.gui.screen() != null && mc.gui.screen() !is ChatScreen) return

        val placement = BurningVengeanceHudElement.visiblePlacement(mc.window.guiScaledWidth, mc.window.guiScaledHeight)
        renderHud(graphics, placement.anchorX, placement.anchorY, cfg.burningVengeanceHudScale, preview = false)
    }

    /** Draws the line at an explicit position; shared with the HUD editor, which passes [preview]. */
    fun renderHud(graphics: GuiGraphicsExtractor, x: Int, y: Int, scale: Float, preview: Boolean) {
        val font = Minecraft.getInstance().font ?: return
        val cfg = AlpakaConfig.instance
        val smooth = cfg.smoothOn(cfg.burningVengeanceHudSmoothFont)
        val remaining = if (preview) PREVIEW_MS else BurningVengeanceTimer.remainingMs()
        val color = if (remaining != null && (preview || BurningVengeanceTimer.willRepeat())) COLOR_REPEATS else COLOR_WAITING

        val label = label(smooth)
        val value = value(remaining, smooth)
        val valueX = font.width(label) + LABEL_GAP

        graphics.pose().pushMatrix()
        graphics.pose().translate(x.toFloat(), y.toFloat())
        graphics.pose().scale(scale, scale)
        if (cfg.blurOn(cfg.burningVengeanceHudBlur)) {
            HudPanel.aroundText(graphics, valueX + font.width(value), GLYPH_HEIGHT, scale)
        }
        graphics.text(font, label, 0, 0, COLOR_LABEL, HudPanel.TEXT_SHADOW)
        graphics.text(font, value, valueX, 0, color, HudPanel.TEXT_SHADOW)
        graphics.pose().popMatrix()
    }

    private var widthStyle: Style? = null
    private var widthGeneration = -1
    private var cachedWidth = 0

    /**
     * Unscaled width of the line for the HUD's box, measured against its widest value so the box does
     * not jump while the countdown runs. Kept per font: the placement asks for it every frame.
     */
    fun width(font: Font): Int {
        val smooth = AlpakaConfig.instance.smoothOn(AlpakaConfig.instance.burningVengeanceHudSmoothFont)
        val style = if (smooth) GuiFont.style() else Style.EMPTY
        val generation = AlpakaStyle.fontGeneration
        if (style == widthStyle && generation == widthGeneration) return cachedWidth
        val widest = maxOf(
            font.width(HudPanel.text(Component.literal("Ready"), smooth)),
            font.width(HudPanel.text(Component.literal("6.0s"), smooth)),
        )
        cachedWidth = font.width(label(smooth)) + LABEL_GAP + widest
        widthStyle = style
        widthGeneration = generation
        return cachedWidth
    }

    fun height(scale: Float): Int = ceil(GLYPH_HEIGHT * scale).toDouble().toInt()
}
