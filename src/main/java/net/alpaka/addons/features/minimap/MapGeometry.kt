package net.alpaka.addons.features.minimap

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The minimap's arithmetic: how far it reaches, how it turns, and where on it a place in the world
 * lies, worked out on the screen in the minimap's own pixels around its middle.
 */
object MapGeometry {
    /**
     * The zoom levels: how many blocks the map reaches from its middle to its edge. The Zoom key
     * steps through them and starts over after the last.
     */
    @JvmField val ZOOM_RADII = intArrayOf(24, 40, 64, 104, 160)
    const val DEFAULT_ZOOM = 2

    @JvmStatic
    fun zoomRadius(level: Int): Int = ZOOM_RADII[level.coerceIn(0, ZOOM_RADII.size - 1)]

    @JvmStatic
    fun nextZoom(level: Int): Int = (level.coerceIn(0, ZOOM_RADII.size - 1) + 1) % ZOOM_RADII.size

    /**
     * How far the map is turned, in radians, clockwise on the screen. Turning with the player, the
     * way they look points up; otherwise north does. A yaw of 0 looks south, 90 west.
     */
    @JvmStatic
    fun turn(yaw: Float, withView: Boolean): Float =
        if (withView) Math.toRadians(180.0 - yaw).toFloat() else 0f

    /** Where the block offset [dx], [dz] from the middle lands on a map turned by [turn], [scale] pixels a block. */
    @JvmStatic
    fun toScreen(dx: Double, dz: Double, turn: Float, scale: Float, out: FloatArray) {
        val c = cos(turn.toDouble())
        val s = sin(turn.toDouble())
        out[0] = ((dx * c - dz * s) * scale).toFloat()
        out[1] = ((dx * s + dz * c) * scale).toFloat()
    }

    /** The block offset from the middle that the screen offset [sx], [sy] shows: the reverse of [toScreen]. */
    @JvmStatic
    fun toWorld(sx: Float, sy: Float, turn: Float, scale: Float, out: DoubleArray) {
        val c = cos(turn.toDouble())
        val s = sin(turn.toDouble())
        val x = sx / scale.toDouble()
        val y = sy / scale.toDouble()
        out[0] = x * c + y * s
        out[1] = -x * s + y * c
    }

    /** Whether a point lies within the map's shape, [inset] pixels in from its edge, [half] pixels from its middle. */
    @JvmStatic
    fun inside(x: Float, y: Float, half: Float, round: Boolean, inset: Float): Boolean {
        val reach = half - inset
        return if (round) x * x + y * y <= reach * reach else abs(x) <= reach && abs(y) <= reach
    }

    /**
     * The point moved in from beyond the edge, along the line from the middle, to [inset] pixels
     * inside it: where a stop off the map is pointed at. A point already inside stays where it is.
     */
    @JvmStatic
    fun pullInside(x: Float, y: Float, half: Float, round: Boolean, inset: Float, out: FloatArray) {
        val reach = half - inset
        val factor = if (round) {
            val length = sqrt(x * x + y * y)
            if (length <= reach) 1f else reach / length
        } else {
            val far = max(abs(x), abs(y))
            if (far <= reach) 1f else reach / far
        }
        out[0] = x * factor
        out[1] = y * factor
    }

    /**
     * The part of the line from (ax, ay) to (bx, by) inside the map's shape, as start and end in
     * [out]; false when none of it is.
     */
    @JvmStatic
    fun clip(ax: Float, ay: Float, bx: Float, by: Float, half: Float, round: Boolean, out: FloatArray): Boolean =
        if (round) clipCircle(ax, ay, bx, by, half, out) else clipSquare(ax, ay, bx, by, half, out)

    private fun clipCircle(ax: Float, ay: Float, bx: Float, by: Float, r: Float, out: FloatArray): Boolean {
        val dx = bx - ax
        val dy = by - ay
        val a = dx * dx + dy * dy
        val inA = ax * ax + ay * ay <= r * r
        val inB = bx * bx + by * by <= r * r
        if (inA && inB) return set(out, ax, ay, bx, by)
        if (a < 1e-6f) return false
        // Where the line meets the circle: |A + t (B - A)| = r.
        val b = 2 * (ax * dx + ay * dy)
        val c = ax * ax + ay * ay - r * r
        val disc = b * b - 4 * a * c
        if (disc <= 0f) return false
        val root = sqrt(disc)
        val t0 = max(0f, (-b - root) / (2 * a))
        val t1 = minOf(1f, (-b + root) / (2 * a))
        if (t0 >= t1) return false
        return set(out, ax + dx * t0, ay + dy * t0, ax + dx * t1, ay + dy * t1)
    }

    /** Liang and Barsky's clipping against the square from -half to half. */
    private fun clipSquare(ax: Float, ay: Float, bx: Float, by: Float, half: Float, out: FloatArray): Boolean {
        val dx = bx - ax
        val dy = by - ay
        var t0 = 0f
        var t1 = 1f
        val p = floatArrayOf(-dx, dx, -dy, dy)
        val q = floatArrayOf(ax + half, half - ax, ay + half, half - ay)
        for (i in 0 until 4) {
            if (p[i] == 0f) {
                if (q[i] < 0f) return false
                continue
            }
            val t = q[i] / p[i]
            if (p[i] < 0f) {
                if (t > t1) return false
                if (t > t0) t0 = t
            } else {
                if (t < t0) return false
                if (t < t1) t1 = t
            }
        }
        return set(out, ax + dx * t0, ay + dy * t0, ax + dx * t1, ay + dy * t1)
    }

    private fun set(out: FloatArray, ax: Float, ay: Float, bx: Float, by: Float): Boolean {
        out[0] = ax
        out[1] = ay
        out[2] = bx
        out[3] = by
        return true
    }
}

/** Where on the island the player is, as the HUD names it under the map. */
object MapLocation {
    /** The markers Hypixel's sidebar starts the zone line with: ⏣ on SkyBlock, ф in the Rift. */
    private val MARKERS = charArrayOf('⏣', 'ф')

    /**
     * The zone the sidebar names ("Village" from " ⏣ Village"), or null when it names none. The
     * lines come with their color codes already stripped.
     */
    @JvmStatic
    fun zone(sidebar: List<String>): String? {
        for (line in sidebar) {
            val at = line.indexOfAny(MARKERS)
            if (at < 0) continue
            val zone = line.substring(at + 1).trim()
            if (zone.isNotEmpty()) return zone
        }
        return null
    }

    /**
     * The line under the map: the island, then the zone, or just one of them where the other is
     * missing or says the same ("Crimson Isle" on the Crimson Isle).
     */
    @JvmStatic
    fun label(island: String?, zone: String?): String? {
        val isle = island?.takeIf { it.isNotBlank() }
        val part = zone?.takeIf { it.isNotBlank() }
        return when {
            isle == null -> part
            part == null || part.equals(isle, ignoreCase = true) -> isle
            else -> "$isle · $part"
        }
    }
}
