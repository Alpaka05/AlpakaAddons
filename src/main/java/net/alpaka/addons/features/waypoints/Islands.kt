package net.alpaka.addons.features.waypoints

import net.alpaka.addons.utils.SkyblockUtils
import net.minecraft.client.Minecraft

/**
 * Which SkyBlock island the player is on, by the name the tab list's Area widget gives it
 * ("Crystal Hollows", "Hub"). Waypoint groups belong to an island by that name.
 *
 * The tab list is the only place that names the island itself: the sidebar's zone line names a
 * part of it ("Jungle", "Village"), and Hypixel sends most islands as a plain Overworld.
 */
object Islands {
    /** A group with this island is shown on every island. */
    const val EVERYWHERE = ""

    /** Where waypoints set outside SkyBlock belong: another server, or a singleplayer world. */
    const val OUTSIDE = "Outside SkyBlock"

    /** The islands by their tab list name, with the id Skytils' exports know them by. */
    private val KNOWN = linkedMapOf(
        "Private Island" to "dynamic",
        "Garden" to "garden",
        "Hub" to "hub",
        "The Farming Islands" to "farming_1",
        "The Park" to "foraging_1",
        "Galatea" to "foraging_2",
        "Spider's Den" to "combat_1",
        "The End" to "combat_3",
        "Crimson Isle" to "crimson_isle",
        "Gold Mine" to "mining_1",
        "Deep Caverns" to "mining_2",
        "Dwarven Mines" to "mining_3",
        "Crystal Hollows" to "crystal_hollows",
        "Mineshaft" to "mineshaft",
        "Backwater Bayou" to "fishing_1",
        "Jerry's Workshop" to "winter",
        "Dungeon Hub" to "dungeon_hub",
        "Catacombs" to "dungeon",
        "Kuudra" to "instanced",
        "The Rift" to "rift",
    )

    /** Every island a group can be put on from the menu, in the order the menu lists them. */
    @JvmStatic
    val names: List<String> get() = KNOWN.keys.toList()

    /** The island a Skytils export means by [id], or null for one it does not name. */
    @JvmStatic
    fun fromSkytils(id: String?): String? {
        if (id.isNullOrBlank()) return null
        return KNOWN.entries.firstOrNull { it.value == id.trim().lowercase() }?.key
    }

    /**
     * The island the tab list names: "Area: Crystal Hollows", or "Dungeon: Catacombs" inside a run,
     * where the Area widget is replaced. Null when neither line is there, which is the case with
     * the widget switched off and for a moment after changing islands.
     */
    @JvmStatic
    fun fromTabLines(lines: List<String>): String? {
        for (raw in lines) {
            val line = raw.trim()
            val name = when {
                line.startsWith("Area: ") -> line.substring("Area: ".length)
                line.startsWith("Dungeon: ") -> line.substring("Dungeon: ".length)
                else -> continue
            }.trim()
            if (name.isNotEmpty()) return name
        }
        return null
    }

    private var current = OUTSIDE
    private var known = true
    private var level: Any? = null
    private var override: String? = null

    /** The island the player is on; [EVERYWHERE] while SkyBlock has not named it yet. */
    @JvmStatic
    fun current(): String = override ?: current

    /** False on SkyBlock while the tab list names no island. */
    @JvmStatic
    fun isKnown(): Boolean = override != null || known

    /** Read again, twice a second from the feature's tick; a new world starts from nothing. */
    fun refresh(mc: Minecraft) {
        if (mc.level !== level) {
            level = mc.level
            current = if (SkyblockUtils.isOnSkyblock()) EVERYWHERE else OUTSIDE
            known = current == OUTSIDE
        }
        if (!SkyblockUtils.isOnSkyblock()) {
            current = OUTSIDE
            known = true
            return
        }
        val island = fromTabLines(SkyblockUtils.getTabListLines())
        // A missing line keeps the island already read in this world: the widget can drop out of
        // the tab list for a moment while Hypixel rewrites it.
        if (island != null) {
            current = island
            known = true
        } else if (current == OUTSIDE) {
            current = EVERYWHERE
            known = false
        }
    }

    /** For the screenshot tour, which has no tab list to read: the island to report, or null. */
    @JvmStatic
    fun devOverride(island: String?) {
        override = island
    }
}
