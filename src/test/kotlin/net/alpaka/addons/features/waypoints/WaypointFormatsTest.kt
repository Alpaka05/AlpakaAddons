package net.alpaka.addons.features.waypoints

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPOutputStream

class WaypointFormatsTest {
    private val coleweight = """[{"x":512,"y":80,"z":-300,"r":0,"g":1,"b":0,"options":{"name":"2"}},
        {"x":500,"y":81,"z":-310,"r":0,"g":1,"b":0,"options":{"name":"1"}},
        {"x":520,"y":79,"z":-290,"r":0,"g":1,"b":0,"options":{"name":"3"}}]"""

    private val skytilsJson = """{"categories":[{"name":"Fairy Souls","waypoints":[
        {"name":"Soul A","x":10,"y":70,"z":-20,"enabled":true,"color":-65536,"addedAt":1},
        {"name":"Soul B","x":11,"y":71,"z":-21,"enabled":true,"color":-65536,"addedAt":2}],
        "island":"crystal_hollows"}]}"""

    @Test
    fun `a Coleweight list is a route in the order of its numbers`() {
        val read = WaypointFormats.parse(coleweight)
        assertEquals(1, read.size)
        assertTrue(read[0].route)
        assertEquals(listOf(500, 512, 520), read[0].waypoints.map { it.x })
        assertEquals(0xFF00FF00.toInt(), read[0].color)
    }

    @Test
    fun `a route's stops lose their numbers as names when they become a group`() {
        val group = WaypointFormats.toGroups(WaypointFormats.parse(coleweight), "Crystal Hollows").single()
        assertTrue(group.route)
        assertEquals("Crystal Hollows", group.island)
        assertEquals("Route", group.name)
        assertTrue(group.waypoints.all { it.name.isEmpty() })
    }

    @Test
    fun `what is exported is read back the same`() {
        val group = WaypointGroup("Ruby", "Crystal Hollows", true, 0xFFFF0000.toInt())
        group.waypoints += listOf(Waypoint(1, 2, 3), Waypoint(-4, 5, -6), Waypoint(7, 8, 9))
        val back = WaypointFormats.toGroups(WaypointFormats.parse(WaypointFormats.export(group)), "Hub").single()
        assertTrue(back.route)
        assertEquals(0xFFFF0000.toInt(), back.color)
        assertEquals(group.waypoints.map { Triple(it.x, it.y, it.z) }, back.waypoints.map { Triple(it.x, it.y, it.z) })
    }

    @Test
    fun `named waypoints keep their names through an export`() {
        val group = WaypointGroup("Places", "Hub")
        group.waypoints += listOf(Waypoint(1, 2, 3, "Bank"), Waypoint(4, 5, 6, "Auction House"))
        val back = WaypointFormats.toGroups(WaypointFormats.parse(WaypointFormats.export(group)), "Hub").single()
        assertFalse(back.route)
        assertEquals(listOf("Bank", "Auction House"), back.waypoints.map { it.name })
    }

    @Test
    fun `Skytils with its header is unpacked, and names its island`() {
        val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(skytilsJson.toByteArray()) } }.toByteArray()
        val read = WaypointFormats.parse("<Skytils-Waypoint-Data>(V1):" + Base64.getEncoder().encodeToString(packed))
        assertEquals(1, read.size)
        assertEquals("Fairy Souls", read[0].name)
        assertEquals("Crystal Hollows", read[0].island)
        assertFalse(read[0].route)
        assertEquals(listOf("Soul A", "Soul B"), read[0].waypoints.map { it.name })
        assertEquals(0xFFFF0000.toInt(), read[0].color)
        // The island of the export wins over the one the player is on.
        assertEquals("Crystal Hollows", WaypointFormats.toGroups(read, "Hub").single().island)
    }

    @Test
    fun `Skytils before its header is plain Base64`() {
        val read = WaypointFormats.parse(Base64.getEncoder().encodeToString(skytilsJson.toByteArray()))
        assertEquals(listOf("Soul A", "Soul B"), read.single().waypoints.map { it.name })
    }

    @Test
    fun `SoopyV2's object of numbered stops is a route`() {
        val read = WaypointFormats.parse("""{"2":{"x":4,"y":5,"z":6,"options":{"name":"2"}},"1":{"x":1,"y":2,"z":3,"options":{"name":"1"}}}""")
        assertTrue(read.single().route)
        assertEquals(listOf(1, 4), read.single().waypoints.map { it.x })
    }

    @Test
    fun `plain lines of coordinates are waypoints, with a name if one follows`() {
        val read = WaypointFormats.parse("512 80 -300 Jungle Temple\nx: 100, y: 64, z: 200\n-3.7, 70.2, 4.9 Dock")
        val points = read.single().waypoints
        assertFalse(read.single().route)
        assertEquals(listOf("Jungle Temple", "", "Dock"), points.map { it.name })
        assertEquals(listOf(512, 100, -4), points.map { it.x })
        assertEquals(listOf(-300, 200, 4), points.map { it.z })
    }

    @Test
    fun `anything else is nothing, never an error`() {
        for (junk in listOf(null, "", "   ", "hello there", "[1,2,3]", "{\"a\":1}", "[{\"x\":1}]", "<Skytils-Waypoint-Data>(V1):!!!",
            "aGVsbG8gd29ybGQgaGVsbG8=", "1 2", "[", "12 80 -300 ok\nnot a line")) {
            assertTrue(WaypointFormats.parse(junk).isEmpty(), "parsed: $junk")
        }
    }

    @Test
    fun `names are cut to what can be shown`() {
        assertEquals("Ruby Vein", WaypointFormats.clean("  §aRuby §lVein\n"))
        assertEquals(WaypointFormats.MAX_NAME, WaypointFormats.clean("x".repeat(200)).length)
    }
}
