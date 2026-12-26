package net.alpaka.addons.features.dungeonsecrets

import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.config.AtomicJsonFile
import net.alpaka.addons.features.dungeonmap.DungeonRooms
import net.fabricmc.loader.api.FabricLoader
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.HexFormat

/**
 * The player's packs of secrets and routes: one file each in `config/alpaka-secret-packs`, kept the
 * way it was imported, its authors' copyright lines included. A file put there by hand counts too.
 */
object SecretPacks {
    class Entry(val file: File, val pack: SecretPack, val print: String) {
        val name: String get() = file.nameWithoutExtension
        val enabled: Boolean get() = name !in AlpakaConfig.instance.dungeonSecretsDisabledPacks
        /** How many of the [roomsWithSecrets] it has a route for. */
        val routeRooms: Int = pack.rooms.count { (room, secrets) -> secrets.routes.isNotEmpty() && room in roomsWithSecrets }
    }

    /** What became of a pack: the [entry] it is now, or the [problem]. */
    class Import(val entry: Entry?, val problem: String?)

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
    fun all(): List<Entry> = loaded ?: readFolder(emptyList()).also { loaded = it }

    /** Reads the folder again: files may have been added or taken out by hand. Packs that are the same stay as they are. */
    @JvmStatic
    fun reload() {
        loaded = readFolder(loaded.orEmpty())
        revision++
    }

    private fun readFolder(known: List<Entry>): List<Entry> {
        val files = folder().listFiles { file -> file.isFile && file.extension.equals("json", ignoreCase = true) } ?: return emptyList()
        return files.sortedBy(::order).mapNotNull { file ->
            val read = try {
                val json = if (file.length() > SecretFormats.MAX_CHARS) null else SecretFormats.json(AtomicJsonFile.read(file))
                known.firstOrNull { it.file == file && json != null && it.print == print(json) }?.let { return@mapNotNull it }
                read(json)
            } catch (e: Exception) {
                AlpakaAddons.LOGGER.warn("Could not read the secret pack {}", file.name, e)
                null
            }
            val pack = read?.pack
            if (pack == null) AlpakaAddons.LOGGER.warn("{} is no pack of dungeon secrets", file.name)
            else if (pack.unknown.isNotEmpty()) AlpakaAddons.LOGGER.info("Secret pack {}: no room of ours is called {}", file.name, pack.unknown)
            read?.let { Entry(file, it.pack, it.print) }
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

    /** A pack's text once it has been read. [print] tells whether two are the same, however their files are written. */
    class Text(val json: String, val pack: SecretPack, val print: String)

    /** Reads a pack without keeping it; null if [text] is none. Any thread: the packs themselves are the client thread's. */
    fun read(text: String?): Text? {
        val json = SecretFormats.json(text) ?: return null
        return Text(json, SecretFormats.parse(json, names) ?: return null, print(json))
    }

    private fun print(json: String) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.toByteArray()))

    /** Adds the pack in [text] as a file of its own; [noPack] is what to say if it is none. */
    fun import(text: String?, noPack: String = "Copy the text of a Secret Routes Mod, Odin or Dungeon Rooms Mod file first"): Import {
        val read = read(text) ?: return Import(null, noPack)
        if (read.pack.rooms.isEmpty()) return Import(null, "None of its rooms is known")
        same(read)?.let { return Import(null, "You already have it as ${it.name}") }
        return save(freeFile(read.pack.format + if (read.pack.format == "Odin") " Pack" else ""), read)
    }

    /** Keeps a downloaded pack as [name], in place of the version it had before. */
    fun install(name: String, read: Text?): Import {
        if (read == null || read.pack.rooms.isEmpty()) return Import(null, "The download holds no routes")
        val file = File(folder(), "$name.json")
        same(read)?.let { return Import(null, if (it.file == file) "You have the newest version" else "You already have it as ${it.name}") }
        return save(file, read)
    }

    fun named(name: String): Entry? = all().firstOrNull { it.name == name }

    private fun same(read: Text) = all().firstOrNull { it.print == read.print && it.file.exists() }

    private fun save(file: File, read: Text): Import {
        val new = !file.exists()
        try {
            AtomicJsonFile.write(file, read.json)
        } catch (e: IOException) {
            AlpakaAddons.LOGGER.warn("Could not save the secret pack", e)
            return Import(null, "The file could not be saved")
        }
        // A name used before may still be on the list of those switched off. A newer version of a
        // pack that is there stays off if it was.
        if (new && AlpakaConfig.instance.dungeonSecretsDisabledPacks.remove(file.nameWithoutExtension)) AlpakaConfig.save()
        val entry = Entry(file, read.pack, read.print)
        // The others are not read again for it.
        loaded = (all().filter { it.file != file } + entry).sortedBy { order(it.file) }
        revision++
        return Import(entry, null)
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
        loaded = all().filter { it !== entry || !gone }
        revision++
        return gone
    }
}
