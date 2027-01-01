package net.alpaka.addons.features.sessionrecap

import java.util.Locale

/**
 * Reads the lines a session recap is built from: the sidebar's purse, the bank's chat lines, the
 * action bar's skill XP, skill level ups, the tab list's skill levels and the end of a dungeon run.
 *
 * Plain text in, color codes already stripped; nothing here touches the game, so every pattern is
 * tested with lines as Hypixel sends them today (taken from real game logs, December 2026).
 */
object RecapParse {

    /** The skills Hypixel names on the action bar. Anything else in that shape is not skill XP. */
    val SKILLS = listOf(
        "Farming", "Mining", "Combat", "Foraging", "Fishing", "Enchanting", "Alchemy", "Taming",
        "Carpentry", "Runecrafting", "Social", "Hunting",
    )
    private val SKILL_NAMES = SKILLS.joinToString("|")

    // ------------------------------------------------------------------ purse

    /**
     * "Purse: 38,429,113", "Purse: 423,085,776 (+5)" while a change is shown, or "Piggy: 301,788,444"
     * with a piggy bank. Sometimes with a decimal ("Purse: 1,204.5").
     */
    private val PURSE = Regex("""^\s*(?:Purse|Piggy): ([\d,]+(?:\.\d+)?)(?!\d).*$""")

    /** The coins in the purse a sidebar line shows, or null for any other line. */
    fun purse(line: String): Double? = PURSE.matchEntire(line)?.groupValues?.get(1)?.let(::number)

    /** The purse on a sidebar, whichever of its lines shows it. */
    fun purse(sidebar: List<String>): Double? = sidebar.firstNotNullOfOrNull(::purse)

    // ------------------------------------------------------------------ bank

    /**
     * A deposit or withdrawal, as Hypixel confirms it: the amount is rounded ("9.9M"), so it comes
     * with how far the real amount can be from it.
     */
    data class BankTransfer(val deposit: Boolean, val amount: Double, val precision: Double) {
        /** The change in the purse this transfer makes: less after a deposit, more after a withdrawal. */
        val purseChange: Double get() = if (deposit) -amount else amount

        /** Whether a change of the purse by [delta] is this transfer, within its rounding. */
        fun matches(delta: Double): Boolean =
            (delta < 0) == deposit && kotlin.math.abs(kotlin.math.abs(delta) - amount) <= precision + 1.0
    }

    /** "You have deposited 9M coins! You now have 9M coins in your account!", withdrawn the same way. */
    private val BANK = Regex(
        """^\s*You have (deposited|withdrawn) ([\d,]+(?:\.\d+)?)([kKmMbB]?) coins?! You now have .* in your account!\s*$""",
    )

    /** The bank transfer a chat line confirms, or null for any other line. */
    fun bankTransfer(line: String): BankTransfer? {
        val m = BANK.matchEntire(line) ?: return null
        val digits = m.groupValues[2]
        val scale = unit(m.groupValues[3])
        val amount = number(digits) * scale
        val decimals = digits.substringAfter('.', "").length
        // "9.9M" is anything that rounds to it: half of its last digit either way.
        val precision = 0.5 * Math.pow(10.0, -decimals.toDouble()) * scale
        return BankTransfer(m.groupValues[1] == "deposited", amount, precision)
    }

    // ------------------------------------------------------------------ skill XP

    /**
     * One skill's part of the action bar: what the last action gave, and where the skill stands,
     * either as XP into the level and the XP the level needs ("+10.9 Combat (313,937.1/600,000)")
     * or as a percentage ("+2 Farming (1.01%)"), whichever the player chose in Hypixel's settings.
     * A maxed skill counts on with nothing needed ("+207.2 Hunting (5,183,244/0)").
     */
    data class SkillReading(
        val skill: String,
        val gained: Double,
        val current: Double? = null,
        val needed: Double? = null,
        val percent: Double? = null,
    ) {
        /** The part as it reads, to tell a new gain from the same line sent again. */
        val key: String get() = "$skill|$gained|$current|$needed|$percent"
    }

    private val SKILL_XP = Regex("""\+([\d,]+(?:\.\d+)?) ($SKILL_NAMES) \(([^()]*)\)""")
    private val PROGRESS = Regex("""^([\d,]+(?:\.\d+)?)/([\d,]+(?:\.\d+)?)([kKmMbB]?)$""")
    private val PERCENT = Regex("""^([\d,]+(?:\.\d+)?)%$""")

    /** The skill XP parts of an action bar; usually one, none when nothing was gained lately. */
    fun skillReadings(actionBar: String): List<SkillReading> {
        if (!actionBar.contains('+')) return emptyList()
        val out = ArrayList<SkillReading>(1)
        for (m in SKILL_XP.findAll(actionBar)) {
            val gained = number(m.groupValues[1])
            val skill = m.groupValues[2]
            val inner = m.groupValues[3].trim()
            val progress = PROGRESS.matchEntire(inner)
            if (progress != null) {
                out += SkillReading(skill, gained, current = number(progress.groupValues[1]),
                    needed = number(progress.groupValues[2]) * unit(progress.groupValues[3]))
                continue
            }
            val percent = PERCENT.matchEntire(inner) ?: continue
            out += SkillReading(skill, gained, percent = number(percent.groupValues[1]))
        }
        return out
    }

    /** A skill level up: which skill, and the levels it went from and to. */
    data class LevelUp(val skill: String, val from: Int, val to: Int)

    /** "  SKILL LEVEL UP Runecrafting 20➜21", or with roman numerals when the player chose those. */
    private val LEVEL_UP = Regex("""^\s*SKILL LEVEL UP ($SKILL_NAMES) ([\dIVXLC]+)\s*➜\s*([\dIVXLC]+)\s*$""")

    fun levelUp(line: String): LevelUp? {
        val m = LEVEL_UP.matchEntire(line) ?: return null
        val from = level(m.groupValues[2]) ?: return null
        val to = level(m.groupValues[3]) ?: return null
        return LevelUp(m.groupValues[1], from, to)
    }

    /**
     * The tab list's Skills widget: " Farming 35: 12.4%", " Combat 49: 7,678/4M" or " Farming 60: MAX".
     * The level is what turns a percentage on the action bar into XP.
     */
    private val TAB_SKILL = Regex("""^\s*($SKILL_NAMES) ([\dIVXLC]+): .+$""")

    /** The skill and level a tab list line names, or null. */
    fun tabSkillLevel(line: String): Pair<String, Int>? {
        val m = TAB_SKILL.matchEntire(line) ?: return null
        val level = level(m.groupValues[2]) ?: return null
        return m.groupValues[1] to level
    }

    // ------------------------------------------------------------------ drops

    /** "VERY RARE DROP! (9x Hamster Wheel) (+999 ✯ Magic Find)": several of the item at once. */
    private val DROP_AMOUNT = Regex("""DROP!\s+\(?(\d{1,5})x\s""")

    /** How many of the item a drop line names; 1 when it names no amount. */
    fun dropAmount(line: String): Int = DROP_AMOUNT.find(line)?.groupValues?.get(1)?.toIntOrNull()?.coerceAtLeast(1) ?: 1

    /** The rarity word of a drop's heading: "CRAZY RARE" for "CRAZY RARE DROP!", "PET" for "PET DROP!". */
    fun dropTier(heading: String): String = heading.trim().removeSuffix("!").removeSuffix(" DROP").trim()

    // ------------------------------------------------------------------ dungeons and Kuudra

    /** "                Team Score: 305 (S+) (NEW RECORD!)": the end of a Catacombs run. */
    private val TEAM_SCORE = Regex("""^\s*Team Score: (\d+) \(([SABCD]\+?)\).*$""")

    /** A run's score and grade from its end screen, or null. */
    fun teamScore(line: String): Pair<Int, String>? {
        val m = TEAM_SCORE.matchEntire(line) ?: return null
        return m.groupValues[1].toInt() to m.groupValues[2]
    }

    /** "            ☠ Defeated Livid in 02m 50s (NEW RECORD!)", with hours for a very long run. */
    private val DEFEATED = Regex("""^\s*☠ Defeated .+? in (?:(\d+)h )?(\d+)m (\d+)s.*$""")

    /** How long the run took to its boss's defeat, in seconds, or null. */
    fun defeatedSeconds(line: String): Int? {
        val m = DEFEATED.matchEntire(line) ?: return null
        val hours = m.groupValues[1].toIntOrNull() ?: 0
        return hours * 3600 + m.groupValues[2].toInt() * 60 + m.groupValues[3].toInt()
    }

    /** "                         The Catacombs - Floor V", "... - Entrance", with "Master Mode" in master mode. */
    private val FLOOR_LINE = Regex("""^\s*(?:The )?(Master Mode )?(?:The )?Catacombs - (?:Master Mode )?(?:Floor ([IVX]+)|(Entrance))\s*$""")

    /** The floor an end screen names, as the sidebar writes it ("F5", "M5", "E"), or null. */
    fun floorLine(line: String): String? {
        val m = FLOOR_LINE.matchEntire(line) ?: return null
        if (m.groupValues[3].isNotEmpty()) return "E"
        val number = roman(m.groupValues[2]).takeIf { it > 0 } ?: return null
        val master = m.groupValues[1].isNotEmpty() || line.contains("Master Mode")
        return (if (master) "M" else "F") + number
    }

    /** "                       +985 Catacombs Experience", under the end screen's extra stats. */
    private val CATACOMBS_XP = Regex("""^\s*\+([\d,]+(?:\.\d+)?) Catacombs Experience\s*$""")

    fun catacombsXp(line: String): Double? = CATACOMBS_XP.matchEntire(line)?.groupValues?.get(1)?.let(::number)

    /** Kuudra's end, as SkyHanni's pattern for it reads: "KUUDRA DOWN!". */
    fun kuudraDown(line: String): Boolean = line.trim() == "KUUDRA DOWN!"

    /** The sidebar's zone line in Kuudra's Hollow: "⏣ Kuudra's Hollow (T5)". */
    private val KUUDRA_TIER = Regex("""Kuudra's Hollow \(T(\d)\)""")

    fun kuudraTier(sidebar: List<String>): Int? =
        sidebar.firstNotNullOfOrNull { KUUDRA_TIER.find(it)?.groupValues?.get(1)?.toIntOrNull() }

    // ------------------------------------------------------------------ numbers

    /** "1,234.5" as a number; 0 for anything unreadable, which the patterns above never let through. */
    fun number(text: String): Double = text.replace(",", "").toDoubleOrNull() ?: 0.0

    private fun unit(suffix: String): Double = when (suffix.lowercase(Locale.ROOT)) {
        "k" -> 1e3
        "m" -> 1e6
        "b" -> 1e9
        else -> 1.0
    }

    /** A level as Hypixel writes it: digits, or roman numerals when the player chose those. */
    private fun level(text: String): Int? = text.toIntOrNull() ?: roman(text).takeIf { it > 0 }

    fun roman(text: String): Int {
        var total = 0
        var previous = 0
        for (c in text.uppercase(Locale.ROOT).reversed()) {
            val v = when (c) { 'I' -> 1; 'V' -> 5; 'X' -> 10; 'L' -> 50; 'C' -> 100; else -> return 0 }
            total += if (v < previous) -v else v
            previous = maxOf(previous, v)
        }
        return total
    }
}
