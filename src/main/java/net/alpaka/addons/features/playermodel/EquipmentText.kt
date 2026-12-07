package net.alpaka.addons.features.playermodel

import net.alpaka.addons.utils.SkyblockUtils
import net.minecraft.network.chat.Component
import java.util.Locale

/**
 * What Hypixel's menus and chat say about the player's SkyBlock equipment (necklace, cloak, belt,
 * gloves or bracelet). Text only, so it can be tested without a game.
 *
 * The menus and slots are the ones the other SkyBlock mods read: SkyHanni's `CurrentEquipmentApi`,
 * `EquipmentWardrobeApi` and `LoadoutApi`, Skyblocker's `SkyBlockEquipmentUpdater` and NEU's
 * `EquipmentOverlay`. Hypixel sends the equipment to the client in nothing else.
 */
internal object EquipmentText {

    /** The four equipment slots, top to bottom as every menu lists them. */
    enum class Kind(vararg val words: String) {
        NECKLACE("NECKLACE"),
        CLOAK("CLOAK"),
        BELT("BELT"),
        GLOVES("GLOVES", "BRACELET"),
    }

    /** One slot of a menu as far as this needs it: the item's plain name and lore, or null for air. */
    class SlotView(val name: String, val lore: List<String>, val glassPane: Boolean)

    /** Which menu is open, by its title. */
    enum class Menu { STATS, LOADOUTS, EQUIPMENT_SETS }

    /** "Stats & Equipment" (the SkyBlock Menu's, /equipment's), formerly "Your Equipment and Stats". */
    private val STATS_TITLE = Regex("""^(?:Stats & Equipment|Your Equipment and Stats)""")
    /** "Loadouts", or paged "(1/3) Loadouts". */
    private val LOADOUTS_TITLE = Regex("""^(?:\(\d+/\d+\) )?Loadouts$""")
    /** The equipment wardrobe, "(1/2) Equipment Sets". */
    private val SETS_TITLE = Regex("""^(?:\((\d+)/\d+\) )?Equipment Sets$""")

    /**
     * Where Stats & Equipment and Loadouts show what is worn: the second column, rows two to five
     * (the armor sits in the column right of it).
     */
    val WORN_SLOTS = intArrayOf(10, 19, 28, 37)

    /** The equipment wardrobe's buttons under the nine sets of a page; the worn set's says "Slot 3: Equipped". */
    const val SET_BUTTONS = 36
    private val EQUIPPED_BUTTON = Regex("""^Slot \d+: Equipped""")

    /** "You equipped a Snowy Gillsplash Cloak!", after a right-click with the piece in hand. */
    private val CHAT_EQUIP = Regex("""^You equipped an? (.+)!$""")

    /**
     * The line that names an item's rarity and type, "LEGENDARY NECKLACE", "EPIC DUNGEON CLOAK", with
     * the recombobulator's scrambled letter on either side or not.
     */
    private val TYPE_LINE = Regex(
        """\b(?:COMMON|UNCOMMON|RARE|EPIC|LEGENDARY|MYTHIC|DIVINE|SPECIAL|VERY SPECIAL|ULTIMATE|ADMIN)\b.*?\b(NECKLACE|CLOAK|BELT|GLOVES|BRACELET)\b"""
    )

    fun menu(title: String): Menu? = when {
        STATS_TITLE.containsMatchIn(title) -> Menu.STATS
        LOADOUTS_TITLE.matches(title) -> Menu.LOADOUTS
        SETS_TITLE.matches(title) -> Menu.EQUIPMENT_SETS
        else -> null
    }

    /** The equipment wardrobe's page, 1 for an unpaged title. */
    fun setsPage(title: String): Int = SETS_TITLE.find(title)?.groups?.get(1)?.value?.toIntOrNull() ?: 1

    /** The equipment slot an item goes into, by the type its lore names; null for anything else. */
    fun kind(lore: List<String>): Kind? {
        // From the bottom: the type line is the last line, unless a menu added hints under it.
        for (i in lore.indices.reversed()) {
            val match = kindOfLine(lore[i])
            if (match != null) return match
        }
        return null
    }

    /** Same as [kind], reading directly from vanilla lore components without allocating a string list. */
    fun kindOfComponents(lore: List<Component>): Kind? {
        for (i in lore.indices.reversed()) {
            val match = kindOfLine(lore[i].string)
            if (match != null) return match
        }
        return null
    }

    private fun kindOfLine(line: String): Kind? {
        // Fast zero-alloc rejection: every equipment type line contains one of these five words.
        if (!couldHaveKindWord(line)) return null
        // Hypixel writes some lines with color codes inside the text; "§lLEGENDARY" has no word start.
        val clean = SkyblockUtils.stripColor(line)
        val match = TYPE_LINE.find(clean) ?: return null
        val word = match.groupValues[1]
        return Kind.entries.first { word in it.words }
    }

    private fun couldHaveKindWord(line: String): Boolean {
        if (line.indexOf('§') < 0) {
            return line.contains("NECKLACE") || line.contains("CLOAK") || line.contains("BELT")
                || line.contains("GLOVES") || line.contains("BRACELET")
        }
        return SkyblockUtils.containsAfterStripColor(line, "NECKLACE")
            || SkyblockUtils.containsAfterStripColor(line, "CLOAK")
            || SkyblockUtils.containsAfterStripColor(line, "BELT")
            || SkyblockUtils.containsAfterStripColor(line, "GLOVES")
            || SkyblockUtils.containsAfterStripColor(line, "BRACELET")
    }

    /**
     * Whether a menu slot is empty: Hypixel puts a glass pane or an "Empty ..." or "... Slot" item
     * there.
     */
    private fun isEmptySlot(slot: SlotView): Boolean {
        if (slot.glassPane) return true
        val name = slot.name.trim().lowercase(Locale.ROOT)
        return name.startsWith("empty") || name.startsWith("slot ") || name.endsWith(" slot")
    }

    /**
     * What the four [slots] of a menu say is worn, top to bottom: for each, whether it holds a piece
     * (true) or is empty (false). Null when they can't be read: a slot is still air (the menu is on
     * its way), or a piece sits in a slot of another type, which means Hypixel moved the menu around
     * and reading on would show the wrong pieces.
     */
    fun worn(slots: List<SlotView?>): BooleanArray? {
        if (slots.size != Kind.entries.size) return null
        val out = BooleanArray(slots.size)
        for ((i, slot) in slots.withIndex()) {
            if (slot == null) return null
            if (isEmptySlot(slot)) continue
            val kind = kind(slot.lore)
            if (kind != null && kind.ordinal != i) return null
            out[i] = true
        }
        return out
    }

    /**
     * The column of the equipment wardrobe page whose set is worn, from the nine [buttons] under the
     * sets; -1 when none on this page is, and null while the buttons are not there yet.
     */
    fun equippedColumn(buttons: List<SlotView?>): Int? {
        if (buttons.all { it == null }) return null
        return buttons.indexOfFirst { it != null && EQUIPPED_BUTTON.containsMatchIn(it.name.trim()) }
    }

    /** The name in a "You equipped a ...!" line, or null for every other line. */
    fun equippedName(chat: String): String? {
        if (!chat.startsWith("You equipped a")) return null
        return CHAT_EQUIP.find(chat.trim())?.groupValues?.get(1)
    }

    /**
     * Whether the chat line's [chatName] is the item called [itemName]. Compared on letters and
     * digits only: the chat leaves out stars and the ✪ of dungeon pieces that the item's name has.
     */
    fun sameName(chatName: String, itemName: String): Boolean {
        val a = letters(chatName)
        val b = letters(itemName)
        return a.isNotEmpty() && (a == b || b.contains(a))
    }

    private fun letters(text: String): String =
        text.filter { it.isLetterOrDigit() || it == ' ' }.trim().replace(Regex(" +"), " ").lowercase(Locale.ROOT)
}
