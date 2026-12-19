package net.alpaka.addons.features.waypoints

import net.alpaka.addons.utils.SkyblockUtils
import net.minecraft.client.Minecraft
import java.lang.ref.WeakReference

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

    /**
     * The islands by their tab list name, with the ids Skytils' exports know them by (Hypixel's
     * own server types). Kuudra was "instanced" in older exports.
     */
    private val KNOWN = linkedMapOf(
        "Private Island" to listOf("dynamic"),
        "Garden" to listOf("garden"),
        "Hub" to listOf("hub"),
        "Dark Auction" to listOf("dark_auction"),
        "The Farming Islands" to listOf("farming_1"),
        "The Park" to listOf("foraging_1"),
        "Moonglade Marsh" to listOf("foraging_2"),
        "Torrhus Canyon" to listOf("foraging_3"),
        "Spider's Den" to listOf("combat_1"),
        "The End" to listOf("combat_3"),
        "Crimson Isle" to listOf("crimson_isle"),
        "Gold Mine" to listOf("mining_1"),
        "Deep Caverns" to listOf("mining_2"),
        "Dwarven Mines" to listOf("mining_3"),
        "Crystal Hollows" to listOf("crystal_hollows"),
        "Mineshaft" to listOf("mineshaft"),
        "Backwater Bayou" to listOf("fishing_1"),
        "Lotus Atoll" to listOf("lotus_atoll"),
        "Jerry's Workshop" to listOf("winter"),
        "Dungeon Hub" to listOf("dungeon_hub"),
        "Catacombs" to listOf("dungeon"),
        "Kuudra" to listOf("kuudra", "instanced"),
        "The Rift" to listOf("rift"),
        "Critter Safari" to listOf("safari"),
    )

    /**
     * Islands Hypixel renamed, by their old name: Galatea is Moonglade Marsh since August 2026.
     * Both the tab list and saved groups go through it, so either name finds the same waypoints.
     */
    private val RENAMED = mapOf("Galatea" to "Moonglade Marsh")

    /** The island's name as the tab list gives it now, for a name saved before Hypixel renamed it. */
    @JvmStatic
    fun currentName(island: String): String = RENAMED[island] ?: island

    /** Every island a group can be put on from the menu, in the order the menu lists them. */
    @JvmStatic
    val names: List<String> get() = KNOWN.keys.toList()

    /** The island a Skytils export means by [id], or null for one it does not name. */
    @JvmStatic
    fun fromSkytils(id: String?): String? {
        if (id.isNullOrBlank()) return null
        val wanted = id.trim().lowercase()
        return KNOWN.entries.firstOrNull { wanted in it.value }?.key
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
            if (name.isNotEmpty()) return currentName(name)
        }
        return null
    }

    /**
     * After a world change the tab list is not read for this long: until Hypixel has rewritten it,
     * it may still name the island just left, whose waypoints would then flash up in the new one.
     */
    const val SETTLE_MS = 1000L

    private var current = OUTSIDE
    private var known = true
    /**
     * The world seen last, held weakly: the tick stops calling [refresh] once the player left, and a
     * strong reference here would keep the whole old world in memory until the next one is joined.
     */
    private var level = WeakReference<Any>(null)
    private var override: String? = null
    private var world = 0
    private var settleUntil = 0L

    /** The island the player is on; [EVERYWHERE] while SkyBlock has not named it yet. */
    @JvmStatic
    fun current(): String = override ?: current

    /** False on SkyBlock while the tab list names no island, or just after a world change. */
    @JvmStatic
    fun isKnown(): Boolean = override != null || known

    /**
     * Counts world changes. A new lobby of the same island is a new world too, which the island's
     * name alone does not tell.
     */
    @JvmStatic
    fun world(): Int = world

    /**
     * Notices a world change, and with [readTab] reads the tab list again. The feature's tick looks
     * for a new world every tick, which costs nothing, and reads the tab list twice a second.
     */
    @JvmStatic
    @JvmOverloads
    fun refresh(mc: Minecraft, readTab: Boolean = true) {
        val changed = mc.level !== level.get()
        if (changed) level = WeakReference(mc.level)
        val onSkyblock = SkyblockUtils.isOnSkyblock()
        update(changed, onSkyblock, if (readTab && onSkyblock) SkyblockUtils.getTabListLines() else null,
            System.currentTimeMillis())
    }

    /** [refresh] without the game: [tabLines] null when the tab list was not read this time. */
    @JvmStatic
    fun update(worldChanged: Boolean, onSkyblock: Boolean, tabLines: List<String>?, now: Long) {
        if (worldChanged) {
            world++
            settleUntil = now + SETTLE_MS
            current = if (onSkyblock) EVERYWHERE else OUTSIDE
            known = !onSkyblock
        }
        if (!onSkyblock) {
            current = OUTSIDE
            known = true
            return
        }
        if (current == OUTSIDE) {
            current = EVERYWHERE
            known = false
        }
        if (tabLines == null || now < settleUntil) return
        // A missing line keeps the island already read in this world: the widget can drop out of
        // the tab list for a moment while Hypixel rewrites it.
        val island = fromTabLines(tabLines) ?: return
        current = island
        known = true
    }

    /** For the screenshot tour, which has no tab list to read: the island to report, or null. */
    @JvmStatic
    fun devOverride(island: String?) {
        override = island
    }
}
