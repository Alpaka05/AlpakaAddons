package net.alpaka.addons.features.minimap

import net.alpaka.addons.client.gui.AlpakaGuiElementSink
import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.BlurRectRenderState
import net.alpaka.addons.client.gui.GradientRoundedRectRenderState
import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.client.gui.HudPanel
import net.alpaka.addons.client.gui.ModernGuiUtils
import net.alpaka.addons.client.gui.TextWidths
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.chat.ChatBlurFeature
import net.alpaka.addons.features.waypoints.Destination
import net.alpaka.addons.features.waypoints.Islands
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import org.joml.Matrix3x2f

/**
 * The minimap on the HUD: the island in a glass circle or square with the HUD's frame, the
 * player's arrow in the middle, their waypoints and routes, the compass letters on the rim and,
 * under it, the island and zone.
 *
 * A frame costs one quad for the island, whatever the zoom (see [IslandMapRenderState]), a few for
 * the marks, and the letters' text; the island itself is drawn into the texture only when it
 * changes.
 */
object MinimapRenderer {
    /** The map's side, in the HUD's own pixels. */
    const val SIZE = 96
    /** The line under the map: a gap that keeps it clear of the compass badges on the rim, then the text. */
    const val LABEL_HEIGHT = 15
    private const val LABEL_Y = SIZE + 6
    private const val SQUARE_RADIUS = 6
    private const val ARROW = 10f
    private const val BADGE = 4.5f
    private const val BADGE_COLOR = 0xC0141414.toInt()
    private const val NORTH_COLOR = 0xFFFF6B6B.toInt()
    private const val LETTER_COLOR = 0xFFE6E6E6.toInt()
    private const val LABEL_COLOR = 0xFFD6D6D6.toInt()
    /** What the editor shows while there is no island to show. */
    private const val PREVIEW_LABEL = "Hub · Village"

    private val LETTERS = arrayOf("N", "E", "S", "W")
    /** Each letter's direction in the world, as block offsets: north is towards -z. */
    private val LETTER_X = doubleArrayOf(0.0, 1.0, 0.0, -1.0)
    private val LETTER_Z = doubleArrayOf(-1.0, 0.0, 1.0, 0.0)

    private val view = MapView()
    private val point = FloatArray(2)
    private val corner = DoubleArray(2)

    /** The HUD's height in its own pixels: the map, and the line under it when shown. */
    @JvmStatic
    fun height(): Int = SIZE + if (AlpakaConfig.instance.islandMinimapLocation) LABEL_HEIGHT else 0

    /** The HUD: drawn while the map runs, the HUD is up and no screen but the chat is open. */
    @JvmStatic
    fun render(g: GuiGraphicsExtractor) {
        val mc = Minecraft.getInstance()
        if (!IslandMinimap.isActive() || mc.player == null || mc.gui.hud.isHidden()) return
        if (mc.gui.screen() != null && mc.gui.screen() !is ChatScreen) return
        val box = MinimapHudElement.visibleBounds(mc.window.guiScaledWidth, mc.window.guiScaledHeight)
        draw(g, box.x0, box.y0, false)
    }

    /** The whole HUD at [x], [y]; [editing] is the HUD editor's preview. */
    @JvmStatic
    fun draw(g: GuiGraphicsExtractor, x: Int, y: Int, editing: Boolean) {
        val scale = MinimapHudElement.scaleValue()
        g.pose().pushMatrix()
        g.pose().translate(x.toFloat(), y.toFloat())
        g.pose().scale(scale, scale)
        try {
            face(g, scale, editing)
        } finally {
            g.pose().popMatrix()
        }
    }

    private fun face(g: GuiGraphicsExtractor, scale: Float, editing: Boolean) {
        val sink = g as? AlpakaGuiElementSink ?: return
        val mc = Minecraft.getInstance()
        val cfg = AlpakaConfig.instance
        val round = cfg.islandMinimapShape == 0
        val half = SIZE / 2f
        val toScreen = mc.window.guiScale.toFloat() * scale
        val pose = Matrix3x2f(g.pose())
        val radius = if (round) half else SQUARE_RADIUS.toFloat()
        val radiusPx = Math.round(radius * toScreen)
        val scissor = sink.`alpaka$currentScissor`()

        // The glass first; the island lies on it, and the void around the island shows it.
        if (cfg.blurOn(cfg.islandMinimapBlur)) {
            val panel = BlurRectRenderState(pose, 0, 0, SIZE, SIZE, radiusPx, HudPanel.TINT, toScreen, 1f,
                Math.round(HudPanel.SHADOW * toScreen), scissor)
            ChatBlurFeature.requestForHud(panel.bounds())
            sink.`alpaka$submitElement`(panel)
        } else {
            val tint = HudPanel.TINT
            sink.`alpaka$submitElement`(GradientRoundedRectRenderState(pose, 0, 0, SIZE, SIZE, radiusPx, 0,
                tint, tint, tint, tint, toScreen, scissor))
        }

        val player = mc.player
        val live = IslandMinimap.isActive() && player != null
        val partialTick = mc.deltaTracker.getGameTimeDeltaPartialTick(false)
        val yaw = if (player != null) player.getViewYRot(partialTick) else 180f
        val rotate = cfg.islandMinimapRotate
        view.turn = MapGeometry.turn(yaw, rotate)
        view.scale = half / MapGeometry.zoomRadius(cfg.islandMinimapZoom)
        view.originX = half
        view.originY = half
        view.halfWidth = half
        view.halfHeight = half
        view.shaped = true
        view.round = round

        if (live) {
            val at = player!!.getPosition(partialTick)
            view.centerX = at.x
            view.centerZ = at.z
            IslandMinimap.upload()
            MapTexture.textureSetup()?.let { setup ->
                // The block offsets from the middle to the middle of the right and bottom edges.
                MapGeometry.toWorld(half, 0f, view.turn, view.scale, corner)
                val acrossX = corner[0].toFloat()
                val acrossZ = corner[1].toFloat()
                MapGeometry.toWorld(0f, half, view.turn, view.scale, corner)
                val sizePx = Math.round(SIZE * toScreen)
                sink.`alpaka$submitElement`(IslandMapRenderState(pose, 0f, 0f, SIZE.toFloat(), SIZE.toFloat(),
                    at.x.toFloat(), at.z.toFloat(), acrossX, acrossZ, corner[0].toFloat(), corner[1].toFloat(),
                    sizePx, sizePx, radiusPx, 0, -1, setup, scissor))
            }
            if (MapMarks.enabled()) MapMarks.draw(sink, pose, toScreen, scissor, view, Islands.current(), 1f)
            Destination.on(Islands.current())?.let { MapMarks.destination(sink, pose, toScreen, scissor, view, it, 1f) }
        }

        MapArrow.draw(g, half, half, ARROW, if (rotate) 0f else yaw + 180f, cfg.islandMinimapArrowColor)

        if (cfg.islandMinimapFrame) {
            val start = cfg.islandMinimapFrameStart
            val end = cfg.islandMinimapFrameEnd
            val mid = ModernGuiUtils.lerpColor(start, end, 0.5f)
            sink.`alpaka$submitElement`(GradientRoundedRectRenderState(pose, 0, 0, SIZE, SIZE, radiusPx,
                maxOf(1, Math.round(toScreen)), start, mid, end, mid, toScreen, scissor))
        }

        val font = mc.font
        val style = textStyle()
        if (cfg.islandMinimapDirections) letters(g, sink, pose, toScreen, scissor, font, style)
        if (cfg.islandMinimapLocation) {
            val label = if (live) IslandMinimap.location() else if (editing) PREVIEW_LABEL else null
            if (label != null) {
                val text = fit(font, label, SIZE + 24, style)
                drawText(g, font, text, half - textWidth(font, text, style) / 2f, LABEL_Y.toFloat(), LABEL_COLOR, style)
            }
        }
    }

    /** N, E, S and W on badges on the rim, turning with the map. */
    private fun letters(g: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, pose: Matrix3x2f, toScreen: Float,
                        scissor: net.minecraft.client.gui.navigation.ScreenRectangle?, font: Font, style: Style) {
        val half = view.halfWidth
        for (i in LETTERS.indices) {
            MapGeometry.toScreen(LETTER_X[i] * 1000.0, LETTER_Z[i] * 1000.0, view.turn, 1f, point)
            // On the rim, the badge half over the frame.
            MapGeometry.pullInside(point[0], point[1], half, view.round, 1f, point)
            val cx = view.originX + point[0]
            val cy = view.originY + point[1]
            sink.`alpaka$submitElement`(MapMarkRenderState(pose, cx, cy, cx, cy, BADGE, BADGE_COLOR, toScreen, scissor))
            val letter = LETTERS[i]
            drawText(g, font, letter, cx - textWidth(font, letter, style) / 2f + 0.5f, cy - 3.5f,
                if (i == 0) NORTH_COLOR else LETTER_COLOR, style)
        }
    }

    // ------------------------------------------------------------ text

    /** The menu font with Smooth Font on here and under HUD Style, else Minecraft's own. */
    @JvmStatic
    fun textStyle(): Style =
        if (AlpakaConfig.instance.smoothOn(AlpakaConfig.instance.islandMinimapSmoothFont)) GuiFont.style() else Style.EMPTY

    @JvmStatic
    fun textWidth(font: Font, text: String, style: Style): Int =
        if (style.isEmpty) TextWidths.of(font, text) else TextWidths.of(font, styled(text, style))

    /** Text at a position between pixels, through the pose, so it moves smoothly with the map. */
    @JvmStatic
    fun drawText(g: GuiGraphicsExtractor, font: Font, text: String, x: Float, y: Float, color: Int, style: Style) {
        g.pose().pushMatrix()
        g.pose().translate(x, y)
        if (style.isEmpty) g.text(font, text, 0, 0, color, HudPanel.TEXT_SHADOW)
        else g.text(font, styled(text, style), 0, 0, color, HudPanel.TEXT_SHADOW)
        g.pose().popMatrix()
    }

    private var styledStyle: Style? = null
    private val styledText = HashMap<String, Component>()

    /** [text] in [style], kept while the style stays: the same few texts are drawn every frame. Bounded. */
    private fun styled(text: String, style: Style): Component {
        if (style !== styledStyle || styledText.size > 128) {
            styledText.clear()
            styledStyle = style
        }
        return styledText.getOrPut(text) { Component.literal(text).withStyle(style) }
    }

    private var fitText: String? = null
    private var fitWidth = 0
    private var fitStyle: Style? = null
    private var fitGeneration = -1
    private var fitResult = ""

    /** [text], cut short with an ellipsis if wider than [width]; the last answer is kept, as it is asked every frame. */
    private fun fit(font: Font, text: String, width: Int, style: Style): String {
        val generation = AlpakaStyle.fontGeneration
        if (text == fitText && width == fitWidth && style === fitStyle && generation == fitGeneration) return fitResult
        val result = if (textWidth(font, text, style) <= width) text else {
            var end = text.length
            while (end > 0 && textWidth(font, text.substring(0, end) + "…", style) > width) end--
            text.substring(0, end).trimEnd() + "…"
        }
        fitText = text
        fitWidth = width
        fitStyle = style
        fitGeneration = generation
        fitResult = result
        return result
    }
}
