package net.alpaka.addons.features.sessionrecap

import com.google.gson.GsonBuilder
import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.config.AtomicJsonFile
import net.fabricmc.loader.api.FabricLoader
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The recaps of the last sessions, one file each in `config/alpaka-session-recap/`, named after the
 * session's start ("2026-12-15_17-02-11.json"), and `current.json` for the session still being
 * played, written every minute so a crash loses at most that.
 *
 * One file per session: a file that cannot be read costs that one session, which is moved aside as
 * `<name>.corrupt-<time>` rather than overwritten. A file from a newer version is read as far as this
 * one understands it. Only the newest [KEEP] are kept.
 */
object SessionStore {
    /** The layout written now. 1: the first. */
    const val VERSION = 1
    const val KEEP = 50
    private const val CURRENT = "current.json"

    private val GSON = GsonBuilder().setPrettyPrinting().serializeNulls().create()
    private val NAME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.ROOT)

    private var directory: File? = null
    private var loaded: MutableList<SessionRecord>? = null
    /** Each loaded record's file, to write it again when it is marked seen. */
    private val files = java.util.IdentityHashMap<SessionRecord, File>()

    fun directory(): File = directory
        ?: FabricLoader.getInstance().configDir.resolve("alpaka-session-recap").toFile().also { directory = it }

    /** Keeps the recaps in another folder, read afresh; for the tests and the screenshot tour. */
    @JvmStatic
    fun useDirectory(other: File) {
        directory = other
        loaded = null
        files.clear()
    }

    /** Every finished session, the newest first. Read from disk once. */
    @JvmStatic
    fun sessions(): List<SessionRecord> = all()

    private fun all(): MutableList<SessionRecord> {
        loaded?.let { return it }
        val list = ArrayList<SessionRecord>()
        val names = directory().listFiles { f -> f.isFile && f.name.endsWith(".json") && f.name != CURRENT }
        for (file in names ?: emptyArray()) {
            val record = read(file) ?: continue
            files[record] = file
            list += record
        }
        list.sortByDescending { it.startMs }
        loaded = list
        prune(list)
        return list
    }

    /** A session's file, or null when it cannot be read; an unreadable one is moved aside. */
    private fun read(file: File): SessionRecord? = try {
        val json = AtomicJsonFile.read(file)
        if (json == null) null else parse(json) ?: throw IllegalStateException("not a session")
    } catch (e: Exception) {
        val aside = AtomicJsonFile.quarantine(file)
        AlpakaAddons.LOGGER.warn("Could not read the session recap {}; moved it to {}", file.name, aside, e)
        null
    }

    /** A record from its JSON, repaired where a hand-edited file left things out; null for no session. */
    fun parse(json: String): SessionRecord? {
        val r = GSON.fromJson(json, SessionRecord::class.java) ?: return null
        if (r.startMs <= 0L) return null
        sanitize(r)
        return r
    }

    fun toJson(r: SessionRecord): String = GSON.toJson(r)

    /** Gson leaves out what a file leaves out, even where Kotlin says it cannot be null. */
    @Suppress("SENSELESS_COMPARISON", "USELESS_ELVIS")
    private fun sanitize(r: SessionRecord) {
        r.account = r.account ?: ""
        r.accountId = r.accountId ?: ""
        r.islands = (r.islands ?: LinkedHashMap()).filterTo(LinkedHashMap()) { it.key != null && it.value != null && it.value >= 0 }
        r.coins = r.coins ?: SessionRecord.Coins()
        r.coinTimeline = (r.coinTimeline ?: ArrayList()).filterNotNullTo(ArrayList())
        r.skills = (r.skills ?: LinkedHashMap()).filterTo(LinkedHashMap()) { it.key != null && it.value != null && it.value.isFinite() }
        r.approximateSkills = (r.approximateSkills ?: ArrayList()).filterNotNullTo(ArrayList())
        r.levelUps = (r.levelUps ?: LinkedHashMap()).filterTo(LinkedHashMap()) { it.key != null && it.value != null }
        r.drops = (r.drops ?: ArrayList()).filterNotNullTo(ArrayList())
        for (d in r.drops) {
            d.name = d.name ?: ""
            d.kind = d.kind ?: "DROP"
            d.tier = d.tier ?: ""
            if (d.count < 1) d.count = 1
        }
        r.drops.removeAll { it.name.isBlank() }
        r.slayer = (r.slayer ?: LinkedHashMap()).filterTo(LinkedHashMap()) { it.key != null && it.value != null && it.value > 0 }
        r.dungeons = (r.dungeons ?: ArrayList()).filterNotNullTo(ArrayList())
        for (d in r.dungeons) {
            d.floor = d.floor ?: ""
            d.grade = d.grade ?: ""
        }
        r.kuudra = (r.kuudra ?: LinkedHashMap()).filterTo(LinkedHashMap()) { it.key != null && it.value != null && it.value > 0 }
        r.profit = (r.profit ?: LinkedHashMap()).filterTo(LinkedHashMap()) { it.key != null && it.value != null && it.value.isFinite() }
    }

    /** Files a finished session, the newest of the list. */
    @JvmStatic
    fun add(r: SessionRecord) {
        val list = all()
        list.removeAll { it === r }
        list.add(0, r)
        list.sortByDescending { it.startMs }
        val file = File(directory(), NAME.format(Instant.ofEpochMilli(r.startMs).atZone(ZoneId.systemDefault())) + ".json")
        files[r] = file
        write(file, r)
        prune(list)
    }

    /** Takes a finished session out again, to go on with it; see [SessionRecorder]. */
    @JvmStatic
    fun remove(r: SessionRecord) {
        all().removeAll { it === r }
        files.remove(r)?.delete()
    }

    /** Writes a finished session again, after it was marked seen. */
    @JvmStatic
    fun update(r: SessionRecord) {
        val file = files[r] ?: return
        write(file, r)
    }

    /** The session being played, written so a crash or a killed game does not lose it. */
    @JvmStatic
    fun saveCurrent(r: SessionRecord) = write(File(directory(), CURRENT), r)

    @JvmStatic
    fun clearCurrent() {
        File(directory(), CURRENT).delete()
    }

    /** The session a crash left in `current.json`, or null; the file is gone afterwards. */
    @JvmStatic
    fun takeCurrent(): SessionRecord? {
        val file = File(directory(), CURRENT)
        if (!file.exists()) return null
        val record = read(file)
        file.delete()
        return record
    }

    private fun write(file: File, r: SessionRecord) {
        try {
            AtomicJsonFile.write(file, toJson(r))
        } catch (e: Exception) {
            AlpakaAddons.LOGGER.warn("Could not save the session recap {}", file.name, e)
        }
    }

    /** Deletes what is past the newest [KEEP]. */
    private fun prune(list: MutableList<SessionRecord>) {
        while (list.size > KEEP) {
            val old = list.removeAt(list.size - 1)
            files.remove(old)?.delete()
        }
    }
}
