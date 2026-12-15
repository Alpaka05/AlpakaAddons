package net.alpaka.addons.features.hudlayouts

import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class HudLayoutStoreTest {

    @TempDir
    lateinit var dir: File

    private fun dungeons() = HudLayoutProfile("Dungeons").apply {
        rules.add(LayoutRule(LayoutRule.Kind.ISLAND, "Catacombs"))
        rules.add(LayoutRule(LayoutRule.Kind.ZONE, "Kuudra's Hollow"))
        hidden.add("slayer_session")
        values["performanceHudX"] = JsonPrimitive(12)
        values["performanceHudScale"] = JsonPrimitive(1.25f)
        values["inventoryHudAttachToHotbar"] = JsonPrimitive(false)
        values["slayerTimerHudX"] = JsonPrimitive(Int.MIN_VALUE)
    }

    @Test
    fun `layouts come back as they were saved`() {
        val garden = HudLayoutProfile("Garden").apply { rules.add(LayoutRule(LayoutRule.Kind.ISLAND, "Garden")) }
        val data = HudLayoutCodec.decode(HudLayoutCodec.encode(listOf(dungeons(), garden), listOf("dungeon_map")))
        assertEquals(listOf("Dungeons", "Garden"), data.layouts.map { it.name })
        val back = data.layouts[0]
        assertEquals(listOf("ISLAND:Catacombs", "ZONE:Kuudra's Hollow"), back.rules.map { "${it.kind}:${it.value}" })
        assertEquals(setOf("slayer_session"), back.hidden)
        assertEquals(dungeons().values, back.values)
        assertEquals(setOf("dungeon_map"), data.defaultHidden)
    }

    @Test
    fun `the file has the documented shape`() {
        val root = JsonParser.parseString(HudLayoutCodec.encode(listOf(dungeons()), emptyList())).asJsonObject
        assertEquals(HudLayoutCodec.VERSION, root.get("version").asInt)
        val entry = root.getAsJsonArray("layouts")[0].asJsonObject
        assertEquals("Dungeons", entry.get("name").asString)
        assertEquals("Catacombs", entry.getAsJsonArray("rules")[0].asJsonObject.get("island").asString)
        assertEquals("Kuudra's Hollow", entry.getAsJsonArray("rules")[1].asJsonObject.get("zone").asString)
        assertEquals(12, entry.getAsJsonObject("hud").get("performanceHudX").asInt)
        assertTrue(root.getAsJsonArray("defaultHidden").isEmpty)
    }

    @Test
    fun `empty rules are not saved`() {
        val layout = HudLayoutProfile("Blank").apply { rules.add(LayoutRule(LayoutRule.Kind.ZONE, "  ")) }
        assertTrue(HudLayoutCodec.decode(HudLayoutCodec.encode(listOf(layout), emptyList())).layouts[0].rules.isEmpty())
    }

    @Test
    fun `a bad entry costs that entry, not the file`() {
        val json = """
            {"version": 1, "layouts": [
              "not a layout",
              {"name": "Mining", "rules": [{"island": "Dwarven Mines"}, {"zone": ""}, {"color": "red"}, 5],
               "hidden": ["chat", "player_model", 3, ""],
               "hud": {"performanceHudX": 12.5, "performanceHudY": "40", "slayerHudX": 1e12,
                       "playerModelScale": 500, "dungeonMapScale": NaN, "inventoryHudScale": 0.1,
                       "inventoryHudAttachToHotbar": 1, "dungeonMapX": 30, "notAField": 3}},
              {"rules": [{"island": "Galatea"}]}
            ], "defaultHidden": ["chat", "dungeon_map"]}
        """.trimIndent()
        val data = HudLayoutCodec.decode(json)
        assertEquals(listOf("Mining", "Layout"), data.layouts.map { it.name })
        val mining = data.layouts[0]
        assertEquals(listOf("Dwarven Mines"), mining.rules.map { it.value })
        // The chat can never be hidden: a layout without chat would swallow every message.
        assertEquals(setOf("player_model"), mining.hidden)
        assertEquals(setOf("dungeon_map"), data.defaultHidden)
        // Half pixels, text, numbers past an Int, NaN and a number for a switch are refused; sizes
        // outside what the HUD allows are brought inside it.
        assertEquals(mapOf(
            "playerModelScale" to JsonPrimitive(200),
            "inventoryHudScale" to JsonPrimitive(0.5f),
            "dungeonMapX" to JsonPrimitive(30),
        ), mining.values)
        // An island saved under its old name is the island's name now.
        assertEquals("Moonglade Marsh", data.layouts[1].rules[0].value)
    }

    @Test
    fun `names stay apart from each other and from Default`() {
        val json = """{"layouts": [{"name": "Dungeons"}, {"name": "dungeons"}, {"name": "default"},
            {"name": "§cRed §lBold"}, {"name": "A name far longer than any layout list has room for"}, {"name": "  "}]}"""
        val names = HudLayoutCodec.decode(json).layouts.map { it.name }
        assertEquals(listOf("Dungeons", "dungeons 2", "default 2", "Red Bold", "A name far longer than a", "Layout"), names)
    }

    @Test
    fun `a file that is no layouts file is refused whole`() {
        assertThrows(Exception::class.java) { HudLayoutCodec.decode("[]") }
        assertThrows(Exception::class.java) { HudLayoutCodec.decode("{\"layouts\": [") }
        assertTrue(HudLayoutCodec.decode("{}").layouts.isEmpty())
    }

    @Test
    fun `without a layouts file there are no layouts`() {
        HudLayoutStore.useFile(File(dir, "alpaka-hud-layouts/layouts.json"))
        val data = HudLayoutStore.load()
        assertTrue(data.layouts.isEmpty())
        assertTrue(data.defaultHidden.isEmpty())
        assertNull(HudLayoutStore.takeLoadNotice())
    }

    @Test
    fun `saved layouts are there after a restart`() {
        val file = File(dir, "alpaka-hud-layouts/layouts.json")
        HudLayoutStore.useFile(file)
        HudLayoutStore.save(listOf(dungeons()), listOf("player_model"))
        assertTrue(file.isFile)
        val data = HudLayoutStore.load()
        assertEquals(listOf("Dungeons"), data.layouts.map { it.name })
        assertEquals(setOf("player_model"), data.defaultHidden)
        assertNull(HudLayoutStore.takeLoadNotice())
    }

    @Test
    fun `a damaged file falls back to Default and is kept aside`() {
        val file = File(dir, "layouts.json")
        file.writeText("{\"version\": 1, \"layouts\": [{\"name\": \"Dung")
        HudLayoutStore.useFile(file)
        val data = HudLayoutStore.load()
        assertTrue(data.layouts.isEmpty())
        assertFalse(file.exists())
        assertEquals(1, dir.listFiles { f -> f.name.startsWith("layouts.json.corrupt-") }!!.size)
        val notice = HudLayoutStore.takeLoadNotice()
        assertNotNull(notice)
        assertTrue(notice!!.contains("Default layout"))
        // Told once.
        assertNull(HudLayoutStore.takeLoadNotice())
    }

    @Test
    fun `an empty file is no damage`() {
        val file = File(dir, "layouts.json")
        file.writeText("  \n")
        HudLayoutStore.useFile(file)
        assertTrue(HudLayoutStore.load().layouts.isEmpty())
        assertTrue(file.exists())
        assertNull(HudLayoutStore.takeLoadNotice())
    }
}
