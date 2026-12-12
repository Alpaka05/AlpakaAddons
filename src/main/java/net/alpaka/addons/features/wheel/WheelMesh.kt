package net.alpaka.addons.features.wheel

import com.mojang.renderpearl.api.pipeline.RenderPipeline
import com.mojang.blaze3d.vertex.VertexConsumer
import net.alpaka.addons.client.gui.AlpakaGuiPipelines
import net.alpaka.addons.features.chat.ChatBlurFeature
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.client.gui.render.TextureSetup
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.client.renderer.state.gui.GuiElementRenderState
import org.joml.Matrix3x2f
import org.joml.Matrix3x2fc
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Smooth, color-only 2D geometry for the GUI renderer: discs, ring segments and small convex
 * shapes such as the wheel's needle.
 *
 * The GUI only hands out axis-aligned rectangles, so an earlier wheel drew its circle as a stack of
 * one-pixel scanlines and looked like a staircase. This builds real quads instead and submits them
 * as one [GuiElementRenderState] on the plain color pipeline - the same pipeline `fill` uses, so
 * they batch with everything else and cost nothing worth measuring.
 *
 * Every edge gets a feather strip about one real pixel wide whose alpha runs out to zero. That is
 * the whole anti-aliasing story: the GPU interpolates the alpha across the strip and the edge reads
 * as smooth at any GUI scale. [feather] is that width in GUI units, i.e. roughly `1 / guiScale`.
 *
 * Angles are radians in screen space: 0 points right and positive turns clockwise, because y grows
 * downwards. Vertices are transformed by whatever pose is current when [submit] is called, so an
 * open animation that scales the pose scales this geometry too.
 */
class WheelMesh @JvmOverloads constructor(private val feather: Float, private val blur: Boolean = false, private val blurTint: Float = 0.55f) {
    // Sized for the small shapes that make up most meshes (a chevron is 8 vertices, a glint 8);
    // vertex() doubles both for a ring or a wheel. Most meshes are built fresh every frame, and a
    // large starting buffer was kilobytes of zeroed garbage per chevron. submit() copies out only
    // what was used, so the capacity never shows.
    private var xy = FloatArray(128)
    private var colors = IntArray(64)
    private var count = 0

    private fun ensureVertexCapacity(needed: Int) {
        if (needed <= colors.size) return
        var cap = colors.size
        while (cap < needed) cap *= 2
        xy = xy.copyOf(cap * 2)
        colors = colors.copyOf(cap)
    }

    private fun vertex(x: Float, y: Float, color: Int) {
        if (count == colors.size) {
            xy = xy.copyOf(xy.size * 2)
            colors = colors.copyOf(colors.size * 2)
        }
        xy[2 * count] = x
        xy[2 * count + 1] = y
        colors[count] = color
        count++
    }

    /**
     * One quad, always emitted in the winding vanilla uses for its own rectangles (top-left,
     * bottom-left, bottom-right, top-right), so nothing depends on whether the pipeline culls.
     */
    fun quad(
        x0: Float, y0: Float, c0: Int,
        x1: Float, y1: Float, c1: Int,
        x2: Float, y2: Float, c2: Int,
        x3: Float, y3: Float, c3: Int
    ) {
        val signedArea = (x0 * y1 - x1 * y0) + (x1 * y2 - x2 * y1) + (x2 * y3 - x3 * y2) + (x3 * y0 - x0 * y3)
        if (signedArea <= 0f) {
            vertex(x0, y0, c0); vertex(x1, y1, c1); vertex(x2, y2, c2); vertex(x3, y3, c3)
        } else {
            vertex(x0, y0, c0); vertex(x3, y3, c3); vertex(x2, y2, c2); vertex(x1, y1, c1)
        }
    }

    /** A filled disc. */
    fun disc(cx: Float, cy: Float, radius: Float, color: Int) {
        ringSector(cx, cy, 0f, radius, 0f, TAU, 0f, TAU, color, color, fullCircle = true)
    }

    /** A disc whose color runs from [centerColor] in the middle to [edgeColor] at the rim. */
    fun radialGradient(cx: Float, cy: Float, radius: Float, centerColor: Int, edgeColor: Int) {
        ringSector(cx, cy, 0f, radius, 0f, TAU, 0f, TAU, centerColor, edgeColor, fullCircle = true)
    }

    /** A complete ring between two radii. */
    fun ring(cx: Float, cy: Float, innerRadius: Float, outerRadius: Float, color: Int) {
        ringSector(cx, cy, innerRadius, outerRadius, 0f, TAU, 0f, TAU, color, color, fullCircle = true)
    }

    private fun angleAt(rIn: Float, rOut: Float, aIn0: Float, aIn1: Float, aOut0: Float, aOut1: Float, r: Float, t: Float): Float {
        val inner = aIn0 + (aIn1 - aIn0) * t
        val outer = aOut0 + (aOut1 - aOut0) * t
        val k = ((r - rIn) / (rOut - rIn)).coerceIn(0f, 1f)
        return inner + (outer - inner) * k
    }

    private fun colorAt(rIn: Float, rOut: Float, colorIn: Int, colorOut: Int, r: Float, alphaScale: Float): Int {
        val k = ((r - rIn) / (rOut - rIn)).coerceIn(0f, 1f)
        return scaleAlpha(lerpColor(colorIn, colorOut, k), alphaScale)
    }

    private fun uniformBand(
        cx: Float, cy: Float, r0: Float, c0: Int, r1: Float, c1: Int,
        cosA: FloatArray, sinA: FloatArray, steps: Int
    ) {
        if (r1 <= r0) return
        ensureVertexCapacity(count + steps * 4)
        // Each step's far edge is the next step's near edge - the same t, so the same angles and
        // points - and the colors depend only on the band's two radii. Carrying the edge over and
        // taking the colors once halves the sines and cosines, which are most of what a mesh
        // costs to build.
        var x0 = cx + r0 * cosA[0]; var y0 = cy + r0 * sinA[0]
        var x1 = cx + r1 * cosA[0]; var y1 = cy + r1 * sinA[0]
        for (i in 1..steps) {
            val ca = cosA[i]; val sa = sinA[i]
            val nextX0 = cx + r0 * ca; val nextY0 = cy + r0 * sa
            val nextX1 = cx + r1 * ca; val nextY1 = cy + r1 * sa
            quad(x0, y0, c0, nextX0, nextY0, c0, nextX1, nextY1, c1, x1, y1, c1)
            x0 = nextX0; y0 = nextY0; x1 = nextX1; y1 = nextY1
        }
    }

    private fun taperedBand(
        cx: Float, cy: Float,
        rIn: Float, rOut: Float,
        aIn0: Float, aIn1: Float, aOut0: Float, aOut1: Float,
        r0: Float, c0: Int, r1: Float, c1: Int, steps: Int
    ) {
        if (r1 <= r0) return
        ensureVertexCapacity(count + steps * 4)
        val start0 = angleAt(rIn, rOut, aIn0, aIn1, aOut0, aOut1, r0, 0f)
        val start1 = angleAt(rIn, rOut, aIn0, aIn1, aOut0, aOut1, r1, 0f)
        var x0 = cx + r0 * cos(start0); var y0 = cy + r0 * sin(start0)
        var x1 = cx + r1 * cos(start1); var y1 = cy + r1 * sin(start1)
        for (i in 0 until steps) {
            val t = (i + 1).toFloat() / steps
            val a0 = angleAt(rIn, rOut, aIn0, aIn1, aOut0, aOut1, r0, t)
            val a1 = angleAt(rIn, rOut, aIn0, aIn1, aOut0, aOut1, r1, t)
            val nextX0 = cx + r0 * cos(a0); val nextY0 = cy + r0 * sin(a0)
            val nextX1 = cx + r1 * cos(a1); val nextY1 = cy + r1 * sin(a1)
            quad(x0, y0, c0, nextX0, nextY0, c0, nextX1, nextY1, c1, x1, y1, c1)
            x0 = nextX0; y0 = nextY0; x1 = nextX1; y1 = nextY1
        }
    }

    private fun radialEdgeBand(
        cx: Float, cy: Float,
        rIn: Float, rOut: Float,
        aIn0: Float, aIn1: Float, aOut0: Float, aOut1: Float,
        colorIn: Int, colorOut: Int,
        t: Float, direction: Float,
        r0: Float, alpha0: Float, r1: Float, alpha1: Float
    ) {
        if (r1 <= r0) return
        val a0 = angleAt(rIn, rOut, aIn0, aIn1, aOut0, aOut1, r0, t)
        val a1 = angleAt(rIn, rOut, aIn0, aIn1, aOut0, aOut1, r1, t)
        val off0 = if (r0 > 0.01f) direction * feather / r0 else 0f
        val off1 = direction * feather / r1
        val c0 = colorAt(rIn, rOut, colorIn, colorOut, r0, alpha0)
        val c1 = colorAt(rIn, rOut, colorIn, colorOut, r1, alpha1)
        quad(
            cx + r0 * cos(a0), cy + r0 * sin(a0), c0,
            cx + r1 * cos(a1), cy + r1 * sin(a1), c1,
            cx + r1 * cos(a1 + off1), cy + r1 * sin(a1 + off1), scaleAlpha(c1, 0f),
            cx + r0 * cos(a0 + off0), cy + r0 * sin(a0 + off0), scaleAlpha(c0, 0f)
        )
    }

    /**
     * A ring segment. The inner and outer arcs may cover different angle ranges: a segment that
     * wants a constant pixel gap to its neighbour needs a wider angular gap at the inner radius than
     * at the outer one, and passing both ranges keeps that arithmetic with the caller.
     *
     * The color is interpolated radially from [colorIn] to [colorOut]. With [fullCircle] the two
     * radial edges are not feathered, since they coincide.
     */
    fun ringSector(
        cx: Float, cy: Float,
        rIn: Float, rOut: Float,
        aIn0: Float, aIn1: Float,
        aOut0: Float, aOut1: Float,
        colorIn: Int, colorOut: Int,
        fullCircle: Boolean = false
    ) {
        if (rOut <= rIn || rOut <= 0f) return
        val half = feather / 2f
        val hasInnerEdge = rIn > half

        // Radial bands: the feathered inner edge, the solid body, the feathered outer edge. A ring
        // thinner than the two feathers collapses to a hairline that peaks in the middle.
        var bodyStart = if (hasInnerEdge) rIn + half else 0f
        var bodyEnd = rOut - half
        if (bodyEnd <= bodyStart) {
            val mid = (max(rIn, 0f) + rOut) / 2f
            bodyStart = mid
            bodyEnd = mid
        }
        val innermost = if (hasInnerEdge) rIn - half else 0f
        val outermost = rOut + half

        // A step every 3 GUI units of arc, but no longer than about 1.5 real pixels either: at 3 GUI
        // units a small circle, such as the magnifier's glass, came out as a heptagon. The feather
        // is one real pixel, so it measures the arc in real pixels; the floor keeps a chart's tiny
        // dots, hundreds of them a frame, at a handful of steps.
        val span = abs(aOut1 - aOut0)
        val perTurn = if (feather > 0f) ceil(TAU * rOut / (feather * 1.5f)).toInt().coerceIn(MIN_STEPS, MAX_FINE_STEPS) else 1
        val steps = max(max(1, ceil(span * rOut / 3f).toInt()), ceil(perTurn * span / TAU).toInt())

        val cInner0 = if (hasInnerEdge) colorAt(rIn, rOut, colorIn, colorOut, innermost, 0f) else 0
        val cBodyStart = colorAt(rIn, rOut, colorIn, colorOut, bodyStart, 1f)
        val cBodyEnd = colorAt(rIn, rOut, colorIn, colorOut, bodyEnd, 1f)
        val cOuter1 = colorAt(rIn, rOut, colorIn, colorOut, outermost, 0f)

        if (aIn0.toRawBits() == aOut0.toRawBits() && aIn1.toRawBits() == aOut1.toRawBits()) {
            val cosA: FloatArray
            val sinA: FloatArray
            if (aOut0.toRawBits() == 0 && aOut1 == TAU && steps <= MAX_CACHED_CIRCLE_STEPS) {
                val cached = unitCircle(steps)
                cosA = cached.cos
                sinA = cached.sin
            } else {
                val scratch = trigScratch.get()
                scratch.ensure(steps + 1)
                cosA = scratch.cos
                sinA = scratch.sin
                for (i in 0..steps) {
                    val a = angleAt(rIn, rOut, aIn0, aIn1, aOut0, aOut1, rIn, i.toFloat() / steps)
                    cosA[i] = cos(a)
                    sinA[i] = sin(a)
                }
            }
            if (hasInnerEdge) uniformBand(cx, cy, innermost, cInner0, bodyStart, cBodyStart, cosA, sinA, steps)
            uniformBand(cx, cy, bodyStart, cBodyStart, bodyEnd, cBodyEnd, cosA, sinA, steps)
            uniformBand(cx, cy, bodyEnd, cBodyEnd, outermost, cOuter1, cosA, sinA, steps)
        } else {
            if (hasInnerEdge) taperedBand(cx, cy, rIn, rOut, aIn0, aIn1, aOut0, aOut1, innermost, cInner0, bodyStart, cBodyStart, steps)
            taperedBand(cx, cy, rIn, rOut, aIn0, aIn1, aOut0, aOut1, bodyStart, cBodyStart, bodyEnd, cBodyEnd, steps)
            taperedBand(cx, cy, rIn, rOut, aIn0, aIn1, aOut0, aOut1, bodyEnd, cBodyEnd, outermost, cOuter1, steps)
        }

        if (fullCircle) return

        // The two radial edges: a strip just outside each edge fading out, one quad per radial band
        // so it follows the body's color gradient and its feathered ends.
        if (hasInnerEdge) radialEdgeBand(cx, cy, rIn, rOut, aIn0, aIn1, aOut0, aOut1, colorIn, colorOut, 0f, -1f, innermost, 0f, bodyStart, 1f)
        radialEdgeBand(cx, cy, rIn, rOut, aIn0, aIn1, aOut0, aOut1, colorIn, colorOut, 0f, -1f, bodyStart, 1f, bodyEnd, 1f)
        radialEdgeBand(cx, cy, rIn, rOut, aIn0, aIn1, aOut0, aOut1, colorIn, colorOut, 0f, -1f, bodyEnd, 1f, outermost, 0f)

        if (hasInnerEdge) radialEdgeBand(cx, cy, rIn, rOut, aIn0, aIn1, aOut0, aOut1, colorIn, colorOut, 1f, 1f, innermost, 0f, bodyStart, 1f)
        radialEdgeBand(cx, cy, rIn, rOut, aIn0, aIn1, aOut0, aOut1, colorIn, colorOut, 1f, 1f, bodyStart, 1f, bodyEnd, 1f)
        radialEdgeBand(cx, cy, rIn, rOut, aIn0, aIn1, aOut0, aOut1, colorIn, colorOut, 1f, 1f, bodyEnd, 1f, outermost, 0f)
    }

    /**
     * Allocation-free 4-vertex form of [convexPolygon]: emits the exact same triangulated fill and
     * feathered edge strips without allocating a temporary coordinate array per line segment.
     */
    fun convexQuad(
        x0: Float, y0: Float,
        x1: Float, y1: Float,
        x2: Float, y2: Float,
        x3: Float, y3: Float,
        color: Int
    ) {
        ensureVertexCapacity(count + 24)
        val centroidX = (x0 + x1 + x2 + x3) / 4f
        val centroidY = (y0 + y1 + y2 + y3) / 4f
        quad(x0, y0, color, x1, y1, color, x2, y2, color, x2, y2, color)
        quad(x0, y0, color, x2, y2, color, x3, y3, color, x3, y3, color)
        val transparent = scaleAlpha(color, 0f)
        featherEdge(x0, y0, x1, y1, centroidX, centroidY, color, transparent)
        featherEdge(x1, y1, x2, y2, centroidX, centroidY, color, transparent)
        featherEdge(x2, y2, x3, y3, centroidX, centroidY, color, transparent)
        featherEdge(x3, y3, x0, y0, centroidX, centroidY, color, transparent)
    }

    private fun featherEdge(
        x0: Float, y0: Float, x1: Float, y1: Float,
        centroidX: Float, centroidY: Float, color: Int, transparent: Int
    ) {
        val ex = x1 - x0
        val ey = y1 - y0
        val len = sqrt(ex * ex + ey * ey)
        if (len < 0.0001f) return
        var nx = ey / len
        var ny = -ex / len
        if (nx * (centroidX - x0) + ny * (centroidY - y0) > 0f) {
            nx = -nx
            ny = -ny
        }
        quad(
            x0, y0, color,
            x1, y1, color,
            x1 + nx * feather, y1 + ny * feather, transparent,
            x0 + nx * feather, y0 + ny * feather, transparent
        )
    }

    /**
     * A filled convex polygon given as x/y pairs, feathered along every edge. Used for the needle;
     * the shape is small, so a fan from the first vertex is all the triangulation it needs.
     */
    fun convexPolygon(points: FloatArray, color: Int) {
        val n = points.size / 2
        if (n < 3) return

        var centroidX = 0f
        var centroidY = 0f
        for (i in 0 until n) {
            centroidX += points[2 * i]
            centroidY += points[2 * i + 1]
        }
        centroidX /= n
        centroidY /= n

        for (i in 1 until n - 1) {
            quad(
                points[0], points[1], color,
                points[2 * i], points[2 * i + 1], color,
                points[2 * i + 2], points[2 * i + 3], color,
                points[2 * i + 2], points[2 * i + 3], color
            )
        }

        val transparent = scaleAlpha(color, 0f)
        for (i in 0 until n) {
            val j = (i + 1) % n
            val x0 = points[2 * i]; val y0 = points[2 * i + 1]
            val x1 = points[2 * j]; val y1 = points[2 * j + 1]
            val ex = x1 - x0
            val ey = y1 - y0
            val len = sqrt(ex * ex + ey * ey)
            if (len < 0.0001f) continue
            var nx = ey / len
            var ny = -ex / len
            // Make sure the normal points away from the shape.
            if (nx * (centroidX - x0) + ny * (centroidY - y0) > 0f) {
                nx = -nx
                ny = -ny
            }
            quad(
                x0, y0, color,
                x1, y1, color,
                x1 + nx * feather, y1 + ny * feather, transparent,
                x0 + nx * feather, y0 + ny * feather, transparent
            )
        }
    }

    /**
     * Drops anything collected but not submitted. A mesh kept from frame to frame calls this before
     * it is filled, so a frame cut short by an exception halfway through filling cannot leak its
     * shapes into the next.
     */
    fun reset() {
        count = 0
    }

    /**
     * Hands everything collected so far to the GUI renderer as one element and starts afresh.
     *
     * Overlapping elements are placed on successive layers by the renderer, so a mesh submitted
     * later is drawn on top of one submitted earlier - the hub can be submitted after the ring and
     * the needle after the hub without any depth bookkeeping here.
     */
    fun submit(graphics: GuiGraphicsExtractor) {
        if (count == 0) return

        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until count) {
            val x = xy[2 * i]
            val y = xy[2 * i + 1]
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }

        val pose = Matrix3x2f(graphics.pose())
        val local = ScreenRectangle(
            floor(minX).toInt(), floor(minY).toInt(),
            ceil(maxX - minX).toInt() + 1, ceil(maxY - minY).toInt() + 1
        )
        var bounds: ScreenRectangle? = local.transformMaxBounds(pose)
        val scissor: ScreenRectangle? = graphics.scissorStack.peek()
        if (scissor != null && bounds != null) {
            bounds = bounds.intersection(scissor)
        }
        if (bounds == null) {
            count = 0
            return
        }

        if (blur) ChatBlurFeature.request(bounds)
        graphics.guiRenderState.addGuiElement(
            Element(pose, xy.copyOf(2 * count), colors.copyOf(count), count, scissor, bounds, blur, blurTint)
        )
        count = 0
    }

    /**
     * The submitted geometry. In blur mode the same quads go through the blurred-glass pipeline
     * the chat background uses: the frame behind them is shown blurred and tinted with the vertex
     * color, and the vertex alpha - which carries the feathered edges - becomes the coverage. If
     * no blurred copy of the frame could be made this frame, the quads fall back to plain color.
     */
    private class Element(
        private val pose: Matrix3x2fc,
        private val xy: FloatArray,
        private val colors: IntArray,
        private val count: Int,
        private val scissor: ScreenRectangle?,
        private val bounds: ScreenRectangle,
        private val blur: Boolean,
        private val blurTint: Float
    ) : GuiElementRenderState {
        private fun blurActive() = blur && ChatBlurFeature.samples(bounds)

        override fun buildVertices(consumer: VertexConsumer) {
            if (blurActive()) {
                val tint = (blurTint.coerceIn(0f, 1f) * 255f).toInt()
                for (i in 0 until count) {
                    consumer.addVertexWith2DPose(pose, xy[2 * i], xy[2 * i + 1])
                        .setColor(colors[i])
                        .setUv(0f, 0f)
                        .setUv1(0, 0)
                        .setUv2(0, tint)
                        .setNormal(0f, 0f, 1f)
                }
            } else {
                for (i in 0 until count) {
                    consumer.addVertexWith2DPose(pose, xy[2 * i], xy[2 * i + 1]).setColor(colors[i])
                }
            }
        }

        override fun pipeline(): RenderPipeline = if (blurActive()) AlpakaGuiPipelines.blurRect() else RenderPipelines.GUI
        override fun textureSetup(): TextureSetup = if (blurActive()) ChatBlurFeature.textureSetup() else TextureSetup.noTexture()
        override fun scissorArea(): ScreenRectangle? = scissor
        override fun bounds(): ScreenRectangle = bounds
    }

    companion object {
        const val TAU: Float = (Math.PI * 2.0).toFloat()
        /** The fewest and the most steps a full turn gets from the real-pixel rule above. */
        private const val MIN_STEPS = 8
        private const val MAX_FINE_STEPS = 64
        private const val MAX_CACHED_CIRCLE_STEPS = 256

        private class UnitCircle(val cos: FloatArray, val sin: FloatArray)

        private class TrigScratch {
            var cos = FloatArray(128)
            var sin = FloatArray(128)
            fun ensure(needed: Int) {
                if (cos.size < needed) {
                    cos = FloatArray(needed)
                    sin = FloatArray(needed)
                }
            }
        }

        private val trigScratch = ThreadLocal.withInitial(::TrigScratch)
        // Unsynchronized on purpose: an entry only ever holds the same values, so two threads
        // building it at once just do the work twice, and the final fields of UnitCircle make
        // a published entry safe to read.
        private val circleCache = arrayOfNulls<UnitCircle>(MAX_CACHED_CIRCLE_STEPS + 1)

        private fun unitCircle(steps: Int): UnitCircle {
            circleCache[steps]?.let { return it }
            val c = FloatArray(steps + 1)
            val s = FloatArray(steps + 1)
            for (i in 0..steps) {
                val a = TAU * (i.toFloat() / steps)
                c[i] = cos(a)
                s[i] = sin(a)
            }
            val built = UnitCircle(c, s)
            circleCache[steps] = built
            return built
        }

        /** Linear blend of two ARGB colors, alpha included. */
        @JvmStatic
        fun lerpColor(from: Int, to: Int, t: Float): Int {
            val k = t.coerceIn(0f, 1f)
            val a = ((from ushr 24) + (((to ushr 24) - (from ushr 24)) * k)).toInt()
            val r = (((from shr 16) and 0xFF) + ((((to shr 16) and 0xFF) - ((from shr 16) and 0xFF)) * k)).toInt()
            val g = (((from shr 8) and 0xFF) + ((((to shr 8) and 0xFF) - ((from shr 8) and 0xFF)) * k)).toInt()
            val b = ((from and 0xFF) + (((to and 0xFF) - (from and 0xFF)) * k)).toInt()
            return (a shl 24) or (r shl 16) or (g shl 8) or b
        }

        /** The color with its alpha multiplied by [factor]. */
        @JvmStatic
        fun scaleAlpha(color: Int, factor: Float): Int {
            val a = ((color ushr 24) * factor.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
            return (a shl 24) or (color and 0x00FFFFFF)
        }
    }
}
