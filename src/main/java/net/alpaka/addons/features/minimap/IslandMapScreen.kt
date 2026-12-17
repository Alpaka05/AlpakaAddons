package net.alpaka.addons.features.minimap

import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.gui.AlpakaGuiElementSink
import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.AlpakaStyle.ButtonKind
import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.client.gui.ModernGuiUtils
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.notification.AlpakaNotifications
import net.alpaka.addons.features.waypoints.Islands
import net.alpaka.addons.utils.MouseButtons
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import org.joml.Matrix3x2f
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow

/**
 * The full map: everything the minimap knows of the island in a window, north up. It follows the
 * player until it is dragged; the wheel zooms around the mouse, Center goes back to the player.
 * Hovering shows a waypoint's name and the coordinates under the mouse.
 *
 * Like the minimap it shows terrain and the player's own markers only.
 */
class IslandMapScreen(private val parent: Screen?) : Screen(GuiFont.text("Island Map")),
    net.alpaka.addons.client.gui.NoticeHost {

    private var openTimeMs = 0L
    private var lastFrameMs = System.currentTimeMillis()

    /** Pixels a block, and where it eases to after a turn of the wheel. */
    private var scale = DEFAULT_SCALE
    private var targetScale = DEFAULT_SCALE
    /** The world position the zoom keeps under the mouse while it eases, and that point on the screen. */
    private var zoomAnchorX = 0.0
    private var zoomAnchorZ = 0.0
    private var zoomAnchorSx = 0f
    private var zoomAnchorSy = 0f
    private var zooming = false

    /** Whether the map stays on the player; dragging lets go of them. */
    private var following = true
    private var centerX = 0.0
    private var centerZ = 0.0

    private var dragging = false
    private var dragFromX = 0.0
    private var dragFromY = 0.0

    private val view = MapView()
    private val world = DoubleArray(2)
    private val point = FloatArray(2)

    private class Frame(val winX: Int, val winY: Int, val winW: Int, val winH: Int,
                        val mapX: Int, val mapY: Int, val mapW: Int, val mapH: Int)

    private fun frame(): Frame {
        val winW = (this.width - MARGIN * 2).coerceAtLeast(MIN_W)
        val winH = (this.height - MARGIN * 2).coerceAtLeast(MIN_H)
        val winX = (this.width - winW) / 2
        val winY = (this.height - winH) / 2
        val mapX = winX + AlpakaStyle.PAD
        val mapY = winY + AlpakaStyle.HEADER_H + 2
        return Frame(winX, winY, winW, winH, mapX, mapY, winW - 2 * AlpakaStyle.PAD, winY + winH - AlpakaStyle.PAD - mapY)
    }

    private fun doneX(f: Frame) = f.winX + f.winW - BUTTON_W - AlpakaStyle.PAD
    private fun centerButtonX(f: Frame) = doneX(f) - BUTTON_W - 4

    private fun inside(mx: Double, my: Double, x: Int, y: Int, w: Int, h: Int) = AlpakaStyle.inside(mx, my, x, y, w, h)

    override fun init() {
        if (openTimeMs == 0L) {
            openTimeMs = System.currentTimeMillis()
            follow()
        }
    }

    override fun isPauseScreen(): Boolean = false

    /** Back on the player. */
    private fun follow() {
        following = true
        zooming = false
        val player = this.minecraft?.player ?: return
        centerX = player.x
        centerZ = player.z
    }

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        val now = System.currentTimeMillis()
        val deltaSec = min(0.1f, (now - lastFrameMs) / 1000f)
        lastFrameMs = now
        val mc = this.minecraft ?: return
        val player = mc.player

        AlpakaStyle.backdrop(graphics, this.width, this.height)
        val pushed = AlpakaStyle.beginOpen(graphics, openTimeMs, this.width, this.height)
        val f = frame()
        AlpakaStyle.panel(graphics, f.winX, f.winY, f.winW, f.winH)
        val island = Islands.current().takeIf { Islands.isKnown() && it.isNotEmpty() && it != Islands.OUTSIDE }
        val title = AlpakaStyle.ellipsize(this.font, island ?: "Island Map", centerButtonX(f) - f.winX - 2 * AlpakaStyle.PAD - 4)
        AlpakaStyle.header(graphics, this.font, title, f.winX, f.winY, f.winW)
        val by = AlpakaStyle.headerButtonY(f.winY)
        val mx = mouseX.toDouble()
        val my = mouseY.toDouble()
        AlpakaStyle.button(graphics, this.font, centerButtonX(f), by, BUTTON_W, AlpakaStyle.BUTTON_H, "Center",
            !following && inside(mx, my, centerButtonX(f), by, BUTTON_W, AlpakaStyle.BUTTON_H), ButtonKind.PLAIN, !following)
        AlpakaStyle.button(graphics, this.font, doneX(f), by, BUTTON_W, AlpakaStyle.BUTTON_H, "Done",
            inside(mx, my, doneX(f), by, BUTTON_W, AlpakaStyle.BUTTON_H), ButtonKind.PRIMARY)

        ModernGuiUtils.drawRoundedRect(graphics, f.mapX, f.mapY, f.mapW, f.mapH, AlpakaStyle.CARD_RADIUS, AlpakaStyle.PREVIEW)
        val halfW = f.mapW / 2f
        val halfH = f.mapH / 2f
        val originX = f.mapX + halfW
        val originY = f.mapY + halfH

        ease(deltaSec, originX, originY)
        val partial = mc.deltaTracker.getGameTimeDeltaPartialTick(false)
        if (following && player != null) {
            val at = player.getPosition(partial)
            centerX = at.x
            centerZ = at.z
        }
        view.centerX = centerX
        view.centerZ = centerZ
        view.originX = originX
        view.originY = originY
        view.turn = 0f
        view.scale = scale
        view.halfWidth = halfW
        view.halfHeight = halfH
        view.shaped = false

        val sink = graphics as? AlpakaGuiElementSink
        val toScreen = mc.window.guiScale.toFloat()
        val active = IslandMinimap.isActive()
        if (sink != null && active) {
            IslandMinimap.upload()
            val pose = Matrix3x2f(graphics.pose())
            val scissor = sink.`alpaka$currentScissor`()
            MapTexture.textureSetup()?.let { setup ->
                sink.`alpaka$submitElement`(IslandMapRenderState(pose, f.mapX.toFloat(), f.mapY.toFloat(),
                    (f.mapX + f.mapW).toFloat(), (f.mapY + f.mapH).toFloat(), centerX.toFloat(), centerZ.toFloat(),
                    halfW / scale, 0f, 0f, halfH / scale, Math.round(f.mapW * toScreen), Math.round(f.mapH * toScreen),
                    Math.round(AlpakaStyle.CARD_RADIUS * toScreen), -1, setup, scissor))
            }
            graphics.enableScissor(f.mapX, f.mapY, f.mapX + f.mapW, f.mapY + f.mapH)
            try {
                val marks = MapMarks.enabled()
                if (marks) MapMarks.draw(sink, Matrix3x2f(graphics.pose()), toScreen, sink.`alpaka$currentScissor`(),
                    view, Islands.current(), MARK_UNIT)
                if (player != null) {
                    view.offset(player.getPosition(partial).x, player.getPosition(partial).z, point)
                    MapArrow.draw(graphics, originX + point[0], originY + point[1], ARROW, player.getViewYRot(partial) + 180f,
                        AlpakaConfig.instance.islandMinimapArrowColor)
                }
                if (!dragging && inside(mx, my, f.mapX, f.mapY, f.mapW, f.mapH)) hover(graphics, f, mx, my, marks)
            } finally {
                graphics.disableScissor()
            }
            northBadge(graphics, sink, f, toScreen)
        } else {
            val hint = "The map shows the SkyBlock island you are on."
            ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text(hint), f.mapX + f.mapW / 2, f.mapY + f.mapH / 2 - 4,
                AlpakaStyle.TEXT_MUTED)
        }

        AlpakaStyle.endOpen(graphics, pushed)
        AlpakaNotifications.renderOverScreen(graphics)
    }

    /** Eases the zoom towards its target, keeping the world point it started on under the mouse. */
    private fun ease(deltaSec: Float, originX: Float, originY: Float) {
        if (abs(targetScale - scale) < 1e-4f) {
            scale = targetScale
            zooming = false
            return
        }
        val step = 1f - exp(-deltaSec * 16f)
        scale = (scale.toDouble() * (targetScale / scale).toDouble().pow(step.toDouble())).toFloat()
        if (zooming) {
            centerX = zoomAnchorX - (zoomAnchorSx - originX) / scale
            centerZ = zoomAnchorZ - (zoomAnchorSy - originY) / scale
        }
    }

    /** The waypoint under the mouse, named, or else the block under it with its coordinates. */
    private fun hover(graphics: GuiGraphicsExtractor, f: Frame, mx: Double, my: Double, marks: Boolean) {
        var best = HOVER_REACH
        var label: String? = null
        if (marks) {
            MapMarks.forEachShown(Islands.current()) { group, index, waypoint, _ ->
                view.offset(waypoint.x + 0.5, waypoint.z + 0.5, point)
                val distance = hypot(view.originX + point[0] - mx.toFloat(), view.originY + point[1] - my.toFloat())
                if (distance < best) {
                    best = distance
                    val name = waypoint.name.ifEmpty { if (group.route) "Stop ${index + 1}" else group.name.ifEmpty { "Waypoint" } }
                    label = "$name  ${waypoint.x} ${waypoint.y} ${waypoint.z}"
                }
            }
        }
        if (label == null) {
            view.world(mx.toFloat() - view.originX, my.toFloat() - view.originY, world)
            val x = floor(world[0]).toInt()
            val z = floor(world[1]).toInt()
            val column = IslandMinimap.ring.column(x, z)
            label = if (column != null && Column.kind(column) != Column.VOID) "$x ${Column.height(column)} $z" else "$x  $z"
        }
        val text = GuiFont.text(label!!)
        val w = GuiFont.width(this.font, label!!) + 8
        val x = f.mapX + 4
        val y = f.mapY + f.mapH - 4 - 14
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, 14, AlpakaStyle.ROW_RADIUS, 0xC0000000.toInt())
        graphics.text(this.font, text, x + 4, y + 3, AlpakaStyle.TEXT, false)
    }

    /** "N" in the corner: the full map always has north up. */
    private fun northBadge(graphics: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, f: Frame, toScreen: Float) {
        val cx = f.mapX + f.mapW - 12f
        val cy = f.mapY + 12f
        sink.`alpaka$submitElement`(MapMarkRenderState(Matrix3x2f(graphics.pose()), cx, cy, cx, cy, 6f, 0xC0141414.toInt(),
            toScreen, sink.`alpaka$currentScissor`()))
        val style = MinimapRenderer.textStyle()
        MinimapRenderer.drawText(graphics, this.font, "N", cx - MinimapRenderer.textWidth(this.font, "N", style) / 2f + 0.5f,
            cy - 3.5f, 0xFFFF6B6B.toInt(), style)
    }

    override fun mouseClicked(event: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (event.button() != MouseButtons.LEFT) return super.mouseClicked(event, isDoubleClick)
        val f = frame()
        val by = AlpakaStyle.headerButtonY(f.winY)
        if (inside(event.x(), event.y(), doneX(f), by, BUTTON_W, AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click()
            onClose()
            return true
        }
        if (!following && inside(event.x(), event.y(), centerButtonX(f), by, BUTTON_W, AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click()
            follow()
            return true
        }
        if (inside(event.x(), event.y(), f.mapX, f.mapY, f.mapW, f.mapH)) {
            dragging = true
            dragFromX = event.x()
            dragFromY = event.y()
            return true
        }
        return super.mouseClicked(event, isDoubleClick)
    }

    override fun mouseDragged(event: MouseButtonEvent, deltaX: Double, deltaY: Double): Boolean {
        if (!dragging) return super.mouseDragged(event, deltaX, deltaY)
        // A click that hardly moves is no drag, so a shaky click does not let go of the player.
        if (following && abs(event.x() - dragFromX) < 2 && abs(event.y() - dragFromY) < 2) return true
        following = false
        zooming = false
        centerX -= deltaX / scale
        centerZ -= deltaY / scale
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (dragging && event.button() == MouseButtons.LEFT) {
            dragging = false
            return true
        }
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY == 0.0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        val f = frame()
        if (!inside(mouseX, mouseY, f.mapX, f.mapY, f.mapW, f.mapH)) return true
        val originX = f.mapX + f.mapW / 2f
        val originY = f.mapY + f.mapH / 2f
        targetScale = (targetScale * exp(scrollY.toFloat() * ln(ZOOM_STEP))).coerceIn(MIN_SCALE, MAX_SCALE)
        // Zooming at the player while following keeps following; anywhere else it zooms at the mouse.
        val atPlayer = following && hypot(mouseX - originX, mouseY - originY) < 8.0
        if (!atPlayer) {
            following = false
            zooming = true
            zoomAnchorSx = mouseX.toFloat()
            zoomAnchorSy = mouseY.toFloat()
            zoomAnchorX = centerX + (mouseX - originX) / scale
            zoomAnchorZ = centerZ + (mouseY - originY) / scale
        }
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        // The key that opened the map closes it again.
        if (IslandMinimap.MAP_KEY?.matches(event) == true) {
            onClose()
            return true
        }
        if (event.key() == InputConstants.KEY_SPACE) {
            follow()
            return true
        }
        return super.keyPressed(event)
    }

    override fun onClose() {
        this.minecraft?.gui?.setScreen(this.parent)
    }

    companion object {
        private const val MARGIN = 8
        private const val MIN_W = 220
        private const val MIN_H = 160
        private const val BUTTON_W = 44
        /** Two pixels a block: a 300 pixel map shows 150 blocks across. */
        private const val DEFAULT_SCALE = 2f
        private const val MIN_SCALE = 0.25f
        private const val MAX_SCALE = 12f
        private const val ZOOM_STEP = 1.25f
        private const val ARROW = 11f
        /** Marks a little larger than on the minimap: the full map has the room. */
        private const val MARK_UNIT = 1.25f
        private const val HOVER_REACH = 6f
    }
}
