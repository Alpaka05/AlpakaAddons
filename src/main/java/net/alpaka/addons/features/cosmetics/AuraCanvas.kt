package net.alpaka.addons.features.cosmetics

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.util.ARGB
import org.joml.Math.fma
import org.joml.Matrix4fc
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What the aura effects draw with: soft glowing sprites, glyphs, ribbons and flat rings, all made of quads
 * whose light is shaped by the aura shader (see `aura.fsh`).
 *
 * Effects work in the player's own frame - x and z across the ground, y up, the feet at the origin -
 * and the canvas moves that onto the player, relative to the camera. Sprites face the camera; ribbons
 * turn about their own length so they always show their full width, the way a light trail would.
 *
 * @param ox the player's feet relative to the camera; together with the camera's right and up
 *   vectors this is everything needed to face geometry towards the viewer.
 * @param strength multiplies every alpha: the Brightness setting.
 */
internal class AuraCanvas(
    private val pose: PoseStack.Pose,
    private val buffer: VertexConsumer,
    private val ox: Float,
    private val oy: Float,
    private val oz: Float,
    private val rightX: Float,
    private val rightY: Float,
    private val rightZ: Float,
    private val upX: Float,
    private val upY: Float,
    private val upZ: Float,
    private val strength: Float,
) {
    // Unpack pose matrix once per frame to avoid vanilla's per-vertex Vector3f allocation and Matrix4fc dispatch.
    private val identityPose: Boolean
    private val translationPose: Boolean
    private val m00: Float; private val m01: Float; private val m02: Float
    private val m10: Float; private val m11: Float; private val m12: Float
    private val m20: Float; private val m21: Float; private val m22: Float
    private val m30: Float; private val m31: Float; private val m32: Float

    init {
        val m = pose.pose()
        val props = m.properties()
        identityPose = (props and Matrix4fc.PROPERTY_IDENTITY.toInt()) != 0
        translationPose = !identityPose && (props and Matrix4fc.PROPERTY_TRANSLATION.toInt()) != 0
        m00 = m.m00(); m01 = m.m01(); m02 = m.m02()
        m10 = m.m10(); m11 = m.m11(); m12 = m.m12()
        m20 = m.m20(); m21 = m.m21(); m22 = m.m22()
        m30 = m.m30(); m31 = m.m31(); m32 = m.m32()
    }

    /**
     * A camera-facing glow at (x, y, z), [size] blocks across.
     *
     * @param sparkle adds the two crossing rays of a star; [spin] turns them, in radians.
     */
    fun sprite(x: Float, y: Float, z: Float, size: Float, rgb: Int, alpha: Float, sparkle: Boolean = false, spin: Float = 0f) {
        val a = alphaByte(alpha)
        if (a == 0 || size <= 0f) return
        val half = size * 0.5f
        val ax: Float; val ay: Float; val az: Float
        val bx: Float; val by: Float; val bz: Float
        if (spin == 0f) {
            ax = rightX * half; ay = rightY * half; az = rightZ * half
            bx = upX * half; by = upY * half; bz = upZ * half
        } else {
            val c = cos(spin) * half
            val s = sin(spin) * half
            // The quad's two half-diagonals in the camera's plane, turned by the spin.
            ax = rightX * c + upX * s
            ay = rightY * c + upY * s
            az = rightZ * c + upZ * s
            bx = upX * c - rightX * s
            by = upY * c - rightY * s
            bz = upZ * c - rightZ * s
        }
        val px = ox + x
        val py = oy + y
        val pz = oz + z
        val u0 = if (sparkle) 2f else 0f
        val color = ARGB.color(a, rgb)
        vertex(px - ax - bx, py - ay - by, pz - az - bz, u0, 0f, color)
        vertex(px + ax - bx, py + ay - by, pz + az - bz, u0 + 1f, 0f, color)
        vertex(px + ax + bx, py + ay + by, pz + az + bz, u0 + 1f, 1f, color)
        vertex(px - ax + bx, py - ay + by, pz - az + bz, u0, 1f, color)
    }

    /**
     * A camera-facing puff of cloud at (x, y, z), [width] by [height] blocks: unlike every other
     * shape it covers what is behind it instead of lighting it. Tinted from [top] at its upper edge to
     * [bottom] at its lower one; the shader adds the billowing outline and the lighting, in a pattern
     * of the puff's own picked by [seed].
     */
    fun puff(x: Float, y: Float, z: Float, width: Float, height: Float, top: Int, bottom: Int, alpha: Float, seed: Int) {
        val a = alphaByte(alpha)
        if (a == 0 || width <= 0f || height <= 0f) return
        val hw = width * 0.5f
        val hh = height * 0.5f
        val ax = rightX * hw; val ay = rightY * hw; val az = rightZ * hw
        val bx = upX * hh; val by = upY * hh; val bz = upZ * hh
        val px = ox + x
        val py = oy + y
        val pz = oz + z
        val low = ARGB.color(a, bottom)
        val high = ARGB.color(a, top)
        val u0 = 4f + 2f * (seed and 63)
        vertex(px - ax - bx, py - ay - by, pz - az - bz, u0, 0f, low)
        vertex(px + ax - bx, py + ay - by, pz + az - bz, u0 + 1f, 0f, low)
        vertex(px + ax + bx, py + ay + by, pz + az + bz, u0 + 1f, 1f, high)
        vertex(px - ax + bx, py - ay + by, pz - az + bz, u0, 1f, high)
    }

    /**
     * A glowing glyph at (x, y, z), [width] by [height] blocks, like a character of digital rain.
     * Unlike the sprites it does not turn to the camera: it stands upright, its width along the
     * ground direction ([dirX], [dirZ], of length 1), so glyphs placed around a circle with the
     * circle's tangent as direction form a real cylinder, seen edge-on at its sides and from behind
     * through the back. The shader draws its strokes; [glyph] (0..255) picks which ones, so the same
     * number always gives the same character.
     */
    fun glyph(x: Float, y: Float, z: Float, width: Float, height: Float, dirX: Float, dirZ: Float,
              rgb: Int, alpha: Float, glyph: Int) {
        val a = alphaByte(alpha)
        if (a == 0 || width <= 0f || height <= 0f) return
        val ax = dirX * width * 0.5f
        val az = dirZ * width * 0.5f
        val hh = height * 0.5f
        val px = ox + x
        val py = oy + y
        val pz = oz + z
        val color = ARGB.color(a, rgb)
        val u0 = -2f - 2f * (glyph and 255)
        vertex(px - ax, py - hh, pz - az, u0, 0f, color)
        vertex(px + ax, py - hh, pz + az, u0 + 1f, 0f, color)
        vertex(px + ax, py + hh, pz + az, u0 + 1f, 1f, color)
        vertex(px - ax, py + hh, pz - az, u0, 1f, color)
    }

    // A ribbon's points, collected between beginRibbon and endRibbon. Kept and regrown rather than
    // allocated per ribbon: an effect draws dozens of them every frame. The arrays live in the
    // companion, as a canvas is made per player per frame and only one ribbon is ever being built.
    private var count = 0
    private var xs: FloatArray
        get() = scratchXs
        set(v) { scratchXs = v }
    private var ys: FloatArray
        get() = scratchYs
        set(v) { scratchYs = v }
    private var zs: FloatArray
        get() = scratchZs
        set(v) { scratchZs = v }
    private var widths: FloatArray
        get() = scratchWidths
        set(v) { scratchWidths = v }
    private var colors: IntArray
        get() = scratchColors
        set(v) { scratchColors = v }

    fun beginRibbon() {
        count = 0
    }

    /** The next point along the ribbon, its full width there, and its color and strength. */
    fun point(x: Float, y: Float, z: Float, width: Float, rgb: Int, alpha: Float) {
        if (count == xs.size) {
            val n = count * 2
            xs = xs.copyOf(n); ys = ys.copyOf(n); zs = zs.copyOf(n)
            widths = widths.copyOf(n); colors = colors.copyOf(n)
        }
        xs[count] = ox + x
        ys[count] = oy + y
        zs[count] = oz + z
        widths[count] = width
        colors[count] = ARGB.color(alphaByte(alpha), rgb)
        count++
    }

    /**
     * Draws the points collected since [beginRibbon] as one strip.
     *
     * At each point the strip spreads sideways along the cross product of its direction and the line
     * to the camera, which is the one sideways direction that faces the viewer. The light falls off
     * across the width only (u is held at the glow's middle), so the strip reads as a beam.
     *
     * @param closed joins the last point back to the first, for rings.
     */
    fun endRibbon(closed: Boolean = false) {
        val n = count
        if (n < 2) {
            count = 0
            return
        }
        val xsLocal = scratchXs
        val ysLocal = scratchYs
        val zsLocal = scratchZs
        val widthsLocal = scratchWidths
        val colorsLocal = scratchColors
        var prevTLx = 0f; var prevTLy = 0f; var prevTLz = 0f
        var prevTRx = 0f; var prevTRy = 0f; var prevTRz = 0f
        var prevColor = 0
        var firstTLx = 0f; var firstTLy = 0f; var firstTLz = 0f
        var firstTRx = 0f; var firstTRy = 0f; var firstTRz = 0f
        var firstColor = 0
        val idPose = identityPose
        val last = if (closed) n else n - 1
        for (k in 0..last) {
            val curTLx: Float; val curTLy: Float; val curTLz: Float
            val curTRx: Float; val curTRy: Float; val curTRz: Float
            val color: Int
            if (k == n) {
                curTLx = firstTLx; curTLy = firstTLy; curTLz = firstTLz
                curTRx = firstTRx; curTRy = firstTRy; curTRz = firstTRz
                color = firstColor
            } else {
                val before = if (k > 0) k - 1 else if (closed) n - 1 else 0
                val after = if (k < n - 1) k + 1 else if (closed) 0 else n - 1
                val tx = xsLocal[after] - xsLocal[before]
                val ty = ysLocal[after] - ysLocal[before]
                val tz = zsLocal[after] - zsLocal[before]
                val vx = xsLocal[k]; val vy = ysLocal[k]; val vz = zsLocal[k]
                var sx = ty * vz - tz * vy
                var sy = tz * vx - tx * vz
                var sz = tx * vy - ty * vx
                val len = sqrt(sx * sx + sy * sy + sz * sz)
                if (len < 1e-7f) {
                    sx = rightX; sy = rightY; sz = rightZ
                } else {
                    val f = 1f / len
                    sx *= f; sy *= f; sz *= f
                }
                val half = widthsLocal[k] * 0.5f
                sx *= half; sy *= half; sz *= half
                val lx = vx - sx; val ly = vy - sy; val lz = vz - sz
                val rx = vx + sx; val ry = vy + sy; val rz = vz + sz
                if (idPose) {
                    curTLx = lx; curTLy = ly; curTLz = lz
                    curTRx = rx; curTRy = ry; curTRz = rz
                } else {
                    curTLx = tx(lx, ly, lz); curTLy = ty(lx, ly, lz); curTLz = tz(lx, ly, lz)
                    curTRx = tx(rx, ry, rz); curTRy = ty(rx, ry, rz); curTRz = tz(rx, ry, rz)
                }
                color = colorsLocal[k]
                if (k == 0 && closed) {
                    firstTLx = curTLx; firstTLy = curTLy; firstTLz = curTLz
                    firstTRx = curTRx; firstTRy = curTRy; firstTRz = curTRz
                    firstColor = color
                }
            }
            if (k > 0) {
                emitQuad(prevTLx, prevTLy, prevTLz, prevTRx, prevTRy, prevTRz,
                    curTRx, curTRy, curTRz, curTLx, curTLy, curTLz, prevColor, color)
            }
            prevTLx = curTLx; prevTLy = curTLy; prevTLz = curTLz
            prevTRx = curTRx; prevTRy = curTRy; prevTRz = curTRz
            prevColor = color
        }
        count = 0
    }

    /** A camera-facing circle of light at height [y]: [segments] points of a closed ribbon. */
    fun ring(y: Float, radius: Float, width: Float, rgb: Int, alpha: Float, segments: Int = 48) {
        if (segments < 2) return
        ensureRibbonCapacity(segments)
        val xsLocal = scratchXs
        val ysLocal = scratchYs
        val zsLocal = scratchZs
        val widthsLocal = scratchWidths
        val colorsLocal = scratchColors
        val wy = oy + y
        val color = ARGB.color(alphaByte(alpha), rgb)
        if (segments <= MAX_CACHED_SEGMENTS) {
            val circle = unitCircle(segments)
            val cosT = circle.cos
            val sinT = circle.sin
            for (i in 0 until segments) {
                xsLocal[i] = ox + cosT[i] * radius
                ysLocal[i] = wy
                zsLocal[i] = oz + sinT[i] * radius
                widthsLocal[i] = width
                colorsLocal[i] = color
            }
        } else {
            for (i in 0 until segments) {
                val a = i.toFloat() / segments * TAU
                xsLocal[i] = ox + cos(a) * radius
                ysLocal[i] = wy
                zsLocal[i] = oz + sin(a) * radius
                widthsLocal[i] = width
                colorsLocal[i] = color
            }
        }
        count = segments
        endRibbon(closed = true)
    }

    private fun ensureRibbonCapacity(needed: Int) {
        if (needed <= scratchXs.size) return
        var cap = scratchXs.size
        while (cap < needed) cap *= 2
        scratchXs = scratchXs.copyOf(cap)
        scratchYs = scratchYs.copyOf(cap)
        scratchZs = scratchZs.copyOf(cap)
        scratchWidths = scratchWidths.copyOf(cap)
        scratchColors = scratchColors.copyOf(cap)
    }

    /**
     * A band lying flat at height [y], like a circle painted on the ground, from angle [start] over
     * [sweep] radians. [fade] dims it towards the end of the sweep, which turns an arc into a comet.
     */
    fun flatArc(
        y: Float, radius: Float, width: Float, rgb: Int, alpha: Float,
        start: Float = 0f, sweep: Float = TAU, segments: Int = 48, fade: Boolean = false,
    ) {
        val inner = radius - width * 0.5f
        val outer = radius + width * 0.5f
        val wy = oy + y
        val constColor = if (fade) 0 else ARGB.color(alphaByte(alpha), rgb)
        val idPose = identityPose
        if (start == 0f && sweep == TAU && segments <= MAX_CACHED_SEGMENTS) {
            val circle = unitCircle(segments)
            val cosT = circle.cos
            val sinT = circle.sin
            val ix0 = ox + cosT[0] * inner; val iz0 = oz + sinT[0] * inner
            val ex0 = ox + cosT[0] * outer; val ez0 = oz + sinT[0] * outer
            var prevInX = if (idPose) ix0 else tx(ix0, wy, iz0)
            var prevInY = if (idPose) wy else ty(ix0, wy, iz0)
            var prevInZ = if (idPose) iz0 else tz(ix0, wy, iz0)
            var prevOutX = if (idPose) ex0 else tx(ex0, wy, ez0)
            var prevOutY = if (idPose) wy else ty(ex0, wy, ez0)
            var prevOutZ = if (idPose) ez0 else tz(ex0, wy, ez0)
            var prevColor = if (fade) ARGB.color(alphaByte(alpha), rgb) else constColor
            for (i in 1..segments) {
                val c = cosT[i]
                val s = sinT[i]
                val ix = ox + c * inner; val iz = oz + s * inner
                val ex = ox + c * outer; val ez = oz + s * outer
                val curInX = if (idPose) ix else tx(ix, wy, iz)
                val curInY = if (idPose) wy else ty(ix, wy, iz)
                val curInZ = if (idPose) iz else tz(ix, wy, iz)
                val curOutX = if (idPose) ex else tx(ex, wy, ez)
                val curOutY = if (idPose) wy else ty(ex, wy, ez)
                val curOutZ = if (idPose) ez else tz(ex, wy, ez)
                val color = if (fade) ARGB.color(alphaByte(alpha * (1f - i.toFloat() / segments)), rgb) else constColor
                emitQuad(prevInX, prevInY, prevInZ, prevOutX, prevOutY, prevOutZ,
                    curOutX, curOutY, curOutZ, curInX, curInY, curInZ, prevColor, color)
                prevInX = curInX; prevInY = curInY; prevInZ = curInZ
                prevOutX = curOutX; prevOutY = curOutY; prevOutZ = curOutZ
                prevColor = color
            }
            return
        }
        var prevInX = 0f; var prevInY = 0f; var prevInZ = 0f
        var prevOutX = 0f; var prevOutY = 0f; var prevOutZ = 0f
        var prevColor = 0
        for (i in 0..segments) {
            val f = i.toFloat() / segments
            val a = start + sweep * f
            val c = cos(a)
            val s = sin(a)
            val ix = ox + c * inner; val iz = oz + s * inner
            val ex = ox + c * outer; val ez = oz + s * outer
            val curInX = if (idPose) ix else tx(ix, wy, iz)
            val curInY = if (idPose) wy else ty(ix, wy, iz)
            val curInZ = if (idPose) iz else tz(ix, wy, iz)
            val curOutX = if (idPose) ex else tx(ex, wy, ez)
            val curOutY = if (idPose) wy else ty(ex, wy, ez)
            val curOutZ = if (idPose) ez else tz(ex, wy, ez)
            val color = if (fade) ARGB.color(alphaByte(alpha * (1f - f)), rgb) else constColor
            if (i > 0) {
                emitQuad(prevInX, prevInY, prevInZ, prevOutX, prevOutY, prevOutZ,
                    curOutX, curOutY, curOutZ, curInX, curInY, curInZ, prevColor, color)
            }
            prevInX = curInX; prevInY = curInY; prevInZ = curInZ
            prevOutX = curOutX; prevOutY = curOutY; prevOutZ = curOutZ
            prevColor = color
        }
    }

    /** A straight band lying flat at height [y], from (x0, z0) to (x1, z1). */
    fun flatLine(y: Float, x0: Float, z0: Float, x1: Float, z1: Float, width: Float, rgb: Int, alpha: Float) {
        val dx = x1 - x0
        val dz = z1 - z0
        val len = sqrt(dx * dx + dz * dz)
        if (len < 1e-6f) return
        val nx = -dz / len * width * 0.5f
        val nz = dx / len * width * 0.5f
        val color = ARGB.color(alphaByte(alpha), rgb)
        vertex(ox + x0 - nx, oy + y, oz + z0 - nz, 0.5f, 0f, color)
        vertex(ox + x0 + nx, oy + y, oz + z0 + nz, 0.5f, 1f, color)
        vertex(ox + x1 + nx, oy + y, oz + z1 + nz, 0.5f, 1f, color)
        vertex(ox + x1 - nx, oy + y, oz + z1 - nz, 0.5f, 0f, color)
    }

    private fun alphaByte(alpha: Float): Int = (alpha * strength * 255f).toInt().coerceIn(0, 255)

    // Mirrors JOML Matrix4f.transformPosition bit-for-bit across translation-only and generic poses.
    private fun tx(x: Float, y: Float, z: Float): Float =
        if (translationPose) x + m30 else fma(m00, x, fma(m10, y, fma(m20, z, m30)))

    private fun ty(x: Float, y: Float, z: Float): Float =
        if (translationPose) y + m31 else fma(m01, x, fma(m11, y, fma(m21, z, m31)))

    private fun tz(x: Float, y: Float, z: Float): Float =
        if (translationPose) z + m32 else fma(m02, x, fma(m12, y, fma(m22, z, m32)))

    private fun emitQuad(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        c0: Int, c1: Int,
    ) {
        buffer.addVertex(x0, y0, z0).setUv(0.5f, 0f).setColor(c0)
        buffer.addVertex(x1, y1, z1).setUv(0.5f, 1f).setColor(c0)
        buffer.addVertex(x2, y2, z2).setUv(0.5f, 1f).setColor(c1)
        buffer.addVertex(x3, y3, z3).setUv(0.5f, 0f).setColor(c1)
    }

    private fun vertex(x: Float, y: Float, z: Float, u: Float, v: Float, color: Int) {
        if (identityPose) {
            buffer.addVertex(x, y, z).setUv(u, v).setColor(color)
        } else {
            buffer.addVertex(tx(x, y, z), ty(x, y, z), tz(x, y, z)).setUv(u, v).setColor(color)
        }
    }

    companion object {
        const val TAU = (Math.PI * 2).toFloat()
        private const val MAX_CACHED_SEGMENTS = 128

        private class UnitCircle(val cos: FloatArray, val sin: FloatArray)

        // Unsynchronized on purpose: an entry only ever holds the same values, so two threads
        // building it at once just do the work twice, and the final fields of UnitCircle make
        // a published entry safe to read.
        private val circleCache = arrayOfNulls<UnitCircle>(MAX_CACHED_SEGMENTS + 1)

        private fun unitCircle(segments: Int): UnitCircle {
            circleCache[segments]?.let { return it }
            val c = FloatArray(segments + 1)
            val s = FloatArray(segments + 1)
            for (i in 0..segments) {
                val a = i.toFloat() / segments * TAU
                c[i] = cos(a)
                s[i] = sin(a)
            }
            val built = UnitCircle(c, s)
            circleCache[segments] = built
            return built
        }

        // Render thread only; see the ribbon accessors above.
        private var scratchXs = FloatArray(64)
        private var scratchYs = FloatArray(64)
        private var scratchZs = FloatArray(64)
        private var scratchWidths = FloatArray(64)
        private var scratchColors = IntArray(64)
    }
}
