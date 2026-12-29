package net.alpaka.addons.features.dungeonsecrets

import net.alpaka.addons.features.dungeonmap.RoomInfo

/**
 * Finds the room of our table a pack means. Odin's packs use the table's names ("Altar"); the data
 * that goes back to Dungeon Rooms Mod names a room with its number of secrets behind it
 * ("Altar-6"), and Secret Routes Mod adds ":1" for a second route.
 *
 * Most of those names are the table's own once the number is off, and the number checks the match:
 * "Waterfall-2" is not the table's Waterfall with its 8 secrets. The rooms the two call by different
 * names are in [ALIASES], put together from their names, shapes and secret counts, and checked against
 * the cores Secret Routes Mod has for its rooms (its high Blaze room is the table's lower one), or
 * against where Stella's list has the same room's secrets. A name
 * that could be more than one room is in neither, so that it is reported at the import instead of its
 * marks being shown in the wrong room.
 */
class RoomNames(rooms: Collection<RoomInfo>) {
    private val byName = rooms.associateBy { plain(it.name) }

    /** The table's name for [name], or null. */
    fun resolve(name: String): String? {
        val base = name.replace(VARIANT, "").trim()
        ALIASES[plain(base)]?.let { alias -> return byName[plain(alias)]?.name }
        byName[plain(base)]?.let { return it.name }
        val match = NUMBERED.matchEntire(base) ?: return null
        val room = byName[plain(match.groupValues[1])] ?: return null
        return room.name.takeIf { room.secrets == match.groupValues[2].toIntOrNull() }
    }

    companion object {
        private val VARIANT = Regex(":\\d+$")
        private val NUMBERED = Regex("(.+?)-(\\d+)")

        private fun plain(name: String) = name.lowercase().filter { it.isLetterOrDigit() }

        private val ALIASES = mapOf(
            "blaze-room-1-high" to "Lower Blaze",
            "blaze-room-1-low" to "Higher Blaze",
            "creeper-room" to "Creeper Beams",
            "crypts-1" to "Criss-Cross",
            "dino-dig-site-4" to "Dino Site",
            "double-stair-3" to "Staircase",
            "draw-bridge-6" to "Pirate",
            "four-banner-1" to "Rare Carpets",
            "hanging-vines-1" to "Three Floors",
            "lava-pool-3" to "Lava Pit",
            "lava-skull-3" to "Rare Overgrown",
            "lava-skulls-3" to "Ritual",
            "mini-rail-track-3" to "Rail Track",
            "mithril-cave-10" to "Mines",
            "pillars-1" to "Rare Pillars",
            "rail-track-9" to "Rails",
            "redstone-skull-3" to "Redstone Crypt",
            "sanctuary-1" to "Vinny 8 Ball",
            "sewer-7" to "Pipes",
            "silvers-sword-1" to "Silver Sword",
            "trap-hard-4" to "Old Trap",
            "trap-very-hard-3" to "New Trap",
            "waterfall-2" to "Small Waterfall",
            "withermancers-4" to "Withermancer",
        ).mapKeys { plain(it.key) }
    }
}
