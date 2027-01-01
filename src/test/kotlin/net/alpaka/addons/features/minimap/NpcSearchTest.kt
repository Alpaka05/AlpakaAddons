package net.alpaka.addons.features.minimap

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class NpcSearchTest {
    private val islands = linkedMapOf(
        "Dwarven Mines" to listOf(npc("Fetchur", 0), npc("Forger", 30), npc("Forger", 5), npc("Bubu", 0)),
        "Hub" to listOf(npc("Shen's Agent", 9), npc("Farm Merchant", 1), npc("Auction Agent", 40), npc("Auction Agent", 2), npc("Maddox the Slayer", 3)),
        "The Rift" to listOf(npc("Agent Smith", 0)),
    )

    private fun npc(name: String, x: Int) = Npc(name, x, 70, 0, 0)

    private fun find(query: String, here: String = "Hub") =
        NpcSearch.find(query, here, islands) { it.x.toDouble() }.map { "${it.npc.name} ${it.npc.x} ${it.island}" }

    @Test
    fun `nothing written lists the island by name`() {
        assertEquals(listOf("Auction Agent 2 Hub", "Auction Agent 40 Hub", "Farm Merchant 1 Hub", "Maddox the Slayer 3 Hub", "Shen's Agent 9 Hub"), find(""))
        assertEquals(find(""), find("  "))
        assertEquals(emptyList<String>(), find("", "Garden"))
    }

    @Test
    fun `this island comes first, the nearest of one name before the others`() {
        assertEquals(listOf("Auction Agent 2 Hub", "Auction Agent 40 Hub", "Shen's Agent 9 Hub", "Agent Smith 0 The Rift"), find("agent"))
        assertEquals(listOf("Forger 5 Dwarven Mines", "Forger 30 Dwarven Mines"), find("FORG", "Dwarven Mines"))
        assertEquals(listOf("Fetchur 0 Dwarven Mines"), find("fetch"))
    }

    @Test
    fun `any part of a name finds it, in any order and without its signs`() {
        assertEquals(listOf("Shen's Agent 9 Hub"), find("shens agent"))
        assertEquals(listOf("Maddox the Slayer 3 Hub"), find("slayer madd"))
        assertEquals(listOf("Farm Merchant 1 Hub"), find("chant"))
        assertEquals(emptyList<String>(), find("maddox agent"))
        assertEquals(emptyList<String>(), find("xyz"))
    }

    @Test
    fun `a name that begins with it comes before one with it further on`() {
        val hub = mapOf("Hub" to listOf(npc("Lumber Merchant", 0), npc("Mercy", 0), npc("Summer", 0)))
        assertEquals(listOf("Mercy", "Lumber Merchant", "Summer"), NpcSearch.find("mer", "Hub", hub) { 0.0 }.map { it.npc.name })
    }
}
