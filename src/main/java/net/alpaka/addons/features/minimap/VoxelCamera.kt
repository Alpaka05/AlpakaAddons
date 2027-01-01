package net.alpaka.addons.features.minimap

import org.joml.Matrix4f
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * The 3D map's camera: it looks at a point of the island from [distance] blocks away, turned [yaw]
 * around the upright (0 looks north) and tipped [pitch] down from the horizon.
 *
 * It always looks down, every ray of the picture does ([MIN_PITCH] is more than half of [FOV]):
 * undersides are never in view, which the mesh leaves out, and every spot of the picture has a spot
 * on the ground.
 */
class VoxelCamera {
    @JvmField var x = 0.0
    @JvmField var y = 64.0
    @JvmField var z = 0.0
    @JvmField var yaw = 0f
    @JvmField var pitch = 0.9f
    @JvmField var distance = 170.0
    /** The picture's width over its height. */
    @JvmField var aspect = 1f

    private val direction = DoubleArray(3)

    /** Where the camera itself is. */
    fun eyeX(): Double = x - sin(yaw.toDouble()) * cos(pitch.toDouble()) * distance
    fun eyeY(): Double = y + sin(pitch.toDouble()) * distance
    fun eyeZ(): Double = z + cos(yaw.toDouble()) * cos(pitch.toDouble()) * distance

    /** Nothing nearer to the camera than this is drawn. */
    private fun near(): Double = (distance * 0.02).coerceAtLeast(0.5)

    /**
     * World to clip space for positions counted from [originX], [originZ], which keeps them small.
     * Depth is reversed as everywhere in the game since 26.x: near is 1, far 0.
     */
    fun matrix(originX: Double, originZ: Double, zeroToOne: Boolean, out: Matrix4f): Matrix4f {
        val near = near().toFloat()
        val far = (distance * 8 + 2000).toFloat()
        return out.setPerspective(FOV, aspect, far, near, zeroToOne)
            .translate(0f, 0f, -distance.toFloat())
            .rotateX(pitch)
            .rotateY(yaw)
            .translate((originX - x).toFloat(), (-y).toFloat(), (originZ - z).toFloat())
    }

    /**
     * Where the world position shows in the picture, into [out]: across and down, -1 to 1 from edge to
     * edge. False for one behind the camera or right at it.
     */
    fun project(px: Double, py: Double, pz: Double, out: FloatArray): Boolean {
        val dx = px - x
        val dy = py - y
        val dz = pz - z
        val sy = sin(yaw.toDouble())
        val cy = cos(yaw.toDouble())
        val sp = sin(pitch.toDouble())
        val cp = cos(pitch.toDouble())
        val right = dx * cy + dz * sy
        val back = -dx * sy + dz * cy
        val up = dy * cp - back * sp
        val depth = distance - (dy * sp + back * cp)
        if (depth < near()) return false
        val scale = 1.0 / (depth * TAN)
        out[0] = (right * scale / aspect).toFloat()
        out[1] = (-up * scale).toFloat()
        return true
    }

    /** The direction (not of length 1) of the ray through the picture's [sx], [sy] (as [project] gives them), into [out]. */
    fun ray(sx: Float, sy: Float, out: DoubleArray) {
        val right = sx * TAN * aspect
        val up = -sy * TAN
        val s = sin(yaw.toDouble())
        val c = cos(yaw.toDouble())
        val sp = sin(pitch.toDouble())
        val cp = cos(pitch.toDouble())
        // The view's up and back, tipped back upright, then turned.
        val dy = up * cp - sp
        val back = -up * sp - cp
        out[0] = right * c - back * s
        out[1] = dy
        out[2] = right * s + back * c
    }

    /** Where that ray meets the height [height], into [out] (x, z). */
    fun onPlane(sx: Float, sy: Float, height: Double, out: DoubleArray) {
        ray(sx, sy, direction)
        val t = (height - eyeY()) / direction[1]
        out[0] = eyeX() + direction[0] * t
        out[1] = eyeZ() + direction[2] * t
    }

    /**
     * Follows the ray to the first column it hits: [heightAt] gives a column's top (the height a
     * player would stand at), or [Int.MIN_VALUE] for none. The block's x, top and z go into [out].
     * False when it hits nothing within [reach] blocks.
     */
    inline fun pick(sx: Float, sy: Float, top: Int, bottom: Int, reach: Int, out: IntArray, heightAt: (Int, Int) -> Int): Boolean {
        val d = DoubleArray(3)
        ray(sx, sy, d)
        // Down to the highest block there can be at once.
        val start = ((top - eyeY()) / d[1]).coerceAtLeast(0.0)
        var px = eyeX() + d[0] * start
        var py = eyeY() + d[1] * start
        var pz = eyeZ() + d[2] * start
        var bx = kotlin.math.floor(px).toInt()
        var bz = kotlin.math.floor(pz).toInt()
        for (i in 0 until reach) {
            // To the end of this column: the height the ray leaves it at.
            val tx = if (d[0] > 0) (bx + 1 - px) / d[0] else if (d[0] < 0) (bx - px) / d[0] else Double.MAX_VALUE
            val tz = if (d[2] > 0) (bz + 1 - pz) / d[2] else if (d[2] < 0) (bz - pz) / d[2] else Double.MAX_VALUE
            val t = minOf(tx, tz)
            val height = heightAt(bx, bz)
            val leaves = if (t == Double.MAX_VALUE) Double.NEGATIVE_INFINITY else py + d[1] * t
            if (height != Int.MIN_VALUE && leaves <= height) {
                out[0] = bx
                out[1] = height
                out[2] = bz
                return true
            }
            if (leaves < bottom) return false
            px += d[0] * t
            py = leaves
            pz += d[2] * t
            if (tx <= tz) bx += if (d[0] > 0) 1 else -1 else bz += if (d[2] > 0) 1 else -1
        }
        return false
    }

    /** Brings the point [ax], [ay], [az] nearer by [factor] (under 1) or further away, keeping it where it is in the picture. */
    fun zoom(factor: Double, ax: Double, ay: Double, az: Double) {
        val to = (distance * factor).coerceIn(MIN_DISTANCE, MAX_DISTANCE)
        val f = to / distance
        x = ax + (x - ax) * f
        y = ay + (y - ay) * f
        z = az + (z - az) * f
        distance = to
    }

    /** Turns around another point on the line of sight, at the height [height], without changing the picture. */
    fun pivot(height: Double) {
        val s = sin(pitch.toDouble())
        val to = distance + (y - height) / s
        if (to < MIN_DISTANCE || to > MAX_DISTANCE) return
        val ex = eyeX()
        val ey = eyeY()
        val ez = eyeZ()
        distance = to
        x = ex + sin(yaw.toDouble()) * cos(pitch.toDouble()) * to
        y = ey - s * to
        z = ez - cos(yaw.toDouble()) * cos(pitch.toDouble()) * to
    }

    fun turn(byYaw: Float, byPitch: Float) {
        yaw = (yaw + byYaw).IEEErem((2 * PI).toFloat())
        pitch = (pitch + byPitch).coerceIn(MIN_PITCH, MAX_PITCH)
    }

    private fun Float.IEEErem(by: Float): Float = Math.IEEEremainder(toDouble(), by.toDouble()).toFloat()

    /** How many blocks the picture is high at the point looked at. */
    fun blocksHigh(): Double = 2 * TAN * distance

    companion object {
        /** The angle from the picture's bottom to its top: narrow, so far things are not much smaller than near ones. */
        val FOV = Math.toRadians(35.0).toFloat()
        val TAN = tan(Math.toRadians(35.0) / 2)
        val MIN_PITCH = Math.toRadians(25.0).toFloat()
        val MAX_PITCH = Math.toRadians(89.0).toFloat()
        const val MIN_DISTANCE = 20.0
        const val MAX_DISTANCE = 2400.0
    }
}
