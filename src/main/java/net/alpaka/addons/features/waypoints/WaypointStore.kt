package net.alpaka.addons.features.waypoints

import com.google.gson.GsonBuilder
import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.config.AtomicJsonFile
import net.fabricmc.loader.api.FabricLoader
import java.io.File

/** One marked block. A waypoint without a name of its own shows its number in a route. */
class Waypoint(
    @JvmField var x: Int = 0,
    @JvmField var y: Int = 0,
    @JvmField var z: Int = 0,
    @JvmField var name: String = "",
) {
    fun copy() = Waypoint(x, y, z, name)
}

/**
 * A named set of waypoints on one island. As a route its waypoints are walked in order, and only
 * the ones around the next stop are shown; otherwise all of them are.
 */
class WaypointGroup(
    @JvmField var name: String = "",
    /** The island's tab list name, or [Islands.EVERYWHERE]. */
    @JvmField var island: String = Islands.EVERYWHERE,
    @JvmField var route: Boolean = false,
    @JvmField var color: Int = DEFAULT_COLOR,
) {
    @JvmField var enabled: Boolean = true
    @JvmField var waypoints: MutableList<Waypoint> = ArrayList()

    fun shownOn(island: String) = enabled && (this.island == Islands.EVERYWHERE || this.island == island)

    companion object {
        const val DEFAULT_COLOR = 0xFF4FC3F7.toInt()
    }
}

/**
 * Every waypoint group, kept in `config/alpaka-waypoints.json` rather than in the settings file:
 * a mining route alone is a few hundred entries, and a reset of the settings must not take the
 * player's routes with it.
 */
object WaypointStore {
    /** What the file holds. */
    private class Saved {
        var groups: MutableList<WaypointGroup> = ArrayList()
        /** The group new waypoints are added to, by its place in [groups]; -1 for none. */
        var target: Int = -1
    }

    private val GSON = GsonBuilder().setPrettyPrinting().create()

    @JvmStatic
    var groups: MutableList<WaypointGroup> = ArrayList()
        private set

    /** The group the Add Waypoint key and "/awp add" add to; null lets the island's own group take them. */
    @JvmStatic
    var target: WaypointGroup? = null

    private var file: File? = null

    private fun file(): File =
        file ?: FabricLoader.getInstance().configDir.resolve("alpaka-waypoints.json").toFile().also { file = it }

    /** Keeps the waypoints in another file, starting empty; for the tests and the screenshot tour. */
    @JvmStatic
    fun useFile(other: File) {
        file = other
        groups = ArrayList()
        target = null
    }

    @JvmStatic
    fun load() {
        val source = file()
        try {
            val json = AtomicJsonFile.read(source) ?: return
            val saved = GSON.fromJson(json, Saved::class.java) ?: return
            groups = sanitize(saved.groups)
            target = groups.getOrNull(saved.target)
        } catch (e: Exception) {
            // Kept aside rather than overwritten by the next save: it may hold hours of route building.
            val aside = AtomicJsonFile.quarantine(source)
            AlpakaAddons.LOGGER.warn("Could not read the waypoints; the file was moved to {}", aside, e)
        }
    }

    /** A hand-edited file may leave lists and names out; Gson then leaves them null. */
    private fun sanitize(read: MutableList<WaypointGroup>?): MutableList<WaypointGroup> {
        val result = ArrayList<WaypointGroup>()
        for (group in read ?: return result) {
            @Suppress("SENSELESS_COMPARISON")
            if (group == null) continue
            @Suppress("USELESS_ELVIS") run {
                group.name = group.name ?: ""
                group.island = Islands.currentName(group.island ?: Islands.EVERYWHERE)
                group.waypoints = (group.waypoints ?: ArrayList()).filterNotNullTo(ArrayList())
                for (waypoint in group.waypoints) waypoint.name = waypoint.name ?: ""
            }
            result.add(group)
        }
        return result
    }

    /** Called after every change: writes the file. */
    @JvmStatic
    fun changed() {
        if (target != null && target !in groups) target = null
        val saved = Saved()
        saved.groups = groups
        saved.target = groups.indexOf(target)
        try {
            AtomicJsonFile.write(file(), GSON.toJson(saved))
        } catch (e: Exception) {
            AlpakaAddons.LOGGER.warn("Could not save the waypoints", e)
        }
    }

    /**
     * The group a new waypoint on [island] goes into: the chosen target if it is shown there, else
     * the island's own group of plain waypoints, made on first use and named after the island.
     */
    @JvmStatic
    fun groupForNew(island: String): WaypointGroup {
        target?.let { if (it.island == Islands.EVERYWHERE || it.island == island) return it }
        val name = if (island == Islands.EVERYWHERE) "Everywhere" else island
        groups.firstOrNull { !it.route && it.island == island && it.name == name }?.let { return it }
        return WaypointGroup(name, island).also { groups.add(it) }
    }

    /** A name no other group has: "Route", "Route 2", ... */
    @JvmStatic
    fun freeName(base: String): String {
        if (groups.none { it.name.equals(base, ignoreCase = true) }) return base
        var n = 2
        while (groups.any { it.name.equals("$base $n", ignoreCase = true) }) n++
        return "$base $n"
    }
}
