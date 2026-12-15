package net.alpaka.addons.features.hudlayouts

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HudLayoutRulesTest {

    private val default = HudLayoutProfile(HudLayoutProfile.DEFAULT_NAME, isDefault = true)

    private fun layout(name: String, vararg rules: LayoutRule) = HudLayoutProfile(name).apply { this.rules.addAll(rules) }
    private fun island(name: String) = LayoutRule(LayoutRule.Kind.ISLAND, name)
    private fun zone(name: String) = LayoutRule(LayoutRule.Kind.ZONE, name)
    private fun at(island: String?, zone: String? = null) = LayoutPlace(true, island, zone)

    @Test
    fun `the first matching layout in the player's order wins`() {
        val dungeons = layout("Dungeons", island("Catacombs"), island("Dungeon Hub"))
        val combat = layout("Combat", island("Catacombs"), island("Crimson Isle"))
        val layouts = listOf(dungeons, combat)
        assertSame(dungeons, HudLayoutRules.pick(layouts, at("Catacombs", "The Catacombs (F7)"), default))
        assertSame(combat, HudLayoutRules.pick(layouts, at("Crimson Isle", "Dragontail"), default))
        // Reordered, the other one takes the island both name.
        assertSame(combat, HudLayoutRules.pick(listOf(combat, dungeons), at("Catacombs"), default))
    }

    @Test
    fun `Default is what is left`() {
        val garden = layout("Garden", island("Garden"))
        assertSame(default, HudLayoutRules.pick(listOf(garden), at("Hub", "Village"), default))
        assertSame(default, HudLayoutRules.pick(listOf(garden), LayoutPlace.OFF_SKYBLOCK, default))
        assertSame(default, HudLayoutRules.pick(emptyList(), at("Garden"), default))
    }

    @Test
    fun `an island rule matches the tab list's name in any case`() {
        val rift = layout("Rift", island("The Rift"))
        assertTrue(rift.matches(at("The Rift", "Wizard Tower")))
        assertTrue(rift.matches(at("the rift")))
        assertFalse(rift.matches(at("Hub")))
        assertFalse(rift.matches(at(null, "Wizard Tower")))
    }

    @Test
    fun `a zone rule matches every zone that contains it`() {
        val plots = layout("Plots", zone("plot"))
        assertTrue(plots.matches(at("Garden", "Plot - 4")))
        assertTrue(plots.matches(at("Garden", "Plot - 21")))
        assertFalse(plots.matches(at("Garden", "The Garden")))
        val kuudra = layout("Kuudra", zone("Kuudra's Hollow"))
        assertTrue(kuudra.matches(at("Kuudra", "Kuudra's Hollow (T5)")))
        // Zones also work while the tab list's Area widget is off.
        assertTrue(kuudra.matches(at(null, "Kuudra's Hollow (T1)")))
    }

    @Test
    fun `an empty rule matches nothing`() {
        assertFalse(layout("Blank", zone(""), island("   ")).matches(at("Hub", "Village")))
    }

    @Test
    fun `the Default layout never matches by rules`() {
        default.rules.add(island("Hub"))
        assertFalse(default.matches(at("Hub")))
        default.rules.clear()
    }

    @Test
    fun `a warp keeps the layout until the island is known or the wait is over`() {
        assertTrue(HudLayoutRules.holds(at(null), 500, 3000))
        assertFalse(HudLayoutRules.holds(at("Hub"), 500, 3000))
        // Still unknown after the wait: the Area widget is off, and zones decide.
        assertFalse(HudLayoutRules.holds(at(null, "Village"), 3500, 3000))
    }

    @Test
    fun `rule values are trimmed`() {
        val rule = zone("  Plot  ")
        assertEquals("Plot", rule.value)
        rule.value = " Village "
        assertEquals("Village", rule.value)
    }

    @Test
    fun `the list shows where a layout is used`() {
        assertEquals("Everywhere Else", default.rulesSummary())
        assertEquals("No Rules", layout("New Layout").rulesSummary())
        assertEquals("Crimson Isle, Zone Dragontail", layout("Crimson", island("Crimson Isle"), zone("Dragontail"), zone("")).rulesSummary())
    }

    // Sidebar lines as Hypixel sends them, colors already stripped (SkyblockUtils.getSidebarLines).

    @Test
    fun `the zone is the sidebar's location line`() {
        val hub = listOf("12/16/26 m42CK", " ", "Late Winter 3rd", " ☀ 5:40pm", " ⏣ Village", " ", "Purse: 1,234,567", "Bits: 1,230", " ", "www.hypixel.net")
        assertEquals("Village", LayoutPlace.zoneFrom(hub))
        assertEquals("Wizard Tower", LayoutPlace.zoneFrom(listOf("Spring 3rd", " ф Wizard Tower", "Motes: 1,503")))
        assertEquals("Kuudra's Hollow (T5)", LayoutPlace.zoneFrom(listOf(" ⏣ Kuudra's Hollow (T5)")))
        assertEquals("The Catacombs (F7)", LayoutPlace.zoneFrom(listOf(" ⏣ The Catacombs (F7)")))
        assertEquals("Village", LayoutPlace.zoneFrom(listOf("  Village")))
    }

    @Test
    fun `Hypixel's row separators are not part of the zone`() {
        assertEquals("Forge Basin", LayoutPlace.zoneFrom(listOf(" ⏣ Forge⚽ Basin")))
        assertEquals("Dragontail", LayoutPlace.zoneFrom(listOf(" ⏣ Dragontail🎂")))
        assertEquals("Plot - 4", LayoutPlace.zoneFrom(listOf(" ⏣ Plot  -  4 ")))
    }

    @Test
    fun `no location line means no zone`() {
        assertNull(LayoutPlace.zoneFrom(listOf("Purse: 12", "www.hypixel.net")))
        assertNull(LayoutPlace.zoneFrom(listOf(" ⏣ ")))
        assertNull(LayoutPlace.zoneFrom(emptyList()))
    }
}
