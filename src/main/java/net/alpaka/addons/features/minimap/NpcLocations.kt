package net.alpaka.addons.features.minimap

import com.google.gson.JsonParser
import net.alpaka.addons.AlpakaAddons
import java.io.Reader

/** A SkyBlock character, the block it stands at and which face of [NpcHeads] it has. */
class Npc(@JvmField val name: String, @JvmField val x: Int, @JvmField val y: Int, @JvmField val z: Int, @JvmField val head: Int)

/**
 * Where SkyBlock's NPCs stand, by island, for the full map.
 *
 * It is a list shipped with the mod (assets/alpaka/minimap/npcs.json, made by
 * tools/BuildNpcLocations.py), not a look at the entities around the player: an NPC is on the map
 * whether or not the game has it loaded, and nothing on the map comes from an entity.
 */
object NpcLocations {
    private const val FILE = "/assets/alpaka/minimap/npcs.json"

    private val byIsland: Map<String, List<Npc>> by lazy {
        try {
            NpcLocations::class.java.getResourceAsStream(FILE)?.reader(Charsets.UTF_8)?.use(::parse) ?: emptyMap()
        } catch (e: Exception) {
            AlpakaAddons.LOGGER.warn("Island Minimap: could not read the NPC locations", e)
            emptyMap()
        }
    }

    /** For the screenshot tour, whose world is not an island of SkyBlock: these instead of the list. */
    @JvmField var devInstead: List<Npc>? = null

    /** The NPCs of [island] (named as in Islands), none for one the list does not have. */
    @JvmStatic
    fun on(island: String): List<Npc> = devInstead ?: byIsland[island] ?: emptyList()

    /** Every island's NPCs by its name; [here] is the one the player is on. */
    fun all(here: String): Map<String, List<Npc>> = devInstead?.let { byIsland + (here to it) } ?: byIsland

    /** Reads `{ "Hub": [["Agnes", 11, 76, 1, 392], ...], ... }`. */
    fun parse(reader: Reader): Map<String, List<Npc>> =
        JsonParser.parseReader(reader).asJsonObject.entrySet().associate { (island, npcs) ->
            island to npcs.asJsonArray.map { entry ->
                val npc = entry.asJsonArray
                Npc(npc[0].asString, npc[1].asInt, npc[2].asInt, npc[3].asInt, npc[4].asInt)
            }
        }
}
