package net.alpaka.addons.features.gallery

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The kinds of moment the gallery keeps, as its filter names them. */
enum class MomentKind(val id: String, val label: String) {
    DROP("drop", "Rare Drops"),
    PERSONAL_BEST("personal_best", "Personal Bests"),
    LEVEL_UP("level_up", "Level Ups");

    companion object {
        fun byId(id: String?): MomentKind? = entries.firstOrNull { it.id == id }
    }
}

/**
 * One picture of the gallery and what it shows, kept as JSON next to the image under the same name:
 * `2026-12-15_21.04.33_judgement-core.png` and `.json`.
 *
 * [kind] is null for a picture whose JSON is missing or unreadable: it still shows, under its file
 * name and the file's date. [itemId] is a SkyBlock item's id for a drop (its look and price),
 * [icon] a Minecraft item that stands for the moment otherwise ("minecraft:diamond_sword" for a
 * Combat level). [value] is what the drop was worth in coins when it came, if a price was known.
 */
data class GalleryEntry(
    val base: String,
    val kind: MomentKind?,
    val title: String,
    val detail: String = "",
    val itemId: String? = null,
    val icon: String? = null,
    val value: Double? = null,
    val timeMs: Long,
    val island: String = "",
    val line: String = "",
    val hud: Boolean = true,
    val width: Int = 0,
    val height: Int = 0,
) {
    fun toJson(): String {
        val json = JsonObject()
        json.addProperty("version", VERSION)
        kind?.let { json.addProperty("kind", it.id) }
        json.addProperty("title", title)
        if (detail.isNotEmpty()) json.addProperty("detail", detail)
        itemId?.let { json.addProperty("item", it) }
        icon?.let { json.addProperty("icon", it) }
        value?.let { json.addProperty("value", it) }
        json.addProperty("time", timeMs)
        json.addProperty("date", Instant.ofEpochMilli(timeMs).toString())
        if (island.isNotEmpty()) json.addProperty("island", island)
        if (line.isNotEmpty()) json.addProperty("line", line)
        json.addProperty("hud", hud)
        if (width > 0 && height > 0) {
            json.addProperty("width", width)
            json.addProperty("height", height)
        }
        return PRETTY.toJson(json)
    }

    companion object {
        /** Bumped when a field changes its meaning; newer files are still read for what is known. */
        const val VERSION = 1

        private val PRETTY = com.google.gson.GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
        private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss", Locale.ROOT)

        /**
         * The entry a picture's JSON describes. Anything missing or of the wrong type falls back:
         * an unknown kind to none, a missing time to [fallbackTimeMs] (the file's own date), a
         * missing title to the file name. A file that is no JSON at all gives the bare picture.
         */
        fun fromJson(base: String, text: String?, fallbackTimeMs: Long): GalleryEntry {
            val bare = GalleryEntry(base, null, base, timeMs = fallbackTimeMs)
            if (text.isNullOrBlank()) return bare
            val json = try {
                JsonParser.parseString(text).takeIf { it.isJsonObject }?.asJsonObject
            } catch (e: RuntimeException) {
                null
            } ?: return bare
            return GalleryEntry(
                base = base,
                kind = MomentKind.byId(string(json, "kind")),
                title = string(json, "title")?.takeIf { it.isNotBlank() } ?: base,
                detail = string(json, "detail") ?: "",
                itemId = string(json, "item")?.takeIf { it.isNotBlank() },
                icon = string(json, "icon")?.takeIf { it.isNotBlank() },
                value = number(json, "value")?.takeIf { it.isFinite() && it >= 0.0 },
                timeMs = number(json, "time")?.toLong()?.takeIf { it > 0L } ?: fallbackTimeMs,
                island = string(json, "island") ?: "",
                line = string(json, "line") ?: "",
                hud = bool(json, "hud") ?: true,
                width = number(json, "width")?.toInt()?.coerceAtLeast(0) ?: 0,
                height = number(json, "height")?.toInt()?.coerceAtLeast(0) ?: 0,
            )
        }

        private fun string(json: JsonObject, key: String): String? = try {
            json.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        } catch (e: RuntimeException) {
            null
        }

        private fun number(json: JsonObject, key: String): Double? = try {
            json.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
        } catch (e: RuntimeException) {
            null
        }

        private fun bool(json: JsonObject, key: String): Boolean? = try {
            json.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean
        } catch (e: RuntimeException) {
            null
        }

        /**
         * The file name, without extension, for a moment at [timeMs] called [title]: the time, so
         * the folder sorts by date, and the title as a short slug. [taken] tells which names are
         * in use; a second picture in the same second gets "_2".
         */
        fun baseName(timeMs: Long, title: String, zone: ZoneId, taken: (String) -> Boolean): String {
            val stamp = LocalDateTime.ofInstant(Instant.ofEpochMilli(timeMs), zone).format(STAMP)
            val slug = slug(title)
            val first = if (slug.isEmpty()) stamp else "${stamp}_$slug"
            if (!taken(first)) return first
            var n = 2
            while (taken("${first}_$n")) n++
            return "${first}_$n"
        }

        /** "Judgement Core" as "judgement-core": letters and digits only, at most 40 characters. */
        fun slug(title: String): String =
            title.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).trimEnd('-')
    }
}
