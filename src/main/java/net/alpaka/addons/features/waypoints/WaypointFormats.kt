package net.alpaka.addons.features.waypoints

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayInputStream
import java.util.Base64
import java.util.zip.GZIPInputStream
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Reading waypoints other mods export, and writing ours the way they read them.
 *
 * Read are the formats mining routes are passed around in:
 *  - Coleweight and SoopyV2 ordered waypoints: a JSON list of `{x, y, z, r, g, b, options: {name}}`,
 *    the name being the stop's number. SkyHanni's Ordered Waypoints export the same.
 *  - Skytils: `<Skytils-Waypoint-Data>(V1):` and gzipped Base64, or plain Base64, of
 *    `{categories: [{name, island, waypoints: [{name, x, y, z, enabled, color}]}]}`.
 *  - Plain lines of "x y z" with an optional name behind, as copied from chat or a spreadsheet.
 *
 * Written is the Coleweight list, which all of them read.
 */
object WaypointFormats {
    private const val SKYTILS_HEADER = "<Skytils-Waypoint-Data>(V1):"
    /** A clipboard beyond this is not a waypoint list, and a gzip bomb must not be unpacked whole. */
    private const val MAX_CHARS = 4_000_000
    private val GSON = GsonBuilder().disableHtmlEscaping().create()
    private val LINE = Regex("""^\s*(-?\d+(?:\.\d+)?)[\s,;]+(-?\d+(?:\.\d+)?)[\s,;]+(-?\d+(?:\.\d+)?)(?:[\s,;]+(.*?))?\s*$""")
    private val COORD_PREFIX = Regex("""(?i)\b[xyz]\s*[:=]\s*""")

    /** One group as read, before it gets a name and an island of its own. */
    class Imported(val name: String?, val island: String?, val route: Boolean, val color: Int?, val waypoints: List<Waypoint>)

    /** The groups in [text], empty when it is none of the formats. Never throws. */
    @JvmStatic
    fun parse(text: String?): List<Imported> {
        val trimmed = text?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > MAX_CHARS) return emptyList()
        return try {
            val json = when {
                trimmed.startsWith(SKYTILS_HEADER) -> gunzip(Base64.getDecoder().decode(trimmed.substring(SKYTILS_HEADER.length).trim()))
                trimmed.startsWith("[") || trimmed.startsWith("{") -> trimmed
                else -> base64Json(trimmed)
            }
            if (json != null) fromJson(JsonParser.parseString(json)) else fromLines(trimmed)
        } catch (e: Exception) {
            emptyList()
        }.filter { it.waypoints.isNotEmpty() }
    }

    private fun gunzip(bytes: ByteArray): String {
        GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
            val data = input.readNBytes(MAX_CHARS + 1)
            require(data.size <= MAX_CHARS)
            return String(data, Charsets.UTF_8)
        }
    }

    /** Skytils before its header: the JSON as Base64, sometimes gzipped. Null if [text] is not that. */
    private fun base64Json(text: String): String? {
        if (text.any { it.isWhitespace() } || text.length < 16) return null
        val bytes = try {
            Base64.getDecoder().decode(text)
        } catch (e: IllegalArgumentException) {
            return null
        }
        val decoded = if (bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) gunzip(bytes)
        else String(bytes, Charsets.UTF_8)
        val start = decoded.trimStart()
        return if (start.startsWith("{") || start.startsWith("[")) decoded else null
    }

    private fun fromJson(root: JsonElement): List<Imported> {
        if (root is JsonObject && root.has("categories")) {
            return root.getAsJsonArray("categories").mapNotNull { element ->
                val category = element as? JsonObject ?: return@mapNotNull null
                val entries = (category.get("waypoints") as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
                val points = entries.mapNotNull(::waypoint)
                Imported(string(category, "name"), Islands.fromSkytils(string(category, "island")),
                    isNumbered(points), entries.firstNotNullOfOrNull(::color), points)
            }
        }
        // A list of waypoints, or SoopyV2's object of them keyed by their number.
        val entries: List<JsonObject> = when (root) {
            is JsonArray -> root.mapNotNull { it as? JsonObject }
            is JsonObject -> root.entrySet().sortedBy { it.key.toIntOrNull() ?: Int.MAX_VALUE }.mapNotNull { it.value as? JsonObject }
            else -> emptyList()
        }
        val points = entries.mapNotNull(::waypoint)
        val island = entries.firstNotNullOfOrNull { Islands.fromSkytils(string(it, "island")) }
        return listOf(Imported(null, island, isNumbered(points), entries.firstNotNullOfOrNull(::color), ordered(points)))
    }

    private fun waypoint(json: JsonObject): Waypoint? {
        val x = number(json, "x") ?: return null
        val y = number(json, "y") ?: return null
        val z = number(json, "z") ?: return null
        val name = string(json.get("options") as? JsonObject, "name") ?: string(json, "name") ?: ""
        return Waypoint(floor(x).toInt(), floor(y).toInt(), floor(z).toInt(), clean(name))
    }

    /** Coleweight's r, g, b from 0 to 1, or Skytils' packed color. */
    private fun color(json: JsonObject): Int? {
        val r = number(json, "r")
        val g = number(json, "g")
        val b = number(json, "b")
        if (r != null && g != null && b != null) {
            fun channel(v: Double) = (v.coerceIn(0.0, 1.0) * 255).roundToInt()
            return (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
        }
        val packed = number(json, "color") ?: return null
        return packed.toLong().toInt() or (0xFF shl 24)
    }

    private fun fromLines(text: String): List<Imported> {
        val points = ArrayList<Waypoint>()
        for (line in text.lineSequence()) {
            if (line.isBlank()) continue
            // "x: 512, y: 80, z: -300" reads like "512 80 -300".
            val match = LINE.matchEntire(line.replace(COORD_PREFIX, "")) ?: return emptyList()
            val (x, y, z, name) = match.destructured
            points.add(Waypoint(floor(x.toDouble()).toInt(), floor(y.toDouble()).toInt(), floor(z.toDouble()).toInt(), clean(name)))
        }
        return listOf(Imported(null, null, false, null, points))
    }

    /** A route's stops are named by their number, 1 to n; anything else is a set of named places. */
    private fun isNumbered(points: List<Waypoint>): Boolean =
        points.size > 1 && points.all { it.name.toIntOrNull() != null }

    /** Numbered stops in the order of their numbers, whatever order the list has them in. */
    private fun ordered(points: List<Waypoint>): List<Waypoint> =
        if (isNumbered(points)) points.sortedBy { it.name.toInt() } else points

    private fun number(json: JsonObject, key: String): Double? {
        val value = json.get(key) ?: return null
        if (!value.isJsonPrimitive) return null
        return try {
            value.asDouble.takeIf { it.isFinite() }
        } catch (e: NumberFormatException) {
            null
        }
    }

    private fun string(json: JsonObject?, key: String): String? {
        val value = json?.get(key) ?: return null
        return if (value.isJsonPrimitive) value.asString else null
    }

    /** A name as it can be shown and typed: no formatting codes, no line breaks, not endless. */
    @JvmStatic
    fun clean(name: String): String = clean(name, MAX_NAME)

    fun clean(text: String, max: Int): String =
        text.replace(Regex("§."), "").filter { it.code >= 32 && it.code != 127 }.trim().take(max)

    const val MAX_NAME = 48

    /**
     * The group as a Coleweight list. A route's stops are named by their place in it, which is what
     * ordered waypoints go by; a stop's own name would not be a number there.
     */
    @JvmStatic
    fun export(group: WaypointGroup): String {
        val r = (group.color shr 16 and 0xFF) / 255.0
        val g = (group.color shr 8 and 0xFF) / 255.0
        val b = (group.color and 0xFF) / 255.0
        val list = JsonArray()
        group.waypoints.forEachIndexed { index, waypoint ->
            val entry = JsonObject()
            entry.addProperty("x", waypoint.x)
            entry.addProperty("y", waypoint.y)
            entry.addProperty("z", waypoint.z)
            entry.addProperty("r", round3(r))
            entry.addProperty("g", round3(g))
            entry.addProperty("b", round3(b))
            val options = JsonObject()
            options.addProperty("name", if (group.route || waypoint.name.isEmpty()) (index + 1).toString() else waypoint.name)
            entry.add("options", options)
            list.add(entry)
        }
        return GSON.toJson(list)
    }

    private fun round3(v: Double) = Math.round(v * 1000.0) / 1000.0

    /**
     * The read groups as groups of our own on [island], each under a name no group has yet. A
     * route's stops lose their numbers as names: their place in the list is the number.
     */
    @JvmStatic
    fun toGroups(imported: List<Imported>, island: String): List<WaypointGroup> = imported.map { read ->
        val base = read.name?.let(::clean)?.takeIf { it.isNotEmpty() } ?: if (read.route) "Route" else "Waypoints"
        val group = WaypointGroup(base, read.island ?: island, read.route, read.color ?: WaypointGroup.DEFAULT_COLOR)
        for (waypoint in read.waypoints) {
            group.waypoints.add(Waypoint(waypoint.x, waypoint.y, waypoint.z, if (read.route) "" else waypoint.name))
        }
        group
    }
}
