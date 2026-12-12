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
import org.joml.Math.fma
import org.joml.Matrix4fc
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

    /** Pre-built revolved lathe mesh for a fixed (wearingHelmet, opaque, size, heightOffset, alpha) configuration. */
    private class HatMesh(
        val wearingHelmet: Boolean,
        val opaque: Boolean,
        val size: Float,
        val heightOffset: Float,
        val alpha: Float,
        val rings: Int,
        val ringYA: FloatArray,
        val ringYB: FloatArray,
        val ringTopEdge: IntArray,
        val ringBotEdge: IntArray,
        // Precomputed local-space circle coordinates per unique ring edge (flat [edge * (SEGMENTS + 1) + seg]).
        val edgeLX: FloatArray,
        val edgeLZ: FloatArray,
        val ringShadeA: FloatArray,
        val ringShadeB: FloatArray,
        val ringAlphaA: IntArray,
        val ringAlphaB: IntArray,
        val ringV0: FloatArray,
        val ringV1: FloatArray,
        val ringNY: FloatArray,
        val ringFlip: BooleanArray,
        val ringConnected: BooleanArray,
        // Per-ring, per-segment precomputed normals (flat [ring * SEGMENTS + seg]).
        val nx: FloatArray, val nz: FloatArray,
    )

    private val U_COORD = FloatArray(SEGMENTS + 1) { i -> i.toFloat() / SEGMENTS }
    /** Two-slot cache so world (helmet on) and Player Model HUD (helmet hidden) never thrash each other. */
    private val meshCache = arrayOfNulls<HatMesh>(2)
    private var nextMeshSlot = 0

    private fun getOrBuildMesh(wearingHelmet: Boolean, opaque: Boolean, size: Float, heightOffset: Float, alpha: Float): HatMesh {
        for (i in 0 until 2) {
            val m = meshCache[i]
            if (m != null && m.wearingHelmet == wearingHelmet && m.opaque == opaque
                && m.size == size && m.heightOffset == heightOffset && m.alpha == alpha) {
                return m
            }
        }
        val built = buildMesh(wearingHelmet, opaque, size, heightOffset, alpha)
        meshCache[nextMeshSlot] = built
        nextMeshSlot = nextMeshSlot xor 1
        return built
    }

    /**
     * Builds the revolved lathe mesh for a fixed hat configuration, sweeping the profile around
     * the y axis and precomputing face normals and winding once per configuration.
     *
     * The face normal comes from the profile itself: for a run from one point to the next, the 2D
     * normal in the (radius, height) plane is (dy, -dr), which points away from the surface's outer
     * side as long as the profile is traced top-first and outwards - which it is. That normal,
     * rotated to each wedge's angle, also decides the vertex order, chosen so the quad's winding
     * matches it whatever transform the head has been given.
     *
     * A ring of radius zero simply collapses its two vertices onto the axis, which is how the
     * knob's tip is closed without a special case.
     */
    private fun buildMesh(wearingHelmet: Boolean, opaque: Boolean, size: Float, heightOffset: Float, alpha: Float): HatMesh {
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
        val apexY = headTop - height * tAtCorner - heightOffset
        val brimY = apexY + height

        val profile = ArrayList<ProfilePoint>(28)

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

        val profileSpan = profile.size - 1
        var validCount = 0
        for (p in 0 until profileSpan) {
            val dr = profile[p + 1].r - profile[p].r
            val dy = profile[p + 1].y - profile[p].y
            if (!isDegenerateRing(sqrt(dr * dr + dy * dy))) validCount++
        }

        val ringRA = FloatArray(validCount)
        val ringRB = FloatArray(validCount)
        val ringYA = FloatArray(validCount)
        val ringYB = FloatArray(validCount)
        val ringTopEdge = IntArray(validCount)
        val ringBotEdge = IntArray(validCount)
        val ringShadeA = FloatArray(validCount)
        val ringShadeB = FloatArray(validCount)
        val ringAlphaA = IntArray(validCount)
        val ringAlphaB = IntArray(validCount)
        val ringV0 = FloatArray(validCount)
        val ringV1 = FloatArray(validCount)
        val ringNY = FloatArray(validCount)
        val ringFlip = BooleanArray(validCount)
        val ringConnected = BooleanArray(validCount)

        val totalQuads = validCount * SEGMENTS
        val nxArr = FloatArray(totalQuads); val nzArr = FloatArray(totalQuads)

        val p00v = Vector3f(); val p01v = Vector3f(); val p11v = Vector3f()
        val edge1 = Vector3f(); val edge2 = Vector3f()

        var rIdx = 0
        var edgeCount = 0
        for (p in 0 until profileSpan) {
            val a = profile[p]
            val b = profile[p + 1]
            val dr = b.r - a.r
            val dy = b.y - a.y
            val len = sqrt(dr * dr + dy * dy)
            if (isDegenerateRing(len)) continue

            val nRadial = dy / len
            val nAxial = -dr / len
            ringRA[rIdx] = a.r
            ringRB[rIdx] = b.r
            ringYA[rIdx] = a.y
            ringYB[rIdx] = b.y
            val connected = rIdx > 0 && a.r == ringRB[rIdx - 1] && a.y == ringYB[rIdx - 1]
            ringConnected[rIdx] = connected
            ringTopEdge[rIdx] = if (connected) ringBotEdge[rIdx - 1] else edgeCount++
            ringBotEdge[rIdx] = edgeCount++
            ringShadeA[rIdx] = a.shade
            ringShadeB[rIdx] = b.shade
            ringAlphaA[rIdx] = (a.alpha * 255f).toInt().coerceIn(0, 255)
            ringAlphaB[rIdx] = (b.alpha * 255f).toInt().coerceIn(0, 255)
            ringV0[rIdx] = p.toFloat() / profileSpan
            ringV1[rIdx] = (p + 1).toFloat() / profileSpan
            ringNY[rIdx] = nAxial

            val base = rIdx * SEGMENTS
            for (i in 0 until SEGMENTS) {
                val idx = base + i
                nxArr[idx] = (MID_COS[i] * nRadial).toFloat()
                nzArr[idx] = (MID_SIN[i] * nRadial).toFloat()
            }
            // Winding is invariant around the Y axis of revolution; compute once per ring at segment 0.
            p00v.set((RING_COS[0] * a.r).toFloat(), a.y, (RING_SIN[0] * a.r).toFloat())
            p01v.set((RING_COS[1] * a.r).toFloat(), a.y, (RING_SIN[1] * a.r).toFloat())
            p11v.set((RING_COS[1] * b.r).toFloat(), b.y, (RING_SIN[1] * b.r).toFloat())
            val cross = edge1.set(p01v).sub(p00v).cross(edge2.set(p11v).sub(p00v))
            ringFlip[rIdx] = cross.dot(nxArr[base], nAxial, nzArr[base]) < 0
            rIdx++
        }

        val edgeStride = SEGMENTS + 1
        val edgeLX = FloatArray(edgeCount * edgeStride)
        val edgeLZ = FloatArray(edgeCount * edgeStride)
        for (r in 0 until validCount) {
            if (!ringConnected[r]) {
                val off = ringTopEdge[r] * edgeStride
                val rad = ringRA[r]
                for (i in 0..SEGMENTS) {
                    edgeLX[off + i] = (RING_COS[i] * rad).toFloat()
                    edgeLZ[off + i] = (RING_SIN[i] * rad).toFloat()
                }
            }
            val off = ringBotEdge[r] * edgeStride
            val rad = ringRB[r]
            for (i in 0..SEGMENTS) {
                edgeLX[off + i] = (RING_COS[i] * rad).toFloat()
                edgeLZ[off + i] = (RING_SIN[i] * rad).toFloat()
            }
        }

        return HatMesh(
            wearingHelmet, opaque, size, heightOffset, alpha, validCount,
            ringYA, ringYB, ringTopEdge, ringBotEdge, edgeLX, edgeLZ,
            ringShadeA, ringShadeB, ringAlphaA, ringAlphaB,
            ringV0, ringV1, ringNY, ringFlip, ringConnected,
            nxArr, nzArr,
        )
    }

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
        val hueShift = if (rainbow) chroma.shift(System.currentTimeMillis() % 3_600_000L) else 0.0
        if (rainbow) rainbowSaturation = chroma.saturation01()

        val plainRgb = cfg.chromaHatColor and 0xFFFFFF
        val vertexLight = if (rainbow) FULL_BRIGHT else light
        val mesh = getOrBuildMesh(wearingHelmet, opaque, size, cfg.chromaHatHeightOffset, alpha)
        emitMesh(pose, consumer, mesh, rainbow, plainRgb, hueShift, vertexLight)
    }

    /**
     * The rainbow's color at each segment edge for the hat being emitted. Every ring shares them, so
     * they are worked out once per hat instead of four times per quad. Only touched on the render
     * thread, one hat at a time.
     */
    private val SEGMENT_R = FloatArray(SEGMENTS + 1)
    private val SEGMENT_G = FloatArray(SEGMENTS + 1)
    private val SEGMENT_B = FloatArray(SEGMENTS + 1)
    private val PLAIN_STRIP_A = IntArray(STRIP_SHADES.size)
    private val PLAIN_STRIP_B = IntArray(STRIP_SHADES.size)
    // Per-segment rainbow colors cached across consecutive rings sharing the same (shade, alpha).
    private val RAINBOW_C00 = IntArray(SEGMENTS)
    private val RAINBOW_C01 = IntArray(SEGMENTS)
    private val RAINBOW_C10 = IntArray(SEGMENTS)
    private val RAINBOW_C11 = IntArray(SEGMENTS)
    // Render-thread scratch buffers for transformed ring edge vertices and quad normal (zero per-frame alloc).
    private val scratchTopX = FloatArray(SEGMENTS + 1)
    private val scratchTopY = FloatArray(SEGMENTS + 1)
    private val scratchTopZ = FloatArray(SEGMENTS + 1)
    private val scratchBotX = FloatArray(SEGMENTS + 1)
    private val scratchBotY = FloatArray(SEGMENTS + 1)
    private val scratchBotZ = FloatArray(SEGMENTS + 1)
    private val scratchNormal = Vector3f()
    private var curNm00 = 1f; private var curNm01 = 0f; private var curNm02 = 0f
    private var curNm10 = 0f; private var curNm11 = 1f; private var curNm12 = 0f
    private var curNm20 = 0f; private var curNm21 = 0f; private var curNm22 = 1f

    /** Matches the original per-ring skip check in both count and write passes, including NaN inputs. */
    private fun isDegenerateRing(len: Float): Boolean = len < 1e-6f

    /**
     * Color of a vertex: the segment edge it sits on around the brim, a shade multiplier, and a
     * pre-shifted alpha byte (`alpha shl 24`). A plain function rather than a lambda, so calls box
     * none of their arguments.
     */
    private fun colorAt(segment: Int, shade: Float, alphaShift: Int): Int {
        val r = (SEGMENT_R[segment] * shade).toInt()
        val g = (SEGMENT_G[segment] * shade).toInt()
        val b = (SEGMENT_B[segment] * shade).toInt()
        return alphaShift or (r shl 16) or (g shl 8) or b
    }

    private fun fillRainbowColors(shade: Float, alphaShift: Int, cLeft: IntArray, cRight: IntArray) {
        val stripCount = STRIP_SHADES.size
        var stripIdx = 0
        for (i in 0 until SEGMENTS) {
            val s = shade * STRIP_SHADES[stripIdx]
            cLeft[i] = colorAt(i, s, alphaShift)
            cRight[i] = colorAt(i + 1, s, alphaShift)
            if (++stripIdx == stripCount) stripIdx = 0
        }
    }

    private const val POSE_IDENTITY = 0
    private const val POSE_TRANSLATION = 1
    private const val POSE_GENERIC = 2

    private fun transformRing(
        edgeLX: FloatArray, edgeLZ: FloatArray, edgeOff: Int, y: Float,
        poseKind: Int,
        m00: Float, m01: Float, m02: Float,
        m10: Float, m11: Float, m12: Float,
        m20: Float, m21: Float, m22: Float,
        m30: Float, m31: Float, m32: Float,
        outX: FloatArray, outY: FloatArray, outZ: FloatArray,
    ) {
        when (poseKind) {
            POSE_IDENTITY -> {
                for (i in 0..SEGMENTS) {
                    outX[i] = edgeLX[edgeOff + i]
                    outY[i] = y
                    outZ[i] = edgeLZ[edgeOff + i]
                }
            }
            POSE_TRANSLATION -> {
                // Mirrors JOML Vector3f.mulPositionTranslation bit-for-bit (preserving -0.0f).
                val ty = y + m31
                for (i in 0..SEGMENTS) {
                    outX[i] = edgeLX[edgeOff + i] + m30
                    outY[i] = ty
                    outZ[i] = edgeLZ[edgeOff + i] + m32
                }
            }
            else -> {
                // Mirrors JOML Matrix4f.transformPosition bit-for-bit using JOML's fma.
                for (i in 0..SEGMENTS) {
                    val lx = edgeLX[edgeOff + i]
                    val lz = edgeLZ[edgeOff + i]
                    outX[i] = fma(m00, lx, fma(m10, y, fma(m20, lz, m30)))
                    outY[i] = fma(m01, lx, fma(m11, y, fma(m21, lz, m31)))
                    outZ[i] = fma(m02, lx, fma(m12, y, fma(m22, lz, m32)))
                }
            }
        }
    }

    private fun emitMesh(
        pose: PoseStack.Pose,
        consumer: VertexConsumer,
        mesh: HatMesh,
        rainbow: Boolean,
        plainRgb: Int,
        hueShift: Double,
        light: Int,
    ) {
        if (rainbow) {
            for (i in 0..SEGMENTS) {
                val rgb = Mth.hsvToRgb(fract(i.toDouble() / SEGMENTS + hueShift), rainbowSaturation, 1.0f)
                SEGMENT_R[i] = ((rgb shr 16) and 0xFF).toFloat()
                SEGMENT_G[i] = ((rgb shr 8) and 0xFF).toFloat()
                SEGMENT_B[i] = (rgb and 0xFF).toFloat()
            }
        }
        val m = pose.pose()
        val props = m.properties()
        val poseKind = when {
            (props and Matrix4fc.PROPERTY_IDENTITY.toInt()) != 0 -> POSE_IDENTITY
            (props and Matrix4fc.PROPERTY_TRANSLATION.toInt()) != 0 -> POSE_TRANSLATION
            else -> POSE_GENERIC
        }
        val m00 = m.m00(); val m01 = m.m01(); val m02 = m.m02()
        val m10 = m.m10(); val m11 = m.m11(); val m12 = m.m12()
        val m20 = m.m20(); val m21 = m.m21(); val m22 = m.m22()
        val m30 = m.m30(); val m31 = m.m31(); val m32 = m.m32()

        val edgeStride = SEGMENTS + 1
        val edgeLX = mesh.edgeLX; val edgeLZ = mesh.edgeLZ
        val stripCount = STRIP_SHADES.size
        val nxArr = mesh.nx; val nzArr = mesh.nz
        val nVec = scratchNormal
        // Unpack normal matrix once; probe at two scales (2, 0, 0) and (4, 0, 0) to detect
        // PoseStack.Pose.trustedNormals without reflection or mixins: an untrusted matrix
        // normalizes both probes to unit length, so both checks can never pass simultaneously.
        val nm = pose.normal()
        val nm00 = nm.m00(); val nm01 = nm.m01(); val nm02 = nm.m02()
        val nm10 = nm.m10(); val nm11 = nm.m11(); val nm12 = nm.m12()
        val nm20 = nm.m20(); val nm21 = nm.m21(); val nm22 = nm.m22()
        curNm00 = nm00; curNm01 = nm01; curNm02 = nm02
        curNm10 = nm10; curNm11 = nm11; curNm12 = nm12
        curNm20 = nm20; curNm21 = nm21; curNm22 = nm22
        val col0LenSq = nm00 * nm00 + nm01 * nm01 + nm02 * nm02
        val trustedNormals = if (col0LenSq > 1e-6f) {
            pose.transformNormal(2.0f, 0.0f, 0.0f, nVec)
            if (nVec.x == nm00 * 2.0f && nVec.y == nm01 * 2.0f && nVec.z == nm02 * 2.0f) {
                pose.transformNormal(4.0f, 0.0f, 0.0f, nVec)
                nVec.x == nm00 * 4.0f && nVec.y == nm01 * 4.0f && nVec.z == nm02 * 4.0f
            } else false
        } else false

        var topX = scratchTopX; var topY = scratchTopY; var topZ = scratchTopZ
        var botX = scratchBotX; var botY = scratchBotY; var botZ = scratchBotZ

        var lastShadeA = Float.NaN; var lastAlphaA = -1
        var lastShadeB = Float.NaN; var lastAlphaB = -1

        for (r in 0 until mesh.rings) {
            if (mesh.ringConnected[r]) {
                val tx = topX; topX = botX; botX = tx
                val ty = topY; topY = botY; botY = ty
                val tz = topZ; topZ = botZ; botZ = tz
            } else {
                transformRing(edgeLX, edgeLZ, mesh.ringTopEdge[r] * edgeStride, mesh.ringYA[r], poseKind,
                    m00, m01, m02, m10, m11, m12, m20, m21, m22, m30, m31, m32, topX, topY, topZ)
            }
            transformRing(edgeLX, edgeLZ, mesh.ringBotEdge[r] * edgeStride, mesh.ringYB[r], poseKind,
                m00, m01, m02, m10, m11, m12, m20, m21, m22, m30, m31, m32, botX, botY, botZ)

            val shadeA = mesh.ringShadeA[r]
            val shadeB = mesh.ringShadeB[r]
            val alphaA = mesh.ringAlphaA[r]
            val alphaB = mesh.ringAlphaB[r]
            val sameShadeAndAlpha = shadeA == shadeB && alphaA == alphaB
            val v0 = mesh.ringV0[r]
            val v1 = mesh.ringV1[r]
            val ny = mesh.ringNY[r]
            val flip = mesh.ringFlip[r]
            val base = r * SEGMENTS

            if (rainbow) {
                if (shadeA != lastShadeA || alphaA != lastAlphaA) {
                    fillRainbowColors(shadeA, alphaA shl 24, RAINBOW_C00, RAINBOW_C01)
                    lastShadeA = shadeA; lastAlphaA = alphaA
                }
                val c10Arr: IntArray
                val c11Arr: IntArray
                if (sameShadeAndAlpha) {
                    c10Arr = RAINBOW_C00; c11Arr = RAINBOW_C01
                } else {
                    if (shadeB != lastShadeB || alphaB != lastAlphaB) {
                        fillRainbowColors(shadeB, alphaB shl 24, RAINBOW_C10, RAINBOW_C11)
                        lastShadeB = shadeB; lastAlphaB = alphaB
                    }
                    c10Arr = RAINBOW_C10; c11Arr = RAINBOW_C11
                }
                if (trustedNormals) {
                    emitRingRainbowFast(consumer, nxArr, nzArr, base, ny,
                        topX, topY, topZ, botX, botY, botZ, v0, v1, light, flip, c10Arr, c11Arr)
                } else {
                    emitRingRainbow(pose, consumer, nVec, nxArr, nzArr, base, ny,
                        topX, topY, topZ, botX, botY, botZ, v0, v1, light, flip,
                        RAINBOW_C00, RAINBOW_C01, c10Arr, c11Arr)
                }
            } else {
                if (shadeA != lastShadeA || alphaA != lastAlphaA || shadeB != lastShadeB || alphaB != lastAlphaB) {
                    for (s in 0 until stripCount) {
                        val strip = STRIP_SHADES[s]
                        PLAIN_STRIP_A[s] = ARGB.color(alphaA, ARGB.scaleRGB(plainRgb, shadeA * strip))
                        PLAIN_STRIP_B[s] = if (sameShadeAndAlpha) PLAIN_STRIP_A[s] else ARGB.color(alphaB, ARGB.scaleRGB(plainRgb, shadeB * strip))
                    }
                    lastShadeA = shadeA; lastAlphaA = alphaA
                    lastShadeB = shadeB; lastAlphaB = alphaB
                }
                if (trustedNormals) {
                    emitRingPlainFast(consumer, nxArr, nzArr, base, ny,
                        topX, topY, topZ, botX, botY, botZ, v0, v1, light, flip)
                } else {
                    emitRingPlain(pose, consumer, nVec, nxArr, nzArr, base, ny,
                        topX, topY, topZ, botX, botY, botZ, v0, v1, light, flip)
                }
            }
        }
    }

    private fun emitRingRainbowFast(
        consumer: VertexConsumer,
        nxArr: FloatArray, nzArr: FloatArray, base: Int, ny: Float,
        topX: FloatArray, topY: FloatArray, topZ: FloatArray,
        botX: FloatArray, botY: FloatArray, botZ: FloatArray,
        v0: Float, v1: Float, light: Int, flip: Boolean,
        c10Arr: IntArray, c11Arr: IntArray,
    ) {
        val nm00 = curNm00; val nm01 = curNm01; val nm02 = curNm02
        val nm10 = curNm10; val nm11 = curNm11; val nm12 = curNm12
        val nm20 = curNm20; val nm21 = curNm21; val nm22 = curNm22
        val c00Arr = RAINBOW_C00; val c01Arr = RAINBOW_C01
        val ov = OverlayTexture.NO_OVERLAY
        if (!flip) {
            for (i in 0 until SEGMENTS) {
                val idx = base + i
                val nx = nxArr[idx]; val nz = nzArr[idx]
                val tnx = fma(nm00, nx, fma(nm10, ny, nm20 * nz))
                val tny = fma(nm01, nx, fma(nm11, ny, nm21 * nz))
                val tnz = fma(nm02, nx, fma(nm12, ny, nm22 * nz))
                val i1 = i + 1
                val u0 = U_COORD[i]; val u1 = U_COORD[i1]
                consumer.addVertex(topX[i], topY[i], topZ[i], c00Arr[i], u0, v0, ov, light, tnx, tny, tnz)
                consumer.addVertex(topX[i1], topY[i1], topZ[i1], c01Arr[i], u1, v0, ov, light, tnx, tny, tnz)
                consumer.addVertex(botX[i1], botY[i1], botZ[i1], c11Arr[i], u1, v1, ov, light, tnx, tny, tnz)
                consumer.addVertex(botX[i], botY[i], botZ[i], c10Arr[i], u0, v1, ov, light, tnx, tny, tnz)
            }
        } else {
            for (i in 0 until SEGMENTS) {
                val idx = base + i
                val nx = nxArr[idx]; val nz = nzArr[idx]
                val tnx = fma(nm00, nx, fma(nm10, ny, nm20 * nz))
                val tny = fma(nm01, nx, fma(nm11, ny, nm21 * nz))
                val tnz = fma(nm02, nx, fma(nm12, ny, nm22 * nz))
                val i1 = i + 1
                val u0 = U_COORD[i]; val u1 = U_COORD[i1]
                consumer.addVertex(topX[i], topY[i], topZ[i], c00Arr[i], u0, v0, ov, light, tnx, tny, tnz)
                consumer.addVertex(botX[i], botY[i], botZ[i], c10Arr[i], u0, v1, ov, light, tnx, tny, tnz)
                consumer.addVertex(botX[i1], botY[i1], botZ[i1], c11Arr[i], u1, v1, ov, light, tnx, tny, tnz)
                consumer.addVertex(topX[i1], topY[i1], topZ[i1], c01Arr[i], u1, v0, ov, light, tnx, tny, tnz)
            }
        }
    }

    private fun emitRingPlainFast(
        consumer: VertexConsumer,
        nxArr: FloatArray, nzArr: FloatArray, base: Int, ny: Float,
        topX: FloatArray, topY: FloatArray, topZ: FloatArray,
        botX: FloatArray, botY: FloatArray, botZ: FloatArray,
        v0: Float, v1: Float, light: Int, flip: Boolean,
    ) {
        val nm00 = curNm00; val nm01 = curNm01; val nm02 = curNm02
        val nm10 = curNm10; val nm11 = curNm11; val nm12 = curNm12
        val nm20 = curNm20; val nm21 = curNm21; val nm22 = curNm22
        val stripCount = STRIP_SHADES.size
        val ov = OverlayTexture.NO_OVERLAY
        var stripIdx = 0
        if (!flip) {
            for (i in 0 until SEGMENTS) {
                val idx = base + i
                val nx = nxArr[idx]; val nz = nzArr[idx]
                val tnx = fma(nm00, nx, fma(nm10, ny, nm20 * nz))
                val tny = fma(nm01, nx, fma(nm11, ny, nm21 * nz))
                val tnz = fma(nm02, nx, fma(nm12, ny, nm22 * nz))
                val cA = PLAIN_STRIP_A[stripIdx]
                val cB = PLAIN_STRIP_B[stripIdx]
                if (++stripIdx == stripCount) stripIdx = 0
                val i1 = i + 1
                val u0 = U_COORD[i]; val u1 = U_COORD[i1]
                consumer.addVertex(topX[i], topY[i], topZ[i], cA, u0, v0, ov, light, tnx, tny, tnz)
                consumer.addVertex(topX[i1], topY[i1], topZ[i1], cA, u1, v0, ov, light, tnx, tny, tnz)
                consumer.addVertex(botX[i1], botY[i1], botZ[i1], cB, u1, v1, ov, light, tnx, tny, tnz)
                consumer.addVertex(botX[i], botY[i], botZ[i], cB, u0, v1, ov, light, tnx, tny, tnz)
            }
        } else {
            for (i in 0 until SEGMENTS) {
                val idx = base + i
                val nx = nxArr[idx]; val nz = nzArr[idx]
                val tnx = fma(nm00, nx, fma(nm10, ny, nm20 * nz))
                val tny = fma(nm01, nx, fma(nm11, ny, nm21 * nz))
                val tnz = fma(nm02, nx, fma(nm12, ny, nm22 * nz))
                val cA = PLAIN_STRIP_A[stripIdx]
                val cB = PLAIN_STRIP_B[stripIdx]
                if (++stripIdx == stripCount) stripIdx = 0
                val i1 = i + 1
                val u0 = U_COORD[i]; val u1 = U_COORD[i1]
                consumer.addVertex(topX[i], topY[i], topZ[i], cA, u0, v0, ov, light, tnx, tny, tnz)
                consumer.addVertex(botX[i], botY[i], botZ[i], cB, u0, v1, ov, light, tnx, tny, tnz)
                consumer.addVertex(botX[i1], botY[i1], botZ[i1], cB, u1, v1, ov, light, tnx, tny, tnz)
                consumer.addVertex(topX[i1], topY[i1], topZ[i1], cA, u1, v0, ov, light, tnx, tny, tnz)
            }
        }
    }

    private fun emitRingRainbow(
        pose: PoseStack.Pose, consumer: VertexConsumer, nVec: Vector3f,
        nxArr: FloatArray, nzArr: FloatArray, base: Int, ny: Float,
        topX: FloatArray, topY: FloatArray, topZ: FloatArray,
        botX: FloatArray, botY: FloatArray, botZ: FloatArray,
        v0: Float, v1: Float, light: Int, flip: Boolean,
        c00Arr: IntArray, c01Arr: IntArray, c10Arr: IntArray, c11Arr: IntArray,
    ) {
        if (!flip) {
            for (i in 0 until SEGMENTS) {
                val idx = base + i
                pose.transformNormal(nxArr[idx], ny, nzArr[idx], nVec)
                val tnx = nVec.x; val tny = nVec.y; val tnz = nVec.z
                val i1 = i + 1
                val u0 = U_COORD[i]; val u1 = U_COORD[i1]
                vertex(consumer, topX[i], topY[i], topZ[i], c00Arr[i], u0, v0, tnx, tny, tnz, light)
                vertex(consumer, topX[i1], topY[i1], topZ[i1], c01Arr[i], u1, v0, tnx, tny, tnz, light)
                vertex(consumer, botX[i1], botY[i1], botZ[i1], c11Arr[i], u1, v1, tnx, tny, tnz, light)
                vertex(consumer, botX[i], botY[i], botZ[i], c10Arr[i], u0, v1, tnx, tny, tnz, light)
            }
        } else {
            for (i in 0 until SEGMENTS) {
                val idx = base + i
                pose.transformNormal(nxArr[idx], ny, nzArr[idx], nVec)
                val tnx = nVec.x; val tny = nVec.y; val tnz = nVec.z
                val i1 = i + 1
                val u0 = U_COORD[i]; val u1 = U_COORD[i1]
                vertex(consumer, topX[i], topY[i], topZ[i], c00Arr[i], u0, v0, tnx, tny, tnz, light)
                vertex(consumer, botX[i], botY[i], botZ[i], c10Arr[i], u0, v1, tnx, tny, tnz, light)
                vertex(consumer, botX[i1], botY[i1], botZ[i1], c11Arr[i], u1, v1, tnx, tny, tnz, light)
                vertex(consumer, topX[i1], topY[i1], topZ[i1], c01Arr[i], u1, v0, tnx, tny, tnz, light)
            }
        }
    }

    private fun emitRingPlain(
        pose: PoseStack.Pose, consumer: VertexConsumer, nVec: Vector3f,
        nxArr: FloatArray, nzArr: FloatArray, base: Int, ny: Float,
        topX: FloatArray, topY: FloatArray, topZ: FloatArray,
        botX: FloatArray, botY: FloatArray, botZ: FloatArray,
        v0: Float, v1: Float, light: Int, flip: Boolean,
    ) {
        val stripCount = STRIP_SHADES.size
        var stripIdx = 0
        if (!flip) {
            for (i in 0 until SEGMENTS) {
                val idx = base + i
                pose.transformNormal(nxArr[idx], ny, nzArr[idx], nVec)
                val tnx = nVec.x; val tny = nVec.y; val tnz = nVec.z
                val cA = PLAIN_STRIP_A[stripIdx]
                val cB = PLAIN_STRIP_B[stripIdx]
                if (++stripIdx == stripCount) stripIdx = 0
                val i1 = i + 1
                val u0 = U_COORD[i]; val u1 = U_COORD[i1]
                vertex(consumer, topX[i], topY[i], topZ[i], cA, u0, v0, tnx, tny, tnz, light)
                vertex(consumer, topX[i1], topY[i1], topZ[i1], cA, u1, v0, tnx, tny, tnz, light)
                vertex(consumer, botX[i1], botY[i1], botZ[i1], cB, u1, v1, tnx, tny, tnz, light)
                vertex(consumer, botX[i], botY[i], botZ[i], cB, u0, v1, tnx, tny, tnz, light)
            }
        } else {
            for (i in 0 until SEGMENTS) {
                val idx = base + i
                pose.transformNormal(nxArr[idx], ny, nzArr[idx], nVec)
                val tnx = nVec.x; val tny = nVec.y; val tnz = nVec.z
                val cA = PLAIN_STRIP_A[stripIdx]
                val cB = PLAIN_STRIP_B[stripIdx]
                if (++stripIdx == stripCount) stripIdx = 0
                val i1 = i + 1
                val u0 = U_COORD[i]; val u1 = U_COORD[i1]
                vertex(consumer, topX[i], topY[i], topZ[i], cA, u0, v0, tnx, tny, tnz, light)
                vertex(consumer, botX[i], botY[i], botZ[i], cB, u0, v1, tnx, tny, tnz, light)
                vertex(consumer, botX[i1], botY[i1], botZ[i1], cB, u1, v1, tnx, tny, tnz, light)
                vertex(consumer, topX[i1], topY[i1], topZ[i1], cA, u1, v0, tnx, tny, tnz, light)
            }
        }
    }

    private fun vertex(
        consumer: VertexConsumer,
        x: Float, y: Float, z: Float,
        color: Int,
        u: Float,
        v: Float,
        nx: Float,
        ny: Float,
        nz: Float,
        light: Int,
    ) {
        // Uses VertexConsumer's packed entity fast path (BufferBuilder.entityFormat writes all 36 bytes in one call).
        consumer.addVertex(x, y, z, color, u, v, OverlayTexture.NO_OVERLAY, light, nx, ny, nz)
    }

    private fun fract(x: Double): Float = (x - Math.floor(x)).toFloat()
}
