package net.alpaka.addons.features.minimap

import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.gui.AlpakaGuiElementSink
import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.client.gui.MenuAnimations
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.notification.AlpakaNotifications
import net.alpaka.addons.features.waypoints.Destination
import net.alpaka.addons.features.waypoints.Islands
import net.alpaka.addons.features.waypoints.Waypoint
import net.alpaka.addons.features.waypoints.WaypointGroup
import net.alpaka.addons.utils.MouseButtons
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.phys.Vec3
import org.joml.Matrix3x2f
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The full map: everything the minimap knows of the island on a parchment ([MapSheet]) that unrolls
 * as it opens, as a model of its blocks that can be turned, or flat with north up. It follows the
 * player until it is dragged; the wheel zooms at the mouse, the right button turns and tips the model,
 * the stamps on the left switch and zoom it and go back to the player, the compass rose turns it north.
 * Hovering names what is under the mouse, with its coordinates. NPCs are shown by their heads; a click on
 * one, or finding it with the search ([MapSearch]), leads the player there ([Destination]).
 *
 * It shows terrain, the player's own markers and the places NPCs stand at by a list
 * ([NpcLocations]); no entities.
 */
class IslandMapScreen(private val parent: Screen?) : Screen(GuiFont.text("Island Map")),
    net.alpaka.addons.client.gui.NoticeHost, net.alpaka.addons.client.gui.TakesTypedText {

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

    /** Whether the mouse went far enough since it was pressed to be moving the map, not clicking on it. */
    private var pulled = false
    /** The NPC the left button went down on. */
    private var pressed: Npc? = null

    /** The place the map is moving to by itself, after an NPC was found. */
    private var flying = false
    private val flight = DoubleArray(3)

    private val search = MapSearch(::distanceTo, ::found)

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
    /** What the line under the map says, and what a click would do. */
    private var underMouse: String? = null
    private var clickHint: String? = null

    /** An NPC on the map this frame and where its head's middle is on the screen. */
    private class Shown(val npc: Npc, val x: Float, val y: Float)
    /** The NPCs on the map this frame, those further down over those behind them. */
    private val heads = ArrayList<Shown>()
    /** How wide a pixel of their faces is on the screen, and half a head in GUI pixels, with its rim. */
    private var headPixel = 1
    private var headHalf = 0f

    /** The stamps down the map's left side, by their icons; Close is on the right. */
    private enum class Button { MODE, PLAYER, ZOOM_IN, ZOOM_OUT, NPCS, WAYPOINTS, CLOSE }

    private fun layout() = MapSheet.Layout(this.width, this.height)

    private fun buttons(): List<Button> = Button.entries.filter {
        when (it) {
            Button.MODE -> !VoxelPicture.failed()
            // With the Waypoints feature off there is nothing to switch.
            Button.WAYPOINTS -> AlpakaConfig.instance.waypointsEnabled
            else -> true
        }
    }

    private fun buttonX(l: MapSheet.Layout, button: Button) = if (button == Button.CLOSE) l.closeX else l.stampX
    private fun buttonY(l: MapSheet.Layout, button: Button, index: Int) = l.stampY(if (button == Button.CLOSE) 0 else index)

    private fun buttonAt(l: MapSheet.Layout, mx: Double, my: Double): Button? {
        val half = MapSheet.STAMP / 2.0
        for ((index, button) in buttons().withIndex()) {
            if (hypot(mx - buttonX(l, button) - half, my - buttonY(l, button, index) - half) <= half + 1) return button
        }
        return null
    }

    private fun onRose(l: MapSheet.Layout, mx: Double, my: Double) = hypot(mx - l.roseX, my - l.roseY) <= MapSheet.ROSE / 2

    private fun is3d(): Boolean = AlpakaConfig.instance.islandMinimapFull3d && !VoxelPicture.failed()

    override fun init() {
        if (openTimeMs == 0L) {
            openTimeMs = System.currentTimeMillis()
            this.minecraft?.soundManager?.play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 0.75f, 0.8f))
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
        flying = false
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
    private fun switchMode(f: MapSheet.Layout) {
        val cfg = AlpakaConfig.instance
        cfg.islandMinimapFull3d = !cfg.islandMinimapFull3d
        AlpakaConfig.save()
        zooming = false
        land()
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

    // -------------------------------------------------------------------------- the way to an NPC

    private fun distanceTo(npc: Npc): Double = distanceTo(npc.x, npc.y, npc.z)

    private fun distanceTo(x: Int, y: Int, z: Int): Double {
        val player = this.minecraft?.player ?: return 0.0
        return sqrt(player.distanceToSqr(x + 0.5, y.toDouble(), z + 0.5))
    }

    /** Leads the player to the NPC, or no longer if they are being led there. */
    private fun lead(npc: Npc) {
        val island = Islands.current()
        AlpakaStyle.click()
        if (Destination.isAt(npc.x, npc.y, npc.z, island)) Destination.clear()
        else Destination.set(npc.name, npc.x, npc.y, npc.z, island)
    }

    /** An NPC was chosen in the search: the way there, and the map goes to it if it is on this island. */
    private fun found(hit: NpcSearch.Hit) {
        AlpakaStyle.click()
        val npc = hit.npc
        Destination.set(npc.name, npc.x, npc.y, npc.z, hit.island)
        if (hit.island == Islands.current()) flyTo(npc.x + 0.5, npc.y + 1.0, npc.z + 0.5)
    }

    /** Moves the map to a place, and closer if it is seen from far away. */
    private fun flyTo(x: Double, y: Double, z: Double) {
        following = false
        zooming = false
        flying = true
        flight[0] = x
        flight[1] = y
        flight[2] = z
        targetDistance = min(targetDistance, FOUND_HIGH / (2 * VoxelCamera.TAN))
        targetScale = maxOf(targetScale, (layout().mapH / FOUND_HIGH).toFloat())
        if (!MenuAnimations.isEnabled()) land()
    }

    /** Ends the flight where it was going. */
    private fun land() {
        if (!flying) return
        flying = false
        moveTo(flight[0], flight[1], flight[2])
    }

    private fun easeFlight(deltaSec: Float) {
        if (!flying) return
        val step = 1.0 - exp(-deltaSec * 9.0)
        val x = if (is3d()) camera.x else centerX
        val z = if (is3d()) camera.z else centerZ
        if (hypot(flight[0] - x, flight[2] - z) < 0.05) land()
        else moveTo(x + (flight[0] - x) * step, camera.y + (flight[1] - camera.y) * step, z + (flight[2] - z) * step)
    }

    private fun moveTo(x: Double, y: Double, z: Double) {
        centerX = x
        centerZ = z
        camera.x = x
        camera.y = y
        camera.z = z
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
        val sink = graphics as? AlpakaGuiElementSink ?: return
        val l = layout()
        val toScreen = mc.window.guiScale.toFloat()
        val mx = mouseX.toDouble()
        val my = mouseY.toDouble()
        val partial = mc.deltaTracker.getGameTimeDeltaPartialTick(false)
        if (model) easeDistance(deltaSec) else easeScale(deltaSec, l)
        if (following && player != null) stayOn(player, partial)
        easeFlight(deltaSec)

        // The parchment lies where it is; the rolls run apart over it and lay it open.
        val unrolled = MapSheet.unrolled(openTimeMs, now)
        val middle = (l.left + l.right) / 2f
        val open = MapSheet.rollAt(l, unrolled)
        graphics.enableScissor(floor(middle - open).toInt(), 0, ceil(middle + open).toInt(), this.height)
        try {
            drawSheet(graphics, sink, l, toScreen, mx, my, partial, model, player)
        } finally {
            graphics.disableScissor()
        }
        MapSheet.rolls(graphics, sink, l, unrolled, toScreen)
        AlpakaNotifications.renderOverScreen(graphics)
    }

    private fun drawSheet(graphics: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, l: MapSheet.Layout, toScreen: Float,
                          mx: Double, my: Double, partial: Float, model: Boolean, player: LocalPlayer?) {
        val searching = search.covers(l, mx, my)
        val way = wayAt(l, mx, my)
        val button = if (drag == Drag.NONE && !searching) buttonAt(l, mx, my) else null
        val yaw = if (model) camera.yaw else 0f
        val onRose = model && drag == Drag.NONE && button == null && !searching && abs(yaw) > 0.01f && onRose(l, mx, my)
        MapSheet.paper(graphics, sink, l, toScreen)
        graphics.enableScissor(l.mapX, l.mapY, l.mapX + l.mapW, l.mapY + l.mapH)
        try {
            MapSheet.rays(graphics, sink, l, yaw, toScreen)
            if (IslandMinimap.isActive()) {
                // The flat map is kept up to date in 3D too: the heights under the mouse come from it.
                IslandMinimap.upload()
                val view = if (model) drawModel(graphics, sink, l, toScreen) else drawFlat(graphics, sink, l, toScreen)
                drawPlaces(graphics, sink, l, toScreen, view, player?.getPosition(partial))
                if (player != null) drawPlayer(graphics, player, partial, view)
                MapSheet.rose(graphics, sink, this.font, l, yaw, onRose, toScreen)
                drawHover(graphics, sink, l, toScreen, mx, my, view, button == null && !onRose && !searching && way == Way.NONE)
            } else {
                underMouse = null
                clickHint = null
                MapSheet.rose(graphics, sink, this.font, l, yaw, onRose, toScreen)
                message(graphics, l, "The map shows the SkyBlock island you are on.")
            }
        } finally {
            graphics.disableScissor()
        }
        MapSheet.border(graphics, sink, l, toScreen)
        val island = Islands.current().takeIf { Islands.isKnown() && it.isNotEmpty() && it != Islands.OUTSIDE }
        MapSheet.ribbon(graphics, sink, this.font, l, island ?: "Island Map", toScreen)
        underline(graphics, l)
        drawWay(graphics, sink, l, toScreen, way)
        drawButtons(graphics, sink, l, toScreen, button, model)
        search.draw(graphics, sink, this.font, l, toScreen, mx, my)
        if (onRose) tip(graphics, sink, Math.round(l.roseX), Math.round(l.roseY - MapSheet.ROSE / 2) - MapSheet.LABEL_H - 4, "Face North", toScreen)
    }

    private fun drawButtons(graphics: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, l: MapSheet.Layout, toScreen: Float,
                            hovered: Button?, model: Boolean) {
        val cfg = AlpakaConfig.instance
        for ((index, button) in buttons().withIndex()) {
            val icon = when (button) {
                Button.MODE -> if (model) MapSheet.Icon.FLAT else MapSheet.Icon.MODEL
                Button.PLAYER -> MapSheet.Icon.PLAYER
                Button.ZOOM_IN -> MapSheet.Icon.ZOOM_IN
                Button.ZOOM_OUT -> MapSheet.Icon.ZOOM_OUT
                Button.NPCS -> MapSheet.Icon.NPCS
                Button.WAYPOINTS -> MapSheet.Icon.WAYPOINTS
                Button.CLOSE -> MapSheet.Icon.CLOSE
            }
            val off = button == Button.NPCS && !cfg.islandMinimapNpcs || button == Button.WAYPOINTS && !cfg.islandMinimapWaypoints
            MapSheet.stamp(graphics, sink, buttonX(l, button), buttonY(l, button, index), icon, button == hovered,
                button == Button.PLAYER && following, off, toScreen)
        }
        if (hovered == null) return
        val name = when (hovered) {
            Button.MODE -> if (model) "Flat Map" else "3D Map"
            Button.PLAYER -> if (following) "Following You" else "Back to You"
            Button.ZOOM_IN -> "Zoom In"
            Button.ZOOM_OUT -> "Zoom Out"
            Button.NPCS -> if (cfg.islandMinimapNpcs) "Hide NPCs" else "Show NPCs"
            Button.WAYPOINTS -> if (cfg.islandMinimapWaypoints) "Hide Waypoints" else "Show Waypoints"
            Button.CLOSE -> "Close"
        }
        val y = buttonY(l, hovered, buttons().indexOf(hovered)) + (MapSheet.STAMP - MapSheet.LABEL_H) / 2
        val x = if (hovered == Button.CLOSE) l.closeX - 5 - MapSheet.labelWidth(this.font, name) else l.stampX + MapSheet.STAMP + 5
        MapSheet.label(graphics, sink, this.font, x, y, name, toScreen)
    }

    private enum class Way { NONE, SHOW, END }

    /** What the slip next to the scale says: where the player is being led. Null without a place. */
    private fun wayText(l: MapSheet.Layout): Component? {
        val place = Destination.waypoint ?: return null
        val end = if (Destination.on(Islands.current()) != null) " ${distanceTo(place.x, place.y, place.z).toInt()}m" else ", ${Destination.island}"
        // Up to the rose, or on a small screen over it.
        val beforeRose = Math.round(l.roseX - MapSheet.ROSE / 2) - 4
        val right = if (beforeRose - wayX(l) >= WAY_LEAST) beforeRose else l.mapX + l.mapW - 6
        val most = right - wayX(l) - WAY_MORE - this.font.width(MapSheet.text("To $end"))
        return Component.empty().append(MapSheet.text("To ")).append(MapSheet.fit(this.font, place.name, most)).append(MapSheet.text(end))
    }

    private fun wayX(l: MapSheet.Layout) = l.mapX + 6 + BAR_MOST + 60
    private fun wayY(l: MapSheet.Layout) = l.mapY + l.mapH - 6 - MapSheet.LABEL_H

    private fun wayAt(l: MapSheet.Layout, mx: Double, my: Double): Way {
        val text = wayText(l) ?: return Way.NONE
        val x = wayX(l)
        val right = x + this.font.width(text) + WAY_MORE
        if (mx < x || mx >= right || my < wayY(l) || my >= wayY(l) + MapSheet.LABEL_H) return Way.NONE
        return if (mx >= right - MapSheet.LABEL_H) Way.END else Way.SHOW
    }

    private fun drawWay(graphics: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, l: MapSheet.Layout, toScreen: Float, hovered: Way) {
        val text = wayText(l) ?: return
        val x = wayX(l)
        val y = wayY(l)
        val w = this.font.width(text) + WAY_MORE
        MapSheet.slip(graphics, sink, x, y, w, MapSheet.LABEL_H, toScreen)
        graphics.text(this.font, text, x + 5, y + 3, if (hovered == Way.SHOW) MapSheet.RED else MapSheet.INK, false)
        MapSheet.icon(graphics, MapSheet.Icon.CLOSE, x + w - 11f, y + 3f, 7f, if (hovered == Way.END) MapSheet.RED else MapSheet.INK_FAINT)
        if (hovered == Way.END) tip(graphics, sink, x + w - 7, y - MapSheet.LABEL_H - 2, "Stop Leading Me", toScreen)
    }

    /** A label with its middle at [x], kept on the map. */
    private fun tip(graphics: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, x: Int, y: Int, text: String, toScreen: Float) {
        val l = layout()
        val w = MapSheet.labelWidth(this.font, text)
        val least = l.mapX + 2
        MapSheet.label(graphics, sink, this.font, (x - w / 2).coerceIn(least, maxOf(least, l.mapX + l.mapW - 2 - w)), y, text, toScreen)
    }

    /** On the paper under the map: what is under the mouse, and until the map is moved how to do that. */
    private fun underline(graphics: GuiGraphicsExtractor, l: MapSheet.Layout) {
        val text = underMouse?.let(MapSheet::text)
        val textW = if (text == null) 0 else this.font.width(text)
        if (text != null) graphics.text(this.font, text, l.borderX + 2, l.lineY, MapSheet.INK, false)
        val click = clickHint
        if (moved && click == null) return
        val hint = MapSheet.text(if (click != null) click else if (is3d()) "Drag to move, right-drag to turn, scroll to zoom" else "Drag to move, scroll to zoom")
        val hintW = this.font.width(hint)
        if (textW + hintW + 16 <= l.borderW) graphics.text(this.font, hint, l.borderX + l.borderW - 2 - hintW, l.lineY, MapSheet.INK_FAINT, false)
    }

    private fun message(graphics: GuiGraphicsExtractor, l: MapSheet.Layout, text: String) {
        val content = MapSheet.text(text)
        graphics.text(this.font, content, Math.round(l.originX - this.font.width(content) / 2f), Math.round(l.originY) - 4, MapSheet.INK, false)
    }

    private fun place(view: MapView, f: MapSheet.Layout) {
        view.originX = f.originX
        view.originY = f.originY
        view.halfWidth = f.mapW / 2f
        view.halfHeight = f.mapH / 2f
        view.shaped = false
    }

    private fun drawFlat(graphics: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, f: MapSheet.Layout, toScreen: Float): MapView {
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
                0, Math.round(FADE * toScreen), -1, setup, sink.`alpaka$currentScissor`()))
        }
        return view
    }

    private fun drawModel(graphics: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, f: MapSheet.Layout, toScreen: Float): MapView {
        IslandMinimap.voxelFrame()
        place(modelView, f)
        val widthPx = Math.round(f.mapW * toScreen)
        val heightPx = Math.round(f.mapH * toScreen)
        camera.aspect = f.mapW / f.mapH.toFloat()
        modelView.scale = (f.mapH / camera.blocksHigh()).toFloat()
        VoxelPicture.draw(camera, widthPx, heightPx)?.let { setup ->
            sink.`alpaka$submitElement`(VoxelPictureRenderState(Matrix3x2f(graphics.pose()), f.mapX, f.mapY,
                f.mapX + f.mapW, f.mapY + f.mapH, widthPx, heightPx, Math.round(toScreen), Math.round(FADE * toScreen),
                setup, sink.`alpaka$currentScissor`()))
        }
        if (VoxelIsland.isEmpty()) message(graphics, f, "Building the map...")
        return modelView
    }

    /** NPCs, waypoints and routes, the waypoints' names there is room for, and how long the blocks are. */
    private fun drawPlaces(graphics: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, f: MapSheet.Layout, toScreen: Float, view: MapView,
                           from: Vec3?) {
        takenCount = 0
        findHeads(toScreen, view)
        val place = Destination.on(Islands.current())
        if (place != null && from != null) MapSheetMarks.way(graphics, sink, view, from.x, from.y + 1, from.z, place, toScreen)
        for (head in heads) NpcHeads.draw(graphics, head.npc.head, head.x, head.y, headPixel, toScreen, MapSheet.INK)
        val island = Islands.current()
        val marks = MapMarks.enabled()
        if (marks) MapSheetMarks.draw(graphics, sink, view, island, toScreen)
        if (place != null) drawDestination(graphics, sink, place, toScreen, view)
        val destinationName = takenCount
        if (marks && view.scale >= LABELS_FROM) {
            for (head in heads) takeMark(head.x, head.y, headHalf)
            MapMarks.forEachShown(island) { group, _, waypoint, _ ->
                if (MapSheetMarks.at(view, waypoint, point) && view.shows(point[0], point[1], -4f)) {
                    val x = view.originX + point[0]
                    val y = view.originY + point[1]
                    if (group.route) takeMark(x, y, 3f)
                    else take(Math.round(x - 1), Math.round(y - MapSheetMarks.height(group)), Math.round(x + 9), Math.round(y))
                }
            }
            namesFrom = takenCount
            // The destination's name, which is there already, is one the others must not cover.
            if (destinationName > 0) take(taken[0], taken[1], taken[2], taken[3])
            MapMarks.forEachShown(island) { group, _, waypoint, _ ->
                if (waypoint.name.isNotEmpty() && MapSheetMarks.at(view, waypoint, point)) label(graphics, sink, f, view, group, waypoint.name, toScreen)
            }
        }
        val blocks = MapSheet.barBlocks(view.scale, BAR_MOST)
        MapSheet.scaleBar(graphics, sink, this.font, f.mapX + 6, f.mapY + f.mapH - 6, blocks, Math.round(blocks * view.scale), toScreen)
    }

    /** The NPC the player is being led to, over everyone else and always with its name, also with the NPCs hidden. */
    private fun drawDestination(graphics: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, place: Waypoint, toScreen: Float, view: MapView) {
        if (!view.offset(place.x + 0.5, place.y + 1.0, place.z + 0.5, point) || !view.shows(point[0], point[1], -headHalf)) return
        val x = view.originX + point[0]
        val y = view.originY + point[1]
        val npc = NpcLocations.on(Islands.current()).firstOrNull { it.x == place.x && it.y == place.y && it.z == place.z && it.name == place.name }
        if (npc != null) NpcHeads.draw(graphics, npc.head, x, y, headPixel, toScreen, MapSheet.RED)
        val w = MapSheet.labelWidth(this.font, place.name)
        val left = Math.round(x) - w / 2
        val top = Math.round(y - headHalf) - MapSheet.LABEL_H - 2
        MapSheet.label(graphics, sink, this.font, left, top, place.name, toScreen)
        take(left, top, left + w, top + MapSheet.LABEL_H)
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

    /** Where the NPC, at the height of its middle, is on the map, into [point]. */
    private fun offset(view: MapView, npc: Npc): Boolean = view.offset(npc.x + 0.5, npc.y + 1.0, npc.z + 0.5, point)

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
    private fun label(graphics: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, f: MapSheet.Layout, view: MapView,
                      group: WaypointGroup, name: String, toScreen: Float) {
        if (!view.shows(point[0], point[1], 0f)) return
        val w = MapSheet.labelWidth(this.font, name)
        val x = Math.round(view.originX + point[0] - w / 2f)
        val foot = view.originY + point[1]
        val over = Math.round(foot - MapSheetMarks.height(group) - MapSheet.LABEL_H - 1f)
        val under = Math.round(foot + 4f)
        val y = when {
            isFree(f, x, over, w, 0) -> over
            isFree(f, x, under, w, 0) -> under
            isFree(f, x, over, w, namesFrom) -> over
            isFree(f, x, under, w, namesFrom) -> under
            else -> return
        }
        take(x, y, x + w, y + MapSheet.LABEL_H)
        MapSheet.label(graphics, sink, this.font, x, y, name, toScreen)
    }

    /** Whether a name there is on the map and clear of what is in [taken] beginning at [from]. */
    private fun isFree(f: MapSheet.Layout, x: Int, y: Int, w: Int, from: Int): Boolean {
        if (x < f.mapX || y < f.mapY || x + w > f.mapX + f.mapW || y + MapSheet.LABEL_H > f.mapY + f.mapH) return false
        for (i in from until takenCount step 4) {
            if (x < taken[i + 2] + 1 && x + w + 1 > taken[i] && y < taken[i + 3] + 1 && y + MapSheet.LABEL_H + 1 > taken[i + 1]) return false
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

    /** Finds what is under the mouse for the line below the map, and names an NPC at its head. */
    private fun drawHover(graphics: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, f: MapSheet.Layout, toScreen: Float,
                          mx: Double, my: Double, view: MapView, free: Boolean) {
        val hovering = free && drag == Drag.NONE && f.onMap(mx, my)
        val head = if (hovering) hoveredHead(mx, my, view) else null
        if (head != null) {
            NpcHeads.draw(graphics, head.npc.head, head.x, head.y, headPixel, toScreen, MapSheet.RED)
            val over = Math.round(head.y - headHalf) - MapSheet.LABEL_H - 2
            tip(graphics, sink, Math.round(head.x), if (over >= f.mapY) over else Math.round(head.y + headHalf) + 2, head.npc.name, toScreen)
        }
        clickHint = if (head == null) null
            else if (Destination.isAt(head.npc.x, head.npc.y, head.npc.z, Islands.current())) "Click to stop leading you there" else "Click to be led there"
        underMouse = when {
            head != null -> head.npc.let { "${it.name}: ${it.x} ${it.y} ${it.z}" }
            hovering -> hovered(f, mx, my, view)
            else -> null
        }
    }

    /** The NPC whose head is under the mouse, the frontmost one; none where a waypoint's mark lies on it. */
    private fun hoveredHead(mx: Double, my: Double, view: MapView): Shown? {
        val head = heads.lastOrNull { abs(it.x - mx) <= headHalf && abs(it.y - my) <= headHalf } ?: return null
        var covered = false
        if (MapMarks.enabled()) MapMarks.forEachShown(Islands.current()) { group, _, waypoint, _ ->
            if (away(view, group, waypoint, mx, my) < MARK_REACH) covered = true
        }
        return if (covered) null else head
    }

    /** How far the waypoint's mark is from the mouse. */
    private fun away(view: MapView, group: WaypointGroup, waypoint: Waypoint, mx: Double, my: Double): Float =
        if (!MapSheetMarks.at(view, waypoint, point)) Float.MAX_VALUE
        else MapSheetMarks.away(group, view.originX + point[0], view.originY + point[1], mx, my)

    /** The waypoint under the mouse, named, or else the block under it; null for nothing at all. */
    private fun hovered(f: MapSheet.Layout, mx: Double, my: Double, view: MapView): String? {
        var best = HOVER_REACH
        var waypoint: Waypoint? = null
        var group: WaypointGroup? = null
        var place = 0
        if (MapMarks.enabled()) MapMarks.forEachShown(Islands.current()) { owner, index, candidate, _ ->
            val distance = away(view, owner, candidate, mx, my)
            if (distance < best) {
                best = distance
                waypoint = candidate
                group = owner
                place = index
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

    // -------------------------------------------------------------------------------- moving

    /** Eases the zoom towards its target, keeping the world point it started on under the mouse. */
    private fun easeScale(deltaSec: Float, f: MapSheet.Layout) {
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
        val f = layout()
        val mx = event.x()
        val my = event.y()
        if (event.button() == MouseButtons.LEFT) {
            if (search.clicked(f, this.font, mx, my, event.hasShiftDown())) return true
            when (wayAt(f, mx, my)) {
                Way.SHOW -> {
                    AlpakaStyle.click()
                    Destination.on(Islands.current())?.let { flyTo(it.x + 0.5, it.y + 1.0, it.z + 0.5) }
                    return true
                }
                Way.END -> {
                    AlpakaStyle.click()
                    Destination.clear()
                    return true
                }
                Way.NONE -> {}
            }
        } else if (search.covers(f, mx, my)) return true
        val button = buttonAt(f, mx, my)
        if (event.button() == MouseButtons.RIGHT && button == null && is3d() && f.onMap(mx, my)) {
            if (drag == Drag.NONE) {
                drag = Drag.TURN
                zooming = false
                flying = false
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
        if (button != null) {
            AlpakaStyle.click()
            press(button, f)
            return true
        }
        if (is3d() && onRose(f, mx, my)) {
            AlpakaStyle.click()
            camera.yaw = 0f
            return true
        }
        if (f.onMap(mx, my)) {
            if (drag == Drag.NONE) {
                drag = Drag.MOVE
                pulled = false
                // The second click of a double click would take back what the first one did.
                pressed = if (IslandMinimap.isActive() && !isDoubleClick) hoveredHead(mx, my, if (is3d()) modelView else flatView)?.npc else null
                dragFromX = mx
                dragFromY = my
                if (is3d()) ground(f.across(mx), f.down(my), held)
            }
            return true
        }
        return super.mouseClicked(event, isDoubleClick)
    }

    private fun press(button: Button, f: MapSheet.Layout) {
        val cfg = AlpakaConfig.instance
        when (button) {
            Button.MODE -> switchMode(f)
            Button.PLAYER -> follow()
            Button.ZOOM_IN -> zoomMiddle(STAMP_ZOOM)
            Button.ZOOM_OUT -> zoomMiddle(1 / STAMP_ZOOM)
            Button.NPCS -> {
                cfg.islandMinimapNpcs = !cfg.islandMinimapNpcs
                AlpakaConfig.save()
            }
            Button.WAYPOINTS -> {
                cfg.islandMinimapWaypoints = !cfg.islandMinimapWaypoints
                AlpakaConfig.save()
            }
            Button.CLOSE -> onClose()
        }
    }

    /** Closer to what is in the map's middle, or further from it. */
    private fun zoomMiddle(step: Double) {
        zooming = false
        if (is3d()) targetDistance = (targetDistance / step).coerceIn(VoxelCamera.MIN_DISTANCE, VoxelCamera.MAX_DISTANCE)
        else targetScale = (targetScale * step).toFloat().coerceIn(MIN_SCALE, MAX_SCALE)
    }

    override fun mouseDragged(event: MouseButtonEvent, deltaX: Double, deltaY: Double): Boolean {
        if (drag == Drag.NONE) return super.mouseDragged(event, deltaX, deltaY)
        if (drag == Drag.TURN) {
            moved = true
            camera.turn((deltaX * TURN_SPEED).toFloat(), (deltaY * TURN_SPEED).toFloat())
            return true
        }
        // A click that hardly moves is no drag, so a shaky one still counts and does not let go of the player.
        if (!pulled && abs(event.x() - dragFromX) < 3 && abs(event.y() - dragFromY) < 3) return true
        pulled = true
        following = false
        flying = false
        zooming = false
        moved = true
        if (is3d()) {
            targetDistance = camera.distance
            // The place taken hold of stays under the mouse.
            val f = layout()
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
            if (drag == Drag.MOVE && !pulled) pressed?.let(::lead)
            pressed = null
            drag = Drag.NONE
            return true
        }
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY == 0.0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        val f = layout()
        if (search.scrolled(f, mouseX, mouseY, scrollY)) return true
        if (!f.onMap(mouseX, mouseY) || drag != Drag.NONE) return true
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
            flying = false
            zooming = true
        }
        return true
    }

    override fun charTyped(event: CharacterEvent): Boolean = search.typed(event.codepoint()) || super.charTyped(event)

    override fun keyPressed(event: KeyEvent): Boolean {
        if (search.key(layout(), event)) return true
        val find = event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER ||
            event.shortcutKey() == 'f'.code && event.hasControlDownWithQuirk()
        if (find) {
            search.open()
            return true
        }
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
        moveTo(x, y, z)
    }

    /** For the screenshot tour: where to click for the search's field, or for a row of its list. */
    fun devSearchPoint(row: Int): IntArray = search.devPoint(layout(), row)

    /** For the screenshot tour: the model turned, tipped and at another distance, all in radians and blocks. */
    fun devLook(yaw: Float, pitch: Float, blocksHigh: Double) {
        camera.yaw = yaw
        camera.pitch = pitch
        camera.distance = blocksHigh / (2 * VoxelCamera.TAN)
        targetDistance = camera.distance
    }

    /** For the screenshot tour: where to click for the way to end. */
    fun devWayEnd(): IntArray = layout().let { intArrayOf(wayX(it) + this.font.width(wayText(it)!!) + WAY_MORE - 6, wayY(it) + 6) }

    companion object {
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
        /** How many blocks the map shows from bottom to top, at most, when it goes to an NPC. */
        private const val FOUND_HIGH = 60.0
        /** What the slip with the destination is wider than its text by: its margins and the cross. */
        private const val WAY_MORE = 18
        private const val WAY_LEAST = 100
        private const val HOVER_REACH = 6f
        /** How close to a waypoint the mouse is on its mark, even with an NPC's head under that. */
        private const val MARK_REACH = 4f
        /** How far in from the border the island fades into the paper. */
        private const val FADE = 12f
        /** How long the bar of the scale may be. */
        private const val BAR_MOST = 70
        /** What a click on a zoom stamp does; a turn of the wheel does less. */
        private const val STAMP_ZOOM = 1.6
        /** Waypoints' names show from this many pixels a block on. */
        private const val LABELS_FROM = 1.8f
    }
}
