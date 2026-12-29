package net.alpaka.addons.features.dungeonsecrets

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.alpaka.addons.features.waypoints.WaypointFormats
import java.io.ByteArrayInputStream
import java.util.Base64
import java.util.zip.GZIPInputStream
import kotlin.math.floor

/**
 * Reads the files dungeon secrets and routes are passed around in. The mod ships none of them: they
 * belong to their authors, and the player brings the one they want.
 *
 *  - Secret Routes Mod: a room's list of steps, each with `locations` (the way), `etherwarps`,
 *    `mines`, `interacts`, `tnts`, `bonzo_staffs`, `enderpearls` with `enderpearlangles` (pitch, yaw) and the
 *    `secret` at its end.
 *  - Dungeon Rooms Mod: a room's list of `{secretName: "1 - Chest", category, x, y, z}`. Skyblocker
 *    has the same per room file (`{info: {name}, secrets: [...]}`), and its own custom waypoints as
 *    `{secretIndex, category, name, pos: [x, y, z]}`.
 *  - Odin: a room's list of `{blockPos: {x, y, z}, title, type}`, plain or as gzipped Base64.
 *
 * All of them hold a map of room names. Which format an entry has is told by the entry itself, so a
 * file somebody merged by hand is read too.
 */
object SecretFormats {
    /** Beyond this it is no route file, and a gzip bomb must not be unpacked whole. */
    const val MAX_CHARS = 8_000_000

    /** A coordinate further out than this is a mistake: no room is longer than 127 blocks. */
    private const val MAX_XZ = 256.0
    private const val MIN_Y = -64.0
    private const val MAX_Y = 320.0

    private val NUMBERS = Regex("^\\s*(\\d+(?:\\s*/\\s*\\d+)*)")

    /** The JSON in [text], unpacked if it is Base64; null if there is none. */
    fun json(text: String?): String? {
        val trimmed = bare(text ?: "")
        if (trimmed.isEmpty() || trimmed.length > MAX_CHARS) return null
        if (trimmed.startsWith("{")) return trimmed
        return try {
            val bytes = Base64.getMimeDecoder().decode(trimmed)
            if (bytes.size < 3 || bytes[0] != 0x1f.toByte() || bytes[1] != 0x8b.toByte()) return null
            GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
                val data = input.readNBytes(MAX_CHARS + 1)
                if (data.size > MAX_CHARS) null else bare(String(data, Charsets.UTF_8)).takeIf { it.startsWith("{") }
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Without the byte order mark some editors put in front, and the space around. */
    private fun bare(text: String) = text.trim().removePrefix("\uFEFF").trim()

    /** The pack in [json], or null when it holds nothing for any room we know. Never throws. */
    fun parse(json: String?, names: RoomNames): SecretPack? {
        val root = try {
            JsonParser.parseString(json ?: return null) as? JsonObject ?: return null
        } catch (e: RuntimeException) {
            return null
        }
        val points = LinkedHashMap<String, MutableList<SecretPoint>>()
        val routes = LinkedHashMap<String, MutableList<List<RouteStep>>>()
        val unknown = ArrayList<String>()
        var format = ""
        for ((key, value) in roomLists(root)) {
            // Secret Routes Mod keeps its way through the F7 boss among the rooms; it is none.
            if (key.startsWith("f7boss")) continue
            val entries = value.mapNotNull { it as? JsonObject }
            val steps = entries.mapNotNull(::step)
            val marks = entries.mapNotNull { entry -> mark(entry)?.let { if (entry.has("category")) turned(it, key) else it } }
            if (steps.isEmpty() && marks.isEmpty()) continue
            if (format.isEmpty()) format = when {
                steps.isNotEmpty() -> "Secret Routes Mod"
                entries.any { it.has("category") } -> "Dungeon Rooms Mod"
                else -> "Odin"
            }
            val room = names.resolve(key)
            if (room == null) {
                unknown += key
                continue
            }
            if (steps.isNotEmpty()) routes.getOrPut(room) { ArrayList() } += steps
            if (marks.isNotEmpty()) points.getOrPut(room) { ArrayList() } += marks
        }
        val rooms = (points.keys + routes.keys).associateWith { RoomSecrets(points[it]?.distinct().orEmpty(), routes[it].orEmpty()) }
        if (rooms.isEmpty() && unknown.isEmpty()) return null
        val credit = string(root, "#copyright") ?: string(root, "copyright") ?: ""
        return SecretPack(rooms, unknown, format, WaypointFormats.clean(credit, 200))
    }

    /** The lists by room: the root's own, or Skyblocker's one room per file. */
    private fun roomLists(root: JsonObject): List<Pair<String, JsonArray>> {
        val single = root.get("secrets") as? JsonArray
        val name = string(root.get("info") as? JsonObject, "name")
        if (single != null && name != null) return listOf(name to single)
        return root.entrySet().mapNotNull { (key, value) -> (value as? JsonArray)?.let { key to it } }
    }

    // --------------------------------------------------------------------------------- a route's step

    private fun step(json: JsonObject): RouteStep? {
        if (!json.has("locations") && json.get("secret") !is JsonObject) return null
        val path = blocks(json, "locations", SecretType.OTHER)
        val helpers = blocks(json, "etherwarps", SecretType.ETHERWARP) + blocks(json, "mines", SecretType.STONK) +
            blocks(json, "interacts", SecretType.LEVER) + blocks(json, "tnts", SecretType.SUPERBOOM) +
            blocks(json, "bonzo_staffs", SecretType.OTHER).map { it.copy(title = "Bonzo Staff") }
        val angles = (json.get("enderpearlangles") as? JsonArray)?.map(::numbers).orEmpty()
        val pearls = (json.get("enderpearls") as? JsonArray)?.mapIndexedNotNull { index, element ->
            val at = numbers(element)
            val angle = angles.getOrNull(index)
            if (!valid(at) || angle == null || angle.size < 2) null
            // Secret Routes Mod writes the yaw a quarter turn off and adds it again when it draws.
            else PearlThrow(at[0], at[1], at[2], angle[0].toFloat(), angle[1].toFloat() + 90f)
        }.orEmpty()
        val secret = json.get("secret") as? JsonObject
        val type = when (string(secret, "type")?.lowercase()) {
            "interact" -> SecretType.CLICK
            "item" -> SecretType.ITEM
            "bat" -> SecretType.BAT
            "prince" -> SecretType.PRINCE
            // "exit", "exitroute", and "dummy" or nothing for a step that only leads somewhere.
            else -> SecretType.EXIT
        }
        val at = numbers(secret?.get("location"))
        val named = secret != null && string(secret, "type")?.lowercase() != "dummy" && valid(at)
        val target = when {
            named -> point(type, at)
            // It ends where its way does.
            path.isNotEmpty() -> path.last().copy(type = SecretType.EXIT)
            else -> return null
        }
        return RouteStep(path, helpers, pearls, target)
    }

    private fun blocks(json: JsonObject, key: String, type: SecretType): List<SecretPoint> =
        (json.get(key) as? JsonArray)?.map(::numbers)?.filter(::valid)?.map { point(type, it) }.orEmpty()

    // -------------------------------------------------------------------------------- a single mark

    /** How a room's list has to be turned: by half, in a room that ends at [maxX] and [maxZ], or by a quarter. */
    private class Turn(val maxX: Int, val maxZ: Int, val quarter: Boolean = false)

    /**
     * The rooms Dungeon Rooms Mod, and Skyblocker after it, has the other way round than everybody
     * else. Told by laying its list over the routes of FlameOfWar and 3ppopka and over Stella's list,
     * which agree with each other and, in Pipes, with the game (2026-12).
     */
    private val TURNED = mapOf(
        "Sewer-7" to Turn(126, 30),
        "Slime-5" to Turn(94, 30),
        "Lava-Skulls-3" to Turn(30, 30),
        "Redstone-Skull-3" to Turn(30, 30),
        "Crypts-1" to Turn(30, 30, quarter = true),
    )

    /** Only by that mod's own name for the room: a list under the table's name is somebody else's. */
    private fun turned(point: SecretPoint, room: String): SecretPoint {
        val turn = TURNED.entries.firstOrNull { it.key.equals(room.replace(' ', '-'), ignoreCase = true) }?.value ?: return point
        return if (turn.quarter) point.copy(x = turn.maxZ - point.z, z = point.x)
        else point.copy(x = turn.maxX - point.x, z = turn.maxZ - point.z)
    }

    private fun mark(json: JsonObject): SecretPoint? {
        if (json.has("locations")) return null
        val at = position(json) ?: return null
        val category = string(json, "category")
        val name = clean(string(json, "secretName") ?: string(json, "name") ?: string(json, "title"))
        if (category != null || json.has("secretName")) {
            val numbers = NUMBERS.find(name)
            val groups = number(json, "secretIndex")?.let { setOf(it.toInt()) }
                ?: numbers?.groupValues?.get(1)?.split('/')?.mapNotNull { it.trim().toIntOrNull() }?.toSet().orEmpty()
            val type = SecretType.of(category) ?: SecretType.of(name) ?: SecretType.OTHER
            // "4 - Button Puzzle" says more than its category does; "1 - Chest" does not.
            val title = if (type == SecretType.OTHER) name.substring(numbers?.range?.last?.plus(1) ?: 0).trimStart(' ', '-') else ""
            return point(type, at).copy(groups = groups, title = title)
        }
        // Odin's. A secret says in its title what it is, if anything does.
        val fromTitle = SecretType.of(name)
        val type = when (string(json, "type")?.uppercase()) {
            "SECRET" -> fromTitle?.takeIf { it.secret } ?: SecretType.SECRET
            "ETHERWARP" -> SecretType.ETHERWARP
            else -> if (boolean(json, "secret")) fromTitle?.takeIf { it.secret } ?: SecretType.SECRET
                else fromTitle?.takeIf { !it.secret } ?: SecretType.OTHER
        }
        return point(type, at).copy(title = name)
    }

    private fun position(json: JsonObject): List<Double>? {
        val pos = json.get("pos") ?: json.get("blockPos")
        val at = when (pos) {
            is JsonArray -> numbers(pos)
            is JsonObject -> xyz(pos)
            else -> xyz(json)
        }
        return at.takeIf(::valid)
    }

    private fun xyz(json: JsonObject) = listOfNotNull(number(json, "x"), number(json, "y"), number(json, "z"))

    // ---------------------------------------------------------------------------------------- values

    private fun point(type: SecretType, at: List<Double>) =
        SecretPoint(type, floor(at[0]).toInt(), floor(at[1]).toInt(), floor(at[2]).toInt())

    private fun valid(at: List<Double>) = at.size == 3 && at[0] in -MAX_XZ..MAX_XZ && at[1] in MIN_Y..MAX_Y && at[2] in -MAX_XZ..MAX_XZ

    /** The numbers of a `[x, y, z]`; shorter if one of them is none. */
    private fun numbers(element: JsonElement?): List<Double> = (element as? JsonArray)?.mapNotNull(::number).orEmpty()

    private fun number(json: JsonObject, key: String): Double? = json.get(key)?.let(::number)

    private fun number(element: JsonElement): Double? = try {
        if (element.isJsonPrimitive) element.asDouble.takeIf { it.isFinite() } else null
    } catch (e: NumberFormatException) {
        null
    }

    private fun string(json: JsonObject?, key: String): String? = json?.get(key)?.takeIf { it.isJsonPrimitive }?.asString

    private fun boolean(json: JsonObject, key: String): Boolean = string(json, key).equals("true", ignoreCase = true)

    private fun clean(text: String?) = WaypointFormats.clean(text ?: "")
}
