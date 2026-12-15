package net.alpaka.addons.features.hudlayouts

import com.google.gson.Gson
import com.google.gson.JsonPrimitive
import net.alpaka.addons.config.AlpakaConfig

/**
 * Keeps the Default layout in alpaka.json while another layout is shown.
 *
 * A layout is shown by writing its positions into the settings the HUDs read, so while "Dungeons"
 * is shown those settings hold the Dungeons layout. The file must not: it is where the Default
 * layout lives, and a crash or a damaged layouts file would otherwise leave the player with another
 * layout's positions as their Default. So while one is shown, [json] writes the Default layout's
 * values over those settings in what is saved. With the Default layout shown, which is always the
 * case for a player without layouts, the file is written exactly as before.
 *
 * Saves can come from another thread, so the held values are one immutable snapshot, swapped whole,
 * and tied to the settings object they were taken from: after Reset All Settings or a reload, a
 * snapshot of the old object no longer applies to the new one.
 */
object HudLayoutSave {

    private class Held(val config: AlpakaConfig, val values: Map<String, JsonPrimitive>)

    @Volatile
    private var held: Held? = null

    /** From now on, saves of [config] keep [values] (the Default layout) for the layout settings. */
    @JvmStatic
    fun holdDefault(config: AlpakaConfig, values: Map<String, JsonPrimitive>) {
        held = Held(config, LinkedHashMap(values))
    }

    /** The Default layout is shown again: saves write the settings as they are. */
    @JvmStatic
    fun release() {
        held = null
    }

    /** Whether saves of [config] currently keep a held Default layout. */
    @JvmStatic
    fun holds(config: AlpakaConfig): Boolean = held?.config === config

    /** [config] as alpaka.json should hold it. */
    @JvmStatic
    fun json(gson: Gson, config: AlpakaConfig): String {
        val snapshot = held
        if (snapshot == null || snapshot.config !== config) return gson.toJson(config)
        val tree = gson.toJsonTree(config).asJsonObject
        // put() on an existing name keeps its place, so the file's order does not change.
        for ((key, value) in snapshot.values) {
            if (HudLayoutFields.field(key) != null) tree.add(key, value)
        }
        return gson.toJson(tree)
    }
}
