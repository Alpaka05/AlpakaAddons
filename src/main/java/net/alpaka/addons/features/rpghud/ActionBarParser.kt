package net.alpaka.addons.features.rpghud

/**
 * Reads Hypixel's action bar: which parts of the text are which stat, and what is left over.
 *
 * It works on the plain text, formatting codes already removed, and only says where each part sits;
 * the caller cuts the styled text at those positions when it wants to show a part as Hypixel
 * colored it. Nothing here touches Minecraft, so the whole reading can be tested with strings.
 *
 * Since SkyBlock 0.26 the stat icons are private-use glyphs; the old ones are still matched because
 * Hypixel has gone back and forth before, and the words " Defense" and " Mana" may be missing.
 */
object ActionBarParser {

    /** What a part of the action bar is. */
    enum class Kind {
        HEALTH, MANA, VITALITY, DEFENSE, TRUE_DEFENSE,
        MANA_USE, NOT_ENOUGH_MANA,
        TICKERS, ARMOR_STACK, ALIGN, TETHER,
        SECRETS, RIFT_TIME, PRESSURE, DRILL_FUEL, TREASURE, RACE, DPS, ARMADILLO, GECKO,
        SKILL_XP, SKYBLOCK_XP, ESSENCE, LOCATION, CASTING,
        /** Text no pattern knows. It is shown as it came, so nothing new from Hypixel gets lost. */
        UNKNOWN,
    }

    /** One part: its kind and where it sits in the plain text, [start] to [end] exclusive. */
    data class Part(val kind: Kind, val start: Int, val end: Int, val text: String)

    /** Everything one action bar said. A number is null when its part was not in this message. */
    data class Reading(
        val parts: List<Part>,
        val health: Int? = null,
        val maxHealth: Int? = null,
        /** Health per tick of a running heal ("+120▄"), and how full its little bar is, 1 to 8. */
        val healAmount: Int? = null,
        val healLevel: Int = 0,
        val mana: Int? = null,
        val maxMana: Int? = null,
        val overflowMana: Int? = null,
        val vitality: Int? = null,
        val maxVitality: Int? = null,
        val defense: Int? = null,
        val manaUsed: Int? = null,
        val ability: String? = null,
        val notEnoughMana: Boolean = false,
    ) {
        fun first(kind: Kind): Part? = parts.firstOrNull { it.kind == kind }
    }

    private const val NUM = "[\\d,]+"

    /** Patterns that can stand anywhere in the text, tried in this order on what is still unclaimed. */
    private val TOKENS: List<Pair<Kind, Regex>> = listOf(
        Kind.HEALTH to Regex("($NUM)/($NUM)[❤](?:\\+($NUM)([▁-█]))?"),
        Kind.MANA to Regex("($NUM)/($NUM)[✎](?: Mana\\b| (-?$NUM)[ʬ])?"),
        Kind.VITALITY to Regex("($NUM)/($NUM)"),
        Kind.TRUE_DEFENSE to Regex("($NUM)[❂](?: True Defense\\b)?"),
        Kind.DEFENSE to Regex("($NUM)[❈](?: Defense\\b)?"),
        Kind.MANA_USE to Regex("-($NUM) Mana \\((.+?)\\)"),
        Kind.NOT_ENOUGH_MANA to Regex("NOT ENOUGH MANA"),
        // Ragnarock's cast, which the mod's own countdown cuts out of the action bar it lets through.
        Kind.CASTING to Regex("CASTING(?: IN \\d+(?:\\.\\d+)?s)?"),
        Kind.SECRETS to Regex("(\\d+)/(\\d+) Secrets"),
        Kind.RIFT_TIME to Regex("(?:\\d+m ?)?\\d+s[ф] Left(?: [+-]\\d+[ms]!)?"),
        Kind.PRESSURE to Regex("Pressure: [❍]?\\d+%"),
        Kind.DRILL_FUEL to Regex("$NUM/[\\d,.]+[kmb]? Drill Fuel"),
        Kind.TREASURE to Regex("TREASURE: [\\d.]+m"),
        // Its meter is a run of struck-through spaces, which would otherwise read as a gap.
        Kind.ARMADILLO to Regex("Armadillo Energy:.*?[\\d.]+/[\\d.]+"),
        Kind.TICKERS to Regex("[ⓩⓄ]+"),
        Kind.ARMOR_STACK to Regex("\\d+[ᝐ⁑҉Ѫ⚶]"),
        Kind.ALIGN to Regex("\\|\\|\\|"),
    )

    private const val SKILLS =
        "Farming|Mining|Combat|Foraging|Fishing|Enchanting|Alchemy|Taming|Carpentry|Runecrafting|Social|Hunting"

    /** Patterns for a whole section between two gaps, for what the tokens left. */
    private val SECTIONS: List<Pair<Kind, Regex>> = listOf(
        Kind.SKYBLOCK_XP to Regex("\\+$NUM SkyBlock XP\\b.*"),
        // By name: the line for this is off by default, and any other "+N Something (...)" Hypixel
        // comes up with has to fall through to UNKNOWN and be shown.
        Kind.SKILL_XP to Regex("\\+[\\d,.]+ (?:$SKILLS) \\(.*\\)"),
        Kind.LOCATION to Regex("[⏣] .+"),
        Kind.RACE to Regex(".*\\b(?:RACE|RACING) [\\d:.]+"),
        Kind.DPS to Regex("[\\d,.]+ DPS|\\d+ seconds?"),
        Kind.GECKO to Regex("\\[.*x\\d+.*]"),
        Kind.ESSENCE to Regex(".*\\d+ \\w+ Essence"),
        Kind.TETHER to Regex("T\\d+!?"),
    )

    /** Sections are set apart by at least two spaces; a single space belongs to a section's text. */
    private val GAP = Regex(" {2,}")

    @JvmStatic
    fun parse(plain: String): Reading {
        val parts = ArrayList<Part>()
        val taken = BooleanArray(plain.length)

        for ((kind, pattern) in TOKENS) {
            for (match in pattern.findAll(plain)) {
                val range = match.range
                if (range.any { taken[it] }) continue
                for (i in range) taken[i] = true
                parts += Part(kind, range.first, range.last + 1, match.value)
            }
        }

        // What no token claimed, one stretch at a time, split where Hypixel left a gap.
        var i = 0
        while (i < plain.length) {
            if (taken[i]) {
                i++
                continue
            }
            var end = i
            while (end < plain.length && !taken[end]) end++
            addSections(plain, i, end, parts)
            i = end
        }

        parts.sortBy { it.start }
        // A race replaces the stats with its own pieces (a checkpoint count, "JUMP"); they belong to it.
        if (parts.any { it.kind == Kind.RACE }) {
            parts.replaceAll { if (it.kind == Kind.UNKNOWN) it.copy(kind = Kind.RACE) else it }
        }
        return read(plain, parts)
    }

    private fun addSections(plain: String, from: Int, to: Int, out: MutableList<Part>) {
        var start = from
        val stretch = plain.substring(from, to)
        val bounds = GAP.findAll(stretch).map { it.range }.toList()
        for (gap in bounds + listOf(stretch.length..stretch.length)) {
            addSection(plain, start, from + gap.first, out)
            start = from + gap.last + 1
        }
    }

    private fun addSection(plain: String, from: Int, to: Int, out: MutableList<Part>) {
        var start = from
        var end = to
        while (start < end && plain[start].isWhitespace()) start++
        while (end > start && plain[end - 1].isWhitespace()) end--
        if (start >= end) return
        val text = plain.substring(start, end)
        val kind = SECTIONS.firstOrNull { it.second.matches(text) }?.first ?: Kind.UNKNOWN
        out += Part(kind, start, end, text)
    }

    private fun read(plain: String, parts: List<Part>): Reading {
        var reading = Reading(parts)
        for (part in parts) {
            val pattern = TOKENS.firstOrNull { it.first == part.kind }?.second ?: continue
            val groups = pattern.matchEntire(part.text)?.groupValues ?: continue
            reading = when (part.kind) {
                Kind.HEALTH -> reading.copy(
                    health = number(groups[1]),
                    maxHealth = number(groups[2]),
                    healAmount = number(groups[3]),
                    healLevel = groups[4].firstOrNull()?.let { it - '▁' + 1 } ?: 0,
                )
                Kind.MANA -> reading.copy(
                    mana = number(groups[1]),
                    maxMana = number(groups[2]),
                    overflowMana = number(groups[3]),
                )
                Kind.VITALITY -> reading.copy(vitality = number(groups[1]), maxVitality = number(groups[2]))
                Kind.DEFENSE -> reading.copy(defense = number(groups[1]))
                Kind.MANA_USE -> reading.copy(manaUsed = number(groups[1]), ability = groups[2])
                Kind.NOT_ENOUGH_MANA -> reading.copy(notEnoughMana = true)
                else -> reading
            }
        }
        return reading
    }

    /** A number as Hypixel writes it, with commas; null for an empty group or one too long for an int. */
    private fun number(text: String): Int? {
        if (text.isEmpty()) return null
        return text.replace(",", "").toIntOrNull()
    }
}
