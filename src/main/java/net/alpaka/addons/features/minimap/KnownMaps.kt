package net.alpaka.addons.features.minimap

import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.features.waypoints.Islands
import net.fabricmc.loader.api.FabricLoader
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32

/**
 * What the map knows of an island before the game has loaded any of it, so it is there as a whole from
 * the first moment.
 *
 * It comes from two places: a map that ships with the mod (assets/alpaka/minimap/islands), and on top
 * of it the chunks the player has seen on that island before, kept in config/alpaka-island-maps. So an
 * island without a ready-made map is there from the second visit on, as far as it was walked, and one
 * Hypixel has rebuilt since corrects itself. Only blocks a map draws are kept ([PackedChunk]).
 *
 * Not for islands that are different each time or belong to somebody ([CHANGING]).
 */
object KnownMaps {
    private const val SHIPPED = "/assets/alpaka/minimap/islands/"

    /** Made anew for every lobby or run, or somebody's own: what was seen there last says nothing. */
    private val CHANGING = setOf("Private Island", "Garden", "Crystal Hollows", "Mineshaft", "Catacombs", "Kuudra")

    /** An island's chunks. Read by the game's thread and the worker, written by the worker. */
    class Island(@JvmField val name: String, private val base: Int, shipped: Map<Long, ByteArray>, seen: Map<Long, ByteArray>) {
        private val chunks = ConcurrentHashMap<Long, ByteArray>(shipped).apply { putAll(seen) }
        /** The chunks of the player's own, those that go into the file. */
        private val own = ConcurrentHashMap<Long, ByteArray>(seen)
        @Volatile private var unsaved = false

        fun has(key: Long): Boolean = chunks.containsKey(key)
        fun get(key: Long): ByteArray? = chunks[key]
        fun keys(): Set<Long> = chunks.keys
        fun isEmpty(): Boolean = chunks.isEmpty()

        /** Takes in how the chunk looks now, if that is news. */
        fun saw(key: Long, packed: ByteArray) {
            val known = chunks[key]
            if (known != null && known.contentEquals(packed)) return
            // Around a map that ships there is nothing; that is not worth writing down.
            if (known == null && packed.isEmpty() && base != 0) return
            if (own.size >= IslandMapFile.MAX_CHUNKS || ScanQueue.keyX(key) !in SHORT || ScanQueue.keyZ(key) !in SHORT) return
            chunks[key] = packed
            own[key] = packed
            unsaved = true
        }

        /** Writes the player's own chunks into [folder] if there are new ones; on the worker. */
        fun save(folder: Path) {
            if (!unsaved) return
            unsaved = false
            try {
                Files.createDirectories(folder)
                val file = folder.resolve(fileName(name))
                val fresh = folder.resolve(fileName(name) + ".tmp")
                Files.newOutputStream(fresh).use { IslandMapFile.write(it, IslandMapFile.Content(base, HashMap(own))) }
                Files.move(fresh, file, StandardCopyOption.REPLACE_EXISTING)
            } catch (e: Exception) {
                AlpakaAddons.LOGGER.warn("Island Minimap: could not save the map of {}", name, e)
            }
        }
    }

    private val SHORT = Short.MIN_VALUE..Short.MAX_VALUE

    private val folder: Path by lazy { FabricLoader.getInstance().configDir.resolve("alpaka-island-maps") }

    /** The island asked for last, and what was read of it; written by the worker once it is done. */
    @Volatile private var wanted: String? = null
    @Volatile private var loaded: Island? = null

    /** Whether the island always looks the same, so it can be known beforehand. */
    fun canKnow(island: String): Boolean = island in Islands.names && island !in CHANGING

    /** The island's map once it has been read, null until then and for one that cannot be known. */
    fun open(island: String): Island? {
        if (wanted != island) {
            close()
            if (!canKnow(island)) return null
            wanted = island
            MapWorker.execute {
                val read = load(island, folder)
                if (wanted == island) loaded = read
            }
        }
        return loaded?.takeIf { it.name == island }
    }

    /** Lets go of the island, after saving it. */
    fun close() {
        save()
        wanted = null
        loaded = null
    }

    fun save() {
        val island = loaded ?: return
        MapWorker.execute { island.save(folder) }
    }

    /** The game closes: saves what is left and waits for it, though not long. */
    fun stopping() {
        val island = loaded ?: return
        try {
            MapWorker.submit { island.save(folder) }.get(5, TimeUnit.SECONDS)
        } catch (e: Exception) {
            AlpakaAddons.LOGGER.warn("Island Minimap: the map of {} was not saved in time", island.name, e)
        }
    }

    /** "Spider's Den" is spiders_den.map, as tools/BuildIslandMaps.py names it too. */
    fun fileName(island: String): String =
        island.lowercase(java.util.Locale.ROOT).replace("'", "").replace(Regex("[^a-z0-9]+"), "_") + ".map"

    /** Reads what ships of the island and what is in [folder]; either may be missing. */
    fun load(island: String, folder: Path): Island {
        var base = 0
        var shipped = emptyMap<Long, ByteArray>()
        try {
            KnownMaps::class.java.getResourceAsStream(SHIPPED + fileName(island))?.use { it.readBytes() }?.let { bytes ->
                base = CRC32().apply { update(bytes) }.value.toInt()
                shipped = IslandMapFile.read(ByteArrayInputStream(bytes)).chunks
            }
        } catch (e: Exception) {
            AlpakaAddons.LOGGER.warn("Island Minimap: could not read the map of {}", island, e)
        }
        var seen = emptyMap<Long, ByteArray>()
        val file = folder.resolve(fileName(island))
        try {
            if (Files.exists(file)) {
                val content = Files.newInputStream(file).use(IslandMapFile::read)
                // Seen before the map that ships now was made, so that one is newer.
                if (content.base == base) seen = content.chunks
            }
        } catch (e: Exception) {
            AlpakaAddons.LOGGER.warn("Island Minimap: could not read the saved map of {}, starting a new one", island, e)
        }
        return Island(island, base, shipped, seen)
    }
}
