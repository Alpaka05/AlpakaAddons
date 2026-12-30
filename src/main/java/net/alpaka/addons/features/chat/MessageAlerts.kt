package net.alpaka.addons.features.chat

import net.alpaka.addons.client.gui.MenuAnimations
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.notification.AlpakaNotifications
import net.alpaka.addons.features.sound.CustomSoundFeature
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.locale.Language
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import net.minecraft.util.FormattedCharSequence
import java.util.Optional
import kotlin.math.roundToInt

/**
 * The alerts of the Message Filter: a filter can put a message it matches up as a title or as one of
 * the mod's notifications, with a sound, whether or not it also hides the message from the chat.
 *
 * The title is drawn here rather than handed to vanilla, which has only one: ours would wipe a title
 * of Hypixel's, and change how long its next ones stay. Drawn here it can also wrap or shrink a long
 * chat line until it fits the screen. Other features show their own titles through [showTitle].
 */
object MessageAlerts {

    /** Stands in for a filter's own words where an alert cannot do without any. */
    const val DEFAULT_HEADING = "Chat Alert"

    /** The same message again within this time raises no second alert. */
    private const val REPEAT_WINDOW_MS = 1500L

    // Vanilla's own title timing: 10 ticks in, 70 up, 20 out.
    private const val FADE_IN_MS = 500L
    private const val STAY_MS = 3500L
    private const val FADE_OUT_MS = 1000L

    /** Vanilla's title is 4 times the text size; words too wide for that take the next one. */
    private val TITLE_SCALES = intArrayOf(4, 3, 2)

    /** The message is as large as vanilla's subtitle while it takes no more than this many lines. */
    private const val LARGE_LINES = 2
    private const val SMALL_LINES = 3
    private const val LINE_HEIGHT = 10

    /** Where vanilla puts its subtitle, in its own pixels below the middle. */
    private const val MESSAGE_Y = 5

    /** Kept free at either side of the screen. */
    private const val SIDE_MARGIN = 10

    /** How far above the middle the server's title reaches, with a little air. */
    private const val SERVER_TITLE_TOP = 45

    private class Shown(val title: Component?, val message: Component?, val at: Long)

    private var shown: Shown? = null
    private var lastText = ""
    private var lastAtMs = 0L

    @JvmStatic
    fun register() {
        ClientReceiveMessageEvents.GAME.register { message, overlay -> if (!overlay) onMessage(message) }
        // A message the filter hides, or another mod does, arrives here instead and still alerts.
        ClientReceiveMessageEvents.GAME_CANCELED.register { message, overlay -> if (!overlay) onMessage(message) }
        ClientReceiveMessageEvents.CHAT.register { message, _, _, _, _ -> onMessage(message) }
        ClientReceiveMessageEvents.CHAT_CANCELED.register { message, _, _, _, _ -> onMessage(message) }
    }

    private fun onMessage(message: Component) {
        val config = AlpakaConfig.instance
        if (!config.messageFilterEnabled) return
        val filters = config.messageFilterCustom ?: return
        // Without an alert there is no need to flatten every line of chat to a String.
        if (filters.none { it != null && it.enabled && it.alert() != CustomMessageFilter.Alert.OFF }) return
        val text = SkyblockUtils.cleanColor(message.string)
        val filter = alertFor(text, filters) ?: return

        val now = System.currentTimeMillis()
        if (text == lastText && now - lastAtMs < REPEAT_WINDOW_MS) return
        lastText = text
        lastAtMs = now
        raise(filter, message)
    }

    /** The first filter that alerts about this color-stripped message, or null. One message, one alert. */
    @JvmStatic
    fun alertFor(text: String, filters: List<CustomMessageFilter?>): CustomMessageFilter? =
        filters.firstOrNull { it != null && it.alert() != CustomMessageFilter.Alert.OFF && it.matches(text) }

    /**
     * What stands above the message, or alone without it: the filter's own words, or null for a title
     * that is only the message. A notification always has a heading, and an alert always says something.
     */
    @JvmStatic
    fun headingOf(filter: CustomMessageFilter): String? = filter.title().trim().ifEmpty {
        if (filter.showMessage && filter.alert() == CustomMessageFilter.Alert.TITLE) null else DEFAULT_HEADING
    }

    private fun raise(filter: CustomMessageFilter, message: Component) {
        val heading = headingOf(filter)
        val line = if (filter.showMessage) tidy(message) else null
        when (filter.alert()) {
            CustomMessageFilter.Alert.TITLE -> showTitle(heading, line)
            // Silent itself: which sound plays, or none, is the filter's choice.
            CustomMessageFilter.Alert.NOTIFICATION ->
                AlpakaNotifications.sendLines(heading ?: DEFAULT_HEADING, listOfNotNull(line), sound = false)
            CustomMessageFilter.Alert.OFF -> return
        }
        if (filter.sound >= 0) CustomSoundFeature.playNotificationSound(filter.sound)
    }

    /** Puts up a title, with a line below it or without, in place of the one shown before. */
    @JvmStatic
    fun showTitle(title: String?, line: Component? = null) {
        val heading = title?.let { Component.literal(it).withStyle(ChatFormatting.RED, ChatFormatting.BOLD) }
        shown = Shown(heading, line, System.currentTimeMillis())
    }

    /**
     * The message on one line with its colors: Hypixel centers its notices with spaces and breaks
     * some of them into lines, which would sit crooked in a title. Every run of blanks becomes one
     * space, and the ones at either end go.
     */
    @JvmStatic
    fun tidy(message: Component): Component {
        val out = Component.empty()
        var started = false
        var blank = false
        message.visitWithoutResult({ style: Style, piece: String ->
            val kept = StringBuilder()
            var i = 0
            while (i < piece.length) {
                val c = piece[i]
                if (c == '§' && i + 1 < piece.length) {
                    kept.append(c).append(piece[i + 1])
                    i += 2
                    continue
                }
                if (c.isWhitespace()) {
                    blank = true
                } else {
                    if (blank && started) kept.append(' ')
                    blank = false
                    started = true
                    kept.append(c)
                }
                i++
            }
            if (kept.isNotEmpty()) out.append(Component.literal(kept.toString()).withStyle(style))
            Optional.empty<net.minecraft.util.Unit>()
        }, Style.EMPTY)
        return out
    }

    /** Called every frame from the HUD hook; [serverTitle] says whether vanilla shows a title now. */
    @JvmStatic
    fun render(graphics: GuiGraphicsExtractor, serverTitle: Boolean) {
        val current = shown ?: return
        val age = System.currentTimeMillis() - current.at
        if (age >= FADE_IN_MS + STAY_MS + FADE_OUT_MS) {
            shown = null
            return
        }
        val mc = Minecraft.getInstance()
        if (mc.gui.hud.isHidden || mc.level == null) return
        val alpha = (opacity(age) * 255.0f).roundToInt()
        // The font renderer reads the lowest alphas as opaque.
        if (alpha < 8) return

        val font = mc.font
        val room = graphics.guiWidth() - 2 * SIDE_MARGIN
        // Next to a title of the server's there is only room for a message of one large line.
        val large = current.message?.let { font.split(it, room / 2) } ?: emptyList()
        val messageScale = if (large.size <= if (serverTitle) 1 else LARGE_LINES) 2 else 1
        val lines = if (messageScale == 2 || current.message == null) large else font.split(current.message, room).take(SMALL_LINES)

        val below = (MESSAGE_Y + lines.size * LINE_HEIGHT) * messageScale
        val middle = graphics.guiHeight() / 2 - if (serverTitle) SERVER_TITLE_TOP + below else 0
        val color = (alpha shl 24) or 0xFFFFFF
        graphics.nextStratum()
        // Placed as vanilla places its title and subtitle: just above and just below the crosshair.
        current.title?.let {
            val scale = scaleFor(font.width(it), room, TITLE_SCALES)
            drawLine(graphics, font, Language.getInstance().getVisualOrder(font.substrByWidth(it, room / scale)), middle, -10, scale, color)
        }
        for ((i, line) in lines.withIndex()) drawLine(graphics, font, line, middle, MESSAGE_Y + i * LINE_HEIGHT, messageScale, color)
    }

    private fun opacity(age: Long): Float = MenuAnimations.clamp01(when {
        age < FADE_IN_MS -> age / FADE_IN_MS.toFloat()
        age < FADE_IN_MS + STAY_MS -> 1.0f
        else -> 1.0f - (age - FADE_IN_MS - STAY_MS) / FADE_OUT_MS.toFloat()
    })

    private fun drawLine(graphics: GuiGraphicsExtractor, font: Font, line: FormattedCharSequence, middle: Int, y: Int, scale: Int, color: Int) {
        graphics.pose().pushMatrix()
        graphics.pose().translate((graphics.guiWidth() / 2).toFloat(), middle.toFloat())
        graphics.pose().scale(scale.toFloat(), scale.toFloat())
        graphics.text(font, line, -font.width(line) / 2, y, color, true)
        graphics.pose().popMatrix()
    }

    /** The largest of the scales at which a text this wide fits, or the smallest. */
    @JvmStatic
    fun scaleFor(width: Int, room: Int, scales: IntArray): Int = scales.firstOrNull { width * it <= room } ?: scales.last()
}
