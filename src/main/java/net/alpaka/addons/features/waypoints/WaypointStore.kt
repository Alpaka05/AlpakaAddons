package net.alpaka.addons.features.waypoints

import com.google.gson.GsonBuilder
import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.client.StartupNotices
import net.alpaka.addons.config.AtomicJsonFile
import net.fabricmc.loader.api.FabricLoader
import java.io.File
import java.io.IOException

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

    /**
     * The file is there but could neither be read nor moved aside: saving now would replace every
     * route in it with what this session added.
     */
    @Volatile
    private var readFailed = false

    private fun file(): File =
        file ?: FabricLoader.getInstance().configDir.resolve("alpaka-waypoints.json").toFile().also { file = it }

    /** Keeps the waypoints in another file, starting empty; for the tests and the screenshot tour. */
    @JvmStatic
    fun useFile(other: File) {
        file = other
        groups = ArrayList()
        target = null
        readFailed = false
    }

    @JvmStatic
    fun load() {
        val source = file()
        readFailed = false
        val bytes = try {
            AtomicJsonFile.readBytes(source) ?: return
        } catch (e: IOException) {
            // Unreadable but maybe intact (locked by a virus scanner or a cloud client, say): left
            // where it is, and not saved this session, so the next edit cannot replace every route.
            readFailed = true
            AlpakaAddons.LOGGER.warn("Could not read the waypoints; they are not saved this session", e)
            StartupNotices.fileProblem("Your waypoints file couldn't be read, so changes this session aren't saved. Restart the game to try again.")
            return
        }
        try {
            // Decoded here: bytes that are no UTF-8 are damage, like JSON that doesn't parse.
            val saved = GSON.fromJson(AtomicJsonFile.text(bytes), Saved::class.java) ?: return
            groups = sanitize(saved.groups)
            target = groups.getOrNull(saved.target)
        } catch (e: RuntimeException) {
            // Kept aside rather than overwritten by the next save: it may hold hours of route building.
            val aside = AtomicJsonFile.quarantine(source)
            if (aside == null) {
                readFailed = true
                AlpakaAddons.LOGGER.warn("Could not parse the waypoints, nor move the file aside; they are not saved this session", e)
                StartupNotices.fileProblem("Your waypoints file is damaged, so changes this session aren't saved.")
            } else {
                AlpakaAddons.LOGGER.warn("Could not parse the waypoints; the file was moved to {}", aside, e)
                StartupNotices.fileProblem("Your waypoints file was damaged, so you start with none. The old file was kept as ${aside.name}.")
            }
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
        // Already logged when the file couldn't be read.
        if (readFailed) return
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
