package net.alpaka.addons.features.waypoints

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.blockoverlay.BlockOverlayRenderTypes
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import net.minecraft.util.FormattedCharSequence
import net.minecraft.util.LightCoordsUtil
import java.util.IdentityHashMap
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Draws the waypoints of the island the player is on: a box around each marked block, a beam above
 * it, its name and distance, and for a route the lines between its next stops.
 *
 * What is shown is worked out once a tick ([rebuild]) and only drawn per frame. Everything is
 * drawn without the depth test: a waypoint is somewhere to go, often behind a wall or a hill.
 */
object WaypointRenderer {
    /** One marked block as it is drawn. */
    class Mark(val x: Int, val y: Int, val z: Int, val name: String, val color: Int, val beam: Boolean) {
        var metres = Int.MIN_VALUE
        var text: FormattedCharSequence? = null
        var width = 0f
    }

    /** A line between two points in the world. */
    class Segment(val x0: Double, val y0: Double, val z0: Double, val x1: Double, val y1: Double, val z1: Double, val color: Int)

    /** Plain waypoints of one group beyond this many are left out, nearest first: thousands of boxes cost frames. */
    const val MAX_PER_GROUP = 256
    private const val LINE_WIDTH = 2.5f
    private const val FILL_ALPHA = 0x38
    private const val BEAM_ALPHA = 0x48
    private const val BEAM_HALF = 0.15
    private const val BEAM_HEIGHT = 300.0
    /** Vanilla's name tag text scale. */
    private const val TEXT_SCALE = 0.025f
    /** Up to here a label is the size of a name tag; beyond, it grows with the distance and stays as large on screen. */
    private const val LABEL_NEAR = 5.0
    /** A label further away than this is drawn at this distance, in its direction: the far plane would cut it off. */
    private const val LABEL_FAR = 120.0
    /** Standing on a waypoint, its label would fill the screen. */
    private const val LABEL_HIDE = 2.5
    private const val LABEL_BACKGROUND = 0x50000000
    /** The line to the next stop starts this far in front of the camera, at the crosshair. */
    private const val LINE_START = 0.5

    @Volatile private var marks: List<Mark> = emptyList()
    @Volatile private var segments: List<Segment> = emptyList()
    /** The stop a line is drawn to from the crosshair, per shown route. */
    @Volatile private var targets: List<Mark> = emptyList()
    /** The place the player is being led to ([Destination]), one of [marks]. */
    @Volatile private var destination: Mark? = null

    /** The nearest waypoints of a group larger than [MAX_PER_GROUP], as sorted last, and from where. */
    private class Nearest(val list: List<Waypoint>, val size: Int, val shown: List<Waypoint>, val x: Double, val y: Double, val z: Double) {
        var age = 0

        /** Whether these are still good for a rebuild at the given position; counts the rebuild. */
        fun stillFits(all: List<Waypoint>, px: Double, py: Double, pz: Double): Boolean {
            if (list !== all || size != all.size || ++age >= RESORT_TICKS) return false
            val dx = x - px
            val dy = y - py
            val dz = z - pz
            return dx * dx + dy * dy + dz * dz < RESORT_MOVE * RESORT_MOVE
        }
    }

    /**
     * Sorting a group of thousands of waypoints every tick showed up in the frame time, and the
     * nearest few hundred barely change from one tick to the next: they are sorted again only
     * after [RESORT_TICKS] rebuilds, after the player moved [RESORT_MOVE] blocks, or when the group
     * gained or lost waypoints.
     */
    private var nearest = IdentityHashMap<WaypointGroup, Nearest>()
    private const val RESORT_TICKS = 10
    private const val RESORT_MOVE = 4.0

    @JvmStatic
    fun isEmpty() = marks.isEmpty()

    @JvmStatic
    fun clear() {
        if (marks.isNotEmpty()) marks = emptyList()
        segments = emptyList()
        targets = emptyList()
        destination = null
        if (nearest.isNotEmpty()) nearest = IdentityHashMap()
    }

    /** How many boxes are shown, for the tests and the debug output. */
    @JvmStatic
    fun shown(): List<Mark> = marks

    @JvmStatic
    fun shownSegments(): List<Segment> = segments

    /**
     * Works out what is shown for someone on [island] at the given position: the [Destination],
     * and with [groups] (the Waypoints feature is on) the player's waypoints and routes.
     */
    @JvmStatic
    @JvmOverloads
    fun rebuild(island: String, px: Double, py: Double, pz: Double, groups: Boolean = true) {
        val cfg = AlpakaConfig.instance
        val newMarks = ArrayList<Mark>()
        val newSegments = ArrayList<Segment>()
        val newTargets = ArrayList<Mark>()
        val lastNearest = nearest
        val newNearest = IdentityHashMap<WaypointGroup, Nearest>()
        if (groups) for (group in WaypointStore.groups) {
            if (!group.shownOn(island) || group.waypoints.isEmpty()) continue
            if (group.route) route(group, cfg, newMarks, newSegments, newTargets)
            else plain(group, cfg, px, py, pz, newMarks, lastNearest[group], newNearest)
        }
        nearest = newNearest
        // Always with its beam and line: it was asked for to be found.
        val led = Destination.on(island)?.let { Mark(it.x, it.y, it.z, it.name, cfg.waypointsRouteCurrentColor or (0xFF shl 24), true) }
        if (led != null) newMarks.add(led)
        // The labels already measured are kept for marks that did not change. Usually every mark is
        // where it was in the list; when not (the nearest of a big group were sorted again, a group
        // was switched on), they are found by their block instead.
        val old = marks
        var byBlock: HashMap<Long, Mark>? = null
        for (i in newMarks.indices) {
            val b = newMarks[i]
            val atIndex = if (i < old.size) old[i] else null
            val a = if (atIndex != null && sameLabel(atIndex, b)) atIndex else {
                val found = byBlock ?: HashMap<Long, Mark>(old.size * 2).also { map ->
                    for (mark in old) map.putIfAbsent(blockKey(mark.x, mark.y, mark.z), mark)
                    byBlock = map
                }
                found[blockKey(b.x, b.y, b.z)]?.takeIf { sameLabel(it, b) } ?: continue
            }
            b.metres = a.metres
            b.text = a.text
            b.width = a.width
        }
        marks = newMarks
        segments = newSegments
        targets = newTargets
        destination = led
    }

    private fun sameLabel(a: Mark, b: Mark) =
        a.x == b.x && a.y == b.y && a.z == b.z && a.name == b.name && a.color == b.color

    private fun blockKey(x: Int, y: Int, z: Int): Long =
        (x.toLong() and 0x3FFFFFFL shl 38) or (z.toLong() and 0x3FFFFFFL shl 12) or (y.toLong() and 0xFFFL)

    private fun plain(
        group: WaypointGroup, cfg: AlpakaConfig, px: Double, py: Double, pz: Double, out: MutableList<Mark>,
        last: Nearest?, kept: MutableMap<WaypointGroup, Nearest>,
    ) {
        val color = group.color or (0xFF shl 24)
        val all = group.waypoints
        val shown = if (all.size <= MAX_PER_GROUP) all else {
            val n = last?.takeIf { it.stillFits(all, px, py, pz) }
                ?: Nearest(all, all.size, all.sortedBy { Routes.distanceSq(it, px, py, pz) }.subList(0, MAX_PER_GROUP), px, py, pz)
            kept[group] = n
            n.shown
        }
        for (waypoint in shown) out.add(Mark(waypoint.x, waypoint.y, waypoint.z, waypoint.name, color, cfg.waypointsBeam))
    }

    private fun route(group: WaypointGroup, cfg: AlpakaConfig, out: MutableList<Mark>, lines: MutableList<Segment>, targets: MutableList<Mark>) {
        val points = group.waypoints
        val size = points.size
        val target = Routes.target(group)
        fun mark(index: Int, color: Int, beam: Boolean): Mark {
            val waypoint = points[index]
            val name = if (waypoint.name.isEmpty()) "${index + 1}" else "${index + 1} ${waypoint.name}"
            return Mark(waypoint.x, waypoint.y, waypoint.z, name, color or (0xFF shl 24), beam).also { out.add(it) }
        }
        fun line(from: Int, to: Int, color: Int) {
            val a = points[from]
            val b = points[to]
            lines.add(Segment(a.x + 0.5, a.y + 0.5, a.z + 0.5, b.x + 0.5, b.y + 0.5, b.z + 0.5, color or (0xFF shl 24)))
        }
        if (cfg.waypointsRouteShowAll) {
            // The whole route, for building it: every stop in the group's color, the next one set off.
            for (i in 0 until size) {
                val m = mark(i, if (i == target) cfg.waypointsRouteCurrentColor else group.color, i == target && cfg.waypointsBeam)
                if (i == target) targets.add(m)
                if (i + 1 < size) line(i, i + 1, group.color)
            }
            return
        }
        // The stop before, so the way just come stays readable, the next one, and a few after it.
        val after = cfg.waypointsRouteNextCount.toInt().coerceIn(0, size - 1)
        val drawn = HashSet<Int>()
        drawn.add(target)
        targets.add(mark(target, cfg.waypointsRouteCurrentColor, cfg.waypointsBeam))
        var from = target
        for (n in 1..after) {
            val index = (target + n) % size
            if (!drawn.add(index)) break
            mark(index, cfg.waypointsRouteNextColor, false)
            line(from, index, cfg.waypointsRouteNextColor)
            from = index
        }
        val before = Math.floorMod(target - 1, size)
        if (drawn.add(before)) mark(before, cfg.waypointsRoutePreviousColor, false)
    }

    // ------------------------------------------------------------------------------------ drawing

    fun submit(context: LevelRenderContext) {
        val shown = marks
        if (shown.isEmpty()) return
        val cfg = AlpakaConfig.instance
        val camera = context.levelState().cameraRenderState
        val camX = camera.pos.x
        val camY = camera.pos.y
        val camZ = camera.pos.z
        val poseStack = context.poseStack()
        val out = context.submitNodeCollector()

        // The lines of this frame: the routes' own, and one from the crosshair to each next stop and the destination.
        val lines = ArrayList<Segment>(segments)
        val led = destination
        val ends = if (!cfg.waypointsLineToTarget) listOfNotNull(led) else if (led != null) targets + led else targets
        if (ends.isNotEmpty()) {
            val start = lineStart()
            if (start != null) {
                for (target in ends) {
                    lines.add(Segment(start[0], start[1], start[2], target.x + 0.5, target.y + 0.5, target.z + 0.5, target.color))
                }
            }
        }

        out.submitCustomGeometry(poseStack, BlockOverlayRenderTypes.noDepthQuads()) { pose, buffer ->
            for (mark in shown) {
                val x0 = (mark.x - GROW - camX).toFloat()
                val y0 = (mark.y - GROW - camY).toFloat()
                val z0 = (mark.z - GROW - camZ).toFloat()
                val x1 = (mark.x + 1 + GROW - camX).toFloat()
                val y1 = (mark.y + 1 + GROW - camY).toFloat()
                val z1 = (mark.z + 1 + GROW - camZ).toFloat()
                box(buffer, pose, alpha(mark.color, FILL_ALPHA), x0, y0, z0, x1, y1, z1)
                if (mark.beam) {
                    val bx0 = (mark.x + 0.5 - BEAM_HALF - camX).toFloat()
                    val bz0 = (mark.z + 0.5 - BEAM_HALF - camZ).toFloat()
                    val bx1 = (mark.x + 0.5 + BEAM_HALF - camX).toFloat()
                    val bz1 = (mark.z + 0.5 + BEAM_HALF - camZ).toFloat()
                    sides(buffer, pose, alpha(mark.color, BEAM_ALPHA), bx0, y1, bz0, bx1, (mark.y + 1 + BEAM_HEIGHT - camY).toFloat(), bz1)
                }
            }
        }
        out.submitCustomGeometry(poseStack, BlockOverlayRenderTypes.noDepthLines()) { pose, buffer ->
            for (mark in shown) {
                edges(buffer, pose, mark.color,
                    (mark.x - GROW - camX).toFloat(), (mark.y - GROW - camY).toFloat(), (mark.z - GROW - camZ).toFloat(),
                    (mark.x + 1 + GROW - camX).toFloat(), (mark.y + 1 + GROW - camY).toFloat(), (mark.z + 1 + GROW - camZ).toFloat())
            }
            for (segment in lines) {
                line(buffer, pose, segment.color,
                    (segment.x0 - camX).toFloat(), (segment.y0 - camY).toFloat(), (segment.z0 - camZ).toFloat(),
                    (segment.x1 - camX).toFloat(), (segment.y1 - camY).toFloat(), (segment.z1 - camZ).toFloat())
            }
        }

        val font = Minecraft.getInstance().font
        val textOut = out.order(1)
        val base = TEXT_SCALE * cfg.waypointsLabelScale.coerceIn(0.5f, 3.0f)
        for (mark in shown) {
            // Over the block, from the camera, in double precision first: far from the origin a
            // float cannot hold a block position finely.
            var dx = mark.x + 0.5 - camX
            var dy = mark.y + LABEL_ABOVE - camY
            var dz = mark.z + 0.5 - camZ
            val distance = sqrt(dx * dx + dy * dy + dz * dz)
            if (distance < LABEL_HIDE) continue
            // The label is built again only when the distance it shows changed; -1 stands for none.
            val metres = if (cfg.waypointsShowDistance) shownMetres(distance) else -1
            if (mark.text == null || mark.metres != metres) {
                mark.metres = metres
                val text = label(mark, metres)
                mark.text = text
                mark.width = font.width(text).toFloat()
            }
            val text = mark.text ?: continue
            if (mark.width <= 0f) continue
            if (distance > LABEL_FAR) {
                val pull = LABEL_FAR / distance
                dx *= pull
                dy *= pull
                dz *= pull
            }
            val scale = (base * max(1.0, minOf(distance, LABEL_FAR) / LABEL_NEAR)).toFloat()
            poseStack.pushPose()
            poseStack.translate(dx, dy, dz)
            poseStack.rotate(camera.orientation)
            poseStack.scale(scale, -scale, scale)
            textOut.submitText(poseStack, -mark.width / 2f, -4f, text, false, Font.DisplayMode.SEE_THROUGH,
                LightCoordsUtil.FULL_BRIGHT, -1, LABEL_BACKGROUND, 0)
            poseStack.popPose()
        }
    }

    /**
     * The distance a label shows: whole metres up close, in steps of [FAR_STEP] metres beyond
     * [FAR_FROM], where a metre more or less tells nothing and walking would rebuild every far
     * label every few ticks.
     */
    @JvmStatic
    fun shownMetres(distance: Double): Int {
        val metres = distance.toInt()
        return if (distance < FAR_FROM) metres else metres / FAR_STEP * FAR_STEP
    }

    private const val FAR_FROM = 4 * LABEL_NEAR
    private const val FAR_STEP = 5

    /** The name in the waypoint's color and the distance behind it in gray; either may be missing. */
    private fun label(mark: Mark, metres: Int): FormattedCharSequence {
        val text = Component.empty()
        if (mark.name.isNotEmpty()) text.append(Component.literal(mark.name).withStyle(Style.EMPTY.withColor(mark.color and 0xFFFFFF)))
        if (metres >= 0) {
            text.append(Component.literal((if (mark.name.isNotEmpty()) " " else "") + metres + "m")
                .withStyle(Style.EMPTY.withColor(if (mark.name.isNotEmpty()) 0xBDBDBD else mark.color and 0xFFFFFF)))
        }
        return text.visualOrderText
    }

    /**
     * Just in front of the camera in first person, so the line leaves from the crosshair; in front
     * of the player's eyes while the camera is detached. Null without a player.
     */
    private fun lineStart(): DoubleArray? {
        val mc = Minecraft.getInstance()
        val camera = mc.gameRenderer.mainCamera()
        if (camera.isInitialized && !camera.isDetached) {
            val forward = camera.forwardVector()
            val pos = camera.position()
            return doubleArrayOf(pos.x + forward.x() * LINE_START, pos.y + forward.y() * LINE_START, pos.z + forward.z() * LINE_START)
        }
        val player = mc.player ?: return null
        val partialTick = mc.deltaTracker.getGameTimeDeltaPartialTick(true)
        val eye = player.getEyePosition(partialTick)
        val look = player.getViewVector(partialTick)
        return doubleArrayOf(eye.x + look.x * LINE_START, eye.y + look.y * LINE_START, eye.z + look.z * LINE_START)
    }

    private fun alpha(color: Int, alpha: Int) = (color and 0xFFFFFF) or (alpha shl 24)

    /** The six faces of a box. The see-through quad type does not cull faces, so one winding per side is enough. */
    private fun box(buffer: VertexConsumer, pose: PoseStack.Pose, argb: Int,
                    x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float) {
        quad(buffer, pose, argb, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1)
        quad(buffer, pose, argb, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0)
        sides(buffer, pose, argb, x0, y0, z0, x1, y1, z1)
    }

    /** The four upright faces: all a beam needs, its ends being out of sight. */
    private fun sides(buffer: VertexConsumer, pose: PoseStack.Pose, argb: Int,
                      x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float) {
        quad(buffer, pose, argb, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0)
        quad(buffer, pose, argb, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1)
        quad(buffer, pose, argb, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0)
        quad(buffer, pose, argb, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1)
    }

    private fun quad(buffer: VertexConsumer, pose: PoseStack.Pose, argb: Int,
                     ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float,
                     cx: Float, cy: Float, cz: Float, dx: Float, dy: Float, dz: Float) {
        buffer.addVertex(pose, ax, ay, az).setColor(argb)
        buffer.addVertex(pose, bx, by, bz).setColor(argb)
        buffer.addVertex(pose, cx, cy, cz).setColor(argb)
        buffer.addVertex(pose, dx, dy, dz).setColor(argb)
    }

    private fun edges(buffer: VertexConsumer, pose: PoseStack.Pose, argb: Int,
                      x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float) {
        line(buffer, pose, argb, x0, y0, z0, x1, y0, z0)
        line(buffer, pose, argb, x0, y0, z1, x1, y0, z1)
        line(buffer, pose, argb, x0, y0, z0, x0, y0, z1)
        line(buffer, pose, argb, x1, y0, z0, x1, y0, z1)
        line(buffer, pose, argb, x0, y1, z0, x1, y1, z0)
        line(buffer, pose, argb, x0, y1, z1, x1, y1, z1)
        line(buffer, pose, argb, x0, y1, z0, x0, y1, z1)
        line(buffer, pose, argb, x1, y1, z0, x1, y1, z1)
        line(buffer, pose, argb, x0, y0, z0, x0, y1, z0)
        line(buffer, pose, argb, x1, y0, z0, x1, y1, z0)
        line(buffer, pose, argb, x0, y0, z1, x0, y1, z1)
        line(buffer, pose, argb, x1, y0, z1, x1, y1, z1)
    }

    /** One line; the line shader needs its direction as the normal and a width on every vertex. */
    private fun line(buffer: VertexConsumer, pose: PoseStack.Pose, argb: Int,
                     x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float) {
        var nx = x1 - x0
        var ny = y1 - y0
        var nz = z1 - z0
        val length = sqrt((nx * nx + ny * ny + nz * nz).toDouble()).toFloat()
        if (length < 1.0e-5f) return
        nx /= length
        ny /= length
        nz /= length
        buffer.addVertex(pose, x0, y0, z0).setColor(argb).setNormal(pose, nx, ny, nz).setLineWidth(LINE_WIDTH)
        buffer.addVertex(pose, x1, y1, z1).setColor(argb).setNormal(pose, nx, ny, nz).setLineWidth(LINE_WIDTH)
    }

    /** The box sits a hair outside the block's faces, so it does not flicker against them where it is not through a wall. */
    private const val GROW = 0.002
    /** How far above the block's bottom its label floats. */
    private const val LABEL_ABOVE = 1.6
}
