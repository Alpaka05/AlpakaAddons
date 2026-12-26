package net.alpaka.addons.features.minimap

import net.alpaka.addons.client.gui.AlpakaGuiElementSink
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.waypoints.Routes
import net.alpaka.addons.features.waypoints.Waypoint
import net.alpaka.addons.features.waypoints.WaypointGroup
import net.alpaka.addons.features.waypoints.WaypointStore
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.navigation.ScreenRectangle
import org.joml.Matrix3x2f
import kotlin.math.hypot

/**
 * The player's waypoints and routes as they are drawn on the full map's parchment ([MapSheet]): flags
 * in their groups' colors, a route as a dashed line with a dot at each stop, and an X on the next one.
 * The minimap has its plain dots for the same ones ([MapMarks]).
 */
object MapSheetMarks {
    private const val FLAG = 15f
    private const val CROSS = 14f
    private const val STOP = 2.1f
    /** Half of a dashed line's width, with the ink around it. */
    private const val PATH = 2f
    /** Where the foot of the flag's pole is in its picture. */
    private const val FOOT_X = 3.6f / 16f
    private const val FOOT_Y = 14.9f / 16f
    /** Lines are cut this far from the map's middle: well outside of it, but short enough for the GPU's numbers. */
    private const val FAR = 3000f

    private val a = FloatArray(2)
    private val b = FloatArray(2)
    private val cut = FloatArray(4)

    fun draw(g: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, view: MapView, island: String, scale: Float) {
        for (group in WaypointStore.groups) {
            if (!group.shownOn(island) || group.waypoints.isEmpty()) continue
            if (group.route) route(g, sink, view, group, scale)
            else for (waypoint in group.waypoints) if (at(view, waypoint, a)) flag(g, view.originX + a[0], view.originY + a[1], group.color)
        }
    }

    private fun route(g: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, view: MapView, group: WaypointGroup, scale: Float) {
        val pose = Matrix3x2f(g.pose())
        val scissor = sink.`alpaka$currentScissor`()
        val color = group.color or 0xFF000000.toInt()
        val points = group.waypoints
        val n = points.size
        for (i in 0 until if (n < 2) 0 else if (n == 2) 1 else n) {
            if (at(view, points[i], a) && at(view, points[(i + 1) % n], b)) dashes(sink, view, pose, color, scale, scissor)
        }
        val target = Routes.target(group)
        for (i in 0 until n) if (i != target && at(view, points[i], a)) {
            MapMarks.dot(sink, pose, scale, scissor, view.originX + a[0], view.originY + a[1], STOP, 1f, color)
        }
        if (target in 0 until n && at(view, points[target], a)) {
            val x = view.originX + a[0] - CROSS / 2
            val y = view.originY + a[1] - CROSS / 2
            MapSheet.icon(g, MapSheet.Icon.CROSS_EDGE, x, y, CROSS, MapSheet.INK)
            MapSheet.icon(g, MapSheet.Icon.CROSS, x, y, CROSS, AlpakaConfig.instance.waypointsRouteCurrentColor or 0xFF000000.toInt())
        }
    }

    /** The way from [x], [y], [z] in the world to the place the player is being led to. */
    fun way(g: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, view: MapView, x: Double, y: Double, z: Double, to: Waypoint, scale: Float) {
        val tx = to.x + 0.5
        val ty = to.y + 1.0
        val tz = to.z + 0.5
        if (!view.offset(tx, ty, tz, b)) return
        // From behind the model's viewer it comes from as far back along the way as there is a place for.
        var part = 1.0
        while (!view.offset(tx + (x - tx) * part, ty + (y - ty) * part, tz + (z - tz) * part, a)) {
            part /= 2
            if (part < 0.01) return
        }
        dashes(sink, view, Matrix3x2f(g.pose()), AlpakaConfig.instance.waypointsRouteCurrentColor or 0xFF000000.toInt(), scale, sink.`alpaka$currentScissor`())
    }

    /** Dashes from [a] to [b]. */
    private fun dashes(sink: AlpakaGuiElementSink, view: MapView, pose: Matrix3x2f, color: Int, scale: Float, scissor: ScreenRectangle?) {
        if (!MapGeometry.clip(a[0], a[1], b[0], b[1], FAR, false, cut) || hypot(cut[2] - cut[0], cut[3] - cut[1]) < 1f) return
        sink.`alpaka$submitElement`(MapSheetRenderState.dashes(pose, view.originX + cut[0], view.originY + cut[1],
            view.originX + cut[2], view.originY + cut[3], PATH, color, scale, scissor))
    }

    private fun flag(g: GuiGraphicsExtractor, x: Float, y: Float, color: Int) {
        val left = x - FLAG * FOOT_X
        val top = y - FLAG * FOOT_Y
        MapSheet.icon(g, MapSheet.Icon.FLAG_EDGE, left, top, FLAG, MapSheet.INK)
        MapSheet.icon(g, MapSheet.Icon.FLAG, left, top, FLAG, color or 0xFF000000.toInt())
    }

    /** How far the waypoint's mark reaches over its place on the map, in GUI pixels: a flag stands on it. */
    fun height(group: WaypointGroup): Float = if (group.route) 4f else FLAG * FOOT_Y

    /** Where the waypoint is on the map, from its middle; false for one the map has no place for. */
    fun at(view: MapView, waypoint: Waypoint, out: FloatArray): Boolean =
        view.offset(waypoint.x + 0.5, waypoint.y.toDouble(), waypoint.z + 0.5, out)

    /** How far a point is from the mark at [x], [y]: from its place, or from the flag's cloth. */
    fun away(group: WaypointGroup, x: Float, y: Float, mx: Double, my: Double): Float {
        val foot = hypot(x - mx.toFloat(), y - my.toFloat())
        return if (group.route) foot else minOf(foot, hypot(x + 4f - mx.toFloat(), y - 10f - my.toFloat()))
    }
}
