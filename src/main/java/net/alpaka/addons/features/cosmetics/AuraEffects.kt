package net.alpaka.addons.features.cosmetics

import net.alpaka.addons.features.cosmetics.AuraCanvas.Companion.TAU
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Unboxed color sampler for aura effects; avoids Float/Int boxing on hundreds of calls per frame. */
internal fun interface AuraColor {
    fun color(k: Float): Int
}

/**
 * One frame of an aura: the animation clock, the player's size, and the colors.
 *
 * @param time seconds of aura time; runs at the Speed setting, so every effect speeds up alike.
 * @param height how tall the player is drawn right now - lower while sneaking, stretched by Player
 *   Scale - so the effects wrap the body they belong to.
 * @param size the Size setting; scales how far the aura reaches out from the player.
 * @param color the color at a point 0..1 of the effect's own gradient (see [AuraFeature.colorAt]).
 */
internal class AuraFrame(
    val time: Float,
    val height: Float,
    val size: Float,
    val color: AuraColor,
) {
    fun color(k: Float): Int = color.color(k)
}

/**
 * The aura effects. Each one is a pure function of the frame: nothing is simulated or remembered
 * between frames, every position follows from the time, so the animation is exactly as smooth as the
 * frame rate and costs nothing while the aura is off. Trails are drawn by asking where something was
 * a moment ago, which for a closed-form path is just an earlier time.
 */
internal object AuraEffects {

    private const val SPIRIT_TRAIL = 34
    private const val GALAXY_RIBBON_POINTS = 26
    private const val GALAXY_STARS = 120
    private const val FIREFLIES = 22
    private const val INFERNO_COLUMNS = 20
    private const val INFERNO_PUFFS = 9
    private const val ARCANE_RUNES = 18
    private const val STORM_BOLT_POINTS = 17

    // Precomputed constant tables: identical across every frame, eliminating hundreds of Math.pow/hash calls.
    private val SPIRIT_FADE = FloatArray(SPIRIT_TRAIL + 1) { k -> (1f - k.toFloat() / SPIRIT_TRAIL).pow(1.6f) }
    private val SPIRIT_WIDTH = FloatArray(SPIRIT_TRAIL + 1) { k -> (1f - k.toFloat() / SPIRIT_TRAIL).pow(0.7f) }
    private val GALAXY_RIBBON_ALPHA = FloatArray(GALAXY_RIBBON_POINTS + 1) { i ->
        0.32f * sin((i.toFloat() / GALAXY_RIBBON_POINTS) * Math.PI.toFloat()).pow(0.6f)
    }
    private val GALAXY_K = FloatArray(GALAXY_STARS) { st -> hash(st * 4).pow(0.75f) }
    private val GALAXY_ARM_BASE = FloatArray(GALAXY_STARS) { st -> (st % 2) * Math.PI.toFloat() + GALAXY_K[st] * 3.2f }
    private val GALAXY_ANGLE_JITTER = FloatArray(GALAXY_STARS) { st -> (hash(st * 4 + 1) - 0.5f) * (0.35f + 0.6f * GALAXY_K[st]) }
    private val GALAXY_WOBBLE_RATE = FloatArray(GALAXY_STARS) { st -> 0.6f + hash(st * 4 + 3) }
    private val GALAXY_LIFT_BASE = FloatArray(GALAXY_STARS) { st -> (hash(st * 4 + 2) - 0.5f) * 0.16f }
    private val GALAXY_LIFT_TAPER = FloatArray(GALAXY_STARS) { st -> 1f - 0.6f * GALAXY_K[st] }
    private val GALAXY_BIG = BooleanArray(GALAXY_STARS) { st -> hash(st * 4 + 3) > 0.82f }
    private val GALAXY_TWINKLE_RATE = FloatArray(GALAXY_STARS) { st -> 4f + 5f * hash(st) }
    private val GALAXY_SIZE_BASE = FloatArray(GALAXY_STARS) { st -> if (GALAXY_BIG[st]) 0.26f else 0.09f + 0.07f * hash(st * 9) }

    private val FIREFLY_BLINK_RATE = FloatArray(FIREFLIES) { i -> 1.1f + hash(i * 11 + 9) }
    private val FIREFLY_BLINK_PHASE = FloatArray(FIREFLIES) { i -> hash(i * 11 + 10) * TAU }
    private val FIREFLY_TONE = FloatArray(FIREFLIES) { i -> hash(i * 11 + 8) }
    private val FIREFLY_ANG_RATE = FloatArray(FIREFLIES) { i -> (0.25f + 0.35f * hash(i * 11)) * (if (i % 2 == 0) 1f else -1f) }
    private val FIREFLY_ANG_PHASE = FloatArray(FIREFLIES) { i -> hash(i * 11 + 1) * TAU }
    private val FIREFLY_SWAY_RATE = FloatArray(FIREFLIES) { i -> 0.4f + 0.3f * hash(i * 11 + 2) }
    private val FIREFLY_SWAY_PHASE = FloatArray(FIREFLIES) { i -> hash(i * 11 + 3) * TAU }
    private val FIREFLY_RAD_RATE = FloatArray(FIREFLIES) { i -> 0.3f + 0.4f * hash(i * 11 + 4) }
    private val FIREFLY_RAD_PHASE = FloatArray(FIREFLIES) { i -> hash(i * 11 + 5) * TAU }
    private val FIREFLY_RISE_RATE = FloatArray(FIREFLIES) { i -> 0.2f + 0.35f * hash(i * 11 + 6) }
    private val FIREFLY_RISE_PHASE = FloatArray(FIREFLIES) { i -> hash(i * 11 + 7) * TAU }

    private val INFERNO_ANGLE_STEP = FloatArray(INFERNO_COLUMNS) { col -> col * TAU / INFERNO_COLUMNS }
    private val INFERNO_ANGLE_JITTER = FloatArray(INFERNO_COLUMNS) { col -> (hash(col * 3) - 0.5f) * 0.3f }
    private val INFERNO_RATE = FloatArray(INFERNO_COLUMNS) { col -> 0.85f + 0.45f * hash(col * 3 + 1) }
    private val INFERNO_REACH_FACTOR = FloatArray(INFERNO_COLUMNS) { col -> 0.45f + 0.55f * hash(col * 3 + 2) }
    private val INFERNO_FLARE_RATE = FloatArray(INFERNO_COLUMNS) { col -> 1.3f + hash(col) * 0.8f }
    private val INFERNO_AGE_OFF = FloatArray(INFERNO_COLUMNS) { col -> hash(col + 40) }
    private val INFERNO_PUFF_FACTOR = FloatArray(INFERNO_COLUMNS * INFERNO_PUFFS) { idx ->
        val col = idx / INFERNO_PUFFS
        val pf = idx % INFERNO_PUFFS
        0.75f + 0.25f * hash(col * 7 + pf)
    }
    private val INFERNO_EMBER_OFF = FloatArray(20) { e -> hash(e * 5) }
    private val INFERNO_EMBER_ANGLE = FloatArray(20) { e -> hash(e * 5 + 1) * TAU }

    private val ARCANE_RUNE_ANG = FloatArray(ARCANE_RUNES) { i -> i * TAU / ARCANE_RUNES }
    private val ARCANE_RUNE_LEN = FloatArray(ARCANE_RUNES) { i -> (0.25f + 0.45f * hash(i * 13 + 5)) * TAU / ARCANE_RUNES }
    private val ARCANE_MOTE_RISE_OFF = FloatArray(16) { m -> hash(m * 7 + 1) }
    private val ARCANE_MOTE_ANG_OFF = FloatArray(16) { m -> hash(m * 7 + 2) * TAU }
    private val ARCANE_MOTE_RAD_SCALE = FloatArray(16) { m -> 0.85f + 0.15f * hash(m * 7 + 3) }

    private val STORM_BOLT_JITTER = FloatArray(STORM_BOLT_POINTS) { k -> sin((k / 16f) * Math.PI.toFloat()).pow(0.8f) }
    private val BOLT_WIDTH_17 = FloatArray(17) { k -> 0.6f + 0.4f * sin((k / 16f) * Math.PI.toFloat()) }
    private val BOLT_WIDTH_6 = FloatArray(6) { k -> 0.6f + 0.4f * sin((k / 5f) * Math.PI.toFloat()) }

    private val MATRIX_ANGLE_OFF = FloatArray(20) { col -> col * TAU / 20 }
    private val MATRIX_SPEED = FloatArray(20) { col -> 6f + 6f * hash(col * 7 + 2) }
    private val MATRIX_LENGTH = IntArray(20) { col -> 6 + (hash(col * 7 + 3) * 8).toInt() }
    private val MATRIX_CYCLE_EXTRA = IntArray(20) { col -> MATRIX_LENGTH[col] + (hash(col * 7 + 4) * 12).toInt() }
    private val MATRIX_POS_OFF = FloatArray(20) { col -> hash(col * 7 + 5) }

    private val STORM_BASE_ANG_STEP = FloatArray(8) { i -> i * TAU / 7 }
    private val STORM_BASE_ANG_JITTER = FloatArray(8) { i -> hash(i * 13 + 3) * 0.5f }
    private val STORM_BASE_RAD = FloatArray(8) { i -> if (i == 7) 0f else 0.3f + 0.12f * hash(i * 13 + 4) }
    private val STORM_BASE_W = FloatArray(8) { i -> 0.72f + 0.2f * hash(i * 13 + 5) }
    private val STORM_BASE_H = FloatArray(8) { i -> 0.34f + 0.08f * hash(i * 13 + 6) }

    private val STORM_UPPER_LEVEL = FloatArray(14) { i -> hash(i * 17 + 101) }
    private val STORM_UPPER_ANG_OFF = FloatArray(14) { i -> hash(i * 17 + 102) * TAU }
    private val STORM_UPPER_ANG_RATE = FloatArray(14) { i -> (0.1f + 0.08f * hash(i * 17 + 103)) * (if (i % 2 == 0) 1f else -1f) }
    private val STORM_UPPER_RAD = FloatArray(14) { i -> sqrt(hash(i * 17 + 104)) * (0.42f - 0.22f * STORM_UPPER_LEVEL[i]) }
    private val STORM_UPPER_Y_OFF = FloatArray(14) { i -> 0.04f + 0.24f * STORM_UPPER_LEVEL[i] }
    private val STORM_UPPER_SIZE = FloatArray(14) { i -> 0.5f - 0.2f * STORM_UPPER_LEVEL[i] + 0.12f * hash(i * 17 + 105) }
    private val STORM_UPPER_GRAY = IntArray(14) { i -> mix(0x8F96A8, 0xC9CED8, STORM_UPPER_LEVEL[i]) }

    // Render-thread scratch arrays: zero per-frame array allocations.
    private val scratchP = FloatArray(3)
    private val scratchBoltX = FloatArray(STORM_BOLT_POINTS)
    private val scratchBoltY = FloatArray(STORM_BOLT_POINTS)
    private val scratchBoltZ = FloatArray(STORM_BOLT_POINTS)
    private val scratchBranchX = FloatArray(6)
    private val scratchBranchY = FloatArray(6)
    private val scratchBranchZ = FloatArray(6)

    /**
     * Glowing spirits on tilted orbits around the chest, each trailing a tapering streak of light and
     * shedding sparks that drift upwards and fade. The orbits slowly precess, so the paths never
     * repeat exactly.
     */
    fun spiritOrbs(c: AuraCanvas, f: AuraFrame) {
        val t = f.time
        val radius = 0.78f * f.size
        val orbs = 3
        val speed = 2.1f
        val trail = SPIRIT_TRAIL
        val trailSpan = 2.3f
        val p = scratchP
        for (i in 0 until orbs) {
            val phase = i * TAU / orbs
            val tilt = 0.5f + 0.28f * sin(t * 0.37f + i * 1.7f)
            val node = t * 0.33f + phase * 1.3f
            // The same for every point of this orb and its trail: worked out once, not per point.
            val st = sin(tilt)
            val ct = cos(tilt)
            val sn = sin(node)
            val cn = cos(node)
            val centerY = f.height * (0.5f + 0.08f * sin(t * 0.8f + phase))
            val theta = t * speed + phase
            val tone = i.toFloat() / (orbs - 1)
            val toneBase = tone * 0.7f

            // The streak, from the orb backwards along its path.
            c.beginRibbon()
            var headX = 0f
            var headY = 0f
            var headZ = 0f
            for (k in 0..trail) {
                val back = k.toFloat() / trail
                orbit(theta - back * trailSpan, st, ct, sn, cn, radius, centerY, p)
                if (k == 0) {
                    headX = p[0]; headY = p[1]; headZ = p[2]
                }
                c.point(p[0], p[1], p[2], 0.21f * f.size * SPIRIT_WIDTH[k],
                    f.color(toneBase + back * 0.3f), 0.85f * SPIRIT_FADE[k])
            }
            c.endRibbon()

            // Sparks: each is born where the orb was a moment ago, rises and dies out.
            val life = 1.1f
            val sparkColor = f.color(toneBase + 0.15f)
            val tOverLife = t / life
            val orbOffset = i * 0.31f
            for (j in 0 until 7) {
                val raw = tOverLife + j / 7f + orbOffset
                val cycle = floor(raw)
                val age = raw - cycle
                orbit(theta - age * life * speed, st, ct, sn, cn, radius, centerY, p)
                val seed = i * 31 + j * 7 + cycle.toInt() * 101
                val dx = (hash(seed) - 0.5f) * 0.3f * age
                val dz = (hash(seed + 1) - 0.5f) * 0.3f * age
                val fade = (1f - age) * (1f - age)
                c.sprite(p[0] + dx, p[1] + age * 0.4f, p[2] + dz, 0.11f * f.size * (1f - age * 0.6f),
                    sparkColor, 0.8f * fade, sparkle = j % 2 == 0, spin = t * 3f + j)
            }

            // The orb itself: a wide halo, a star that slowly turns, a white-hot core.
            val pulse = 0.85f + 0.15f * sin(t * 6f + phase)
            val tint = f.color(toneBase)
            c.sprite(headX, headY, headZ, 0.5f * f.size * pulse, tint, 0.7f)
            c.sprite(headX, headY, headZ, 0.8f * f.size, tint, 0.35f, sparkle = true, spin = t * 1.4f + phase)
            c.sprite(headX, headY, headZ, 0.16f * f.size, mix(tint, 0xFFFFFF, 0.6f), 1f)
        }
    }

    /**
     * A point on a circle of [radius] tilted by an angle and turned by a node angle about the vertical,
     * given as their sines and cosines ([st], [ct], [sn], [cn]), which the caller works out once per orb.
     */
    private fun orbit(theta: Float, st: Float, ct: Float, sn: Float, cn: Float, radius: Float, centerY: Float, out: FloatArray) {
        val x = cos(theta) * radius
        val z0 = sin(theta) * radius
        val y = z0 * st
        val z = z0 * ct
        out[0] = x * cn - z * sn
        out[1] = centerY + y
        out[2] = x * sn + z * cn
    }

    /**
     * Digital rain: columns of glyphs falling around the body on a slowly turning cylinder. The glyphs
     * lie in the cylinder's surface, facing out, so the rain forms a ring around the player rather
     * than a wall towards the camera. Each
     * column is led by a bright, almost white glyph and trails a tail that darkens to deep green; the
     * rain moves a whole glyph at a time, like a terminal scrolling, and the glyphs in the tail keep
     * changing. Where a column reaches the ground it flashes.
     */
    fun matrix(c: AuraCanvas, f: AuraFrame) {
        val t = f.time
        val s = f.size
        val radius = 0.74f * s
        val pitch = 0.19f * s
        val glyphW = 0.14f * s
        val glyphH = 0.18f * s
        val top = f.height + 0.55f * s
        val rows = max(4, (top / pitch).toInt())
        val columns = 20
        val turn = t * 0.12f
        val headGlowColor = f.color(0.15f)
        val headGlyphColor = mix(f.color(0f), 0xFFFFFF, 0.3f)
        val landColor = f.color(0.2f)

        for (col in 0 until columns) {
            val id = col * 7
            val a = MATRIX_ANGLE_OFF[col] + turn
            val ca = cos(a)
            val sa = sin(a)
            val x = ca * radius
            val z = sa * radius
            // Along the circle, so the glyph lies in the cylinder.
            val tx = -sa
            val tz = ca
            // Rows per second, how long the tail is, and a pause below the ground before it falls again.
            val speed = MATRIX_SPEED[col]
            val length = MATRIX_LENGTH[col]
            val cycle = rows + MATRIX_CYCLE_EXTRA[col]
            val pos = t * speed + MATRIX_POS_OFF[col] * cycle
            val loop = floor(pos / cycle).toInt()
            val head = (pos - loop * cycle).toInt()
            // Where this fall comes into view: a new height every time, up to five rows below the
            // top, so the upper edge of the rain is ragged instead of one straight cut.
            val start = min((hash(id * 17 + loop * 7) * 6f).toInt(), rows - 2)

            for (k in 0 until length) {
                val row = head - k
                if (row < start || row >= rows) continue
                val y = top - (row + 0.5f) * pitch
                // The first two glyphs of a fall fade in rather than appear at full strength.
                val enter = when (row - start) { 0 -> 0.35f; 1 -> 0.7f; else -> 1f }
                // Every glyph changes now and then, each at its own pace.
                val flicker = floor(t * (1.5f + 3f * hash(id * 13 + row)) + hash(id * 31 + row * 3) * 7f).toInt()
                val glyph = (hash(col * 7919 + row * 104_729 + flicker * 31 + loop * 613) * 256f).toInt()
                if (k == 0) {
                    c.sprite(x, y, z, 0.4f * s, headGlowColor, 0.4f * enter)
                    c.glyph(x, y, z, glyphW * 1.1f, glyphH * 1.1f, tx, tz, headGlyphColor, enter, glyph)
                } else {
                    val age = k.toFloat() / length
                    c.glyph(x, y, z, glyphW, glyphH, tx, tz, f.color(0.15f + 0.85f * age), enter * (1f - age).pow(1.1f), glyph)
                }
            }

            // The head landing: a short flash on the ground at the foot of the column.
            val landed = head - rows
            if (landed in 0..2) {
                val fade = 1f - landed / 3f
                c.sprite(x, 0.05f, z, 0.4f * s, landColor, 0.6f * fade)
            }
        }
    }

    /**
     * A magic circle on the ground: two rings with turning runes between them, a hexagram spinning
     * the other way, lit points at its tips, rings of light rising off it up the body and motes
     * floating up from its edge. The whole circle breathes slowly.
     */
    fun arcaneSigil(c: AuraCanvas, f: AuraFrame) {
        val t = f.time
        val s = f.size
        val ground = 0.03f
        val breathe = 0.82f + 0.18f * sin(t * 1.8f)
        val outer = 1.15f * s

        c.flatArc(ground, outer, 0.08f * s, f.color(0f), 0.85f * breathe, segments = 72)
        c.flatArc(ground, 0.97f * s, 0.04f * s, f.color(0.3f), 0.65f * breathe, segments = 64)
        c.flatArc(ground, 0.42f * s, 0.05f * s, f.color(0.5f), 0.7f * breathe, segments = 40)

        // The runes: dashes of varying length running round between the two outer rings.
        val runes = ARCANE_RUNES
        val spinRunes = t * 0.4f
        val runeColor = f.color(0.15f)
        for (i in 0 until runes) {
            val start = spinRunes + ARCANE_RUNE_ANG[i]
            c.flatArc(ground, 1.06f * s, 0.06f * s, runeColor, 0.75f * breathe, start, ARCANE_RUNE_LEN[i], segments = 4)
        }

        // The hexagram, turning the other way, and a light at each of its six points.
        val spinStar = -t * 0.25f
        val r = 0.93f * s
        val starColor = f.color(0.4f)
        for (tri in 0 until 2) {
            for (e in 0 until 3) {
                val a0 = spinStar + tri * TAU / 6 + e * TAU / 3
                val a1 = a0 + TAU / 3
                c.flatLine(ground, cos(a0) * r, sin(a0) * r, cos(a1) * r, sin(a1) * r, 0.04f * s, starColor, 0.7f * breathe)
            }
        }
        val tipColor = f.color(0.2f)
        for (v in 0 until 6) {
            val a = spinStar + v * TAU / 6
            val twinkle = 0.6f + 0.4f * sin(t * 5f + v * 1.3f)
            c.sprite(cos(a) * r, ground + 0.06f, sin(a) * r, 0.26f * s, tipColor, 0.75f * twinkle,
                sparkle = true, spin = t + v)
        }

        // Rings of light lifting off the circle and narrowing as they climb past the head.
        for (i in 0 until 3) {
            val rise = fract(t * 0.33f + i / 3f)
            val fade = sin(rise * Math.PI.toFloat())
            c.ring(ground + rise * (f.height + 0.4f), outer * (0.95f - 0.4f * rise), 0.05f * s,
                f.color(rise * 0.6f), 0.6f * fade, segments = 56)
        }

        // Motes drifting up from the edge.
        for (m in 0 until 16) {
            val rise = fract(t * 0.22f + ARCANE_MOTE_RISE_OFF[m])
            val a = ARCANE_MOTE_ANG_OFF[m] + t * 0.3f
            val rr = outer * ARCANE_MOTE_RAD_SCALE[m]
            c.sprite(cos(a) * rr, rise * f.height * 1.15f, sin(a) * rr, 0.1f * s, f.color(0.1f + rise * 0.4f),
                0.8f * sin(rise * Math.PI.toFloat()), sparkle = m % 3 == 0, spin = t * 2f + m)
        }
    }

    /**
     * Fire licking up around the player: tongues of flame rise from a ring at the feet, sway, narrow
     * in towards the body and cool from white-hot through orange to a dark red as they climb, while
     * embers spiral up out of them. A glow of heat lies on the ground beneath.
     */
    fun inferno(c: AuraCanvas, f: AuraFrame) {
        val t = f.time
        val s = f.size
        val base = 0.52f * s

        c.flatArc(0.03f, base, 0.55f * s, f.color(0.35f), 0.3f, segments = 40)

        val columns = INFERNO_COLUMNS
        val puffs = INFERNO_PUFFS
        val turn = t * 0.12f
        for (col in 0 until columns) {
            val angle0 = INFERNO_ANGLE_STEP[col] + turn + INFERNO_ANGLE_JITTER[col]
            val rate = INFERNO_RATE[col]
            val reach = INFERNO_REACH_FACTOR[col] * f.height * 0.95f
            // Each tongue flares up and dies down on its own slow beat.
            val flare = 0.75f + 0.25f * sin(t * INFERNO_FLARE_RATE[col] + col * 2.1f)
            val angleWobble = sin(t * 2.3f + col) * 0.1f
            val tRate = t * rate
            val ageOff = INFERNO_AGE_OFF[col]
            val swayBase = t * 5f + col * 1.3f
            val swayZBase = t * 4.4f + col * 0.7f
            val puffBase = col * puffs
            val sizeBase = 0.46f * s
            for (pf in 0 until puffs) {
                val age = fract(tRate + pf.toFloat() / puffs + ageOff)
                val oneMinusAge = 1f - age
                val angle = angle0 + angleWobble * age
                val rr = base * (1f - 0.45f * age)
                val x = cos(angle) * rr + sin(swayBase + age * 6f) * 0.06f * age * s
                val z = sin(angle) * rr + cos(swayZBase + age * 5f) * 0.06f * age * s
                val y = 0.02f + age * reach * flare
                val size = sizeBase * sqrt(oneMinusAge) * INFERNO_PUFF_FACTOR[puffBase + pf]
                val alpha = smooth(0f, 0.08f, age) * oneMinusAge.pow(0.9f) * 0.9f
                c.sprite(x, y, z, size, f.color(age.pow(0.8f)), alpha)
            }
        }

        // Embers: quick sparks spiralling up out of the flames, flickering.
        for (e in 0 until 20) {
            val age = fract(t * 0.5f + INFERNO_EMBER_OFF[e])
            val a = INFERNO_EMBER_ANGLE[e] + age * 2.6f
            val rr = base * (0.8f + 0.7f * age)
            val flicker = 0.55f + 0.45f * sin(t * 22f + e * 3.7f)
            c.sprite(cos(a) * rr, age * f.height * 1.3f, sin(a) * rr, 0.1f * s, f.color(0.1f + age * 0.5f),
                0.9f * (1f - age) * flicker, sparkle = true, spin = t * 4f + e)
        }
    }

    /**
     * A small spiral galaxy around the waist: stars on two arms in a slowly wobbling, tilted disk,
     * twinkling, with a haze of dust along each arm.
     */
    fun galaxy(c: AuraCanvas, f: AuraFrame) {
        val t = f.time
        val s = f.size
        val centerY = f.height * 0.48f
        // Kept shallow: the third person camera looks down on the disk, and a steeper tilt turns it
        // edge-on whenever its raised side swings round to face the camera.
        val tilt = 0.18f + 0.07f * sin(t * 0.31f)
        val node = t * 0.18f
        val sinT = sin(tilt)
        val cosT = cos(tilt)
        val sinN = sin(node)
        val cosN = cos(node)
        val spin = t * 0.5f
        val inner = 0.42f * s
        val reach = 1.0f * s
        val p = scratchP

        val points = GALAXY_RIBBON_POINTS
        for (arm in 0 until 2) {
            c.beginRibbon()
            val armPi = arm * Math.PI.toFloat()
            for (i in 0..points) {
                val k = i.toFloat() / points
                val rr = inner + reach * k
                disk(rr, armPi + k * 3.2f + spin, 0f, sinT, cosT, sinN, cosN, centerY, p)
                c.point(p[0], p[1], p[2], 0.32f * s * (1f - 0.5f * k), f.color(k), GALAXY_RIBBON_ALPHA[i])
            }
            c.endRibbon()
        }

        for (st in 0 until GALAXY_STARS) {
            val k = GALAXY_K[st]
            val rr = inner + reach * k
            // A small wobble of its own, so the stars do not move as one rigid plate.
            val wobble = sin(t * GALAXY_WOBBLE_RATE[st] + st) * 0.05f
            val angle = GALAXY_ARM_BASE[st] + GALAXY_ANGLE_JITTER[st] + spin + wobble
            val lift = GALAXY_LIFT_BASE[st] * s * GALAXY_LIFT_TAPER[st]
            disk(rr, angle, lift, sinT, cosT, sinN, cosN, centerY, p)
            val big = GALAXY_BIG[st]
            val twinkle = 0.55f + 0.45f * sin(t * GALAXY_TWINKLE_RATE[st] + st * 1.7f)
            val size = GALAXY_SIZE_BASE[st] * s
            c.sprite(p[0], p[1], p[2], size * (0.8f + 0.2f * twinkle), f.color(k), 0.9f * twinkle,
                sparkle = big, spin = t * 0.7f + st)
        }
    }

    /**
     * A point at [radius] and [angle] in the tilted galaxy disk, [lift] above its plane. The tilt and
     * node come as their sines and cosines, worked out once per frame by the caller.
     */
    private fun disk(radius: Float, angle: Float, lift: Float, sinT: Float, cosT: Float, sinN: Float, cosN: Float,
                     centerY: Float, out: FloatArray) {
        val x = cos(angle) * radius
        val z0 = sin(angle) * radius
        val y = z0 * sinT + lift * cosT
        val z = z0 * cosT - lift * sinT
        out[0] = x * cosN - z * sinN
        out[1] = centerY + y
        out[2] = x * sinN + z * cosN
    }

    /**
     * Fireflies drifting around the player on lazy, never-repeating paths, each blinking on its own
     * rhythm and leaving a short faint streak behind.
     */
    fun fireflies(c: AuraCanvas, f: AuraFrame) {
        val t = f.time
        val s = f.size
        val h = f.height
        val p = scratchP
        for (i in 0 until FIREFLIES) {
            val blink = smooth(-0.3f, 0.9f, sin(t * FIREFLY_BLINK_RATE[i] + FIREFLY_BLINK_PHASE[i]))
            val glow = 0.12f + 0.88f * blink
            val flyColor = f.color(FIREFLY_TONE[i])
            c.beginRibbon()
            var headX = 0f
            var headY = 0f
            var headZ = 0f
            for (k in 0..10) {
                firefly(i, t - k * 0.07f, s, h, p)
                if (k == 0) {
                    headX = p[0]; headY = p[1]; headZ = p[2]
                }
                val fade = 1f - k / 10f
                c.point(p[0], p[1], p[2], 0.05f * s * fade, flyColor, 0.5f * glow * fade * fade)
            }
            c.endRibbon()
            c.sprite(headX, headY, headZ, 0.34f * s * (0.6f + 0.4f * blink), flyColor, 0.8f * glow)
            c.sprite(headX, headY, headZ, 0.07f * s, mix(flyColor, 0xFFFFFF, 0.5f), glow)
        }
    }

    private fun firefly(i: Int, t: Float, size: Float, height: Float, out: FloatArray) {
        val angle = t * FIREFLY_ANG_RATE[i] + FIREFLY_ANG_PHASE[i] +
            0.6f * sin(t * FIREFLY_SWAY_RATE[i] + FIREFLY_SWAY_PHASE[i])
        val radius = size * (0.55f + 0.55f * (0.5f + 0.5f * sin(t * FIREFLY_RAD_RATE[i] + FIREFLY_RAD_PHASE[i])))
        val rise = 0.5f + 0.5f * sin(t * FIREFLY_RISE_RATE[i] + FIREFLY_RISE_PHASE[i])
        out[0] = cos(angle) * radius
        out[1] = height * (0.08f + 0.95f * rise)
        out[2] = sin(angle) * radius
    }

    /**
     * A thundercloud over the head, slowly churning, with lightning shooting out of its belly many
     * times a second: jagged bolts with a forked branch and a wide glow, some striking the ground
     * with a flash. Every strike lights the cloud up from inside, and it flickers between strikes
     * too. Balls of plasma race around waist and ankles.
     */
    fun storm(c: AuraCanvas, f: AuraFrame) {
        val t = f.time
        val s = f.size
        val radius = 0.62f * s
        val strikes = 12f
        val strike = floor(t * strikes).toInt()
        val flash = 1f - 0.6f * fract(t * strikes)

        // The cloud, built like a real thundercloud: a flat, dark base, and on top of it billowing
        // heaps that get smaller and lighter the higher they sit. Every puff drifts slowly round
        // the middle and swells a little, so the cloud boils while keeping its shape.
        // High enough to clear the name tag, which floats half a block above the head.
        val cloudY = f.height + 0.65f + 0.35f * s
        val cloudBelly = cloudY - 0.16f * s
        val tint = f.color(0.5f)
        val baseTop = mix(0x5A6072, tint, 0.1f)
        val baseBottom = mix(0x1E2129, tint, 0.06f)
        val baseDrift = t * 0.08f
        val baseY = cloudY - 0.07f * s
        for (i in 0 until 8) {
            val a = STORM_BASE_ANG_STEP[i] + baseDrift + STORM_BASE_ANG_JITTER[i]
            val rr = STORM_BASE_RAD[i] * s
            val swell = 1f + 0.05f * sin(t * 1.1f + i * 2.3f)
            c.puff(cos(a) * rr, baseY + sin(t * 0.7f + i) * 0.015f * s, sin(a) * rr,
                STORM_BASE_W[i] * s * swell, STORM_BASE_H[i] * s * swell,
                baseTop, baseBottom, 0.92f, i)
        }
        val upperBottom = mix(0x343846, tint, 0.06f)
        for (i in 0 until 14) {
            val level = STORM_UPPER_LEVEL[i]
            val a = STORM_UPPER_ANG_OFF[i] + t * STORM_UPPER_ANG_RATE[i]
            val rr = STORM_UPPER_RAD[i] * s
            val y = cloudY + STORM_UPPER_Y_OFF[i] * s + sin(t * 0.9f + i) * 0.02f * s
            val size = STORM_UPPER_SIZE[i] * s * (1f + 0.07f * sin(t * 1.3f + i * 2.1f))
            val top = mix(STORM_UPPER_GRAY[i], tint, 0.1f)
            c.puff(cos(a) * rr, y, sin(a) * rr, size, size * 0.9f, top, mix(upperBottom, top, 0.3f * level), 0.95f, 20 + i)
        }

        val color03 = f.color(0.3f)
        // Sheet lightning: the cloud glowing from inside now and then, between the strikes.
        if (hash(strike * 5 + 1) > 0.55f) {
            val a = hash(strike * 5 + 2) * TAU
            val rr = hash(strike * 5 + 3) * 0.45f * s
            c.sprite(cos(a) * rr, cloudY, sin(a) * rr, 0.9f * s, color03, 0.45f * flash)
        }

        val xs = scratchBoltX
        val ys = scratchBoltY
        val zs = scratchBoltZ
        val bx = scratchBranchX
        val by = scratchBranchY
        val bz = scratchBranchZ
        for (arc in 0 until 3) {
            val seed = strike * 17 + arc * 5
            if (hash(seed) < 0.3f) continue
            // Out of the belly of the cloud, down past the body to the side or into the ground.
            val a0 = hash(seed + 1) * TAU
            val r0 = sqrt(hash(seed + 2)) * 0.4f * s
            val a1 = a0 + (hash(seed + 3) - 0.5f) * 1.4f
            val r1 = radius * (1.05f + 0.45f * hash(seed + 4))
            val grounded = hash(seed + 5) < 0.4f
            val y1 = if (grounded) 0.02f else (0.15f + 0.5f * hash(seed + 8)) * f.height
            val x0 = cos(a0) * r0; val z0 = sin(a0) * r0
            val x1 = cos(a1) * r1; val z1 = sin(a1) * r1
            for (k in 0 until STORM_BOLT_POINTS) {
                val m = k / 16f
                val jitter = 0.2f * s * STORM_BOLT_JITTER[k]
                xs[k] = x0 + (x1 - x0) * m + (hash(seed * 31 + k * 3) - 0.5f) * jitter
                ys[k] = cloudBelly + (y1 - cloudBelly) * m + (hash(seed * 31 + k * 3 + 1) - 0.5f) * jitter * 0.6f
                zs[k] = z0 + (z1 - z0) * m + (hash(seed * 31 + k * 3 + 2) - 0.5f) * jitter
            }
            val boltColor = f.color(0.15f + 0.5f * hash(seed + 6))
            bolt(c, xs, ys, zs, 0, STORM_BOLT_POINTS, 0.22f * s, boltColor, 0.28f * flash)
            bolt(c, xs, ys, zs, 0, STORM_BOLT_POINTS, 0.05f * s, mix(boltColor, 0xFFFFFF, 0.6f), flash)

            // The cloud lit up where the bolt leaves it, and a flash where it lands.
            c.sprite(x0, cloudBelly + 0.08f * s, z0, 1.0f * s, boltColor, 0.55f * flash)
            c.sprite(xs[16], ys[16], zs[16], (if (grounded) 0.55f else 0.35f) * s, boltColor, 0.75f * flash)
            if (grounded) {
                c.sprite(xs[16], ys[16] + 0.03f, zs[16], 0.6f * s, mix(boltColor, 0xFFFFFF, 0.5f), 0.6f * flash,
                    sparkle = true, spin = hash(seed + 9) * TAU)
            }

            // A fork off the middle of the bolt, reaching outwards and down.
            val from = 5 + (hash(seed + 7) * 6).toInt()
            bx[0] = xs[from]; by[0] = ys[from]; bz[0] = zs[from]
            val out = 1f / max(0.001f, sqrt(xs[from] * xs[from] + zs[from] * zs[from]))
            val outX = xs[from] * out * 0.07f * s
            val outZ = zs[from] * out * 0.07f * s
            for (k in 1 until 6) {
                bx[k] = bx[k - 1] + outX + (hash(seed * 7 + k) - 0.5f) * 0.12f * s
                by[k] = by[k - 1] - (0.04f + 0.1f * hash(seed * 7 + k + 20)) * s
                bz[k] = bz[k - 1] + outZ + (hash(seed * 7 + k + 40) - 0.5f) * 0.12f * s
            }
            bolt(c, bx, by, bz, 0, 6, 0.03f * s, mix(boltColor, 0xFFFFFF, 0.4f), 0.8f * flash)
        }

        // Plasma racing round the waist and the ankles in opposite directions.
        val plasmaColor = f.color(0.6f)
        for (band in 0 until 2) {
            val y = if (band == 0) f.height * 0.55f else 0.2f
            val dir = if (band == 0) 1f else -1f
            for (j in 0 until 2) {
                val a = dir * t * 4.5f + j * Math.PI.toFloat() + band
                c.beginRibbon()
                var headX = 0f
                var headY = 0f
                var headZ = 0f
                for (k in 0..12) {
                    val back = k / 12f
                    val aa = a - dir * back * 1.4f
                    val px = cos(aa) * radius * 1.15f
                    val py = y + sin(aa * 3f) * 0.05f
                    val pz = sin(aa) * radius * 1.15f
                    if (k == 0) {
                        headX = px; headY = py; headZ = pz
                    }
                    c.point(px, py, pz, 0.1f * s * (1f - back), plasmaColor, 0.7f * (1f - back))
                }
                c.endRibbon()
                c.sprite(headX, headY, headZ, 0.3f * s, plasmaColor, 0.8f, sparkle = true, spin = t * 6f)
            }
        }

        // Static: tiny sparks that snap in and out around the body.
        val staticColor = mix(color03, 0xFFFFFF, 0.5f)
        for (m in 0 until 10) {
            val seed = strike * 23 + m * 3
            if (hash(seed) < 0.45f) continue
            val a = hash(seed + 1) * TAU
            val rr = radius * (0.9f + 0.5f * hash(seed + 2))
            c.sprite(cos(a) * rr, hash(seed + 3) * f.height, sin(a) * rr, 0.12f * s, staticColor,
                flash, sparkle = true, spin = hash(seed + 4) * TAU)
        }
    }

    private fun bolt(c: AuraCanvas, xs: FloatArray, ys: FloatArray, zs: FloatArray, from: Int, to: Int,
                     width: Float, rgb: Int, alpha: Float) {
        c.beginRibbon()
        val len = to - from
        val table = when {
            from == 0 && len == 17 -> BOLT_WIDTH_17
            from == 0 && len == 6 -> BOLT_WIDTH_6
            else -> null
        }
        if (table != null) {
            for (k in 0 until len) {
                c.point(xs[k], ys[k], zs[k], width * table[k], rgb, alpha)
            }
        } else {
            for (k in from until to) {
                val m = (k - from).toFloat() / (len - 1)
                c.point(xs[k], ys[k], zs[k], width * (0.6f + 0.4f * sin(m * Math.PI.toFloat())), rgb, alpha)
            }
        }
        c.endRibbon()
    }

    /** A well-mixed pseudo-random number in 0..1 for an integer, the same every frame. */
    fun hash(n: Int): Float {
        var x = n * 0x27d4eb2d + 0x165667b1
        x = (x xor (x ushr 15)) * 0x2c1b3c6d
        x = (x xor (x ushr 12)) * 0x297a2d39
        x = x xor (x ushr 15)
        return (x ushr 8) / 16_777_216f
    }

    private fun fract(x: Float): Float = x - floor(x)

    private fun smooth(edge0: Float, edge1: Float, x: Float): Float {
        val k = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return k * k * (3f - 2f * k)
    }

    /** [a] moved towards [b] by [k], per channel. */
    fun mix(a: Int, b: Int, k: Float): Int {
        val r = ((a shr 16) and 0xFF) + ((((b shr 16) and 0xFF) - ((a shr 16) and 0xFF)) * k).toInt()
        val g = ((a shr 8) and 0xFF) + ((((b shr 8) and 0xFF) - ((a shr 8) and 0xFF)) * k).toInt()
        val bl = (a and 0xFF) + (((b and 0xFF) - (a and 0xFF)) * k).toInt()
        return (r shl 16) or (g shl 8) or bl
    }
}
