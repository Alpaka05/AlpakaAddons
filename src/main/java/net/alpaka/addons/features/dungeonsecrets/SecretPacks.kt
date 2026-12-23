package net.alpaka.addons.features.dungeonsecrets

import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.config.AtomicJsonFile
import net.alpaka.addons.features.dungeonmap.DungeonRooms
import net.fabricmc.loader.api.FabricLoader
import java.io.File
import java.io.IOException

/**
 * The player's packs of secrets and routes: one file each in `config/alpaka-secret-packs`, kept the
 * way it was imported, its authors' copyright lines included. A file put there by hand counts too.
 */
object SecretPacks {
    class Entry(val file: File, val pack: SecretPack) {
        val name: String get() = file.nameWithoutExtension
        val enabled: Boolean get() = name !in AlpakaConfig.instance.dungeonSecretsDisabledPacks
        /** How many of the [roomsWithSecrets] it has a route for. */
        val routeRooms: Int = pack.rooms.count { (room, secrets) -> secrets.routes.isNotEmpty() && room in roomsWithSecrets }
    }

    /** What became of a pack: the [entry] it is now, or the [problem]. [fresh] if its file was not there before. */
    class Import(val entry: Entry?, val problem: String?, val fresh: Boolean = false)

    /** The rooms there is something to find in; what a pack covers is counted against these. */
    val roomsWithSecrets: Set<String> by lazy { DungeonRooms.known().filter { it.secrets > 0 }.mapTo(HashSet()) { it.name } }

    private val names by lazy { RoomNames(DungeonRooms.known()) }
    private var dir: File? = null
    private var loaded: List<Entry>? = null

    /** Changes with every change of the packs, so a run picks the new ones up. */
    var revision = 0
        private set

    fun folder(): File = dir ?: FabricLoader.getInstance().configDir.resolve("alpaka-secret-packs").toFile().also { dir = it }

    /** Keeps the packs in another folder; for the tests and the screenshot tour. */
    @JvmStatic
    fun useFolder(other: File) {
        dir = other
        loaded = null
        revision++
    }

    /** Every pack, by name. Read when first asked for, so nobody without the feature waits for it. */
    fun all(): List<Entry> = loaded ?: read().also { loaded = it }

    /** Reads the folder again: files may have been added or taken out by hand. */
    @JvmStatic
    fun reload() {
        loaded = null
        revision++
    }

    private fun read(): List<Entry> {
        val files = folder().listFiles { file -> file.isFile && file.extension.equals("json", ignoreCase = true) } ?: return emptyList()
        return files.sortedBy(::order).mapNotNull { file ->
            val pack = try {
                if (file.length() > SecretFormats.MAX_CHARS) null
                else SecretFormats.parse(SecretFormats.json(AtomicJsonFile.read(file)), names)
            } catch (e: Exception) {
                AlpakaAddons.LOGGER.warn("Could not read the secret pack {}", file.name, e)
                null
            }
            if (pack == null) AlpakaAddons.LOGGER.warn("{} is no pack of dungeon secrets", file.name)
            else if (pack.unknown.isNotEmpty()) AlpakaAddons.LOGGER.info("Secret pack {}: no room of ours is called {}", file.name, pack.unknown)
            pack?.let { Entry(file, it) }
        }
    }

    private fun order(file: File) = file.name.lowercase()

    /** The marks and the routes for [room], each from the first pack that is on and has some. */
    fun forRoom(room: String): RoomSecrets? {
        val having = all().filter { it.enabled }.mapNotNull { it.pack.rooms[room] }
        if (having.isEmpty()) return null
        return RoomSecrets(having.firstOrNull { it.points.isNotEmpty() }?.points.orEmpty(),
            having.firstOrNull { it.routes.isNotEmpty() }?.routes.orEmpty())
    }

    /** Adds the pack in [text] as a file of its own; [noPack] is what to say if it is none. */
    fun import(text: String?, noPack: String = "Copy the text of a Secret Routes Mod, Odin or Dungeon Rooms Mod file first"): Import {
        val json = SecretFormats.json(text)
        val pack = SecretFormats.parse(json, names)
        if (json == null || pack == null) return Import(null, noPack)
        if (pack.rooms.isEmpty()) return Import(null, "None of its rooms is known")
        all().firstOrNull { sameContent(it.file, json) }?.let { return Import(null, "You already have it as ${it.name}") }
        return adopt(save(freeFile(pack.format + if (pack.format == "Odin") " Pack" else ""), json, pack))
    }

    /** Keeps the downloaded pack in [text] as [name], in place of the version it had before. */
    fun install(name: String, text: String?): Import = adopt(prepare(fileOf(name), text, all()))

    fun fileOf(name: String) = File(folder(), "$name.json")

    /**
     * The slow part of [install]: reads the pack in [text] and writes it to [file], unless one of the
     * packs that are there ([have]) is the same. Any thread; the packs only change with [adopt].
     */
    fun prepare(file: File, text: String?, have: List<Entry>): Import {
        val json = SecretFormats.json(text)
        val pack = SecretFormats.parse(json, names)
        if (json == null || pack == null || pack.rooms.isEmpty()) return Import(null, "The download holds no routes")
        have.firstOrNull { sameContent(it.file, json) }?.let {
            return Import(null, if (it.file == file) "You have the newest version" else "You already have it as ${it.name}")
        }
        return save(file, json, pack)
    }

    fun named(name: String): Entry? = all().firstOrNull { it.name == name }

    private fun save(file: File, json: String, pack: SecretPack): Import {
        val fresh = !file.exists()
        try {
            AtomicJsonFile.write(file, json)
        } catch (e: IOException) {
            AlpakaAddons.LOGGER.warn("Could not save the secret pack", e)
            return Import(null, "The file could not be saved")
        }
        return Import(Entry(file, pack), null, fresh)
    }

    /** Takes a pack whose file has just been written in among the others, without reading those again. Client thread. */
    fun adopt(result: Import): Import {
        val entry = result.entry ?: return result
        // A name used before may still be on the list of those switched off. A newer version of a
        // pack that is there stays off if it was.
        if (result.fresh && AlpakaConfig.instance.dungeonSecretsDisabledPacks.remove(entry.name)) AlpakaConfig.save()
        loaded = loaded?.let { packs -> (packs.filter { it.file != entry.file } + entry).sortedBy { order(it.file) } }
        revision++
        return result
    }

    /** Compared unpacked: a file put there by hand may be Base64 or start with a byte order mark. */
    private fun sameContent(file: File, json: String) = try {
        SecretFormats.json(AtomicJsonFile.read(file)) == json
    } catch (e: Exception) {
        false
    }

    private fun freeFile(base: String): File {
        var n = 1
        while (true) {
            val file = File(folder(), if (n == 1) "$base.json" else "$base $n.json")
            if (!file.exists()) return file
            n++
        }
    }

    fun toggle(entry: Entry) {
        val off = AlpakaConfig.instance.dungeonSecretsDisabledPacks
        if (!off.remove(entry.name)) off.add(entry.name)
        AlpakaConfig.save()
        revision++
    }

    fun delete(entry: Entry): Boolean {
        val gone = entry.file.delete() || !entry.file.exists()
        if (gone && AlpakaConfig.instance.dungeonSecretsDisabledPacks.remove(entry.name)) AlpakaConfig.save()
        reload()
        return gone
    }
}
