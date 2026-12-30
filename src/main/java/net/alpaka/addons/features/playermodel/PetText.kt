package net.alpaka.addons.features.playermodel

import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import java.util.Locale
import java.util.Optional

/**
 * What Hypixel's own text says about the pet that is out: the Pet widget of the tab list and the
 * chat lines for summoning, despawning and Autopet. Text only, so it can be tested without a game.
 *
 * The lines are the ones the other SkyBlock mods read (SkyHanni's `CurrentPetApi`): the game sends
 * nothing else about the pet, and the pet beside the player is not there for everyone, as SkyBlock
 * can hide pets.
 */
internal object PetText {

    /** A pet as the text names it. [rarity] is 0 (Common) to 5 (Mythic), or -1 when the line had no color. */
    data class Pet(val name: String, val rarity: Int, val skinned: Boolean) {
        /** The pet's id in the NEU repository, which names the pet files after Hypixel's pet types. */
        val type: String
            get() = if (name.equals("T-Rex", ignoreCase = true)) "TYRANNOSAURUS"
            else name.uppercase(Locale.ROOT).replace(' ', '_')
    }

    /**
     * What a line says: this pet is out now, or with a null [pet], none is. [level] is the pet's
     * level, or -1 when the line does not say it.
     */
    class Update(val pet: Pet?, val level: Int = -1)

    /**
     * A line without its color codes, and the color each character is written in. The pet's rarity
     * is only ever given as the color of its name.
     */
    class Colored(val plain: String, private val colors: IntArray) {

        /** The RGB color of the character at [index], or -1 without one. */
        fun colorAt(index: Int): Int = if (index in colors.indices) colors[index] else -1

        /** The same line without the blanks around it; tab list rows are indented. */
        fun trimmed(): Colored {
            val start = plain.indexOfFirst { !it.isWhitespace() }
            if (start < 0) return Colored("", IntArray(0))
            val end = plain.indexOfLast { !it.isWhitespace() } + 1
            if (start == 0 && end == plain.length) return this
            return Colored(plain.substring(start, end), colors.copyOfRange(start, end))
        }

        companion object {
            /** A line written with `§` color codes. */
            fun ofLegacy(text: String): Colored = Builder().append(text, -1).build()

            /** A chat line or tab row. Hypixel colors them with styles, with codes, or with both. */
            fun of(component: Component): Colored {
                val builder = Builder()
                component.visitWithoutResult({ style: Style, text: String ->
                    // A piece without a color of its own starts over: the style before it has ended.
                    builder.append(text, style.color?.value ?: -1)
                    Optional.empty<net.minecraft.util.Unit>()
                }, Style.EMPTY)
                return builder.build()
            }
        }

        private class Builder {
            private val plain = StringBuilder()
            private var colors = IntArray(64)

            /** Adds [text], which starts in [color] and may change it with `§` codes of its own. */
            fun append(text: String, color: Int): Builder {
                var current = color
                var i = 0
                while (i < text.length) {
                    val c = text[i]
                    if (c == '§' && i + 1 < text.length) {
                        val code = text[i + 1].lowercaseChar()
                        val index = LEGACY_CODES.indexOf(code)
                        if (index >= 0) current = LEGACY_COLORS[index] else if (code == 'r') current = -1
                        i += 2
                        continue
                    }
                    if (plain.length == colors.size) colors = colors.copyOf(colors.size * 2)
                    colors[plain.length] = current
                    plain.append(c)
                    i++
                }
                return this
            }

            fun build(): Colored = Colored(plain.toString(), colors.copyOf(plain.length))
        }
    }

    private const val LEGACY_CODES = "0123456789abcdef"
    private val LEGACY_COLORS = intArrayOf(
        0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
        0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF,
    )

    /** The colors SkyBlock writes pet rarities in, Common to Mythic. */
    private val RARITY_COLORS = intArrayOf(0xFFFFFF, 0x55FF55, 0x5555FF, 0xAA00AA, 0xFFAA00, 0xFF55FF)

    private const val NAME = """(?<pet>[\w' -]+?)(?<skin> ✦)?"""
    /** "[Lvl 100] ", and for a Golden Dragon past level 100 also its "[122✦] ". */
    private const val LEVEL = """\[Lvl (?<level>[\d,]+)] (?:\[\d+✦] )?"""

    /** `[Lvl 100] Golden Dragon`, `[Lvl 100] Chicken ✦`, `[Lvl 200] [122✦] Golden Dragon`. */
    private val TAB_PET = Regex("^$LEVEL$NAME$")
    private const val TAB_NONE = "No pet selected"

    /**
     * `You summoned your [Lvl 100] Scatha!`, without the level until late 2026, with ` ✦` after a
     * pet that wears a skin. The name is not always in the rarity's color any more; one in another
     * color counts as a rarity not said.
     */
    private val SUMMONED = Regex("^You summoned your (?:$LEVEL)?$NAME!$")
    private val DESPAWNED = Regex("^You despawned your (?:$LEVEL)?$NAME!$")
    /** `Pet: [Lvl 100] Golden Dragon` in a loadout's lore, `Current: ...` on the page to edit it. */
    private val LOADOUT_PET = Regex("^(?:Pet|Current): (?:$LEVEL)?$NAME$")
    private const val LOADOUT_NONE = "None"
    /** `Autopet equipped your [Lvl 100] Rabbit ✦! VIEW RULE`; chat mods add a count to repeats. */
    private val AUTOPET = Regex("""^Autopet equipped your $LEVEL$NAME! VIEW RULE(?: \(\d+\))?$""")

    /**
     * What tells two pets apart as far as chat and the tab list can: name, rarity and whether a skin
     * is on. Two of the same pet and rarity are one to it.
     */
    fun key(pet: Pet): String = "${pet.name}|${pet.rarity}|${pet.skinned}"

    /** The Pets menu: "Pets", paged "(1/3) Pets", or searched "Pets: \"drag\"". */
    private val PETS_MENU = Regex("""^(?:\(\d+/\d+\) )?Pets(?:: ".*")?(?: \(\d+/\d+\))?$""")

    /** Whether a menu with this plain [title] is the Pets menu. */
    fun isPetsMenu(title: String): Boolean = PETS_MENU.matches(title.trim())

    /** Whether a pet item of the Pets menu is the one that is out: only that one offers to despawn it. */
    fun isActiveInMenu(lore: List<String>): Boolean = lore.any { it.contains("Click to despawn") }

    /**
     * Whether a lore line is one of the menu's hints on what a click does, "Click to despawn!" or
     * "Right-click to convert to an item!", which mean nothing away from the menu.
     */
    fun isClickHint(line: String): Boolean {
        val text = line.replace(Regex("§."), "").trim()
        return text.startsWith("Click to ") || text.startsWith("Left-click to ") ||
            text.startsWith("Right-click to ") || text.startsWith("Shift-click to ") || text.startsWith("Shift-Click to ")
    }

    /** What a row of the tab list says about the pet, or null for every other row. */
    fun parseTab(row: Colored): Update? {
        val line = row.trimmed()
        if (line.plain == TAB_NONE) return Update(null)
        // Every pet row starts like this and hardly another one does, so most rows end here.
        if (!line.plain.startsWith("[Lvl ")) return null
        return TAB_PET.find(line.plain)?.let { Update(pet(line, it), level(it)) }
    }

    /** What a chat line says about the pet, or null for every other line. */
    fun parseChat(message: Colored): Update? {
        val line = message.trimmed()
        val text = line.plain
        if (text.startsWith("You summoned your ")) {
            return SUMMONED.find(text)?.let { Update(pet(line, it), level(it)) }
        }
        if (text.startsWith("You despawned your ")) {
            return if (DESPAWNED.matches(text)) Update(null) else null
        }
        if (text.startsWith("Autopet equipped your ")) {
            return AUTOPET.find(text)?.let { Update(pet(line, it), level(it)) }
        }
        return null
    }

    /** What a line of a loadout's lore says about its pet, a null [Update.pet] for none chosen; null for every other line. */
    fun parseLoadout(row: Colored): Update? {
        val line = row.trimmed()
        if (!line.plain.startsWith("Pet: ") && !line.plain.startsWith("Current: ")) return null
        val match = LOADOUT_PET.find(line.plain) ?: return null
        if (match.groups["pet"]!!.value == LOADOUT_NONE) return Update(null)
        return Update(pet(line, match), level(match))
    }

    /**
     * The name tag SkyBlock puts over a pet in the world, "[Lv100] Golden Dragon": the level in gray
     * between dark gray brackets, the name in its rarity's color. Without a known [level] only the
     * name; not every line says it, and the tab list follows a moment later.
     */
    fun nameTag(pet: Pet, level: Int): Component {
        val tag = Component.empty()
        if (level >= 0) {
            tag.append(Component.literal("[").withColor(0x555555))
                .append(Component.literal("Lv$level").withColor(0xAAAAAA))
                .append(Component.literal("] ").withColor(0x555555))
        }
        val color = if (pet.rarity in RARITY_COLORS.indices) RARITY_COLORS[pet.rarity] else 0xFFFFFF
        return tag.append(Component.literal(pet.name).withColor(color))
    }

    private fun level(match: MatchResult): Int =
        match.groups["level"]?.value?.replace(",", "")?.toIntOrNull() ?: -1

    private fun pet(line: Colored, match: MatchResult): Pet {
        val name = match.groups["pet"]!!
        val rarity = RARITY_COLORS.indexOf(line.colorAt(name.range.first))
        return Pet(name.value, rarity, match.groups["skin"] != null)
    }
}
