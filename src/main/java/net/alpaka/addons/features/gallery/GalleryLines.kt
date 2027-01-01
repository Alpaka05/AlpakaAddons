package net.alpaka.addons.features.gallery

import java.util.Locale

/**
 * Reads the chat lines of the moments the Drop Gallery keeps: rare drops and the RNG meter's,
 * a dungeon floor's new record time and level ups. Plain text in, color codes already stripped; nothing here touches the
 * game, so it is tested on its own with lines as Hypixel sends them.
 *
 * Every pattern is anchored at the start of the line, so a player who types "CRAZY RARE DROP!"
 * into a chat never counts: their line starts with their rank, name or "Guild >".
 */
object GalleryLines {

    /**
     * The tiers Hypixel heads a drop with, rarest last, so their order is a rank. A pet drop and a
     * dye rank by how rare they are, see [Drop.rank].
     */
    enum class Tier(val heading: String, val label: String) {
        UNCOMMON("UNCOMMON", "Uncommon Drop"),
        RARE("RARE", "Rare Drop"),
        VERY_RARE("VERY RARE", "Very Rare Drop"),
        CRAZY_RARE("CRAZY RARE", "Crazy Rare Drop"),
        INSANE("INSANE", "Insane Drop"),
        PRAY_TO_RNGESUS("PRAY TO RNGESUS", "Pray to RNGesus"),
        PET("PET", "Pet Drop"),
        DYE("", "Dye"),
    }

    /** What a line says, or null for a line that is no moment. */
    sealed interface Line

    /**
     * A drop: its tier, the item's name without amount, Magic Find or source, how many came, and
     * for a pet the rarity its line names (0 Common to 5 Mythic; -1 when only its color tells).
     * [nameStart] is where the name begins in the line, which is where its color is read from.
     * [slayer] tells a slayer boss's drop, whose item Hypixel puts in brackets.
     */
    data class Drop(val tier: Tier, val name: String, val amount: Int = 1, val petRarity: Int = -1,
                    val nameStart: Int = 0, val slayer: Boolean = false) : Line {
        /**
         * How rare the drop is on the scale of [Tier]: a pet by its rarity (a Common Slug is no
         * Legendary Griffin), a pet of unknown rarity as very rare. A dye counts as the rarest.
         */
        fun rank(petRarityFromColor: Int = -1): Int = when (tier) {
            Tier.PET -> when (if (petRarity >= 0) petRarity else petRarityFromColor) {
                0, 1 -> Tier.RARE.ordinal
                4, 5 -> Tier.CRAZY_RARE.ordinal
                else -> Tier.VERY_RARE.ordinal
            }
            Tier.DYE -> Tier.PRAY_TO_RNGESUS.ordinal
            else -> tier.ordinal
        }
    }

    /**
     * "RNG METER! Reselected the Judgement Core for Voidgloom Seraph!": the meter was full and gave
     * its item, [item], for [source] (a slayer boss or a dungeon floor).
     */
    data class RngMeter(val item: String, val source: String) : Line

    /** "SKILL LEVEL UP Combat 49➜50". */
    data class SkillLevel(val skill: String, val level: Int) : Line

    /** "DUNGEON LEVEL UP The Catacombs 24➜25". */
    data class CatacombsLevel(val level: Int) : Line

    /** The heading of a dungeon run's summary, "The Catacombs - Floor V", which names the floor. */
    data class DungeonFloor(val floor: String) : Line

    /** "☠ Defeated Livid in 03m 10s (NEW RECORD!)": the floor's fastest run so far. */
    data class DungeonRecord(val boss: String, val timeMs: Long) : Line

    /**
     * The rarities as Hypixel spells them before a pet's name on some pet drops:
     * "PET DROP! COMMON Slug (+51)".
     */
    val RARITIES = listOf("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC")

    private val DROP = Regex("""^\s*(UNCOMMON|RARE|VERY RARE|CRAZY RARE|INSANE|PRAY TO RNGESUS|PET) DROP!\s+(.+?)\s*$""")
    /**
     * A bonus or count after a drop, taken off the end one at a time: "(+305% ✯ Magic Find)" with
     * any symbol or none for the star, "(+48.5)" for a pest's Farming Fortune, "(+16.00M)" another
     * mod's price, "(x2)" a chat mod stacking repeats.
     */
    private val TRAILING_BONUS = Regex("""\s*\((?:\+[^()]*|x\d+)\)\s*$""")
    /** Magic Find without brackets, as some slayer drops have it: "(High Class Archfiend Dice) +305% ✯ Magic Find". */
    private val BARE_MAGIC_FIND = Regex("""\s+\+[\d,.]+%?\s*\S?\s*Magic Find\s*$""")
    /** Where a pest's drop came from, after its name: "Not Just a Pest Vinyl (Cocoaleech)". */
    private val TRAILING_SOURCE = Regex("""^(.+?)\s+\(([^()]+)\)$""")
    private val LEADING_AMOUNT = Regex("""^(\d[\d,]*)x\s+""")
    private val TRAILING_AMOUNT = Regex("""\s+x(\d[\d,]*)$""")
    private val DUG_OUT = Regex("""^You dug out (?:an? )?(.+?)!$""")
    private val DROPPED = Regex("""^You dropped (.+?)!$""")
    /**
     * A dye: "WOW! [MVP+] Name found a Necron Dye #1,234!", and since late 2026 with the odds after
     * it, "... found a Midnight Dye! An unbelievable 1/5k (0.02%) chance! (+117 Magic Find)". A
     * player head may stand before the name as "[Name head]".
     */
    private val DYE = Regex("""^\s*WOW! (?:\[[A-Z+]+] )?(?:\[[^\]]*head] ?)?([A-Za-z0-9_]+) found (?:a|an) ([A-Za-z' ]+? Dye)(?: #[\d,]+)?!.*$""")
    private val RNG_METER = Regex("""^\s*RNG METER! Reselected the (.+?) for (.+?)!(?:\s.*)?$""")
    private val SKILL = Regex("""^\s*SKILL LEVEL UP ([A-Za-z]+(?: [A-Za-z]+)?) ([0-9IVXLC]+)\s*[➜➡→]\s*([0-9IVXLC]+)\s*$""")
    private val CATACOMBS = Regex("""^\s*DUNGEON LEVEL UP The Catacombs ([0-9IVXLC]+)\s*[➜➡→]\s*([0-9IVXLC]+)\s*$""")
    private val FLOOR = Regex("""^\s*((?:Master Mode )?(?:The )?Catacombs) - (Floor [IVX]+|Entrance)\s*$""")
    private val RECORD = Regex("""^\s*☠?\s*Defeated (.+?) in ((?:\d+h\s*)?(?:\d+m\s*)?\d+s)\s*\(NEW RECORD!\)\s*$""")
    private val DURATION = Regex("""(?:(\d+)h)?\s*(?:(\d+)m)?\s*(\d+)s""")

    /** The moment a chat line tells of, or null; [player] is this player's name, for a dye. */
    fun parse(line: String, player: String): Line? {
        DROP.matchEntire(line)?.let { return drop(line, it) }
        DYE.matchEntire(line)?.let { m ->
            if (!m.groupValues[1].equals(player, ignoreCase = true)) return null
            return Drop(Tier.DYE, m.groupValues[2].trim(), nameStart = m.groups[2]!!.range.first)
        }
        RNG_METER.matchEntire(line)?.let { m -> return RngMeter(m.groupValues[1].trim(), m.groupValues[2].trim()) }
        SKILL.matchEntire(line)?.let { m ->
            val level = number(m.groupValues[3]) ?: return null
            return SkillLevel(m.groupValues[1], level)
        }
        CATACOMBS.matchEntire(line)?.let { m -> return number(m.groupValues[2])?.let { CatacombsLevel(it) } }
        FLOOR.matchEntire(line)?.let { m ->
            // "Master Mode The Catacombs - Floor VII" as "Master Mode Catacombs Floor VII".
            val kind = m.groupValues[1].replace("The ", "")
            return DungeonFloor("$kind ${m.groupValues[2]}")
        }
        RECORD.matchEntire(line)?.let { m ->
            val time = duration(m.groupValues[2]) ?: return null
            return DungeonRecord(m.groupValues[1].trim(), time)
        }
        return null
    }

    private fun drop(line: String, m: MatchResult): Drop? {
        val tier = Tier.entries.first { it.heading == m.groupValues[1] }
        val restStart = m.groups[2]!!.range.first
        var rest = m.groupValues[2]
        while (true) {
            val stripped = rest.replace(TRAILING_BONUS, "").replace(BARE_MAGIC_FIND, "")
            if (stripped == rest) break
            rest = stripped
        }
        rest = rest.trim()
        // A slayer's drop has its item in brackets: "(Judgement Core)", "(4x Hamster Wheel)".
        val slayer = rest.startsWith("(") && rest.endsWith(")") && rest.indexOf(')') == rest.length - 1
        if (slayer) rest = rest.substring(1, rest.length - 1).trim()
        DUG_OUT.matchEntire(rest)?.let { rest = it.groupValues[1] }
        DROPPED.matchEntire(rest)?.let { rest = it.groupValues[1] }
        // What is left in brackets behind the name is where it came from, except in a book's name,
        // which is the enchantment: "Enchanted Book (Chimera I)".
        TRAILING_SOURCE.matchEntire(rest)?.let {
            if (!it.groupValues[1].equals("Enchanted Book", ignoreCase = true)) rest = it.groupValues[1]
        }
        var amount = 1
        LEADING_AMOUNT.find(rest)?.let {
            amount = it.groupValues[1].replace(",", "").toIntOrNull() ?: 1
            rest = rest.substring(it.range.last + 1)
        }
        TRAILING_AMOUNT.find(rest)?.let {
            amount = it.groupValues[1].replace(",", "").toIntOrNull() ?: amount
            rest = rest.substring(0, it.range.first)
        }
        // An icon before the name, as runes and gemstones have one ("◆ Bite Rune I").
        rest = rest.trim().dropWhile { !it.isLetterOrDigit() }.trim()
        var rarity = -1
        if (tier == Tier.PET) {
            val first = rest.substringBefore(' ')
            val index = RARITIES.indexOf(first)
            if (index >= 0 && rest.length > first.length) {
                rarity = index
                rest = rest.substring(first.length).trim()
            }
        }
        if (rest.isEmpty()) return null
        val start = line.indexOf(rest, restStart).let { if (it < 0) restStart else it }
        return Drop(tier, rest, amount.coerceAtLeast(1), rarity, start, slayer)
    }

    /** A level as Hypixel writes it, Arabic or Roman ("XXV"), or null for neither. */
    fun number(text: String): Int? {
        text.toIntOrNull()?.let { return it }
        var total = 0
        var previous = 0
        for (c in text.uppercase(Locale.ROOT).reversed()) {
            val v = when (c) { 'I' -> 1; 'V' -> 5; 'X' -> 10; 'L' -> 50; 'C' -> 100; else -> return null }
            total += if (v < previous) -v else v
            previous = maxOf(previous, v)
        }
        return total.takeIf { it > 0 }
    }

    /** "03m 10s" in milliseconds; also "59s" and "01h 02m 03s". */
    fun duration(text: String): Long? {
        val m = DURATION.find(text) ?: return null
        val h = m.groupValues[1].toLongOrNull() ?: 0L
        val min = m.groupValues[2].toLongOrNull() ?: 0L
        val s = m.groupValues[3].toLongOrNull() ?: return null
        return ((h * 60 + min) * 60 + s) * 1000L
    }

    /** A time as the dungeon summary words it: "3m 10s", or "59s" under a minute. */
    fun formatRun(ms: Long): String {
        val total = ms / 1000L
        val h = total / 3600L
        val m = total / 60L % 60L
        val s = total % 60L
        return when {
            h > 0 -> "${h}h ${m}m ${s}s"
            m > 0 -> "${m}m ${s}s"
            else -> "${s}s"
        }
    }
}
