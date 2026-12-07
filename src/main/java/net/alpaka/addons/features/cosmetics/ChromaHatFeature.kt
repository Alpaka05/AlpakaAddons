package net.alpaka.addons.features.cosmetics

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.alpaka.addons.config.AlpakaConfig
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.entity.state.AvatarRenderState
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.resources.Identifier
import net.minecraft.util.ARGB
import net.minecraft.util.Mth
import org.joml.Vector3f
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A translucent sensei hat - a jingasa, the wide, shallow straw hat - on the local
 * player's head.
 *
 * Client-side cosmetic only. The geometry is built here and handed to the renderer every frame; no
 * item, no packet, no server involvement, and nobody else can see it. It rides on the player's head
 * bone through [ChromaHatLayer], so it turns with the head and follows every pose the model takes.
 *
 * ### Shape
 *
 * The hat is a solid of revolution: a 2D profile - knob, crown, brim lip, underside - is swept
 * around the head's axis in [SEGMENTS] steps and stitched into quads. The crown is a shallow cone that
 * flares towards the brim (radius grows as a power of the height), which is what separates a proper
 * kasa from a flat disc: a defined point on top, a gentle swoop, and a brim that turns out at the
 * edge. The brim has actual thickness, closed by a rounded lip, so it reads as an object from every
 * angle, and the profile continues under the brim so the hat is not hollow from below. A small
 * two-part knob sits on the apex.
 *
 * Every wedge is shaded a little differently in three alternating steps, which reads as the woven
 * straw strips of the real thing. The texture only supplies alpha and a faint weave; every color
 * comes from the vertices.
 *
 * Two looks: plain (the configured color, lit by world light like the rest of the model) and
 * chroma (the hue runs once around the hat and rotates with time, drawn emissive so it glows in a
 * dark cave exactly as it does at noon).
 */
object ChromaHatFeature {

    /** Shipped in the mod's own assets; a plain white weave that the vertex colors tint. */
    @JvmField
    val TEXTURE: Identifier = Identifier.fromNamespaceAndPath("alpaka", "textures/cosmetics/chroma_hat.png")

    /**
     * The same weave with every pixel fully opaque, for the hat at 100% opacity. In the world the
     * solid type ignores alpha, but it still writes it: the Player Model HUD draws into a texture of
     * its own that is then blended onto the screen with that alpha, so with the weave's alpha (about
     * 200 of 255) the "opaque" hat came out see-through there.
     */
    @JvmField
    val OPAQUE_TEXTURE: Identifier = Identifier.fromNamespaceAndPath("alpaka", "textures/cosmetics/chroma_hat_opaque.png")

    /** Packed lightmap coordinate for full brightness. Emissive geometry has to hand over something. */
    private const val FULL_BRIGHT = 0xF000F0

    /** Wedges around the hat. 48 keeps the brim round up close without a visible polygon count. */
    private const val SEGMENTS = 48

    /**
     * Cosine and sine of each wedge's edge angles (RING, index 0..SEGMENTS) and of its middle angle
     * (MID), which the lathe would otherwise recompute for every quad of every run on every frame. They
     * depend on nothing but the wedge index, and each is built with exactly the expression the lathe
     * used, so the geometry comes out bit for bit the same.
     */
    private val RING_COS = DoubleArray(SEGMENTS + 1) { cos(it.toDouble() / SEGMENTS * Math.PI * 2) }
    private val RING_SIN = DoubleArray(SEGMENTS + 1) { sin(it.toDouble() / SEGMENTS * Math.PI * 2) }
    private val MID_COS = DoubleArray(SEGMENTS) { cos((it.toDouble() / SEGMENTS * Math.PI * 2 + (it + 1).toDouble() / SEGMENTS * Math.PI * 2) / 2) }
    private val MID_SIN = DoubleArray(SEGMENTS) { sin((it.toDouble() / SEGMENTS * Math.PI * 2 + (it + 1).toDouble() / SEGMENTS * Math.PI * 2) / 2) }

    /**
     * The head the hat rests on, in head-part space, where +y points *down* the body.
     *
     * Measured on the skin's outer "hat" layer rather than the bare head cube, since that is what
     * every skin actually shows: the cube inflated by half a pixel, so it spans 4.5/16 of a block
     * either side and reaches up to -8.5/16. A helmet's own cube is inflated by a full pixel on top
     * of that, hence the larger figures when one is worn.
     */
    private const val HEAD_TOP = -8.5f / 16f
    private const val HEAD_HALF_WIDTH = 4.5f / 16f
    private const val HELMET_TOP = -9f / 16f
    private const val HELMET_HALF_WIDTH = 5f / 16f

    /** Brim radius and crown height at size 1, in blocks. Wide and shallow is what reads as a jingasa. */
    private const val BRIM_RADIUS = 0.72f
    private const val CROWN_HEIGHT = 0.30f

    /**
     * How the crown flares: radius = BRIM_RADIUS * t^FLARE for height fraction t from the apex. Above 1
     * the cone is steep at the point and eases out towards the brim - the classic kasa swoop.
     */
    private const val FLARE = 1.12f

    /** Rings along the crown; more rings, smoother swoop. */
    private const val CROWN_RINGS = 7

    /** Thickness of the brim and the radius of its rounded lip. */
    private const val BRIM_THICKNESS = 0.045f

    /**
     * Inner radius where the translucent hat's underside stops; anything nearer the axis is usually
     * inside the head. The opaque hat closes it all the way up to the apex instead (see [emit]).
     */
    private const val UNDERSIDE_INNER_RADIUS = 0.30f

    /** The knob on the apex: a short neck and a bulb. */
    private const val KNOB_NECK_RADIUS = 0.028f
    private const val KNOB_BULB_RADIUS = 0.045f
    private const val KNOB_HEIGHT = 0.08f

    /**
     * The translucent hat's underside is drawn a little fainter than the top so the two do not stack
     * into a solid.
     */
    private const val UNDERSIDE_ALPHA = 0.7f

    /** Shade multipliers for the knob, the brim lip and the underside, relative to the hat color. */
    private const val KNOB_SHADE = 0.45f
    private const val LIP_SHADE = 0.62f
    private const val UNDERSIDE_SHADE = 0.9f

    /** The three brightness steps of the woven strips, cycling around the hat. */
    private val STRIP_SHADES = floatArrayOf(1.0f, 0.86f, 0.93f)

    /** The rainbow's saturation for the hat being drawn, from its Chroma; set by [emit]. */
    private var rainbowSaturation = 0.9f

    /** Whether the hat belongs on this render state: the feature is on and it is the local player. */
    @JvmStatic
    fun shouldRender(state: AvatarRenderState): Boolean {
        if (!AlpakaConfig.instance.chromaHatEnabled) return false
        if (state.isSpectator || state.isInvisible) return false
        val player = Minecraft.getInstance().player ?: return false
        return state.id == player.id
    }

    /** One point of the revolved profile: radius from the axis and height (head space, +y down). */
    private class ProfilePoint(val r: Float, val y: Float, val shade: Float, val alpha: Float)

    /**
     * Emits the hat's quads. The pose is the head part's own space (see [ChromaHatLayer]).
     *
     * @param wearingHelmet lifts the hat so it does not intersect a helmet's overlay cube.
     * @param rainbow chroma colors sweeping around the hat, self-lit; false is the plain hat in the
     *   configured color, lit by [light] like the rest of the model.
     * @param opaque the hat at 100% opacity, drawn with the solid type and [OPAQUE_TEXTURE].
     */
    fun emit(pose: PoseStack.Pose, consumer: VertexConsumer, wearingHelmet: Boolean, rainbow: Boolean, opaque: Boolean, light: Int) {
        val cfg = AlpakaConfig.instance
        val alpha = if (opaque) 1f else (cfg.chromaHatOpacity / 100f).coerceIn(0.05f, 1f)
        val size = cfg.chromaHatSize
        val chroma = cfg.chromaHatChroma
        // Kept within an hour, so the shift stays small; the hue only needs its fraction.
        val hueShift = chroma.shift(System.currentTimeMillis() % 3_600_000L)
        rainbowSaturation = chroma.saturation01()

        val plainRgb = cfg.chromaHatColor and 0xFFFFFF
        val vertexLight = if (rainbow) FULL_BRIGHT else light

        val height = CROWN_HEIGHT * size
        val radius = BRIM_RADIUS * size

        // Seated rather than hovering: the crown is lowered until its surface just touches the head's
        // top corners - the points of the head box farthest from its axis - so it rests on the head
        // the way a real kasa does, while every part of it stays outside the skin. With the flared
        // profile the height at a given radius follows the inverse of the flare curve.
        val headTop = if (wearingHelmet) HELMET_TOP else HEAD_TOP
        val halfWidth = if (wearingHelmet) HELMET_HALF_WIDTH else HEAD_HALF_WIDTH
        val cornerRadius = halfWidth * sqrt(2f)
        val tAtCorner = (cornerRadius / radius).coerceIn(0f, 1f).pow(1f / FLARE)
        val apexY = headTop - height * tAtCorner - cfg.chromaHatHeightOffset

        // The profile only changes with the settings and a helmet, so it is kept, one for the
        // translucent hat and one for the opaque, instead of being rebuilt every frame.
        val cached = PROFILES[if (opaque) 1 else 0]
        if (cached.alpha != alpha || cached.size != size || cached.apexY != apexY) {
            cached.alpha = alpha
            cached.size = size
            cached.apexY = apexY
            cached.points.clear()
            buildProfile(cached.points, alpha, size, apexY, opaque)
        }

        emitLathe(pose, consumer, cached.points, rainbow, plainRgb, hueShift, vertexLight)
    }

    /** A kept profile and the settings it was built for; NaN until it is first built. */
    private class CachedProfile {
        var alpha = Float.NaN
        var size = Float.NaN
        var apexY = Float.NaN
        val points = ArrayList<ProfilePoint>()
    }

    /** The translucent hat's profile and the opaque one's. Render thread only. */
    private val PROFILES = arrayOf(CachedProfile(), CachedProfile())

    /** Traces the hat's outline, top first and outwards, into [profile]; see [emitLathe]. */
    private fun buildProfile(profile: MutableList<ProfilePoint>, alpha: Float, size: Float, apexY: Float, opaque: Boolean) {
        val height = CROWN_HEIGHT * size
        val radius = BRIM_RADIUS * size
        val brimY = apexY + height

        // Knob: bulb on a short neck, standing on the apex.
        val knobTop = apexY - KNOB_HEIGHT * size
        profile += ProfilePoint(0f, knobTop, KNOB_SHADE, alpha)
        profile += ProfilePoint(KNOB_BULB_RADIUS * size * 0.7f, knobTop + KNOB_HEIGHT * size * 0.12f, KNOB_SHADE, alpha)
        profile += ProfilePoint(KNOB_BULB_RADIUS * size, knobTop + KNOB_HEIGHT * size * 0.4f, KNOB_SHADE, alpha)
        profile += ProfilePoint(KNOB_BULB_RADIUS * size * 0.7f, knobTop + KNOB_HEIGHT * size * 0.68f, KNOB_SHADE, alpha)
        profile += ProfilePoint(KNOB_NECK_RADIUS * size, knobTop + KNOB_HEIGHT * size * 0.72f, KNOB_SHADE, alpha)
        profile += ProfilePoint(KNOB_NECK_RADIUS * size, apexY, KNOB_SHADE, alpha)

        // Crown: the flared cone from the apex out to the brim.
        for (i in 1..CROWN_RINGS) {
            val t = i.toFloat() / CROWN_RINGS
            profile += ProfilePoint(radius * t.pow(FLARE), apexY + height * t, 1.0f, alpha)
        }

        // Brim lip: a rounded edge that gives the brim its thickness.
        val lip = BRIM_THICKNESS * size
        profile += ProfilePoint(radius + lip * 0.8f, brimY + lip * 0.35f, LIP_SHADE, alpha)
        profile += ProfilePoint(radius + lip * 0.8f, brimY + lip * 0.75f, LIP_SHADE, alpha)
        profile += ProfilePoint(radius, brimY + lip, LIP_SHADE, alpha)

        // Underside: back in towards the head, one thickness below the crown surface. The opaque hat
        // carries it on up to the apex, closing the crown from below. Otherwise its faces, which only
        // face outwards, leave it hollow: the Player Model HUD looks at the avatar from slightly
        // below, and with the hat raised (Hat Height) that showed the sky through the crown. The
        // translucent hat stops short, since a second layer behind the crown would make it look
        // more solid from above.
        val undersideAlpha = if (opaque) alpha else alpha * UNDERSIDE_ALPHA
        for (i in CROWN_RINGS downTo if (opaque) 0 else 1) {
            val t = i.toFloat() / CROWN_RINGS
            val r = radius * t.pow(FLARE)
            if (!opaque && r < UNDERSIDE_INNER_RADIUS * size) break
            profile += ProfilePoint(r, apexY + height * t + lip, UNDERSIDE_SHADE, undersideAlpha)
        }
    }

    /**
     * The rainbow's color at each segment edge for the hat being emitted. Every ring shares them, so
     * they are worked out once per hat instead of four times per quad. Only touched on the render
     * thread, one hat at a time.
     */
    private val SEGMENT_RGB = IntArray(SEGMENTS + 1)

    /**
     * Scratch corners and edges, refilled for every quad instead of six new vectors each time, and
     * kept between hats like [SEGMENT_RGB]; vertex() copies the coordinates out straight away, so
     * nothing holds on to them.
     */
    private val P00 = Vector3f()
    private val P01 = Vector3f()
    private val P10 = Vector3f()
    private val P11 = Vector3f()
    private val EDGE1 = Vector3f()
    private val EDGE2 = Vector3f()

    /**
     * Color of a vertex: the segment edge it sits on around the brim, a shade multiplier, an alpha
     * byte. A plain function rather than a lambda, so the four calls per quad box none of their
     * arguments.
     */
    private fun colorAt(rainbow: Boolean, plainRgb: Int, segment: Int, shade: Float, a: Int): Int =
        ARGB.color(a, ARGB.scaleRGB(if (rainbow) SEGMENT_RGB[segment] else plainRgb, shade))

    /**
     * Sweeps the profile around the y axis and stitches consecutive rings into quads.
     *
     * The face normal comes from the profile itself: for a run from one point to the next, the 2D
     * normal in the (radius, height) plane is (dy, -dr), which points away from the surface's outer
     * side as long as the profile is traced top-first and outwards - which it is. That normal, rotated
     * to each wedge's angle, also decides the vertex order, chosen so the quad's winding matches it
     * whatever transform the head has been given.
     *
     * A ring of radius zero simply collapses its two vertices onto the axis, which is how the knob's
     * tip is closed without a special case.
     */
    private fun emitLathe(
        pose: PoseStack.Pose,
        consumer: VertexConsumer,
        profile: List<ProfilePoint>,
        rainbow: Boolean,
        plainRgb: Int,
        hueShift: Double,
        light: Int,
    ) {
        val p00 = P00
        val p01 = P01
        val p10 = P10
        val p11 = P11
        val edge1 = EDGE1
        val edge2 = EDGE2
        if (rainbow) {
            for (i in 0..SEGMENTS) SEGMENT_RGB[i] = Mth.hsvToRgb(fract(i.toDouble() / SEGMENTS + hueShift), rainbowSaturation, 1.0f)
        }
        for (p in 0 until profile.size - 1) {
            val a = profile[p]
            val b = profile[p + 1]
            val dr = b.r - a.r
            val dy = b.y - a.y
            val len = sqrt(dr * dr + dy * dy)
            if (len < 1e-6f) continue
            // 2D normal of this run, radial and axial components.
            val nRadial = dy / len
            val nAxial = -dr / len

            val alphaA = (a.alpha * 255f).toInt().coerceIn(0, 255)
            val alphaB = (b.alpha * 255f).toInt().coerceIn(0, 255)

            for (i in 0 until SEGMENTS) {
                val strip = STRIP_SHADES[i % STRIP_SHADES.size]

                p00.set((RING_COS[i] * a.r).toFloat(), a.y, (RING_SIN[i] * a.r).toFloat())
                p01.set((RING_COS[i + 1] * a.r).toFloat(), a.y, (RING_SIN[i + 1] * a.r).toFloat())
                p10.set((RING_COS[i] * b.r).toFloat(), b.y, (RING_SIN[i] * b.r).toFloat())
                p11.set((RING_COS[i + 1] * b.r).toFloat(), b.y, (RING_SIN[i + 1] * b.r).toFloat())

                val nx = (MID_COS[i] * nRadial).toFloat()
                val ny = nAxial
                val nz = (MID_SIN[i] * nRadial).toFloat()

                val c00 = colorAt(rainbow, plainRgb, i, a.shade * strip, alphaA)
                val c01 = colorAt(rainbow, plainRgb, i + 1, a.shade * strip, alphaA)
                val c10 = colorAt(rainbow, plainRgb, i, b.shade * strip, alphaB)
                val c11 = colorAt(rainbow, plainRgb, i + 1, b.shade * strip, alphaB)

                val u0 = i.toFloat() / SEGMENTS
                val u1 = (i + 1).toFloat() / SEGMENTS
                val v0 = (p.toFloat() / (profile.size - 1))
                val v1 = ((p + 1).toFloat() / (profile.size - 1))

                // Winding: p00 -> p01 -> p11 -> p10 is anticlockwise about the normal when the cross
                // product of its first two edges points along it; otherwise walk the other way.
                val cross = edge1.set(p01).sub(p00).cross(edge2.set(p11).sub(p00))
                val flip = cross.dot(nx, ny, nz) < 0
                if (!flip) {
                    vertex(pose, consumer, p00, c00, u0, v0, nx, ny, nz, light)
                    vertex(pose, consumer, p01, c01, u1, v0, nx, ny, nz, light)
                    vertex(pose, consumer, p11, c11, u1, v1, nx, ny, nz, light)
                    vertex(pose, consumer, p10, c10, u0, v1, nx, ny, nz, light)
                } else {
                    vertex(pose, consumer, p00, c00, u0, v0, nx, ny, nz, light)
                    vertex(pose, consumer, p10, c10, u0, v1, nx, ny, nz, light)
                    vertex(pose, consumer, p11, c11, u1, v1, nx, ny, nz, light)
                    vertex(pose, consumer, p01, c01, u1, v0, nx, ny, nz, light)
                }
            }
        }
    }

    private fun vertex(
        pose: PoseStack.Pose,
        consumer: VertexConsumer,
        position: Vector3f,
        color: Int,
        u: Float,
        v: Float,
        nx: Float,
        ny: Float,
        nz: Float,
        light: Int,
    ) {
        consumer.addVertex(pose, position.x, position.y, position.z)
            .setColor(color)
            .setUv(u, v)
            .setOverlay(OverlayTexture.NO_OVERLAY)
            .setLight(light)
            .setNormal(pose, nx, ny, nz)
    }

    private fun fract(x: Double): Float = (x - Math.floor(x)).toFloat()
}
