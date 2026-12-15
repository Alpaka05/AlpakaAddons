package net.alpaka.addons.features.hudlayouts

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import net.alpaka.addons.client.hud.HudGlide
import net.alpaka.addons.client.hud.HudRegistry
import net.alpaka.addons.client.hud.clampShift
import net.alpaka.addons.client.hud.shownShift
import net.alpaka.addons.config.AlpakaConfig
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The layout settings table, how a layout is put into the settings, and what alpaka.json keeps meanwhile. */
class HudLayoutFieldsTest {

    /** The settings file's own Gson setup (AlpakaConfig.GSON). */
    private val gson: Gson = GsonBuilder().setPrettyPrinting().serializeSpecialFloatingPointValues().create()

    @AfterEach
    fun release() = HudLayoutSave.release()

    @Test
    fun `every layout setting is the alpaka json setting of its name`() {
        for (field in HudLayoutFields.ALL) {
            val javaField = AlpakaConfig::class.java.getField(field.key)
            val config = AlpakaConfig()
            val value = field.get(config)
            assertEquals(javaField.get(config).toString(), value.asString, field.key)
            // Written through the table, exactly that setting changes and nothing else.
            val before = gson.toJsonTree(config).asJsonObject
            val changed = when (javaField.type) {
                Int::class.javaPrimitiveType -> JsonPrimitive(if (field.key.endsWith("Scale")) 41 else 1234)
                Float::class.javaPrimitiveType -> JsonPrimitive(1.75f)
                Boolean::class.javaPrimitiveType -> JsonPrimitive(!value.asBoolean)
                else -> throw AssertionError("${field.key} is a ${javaField.type}")
            }
            field.set(config, field.accept(changed)!!)
            val after = gson.toJsonTree(config).asJsonObject
            val differ = after.keySet().filter { after.get(it) != before.get(it) }
            assertEquals(listOf(field.key), differ, field.key)
        }
    }

    @Test
    fun `the table names real HUDs, and the chat can never be hidden`() {
        val ids = HudRegistry.ELEMENTS.map { it.id }
        assertTrue(ids.containsAll(HudLayoutFields.BY_ELEMENT.keys), "$ids")
        assertFalse(HudLayoutFields.canHide("chat"))
        assertTrue(HudLayoutFields.canHide("dungeon_map"))
        assertEquals(HudLayoutFields.ALL.size, HudLayoutFields.ALL.map { it.key }.toSet().size)
    }

    @Test
    fun `values from a file are checked like the HUD editor checks them`() {
        val x = HudLayoutFields.field("performanceHudX")!!
        assertEquals(JsonPrimitive(-20), x.accept(JsonPrimitive(-20)))
        assertNull(x.accept(JsonPrimitive(12.5)))
        assertNull(x.accept(JsonPrimitive("12")))
        assertNull(x.accept(null))
        // "Centered" for the slayer timer is Integer.MIN_VALUE, a valid position.
        assertEquals(JsonPrimitive(Int.MIN_VALUE), HudLayoutFields.field("slayerTimerHudX")!!.accept(JsonPrimitive(Int.MIN_VALUE)))
        assertEquals(JsonPrimitive(10), HudLayoutFields.field("playerModelScale")!!.accept(JsonPrimitive(-3)))
        assertEquals(JsonPrimitive(3.0f), HudLayoutFields.field("slayerHudScale")!!.accept(JsonPrimitive(40)))
        assertNull(HudLayoutFields.field("slayerHudScale")!!.accept(JsonPrimitive(Float.POSITIVE_INFINITY)))
        assertNull(HudLayoutFields.field("inventoryHudAttachToHotbar")!!.accept(JsonPrimitive("true")))
        assertNull(HudLayoutFields.field("chatScale"))
    }

    @Test
    fun `a layout without a setting takes Default's`() {
        val config = AlpakaConfig()
        val default = HudLayoutFields.capture(config).apply {
            put("dungeonMapX", JsonPrimitive(300))
            put("dungeonMapScale", JsonPrimitive(1.5f))
        }
        val layout = mapOf("performanceHudX" to JsonPrimitive(77), "dungeonMapScale" to JsonPrimitive("big"))
        HudLayoutFields.apply(config, layout, default)
        assertEquals(77, config.performanceHudX)
        assertEquals(300, config.dungeonMapX)
        assertEquals(1.5f, config.dungeonMapScale)
        assertEquals(default, HudLayoutFields.capture(config).apply { put("performanceHudX", JsonPrimitive(default["performanceHudX"]!!.asInt)) })
    }

    @Test
    fun `without layouts alpaka json is written exactly as before`() {
        val config = AlpakaConfig().apply { performanceHudX = 55; dungeonMapScale = 1.3f }
        assertEquals(gson.toJson(config), HudLayoutSave.json(gson, config))
        assertFalse(HudLayoutSave.holds(config))
    }

    @Test
    fun `while another layout is shown alpaka json keeps the Default one`() {
        val config = AlpakaConfig().apply { performanceHudX = 55; slayerHudY = 90; fullbrightEnabled = true }
        val default = HudLayoutFields.capture(config)
        HudLayoutSave.holdDefault(config, default)
        // The Dungeons layout moves the HUDs; the player also switches a setting on meanwhile.
        config.performanceHudX = 400
        config.slayerHudY = 10
        config.fullbrightEnabled = false
        assertTrue(HudLayoutSave.holds(config))

        val saved = HudLayoutSave.json(gson, config)
        val tree = JsonParser.parseString(saved).asJsonObject
        assertEquals(55, tree.get("performanceHudX").asInt)
        assertEquals(90, tree.get("slayerHudY").asInt)
        assertFalse(tree.get("fullbrightEnabled").asBoolean)
        // Same settings in the same order as a plain save.
        assertEquals(JsonParser.parseString(gson.toJson(config)).asJsonObject.keySet().toList(), tree.keySet().toList())
        // And it loads back into the Default layout.
        val loaded = gson.fromJson(saved, AlpakaConfig::class.java)
        assertEquals(default, HudLayoutFields.capture(loaded))

        HudLayoutSave.release()
        assertEquals(gson.toJson(config), HudLayoutSave.json(gson, config))
    }

    @Test
    fun `a held Default belongs to the settings it was taken from`() {
        val old = AlpakaConfig().apply { performanceHudX = 55 }
        HudLayoutSave.holdDefault(old, HudLayoutFields.capture(old))
        // Reset All Settings makes a new settings object; its saves are its own.
        val fresh = AlpakaConfig().apply { performanceHudX = 8 }
        assertFalse(HudLayoutSave.holds(fresh))
        assertEquals(gson.toJson(fresh), HudLayoutSave.json(gson, fresh))
    }

    @Test
    fun `a glide eases out into place`() {
        assertEquals(100, HudGlide.remaining(100, 0, 320))
        assertEquals(0, HudGlide.remaining(100, 320, 320))
        assertEquals(0, HudGlide.remaining(100, 5000, 320))
        assertEquals(13, HudGlide.remaining(100, 160, 320))
        assertEquals(-13, HudGlide.remaining(-100, 160, 320))
        var last = 100
        for (t in 0L..320L step 10) {
            val left = HudGlide.remaining(100, t, 320)
            assertTrue(left <= last, "at $t")
            last = left
        }
        // Fast first: more than half the way is done a quarter in.
        assertTrue(HudGlide.remaining(100, 80, 320) < 50)
    }

    @Test
    fun `a gliding HUD is kept on screen where it is drawn`() {
        // Without a glide nothing changes.
        assertEquals(clampShift(-5, 40, 300), shownShift(-5, 40, 300, 0))
        assertEquals(clampShift(280, 320, 300), shownShift(280, 320, 300, 0))
        // On its way from the right edge, a HUD that would hang off the screen stays at the edge:
        // its right end (320 before the shift) is drawn at the screen's, 300.
        assertEquals(300, 320 + shownShift(280, 320, 300, 40))
        // In the middle of the screen it is simply drawn where the glide has it.
        assertEquals(-30, shownShift(100, 140, 300, -30))
        assertNotEquals(0, shownShift(100, 140, 300, -30))
    }
}
