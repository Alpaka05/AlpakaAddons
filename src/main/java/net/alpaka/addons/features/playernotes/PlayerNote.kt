package net.alpaka.addons.features.playernotes

import java.util.UUID

/** One tag of the player's own list, such as "Good Healer" in green. */
class NoteTag(
    /** What notes refer to it by; stays when the tag is renamed. */
    @JvmField var id: String = "",
    @JvmField var name: String = "",
    @JvmField var color: Int = DEFAULT_COLOR,
) {
    companion object {
        const val DEFAULT_COLOR = 0xFFB0B0B0.toInt()
        /** How long a tag's name may be: it has to fit a chip in the editor and a line in a tooltip. */
        const val MAX_NAME = 24
    }
}

/**
 * What the player wrote down about another player: tags from their list and a line of text.
 *
 * A note belongs to an account ([uuid]) once one is known. Until then it is found by [name] alone,
 * and the account is filled in the first time the player is seen in the lobby, which is also how a
 * changed name is noticed.
 */
class PlayerNote(
    /** The account as text, or empty while only the name is known. Text so that a hand-edited file stays readable. */
    @JvmField var uuid: String = "",
    /** The name the player had when last seen, as they write it. */
    @JvmField var name: String = "",
) {
    /** The tags, by [NoteTag.id], in the order they were given. */
    @JvmField var tags: MutableList<String> = ArrayList()
    @JvmField var text: String = ""
    /** When the note was last changed by the player, in milliseconds. */
    @JvmField var updated: Long = 0L
    /** Names the account had before, oldest first; shown in the editor after a name change. */
    @JvmField var formerNames: MutableList<String> = ArrayList()
    /**
     * Whether [name] is known to belong to another account now: that account was seen under it. The
     * note then stays out of the lookups by name until its own account is seen again.
     */
    @JvmField var nameTaken: Boolean = false
    /** The skin of the account as the server sent it ("textures" property), for the head in the menus. */
    @JvmField var skin: String = ""
    @JvmField var skinSignature: String = ""

    fun id(): UUID? = if (uuid.isEmpty()) null else PlayerNames.parseUuid(uuid)

    /** Whether there is anything left to keep: a note without tags or text is no note. */
    fun isEmpty(): Boolean = tags.isEmpty() && text.isBlank()

    companion object {
        const val MAX_TEXT = 200
    }
}
