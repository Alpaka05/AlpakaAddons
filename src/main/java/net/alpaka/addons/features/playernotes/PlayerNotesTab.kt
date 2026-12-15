package net.alpaka.addons.features.playernotes

import net.minecraft.client.multiplayer.PlayerInfo
import net.minecraft.network.chat.Component
import java.util.WeakHashMap

/**
 * The tag symbol behind a noted player's name in the tab list.
 *
 * In a lobby the rows are the players themselves, found by account. SkyBlock's tab list is made of
 * rows the server fills with text ("[287] Name ♲"), so there the name is read from the text.
 *
 * The list asks for every row's name several times a frame while it is open, each time as a new
 * component. Which note a row has is kept until the server changes the row's text or a note
 * changes; only the symbol is put behind the fresh name.
 */
object PlayerNotesTab {
    private class Lookup(val display: Component?, val version: Int, val icon: Component?)

    /** Render thread only. */
    private val cache = WeakHashMap<PlayerInfo, Lookup>()

    @JvmStatic
    fun decorate(info: PlayerInfo, shown: Component): Component {
        if (!PlayerNotesFeature.tabListEnabled() || PlayerNotesStore.isEmpty()) return shown
        val version = PlayerNotesStore.version
        val display = info.tabListDisplayName
        var lookup = cache[info]
        if (lookup == null || lookup.display !== display || lookup.version != version) {
            lookup = Lookup(display, version, noteOf(info, shown)?.let { NoteText.icon(NoteText.color(it)) })
            cache[info] = lookup
        }
        val icon = lookup.icon ?: return shown
        return Component.empty().append(shown).append(" ").append(icon)
    }

    private fun noteOf(info: PlayerInfo, shown: Component): PlayerNote? {
        val profile = info.profile
        val id = profile.id()
        // A real player's row: the account is the surest way to the note, and keeps a note off a
        // name someone else has taken.
        if (id != null && id.version() == 4) return PlayerNotesStore.find(id, profile.name())
        val name = PlayerNames.tabRow(net.alpaka.addons.features.tablist.TabListParser.plain(shown)) ?: return null
        return PlayerNotesStore.findByName(name)
    }
}
