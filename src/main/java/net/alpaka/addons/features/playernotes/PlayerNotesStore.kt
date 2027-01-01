package net.alpaka.addons.features.playernotes

import com.google.gson.GsonBuilder
import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.config.AtomicJsonFile
import net.fabricmc.loader.api.FabricLoader
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * Every note and the player's list of tags, kept in `config/alpaka-player-notes/notes.json` rather
 * than in the settings file: a reset of the settings must not take the notes with it.
 *
 * The notes are looked up by account and by name ([find]); the name lookup is what chat, the tab
 * list and the Party Finder use, since their lines only carry names. [observe] is fed the players
 * the game sees, which fills in a note's account and follows a name change.
 *
 * Only the client thread changes anything. [version] counts the changes, for the caches of the
 * places that show notes.
 */
object PlayerNotesStore {
    /** What the file holds. */
    private class Saved {
        /** For a later change of the format; this is the first. */
        var version: Int = FORMAT
        /** Null when the file has none yet, so that a list the player emptied stays empty. */
        var tags: MutableList<NoteTag>? = null
        var players: MutableList<PlayerNote>? = null
    }

    private const val FORMAT = 1
    private const val MAX_FORMER_NAMES = 5
    private val GSON = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    /** The player's tags, in their order: the first one a note has gives its color where only one fits. */
    @JvmStatic
    var tags: MutableList<NoteTag> = defaultTags()
        private set

    private val notes = ArrayList<PlayerNote>()
    private val byId = HashMap<UUID, PlayerNote>()
    private val byName = HashMap<String, PlayerNote>()

    /** Goes up with every change, observed name changes included. */
    @JvmStatic
    @Volatile
    var version = 0
        private set

    private var file: File? = null

    private fun file(): File = file ?: FabricLoader.getInstance().configDir
        .resolve("alpaka-player-notes").resolve("notes.json").toFile().also { file = it }

    /** Keeps the notes in another file, starting from the defaults; for the tests and the screenshot tour. */
    @JvmStatic
    fun useFile(other: File) {
        file = other
        tags = defaultTags()
        notes.clear()
        reindex()
    }

    // ------------------------------------------------------------------------------- the file

    @JvmStatic
    fun load() {
        val source = file()
        try {
            val json = AtomicJsonFile.read(source) ?: return
            val saved = GSON.fromJson(json, Saved::class.java) ?: return
            tags = sanitizeTags(saved.tags) ?: defaultTags()
            notes.clear()
            for (note in sanitizeNotes(saved.players)) add(note)
            reindex()
        } catch (e: Exception) {
            // Kept aside rather than overwritten by the next save: it may hold notes from months of play.
            val aside = AtomicJsonFile.quarantine(source)
            AlpakaAddons.LOGGER.warn("Could not read the player notes; the file was moved to {}", aside, e)
            tags = defaultTags()
            notes.clear()
            reindex()
        }
    }

    /** Writes the file. Called after every change; a note's text only once the typing is done. */
    @JvmStatic
    fun changed() {
        reindex()
        version++
        save()
    }

    private fun save() {
        val saved = Saved()
        saved.tags = tags
        saved.players = notes
        try {
            AtomicJsonFile.write(file(), GSON.toJson(saved))
        } catch (e: Exception) {
            AlpakaAddons.LOGGER.warn("Could not save the player notes", e)
        }
    }

    /** The default list for a first start: things worth remembering about someone met in a party. */
    private fun defaultTags(): MutableList<NoteTag> = mutableListOf(
        NoteTag("friend", "Friend", 0xFF5BC8FF.toInt()),
        NoteTag("good_healer", "Good Healer", 0xFF6BD66B.toInt()),
        NoteTag("carry", "Carry", 0xFFFFB347.toInt()),
        NoteTag("leaver", "Leaver", 0xFFFF8A50.toInt()),
        NoteTag("toxic", "Toxic", 0xFFFF5555.toInt()),
        NoteTag("scammer", "Scammer", 0xFFD05CE3.toInt()),
    )

    /** A hand-edited or old file may leave things out; Gson then leaves them null. */
    @Suppress("SENSELESS_COMPARISON", "USELESS_ELVIS")
    private fun sanitizeTags(read: List<NoteTag?>?): MutableList<NoteTag>? {
        if (read == null) return null
        val out = ArrayList<NoteTag>()
        val ids = HashSet<String>()
        for (tag in read) {
            if (tag == null) continue
            val name = cleanText(tag.name ?: "", NoteTag.MAX_NAME)
            if (name.isEmpty()) continue
            var id = (tag.id ?: "").trim()
            if (id.isEmpty() || id in ids) id = freeTagId(name, ids)
            ids.add(id)
            // A color written without its alpha would be invisible.
            val color = if (tag.color ushr 24 == 0) tag.color or 0xFF000000.toInt() else tag.color
            out.add(NoteTag(id, name, color))
        }
        return out
    }

    @Suppress("SENSELESS_COMPARISON", "USELESS_ELVIS")
    private fun sanitizeNotes(read: List<PlayerNote?>?): List<PlayerNote> {
        val out = ArrayList<PlayerNote>()
        val known = tags.map { it.id }.toSet()
        for (note in read ?: return out) {
            if (note == null) continue
            val id = PlayerNames.parseUuid(note.uuid ?: "")
            note.uuid = id?.toString() ?: ""
            note.name = (note.name ?: "").trim()
            if (!PlayerNames.isName(note.name)) {
                // Without a name it can only be shown once the account is seen; without either it is lost.
                if (id == null) continue
                note.name = ""
            }
            note.tags = (note.tags ?: ArrayList()).filter { it != null && it in known }.distinct().toMutableList()
            note.text = cleanText(note.text ?: "", PlayerNote.MAX_TEXT)
            note.formerNames = (note.formerNames ?: ArrayList()).filter { PlayerNames.isName(it) }.toMutableList()
            note.skin = note.skin ?: ""
            note.skinSignature = note.skinSignature ?: ""
            if (note.isEmpty()) continue
            // The same account twice: one note, everything of both kept.
            val twin = if (id == null) null else out.firstOrNull { it.uuid == note.uuid }
            if (twin != null) merge(note, twin) else out.add(note)
        }
        return out
    }

    /** Text as typed into a note or a tag's name: one line, no formatting codes, no longer than [max]. */
    @JvmStatic
    fun cleanText(text: String, max: Int): String {
        val sb = StringBuilder()
        // A formatting code goes whole, "§a" and not just its "§": the letter after it is no text.
        var afterCode = false
        text.codePoints().forEach { c ->
            when {
                afterCode -> afterCode = false
                c == '§'.code -> afterCode = true
                c == '\n'.code || c == '\r'.code || c == '\t'.code -> sb.append(' ')
                c < 32 || c == 127 -> {}
                else -> sb.appendCodePoint(c)
            }
        }
        val clean = sb.toString().trim()
        return if (clean.length > max) clean.substring(0, max).trim() else clean
    }

    // ---------------------------------------------------------------------------- lookups

    @JvmStatic
    fun all(): List<PlayerNote> = notes

    @JvmStatic
    fun isEmpty(): Boolean = notes.isEmpty()

    /** The note on an account, or failing that on a name; null when there is none. */
    @JvmStatic
    fun find(id: UUID?, name: String?): PlayerNote? {
        if (id != null) byId[id]?.let { return it }
        if (name == null) return null
        val byName = byName[PlayerNames.key(name)] ?: return null
        // Known to be someone else's account: the name is not who the note is about.
        if (id != null && byName.uuid.isNotEmpty() && byName.uuid != id.toString()) return null
        return byName
    }

    @JvmStatic
    fun findByName(name: String): PlayerNote? = byName[PlayerNames.key(name)]

    @JvmStatic
    fun tag(id: String): NoteTag? = tags.firstOrNull { it.id == id }

    /** The note's tags in the order of the list, which is the order they are shown in. */
    @JvmStatic
    fun tagsOf(note: PlayerNote): List<NoteTag> = tags.filter { it.id in note.tags }

    /** The note's first tag in the list's order: its color stands for the note where only one fits. */
    @JvmStatic
    fun leadingTag(note: PlayerNote): NoteTag? = tags.firstOrNull { it.id in note.tags }

    // ---------------------------------------------------------------------------- changes

    /**
     * Keeps a note that got its first tag or text and returns the note that holds it now: itself,
     * or the note that already existed on the player, with the new one put into it.
     */
    @JvmStatic
    fun keep(note: PlayerNote): PlayerNote {
        if (notes.any { it === note }) return note
        val existing = find(note.id(), note.name)
        val kept = if (existing != null && existing !== note) {
            merge(note, existing)
            existing
        } else {
            add(note)
            note
        }
        changed()
        return kept
    }

    @JvmStatic
    fun remove(note: PlayerNote) {
        if (notes.removeIf { it === note }) changed()
    }

    private fun add(note: PlayerNote) {
        notes.add(note)
    }

    /** Puts what [from] holds into [into]: its tags after the others, its text after a slash. */
    private fun merge(from: PlayerNote, into: PlayerNote) {
        for (tag in from.tags) if (tag !in into.tags) into.tags.add(tag)
        val a = into.text.trim()
        val b = from.text.trim()
        into.text = when {
            a.isEmpty() -> b
            b.isEmpty() || a.equals(b, ignoreCase = true) -> a
            else -> cleanText("$a / $b", PlayerNote.MAX_TEXT)
        }
        into.updated = maxOf(into.updated, from.updated)
        for (former in from.formerNames + from.name) {
            if (PlayerNames.isName(former) && !former.equals(into.name, ignoreCase = true)
                && into.formerNames.none { it.equals(former, ignoreCase = true) }) into.formerNames.add(former)
        }
        while (into.formerNames.size > MAX_FORMER_NAMES) into.formerNames.removeAt(0)
        if (into.skin.isEmpty()) {
            into.skin = from.skin
            into.skinSignature = from.skinSignature
        }
        notes.removeIf { it === from }
    }

    /**
     * A player the game saw: [name] on account [id], from the server's player list. Fills in the
     * account of a note known by name only, follows a name change and notices a name that moved to
     * another account. Returns whether anything changed; the file is written then.
     */
    @JvmStatic
    fun observe(name: String, id: UUID, skin: String?, skinSignature: String?): Boolean {
        if (!PlayerNames.isName(name)) return false
        var changed = false
        val owner = byId[id]
        val named = byName[PlayerNames.key(name)]
        if (owner != null) {
            if (owner.name != name) {
                if (owner.name.isNotEmpty() && !owner.name.equals(name, ignoreCase = true)
                    && owner.formerNames.none { it.equals(owner.name, ignoreCase = true) }) {
                    owner.formerNames.add(owner.name)
                    while (owner.formerNames.size > MAX_FORMER_NAMES) owner.formerNames.removeAt(0)
                }
                owner.formerNames.removeIf { it.equals(name, ignoreCase = true) }
                owner.name = name
                changed = true
            }
            if (owner.nameTaken) {
                owner.nameTaken = false
                changed = true
            }
            if (named != null && named !== owner) {
                // A note written by name before the account was known: it was about this player.
                if (named.uuid.isEmpty()) merge(named, owner) else named.nameTaken = true
                changed = true
            }
            changed = updateSkin(owner, skin, skinSignature) || changed
        } else if (named != null) {
            if (named.uuid.isEmpty()) {
                named.uuid = id.toString()
                named.name = name
                updateSkin(named, skin, skinSignature)
            } else {
                // Its account goes by another name now, and someone else has taken this one.
                named.nameTaken = true
            }
            changed = true
        }
        if (changed) changed()
        return changed
    }

    private fun updateSkin(note: PlayerNote, skin: String?, signature: String?): Boolean {
        if (skin.isNullOrEmpty() || skin == note.skin) return false
        note.skin = skin
        note.skinSignature = signature ?: ""
        return true
    }

    private fun reindex() {
        byId.clear()
        byName.clear()
        for (note in notes) {
            note.id()?.let { byId[it] = note }
        }
        for (note in notes) {
            if (note.name.isEmpty() || note.nameTaken) continue
            val key = PlayerNames.key(note.name)
            val other = byName[key]
            // Two notes under one name: the one whose account is known is the one meant.
            if (other == null || (other.uuid.isEmpty() && note.uuid.isNotEmpty())) byName[key] = note
        }
    }

    // ------------------------------------------------------------------------------- tags

    @JvmStatic
    fun addTag(name: String, color: Int): NoteTag {
        val tag = NoteTag(freeTagId(name, tags.map { it.id }.toSet()), cleanText(name, NoteTag.MAX_NAME), color)
        tags.add(tag)
        changed()
        return tag
    }

    /** Deletes a tag from the list and from every note; a note left with nothing goes too. */
    @JvmStatic
    fun removeTag(tag: NoteTag) {
        tags.remove(tag)
        for (note in notes) note.tags.remove(tag.id)
        notes.removeIf { it.isEmpty() }
        changed()
    }

    /** How many notes carry the tag. */
    @JvmStatic
    fun uses(tag: NoteTag): Int = notes.count { tag.id in it.tags }

    @JvmStatic
    fun moveTag(from: Int, to: Int) {
        if (from !in tags.indices || to !in tags.indices || from == to) return
        tags.add(to, tags.removeAt(from))
        changed()
    }

    /** A name no other tag has: "New Tag", "New Tag 2", ... */
    @JvmStatic
    fun freeTagName(base: String): String {
        if (tags.none { it.name.equals(base, ignoreCase = true) }) return base
        var n = 2
        while (tags.any { it.name.equals("$base $n", ignoreCase = true) }) n++
        return "$base $n"
    }

    private fun freeTagId(name: String, taken: Set<String>): String {
        val base = name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "tag" }
        if (base !in taken) return base
        var n = 2
        while ("${base}_$n" in taken) n++
        return "${base}_$n"
    }
}
