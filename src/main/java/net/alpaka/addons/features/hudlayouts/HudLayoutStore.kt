package net.alpaka.addons.features.hudlayouts

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.config.AtomicJsonFile
import net.alpaka.addons.features.waypoints.Islands
import java.io.File
import java.util.Locale

/** What the layouts file holds: the layouts besides Default, in the player's order, and what Default hides. */
class HudLayoutData(val layouts: List<HudLayoutProfile>, val defaultHidden: Set<String>)

/**
 * The layouts file's format, without the file:
 *
 * ```
 * {
 *   "version": 1,
 *   "layouts": [
 *     { "name": "Dungeons", "rules": [{"island": "Catacombs"}, {"zone": "Kuudra's Hollow"}],
 *       "hidden": ["slayer_session"], "hud": {"performanceHudX": 10, "performanceHudScale": 1.25, ...} }
 *   ],
 *   "defaultHidden": []
 * }
 * ```
 *
 * The Default layout's positions are not in here: they stay in alpaka.json, where they were before
 * layouts existed, so nothing about the Default layout depends on this file.
 *
 * Reading is lenient below the top level: a layout, rule or value that makes no sense is left out
 * and the rest is kept, so one bad hand edit costs that entry, not every layout.
 */
object HudLayoutCodec {
    const val VERSION = 1
    /** More rules than any layout needs; a file with thousands is not one the player made. */
    private const val MAX_RULES = 64
    private const val MAX_LAYOUTS = 64

    private val GSON = GsonBuilder().setPrettyPrinting().create()

    @JvmStatic
    fun encode(layouts: List<HudLayoutProfile>, defaultHidden: Collection<String>): String {
        val root = JsonObject()
        root.addProperty("version", VERSION)
        val list = JsonArray()
        for (layout in layouts) {
            val entry = JsonObject()
            entry.addProperty("name", layout.name)
            val rules = JsonArray()
            for (rule in layout.rules) {
                if (rule.value.isEmpty()) continue
                rules.add(JsonObject().apply { addProperty(rule.kind.name.lowercase(Locale.ROOT), rule.value) })
            }
            entry.add("rules", rules)
            entry.add("hidden", strings(layout.hidden))
            val hud = JsonObject()
            for (field in HudLayoutFields.ALL) layout.values[field.key]?.let { hud.add(field.key, it) }
            entry.add("hud", hud)
            list.add(entry)
        }
        root.add("layouts", list)
        root.add("defaultHidden", strings(defaultHidden))
        return GSON.toJson(root)
    }

    private fun strings(values: Collection<String>) = JsonArray().apply { values.forEach { add(it) } }

    /**
     * The layouts in [json]. Throws when the text is no JSON object at all, which is a damaged
     * file rather than a hand edit; the caller moves it aside.
     */
    @JvmStatic
    fun decode(json: String): HudLayoutData {
        val root = JsonParser.parseString(json)
        check(root.isJsonObject) { "not a layouts file" }
        val obj = root.asJsonObject
        val layouts = ArrayList<HudLayoutProfile>()
        val taken = HashSet<String>()
        taken.add(HudLayoutProfile.DEFAULT_NAME.lowercase(Locale.ROOT))
        for (element in array(obj, "layouts")) {
            if (layouts.size >= MAX_LAYOUTS) break
            if (!element.isJsonObject) continue
            val entry = element.asJsonObject
            val name = HudLayoutNames.unique(HudLayoutNames.clean(string(entry, "name") ?: ""), taken)
            taken.add(name.lowercase(Locale.ROOT))
            val layout = HudLayoutProfile(name)
            for (ruleElement in array(entry, "rules")) {
                if (layout.rules.size >= MAX_RULES) break
                rule(ruleElement)?.let { layout.rules.add(it) }
            }
            layout.hidden.addAll(hidden(array(entry, "hidden")))
            val hud = entry.get("hud")
            if (hud != null && hud.isJsonObject) {
                for ((key, value) in hud.asJsonObject.entrySet()) {
                    val accepted = HudLayoutFields.field(key)?.accept(value) ?: continue
                    layout.values[key] = accepted
                }
            }
            layouts.add(layout)
        }
        return HudLayoutData(layouts, hidden(array(obj, "defaultHidden")))
    }

    private fun rule(element: JsonElement): LayoutRule? {
        if (!element.isJsonObject) return null
        val obj = element.asJsonObject
        string(obj, "island")?.let { return if (it.isBlank()) null else LayoutRule(LayoutRule.Kind.ISLAND, Islands.currentName(it.trim())) }
        string(obj, "zone")?.let { return if (it.isBlank()) null else LayoutRule(LayoutRule.Kind.ZONE, it) }
        return null
    }

    /** HUD ids; the chat is never hidden, since that would hide every message. */
    private fun hidden(values: JsonArray): Set<String> {
        val ids = LinkedHashSet<String>()
        for (value in values) {
            val id = if (value.isJsonPrimitive && value.asJsonPrimitive.isString) value.asString.trim() else continue
            if (id.isNotEmpty() && HudLayoutFields.canHide(id)) ids.add(id)
        }
        return ids
    }

    private fun array(obj: JsonObject, key: String): JsonArray {
        val value = obj.get(key)
        return if (value != null && value.isJsonArray) value.asJsonArray else JsonArray()
    }

    private fun string(obj: JsonObject, key: String): String? {
        val value = obj.get(key)
        return if (value != null && value.isJsonPrimitive && value.asJsonPrimitive.isString) value.asString else null
    }
}

/** Layout names: what may be in one, and keeping them apart. */
object HudLayoutNames {

    /** [raw] without formatting codes and control characters, trimmed and cut to [HudLayoutProfile.MAX_NAME]. */
    @JvmStatic
    fun clean(raw: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < raw.length) {
            val c = raw[i++]
            // A formatting code goes with the character after it: "§cRed" is "Red".
            if (c == '§') {
                i++
                continue
            }
            if (!c.isISOControl()) out.append(c)
        }
        return out.toString().trim().take(HudLayoutProfile.MAX_NAME).trim()
    }

    /**
     * [name], or with a number after it when another layout already has it ("Dungeons 2"). [taken]
     * holds the names in lower case, the Default layout's among them. A blank name becomes "Layout".
     */
    @JvmStatic
    fun unique(name: String, taken: Set<String>): String {
        val base = name.ifBlank { "Layout" }
        if (base.lowercase(Locale.ROOT) !in taken) return base
        var n = 2
        while (true) {
            val suffix = " $n"
            val candidate = base.take(HudLayoutProfile.MAX_NAME - suffix.length).trim() + suffix
            if (candidate.lowercase(Locale.ROOT) !in taken) return candidate
            n++
        }
    }
}

/**
 * The layouts file, `config/alpaka-hud-layouts/layouts.json`. Kept out of the settings file like
 * the waypoints: Reset All Settings puts the Default layout back, but the layouts the player built
 * stay.
 */
object HudLayoutStore {

    private var file: File? = null

    /** A notice for the player once in game, when the file could not be read; cleared once taken. */
    private var loadNotice: String? = null

    @JvmStatic
    fun file(): File = file ?: net.fabricmc.loader.api.FabricLoader.getInstance().configDir
        .resolve("alpaka-hud-layouts").resolve("layouts.json").toFile().also { file = it }

    /** Keeps the layouts in another file; for the tests and the screenshot tour. */
    @JvmStatic
    fun useFile(other: File) {
        file = other
    }

    /**
     * The layouts in the file: none when there is no file yet, which is every player's first start
     * with layouts. A file that cannot be read is moved aside rather than overwritten by the next
     * save, and everything falls back to the Default layout.
     */
    @JvmStatic
    fun load(): HudLayoutData {
        val source = file()
        val json = try {
            AtomicJsonFile.read(source)
        } catch (e: Exception) {
            AlpakaAddons.LOGGER.warn("Could not read the HUD layouts in {}", source, e)
            null
        } ?: return HudLayoutData(emptyList(), emptySet())
        if (json.isBlank()) return HudLayoutData(emptyList(), emptySet())
        return try {
            HudLayoutCodec.decode(json)
        } catch (e: Exception) {
            val aside = AtomicJsonFile.quarantine(source)
            val where = if (aside != null) " The damaged file was kept as ${aside.name}." else ""
            loadNotice = "§eYour HUD layouts file was damaged, so every HUD uses the Default layout.$where"
            AlpakaAddons.LOGGER.warn("The HUD layouts file was unreadable; using the Default layout.{}", where, e)
            HudLayoutData(emptyList(), emptySet())
        }
    }

    @JvmStatic
    fun save(layouts: List<HudLayoutProfile>, defaultHidden: Collection<String>) {
        try {
            AtomicJsonFile.write(file(), HudLayoutCodec.encode(layouts, defaultHidden))
        } catch (e: Exception) {
            AlpakaAddons.LOGGER.warn("Could not save the HUD layouts", e)
        }
    }

    @JvmStatic
    fun takeLoadNotice(): String? = loadNotice.also { loadNotice = null }
}
