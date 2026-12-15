package net.alpaka.addons.features.hudlayouts

import com.google.gson.JsonElement
import com.google.gson.JsonPrimitive
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.inventoryhud.InventoryHudRenderer

/**
 * One setting that belongs to a HUD's place on screen: a position, a size, or the inventory's
 * Attach to Hotbar. A layout stores it by [key], which is the setting's name in `alpaka.json`.
 *
 * [accept] is the gate for everything read from a file: a value of the wrong kind is refused, and a
 * size outside what the HUD allows is brought inside it, so a hand-edited layout can never hand a
 * HUD a value it would not take from its own editor.
 */
class LayoutField private constructor(
    val key: String,
    private val read: (AlpakaConfig) -> JsonPrimitive,
    private val write: (AlpakaConfig, JsonPrimitive) -> Unit,
    private val check: (JsonPrimitive) -> JsonPrimitive?,
) {
    fun get(config: AlpakaConfig): JsonPrimitive = read(config)

    /** Writes [value], which has been through [accept]. */
    fun set(config: AlpakaConfig, value: JsonPrimitive) = write(config, value)

    /** [value] as this setting stores it, or null when it cannot be one. */
    fun accept(value: JsonElement?): JsonPrimitive? {
        if (value == null || !value.isJsonPrimitive) return null
        return check(value.asJsonPrimitive)
    }

    companion object {
        /** A whole number, optionally kept within [min] and [max]. */
        fun int(key: String, get: (AlpakaConfig) -> Int, set: (AlpakaConfig, Int) -> Unit,
                min: Int = Int.MIN_VALUE, max: Int = Int.MAX_VALUE) = LayoutField(key,
            { JsonPrimitive(get(it)) },
            { config, value -> set(config, value.asInt) },
            { value ->
                if (!value.isNumber) null else {
                    val d = value.asDouble
                    // A position is a whole pixel: 12.5 is no position, and neither is one past an Int.
                    if (d.isNaN() || d != Math.rint(d) || d < Int.MIN_VALUE || d > Int.MAX_VALUE) null
                    else JsonPrimitive(d.toInt().coerceIn(min, max))
                }
            })

        /** A size factor, kept within [min] and [max]. */
        fun float(key: String, get: (AlpakaConfig) -> Float, set: (AlpakaConfig, Float) -> Unit,
                  min: Float, max: Float) = LayoutField(key,
            { JsonPrimitive(get(it)) },
            { config, value -> set(config, value.asFloat) },
            { value ->
                if (!value.isNumber) null else {
                    val f = value.asFloat
                    if (!f.isFinite()) null else JsonPrimitive(f.coerceIn(min, max))
                }
            })

        fun bool(key: String, get: (AlpakaConfig) -> Boolean, set: (AlpakaConfig, Boolean) -> Unit) = LayoutField(key,
            { JsonPrimitive(get(it)) },
            { config, value -> set(config, value.asBoolean) },
            { value -> if (value.isBoolean) JsonPrimitive(value.asBoolean) else null })
    }
}

/**
 * Which settings make up each HUD's place on screen, by the HUD's [net.alpaka.addons.client.hud.HudElement.id].
 *
 * This is the one list a layout reads and writes, so no HUD needs to know about layouts: they keep
 * reading their own settings, and switching layouts just puts other values into them. A HUD that is
 * not listed here is the same in every layout (it can still be hidden per layout).
 *
 * The chat's text size is left out on purpose: it is Minecraft's own Chat Text Size, kept in
 * options.txt, which a layout switch must not rewrite.
 */
object HudLayoutFields {

    /** The sizes each HUD's own editor handle allows; see the HUD elements. */
    private const val TEXT_HUD_MIN = 0.5f
    private const val TEXT_HUD_MAX = 3.0f
    /** The player model's size is in pixels per block. */
    private const val PLAYER_MODEL_MIN = 10
    private const val PLAYER_MODEL_MAX = 200

    @JvmField
    val BY_ELEMENT: Map<String, List<LayoutField>> = linkedMapOf(
        "chat" to listOf(
            LayoutField.int("chatOffsetX", { it.chatOffsetX }, { c, v -> c.chatOffsetX = v }),
            LayoutField.int("chatOffsetY", { it.chatOffsetY }, { c, v -> c.chatOffsetY = v }),
        ),
        "performance" to listOf(
            LayoutField.int("performanceHudX", { it.performanceHudX }, { c, v -> c.performanceHudX = v }),
            LayoutField.int("performanceHudY", { it.performanceHudY }, { c, v -> c.performanceHudY = v }),
            LayoutField.float("performanceHudScale", { it.performanceHudScale }, { c, v -> c.performanceHudScale = v },
                TEXT_HUD_MIN, TEXT_HUD_MAX),
        ),
        "slayer_session" to listOf(
            LayoutField.int("slayerHudX", { it.slayerHudX }, { c, v -> c.slayerHudX = v }),
            LayoutField.int("slayerHudY", { it.slayerHudY }, { c, v -> c.slayerHudY = v }),
            LayoutField.float("slayerHudScale", { it.slayerHudScale }, { c, v -> c.slayerHudScale = v },
                TEXT_HUD_MIN, TEXT_HUD_MAX),
        ),
        "slayer_timer" to listOf(
            // Integer.MIN_VALUE here means "centered on the screen" (HudDefaults.CENTERED_X).
            LayoutField.int("slayerTimerHudX", { it.slayerTimerHudX }, { c, v -> c.slayerTimerHudX = v }),
            LayoutField.int("slayerTimerHudY", { it.slayerTimerHudY }, { c, v -> c.slayerTimerHudY = v }),
            LayoutField.float("slayerTimerHudScale", { it.slayerTimerHudScale }, { c, v -> c.slayerTimerHudScale = v },
                TEXT_HUD_MIN, TEXT_HUD_MAX),
        ),
        "player_model" to listOf(
            LayoutField.int("playerModelX", { it.playerModelX }, { c, v -> c.playerModelX = v }),
            LayoutField.int("playerModelY", { it.playerModelY }, { c, v -> c.playerModelY = v }),
            LayoutField.int("playerModelScale", { it.playerModelScale }, { c, v -> c.playerModelScale = v },
                PLAYER_MODEL_MIN, PLAYER_MODEL_MAX),
        ),
        "inventory_hud" to listOf(
            LayoutField.int("inventoryHudX", { it.inventoryHudX }, { c, v -> c.inventoryHudX = v }),
            LayoutField.int("inventoryHudY", { it.inventoryHudY }, { c, v -> c.inventoryHudY = v }),
            LayoutField.float("inventoryHudScale", { it.inventoryHudScale }, { c, v -> c.inventoryHudScale = v },
                InventoryHudRenderer.MIN_SCALE, InventoryHudRenderer.MAX_SCALE),
            LayoutField.bool("inventoryHudAttachToHotbar", { it.inventoryHudAttachToHotbar },
                { c, v -> c.inventoryHudAttachToHotbar = v }),
        ),
        "dungeon_map" to listOf(
            LayoutField.int("dungeonMapX", { it.dungeonMapX }, { c, v -> c.dungeonMapX = v }),
            LayoutField.int("dungeonMapY", { it.dungeonMapY }, { c, v -> c.dungeonMapY = v }),
            LayoutField.float("dungeonMapScale", { it.dungeonMapScale }, { c, v -> c.dungeonMapScale = v },
                TEXT_HUD_MIN, TEXT_HUD_MAX),
        ),
    )

    @JvmField
    val ALL: List<LayoutField> = BY_ELEMENT.values.flatten()

    private val BY_KEY: Map<String, LayoutField> = ALL.associateBy { it.key }

    @JvmStatic
    fun field(key: String): LayoutField? = BY_KEY[key]

    /**
     * Whether a layout may hide the HUD [elementId]. Every HUD but the chat: a layout without chat
     * would swallow every message, and Minecraft's own Chat setting is there to hide it.
     */
    @JvmStatic
    fun canHide(elementId: String): Boolean = elementId != "chat"

    /** Whether [elementId]'s place is kept per layout; the others are the same in every layout. */
    @JvmStatic
    fun isPerLayout(elementId: String): Boolean = elementId in BY_ELEMENT

    /** Every listed setting's current value in [config]. */
    @JvmStatic
    fun capture(config: AlpakaConfig): MutableMap<String, JsonPrimitive> {
        val values = LinkedHashMap<String, JsonPrimitive>(ALL.size * 2)
        for (field in ALL) values[field.key] = field.get(config)
        return values
    }

    /**
     * Puts a layout into [config]: each setting from [values], or from [fallback] (the Default
     * layout) where [values] has none or an unusable one. A setting neither has stays as it is.
     */
    @JvmStatic
    fun apply(config: AlpakaConfig, values: Map<String, JsonPrimitive>, fallback: Map<String, JsonPrimitive>) {
        for (field in ALL) {
            val value = field.accept(values[field.key]) ?: field.accept(fallback[field.key]) ?: continue
            field.set(config, value)
        }
    }
}
