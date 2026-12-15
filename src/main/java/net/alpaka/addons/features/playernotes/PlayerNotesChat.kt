package net.alpaka.addons.features.playernotes

import net.alpaka.addons.utils.MouseButtons
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.ChatComponent
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.contents.PlainTextContents
import java.util.Collections
import java.util.WeakHashMap

/**
 * Notes in chat: the hover over a noted player's name gets the note added below whatever Hypixel
 * shows there, and a right-click on a name in the open chat opens the note editor for that player.
 *
 * The hover goes on the copy of a message that is drawn (ChatComponentMixin), never on the stored
 * message, so Copy Chat, the chat tabs and the chat log keep Hypixel's text. A changed note
 * re-wraps the chat, which builds the copies again.
 *
 * Hypixel puts a click event on a name in player chat, "/socialoptions Name", and that is where the
 * note goes. A line without one (a party join, some channels) gets the note on the name's letters,
 * found in the text.
 */
object PlayerNotesChat {
    /** The hovers put on names, to the name each is about; for the right-click. */
    private val OURS: MutableMap<HoverEvent, String> = Collections.synchronizedMap(WeakHashMap())

    /**
     * The drawn copy [line] with notes in its names' hovers, or null when no noted player is in it.
     * The names are read from [source], the message as Hypixel sent it: the copy may already wear
     * another guild tag or a bridge bot's new layout.
     */
    @JvmStatic
    fun withNotes(source: Component, line: Component): Component? {
        if (!PlayerNotesFeature.chatEnabled() || PlayerNotesStore.isEmpty()) return null
        return rewrite(source, line)
    }

    private class State(val wanted: MutableList<String>) {
        var changed = false
        val hovers = HashMap<String, Component>()
    }

    /** As [withNotes] on a line as Hypixel sent it, whatever the settings; for the tests. */
    @JvmStatic
    fun rewrite(line: Component): Component? = rewrite(line, line)

    private fun rewrite(source: Component, line: Component): Component? {
        val plain = stripCodes(source.string)
        // Names the line is about, for when Hypixel marked none of them with a click event.
        val named = LinkedHashSet<String>()
        PlayerNames.chatSender(plain)?.let { named.add(it) }
        named.addAll(PlayerNames.partyJoins(plain))
        val wanted = named.filter { PlayerNotesStore.findByName(it) != null }.toMutableList()
        if (wanted.isEmpty() && !hasNotedClick(line)) return null
        val state = State(wanted)
        val out = copy(line, Style.EMPTY, state)
        return if (state.changed) out else null
    }

    private fun hasNotedClick(node: Component): Boolean {
        val name = clickName(node.style)
        if (name != null && PlayerNotesStore.findByName(name) != null) return true
        return node.siblings.any { hasNotedClick(it) }
    }

    /** The name a click event on a name is about: Hypixel's "/socialoptions Name", or "/viewprofile" with its hover. */
    private fun clickName(style: Style): String? {
        val click = style.clickEvent as? ClickEvent.RunCommand ?: return null
        PlayerNames.fromSocialOptions(click.command())?.let { return it }
        if (PlayerNames.viewProfileId(click.command()) == null) return null
        val hover = style.hoverEvent as? HoverEvent.ShowText ?: return null
        return PlayerNames.fromProfileHover(stripCodes(hover.value().string))
    }

    /**
     * A copy of [node] with notes added: on the node whose click event names a noted player, or on
     * the letters of a wanted name in the node's text. [inherited] is the style the node's parents
     * pass down, so a hover already over the name is kept and added to.
     */
    private fun copy(node: Component, inherited: Style, state: State): MutableComponent {
        var style = node.style
        val effective = style.applyTo(inherited)
        val clicked = clickName(effective)
        if (clicked != null) {
            state.wanted.removeIf { it.equals(clicked, ignoreCase = true) }
            // Only where the click event is the node's own: its children inherit what it gets.
            if (node.style.clickEvent != null) {
                PlayerNotesStore.findByName(clicked)?.let { note ->
                    style = style.withHoverEvent(hoverWithNote(effective.hoverEvent, note, clicked, state) ?: return@let)
                    state.changed = true
                }
            }
        }
        val contents = node.contents
        if (contents is PlainTextContents.LiteralContents && state.wanted.isNotEmpty()) {
            val text = contents.text()
            for (name in state.wanted) {
                val at = wordIndex(text, name)
                if (at < 0) continue
                val note = PlayerNotesStore.findByName(name) ?: continue
                val hover = hoverWithNote(effective.hoverEvent, note, name, state) ?: continue
                state.wanted.remove(name)
                state.changed = true
                val end = at + name.length
                // The node's style on a parent, its text in three parts under it: everything looks as
                // it did, and the name's letters alone get the hover. Formatting codes written into
                // the text carry over into the parts after them.
                val out = Component.empty().setStyle(style)
                if (at > 0) out.append(Component.literal(text.substring(0, at)))
                out.append(Component.literal(legacyState(text.substring(0, at)) + text.substring(at, end))
                    .setStyle(Style.EMPTY.withHoverEvent(hover)))
                if (end < text.length) out.append(Component.literal(legacyState(text.substring(0, end)) + text.substring(end)))
                for (sibling in node.siblings) out.append(copy(sibling, effective, state))
                return out
            }
        }
        val out = MutableComponent.create(contents).setStyle(style)
        for (sibling in node.siblings) out.append(copy(sibling, effective, state))
        return out
    }

    /**
     * The hover a noted name gets: the one already there with the note below it, or the note alone.
     * Null when the name already has a hover of another kind (an item, an entity), which stays.
     */
    private fun hoverWithNote(existing: HoverEvent?, note: PlayerNote, name: String, state: State): HoverEvent? {
        if (existing != null && existing !is HoverEvent.ShowText) return null
        val ours = state.hovers.getOrPut(name.lowercase()) { NoteText.hover(note, note.name.ifEmpty { name }) }
        val text = if (existing is HoverEvent.ShowText) {
            Component.empty().append(existing.value()).append("\n\n").append(ours)
        } else ours
        val event = HoverEvent.ShowText(text)
        OURS[event] = name
        return event
    }

    /** Where [name] stands in [text] as a whole name, not inside a longer one; formatting codes count as gaps. */
    @JvmStatic
    fun wordIndex(text: String, name: String): Int {
        var from = 0
        while (true) {
            val at = text.indexOf(name, from, ignoreCase = true)
            if (at < 0) return -1
            val end = at + name.length
            val before = at == 0 || !isNameChar(text[at - 1]) || (at >= 2 && text[at - 2] == '§')
            val after = end >= text.length || !isNameChar(text[end]) || text[end] == '§'
            if (before && after) return at
            from = at + 1
        }
    }

    private fun isNameChar(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_'

    /**
     * The formatting codes in effect at the end of [text], as codes to start the next part with: the
     * last color and the styles after it (a color code ends bold and the like in Hypixel's format).
     */
    @JvmStatic
    fun legacyState(text: String): String {
        var color = ""
        val styles = StringBuilder()
        var i = 0
        while (i < text.length - 1) {
            if (text[i] == '§') {
                val code = text[i + 1].lowercaseChar()
                when {
                    code in '0'..'9' || code in 'a'..'f' -> { color = "§$code"; styles.setLength(0) }
                    code == 'r' -> { color = ""; styles.setLength(0) }
                    code in 'k'..'o' -> styles.append('§').append(code)
                }
                i += 2
            } else i++
        }
        return color + styles
    }

    private fun stripCodes(text: String): String =
        if (text.indexOf('§') < 0) text else text.replace(Regex("§."), "")

    // ------------------------------------------------------------------------------ right-click

    /**
     * A click in the open chat. True when it was a right-click on a player's name, which then opens
     * that player's note and is used up; Copy Chat still takes a right-click anywhere else.
     */
    @JvmStatic
    fun handleClick(button: Int, x: Double, y: Double): Boolean {
        if (button != MouseButtons.RIGHT || !PlayerNotesFeature.enabled()) return false
        val mc = Minecraft.getInstance()
        val screen = mc.gui.screen() as? ChatScreen ?: return false
        val finder = StyleUnderMouse(mc.font, x.toInt(), y.toInt())
        mc.gui.hud.chat.captureClickableText(finder, mc.window.guiScaledHeight, mc.gui.hud.guiTicks,
            ChatComponent.DisplayMode.FOREGROUND)
        val name = nameUnder(finder.result() ?: return false) ?: return false
        PlayerNotesFeature.openEditor(screen, listOf(name))
        return true
    }

    /** The player a piece of chat text is the name of, going by its click event or hover. */
    private fun nameUnder(style: Style): String? {
        clickName(style)?.let { return it }
        val hover = style.hoverEvent ?: return null
        OURS[hover]?.let { return it }
        if (hover is HoverEvent.ShowText) return PlayerNames.fromProfileHover(stripCodes(hover.value().string))
        return null
    }
}
