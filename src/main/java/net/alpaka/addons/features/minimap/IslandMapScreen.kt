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
import net.alpaka.addons.features.waypoints.Waypoint
import net.alpaka.addons.features.waypoints.WaypointGroup
import net.alpaka.addons.utils.MouseButtons
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.player.LocalPlayer
import org.joml.Matrix3x2f
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * The full map: everything the minimap knows of the island in a window, as a model of its blocks
 * that can be turned, or flat with north up. It follows the player until it is dragged; the wheel
 * zooms at the mouse, the right button turns and tips the model, Center goes back to the player.
 * Hovering names what is under the mouse, with its coordinates. NPCs are shown by their heads.
 *
 * It shows terrain, the player's own markers and the places NPCs stand at by a list
 * ([NpcLocations]); no entities.
 */
class IslandMapScreen(private val parent: Screen?) : Screen(GuiFont.text("Island Map")),
    net.alpaka.addons.client.gui.NoticeHost {

    private var openTimeMs = 0L
    private var lastFrameMs = System.currentTimeMillis()

    // The flat map: pixels a block, and where it eases to after a turn of the wheel.
    private var scale = DEFAULT_SCALE
    private var targetScale = DEFAULT_SCALE
    /** The world position the zoom keeps under the mouse while it eases, and that point on the screen. */
    private var zoomAnchorX = 0.0
    private var zoomAnchorY = 0.0
    private var zoomAnchorZ = 0.0
    private var zoomAnchorSx = 0f
    private var zoomAnchorSy = 0f
    private var zooming = false
    private var centerX = 0.0
    private var centerZ = 0.0

    // The 3D map.
    private val camera = VoxelCamera()
    private var targetDistance = camera.distance

    /** Whether the map stays on the player; dragging lets go of them. */
    private var following = true

    private enum class Drag { NONE, MOVE, TURN }
    private var drag = Drag.NONE
    /** Whether the map was moved by now, so the note on how to do it can go. */
    private var moved = false
    private var dragFromX = 0.0
    private var dragFromY = 0.0
    /** The place in the world the 3D map was taken hold of at. */
    private val held = DoubleArray(3)

    private val flatView = MapView()
    private val modelView = object : MapView() {
        override fun offset(x: Double, y: Double, z: Double, out: FloatArray): Boolean {
            if (!camera.project(x, y, z, out)) return false
            out[0] *= halfWidth
            out[1] *= halfHeight
            return true
        }
    }
    private val world = DoubleArray(2)
    private val point = FloatArray(2)
    private val ahead = FloatArray(2)
    private val block = IntArray(3)
    /** What this frame's names must keep clear of, marks and other names, four numbers each: left, top, right, bottom. */
    private var taken = IntArray(256)
    private var takenCount = 0
    /** Where the names begin in [taken], after the marks. */
    private var namesFrom = 0

    /** An NPC on the map this frame and where its head's middle is on the screen. */
    private class Shown(val npc: Npc, val x: Float, val y: Float)
    /** The NPCs on the map this frame, those further down over those behind them. */
    private val heads = ArrayList<Shown>()
    /** How wide a pixel of their faces is on the screen, and half a head in GUI pixels, with its rim. */
    private var headPixel = 1
    private var headHalf = 0f

    private class Frame(val winX: Int, val winY: Int, val winW: Int, val winH: Int,
                        val mapX: Int, val mapY: Int, val mapW: Int, val mapH: Int) {
        val originX get() = mapX + mapW / 2f
        val originY get() = mapY + mapH / 2f
        val compassX get() = mapX + mapW - 15f
        val compassY get() = mapY + 15f
        /** A screen position as the camera counts it, -1 to 1 across and down the map. */
        fun across(x: Double): Float = ((x - originX) / (mapW / 2.0)).toFloat()
        fun down(y: Double): Float = ((y - originY) / (mapH / 2.0)).toFloat()
    }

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
    private fun modeX(f: Frame) = centerButtonX(f) - BUTTON_W - 4

    private fun inside(mx: Double, my: Double, x: Int, y: Int, w: Int, h: Int) = AlpakaStyle.inside(mx, my, x, y, w, h)

    private fun onMap(f: Frame, mx: Double, my: Double) = inside(mx, my, f.mapX, f.mapY, f.mapW, f.mapH)

    private fun is3d(): Boolean = AlpakaConfig.instance.islandMinimapFull3d && !VoxelPicture.failed()

    override fun init() {
        if (openTimeMs == 0L) {
            openTimeMs = System.currentTimeMillis()
            follow()
            val high = if (IslandMinimap.view() == Column.SURFACE) BLOCKS_HIGH else BLOCKS_HIGH_UNDERGROUND
            camera.pitch = START_PITCH
            camera.distance = high / (2 * VoxelCamera.TAN)
            targetDistance = camera.distance
        }
        IslandMinimap.setMapOpen(true)
    }

    override fun removed() {
        IslandMinimap.setMapOpen(false)
        VoxelPicture.release()
        super.removed()
    }

    override fun isPauseScreen(): Boolean = false

    /** Back on the player. */
    private fun follow() {
        following = true
        zooming = false
        val player = this.minecraft?.player ?: return
        stayOn(player, 1f)
    }

    private fun stayOn(player: LocalPlayer, partial: Float) {
        val at = player.getPosition(partial)
        centerX = at.x
        centerZ = at.z
        camera.x = at.x
        camera.y = at.y + 1
        camera.z = at.z
    }

    /** Between the model and the flat map, staying at the same place and about as close. */
    private fun switchMode(f: Frame) {
        val cfg = AlpakaConfig.instance
        cfg.islandMinimapFull3d = !cfg.islandMinimapFull3d
        AlpakaConfig.save()
        zooming = false
        if (cfg.islandMinimapFull3d) {
            camera.x = centerX
            camera.z = centerZ
            heightAt(floor(centerX).toInt(), floor(centerZ).toInt()).let { if (it != Int.MIN_VALUE) camera.y = it.toDouble() }
            camera.distance = (f.mapH / scale / (2 * VoxelCamera.TAN)).coerceIn(VoxelCamera.MIN_DISTANCE, VoxelCamera.MAX_DISTANCE)
            targetDistance = camera.distance
        } else {
            centerX = camera.x
            centerZ = camera.z
            scale = (f.mapH / camera.blocksHigh()).toFloat().coerceIn(MIN_SCALE, MAX_SCALE)
            targetScale = scale
        }
    }

    // ------------------------------------------------------------------------------- drawing

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        val now = System.currentTimeMillis()
        val deltaSec = min(0.1f, (now - lastFrameMs) / 1000f)
        lastFrameMs = now
        val mc = this.minecraft ?: return
        val player = mc.player
        val model = is3d()

        AlpakaStyle.backdrop(graphics, this.width, this.height)
        val pushed = AlpakaStyle.beginOpen(graphics, openTimeMs, this.width, this.height)
        val f = frame()
        AlpakaStyle.panel(graphics, f.winX, f.winY, f.winW, f.winH)
        val island = Islands.current().takeIf { Islands.isKnown() && it.isNotEmpty() && it != Islands.OUTSIDE }
        val title = AlpakaStyle.ellipsize(this.font, island ?: "Island Map", modeX(f) - f.winX - 2 * AlpakaStyle.PAD - 4)
        AlpakaStyle.header(graphics, this.font, title, f.winX, f.winY, f.winW)
        val mx = mouseX.toDouble()
        val my = mouseY.toDouble()
        val by = AlpakaStyle.headerButtonY(f.winY)
        if (!VoxelPicture.failed()) {
            AlpakaStyle.button(graphics, this.font, modeX(f), by, BUTTON_W, AlpakaStyle.BUTTON_H, if (model) "Flat" else "3D",
                inside(mx, my, modeX(f), by, BUTTON_W, AlpakaStyle.BUTTON_H), ButtonKind.PLAIN)
        }
        AlpakaStyle.button(graphics, this.font, centerButtonX(f), by, BUTTON_W, AlpakaStyle.BUTTON_H, "Center",
            !following && inside(mx, my, centerButtonX(f), by, BUTTON_W, AlpakaStyle.BUTTON_H), ButtonKind.PLAIN, !following)
        AlpakaStyle.button(graphics, this.font, doneX(f), by, BUTTON_W, AlpakaStyle.BUTTON_H, "Done",
            inside(mx, my, doneX(f), by, BUTTON_W, AlpakaStyle.BUTTON_H), ButtonKind.PRIMARY)

        ModernGuiUtils.drawRoundedRect(graphics, f.mapX, f.mapY, f.mapW, f.mapH, AlpakaStyle.CARD_RADIUS, AlpakaStyle.PREVIEW)
        val partial = mc.deltaTracker.getGameTimeDeltaPartialTick(false)
        if (model) easeDistance(deltaSec) else easeScale(deltaSec, f)
        if (following && player != null) stayOn(player, partial)

        val sink = graphics as? AlpakaGuiElementSink
        if (sink != null && IslandMinimap.isActive()) {
            // The flat map is kept up to date in 3D too: the heights under the mouse come from it.
            IslandMinimap.upload()
            val toScreen = mc.window.guiScale.toFloat()
            val view = if (model) drawModel(graphics, sink, f, toScreen) else drawFlat(graphics, sink, f, toScreen)
            graphics.enableScissor(f.mapX, f.mapY, f.mapX + f.mapW, f.mapY + f.mapH)
            try {
                drawPlaces(graphics, sink, f, toScreen, view)
                if (player != null) drawPlayer(graphics, player, partial, view)
                drawHover(graphics, f, toScreen, mx, my, view)
            } finally {
                graphics.disableScissor()
            }
            compass(graphics, sink, f, toScreen, if (model) camera.yaw else 0f)
        } else {
            message(graphics, f, "The map shows the SkyBlock island you are on.")
        }

        AlpakaStyle.endOpen(graphics, pushed)
        AlpakaNotifications.renderOverScreen(graphics)
    }

    private fun message(graphics: GuiGraphicsExtractor, f: Frame, text: String) =
        ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text(text), f.mapX + f.mapW / 2, f.mapY + f.mapH / 2 - 4,
            AlpakaStyle.TEXT_MUTED)

    private fun place(view: MapView, f: Frame) {
        view.originX = f.originX
        view.originY = f.originY
        view.halfWidth = f.mapW / 2f
        view.halfHeight = f.mapH / 2f
        view.shaped = false
    }

    private fun drawFlat(graphics: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, f: Frame, toScreen: Float): MapView {
        val view = flatView
        place(view, f)
        view.centerX = centerX
        view.centerZ = centerZ
        view.turn = 0f
        view.scale = scale
        MapTexture.textureSetup()?.let { setup ->
            sink.`alpaka$submitElement`(IslandMapRenderState(Matrix3x2f(graphics.pose()), f.mapX.toFloat(), f.mapY.toFloat(),
                (f.mapX + f.mapW).toFloat(), (f.mapY + f.mapH).toFloat(), centerX.toFloat(), centerZ.toFloat(),
                view.halfWidth / scale, 0f, 0f, view.halfHeight / scale, Math.round(f.mapW * toScreen), Math.round(f.mapH * toScreen),
                Math.round(AlpakaStyle.CARD_RADIUS * toScreen), -1, setup, sink.`alpaka$currentScissor`()))
        }
        return view
    }

    private fun drawModel(graphics: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, f: Frame, toScreen: Float): MapView {
        IslandMinimap.voxelFrame()
        place(modelView, f)
        val widthPx = Math.round(f.mapW * toScreen)
        val heightPx = Math.round(f.mapH * toScreen)
        camera.aspect = f.mapW / f.mapH.toFloat()
        modelView.scale = (f.mapH / camera.blocksHigh()).toFloat()
        VoxelPicture.draw(camera, widthPx, heightPx, AlpakaStyle.PREVIEW)?.let { setup ->
            sink.`alpaka$submitElement`(VoxelPictureRenderState(Matrix3x2f(graphics.pose()), f.mapX, f.mapY,
                f.mapX + f.mapW, f.mapY + f.mapH, widthPx, heightPx, Math.round(AlpakaStyle.CARD_RADIUS * toScreen),
                setup, sink.`alpaka$currentScissor`()))
        }
        if (VoxelIsland.isEmpty()) message(graphics, f, "Building the map...")
        return modelView
    }

    /** NPCs, waypoints and routes, and the waypoints' names there is room for. */
    private fun drawPlaces(graphics: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, f: Frame, toScreen: Float, view: MapView) {
        val pose = Matrix3x2f(graphics.pose())
        val scissor = sink.`alpaka$currentScissor`()
        takenCount = 0
        findHeads(toScreen, view)
        for (head in heads) NpcHeads.draw(graphics, head.npc.head, head.x, head.y, headPixel, toScreen, HEAD_RIM)
        if (!MapMarks.enabled()) return
        MapMarks.draw(sink, pose, toScreen, scissor, view, Islands.current(), MARK_UNIT)
        if (view.scale < LABELS_FROM) return
        for (head in heads) takeMark(head.x, head.y, headHalf)
        MapMarks.forEachShown(Islands.current()) { _, _, waypoint, _ ->
            if (offset(view, waypoint) && view.shows(point[0], point[1], -4f)) takeMark(view.originX + point[0], view.originY + point[1], 2f)
        }
        namesFrom = takenCount
        MapMarks.forEachShown(Islands.current()) { _, _, waypoint, _ ->
            if (waypoint.name.isNotEmpty() && offset(view, waypoint)) label(graphics, f, view, waypoint.name)
        }
    }

    private fun findHeads(toScreen: Float, view: MapView) {
        headPixel = NpcHeads.pixel(view.scale, toScreen)
        headHalf = headPixel * NpcHeads.FACE / toScreen / 2f + 0.5f
        heads.clear()
        for (npc in npcs()) {
            if (offset(view, npc) && view.shows(point[0], point[1], -headHalf)) {
                heads.add(Shown(npc, view.originX + point[0], view.originY + point[1]))
            }
        }
        heads.sortBy { it.y }
    }

    private fun npcs(): List<Npc> =
        if (AlpakaConfig.instance.islandMinimapNpcs) NpcLocations.on(Islands.current()) else emptyList()

    /** Where the NPC, at the height of its middle, or the waypoint is on the map, into [point]. */
    private fun offset(view: MapView, npc: Npc): Boolean = view.offset(npc.x + 0.5, npc.y + 1.0, npc.z + 0.5, point)
    private fun offset(view: MapView, waypoint: Waypoint): Boolean =
        view.offset(waypoint.x + 0.5, waypoint.y + 0.5, waypoint.z + 0.5, point)

    private fun take(left: Int, top: Int, right: Int, bottom: Int) {
        if (takenCount + 4 > taken.size) taken = taken.copyOf(taken.size * 2)
        taken[takenCount++] = left
        taken[takenCount++] = top
        taken[takenCount++] = right
        taken[takenCount++] = bottom
    }

    /** Keeps names off the mark at [x], [y] that reaches [half] to every side. */
    private fun takeMark(x: Float, y: Float, half: Float) =
        take(Math.round(x - half), Math.round(y - half), Math.round(x + half), Math.round(y + half))

    /**
     * The name over the mark at [point], or under it where that would cover another mark. Where neither
     * is free of marks it covers one, but never another name: then it is left out.
     */
    private fun label(graphics: GuiGraphicsExtractor, f: Frame, view: MapView, name: String) {
        if (!view.shows(point[0], point[1], 0f)) return
        val w = GuiFont.width(this.font, name) + 6
        val x = Math.round(view.originX + point[0] - w / 2f)
        val middle = view.originY + point[1]
        val over = Math.round(middle - LABEL_H - 4f)
        val under = Math.round(middle + 4f)
        val y = when {
            isFree(f, x, over, w, 0) -> over
            isFree(f, x, under, w, 0) -> under
            isFree(f, x, over, w, namesFrom) -> over
            isFree(f, x, under, w, namesFrom) -> under
            else -> return
        }
        take(x, y, x + w, y + LABEL_H)
        drawName(graphics, x, y, w, name)
    }

    private fun drawName(graphics: GuiGraphicsExtractor, x: Int, y: Int, w: Int, name: String) {
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, LABEL_H, 3, LABEL_BACK)
        graphics.text(this.font, GuiFont.text(name), x + 3, y + 2, AlpakaStyle.TEXT, false)
    }

    /** Whether a name there is on the map and clear of what is in [taken] beginning at [from]. */
    private fun isFree(f: Frame, x: Int, y: Int, w: Int, from: Int): Boolean {
        if (x < f.mapX || y < f.mapY || x + w > f.mapX + f.mapW || y + LABEL_H > f.mapY + f.mapH) return false
        for (i in from until takenCount step 4) {
            if (x < taken[i + 2] + 1 && x + w + 1 > taken[i] && y < taken[i + 3] + 1 && y + LABEL_H + 1 > taken[i + 1]) return false
        }
        return true
    }

    private fun drawPlayer(graphics: GuiGraphicsExtractor, player: LocalPlayer, partial: Float, view: MapView) {
        val at = player.getPosition(partial)
        val yaw = Math.toRadians(player.getViewYRot(partial).toDouble())
        // Which way the arrow points is where a step ahead lies on the map, whichever way that is turned.
        if (!view.offset(at.x, at.y + 1, at.z, point) || !view.offset(at.x - sin(yaw), at.y + 1, at.z + cos(yaw), ahead)) return
        val degrees = Math.toDegrees(atan2((ahead[0] - point[0]).toDouble(), (point[1] - ahead[1]).toDouble())).toFloat()
        MapArrow.draw(graphics, view.originX + point[0], view.originY + point[1], ARROW, degrees,
            AlpakaConfig.instance.islandMinimapArrowColor)
    }

    /**
     * What is under the mouse in the lower left, an NPC also with its name at its head, and until the map
     * is moved how to do that in the lower right.
     */
    private fun drawHover(graphics: GuiGraphicsExtractor, f: Frame, toScreen: Float, mx: Double, my: Double, view: MapView) {
        val y = f.mapY + f.mapH - 4 - NOTE_H
        val hovering = drag == Drag.NONE && onMap(f, mx, my)
        val head = if (hovering) hoveredHead(mx, my, view) else null
        if (head != null) {
            NpcHeads.draw(graphics, head.npc.head, head.x, head.y, headPixel, toScreen, HEAD_RIM_HOVERED)
            val w = GuiFont.width(this.font, head.npc.name) + 6
            val over = Math.round(head.y - headHalf) - LABEL_H - 2
            drawName(graphics, Math.round(head.x - w / 2f).coerceIn(f.mapX, maxOf(f.mapX, f.mapX + f.mapW - w)),
                if (over >= f.mapY) over else Math.round(head.y + headHalf) + 2, w, head.npc.name)
        }
        val text = when {
            head != null -> head.npc.let { "${it.name}: ${it.x} ${it.y} ${it.z}" }
            hovering -> hovered(f, mx, my, view)
            else -> null
        }
        val textW = if (text == null) 0 else GuiFont.width(this.font, text) + 8
        if (text != null) note(graphics, f.mapX + 4, y, textW, text, AlpakaStyle.TEXT)
        if (moved) return
        val hint = if (view === modelView) "Drag to move, right-drag to turn, scroll to zoom" else "Drag to move, scroll to zoom"
        val hintW = GuiFont.width(this.font, hint) + 8
        if (textW + hintW + 16 <= f.mapW) note(graphics, f.mapX + f.mapW - 4 - hintW, y, hintW, hint, AlpakaStyle.TEXT)
    }

    private fun note(graphics: GuiGraphicsExtractor, x: Int, y: Int, w: Int, text: String, color: Int) {
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, NOTE_H, AlpakaStyle.ROW_RADIUS, NOTE_BACK)
        graphics.text(this.font, GuiFont.text(text), x + 4, y + 3, color, false)
    }

    /** The NPC whose head is under the mouse, the frontmost one; none where a waypoint's mark lies on it. */
    private fun hoveredHead(mx: Double, my: Double, view: MapView): Shown? {
        val head = heads.lastOrNull { abs(it.x - mx) <= headHalf && abs(it.y - my) <= headHalf } ?: return null
        var covered = false
        if (MapMarks.enabled()) MapMarks.forEachShown(Islands.current()) { _, _, waypoint, _ ->
            if (offset(view, waypoint) && away(view, mx, my) < MARK_REACH) covered = true
        }
        return if (covered) null else head
    }

    /** How far [point] is from the mouse. */
    private fun away(view: MapView, mx: Double, my: Double): Float =
        hypot(view.originX + point[0] - mx.toFloat(), view.originY + point[1] - my.toFloat())

    /** The waypoint under the mouse, named, or else the block under it; null for nothing at all. */
    private fun hovered(f: Frame, mx: Double, my: Double, view: MapView): String? {
        var best = HOVER_REACH
        var waypoint: Waypoint? = null
        var group: WaypointGroup? = null
        var place = 0
        if (MapMarks.enabled()) MapMarks.forEachShown(Islands.current()) { owner, index, candidate, _ ->
            if (offset(view, candidate)) {
                val distance = away(view, mx, my)
                if (distance < best) {
                    best = distance
                    waypoint = candidate
                    group = owner
                    place = index
                }
            }
        }
        waypoint?.let {
            val owner = group!!
            val name = it.name.ifEmpty { if (owner.route) "Stop ${place + 1}" else owner.name.ifEmpty { "Waypoint" } }
            return "$name: ${it.x} ${it.y} ${it.z}"
        }
        if (view === modelView) {
            return if (pick(f.across(mx), f.down(my))) "${block[0]} ${block[1] - 1} ${block[2]}" else null
        }
        view.world(mx.toFloat() - view.originX, my.toFloat() - view.originY, world)
        val x = floor(world[0]).toInt()
        val z = floor(world[1]).toInt()
        val column = IslandMinimap.ring.column(x, z)
        return if (column != null && Column.kind(column) != Column.VOID) "$x ${Column.height(column)} $z" else "$x  $z"
    }

    /** A needle in the corner with "N" at its tip; a click on it turns the model back north. */
    private fun compass(graphics: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, f: Frame, toScreen: Float, yaw: Float) {
        val pose = Matrix3x2f(graphics.pose())
        val scissor = sink.`alpaka$currentScissor`()
        val cx = f.compassX
        val cy = f.compassY
        sink.`alpaka$submitElement`(MapMarkRenderState(pose, cx, cy, cx, cy, COMPASS, NOTE_BACK, toScreen, scissor))
        val dx = -sin(yaw)
        val dy = -cos(yaw)
        sink.`alpaka$submitElement`(MapMarkRenderState(pose, cx - dx * 7f, cy - dy * 7f, cx - dx * 1f, cy - dy * 1f, 0.8f,
            0xFFB0B0B0.toInt(), toScreen, scissor))
        val style = MinimapRenderer.textStyle()
        MinimapRenderer.drawText(graphics, this.font, "N", cx + dx * 5f - MinimapRenderer.textWidth(this.font, "N", style) / 2f + 0.5f,
            cy + dy * 5f - 3.5f, 0xFFFF6B6B.toInt(), style)
    }

    // -------------------------------------------------------------------------------- moving

    /** Eases the zoom towards its target, keeping the world point it started on under the mouse. */
    private fun easeScale(deltaSec: Float, f: Frame) {
        if (abs(targetScale - scale) < 1e-4f) {
            scale = targetScale
            zooming = false
            return
        }
        val step = 1f - exp(-deltaSec * 16f)
        scale = (scale.toDouble() * (targetScale / scale).toDouble().pow(step.toDouble())).toFloat()
        if (zooming) {
            centerX = zoomAnchorX - (zoomAnchorSx - f.originX) / scale
            centerZ = zoomAnchorZ - (zoomAnchorSy - f.originY) / scale
        }
    }

    private fun easeDistance(deltaSec: Float) {
        val left = targetDistance / camera.distance
        if (abs(left - 1) < 1e-3) {
            zooming = false
            return
        }
        val factor = left.pow(1.0 - exp(-deltaSec * 16.0))
        if (zooming) camera.zoom(factor, zoomAnchorX, zoomAnchorY, zoomAnchorZ)
        else camera.zoom(factor, camera.x, camera.y, camera.z)
    }

    /** The height someone would stand at in the column, or [Int.MIN_VALUE] where nothing is known. */
    private fun heightAt(x: Int, z: Int): Int {
        val column = IslandMinimap.ring.column(x, z) ?: return Int.MIN_VALUE
        return when (Column.kind(column)) {
            Column.VOID -> Int.MIN_VALUE
            // The model's rock ends where it is cut, the flat map's at the player's head.
            Column.ROCK -> VoxelIsland.cut
            else -> Column.height(column) + 1
        }
    }

    /** The first column under the picture's [sx], [sy], into [block]: x, the height on top of it, z. */
    private fun pick(sx: Float, sy: Float): Boolean {
        val level = this.minecraft?.level ?: return false
        return camera.pick(sx, sy, level.maxY + 1, level.minY, PICK_REACH, block, ::heightAt)
    }

    /** Where the ray through the picture's [sx], [sy] meets the ground, or the height looked at, into [out]. */
    private fun ground(sx: Float, sy: Float, out: DoubleArray) {
        val height = if (pick(sx, sy)) block[1].toDouble() else camera.y
        camera.onPlane(sx, sy, height, world)
        out[0] = world[0]
        out[1] = height
        out[2] = world[1]
    }

    override fun mouseClicked(event: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        val f = frame()
        val mx = event.x()
        val my = event.y()
        if (event.button() == MouseButtons.RIGHT && is3d() && onMap(f, mx, my)) {
            if (drag == Drag.NONE) {
                drag = Drag.TURN
                zooming = false
                targetDistance = camera.distance
                // Around what is in the middle of the picture, not a point in the air or the ground behind it.
                if (!following && pick(0f, 0f)) {
                    camera.pivot(block[1].toDouble())
                    targetDistance = camera.distance
                }
            }
            return true
        }
        if (event.button() != MouseButtons.LEFT) return super.mouseClicked(event, isDoubleClick)
        val by = AlpakaStyle.headerButtonY(f.winY)
        if (inside(mx, my, doneX(f), by, BUTTON_W, AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click()
            onClose()
            return true
        }
        if (!following && inside(mx, my, centerButtonX(f), by, BUTTON_W, AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click()
            follow()
            return true
        }
        if (!VoxelPicture.failed() && inside(mx, my, modeX(f), by, BUTTON_W, AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click()
            switchMode(f)
            return true
        }
        if (is3d() && hypot(mx - f.compassX, my - f.compassY) <= COMPASS) {
            AlpakaStyle.click()
            camera.yaw = 0f
            return true
        }
        if (onMap(f, mx, my)) {
            if (drag == Drag.NONE) {
                drag = Drag.MOVE
                dragFromX = mx
                dragFromY = my
                if (is3d()) ground(f.across(mx), f.down(my), held)
            }
            return true
        }
        return super.mouseClicked(event, isDoubleClick)
    }

    override fun mouseDragged(event: MouseButtonEvent, deltaX: Double, deltaY: Double): Boolean {
        if (drag == Drag.NONE) return super.mouseDragged(event, deltaX, deltaY)
        if (drag == Drag.TURN) {
            moved = true
            camera.turn((deltaX * TURN_SPEED).toFloat(), (deltaY * TURN_SPEED).toFloat())
            return true
        }
        // A click that hardly moves is no drag, so a shaky click does not let go of the player.
        if (following && abs(event.x() - dragFromX) < 2 && abs(event.y() - dragFromY) < 2) return true
        following = false
        zooming = false
        moved = true
        if (is3d()) {
            targetDistance = camera.distance
            // The place taken hold of stays under the mouse.
            val f = frame()
            camera.onPlane(f.across(event.x()), f.down(event.y()), held[1], world)
            camera.x += held[0] - world[0]
            camera.z += held[2] - world[1]
        } else {
            centerX -= deltaX / scale
            centerZ -= deltaY / scale
        }
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        val button = when (drag) { Drag.MOVE -> MouseButtons.LEFT; Drag.TURN -> MouseButtons.RIGHT; Drag.NONE -> -1 }
        if (event.button() == button) {
            drag = Drag.NONE
            return true
        }
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY == 0.0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        val f = frame()
        if (!onMap(f, mouseX, mouseY) || drag != Drag.NONE) return true
        val step = exp(scrollY * ln(ZOOM_STEP))
        // Zooming at the player while following keeps following; anywhere else it zooms at the mouse.
        val atPlayer = following && hypot(mouseX - f.originX, mouseY - f.originY) < 8.0
        if (is3d()) {
            targetDistance = (targetDistance / step).coerceIn(VoxelCamera.MIN_DISTANCE, VoxelCamera.MAX_DISTANCE)
            if (!atPlayer) {
                ground(f.across(mouseX), f.down(mouseY), held)
                zoomAnchorX = held[0]
                zoomAnchorY = held[1]
                zoomAnchorZ = held[2]
            }
        } else {
            targetScale = (targetScale * step).toFloat().coerceIn(MIN_SCALE, MAX_SCALE)
            if (!atPlayer) {
                zoomAnchorSx = mouseX.toFloat()
                zoomAnchorSy = mouseY.toFloat()
                zoomAnchorX = centerX + (mouseX - f.originX) / scale
                zoomAnchorZ = centerZ + (mouseY - f.originY) / scale
            }
        }
        moved = true
        if (!atPlayer) {
            following = false
            zooming = true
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

    /** For the screenshot tour: the map moved to a place, as by dragging it there. */
    fun devGo(x: Double, y: Double, z: Double) {
        following = false
        centerX = x
        centerZ = z
        camera.x = x
        camera.y = y
        camera.z = z
    }

    /** For the screenshot tour: the model turned, tipped and at another distance, all in radians and blocks. */
    fun devLook(yaw: Float, pitch: Float, blocksHigh: Double) {
        camera.yaw = yaw
        camera.pitch = pitch
        camera.distance = blocksHigh / (2 * VoxelCamera.TAN)
        targetDistance = camera.distance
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
        private const val ZOOM_STEP = 1.25
        /** How many blocks the model shows from bottom to top when it opens, and how far down it looks. */
        private const val BLOCKS_HIGH = 110.0
        private const val BLOCKS_HIGH_UNDERGROUND = 70.0
        private val START_PITCH = Math.toRadians(48.0).toFloat()
        /** Half a degree for each pixel the mouse is dragged. */
        private val TURN_SPEED = Math.toRadians(0.5)
        /** How many columns a ray is followed for; it is out of the map long before. */
        private const val PICK_REACH = 4096
        private const val ARROW = 11f
        /** Marks a little larger than on the minimap: the full map has the room. */
        private const val MARK_UNIT = 1.25f
        private const val HOVER_REACH = 6f
        /** How close to a waypoint the mouse is on its mark, even with an NPC's head under that. */
        private const val MARK_REACH = 4f
        private const val HEAD_RIM = 0xE0101010.toInt()
        private const val HEAD_RIM_HOVERED = 0xFFFFFFFF.toInt()
        /** Waypoints' names show from this many pixels a block on. */
        private const val LABELS_FROM = 1.8f
        private const val LABEL_H = 11
        private const val LABEL_BACK = 0xA0000000.toInt()
        private const val NOTE_H = 14
        private const val NOTE_BACK = 0xC0101010.toInt()
        private const val COMPASS = 11f
    }
}
