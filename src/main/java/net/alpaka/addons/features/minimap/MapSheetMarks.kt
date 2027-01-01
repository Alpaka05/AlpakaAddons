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
 * The player's waypoints and routes as they are drawn on the full map ([MapSheet]), with the marks the
 * game has for its own maps: banners in their groups' colors, a route as a dotted line with a square at
 * each stop, and an X on the next one.
 * The minimap has its plain dots for the same ones ([MapMarks]).
 */
object MapSheetMarks {
    /** Half of a stop's square, with its rim, in GUI pixels. */
    private const val STOP = 3
    /** The rim of a square, and how far past the map's edge a line still gets its dots. */
    private const val RIM = 1
    private const val SPARE = 8f

    private val a = FloatArray(2)
    private val b = FloatArray(2)
    private val cut = FloatArray(4)

    fun draw(g: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, view: MapView, island: String, scale: Float) {
        for (group in WaypointStore.groups) {
            if (!group.shownOn(island) || group.waypoints.isEmpty()) continue
            if (group.route) route(g, sink, view, group, scale)
            else for (waypoint in group.waypoints) if (at(view, waypoint, a)) banner(g, view.originX + a[0], view.originY + a[1], group.color, scale)
        }
    }

    private fun route(g: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, view: MapView, group: WaypointGroup, scale: Float) {
        val pose = Matrix3x2f(g.pose())
        val scissor = sink.`alpaka$currentScissor`()
        val color = MapSheet.solid(group.color)
        val points = group.waypoints
        val n = points.size
        for (i in 0 until if (n < 2) 0 else if (n == 2) 1 else n) {
            if (at(view, points[i], a) && at(view, points[(i + 1) % n], b)) dots(sink, view, pose, color, scale, scissor)
        }
        val target = Routes.target(group)
        for (i in 0 until n) if (i != target && at(view, points[i], a)) {
            square(g, view.originX + a[0], view.originY + a[1], color, scale)
        }
        if (target in 0 until n && at(view, points[target], a)) {
            MapSheet.mark(g, MapSheet.Mark.TARGET, view.originX + a[0], view.originY + a[1], scale,
                MapSheet.solid(AlpakaConfig.instance.waypointsRouteCurrentColor))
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
        dots(sink, view, Matrix3x2f(g.pose()), MapSheet.solid(AlpakaConfig.instance.waypointsRouteCurrentColor), scale, sink.`alpaka$currentScissor`())
    }

    /** A dotted line from [a] to [b], as far as it is on the map. */
    private fun dots(sink: AlpakaGuiElementSink, view: MapView, pose: Matrix3x2f, color: Int, scale: Float, scissor: ScreenRectangle?) {
        if (!MapGeometry.clip(a[0], a[1], b[0], b[1], maxOf(view.halfWidth, view.halfHeight) + SPARE, false, cut)) return
        val from = hypot((cut[0] - a[0]).toDouble(), (cut[1] - a[1]).toDouble())
        val to = hypot((cut[2] - a[0]).toDouble(), (cut[3] - a[1]).toDouble())
        if (to - from < 1) return
        sink.`alpaka$submitElement`(MapTrailRenderState.of(pose, view.originX + a[0].toDouble(), view.originY + a[1].toDouble(),
            view.originX + b[0].toDouble(), view.originY + b[1].toDouble(), from, to, color, scale, scissor))
    }

    /** A banner that stands on [x], [y]. */
    private fun banner(g: GuiGraphicsExtractor, x: Float, y: Float, color: Int, scale: Float) =
        MapSheet.mark(g, MapSheet.Mark.BANNER, x, y - MapSheet.MARK / 2, scale, MapSheet.solid(color))

    private fun square(g: GuiGraphicsExtractor, x: Float, y: Float, color: Int, scale: Float) {
        g.pose().pushMatrix()
        g.pose().translate(Math.round(x * scale) / scale, Math.round(y * scale) / scale)
        g.fill(-STOP, -STOP, STOP, STOP, MapSheet.BLACK)
        g.fill(RIM - STOP, RIM - STOP, STOP - RIM, STOP - RIM, color)
        g.pose().popMatrix()
    }

    /** How far the waypoint's mark reaches over its place on the map, in GUI pixels: a banner stands on it. */
    fun height(group: WaypointGroup): Float = if (group.route) STOP + 1f else MapSheet.MARK.toFloat()

    /** Where the waypoint is on the map, from its middle; false for one the map has no place for. */
    fun at(view: MapView, waypoint: Waypoint, out: FloatArray): Boolean =
        view.offset(waypoint.x + 0.5, waypoint.y.toDouble(), waypoint.z + 0.5, out)

    /** How far a point is from the mark at [x], [y]: from its place, or from the banner's cloth. */
    fun away(group: WaypointGroup, x: Float, y: Float, mx: Double, my: Double): Float {
        val foot = hypot(x - mx.toFloat(), y - my.toFloat())
        return if (group.route) foot else minOf(foot, hypot(x - mx.toFloat(), y - 10f - my.toFloat()))
    }
}
