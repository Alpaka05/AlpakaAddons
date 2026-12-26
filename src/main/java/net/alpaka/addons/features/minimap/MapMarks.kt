package net.alpaka.addons.features.minimap

import net.alpaka.addons.client.gui.AlpakaGuiElementSink
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.waypoints.Routes
import net.alpaka.addons.features.waypoints.Waypoint
import net.alpaka.addons.features.waypoints.WaypointGroup
import net.alpaka.addons.features.waypoints.WaypointStore
import net.minecraft.client.gui.navigation.ScreenRectangle
import org.joml.Matrix3x2fc
import kotlin.math.abs

/**
 * Where a map lies on the screen and what it shows, so the HUD and the full map place their marks
 * the same way. Screen positions are in the units of the pose the map is drawn under.
 */
open class MapView {
    /** The world position at the map's middle. */
    @JvmField var centerX = 0.0
    @JvmField var centerZ = 0.0
    /** The map's middle on the screen. */
    @JvmField var originX = 0f
    @JvmField var originY = 0f
    /** How far the map is turned (see [MapGeometry.turn]), and how many units a block is wide. */
    @JvmField var turn = 0f
    @JvmField var scale = 1f
    /** Half the map's width and height. */
    @JvmField var halfWidth = 0f
    @JvmField var halfHeight = 0f
    /**
     * The minimap: a circle or a square that marks are cut to, with the next stop of a route kept
     * on its rim. The full map is a plain rectangle, cut by the scissor.
     */
    @JvmField var shaped = false
    @JvmField var round = false

    /**
     * The screen position of the world position [x], [y], [z], relative to the map's middle, into [out].
     * False for one that has no place on the map; a flat map, where the height does not matter, has one
     * for every position.
     */
    open fun offset(x: Double, y: Double, z: Double, out: FloatArray): Boolean {
        MapGeometry.toScreen(x - centerX, z - centerZ, turn, scale, out)
        return true
    }

    /** Whether the point [x], [y] (relative to the middle) is on the map, [inset] units in from its edge. */
    fun shows(x: Float, y: Float, inset: Float): Boolean =
        if (shaped) MapGeometry.inside(x, y, halfWidth, round, inset)
        else abs(x) <= halfWidth - inset && abs(y) <= halfHeight - inset

    /** The world position under the screen point [x], [y] (relative to the middle), into [out]. */
    fun world(x: Float, y: Float, out: DoubleArray) {
        MapGeometry.toWorld(x, y, turn, scale, out)
        out[0] += centerX
        out[1] += centerZ
    }
}

/**
 * The player's waypoints and routes on a map, from the Waypoints feature's own groups: the same
 * ones it shows in the world on this island, in their colors. A route shows its path and its stops,
 * the next stop larger and in the route's "current" color; on the minimap a next stop beyond the
 * edge is kept on the rim, pointing the way.
 */
object MapMarks {
    private const val EDGE = 0xB0000000.toInt()
    private val a = FloatArray(2)
    private val b = FloatArray(2)
    private val clipped = FloatArray(4)

    /** Whether the map shows waypoints at all: both the option and the Waypoints feature are on. */
    @JvmStatic
    fun enabled(): Boolean {
        val cfg = AlpakaConfig.instance
        return cfg.islandMinimapWaypoints && cfg.waypointsEnabled
    }

    /** Every waypoint shown on [island], with its group, place in the group and whether it is a route's next stop. */
    @JvmStatic
    fun forEachShown(island: String, action: (WaypointGroup, Int, Waypoint, Boolean) -> Unit) {
        for (group in WaypointStore.groups) {
            if (!group.shownOn(island) || group.waypoints.isEmpty()) continue
            val target = if (group.route) Routes.target(group) else -1
            for ((index, waypoint) in group.waypoints.withIndex()) action(group, index, waypoint, index == target)
        }
    }

    /**
     * Submits the marks of every group shown on [island]. [unit] is how wide a mark is in the
     * pose's units (1 on the HUD's own pixels), [toScreen] how many screen pixels one unit covers.
     */
    @JvmStatic
    fun draw(sink: AlpakaGuiElementSink, pose: Matrix3x2fc, toScreen: Float, scissor: ScreenRectangle?,
             view: MapView, island: String, unit: Float) {
        val currentColor = AlpakaConfig.instance.waypointsRouteCurrentColor
        for (group in WaypointStore.groups) {
            if (!group.shownOn(island) || group.waypoints.isEmpty()) continue
            val color = group.color or 0xFF000000.toInt()
            val points = group.waypoints
            if (!group.route) {
                for (waypoint in points) dot(sink, pose, toScreen, scissor, view, waypoint, 2.2f * unit, unit, color, false)
                continue
            }
            val n = points.size
            val segments = if (n < 2) 0 else if (n == 2) 1 else n
            val lineColor = color and 0x00FFFFFF or (0xB0 shl 24)
            for (i in 0 until segments) {
                line(sink, pose, toScreen, scissor, view, points[i], points[(i + 1) % n], 0.7f * unit, lineColor)
            }
            val target = Routes.target(group)
            for (i in 0 until n) if (i != target) dot(sink, pose, toScreen, scissor, view, points[i], 1.6f * unit, unit, color, false)
            if (target in 0 until n) dot(sink, pose, toScreen, scissor, view, points[target], 2.8f * unit, unit, currentColor, true)
        }
    }

    /** Where the player is being led ([net.alpaka.addons.features.waypoints.Destination]): on the minimap kept on its rim while it is off the map. */
    @JvmStatic
    fun destination(sink: AlpakaGuiElementSink, pose: Matrix3x2fc, toScreen: Float, scissor: ScreenRectangle?,
                    view: MapView, waypoint: Waypoint, unit: Float) =
        dot(sink, pose, toScreen, scissor, view, waypoint, 2.8f * unit, unit, AlpakaConfig.instance.waypointsRouteCurrentColor or 0xFF000000.toInt(), true)

    private fun line(sink: AlpakaGuiElementSink, pose: Matrix3x2fc, toScreen: Float, scissor: ScreenRectangle?,
                     view: MapView, from: Waypoint, to: Waypoint, halfWidth: Float, color: Int) {
        if (!view.offset(from.x + 0.5, from.y + 0.5, from.z + 0.5, a) ||
            !view.offset(to.x + 0.5, to.y + 0.5, to.z + 0.5, b)) return
        val ax: Float
        val ay: Float
        val bx: Float
        val by: Float
        if (view.shaped) {
            if (!MapGeometry.clip(a[0], a[1], b[0], b[1], view.halfWidth, view.round, clipped)) return
            ax = clipped[0]; ay = clipped[1]; bx = clipped[2]; by = clipped[3]
        } else {
            // Both ends beyond the same edge: nothing of it shows; the scissor cuts the rest.
            if (a[0] < -view.halfWidth && b[0] < -view.halfWidth || a[0] > view.halfWidth && b[0] > view.halfWidth ||
                a[1] < -view.halfHeight && b[1] < -view.halfHeight || a[1] > view.halfHeight && b[1] > view.halfHeight) return
            ax = a[0]; ay = a[1]; bx = b[0]; by = b[1]
        }
        sink.`alpaka$submitElement`(MapMarkRenderState(pose, view.originX + ax, view.originY + ay,
            view.originX + bx, view.originY + by, halfWidth, color, toScreen, scissor))
    }

    /** A waypoint's dot with a dark ring; [keep] holds it on the minimap's rim when it lies beyond. */
    private fun dot(sink: AlpakaGuiElementSink, pose: Matrix3x2fc, toScreen: Float, scissor: ScreenRectangle?,
                    view: MapView, waypoint: Waypoint, radius: Float, unit: Float, color: Int, keep: Boolean) {
        if (!view.offset(waypoint.x + 0.5, waypoint.y + 0.5, waypoint.z + 0.5, a)) return
        var x = a[0]
        var y = a[1]
        val ring = radius + 0.8f * unit
        if (!view.shows(x, y, if (view.shaped) ring else -ring)) {
            if (!keep || !view.shaped) return
            MapGeometry.pullInside(x, y, view.halfWidth, view.round, ring + 1f, a)
            x = a[0]
            y = a[1]
        }
        val cx = view.originX + x
        val cy = view.originY + y
        dot(sink, pose, toScreen, scissor, cx, cy, radius, unit, color)
    }

    /** A dot at [cx], [cy] with its dark ring. */
    @JvmStatic
    fun dot(sink: AlpakaGuiElementSink, pose: Matrix3x2fc, toScreen: Float, scissor: ScreenRectangle?,
            cx: Float, cy: Float, radius: Float, unit: Float, color: Int) {
        sink.`alpaka$submitElement`(MapMarkRenderState(pose, cx, cy, cx, cy, radius + 0.8f * unit, EDGE, toScreen, scissor))
        sink.`alpaka$submitElement`(MapMarkRenderState(pose, cx, cy, cx, cy, radius, color, toScreen, scissor))
    }
}
