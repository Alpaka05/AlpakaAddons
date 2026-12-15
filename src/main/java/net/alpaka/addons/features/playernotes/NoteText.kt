package net.alpaka.addons.features.playernotes

import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.FontDescription
import net.minecraft.network.chat.MutableComponent
import net.minecraft.resources.Identifier

/**
 * A note as text: the tag symbol, the tags in their colors and the note's line, the way the tab
 * list, chat hovers, Party Finder tooltips and the party notice show it.
 */
object NoteText {
    /** The mod's own glyph of a small tag (assets/alpaka/font/player_notes.json), tinted by the text color. */
    private val FONT = FontDescription.Resource(Identifier.fromNamespaceAndPath("alpaka", "player_notes"))
    private const val ICON = ""

    /** The symbol's color for a note with text but no tag. */
    const val NEUTRAL = 0xFFD8D8D8.toInt()
    private const val SOFT = 0xAAAAAA
    private const val DIM = 0x777777

    /** The color that stands for the note: its first tag's, in the order of the tag list. */
    @JvmStatic
    fun color(note: PlayerNote): Int = PlayerNotesStore.leadingTag(note)?.color ?: NEUTRAL

    /** The tag symbol in the note's color. Built on an empty root, so text after it keeps its own font. */
    @JvmStatic
    fun icon(color: Int): MutableComponent =
        Component.empty().append(Component.literal(ICON).withStyle { it.withFont(FONT).withColor(color and 0xFFFFFF) })

    /** "Good Healer, Carry", each in its color; empty for a note without tags. */
    @JvmStatic
    fun tags(note: PlayerNote): MutableComponent {
        val out = Component.empty()
        PlayerNotesStore.tagsOf(note).forEachIndexed { i, tag ->
            if (i > 0) out.append(Component.literal(", ").withColor(DIM))
            out.append(Component.literal(tag.name).withColor(tag.color and 0xFFFFFF))
        }
        return out
    }

    /** The note's text cut to [max] characters, with an ellipsis where it was cut. */
    @JvmStatic
    fun shortText(note: PlayerNote, max: Int): String {
        val text = note.text.trim()
        return if (text.length <= max) text else text.substring(0, max - 1).trimEnd() + "…"
    }

    /**
     * One line for a tooltip or a notice: the symbol, the tags and the text after a dash, as far as
     * [maxText] characters of it.
     */
    @JvmStatic
    fun summary(note: PlayerNote, maxText: Int): MutableComponent {
        val line = Component.empty().append(icon(color(note))).append(" ")
        val hasTags = PlayerNotesStore.tagsOf(note).isNotEmpty()
        if (hasTags) line.append(tags(note))
        if (note.text.isNotBlank()) {
            if (hasTags) line.append(Component.literal(" - ").withColor(DIM))
            line.append(Component.literal(shortText(note, maxText)).withStyle(ChatFormatting.ITALIC).withColor(SOFT))
        }
        return line
    }

    /**
     * What a name's hover in chat gets: a line "Your Note", the tags and the text, wrapped by the
     * tooltip itself, and how to change it.
     */
    @JvmStatic
    fun hover(note: PlayerNote, name: String): MutableComponent {
        val out = Component.empty()
        out.append(icon(color(note))).append(Component.literal(" Your Note on $name").withColor(SOFT))
        if (PlayerNotesStore.tagsOf(note).isNotEmpty()) out.append("\n").append(tags(note))
        if (note.text.isNotBlank()) {
            out.append("\n").append(Component.literal(note.text.trim()).withStyle(ChatFormatting.ITALIC).withColor(0xDDDDDD))
        }
        out.append("\n").append(Component.literal("Right-click the name to edit").withColor(DIM))
        return out
    }
}
