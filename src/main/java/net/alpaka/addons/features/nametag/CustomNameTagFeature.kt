package net.alpaka.addons.features.nametag

import com.mojang.blaze3d.vertex.PoseStack
import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.config.AlpakaConfig
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.entity.state.AvatarRenderState
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import net.minecraft.util.ARGB
import net.minecraft.util.FormattedCharSequence
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Draws the local player's own name tag, with animated color and motion effects, in place of the
 * vanilla one.
 *
 * ### What vanilla does, and what this changes
 *
 * Vanilla never shows a player their own name tag: `LivingEntityRenderer.shouldShowName` rejects the
 * camera entity outright, so in third person the model above the camera is nameless. This feature
 * answers that check with "yes" for the local player (see [shouldForceShowName]), and then takes over
 * the drawing itself in `AvatarRenderer.submitNameDisplay` (see [submit]) so the text can be colored
 * and moved letter by letter - something the single-string vanilla path cannot do.
 *
 * Only the *own* tag is touched. Other players' tags go through vanilla untouched, and nothing here
 * is sent anywhere: the effect exists purely in this client's frame buffer, which is what keeps it
 * on the right side of Hypixel's rules - it is a cosmetic, like a cape mod.
 *
 * ### Why the world-extraction flag exists
 *
 * The very same render state object is filled for the world *and* for every GUI preview of the
 * player - the inventory screen's avatar and this mod's HUD model both call `createRenderState` on
 * the same renderer. Forcing the name on everywhere would put a name tag on the inventory preview.
 * `EntityRenderDispatcher.extractEntity` is the one entry point the world uses and the previews do
 * not, so the override is armed only while that method is running.
 */
object CustomNameTagFeature {

    // Custom draws Name Tag Color as its picker sets it: one color, a gradient or a rainbow.
    const val COLOR_VANILLA = 0
    const val COLOR_GRADIENT = 1
    const val COLOR_PULSE = 2

    const val MOTION_NONE = 0
    const val MOTION_WAVE = 1
    const val MOTION_BOUNCE = 2
    const val MOTION_SHAKE = 3

    /** Names for the config slider, indexed by the COLOR_* constants. */
    @JvmField
    val COLOR_MODE_NAMES = arrayOf("Vanilla", "Custom", "Pulse")

    /** Names for the config slider, indexed by the MOTION_* constants. */
    @JvmField
    val MOTION_MODE_NAMES = arrayOf("None", "Wave", "Bounce", "Shake")

    /** Vanilla's `EntityRenderer.NAMETAG_SCALE`: world units per text pixel. */
    private const val NAMETAG_SCALE = 0.025f

    /** Vanilla lifts the tag half a block above the attachment point. */
    private const val ATTACHMENT_LIFT = 0.5

    /** The faint color 26.2's own name tags use for the see-through and sneaking passes: white at alpha 0x80. */
    private const val SEE_THROUGH_COLOR = 0x80FFFFFF.toInt()

    /**
     * The color of the full pass: white, and just short of opaque. 26.3 draws opaque world text
     * with no background of its own in the solid phase, ahead of every backdrop, which then lay
     * over the letters and dimmed them. Text that is not quite opaque stays in the text phase,
     * where the order buckets decide, so the letters go on top of the backdrop.
     */
    private const val FULL_COLOR = 0xFEFFFFFF.toInt()

    /** The frame's alpha where it shows through walls; at full strength it outshone the tag itself. */
    private const val FRAME_SEE_THROUGH_ALPHA = 0x40

    /** Height of a text row in text pixels, which is also the backdrop height vanilla draws. */
    private const val ROW_HEIGHT = 9f

    /** Vanilla lifts the name 1.15 rows above a below-name score line. */
    private const val SCORE_LINE_SPACING = 1.15f

    /** Vanilla pads the backdrop one pixel around the text. */
    private const val BACKDROP_PAD = 1f

    /** Thickness of the chroma frame around the backdrop, in text pixels. */
    private const val FRAME_THICKNESS = 0.6f

    /** How many flat segments the frame's top and bottom bars are cut into to show the hue sweep. */
    private const val FRAME_SEGMENTS = 16

    /**
     * True while `EntityRenderDispatcher.extractEntity` is running for an `Avatar`, i.e. while the
     * state being filled belongs to an avatar the world is about to draw rather than to a GUI preview.
     *
     * The player scale feature reads this too, for the same reason: it must not stretch the
     * inventory preview.
     */
    @JvmStatic
    var extractingWorldEntity: Boolean = false

    @JvmStatic
    fun isEnabled(): Boolean = AlpakaConfig.instance.customNameTagEnabled

    /**
     * Whether the vanilla "should this entity show its name" check must be overridden to true.
     *
     * Only for the local player, only while the world is extracting them, and only when vanilla
     * would otherwise draw names at all: names are hidden with F1, the player is not drawn in first
     * person, and an invisible or spectating player has no body for a tag to float over.
     */
    @JvmStatic
    fun shouldForceShowName(entity: Entity): Boolean {
        if (!isEnabled() || !extractingWorldEntity) return false
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return false
        if (entity !== player) return false
        if (Minecraft.getInstance().gui.hud.isHidden()) return false
        if (mc.options.cameraType.isFirstPerson) return false
        return !player.isSpectator && !player.isInvisible
    }

    /**
     * Whether a render state describes the local player.
     *
     * Compared by entity id, which `AvatarRenderer.extractRenderState` copies into the state.
     * The state object cannot be compared by identity: one instance is reused for every player the
     * renderer draws.
     */
    @JvmStatic
    fun isLocalPlayerState(state: AvatarRenderState): Boolean {
        val player = Minecraft.getInstance().player ?: return false
        return state.id == player.id
    }

    /** One glyph of the tag, with its width measured once. */
    private class Glyph(val codepoint: Int, val style: Style, val width: Int) {
        val sequence: FormattedCharSequence = FormattedCharSequence.codepoint(codepoint, style)
        var ownName: Boolean = false
    }

    private val frameSegmentRgb = IntArray(FRAME_SEGMENTS + 2)

    @JvmStatic
    fun reset() {
        cachedText = null
        cachedPlayerName = null
        cachedFont = null
        cachedGeneration = -1
        cachedGlyphs = emptyList()
        cachedWidth = 0
    }

    /**
     * Draws the tag. Replaces vanilla's `submitNameDisplay` for the local player.
     *
     * The transform is vanilla's exactly - attachment point, half a block up, billboarded to the
     * camera, scaled to [NAMETAG_SCALE] with the y axis flipped so text reads downwards - so with
     * every effect switched off the tag sits precisely where vanilla would have put it.
     */
    @JvmStatic
    fun submit(state: AvatarRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        val attachment = state.nameTagAttachment ?: return
        val text = state.nameTag ?: return

        val mc = Minecraft.getInstance()
        val font = mc.font
        val cfg = AlpakaConfig.instance

        val glyphs = glyphsFor(text, font, mc.player?.gameProfile?.name)
        if (glyphs.isEmpty()) return

        val totalWidth = cachedWidth
        val time = animationTime(cfg.nameTagAnimationSpeed)

        poseStack.pushPose()
        // The line a scoreboard can put below the name (health on some servers), as vanilla's
        // EntityRenderer.submitNameDisplay draws it: in vanilla's own tag at the anchor, the name
        // lifted above it: by vanilla's row and a bit, more for a tag scaled up, so the two do not overlap.
        state.scoreText?.let { score ->
            collector.submitNameTag(poseStack, attachment, 0, score, !state.isDiscrete, state.lightCoords, camera)
            poseStack.translate(0f, ROW_HEIGHT * SCORE_LINE_SPACING * NAMETAG_SCALE * max(1f, cfg.nameTagScale), 0f)
        }

        poseStack.pushPose()
        poseStack.translate(attachment.x, attachment.y + ATTACHMENT_LIFT + cfg.nameTagHeightOffset, attachment.z)
        poseStack.rotate(camera.orientation)
        val scale = NAMETAG_SCALE * cfg.nameTagScale
        poseStack.scale(scale, -scale, scale)

        if (cfg.nameTagMotionMode == MOTION_BOUNCE) {
            poseStack.translate(0f, bounceOffset(time), 0f)
        }

        val x0 = -totalWidth / 2f
        val light = state.lightCoords
        // As vanilla's full pass: never darker than a light level of 2, so the tag reads at night.
        val fullLight = net.minecraft.util.LightCoordsUtil.lightCoordsWithEmission(light, 2)

        // Vanilla's pairing: a faint pass that is drawn through walls, and the full one that is
        // not. Sneaking ("discrete") keeps only the faint pass, and stops it seeing through walls.
        val fullyVisible = !state.isDiscrete

        submitBackdrop(poseStack, collector, cfg, x0, totalWidth.toFloat(), light, time, fullyVisible)

        // The letters go into a later order bucket than the backdrop, the split vanilla's text
        // displays use: within one bucket the backdrop would be drawn over them. See FULL_COLOR
        // for why the full pass must not count as opaque.
        val textOut = collector.order(1)
        val faintMode = if (fullyVisible) Font.DisplayMode.SEE_THROUGH else Font.DisplayMode.NORMAL
        val count = glyphs.size
        val motionMode = cfg.nameTagMotionMode
        var x = x0
        for (index in 0 until count) {
            val glyph = glyphs[index]
            val effectRgb = effectColor(cfg, glyph, index, count, time)
            val sequence = if (effectRgb == null) glyph.sequence
                else FormattedCharSequence.codepoint(glyph.codepoint, glyph.style.withColor(effectRgb))

            var dx = 0f
            var dy = 0f
            when (motionMode) {
                MOTION_WAVE -> dy = waveOffset(time, index)
                MOTION_SHAKE -> {
                    dx = shakeOffset(time, index, 37.0, 13.0)
                    dy = shakeOffset(time, index, 29.0, 7.0)
                }
            }

            if (dx != 0f || dy != 0f) {
                poseStack.pushPose()
                poseStack.translate(dx, dy, 0f)
            }

            textOut.submitText(poseStack, x, 0f, sequence, false, faintMode, light, SEE_THROUGH_COLOR, 0, 0)
            if (fullyVisible) {
                val outline = if (cfg.nameTagOutlineEnabled) outlineColor(effectRgb) else 0
                // The outline pass has no shadow of its own, so the two are exclusive.
                val shadow = cfg.nameTagShadowEnabled && outline == 0
                textOut.submitText(poseStack, x, 0f, sequence, shadow, Font.DisplayMode.NORMAL, fullLight, FULL_COLOR, 0, outline)
            }

            if (dx != 0f || dy != 0f) {
                poseStack.popPose()
            }

            x += glyph.width
        }

        poseStack.popPose()
        poseStack.popPose()
    }

    /** The tag [cachedGlyphs] were made from, and what else they depend on. Render thread only. */
    private var cachedText: Component? = null
    private var cachedPlayerName: String? = null
    private var cachedFont: Font? = null
    private var cachedGeneration = -1
    private var cachedGlyphs: List<Glyph> = emptyList()
    private var cachedWidth = 0

    /**
     * The tag's glyphs, with the own name marked, kept from frame to frame while the tag reads the
     * same: splitting and measuring it allocated a list and an object per letter every frame.
     *
     * Compared by value, not by object: vanilla builds the player's display name anew each frame
     * (Player.getDisplayName), so the same object never comes back. A new font or resource reload
     * (AlpakaStyle.fontGeneration) measures again.
     */
    private fun glyphsFor(text: Component, font: Font, playerName: String?): List<Glyph> {
        val generation = AlpakaStyle.fontGeneration
        if (font !== cachedFont || generation != cachedGeneration || playerName != cachedPlayerName || text != cachedText) {
            val glyphs = collectGlyphs(text, font)
            markOwnName(glyphs, playerName)
            cachedText = text
            cachedPlayerName = playerName
            cachedFont = font
            cachedGeneration = generation
            cachedGlyphs = glyphs
            cachedWidth = glyphs.sumOf { it.width }
        }
        return cachedGlyphs
    }

    /** Splits the tag into glyphs in visual order, keeping each one's style. */
    private fun collectGlyphs(text: Component, font: Font): List<Glyph> {
        val out = ArrayList<Glyph>()
        text.visualOrderText.accept { _, style, codepoint ->
            val sequence = FormattedCharSequence.codepoint(codepoint, style)
            out.add(Glyph(codepoint, style, font.width(sequence)))
            true
        }
        return out
    }

    /**
     * Marks the glyphs that spell the player's own name.
     *
     * On Hypixel the tag is `[MVP+] Name`, rank prefix and all. Unless the whole tag is opted in,
     * the effects are applied to the name only and the rank keeps the color Hypixel gave it - a
     * rainbow over "[MVP+]" reads as a fake rank rather than a decoration. When the name cannot be
     * found in the tag at all, everything counts as the name rather than nothing.
     */
    private fun markOwnName(glyphs: List<Glyph>, playerName: String?) {
        var start = -1
        var end = -1
        if (!playerName.isNullOrEmpty()) {
            val plain = StringBuilder()
            for (glyph in glyphs) plain.appendCodePoint(glyph.codepoint)
            val at = plain.indexOf(playerName)
            if (at >= 0) {
                start = plain.codePointCount(0, at)
                end = start + playerName.codePointCount(0, playerName.length)
            }
        }
        for ((index, glyph) in glyphs.withIndex()) {
            glyph.ownName = start < 0 || (index >= start && index < end)
        }
    }

    /**
     * The effect color for one glyph as RGB, or null to leave the glyph's own color alone.
     *
     * Returned as a plain RGB value because it goes into the glyph's [Style]; the alpha each pass
     * needs comes from the color argument of the text submission, as in vanilla.
     */
    private fun effectColor(cfg: AlpakaConfig, glyph: Glyph, index: Int, count: Int, time: Double): Int? {
        if (!glyph.ownName && !cfg.nameTagColorWholeTag) return null
        val position = if (count > 1) index.toFloat() / (count - 1) else 0f
        return when (cfg.nameTagColorEffect) {
            COLOR_GRADIENT -> {
                val chroma = cfg.nameTagChroma
                // With Chroma, a rainbow across the letters, drifting sideways over time.
                if (chroma != null && chroma.enabled) return chroma.rgbNow(index.toDouble())
                if (!cfg.nameTagGradient) return cfg.nameTagGradientStart and 0xFFFFFF
                // The two colors swap ends slowly, so the gradient appears to flow along the tag.
                val mix = 0.5f + 0.5f * sin(time * 1.5 + position * Math.PI).toFloat()
                lerpRgb(cfg.nameTagGradientStart, cfg.nameTagGradientEnd, mix)
            }
            COLOR_PULSE -> {
                val base = glyph.style.color?.value ?: 0xFFFFFF
                val brightness = 0.55f + 0.45f * (0.5f + 0.5f * sin(time * 3.0).toFloat())
                scaleRgb(base, brightness)
            }
            else -> null
        }
    }

    /** A darker shade of the glyph color for the outline, or plain black for a vanilla glyph. */
    private fun outlineColor(effectRgb: Int?): Int {
        if (effectRgb == null) return 0xFF000000.toInt()
        return ARGB.color(255, scaleRgb(effectRgb, 0.22f))
    }

    /**
     * The backdrop behind the text, and the chroma frame around it.
     *
     * Vanilla draws its backdrop through the font's background color, one quad from a pixel before
     * the text to a pixel after it. Doing it here instead means the letters can be submitted one at a
     * time without each dragging its own little box along, and leaves room for the frame, whose
     * colors sweep along its length.
     */
    private fun submitBackdrop(
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
        cfg: AlpakaConfig,
        x0: Float,
        width: Float,
        light: Int,
        time: Double,
        seeThrough: Boolean,
    ) {
        val backdropAlpha = if (!cfg.nameTagBackgroundEnabled) 0
            else (cfg.nameTagBackgroundOpacity / 100f * 255f).toInt().coerceIn(0, 255)
        val frame = cfg.nameTagChromaBorderEnabled
        if (backdropAlpha == 0 && !frame) return

        // Vanilla's backdrop runs from a pixel before the text to the end of its advance, which
        // already includes the trailing pixel.
        val left = x0 - BACKDROP_PAD
        val right = x0 + width
        val top = -BACKDROP_PAD
        val bottom = ROW_HEIGHT

        // The backdrop goes in once, where the tag is in plain view. 26.3 draws everything that
        // shows through walls in a pass of its own after the rest, so a see-through backdrop lay
        // over the full letters and dimmed them; through a wall the tag is its faint letters and
        // frame now, without the box. The frame goes in twice, at full strength where the tag is
        // in plain view and faintly through walls: the faint copy over the full one changes nothing.
        if (backdropAlpha > 0) {
            collector.submitTextBackground(poseStack, left, top, right, bottom, ARGB.color(backdropAlpha, 0),
                Font.DisplayMode.NORMAL, light)
        }
        if (frame) {
            // Compute segment hues once and share across SEE_THROUGH and NORMAL passes.
            for (i in 0 until FRAME_SEGMENTS) {
                frameSegmentRgb[i] = frameColor(time, (i + 0.5f) / FRAME_SEGMENTS)
            }
            frameSegmentRgb[FRAME_SEGMENTS] = frameColor(time, 0f)
            frameSegmentRgb[FRAME_SEGMENTS + 1] = frameColor(time, 1f)
            if (seeThrough) {
                submitFrame(poseStack, collector, left, right, top, bottom, light, FRAME_SEE_THROUGH_ALPHA, Font.DisplayMode.SEE_THROUGH)
            }
            submitFrame(poseStack, collector, left, right, top, bottom, light, 255, Font.DisplayMode.NORMAL)
        }
    }

    /**
     * The chroma frame as four bars. 26.3 draws text backgrounds only as flat-colored rectangles, so
     * the top and bottom bars are cut into short segments that step through the hues along x.
     */
    private fun submitFrame(
        poseStack: PoseStack, collector: SubmitNodeCollector,
        left: Float, right: Float, top: Float, bottom: Float, light: Int, alpha: Int,
        mode: Font.DisplayMode,
    ) {
        val t = FRAME_THICKNESS
        // Hue runs along x, so the four sides meet in matching colors at the corners.
        val x0 = left - t
        val x1 = right + t
        for (i in 0 until FRAME_SEGMENTS) {
            val a = x0 + (x1 - x0) * i / FRAME_SEGMENTS
            val b = x0 + (x1 - x0) * (i + 1) / FRAME_SEGMENTS
            val color = ARGB.color(alpha, frameSegmentRgb[i])
            collector.submitTextBackground(poseStack, a, top - t, b, top, color, mode, light)
            collector.submitTextBackground(poseStack, a, bottom, b, bottom + t, color, mode, light)
        }
        // Left and right bars, each a single color.
        collector.submitTextBackground(poseStack, x0, top, left, bottom, ARGB.color(alpha, frameSegmentRgb[FRAME_SEGMENTS]), mode, light)
        collector.submitTextBackground(poseStack, right, top, x1, bottom, ARGB.color(alpha, frameSegmentRgb[FRAME_SEGMENTS + 1]), mode, light)
    }

    /** The frame's color at a position along its width, 0 being the left end and 1 the right. */
    private fun frameColor(time: Double, position: Float): Int =
        ARGB.color(255, Mth.hsvToRgb(fract(time * 0.2 + position * 0.5).toFloat(), 0.9f, 1.0f))

    /** Letters ride a sine wave, each a little behind the one before it. */
    private fun waveOffset(time: Double, index: Int): Float =
        (sin(time * 5.0 + index * 0.55) * 1.6).toFloat()

    /** The whole tag hops: a rectified sine, so it lifts and lands rather than sinking below its line. */
    private fun bounceOffset(time: Double): Float =
        (-abs(sin(time * 3.0)) * 2.5).toFloat()

    /** A small jitter that differs per letter; two incommensurate frequencies keep it from looping visibly. */
    private fun shakeOffset(time: Double, index: Int, frequency: Double, spread: Double): Float =
        (cos(time * frequency + index * spread) * 0.45).toFloat()

    /**
     * Seconds of animation elapsed, scaled by the speed setting.
     *
     * Wrapped hourly so the value stays small enough for float trigonometry; the wrap is a single
     * phase jump an hour apart, which nobody will be watching for.
     */
    private fun animationTime(speed: Float): Double =
        (System.currentTimeMillis() % 3_600_000L) / 1000.0 * speed

    private fun fract(value: Double): Double = value - Math.floor(value)

    /** Plain RGB, no alpha byte: these values go into text styles, which carry color only. */
    private const val RGB_MASK = 0xFFFFFF

    private fun lerpRgb(from: Int, to: Int, mix: Float): Int {
        val r = Mth.lerp(mix, ARGB.red(from).toFloat(), ARGB.red(to).toFloat()).toInt()
        val g = Mth.lerp(mix, ARGB.green(from).toFloat(), ARGB.green(to).toFloat()).toInt()
        val b = Mth.lerp(mix, ARGB.blue(from).toFloat(), ARGB.blue(to).toFloat()).toInt()
        return ARGB.color(r, g, b) and RGB_MASK
    }

    private fun scaleRgb(rgb: Int, factor: Float): Int {
        val r = (ARGB.red(rgb) * factor).toInt().coerceIn(0, 255)
        val g = (ARGB.green(rgb) * factor).toInt().coerceIn(0, 255)
        val b = (ARGB.blue(rgb) * factor).toInt().coerceIn(0, 255)
        return ARGB.color(r, g, b) and RGB_MASK
    }
}
