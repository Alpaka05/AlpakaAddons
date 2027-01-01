package net.alpaka.addons.features.notification

import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.gui.AlpakaGuiElementSink
import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.GradientRoundedRectRenderState
import net.alpaka.addons.client.gui.HudPanel
import net.alpaka.addons.client.gui.ModernGuiUtils
import net.alpaka.addons.client.gui.NoticeHost
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.chat.ChatOverHud
import net.alpaka.addons.features.sound.CustomSoundFeature
import net.alpaka.addons.utils.MouseButtons
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.util.FormattedCharSequence
import org.joml.Matrix3x2f
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Small notices that slide in at a screen edge, stack away from it and slide back out.
 *
 * This is the mod's general notification channel, not one feature's private overlay: anything that
 * needs to tell the player something without writing to chat calls [send] and is done. Nothing here
 * knows what a mention or a party invite is - see [MentionNotifier] for the first thing that uses it.
 *
 *     AlpakaNotifications.send("Slayer", "Personal best: 42.3s")
 *
 * A notice may carry styled lines ([sendLines]) and hands back an id, so a feature that has to act
 * while its notice is up - the party invite's Y and N - can ask [isShowing] and take it away early
 * with [dismiss]. A thin bar along the bottom edge runs down while the notice waits, so how long it
 * has left is visible at a glance.
 *
 * Everything is measured in wall-clock milliseconds rather than ticks, so the animation keeps its
 * timing while the game is paused mid-tick or running below twenty ticks a second.
 *
 * A notice may also carry buttons ([sendActions]): a row of small buttons under its text, each with
 * a letter key. With no menu open the letter answers it, as Y and N answer a party invite; with a
 * menu open, where the cursor is free, a click on the button does. Such a notice is drawn over an
 * open menu rather than under it, so the button can be seen and clicked. Answering takes the notice
 * away and runs the button's action, which stays on the client: a notice never sends anything.
 *
 * Where notices appear is a setting ([AlpakaConfig.notificationCorner]): one of the four corners,
 * or the top centre. From a corner a notice slides in sideways from the nearer edge and the stack
 * grows away from that corner - up from a bottom corner, down from a top one - with the newest
 * always in the slot nearest the corner. At the top centre it drops in from above and the stack
 * grows downwards, the newest on top.
 */
object AlpakaNotifications {

    const val CORNER_BOTTOM_RIGHT = 0
    const val CORNER_BOTTOM_LEFT = 1
    const val CORNER_TOP_RIGHT = 2
    const val CORNER_TOP_LEFT = 3
    const val TOP_CENTER = 4

    /** Names of the sounds to pick from, in the order of CustomSoundFeature.NOTIFICATION_SOUNDS. */
    @JvmField
    val SOUND_NAMES = arrayOf("Falling", "Warm", "Chord", "Muted", "Wood", "Drop")

    /** Names for the config slider, indexed by the position constants. */
    @JvmField
    val CORNER_NAMES = arrayOf("Bottom Right", "Bottom Left", "Top Right", "Top Left", "Top Center")

    /** How long a notice takes to slide in, and again to slide out. */
    private const val SLIDE_MS = 260L

    /**
     * How long a notice stays put between the two, unless the caller asks for something else.
     *
     * Read at the moment the notice is queued rather than while it is on screen, so moving the
     * slider cannot cut short something already being read.
     */
    @JvmStatic
    fun configuredHoldMs(): Long =
        (AlpakaConfig.instance.notificationHoldSeconds.coerceIn(1.0f, 15.0f) * 1000.0f).toLong()

    /** Beyond this the oldest is retired early, so a burst cannot cover the screen. */
    private const val MAX_VISIBLE = 4

    /**
     * Hard limit on the list, notices sliding out included. Only reached while nothing prunes the
     * list, for example with the HUD hidden, and then the oldest are dropped outright.
     */
    private const val MAX_KEPT = MAX_VISIBLE * 2

    private const val WIDTH = 196
    private const val PAD = 6
    private const val LINE = 10
    private const val GAP = 4
    private const val MARGIN = 8
    /** Half the hotbar's width, around the screen's centre. */
    private const val HOTBAR_HALF_WIDTH = 91
    /** Above the hotbar and the health and food rows: where vanilla's chat ends too. */
    private const val ABOVE_HOTBAR = 40

    /**
     * Where top-centre notices start: low enough to clear a MacBook's notch in fullscreen, and
     * below any boss bars. Vanilla stacks those from y 12, nineteen pixels apart, name above bar.
     */
    private const val TOP_CENTER_CLEARANCE = 24
    private const val BOSS_BAR_PITCH = 19

    private fun topCenterTop(mc: Minecraft): Int {
        val bars = (mc.gui.hud.bossOverlay as net.alpaka.addons.mixin.BossHealthOverlayAccessor).`alpaka$getEvents`().size
        // The overlay stops adding bars a third of the way down the screen.
        val shown = minOf(bars, maxOf(0, (mc.window.guiScaledHeight / 3 - 12) / BOSS_BAR_PITCH + 1))
        val belowBars = if (shown > 0) BOSS_BAR_PITCH * shown + 4 else 0
        return maxOf(TOP_CENTER_CLEARANCE, belowBars)
    }

    /** Height of the time-left bar, which lies along the bottom edge inside the lower padding. */
    private const val BAR = 1

    /**
     * How tall the last line's glyphs are, descenders included: the font's line height. A line is
     * [LINE] apart from the next, but under the last one only the glyphs count, so the padding
     * below the text is as deep as the padding above it.
     */
    private const val GLYPH_HEIGHT = 9

    /**
     * At most this many wrapped lines of body text; the rest is dropped. Room for two sentences: at
     * two lines the mod's own longer notices lost their end, the test notice's last word included.
     * The box is only as tall as the lines it has, so a short notice stays small.
     */
    private const val MAX_BODY_LINES = 4

    /** The most a caller may ask for instead, for a notice that lists choices. */
    private const val MAX_LIST_LINES = 10

    /**
     * The box when the blur is off: the config menu's panel color, a little translucent so the
     * world still shows through, with the HUD panel's corners and a soft shadow - the same box as
     * the blurred one, only without the blur. Solid enough to read over bright terrain.
     */
    private const val PANEL = (0xE0 shl 24) or (AlpakaStyle.HUD_PANEL and 0xFFFFFF)
    private const val BAR_TRACK = 0x1AFFFFFF
    /**
     * The blurred panel's tint: neutral black like the other HUD panels, but stronger than their
     * [HudPanel.TINT], since a notice is read at a glance over whatever is behind it.
     */
    private const val BLUR_TINT = 0x8C000000.toInt()
    /** How far the time bar stays clear of the panel's rounded corners, either kind. */
    private const val BAR_INSET = HudPanel.RADIUS
    private const val BODY_TEXT = AlpakaStyle.HUD_TEXT_SOFT

    /** The time bar's strength at its tip; it runs there from full at its root. */
    private const val BAR_TIP_ALPHA = 0x8C

    /**
     * How quickly a notice slides to the slot it should be in, as a time constant in milliseconds.
     *
     * Vertical movement is eased rather than snapped because a notice above one that just expired
     * would otherwise jump down a whole box in a single frame.
     */
    private const val SETTLE_TAU = 70.0f

    /** A button's height, the room above the row of buttons, and between two of them. */
    private const val ACTION_H = 13
    private const val ACTION_GAP = 5
    private const val ACTION_SPACING = 4
    /** Inside a button: before the label, between it and the key, and after the key. */
    private const val ACTION_PAD = 5
    private const val KEY_GAP = 5
    private const val KEY_END = 2
    /** A plain button's fill, and on hover; a primary one takes the accent at these strengths. */
    private const val ACTION_FILL = 0x1AFFFFFF
    private const val ACTION_FILL_HOVER = 0x33FFFFFF
    private const val PRIMARY_ALPHA = 0x38
    private const val PRIMARY_ALPHA_HOVER = 0x60
    /** The small key cap at a button's end. */
    private const val KEY_CAP = 0x47000000
    private const val KEY_TEXT = 0xFFA8A8A8.toInt()

    /**
     * A button on a notice: its letter [key] answers it while no menu is open, a click on it while
     * one is. Either takes the notice away and then runs [onPress]. [primary] marks the answer the
     * notice expects, drawn in the accent color.
     */
    class Action @JvmOverloads constructor(
        @JvmField val key: Char,
        @JvmField val label: String,
        @JvmField val onPress: Runnable,
        @JvmField val primary: Boolean = false,
    )

    private class Notice(
        val id: Long,
        val title: String,
        val body: List<FormattedCharSequence>,
        val accent: Int,
        val bornAtMs: Long,
        val holdMs: Long,
        val actions: List<Action> = emptyList(),
    ) {
        val height: Int = PAD + body.size * LINE + GLYPH_HEIGHT + (if (actions.isEmpty()) 0 else ACTION_GAP + ACTION_H) + PAD
        var settledY: Float = Float.NaN
        var retireAtMs: Long = bornAtMs + SLIDE_MS + holdMs + SLIDE_MS
        /** Already sent on its way out early; it no longer counts towards [MAX_VISIBLE]. */
        var retiring = false
    }

    private val active = ArrayList<Notice>()
    private var lastChimeMs = 0L
    /** Notices closer together than this share one chime. */
    private const val CHIME_GAP_MS = 400L
    private var nextId = 1L
    private var lastFrameMs = 0L

    /**
     * Queues a notice with a plain-text body, wrapped to the box. Safe to call from any thread the
     * game runs on; drawing happens on its own. Returns the notice's id.
     *
     * [accent] of zero means the menu's own accent color, which is what a caller with no reason to
     * pick something else should pass. [holdMs] of zero means the configured duration. [sound]
     * false keeps the chime quiet, for a notice whose moment already has a sound of its own.
     */
    @JvmStatic
    @JvmOverloads
    fun send(title: String, body: String = "", accent: Int = 0, holdMs: Long = 0L, sound: Boolean = true): Long {
        val lines = if (body.isEmpty()) emptyList() else wrap(Component.literal(body))
        return enqueue(title, lines, accent, holdMs, sound = sound)
    }

    /**
     * Queues a notice whose body lines carry their own styling. Each line is wrapped on its own.
     *
     * [maxLines] is for a notice that is a list of things to pick from, such as an NPC's dialog
     * choices, where dropping the lines past the usual limit would drop choices. [sound] is as in
     * [send].
     */
    @JvmStatic
    @JvmOverloads
    fun sendLines(title: String, lines: List<Component>, accent: Int = 0, holdMs: Long = 0L, maxLines: Int = MAX_BODY_LINES, sound: Boolean = true): Long =
        enqueue(title, lines.flatMap { wrap(it) }, accent, holdMs, maxLines, sound)

    /**
     * Queues a notice with buttons under its text; see [Action]. The buttons answer it until it
     * slides out, and [isShowing] tells whether it is still up. [lines] are wrapped like
     * [sendLines]' and may be empty.
     */
    @JvmStatic
    @JvmOverloads
    fun sendActions(title: String, lines: List<Component>, actions: List<Action>, accent: Int = 0, holdMs: Long = 0L): Long =
        enqueue(title, lines.flatMap { wrap(it) }, accent, holdMs, MAX_BODY_LINES, true, actions)

    /** Whether the notice is on screen and not yet on its way out. */
    @JvmStatic
    fun isShowing(id: Long): Boolean {
        if (id == 0L) return false
        synchronized(active) {
            val notice = active.firstOrNull { it.id == id } ?: return false
            return System.currentTimeMillis() < notice.retireAtMs - SLIDE_MS
        }
    }

    /**
     * Whether notices are drawn on the HUD now. With the HUD hidden (F1) they are not, and a key
     * hook must not answer a notice the player cannot see - Y would accept an invite unseen. Kept
     * apart from [isShowing], which the hooks also use to drop a notice that is gone for good.
     */
    @JvmStatic
    fun drawnOnHud(): Boolean {
        val mc = Minecraft.getInstance()
        return !mc.gui.hud.isHidden() && mc.level != null
    }

    /** Slides the notice out now instead of at the end of its hold. */
    @JvmStatic
    fun dismiss(id: Long) {
        if (id == 0L) return
        synchronized(active) {
            active.firstOrNull { it.id == id }?.let { retireEarly(it) }
        }
    }

    /** Wrapped in the font the notice is drawn in, which is settled when it is queued. */
    private fun wrap(text: Component): List<FormattedCharSequence> {
        val font = Minecraft.getInstance().font ?: return emptyList()
        return font.split(HudPanel.text(text, AlpakaConfig.instance.smoothOn(AlpakaConfig.instance.notificationSmoothFont)), WIDTH - PAD * 2)
    }

    private fun enqueue(title: String, lines: List<FormattedCharSequence>, accent: Int, holdMs: Long,
                        maxLines: Int = MAX_BODY_LINES, sound: Boolean = true, actions: List<Action> = emptyList()): Long {
        val hold = if (holdMs > 0L) holdMs else configuredHoldMs()
        synchronized(active) {
            val now = System.currentTimeMillis()
            // One chime for a burst: notices queued together (a party invite with its chat
            // mention) would otherwise ring over each other.
            if (sound && now - lastChimeMs >= CHIME_GAP_MS) {
                lastChimeMs = now
                CustomSoundFeature.playNotificationSound()
            }
            active.removeAll { now >= it.retireAtMs }

            val id = nextId++
            active.add(Notice(id, title, lines.take(maxLines.coerceIn(1, MAX_LIST_LINES)), accent, now, hold, actions.toList()))

            // Retire from the top rather than refusing the new one: the newest notice is the one
            // the player is most likely waiting for. Only notices still on screen count, and the
            // loop walks the list once. It used to loop on the list's size, which retiring never
            // changes, so a fifth notice while four were up froze the game.
            var live = active.count { !it.retiring }
            for (notice in active) {
                if (live <= MAX_VISIBLE) break
                if (notice.retiring) continue
                retireEarly(notice)
                live--
            }
            while (active.size > MAX_KEPT) active.removeAt(0)
            return id
        }
    }

    /** For tests: how many notices are kept, sliding-out ones included. */
    internal fun keptCount(): Int = synchronized(active) { active.size }

    /** For tests: how many notices are still on screen and not on their way out. */
    internal fun liveCount(): Int = synchronized(active) { active.count { !it.retiring } }

    /** Brings a notice's slide-out forward, without cutting the animation itself short. */
    private fun retireEarly(notice: Notice) {
        val soonest = System.currentTimeMillis() + SLIDE_MS
        if (notice.retireAtMs > soonest) notice.retireAtMs = soonest
        notice.retiring = true
    }

    /** Called every frame from the HUD hook. */
    @JvmStatic
    fun render(graphics: GuiGraphicsExtractor, @Suppress("UNUSED_PARAMETER") deltaTracker: DeltaTracker) {
        // With Better Chat the chat is drawn after the HUD, so a notice drawn here sat under it in
        // its corner; ChatOverHud draws the notices after the chat instead (renderAfterChat).
        if (ChatOverHud.isEnabled()) return
        draw(graphics)
    }

    /** The notices after Better Chat's chat, last of all, so the chat does not cover one. */
    @JvmStatic
    fun renderAfterChat(graphics: GuiGraphicsExtractor) {
        if (ChatOverHud.isEnabled()) draw(graphics)
    }

    private fun draw(graphics: GuiGraphicsExtractor) {
        val mc = Minecraft.getInstance()
        val now = System.currentTimeMillis()
        // Pruned before the early return, so expired notices leave even while nothing is drawn. With
        // none up, which is nearly every frame, there is nothing to sweep.
        synchronized(active) { if (active.isNotEmpty()) active.removeAll { now >= it.retireAtMs } }
        // A screen that hosts notices draws them over itself instead, so they are seen above it.
        val screen = mc.gui.screen()
        if (screen is NoticeHost) return
        if (mc.gui.hud.isHidden() || mc.level == null) return
        // Under an open menu, a notice with buttons is left to renderActionsOverScreen, over it.
        draw(graphics, now, if (screen == null) Pass.ALL else Pass.PLAIN)
    }

    /** Which notices a pass draws; the stack is laid out the same in every pass. */
    private enum class Pass { ALL, PLAIN, ACTIONS }

    /**
     * Notices with buttons over an open menu, which would otherwise cover them: there the cursor
     * is free, and the buttons are clicked rather than keyed. A [NoticeHost] draws every notice over
     * itself already.
     */
    private fun renderActionsOverScreen(screen: Screen, graphics: GuiGraphicsExtractor) {
        if (screen is NoticeHost || overScreenSuppressed) return
        val mc = Minecraft.getInstance()
        if (mc.gui.screen() !== screen || mc.gui.hud.isHidden() || mc.level == null) return
        val now = System.currentTimeMillis()
        synchronized(active) { if (active.none { it.actions.isNotEmpty() && now < it.retireAtMs }) return }
        graphics.nextStratum()
        drawingOverScreen = true
        try {
            draw(graphics, now, Pass.ACTIONS)
        } finally {
            drawingOverScreen = false
        }
    }

    /** Set while a dialog draws the window behind it, whose notices would land under the dialog. */
    private var overScreenSuppressed = false

    /** Leaves [renderOverScreen] out while a dialog draws its parent window; the dialog draws them on top. */
    @JvmStatic
    fun suppressOverScreen(suppressed: Boolean) {
        overScreenSuppressed = suppressed
    }

    /**
     * The notices over a screen rather than under it, for a [NoticeHost] - the config menu and the
     * windows opened from it: there the HUD is hidden behind the screen, and Send Test Notification
     * has to show something. Works without a world too.
     */
    @JvmStatic
    fun renderOverScreen(graphics: GuiGraphicsExtractor) {
        if (overScreenSuppressed) return
        val now = System.currentTimeMillis()
        synchronized(active) { active.removeAll { now >= it.retireAtMs } }
        graphics.nextStratum()
        drawingOverScreen = true
        try {
            draw(graphics, now, Pass.ALL)
        } finally {
            drawingOverScreen = false
        }
    }

    /** Set while the notices are drawn on top of a screen, whose own blur does not cover them. */
    private var drawingOverScreen = false

    private fun draw(graphics: GuiGraphicsExtractor, now: Long, pass: Pass) {
        val mc = Minecraft.getInstance()
        // What can be clicked is what was drawn over a screen this frame, and nothing else.
        if (drawingOverScreen) synchronized(hits) {
            hits.clear()
            hitsAtMs = now
        }

        val font = mc.font ?: return
        val deltaMs = if (lastFrameMs == 0L) 16L else (now - lastFrameMs).coerceIn(0L, 250L)
        lastFrameMs = now

        val snapshot: List<Notice>
        synchronized(active) {
            if (active.isNotEmpty()) active.removeAll { now >= it.retireAtMs }
            if (active.isEmpty()) return
            snapshot = ArrayList(active)
        }

        val screenWidth = mc.window.guiScaledWidth
        val screenHeight = mc.window.guiScaledHeight

        val corner = AlpakaConfig.instance.notificationCorner
        val topCenter = corner == TOP_CENTER
        val atBottom = corner == CORNER_BOTTOM_RIGHT || corner == CORNER_BOTTOM_LEFT
        val atRight = corner == CORNER_BOTTOM_RIGHT || corner == CORNER_TOP_RIGHT

        // Walked newest first, so the newest takes the slot at the edge and the older ones are
        // pushed further from it as more arrive: up the screen from a bottom corner, down from the
        // top otherwise.
        var stackEdge = when {
            atBottom -> (screenHeight - bottomClearance(mc, screenWidth, atRight)).toFloat()
            topCenter -> topCenterTop(mc).toFloat()
            else -> MARGIN.toFloat()
        }
        for (index in snapshot.indices.reversed()) {
            val notice = snapshot[index]
            val targetY = if (atBottom) stackEdge - notice.height else stackEdge
            stackEdge = if (atBottom) targetY - GAP else targetY + notice.height + GAP

            if (notice.settledY.isNaN()) notice.settledY = targetY
            notice.settledY = ease(notice.settledY, targetY, deltaMs)

            val shown = visibility(notice, now)
            val hidden = 1.0f - shown
            val x: Int
            val y: Int
            if (topCenter) {
                // Drops in from above the screen edge and climbs back out the same way.
                x = (screenWidth - WIDTH) / 2
                y = Math.round(notice.settledY - hidden * (notice.height + MARGIN))
                if (y + notice.height <= 0) continue
            } else {
                // Slides in from the side edge it sits against, so it never crosses the screen.
                val slide = Math.round(hidden * (WIDTH + MARGIN))
                x = if (atRight) screenWidth - MARGIN - WIDTH + slide else MARGIN - slide
                y = Math.round(notice.settledY)
                if (x >= screenWidth || x + WIDTH <= 0) continue
            }

            val drawn = when (pass) {
                Pass.ALL -> true
                Pass.PLAIN -> notice.actions.isEmpty()
                Pass.ACTIONS -> notice.actions.isNotEmpty()
            }
            if (drawn) draw(graphics, font, notice, x, y, shown, now)
        }
    }

    /**
     * How far above the screen's bottom a bottom corner's stack starts: the margin, or - in a world
     * with the hotbar in sight, where the stack would reach across it on a narrow screen - clear of
     * the hotbar and the health and food rows above it, where the chat's lowest line sits too.
     */
    private fun bottomClearance(mc: Minecraft, screenWidth: Int, atRight: Boolean): Int {
        // Only while the hotbar is in sight: not over a menu, which hides it and has its own buttons low down.
        val screen = mc.gui.screen()
        if (mc.player == null || (screen != null && screen !is net.minecraft.client.gui.screens.ChatScreen)) return MARGIN
        val cardStart = if (atRight) screenWidth - MARGIN - WIDTH else MARGIN
        val cardEnd = cardStart + WIDTH
        val hotbarStart = screenWidth / 2 - HOTBAR_HALF_WIDTH
        val hotbarEnd = screenWidth / 2 + HOTBAR_HALF_WIDTH
        return if (cardStart < hotbarEnd && cardEnd > hotbarStart) ABOVE_HOTBAR else MARGIN
    }

    /**
     * How far out the notice is, from 0 fully offscreen to 1 fully in place.
     *
     * Smoothstepped rather than linear so it arrives and leaves without the hard stop a straight
     * ramp gives.
     */
    private fun visibility(notice: Notice, now: Long): Float {
        val sinceBorn = now - notice.bornAtMs
        val untilGone = notice.retireAtMs - now

        val raw = min(
            if (sinceBorn >= SLIDE_MS) 1.0f else sinceBorn / SLIDE_MS.toFloat(),
            if (untilGone >= SLIDE_MS) 1.0f else max(0.0f, untilGone / SLIDE_MS.toFloat()),
        )
        return raw * raw * (3.0f - 2.0f * raw)
    }

    /** Frame-rate independent approach to a target: the same speed at 30fps as at 240. */
    private fun ease(current: Float, target: Float, deltaMs: Long): Float {
        val factor = 1.0f - exp(-deltaMs / SETTLE_TAU)
        return current + (target - current) * factor
    }

    /** Replaces the alpha byte of a color, keeping its rgb. */
    private fun withAlpha(color: Int, alpha: Int): Int = (alpha.coerceIn(0, 255) shl 24) or (color and 0xFFFFFF)

    /**
     * A color faded by how far in the notice is, so the box and its text arrive together instead
     * of the text popping in over a still-transparent box. Never below the few units the font
     * renderer would otherwise read as "opaque".
     */
    private fun faded(color: Int, shown: Float): Int =
        withAlpha(color, ((color ushr 24) * shown).roundToInt().coerceAtLeast(4))

    private fun draw(graphics: GuiGraphicsExtractor, font: Font, notice: Notice, x: Int, y: Int, shown: Float, now: Long) {
        val accent = if (notice.accent != 0) notice.accent else ModernGuiUtils.getAccentColor()
        val height = notice.height
        val blurred = AlpakaConfig.instance.blurOn(AlpakaConfig.instance.notificationBlur)

        if (blurred) {
            // The panel fades as a whole, blur included, rather than through its tint alone.
            HudPanel.submit(graphics, x, y, x + WIDTH, y + height, 1.0f, BLUR_TINT, shown,
                if (drawingOverScreen) HudPanel.Glass.OVER_SCREEN else HudPanel.Glass.HUD)
        } else {
            drawPanel(graphics, x, y, height, shown)
        }

        // Flat, as the config menu writes: a notice always has a dense box under it, blurred or
        // not, and the box gives the contrast a shadow would.
        val shadow = HudPanel.DENSE_PANEL_TEXT_SHADOW
        val textX = x + PAD
        val title = HudPanel.text(Component.literal(notice.title), AlpakaConfig.instance.smoothOn(AlpakaConfig.instance.notificationSmoothFont))
        graphics.text(font, title, textX, y + PAD, faded(accent, shown), shadow)
        for (line in notice.body.indices) {
            graphics.text(font, notice.body[line], textX, y + PAD + LINE + line * LINE, faded(BODY_TEXT, shown), shadow)
        }
        if (notice.actions.isNotEmpty()) {
            // Over a screen the whole box takes the clicks that land on it, so none reaches the
            // menu underneath; the buttons are checked before it.
            if (drawingOverScreen) synchronized(hits) { hits.add(Hit(notice.id, x, y, WIDTH, height, null)) }
            drawActions(graphics, font, notice, x, y + PAD + notice.body.size * LINE + GLYPH_HEIGHT + ACTION_GAP, shown, accent)
        }

        // The time left, as a hairline along the bottom edge that runs down from full while the
        // notice waits: full while sliding in, empty once the slide out begins. Inset on either side
        // so it ends before the panel's rounded corners, and thinning towards its tip. Track and
        // fill are both rounded rods, so neither has ends cut off square.
        val barY = y + height - BAR
        val barLeft = x + BAR_INSET
        val barWidth = WIDTH - 2 * BAR_INSET
        ModernGuiUtils.drawRoundedRect(graphics, barLeft, barY, barWidth, BAR, 1, faded(BAR_TRACK, shown))
        val remaining = ((notice.retireAtMs - SLIDE_MS - now).toFloat() / notice.holdMs.toFloat()).coerceIn(0.0f, 1.0f)
        val filled = (barWidth * remaining).roundToInt()
        if (filled > 0) {
            // One rod whose left corners carry full strength and right corners a little over half:
            // the shader blends the corner colors across the quad, so the fade runs smoothly to
            // the tip instead of in visible steps.
            val root = faded(withAlpha(accent, 0xFF), shown)
            val tip = faded(withAlpha(accent, BAR_TIP_ALPHA), shown)
            if (graphics is AlpakaGuiElementSink) {
                val toScreen = Minecraft.getInstance().window.guiScale.toFloat()
                graphics.`alpaka$submitElement`(GradientRoundedRectRenderState(
                    Matrix3x2f(graphics.pose()), barLeft, barY, barLeft + filled, barY + BAR, Math.round(toScreen), 0,
                    root, tip, tip, root, toScreen, graphics.`alpaka$currentScissor`()))
            } else {
                ModernGuiUtils.drawRoundedRect(graphics, barLeft, barY, filled, BAR, 1, root)
            }
        }
    }

    /**
     * The notice's buttons in a row under its text: the label, then the key in a small cap. The
     * primary one carries the accent as the menus' primary buttons do; any of them lights up under
     * the cursor, which is only free over a screen.
     */
    private fun drawActions(graphics: GuiGraphicsExtractor, font: Font, notice: Notice, x: Int, top: Int, shown: Float, accent: Int) {
        val smooth = AlpakaConfig.instance.smoothOn(AlpakaConfig.instance.notificationSmoothFont)
        val mc = Minecraft.getInstance()
        val mouseX = if (drawingOverScreen) mc.mouseHandler.getScaledXPos(mc.window) else Double.NaN
        val mouseY = if (drawingOverScreen) mc.mouseHandler.getScaledYPos(mc.window) else Double.NaN
        val shadow = HudPanel.DENSE_PANEL_TEXT_SHADOW
        var left = x + PAD
        for (action in notice.actions) {
            val label = HudPanel.text(Component.literal(action.label), smooth)
            val key = HudPanel.text(Component.literal(action.key.uppercaseChar().toString()), smooth)
            val labelWidth = font.width(label)
            val keyWidth = font.width(key)
            // A glyph's width includes the column of space after it, which the cap leaves out.
            val capWidth = keyWidth + 3
            val width = ACTION_PAD + labelWidth + KEY_GAP + capWidth + KEY_END
            val hover = mouseX >= left && mouseX < left + width && mouseY >= top && mouseY < top + ACTION_H
            val fill = when {
                action.primary -> withAlpha(accent, if (hover) PRIMARY_ALPHA_HOVER else PRIMARY_ALPHA)
                hover -> ACTION_FILL_HOVER
                else -> ACTION_FILL
            }
            ModernGuiUtils.drawRoundedRect(graphics, left, top, width, ACTION_H, 3, faded(fill, shown))
            val text = when {
                hover -> AlpakaStyle.HUD_TEXT
                action.primary -> withAlpha(accent, 0xFF)
                else -> BODY_TEXT
            }
            graphics.text(font, label, left + ACTION_PAD, top + 3, faded(text, shown), shadow)
            val capX = left + width - KEY_END - capWidth
            ModernGuiUtils.drawRoundedRect(graphics, capX, top + 2, capWidth, ACTION_H - 4, 2, faded(KEY_CAP, shown))
            graphics.text(font, key, capX + 2, top + 3, faded(KEY_TEXT, shown), shadow)
            if (drawingOverScreen) synchronized(hits) { hits.add(Hit(notice.id, left, top, width, ACTION_H, action)) }
            left += width + ACTION_SPACING
        }
    }

    /** Where a notice drawn over a screen was, and the button there; null for the box around them. */
    private class Hit(val noticeId: Long, val x: Int, val y: Int, val width: Int, val height: Int, val action: Action?) {
        fun contains(mouseX: Double, mouseY: Double) = mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height
    }

    private val hits = ArrayList<Hit>()
    private var hitsAtMs = 0L
    /** Set when a press landed on a notice, so the release that follows does not reach the menu either. */
    private var pressTaken = false

    /** Hits older than this belong to a frame that is gone: the screen closed, or the notice left. */
    private const val HITS_FRESH_MS = 250L

    /**
     * Hooks the notices with buttons into every screen: drawn over it, and clicked there. Called
     * once while the mod starts.
     */
    @JvmStatic
    fun register() {
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            ScreenEvents.afterExtract(screen).register { s, graphics, _, _, _ -> renderActionsOverScreen(s, graphics) }
            ScreenMouseEvents.allowMouseClick(screen).register { _, event ->
                if (!clickAt(event.x(), event.y(), event.button())) return@register true
                pressTaken = true
                false
            }
            ScreenMouseEvents.allowMouseRelease(screen).register { _, _ ->
                if (!pressTaken) return@register true
                pressTaken = false
                false
            }
        }
    }

    /**
     * A click over a screen. True when it landed on a notice drawn there, which then keeps it from
     * the screen; a left click on a button answers the notice.
     */
    @JvmStatic
    fun clickAt(mouseX: Double, mouseY: Double, button: Int): Boolean {
        val hit: Hit
        synchronized(hits) {
            if (hits.isEmpty() || System.currentTimeMillis() - hitsAtMs > HITS_FRESH_MS) return false
            hit = hits.firstOrNull { it.action != null && it.contains(mouseX, mouseY) }
                ?: hits.firstOrNull { it.contains(mouseX, mouseY) }
                ?: return false
        }
        val action = hit.action
        if (action != null && button == MouseButtons.LEFT) {
            AlpakaStyle.click()
            press(hit.noticeId, action)
        }
        return true
    }

    /**
     * A key press with no screen open. True when it was the letter of a button on a notice that is
     * up - the newest one with such a button - which then answers it and goes no further.
     */
    @JvmStatic
    fun onKey(key: Int, keycode: Int, repeat: Boolean): Boolean {
        val mc = Minecraft.getInstance()
        if (mc.gui.screen() != null || mc.player == null || !drawnOnHud()) return false
        val letter = keyLetter(key, keycode)
        if (letter == 0.toChar()) return false
        val now = System.currentTimeMillis()
        val found = synchronized(active) {
            active.asReversed().firstNotNullOfOrNull { notice ->
                if (notice.retiring || now >= notice.retireAtMs - SLIDE_MS) null
                else notice.actions.firstOrNull { it.key.lowercaseChar() == letter }?.let { notice to it }
            }
        } ?: return false
        // A held key's repeats are taken as well, so nothing else sees them, but act only once.
        if (!repeat) press(found.first.id, found.second)
        return true
    }

    /**
     * The lower-case letter a key types on the player's layout, or 0. A layout without a Latin
     * letter there (Cyrillic, say) falls back to the key's place on a US keyboard.
     */
    @JvmStatic
    fun keyLetter(key: Int, keycode: Int): Char {
        if (keycode >= 'a'.code && keycode <= 'z'.code) return keycode.toChar()
        // The letters' scancodes run A to Z in a row.
        if (key >= InputConstants.KEY_A && key <= InputConstants.KEY_Z) return 'a' + (key - InputConstants.KEY_A)
        return 0.toChar()
    }

    /** Takes the notice away, then runs the button's action. */
    private fun press(noticeId: Long, action: Action) {
        dismiss(noticeId)
        synchronized(hits) { hits.removeAll { it.noticeId == noticeId } }
        action.onPress.run()
    }

    /**
     * The plain panel, for when the blurred one is off: a dark rounded box with a soft shadow, the
     * same shape as the blurred panel. Both fade with the notice, so the box arrives with its text.
     */
    private fun drawPanel(graphics: GuiGraphicsExtractor, x: Int, y: Int, height: Int, shown: Float) {
        ModernGuiUtils.drawPanelShadow(graphics, x, y, WIDTH, height, HudPanel.RADIUS, shown)
        ModernGuiUtils.drawRoundedRect(graphics, x, y, WIDTH, height, HudPanel.RADIUS, faded(PANEL, shown))
    }
}
