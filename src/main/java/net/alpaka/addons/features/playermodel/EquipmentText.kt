package net.alpaka.addons.features.playermodel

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
    private val SET_BUTTON = Regex("""^Slot (\d+):""")

    /** "You equipped a Snowy Gillsplash Cloak!", after a right-click with the piece in hand. */
    private val CHAT_EQUIP = Regex("""^You equipped an? (.+)!$""")

    /**
     * "You equipped Loadout 7!" or, once it is renamed, "You equipped fishing!": the only line a
     * loadout change brings, also for /loadout 7. Chat mods add a count to repeats.
     */
    private val CHAT_LOADOUT = Regex("""^You equipped (.+)!(?: \(x?\d+\))?$""")

    /** Where the Loadouts menu shows the pet that is out. */
    const val LOADOUTS_PET_SLOT = 21

    /** The twelve loadouts of a page of the Loadouts menu: three columns, four rows. */
    val LOADOUT_SLOTS = intArrayOf(14, 15, 16, 23, 24, 25, 32, 33, 34, 41, 42, 43)
    private val LOADOUTS_PAGE = Regex("""^\((\d+)/\d+\) Loadouts$""")

    /** What the lines of a loadout's lore call the four slots: "Belt: Molten Belt". */
    private val LOADOUT_LINES = arrayOf("Necklace: ", "Cloak: ", "Belt: ", "Gloves/Bracelet: ")
    private val LOADOUT_NOTHING = setOf("None", "Empty")

    /**
     * The line that names an item's rarity and type, "LEGENDARY NECKLACE", "EPIC DUNGEON CLOAK", with
     * the recombobulator's scrambled letter on either side or not.
     */
    private val TYPE_LINE = Regex(
        """\b(?:COMMON|UNCOMMON|RARE|EPIC|LEGENDARY|MYTHIC|DIVINE|SPECIAL|VERY SPECIAL|ULTIMATE|ADMIN)\b.*?\b(NECKLACE|CLOAK|BELT|GLOVES|BRACELET)\b"""
    )

    private val COLOR_CODE = Regex("§.")

    fun menu(title: String): Menu? = when {
        STATS_TITLE.containsMatchIn(title) -> Menu.STATS
        LOADOUTS_TITLE.matches(title) -> Menu.LOADOUTS
        SETS_TITLE.matches(title) -> Menu.EQUIPMENT_SETS
        else -> null
    }

    /** The equipment wardrobe's page, 1 for an unpaged title. */
    fun setsPage(title: String): Int = SETS_TITLE.find(title)?.groups?.get(1)?.value?.toIntOrNull() ?: 1

    /** The Loadouts menu's page, 1 for an unpaged title. */
    fun loadoutsPage(title: String): Int = LOADOUTS_PAGE.find(title)?.groupValues?.get(1)?.toIntOrNull() ?: 1

    /**
     * The equipment a loadout of the Loadouts menu lists in its lore, necklace to gloves: the
     * pieces' names, null for a slot it names nothing for. Null altogether for an item that lists
     * no equipment at all, such as a locked loadout.
     */
    fun loadoutPieces(lore: List<String>): List<String?>? {
        val out = arrayOfNulls<String>(Kind.entries.size)
        var listed = false
        for (raw in lore) {
            val line = raw.replace(COLOR_CODE, "").trim()
            val i = LOADOUT_LINES.indexOfFirst { line.startsWith(it) }
            if (i < 0) continue
            listed = true
            out[i] = line.substring(LOADOUT_LINES[i].length).trim().takeUnless { it in LOADOUT_NOTHING }
        }
        return if (listed) out.asList() else null
    }

    /**
     * Whether none of these loadouts changes the equipment. A loadout points to a whole set of the
     * equipment wardrobe; one that lists nothing for all four slots has none chosen, and what is
     * worn stays on.
     */
    fun keepsWorn(listed: List<List<String?>>): Boolean =
        listed.isNotEmpty() && listed.all { pieces -> pieces.all { it == null } }

    /**
     * The four slots after a loadout was equipped, from the [listed] pieces of every loadout with
     * its name (two may share one): a piece's name, "" for a slot its set leaves empty, or null
     * where that is not known, as they differ.
     */
    fun agreed(listed: List<List<String?>>): List<String?> = Kind.entries.indices.map { i ->
        val brought = listed.map { pieces -> if (pieces.all { it == null }) null else pieces[i] ?: "" }
        val first = brought.firstOrNull() ?: return@map null
        first.takeIf { brought.all { it != null && letters(it) == letters(first) } }
    }

    /** Whether two lists of the four slots' names are the same pieces. */
    fun samePieces(a: List<String?>, b: List<String?>): Boolean =
        a.size == b.size && a.indices.all { letters(a[it] ?: "") == letters(b[it] ?: "") }

    /**
     * What each loadout lists after sets of the equipment wardrobe changed, where that is another
     * than before. [changes] holds every changed set's names before and after, [others] the names of
     * the sets that did not change. Loadouts name no set, only its pieces: with two sets of the same
     * names it is not known which one a loadout brings, so it is left as it is.
     */
    fun followSets(
        loadouts: List<List<String?>>,
        changes: List<Pair<List<String?>, List<String?>>>,
        others: List<List<String?>>,
    ): List<List<String?>?> = loadouts.map { listed ->
        if (listed.all { it == null } || others.any { samePieces(it, listed) }) null
        else changes.filter { samePieces(it.first, listed) }.singleOrNull()?.second
    }

    /**
     * The names to look an item up by when only its full name is known, the longest first: a reforge
     * stands before the item's own name ("Waxed Shadow Assassin Cloak"), stars and marks around it.
     */
    fun plainNames(name: String): List<String> {
        val words = name.filter { it.isLetterOrDigit() || it in " '-" }.trim().split(Regex(" +")).filter { it.isNotEmpty() }
        return words.indices.map { words.drop(it).joinToString(" ") }
    }

    /** The page to edit a loadout has its name for a title; this item in it tells it from other menus. */
    const val EDIT_NAME_SLOT = 51
    private const val EDIT_NAME_ITEM = "Rename Loadout"
    private const val EDIT_NAME_LINE = "Current Name: "

    /** The loadout a page edits, from the item in [EDIT_NAME_SLOT]; null for every other menu. */
    fun editedLoadout(item: SlotView?): String? {
        if (item == null || item.name.replace(COLOR_CODE, "").trim() != EDIT_NAME_ITEM) return null
        return item.lore.map { it.replace(COLOR_CODE, "").trim() }
            .firstOrNull { it.startsWith(EDIT_NAME_LINE) }?.substring(EDIT_NAME_LINE.length)?.trim()
    }

    /**
     * Whether an equipment wardrobe with these [buttons] is the one to pick a loadout's set from: it
     * marks the loadout's set, not the worn one.
     */
    fun picksForLoadout(buttons: List<SlotView?>): Boolean =
        buttons.any { b -> b != null && b.lore.any { it.contains("loadout", ignoreCase = true) } }

    /** Names a piece for looking it up again, whatever stars and recombobulator marks its name has. */
    fun pieceKey(kind: Kind, name: String): String = "${kind.name}/${letters(name)}"

    /** The equipment slot an item goes into, by the type its lore names; null for anything else. */
    fun kind(lore: List<String>): Kind? {
        // From the bottom: the type line is the last line, unless a menu added hints under it.
        for (i in lore.indices.reversed()) {
            // Hypixel writes some lines with color codes inside the text; "§lLEGENDARY" has no word start.
            val match = TYPE_LINE.find(lore[i].replace(COLOR_CODE, "")) ?: continue
            val word = match.groupValues[1]
            return Kind.entries.first { word in it.words }
        }
        return null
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

    /**
     * The number of the first set the nine [buttons] belong to ("Slot 10: Ready" on page two), so
     * that a page turned without a new menu is not taken for the worn set being taken off; null
     * when none is named.
     */
    fun firstSetNumber(buttons: List<SlotView?>): Int? =
        buttons.firstNotNullOfOrNull { b -> b?.let { SET_BUTTON.find(it.name.trim())?.groupValues?.get(1)?.toIntOrNull() } }

    /** The name in a "You equipped a ...!" line, or null for every other line. */
    fun equippedName(chat: String): String? {
        if (!chat.startsWith("You equipped a")) return null
        return CHAT_EQUIP.find(chat.trim())?.groupValues?.get(1)
    }

    /** The name in a "You equipped ...!" line, a loadout's or a piece's with its article; null for every other line. */
    fun equippedLoadout(chat: String): String? {
        if (!chat.startsWith("You equipped ")) return null
        return CHAT_LOADOUT.find(chat.trim())?.groupValues?.get(1)?.trim()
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
