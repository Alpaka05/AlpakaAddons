package net.alpaka.addons.features.rpghud

import java.util.Locale
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import net.alpaka.addons.client.gui.AlpakaGuiElementSink
import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.GradientRoundedRectRenderState
import net.alpaka.addons.client.gui.HudPanel
import net.alpaka.addons.client.gui.ModernGuiUtils
import net.alpaka.addons.client.hud.HudEditorScreen
import net.alpaka.addons.config.AlpakaConfig
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import org.joml.Matrix3x2f

/**
 * Draws the RPG HUD's bars and chips: experience and mana side by side, health under them at full
 * width, the chips over them. The block around the hotbar they dock onto is [RpgCluster]'s.
 *
 * A bar is a dark capsule with a gradient fill and one number, the current value, in the middle;
 * nothing else is written inside it, so the number always has its place to itself. The number is
 * small on purpose: the fill says how things stand at a glance, the number is for a closer look.
 * The fill is laid out in screen pixels rather than GUI pixels, which at GUI scale 3 gives it three
 * times as many steps to move through - that is what makes regeneration look like flow instead of
 * a march.
 */
object RpgHudRenderer {

    private const val TRACK = 0xD1160E0B.toInt()
    private const val TRACK_EDGE = 0x1FFFFFFF
    private const val HIGHLIGHT = 0x4DFFFFFF
    private const val TRAIL_HEALTH = 0xB3F3C9B8.toInt()
    private const val TRAIL_MANA = 0xB3BFE0F6.toInt()
    private const val GOLD = 0xFFF2BD3A.toInt()
    private const val VIOLET = 0xFFA866F0.toInt()
    private const val LOW_EDGE = 0xFF5A5A
    private const val NUMBER = 0xFFF2EBE4.toInt()
    private const val NUMBER_STALE = 0xFF9A9088.toInt()
    private const val NUMBER_DENIED = 0xFFFF9C9C.toInt()
    private const val OUTLINE = 0xC71A0E0A.toInt()
    /** A mount's jump charge takes the experience bar's place, as it does in vanilla. */
    private const val JUMP = 0xFFE9E1D6.toInt()
    private const val TRAIL_XP = 0xB3DDF2B8.toInt()

    /** The numbers are drawn at about this share of the font's size. */
    private const val NUMBER_SCALE = 0.75f
    private const val CHIP_BACK = 0xD1160E0B.toInt()

    /** The pulse starts below this share of the maximum and only stops above the second one. */
    private const val LOW_ON = 0.25f
    private const val LOW_OFF = 0.30f
    private const val PULSE_MS = 1100.0

    private const val SAMPLE_HEALTH = 9_734
    private const val SAMPLE_MAX_HEALTH = 12_480
    private const val SAMPLE_MANA = 2_100
    private const val SAMPLE_MAX_MANA = 2_436
    private const val SAMPLE_LEVEL = 86
    private const val SAMPLE_XP = 0.62f

    private val healthMotion = BarMotion()
    private val shieldMotion = BarMotion()
    private val manaMotion = BarMotion()
    private val xpMotion = BarMotion()
    private var xpLevel = -1
    private var xpJumping = false
    private var low = false

    private val healthNumber = NumberText()
    private val manaNumber = NumberText()
    private val levelNumber = NumberText()

    /** Called every frame from the HUD hook. */
    @JvmStatic
    fun render(graphics: GuiGraphicsExtractor) {
        if (!RpgHud.active()) return
        val mc = Minecraft.getInstance()
        if (mc.gui.hud.isHidden()) return
        // Under an open menu too, as the hotbar, the hearts and the action bar all this stands in
        // for are.
        RpgCluster.draw(graphics)
        // The bars are the editor's element, which draws them itself.
        if (mc.gui.screen() is HudEditorScreen) return
        val placement = RpgHudElement.visiblePlacement(mc.window.guiScaledWidth, mc.window.guiScaledHeight)
        draw(graphics, placement.anchorX, placement.anchorY, RpgHud.scale(), sample = false)
    }

    /**
     * Draws the HUD with its top left corner at ([x], [y]). [sample] is the HUD editor outside
     * SkyBlock, where there is no action bar to show and the element would otherwise be empty.
     */
    fun draw(graphics: GuiGraphicsExtractor, x: Int, y: Int, scale: Float, sample: Boolean) {
        val mc = Minecraft.getInstance()
        val font = mc.font ?: return
        val player = mc.player
        val cfg = AlpakaConfig.instance
        val smooth = cfg.smoothOn(cfg.rpgHudSmoothFont)
        val motion = !cfg.rpgHudReduceMotion && !sample
        val now = System.currentTimeMillis()

        // What each bar shows this frame.
        val share = if (player != null && player.maxHealth > 0f) (player.health / player.maxHealth).coerceIn(0f, 1f) else 1f
        val model = RpgHud.health
        var red: Float
        var shield = 0f
        var above = 0f
        var healthText: Component? = null
        var healthStale = false
        when {
            sample -> {
                red = SAMPLE_HEALTH.toFloat() / SAMPLE_MAX_HEALTH
                healthText = healthNumber.of(SAMPLE_HEALTH.toLong(), false, smooth)
            }
            RpgHud.rift && player != null -> {
                // The Rift counts in hearts, and the hearts are the real health there.
                red = share
                healthText = healthNumber.of((player.health * 5).roundToInt().toLong(), true, smooth)
            }
            !model.known -> red = share
            now - RpgHud.healthAtMs > RpgHud.STALE_MS -> {
                // No health in the action bar (a race): the hearts' share of the last known maximum.
                red = share
                healthStale = true
                healthText = healthNumber.of(model.barHealth.toLong(), false, smooth)
            }
            else -> {
                val total = model.health.toFloat() / model.max
                if (RpgHud.absorbing) {
                    // The hearts hold the health under the shield; the number holds both.
                    red = minOf(share, total)
                    shield = minOf(total, 1f)
                    above = ((model.health - model.max).toFloat() / model.max).coerceIn(0f, 1f)
                } else {
                    red = minOf(total, 1f)
                }
                healthText = healthNumber.of(model.barHealth.toLong(), false, smooth)
            }
        }
        if (RpgHud.healthSnap) {
            RpgHud.healthSnap = false
            healthMotion.snap(red, now)
            shieldMotion.snap(shield, now)
        }
        healthMotion.update(red, now, motion)
        shieldMotion.update(shield, now, motion)
        val total = maxOf(red, shield) + above
        if (total < LOW_ON) low = true else if (total > LOW_OFF) low = false

        var manaFill = 0f
        var overflow = 0f
        var manaText: Component? = null
        var manaStale = false
        val denied = !sample && RpgHud.manaDenied(now)
        if (sample) {
            manaFill = SAMPLE_MANA.toFloat() / SAMPLE_MAX_MANA
            manaText = manaNumber.of(SAMPLE_MANA.toLong(), false, smooth)
        } else if (RpgHud.maxMana > 0) {
            manaFill = (RpgHud.mana.toFloat() / RpgHud.maxMana).coerceIn(0f, 1f)
            overflow = (RpgHud.overflowMana.toFloat() / RpgHud.maxMana).coerceIn(0f, 1f)
            manaText = manaNumber.of(RpgHud.mana.toLong(), false, smooth)
            manaStale = !denied && now - RpgHud.manaAtMs > RpgHud.STALE_MS
        }
        if (RpgHud.manaSnap) {
            RpgHud.manaSnap = false
            manaMotion.snap(manaFill, now)
        }
        manaMotion.update(manaFill, now, motion)

        // Experience, or the jump charge of what the player rides - vanilla shows that in the
        // experience bar's place too.
        var levelText: Component? = null
        var xpFill: Float
        var jumping = false
        var jumpCooling = false
        if (sample || player == null) {
            xpFill = SAMPLE_XP
            levelText = levelNumber.of(SAMPLE_LEVEL.toLong(), false, smooth)
        } else {
            val mount = player.jumpableVehicle()
            if (mount != null) {
                jumping = true
                jumpCooling = mount.jumpCooldown > 0
                xpFill = if (jumpCooling) 0f else player.jumpRidingScale.coerceIn(0f, 1f)
            } else {
                xpFill = player.experienceProgress.coerceIn(0f, 1f)
            }
            // No number at level 0, as in vanilla: on a fresh character it says nothing.
            if (player.experienceLevel > 0) levelText = levelNumber.of(player.experienceLevel.toLong(), false, smooth)
            // A new level starts the bar over, and a mount's charge is no gain or loss of experience.
            if (player.experienceLevel != xpLevel || jumping != xpJumping) {
                xpLevel = player.experienceLevel
                xpJumping = jumping
                xpMotion.snap(xpFill, now)
            }
        }
        xpMotion.update(xpFill, now, motion && !jumping)

        val pose = graphics.pose()
        pose.pushMatrix()
        pose.translate(x.toFloat(), y.toFloat())
        pose.scale(scale, scale)

        if (sample) RpgHud.sampleChips(font, smooth) else RpgHud.chips(font)
        val rowsHeight = kotlin.math.ceil(RpgHud.overflowRows * RpgHud.CHIP_ROW * scale).toInt()
        drawChips(graphics, font, scale, below = !RpgHud.docked() && y < rowsHeight)

        val pulse = if (low && !sample && motion) (0.5 - 0.5 * kotlin.math.cos(now % PULSE_MS.toLong() / PULSE_MS * 2 * PI)).toFloat()
        else if (low && !sample) 1f else 0f
        drawBar(
            graphics, scale, 0f, 0, RpgHud.WIDTH, RpgHud.HEALTH_Y, RpgHud.HEALTH_HEIGHT, cfg.rpgHudHealthColor, TRAIL_HEALTH,
            healthMotion.fill, healthMotion.trail, shieldMotion.fill, GOLD, above, GOLD,
            if (pulse > 0f) (((0.3f + 0.7f * pulse) * 255).roundToInt() shl 24) or LOW_EDGE else 0,
        )
        drawBar(
            graphics, scale, 0f, 0, RpgHud.HALF_WIDTH, RpgHud.TOP_Y, RpgHud.TOP_HEIGHT,
            if (jumping) JUMP else cfg.rpgHudXpColor, TRAIL_XP,
            if (jumping) xpFill else xpMotion.fill, if (jumping) 0f else xpMotion.trail, 0f, 0, 0f, 0,
            if (jumpCooling) (0xFF shl 24) or LOW_EDGE else 0,
        )
        val sinceDeny = now - RpgHud.deniedSinceMs
        val shake = if (motion && sinceDeny in 0 until RpgHud.DENY_SHAKE_MS) {
            // Two quick swings that die out, two GUI pixels at most.
            val t = sinceDeny.toFloat() / RpgHud.DENY_SHAKE_MS
            (sin(t * 4 * PI) * 2.0 * (1.0 - t)).toFloat()
        } else 0f
        drawBar(
            graphics, scale, shake, RpgHud.MANA_X, RpgHud.HALF_WIDTH, RpgHud.TOP_Y, RpgHud.TOP_HEIGHT,
            cfg.rpgHudManaColor, TRAIL_MANA,
            manaMotion.fill, manaMotion.trail, 0f, 0, overflow, VIOLET,
            if (denied) (0xFF shl 24) or LOW_EDGE else 0,
        )

        val textScale = numberScale(smooth, scale)
        drawLabel(graphics, font, "❤", healthText, 0, RpgHud.WIDTH, RpgHud.HEALTH_Y, RpgHud.HEALTH_HEIGHT, 0f,
            if (healthStale) NUMBER_STALE else NUMBER, smooth, textScale, scale)
        drawLabel(graphics, font, null, levelText, 0, RpgHud.HALF_WIDTH, RpgHud.TOP_Y, RpgHud.TOP_HEIGHT, 0f,
            NUMBER, smooth, textScale, scale)
        drawLabel(graphics, font, "✎", manaText, RpgHud.MANA_X, RpgHud.HALF_WIDTH, RpgHud.TOP_Y, RpgHud.TOP_HEIGHT, shake,
            if (denied) NUMBER_DENIED else if (manaStale) NUMBER_STALE else NUMBER, smooth, textScale, scale)

        pose.popMatrix()
    }

    /**
     * One bar. Its shapes are laid out in units of one screen pixel at scale 1 - [k] of them to a
     * GUI pixel - under a pose that shrinks by the same factor, so the fill can end between two GUI
     * pixels.
     *
     * @param shield where a second, gold fill under the main one ends (the shield over the health), or 0
     * @param marker the share, from the right, of the capsule's edge drawn in [markerColor]: health
     *   above the maximum, and overflow mana. On the edge, so it never crosses the number.
     * @param edge a color for the whole edge (low health, not enough mana), or 0 for the plain one
     */
    private fun drawBar(
        graphics: GuiGraphicsExtractor, scale: Float, offsetX: Float, left: Int, width: Int, top: Int, height: Int,
        color: Int, trailColor: Int, fill: Float, trail: Float, shield: Float, shieldColor: Int,
        marker: Float, markerColor: Int, edge: Int,
    ) {
        val sink = graphics as? AlpakaGuiElementSink ?: return
        val k = Minecraft.getInstance().window.guiScale.toInt().coerceAtLeast(1)
        val pose = graphics.pose()
        pose.pushMatrix()
        pose.translate(left + offsetX, top.toFloat())
        pose.scale(1f / k, 1f / k)

        val w = width * k
        val h = height * k
        val radius = h * scale / 2f
        val line = maxOf(1, (k * scale).roundToInt())
        rect(sink, graphics, 0, 0, w, h, radius, 0, TRACK, TRACK, scale)

        val inset = k
        val inner = w - 2 * inset
        val innerRadius = (h - 2 * inset) * scale / 2f
        fun end(share: Float) = inset + (inner * share.coerceIn(0f, 1f)).roundToInt()

        if (trail > fill) rect(sink, graphics, inset, inset, end(trail), h - inset, innerRadius, 0, trailColor, trailColor, scale)
        if (shield > fill) rect(sink, graphics, inset, inset, end(shield), h - inset, innerRadius, 0, shieldColor, shieldColor, scale)
        val fillEnd = end(fill)
        if (fillEnd > inset) {
            val dark = ModernGuiUtils.lerpColor(color, 0xFF000000.toInt(), 0.5f)
            val bright = ModernGuiUtils.lerpColor(color, 0xFFFFFFFF.toInt(), 0.18f)
            rect(sink, graphics, inset, inset, fillEnd, h - inset, innerRadius, 0, dark, bright, scale)
            // One light line along the top of the fill, clear of the rounded ends.
            val from = inset + 3 * k
            val to = fillEnd - 3 * k
            if (to > from) graphics.fill(from, inset, to, inset + k, HIGHLIGHT)
        }

        rect(sink, graphics, 0, 0, w, h, radius, line, if (edge != 0) edge else TRACK_EDGE, if (edge != 0) edge else TRACK_EDGE, scale)
        if (marker > 0f) {
            val from = w - (w * marker.coerceIn(0f, 1f)).roundToInt()
            graphics.enableScissor(from, 0, w, h)
            rect(sink, graphics, 0, 0, w, h, radius, maxOf(line, (2 * k * scale).roundToInt()), markerColor, markerColor, scale)
            graphics.disableScissor()
        }
        pose.popMatrix()
    }

    /** A rounded rectangle whose color runs from [left] to [right]; [thickness] 0 fills it. */
    private fun rect(
        sink: AlpakaGuiElementSink, graphics: GuiGraphicsExtractor, x0: Int, y0: Int, x1: Int, y1: Int,
        radius: Float, thickness: Int, left: Int, right: Int, toScreen: Float,
    ) {
        if (x1 <= x0 || y1 <= y0) return
        sink.`alpaka$submitElement`(
            GradientRoundedRectRenderState(
                Matrix3x2f(graphics.pose()), x0, y0, x1, y1, radius.roundToInt(), thickness,
                left, right, right, left, toScreen, sink.`alpaka$currentScissor`(),
            )
        )
    }

    /**
     * How large the numbers are drawn. The menu font scales to any size; vanilla's pixel font only
     * stays sharp where one of its pixels covers a whole number of screen pixels, so it takes the
     * nearest such size - which at GUI scale 2 is its full size.
     */
    private fun numberScale(smooth: Boolean, scale: Float): Float {
        if (smooth) return NUMBER_SCALE
        val k = Minecraft.getInstance().window.guiScale.toFloat() * scale
        return ((NUMBER_SCALE * k).roundToInt().coerceAtLeast(1) / k).coerceAtMost(1f)
    }

    /**
     * The icon at the left end of a bar that starts at [left] and the number in its middle, small
     * and with a thin dark outline around both.
     */
    private fun drawLabel(
        graphics: GuiGraphicsExtractor, font: Font, icon: String?, number: Component?, left: Int, width: Int,
        top: Int, height: Int, offsetX: Float, color: Int, smooth: Boolean, textScale: Float, scale: Float,
    ) {
        // A line of digits is seven font pixels tall. Its corner goes onto a whole screen pixel, so
        // the pixel font is not smeared over two.
        val k = Minecraft.getInstance().window.guiScale.toFloat() * scale
        val y = ((top + (height - 7 * textScale) / 2f) * k).roundToInt() / k
        if (icon != null) small(graphics, font, iconText(icon, smooth), left + offsetX + 4f, y, textScale, NUMBER)
        if (number != null) {
            val x = left + offsetX + (width - font.width(number) * textScale) / 2f
            small(graphics, font, number, (x * k).roundToInt() / k, y, textScale, color)
        }
    }

    private fun small(graphics: GuiGraphicsExtractor, font: Font, text: Component, x: Float, y: Float, textScale: Float, color: Int) {
        val pose = graphics.pose()
        pose.pushMatrix()
        pose.translate(x, y)
        pose.scale(textScale, textScale)
        outlined(graphics, font, text, 0, 0, color)
        pose.popMatrix()
    }

    /**
     * Text with a one-pixel dark outline. A shadow alone left white digits on the bright end of a
     * nearly full Mana bar hard to read; an outline holds on any fill and any world behind it.
     */
    private fun outlined(graphics: GuiGraphicsExtractor, font: Font, text: Component, x: Int, y: Int, color: Int) {
        graphics.text(font, text, x - 1, y, OUTLINE, false)
        graphics.text(font, text, x + 1, y, OUTLINE, false)
        graphics.text(font, text, x, y - 1, OUTLINE, false)
        graphics.text(font, text, x, y + 1, OUTLINE, false)
        graphics.text(font, text, x, y, color, false)
    }

    private var iconGeneration = -1
    private var iconSmooth = false
    private val icons = HashMap<String, Component>()

    private fun iconText(icon: String, smooth: Boolean): Component {
        val generation = AlpakaStyle.fontGeneration
        if (generation != iconGeneration || smooth != iconSmooth) {
            icons.clear()
            iconGeneration = generation
            iconSmooth = smooth
        }
        return icons.getOrPut(icon) { HudPanel.text(Component.literal(icon), smooth) }
    }

    /**
     * Draws the chips where [ChipLayout] put them. Rows above the first stand over the block; with
     * [below] - a free-standing block too close to the screen's top for them - under it instead.
     */
    private fun drawChips(graphics: GuiGraphicsExtractor, font: Font, scale: Float, below: Boolean) {
        for (group in 0..2) {
            val chips = when (group) {
                0 -> RpgHud.left
                1 -> RpgHud.center
                else -> RpgHud.right
            }
            for (chip in chips) {
                val y = when {
                    chip.row == 0 -> 0
                    below -> RpgHud.HEIGHT + RpgHud.CHIP_GAP + (chip.row - 1) * RpgHud.CHIP_ROW
                    else -> -chip.row * RpgHud.CHIP_ROW
                }
                drawChip(graphics, font, chip, chip.x, y, scale)
            }
        }
    }

    private fun drawChip(graphics: GuiGraphicsExtractor, font: Font, chip: RpgHud.Chip, x: Int, y: Int, scale: Float) {
        val sink = graphics as? AlpakaGuiElementSink
        if (sink != null) {
            val toScreen = Minecraft.getInstance().window.guiScale.toFloat() * scale
            val radius = RpgHud.CHIP_HEIGHT * toScreen / 2f
            rect(sink, graphics, x, y, x + chip.width, y + RpgHud.CHIP_HEIGHT, radius, 0, CHIP_BACK, CHIP_BACK, toScreen)
            rect(sink, graphics, x, y, x + chip.width, y + RpgHud.CHIP_HEIGHT, radius, maxOf(1, scale.roundToInt()), TRACK_EDGE, TRACK_EDGE, toScreen)
        } else {
            ModernGuiUtils.drawRect(graphics, x, y, chip.width, RpgHud.CHIP_HEIGHT, CHIP_BACK)
        }
        graphics.text(font, chip.text, x + RpgHud.CHIP_PAD, y + 2, chip.color, false)
    }

    /**
     * A bar's number as drawn, kept while the value and the font stay the same: health and mana
     * change about once a second, a frame comes a hundred times as often.
     */
    private class NumberText {
        private var value = Long.MIN_VALUE
        private var hearts = false
        private var smooth = false
        private var generation = -1
        private var text: Component = Component.empty()

        /** [value] with thousands separators; as [hearts], tenths of a heart written as "7.5". */
        fun of(value: Long, hearts: Boolean, smooth: Boolean): Component {
            val fontGeneration = AlpakaStyle.fontGeneration
            if (value == this.value && hearts == this.hearts && smooth == this.smooth && fontGeneration == generation) return text
            this.value = value
            this.hearts = hearts
            this.smooth = smooth
            generation = fontGeneration
            val written = if (hearts) {
                if (value % 10 == 0L) (value / 10).toString() else String.format(Locale.ROOT, "%.1f", value / 10.0)
            } else {
                String.format(Locale.US, "%,d", value)
            }
            text = HudPanel.text(Component.literal(written), smooth)
            return text
        }
    }
}
