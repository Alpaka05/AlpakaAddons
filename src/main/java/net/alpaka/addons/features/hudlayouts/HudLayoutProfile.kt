package net.alpaka.addons.features.hudlayouts

import com.google.gson.JsonPrimitive
import java.util.Locale

/**
 * Where the player is, as far as layout rules care: the island the tab list names and the zone on
 * the sidebar ("Village", "Kuudra's Hollow (T5)", "Wizard Tower").
 *
 * [island] is null while it is not known: off SkyBlock, just after a warp, or with the tab list's
 * Area widget switched off. [zone] is null when the sidebar shows no zone line.
 */
data class LayoutPlace(val onSkyblock: Boolean, val island: String?, val zone: String?) {
    companion object {
        @JvmField
        val OFF_SKYBLOCK = LayoutPlace(false, null, null)

        /**
         * The characters Hypixel puts in front of the sidebar's zone line: "⏣" on most islands,
         * "ф" in the Rift, and a glyph from Hypixel's own font on some newer sidebars.
         */
        private val ZONE_MARKERS = charArrayOf('⏣', 'ф', '')

        /**
         * The zone the sidebar names, from its lines with the colors already stripped: " ⏣ Village"
         * gives "Village", " ф Wizard Tower" gives "Wizard Tower". Null without a zone line.
         */
        @JvmStatic
        fun zoneFrom(sidebarLines: List<String>): String? {
            for (line in sidebarLines) {
                val at = line.indexOfAny(ZONE_MARKERS)
                if (at < 0) continue
                val zone = clean(line.substring(at + 1))
                if (zone.isNotEmpty()) return zone
            }
            return null
        }

        /**
         * A zone's text without what Hypixel uses to keep sidebar rows apart: emoji and symbols
         * between a row's halves ("⚽", "🎂"), invisible format characters and glyphs of its own
         * font. No zone name has any of them; letters, digits, "'", "-" and brackets stay.
         */
        private fun clean(text: String): String {
            val out = StringBuilder(text.length)
            for (c in text) {
                when (Character.getType(c).toByte()) {
                    Character.SURROGATE, Character.FORMAT, Character.PRIVATE_USE, Character.OTHER_SYMBOL -> continue
                }
                if (c.isWhitespace() && (out.isEmpty() || out.last() == ' ')) continue
                out.append(if (c.isWhitespace()) ' ' else c)
            }
            return out.toString().trim()
        }
    }
}

/**
 * One condition of a layout: an island by its tab list name ("Crimson Isle", "Catacombs"), or a
 * zone, which matches every sidebar zone line that contains its text ("Plot" for every Garden plot).
 */
class LayoutRule(val kind: Kind, value: String) {
    enum class Kind(val label: String) { ISLAND("Island"), ZONE("Zone") }

    var value: String = value.trim()
        set(v) { field = v.trim() }

    fun matches(place: LayoutPlace): Boolean {
        if (value.isEmpty()) return false
        return when (kind) {
            Kind.ISLAND -> place.island != null && place.island.equals(value, ignoreCase = true)
            Kind.ZONE -> place.zone != null && place.zone.lowercase(Locale.ROOT).contains(value.lowercase(Locale.ROOT))
        }
    }

    fun copy() = LayoutRule(kind, value)
}

/**
 * A named HUD layout: where each HUD is and how large ([values], keyed as in [HudLayoutFields]),
 * which HUDs it hides, and where it is used ([rules]).
 *
 * [values] may leave settings out (a HUD added in a later version, a value that was unusable in the
 * file); those come from the Default layout. The Default layout has no rules: it is what is left
 * wherever no other layout matches.
 */
class HudLayoutProfile(name: String, val isDefault: Boolean = false) {
    var name: String = name
        internal set

    @JvmField
    val rules: MutableList<LayoutRule> = ArrayList()

    /** The ids of the HUDs this layout does not show. */
    @JvmField
    val hidden: MutableSet<String> = LinkedHashSet()

    @JvmField
    var values: MutableMap<String, JsonPrimitive> = LinkedHashMap()

    fun matches(place: LayoutPlace): Boolean = !isDefault && rules.any { it.matches(place) }

    /** "Crimson Isle, Zone Dragontail", for the list of layouts. */
    fun rulesSummary(): String = when {
        isDefault -> "Everywhere Else"
        rules.none { it.value.isNotEmpty() } -> "No Rules"
        else -> rules.filter { it.value.isNotEmpty() }
            .joinToString(", ") { if (it.kind == LayoutRule.Kind.ZONE) "Zone ${it.value}" else it.value }
    }

    companion object {
        const val DEFAULT_NAME = "Default"
        const val MAX_NAME = 24
    }
}

/** Which layout applies where. */
object HudLayoutRules {

    /**
     * The layout for [place]: the first of [layouts] with a rule that matches it, in the order the
     * player put them in, or [fallback] (the Default layout) when none does.
     */
    @JvmStatic
    fun pick(layouts: List<HudLayoutProfile>, place: LayoutPlace, fallback: HudLayoutProfile): HudLayoutProfile =
        layouts.firstOrNull { it.matches(place) } ?: fallback

    /**
     * Whether to keep the current layout for now instead of picking one: on SkyBlock with no island
     * known yet, shortly after a world change ([sinceWorldChangeMs]). A warp shows an empty tab
     * list and sidebar for a moment; picking then would slide every HUD to the Default layout and
     * straight back. Once [settleMs] have passed, an island that is still unknown means the Area
     * widget is off, and zones alone decide.
     */
    @JvmStatic
    fun holds(place: LayoutPlace, sinceWorldChangeMs: Long, settleMs: Long): Boolean =
        place.island == null && sinceWorldChangeMs < settleMs
}
