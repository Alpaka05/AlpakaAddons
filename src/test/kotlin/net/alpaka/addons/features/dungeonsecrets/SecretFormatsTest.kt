package net.alpaka.addons.features.dungeonsecrets

import net.alpaka.addons.features.dungeonmap.DungeonRooms
import net.alpaka.addons.features.dungeonmap.RoomInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPOutputStream

/** The samples are made up for these tests; the real files belong to their authors. */
class SecretFormatsTest {
    private val names = RoomNames(listOf(RoomInfo("Market", "NORMAL", 5), RoomInfo("Slime", "NORMAL", 5), RoomInfo("Raccoon", "NORMAL", 3)))

    @Test
    fun `reads a Secret Routes Mod route`() {
        val pack = SecretFormats.parse("""
            {"#copyright": "Made by §aSomebody", "Market-5": [
              {"locations": [[1, 70, 2], [3, 70, 4]], "etherwarps": [[5, 71, 6]], "mines": [[7, 72, 8]], "interacts": [[9, 73, 10]],
               "tnts": [[11, 74, 12]], "bonzo_staffs": [[12, 74, 12]], "enderpearls": [[13.5, 75, 14.5], [1, 2, 3]], "enderpearlangles": [[-30.5, 91.25]],
               "secret": {"type": "interact", "location": [15, 76, 16]}},
              {"locations": [[1, 70, 2]], "secret": {"type": "bat", "location": [2, 70, 3]}},
              {"locations": [[1, 70, 2], [4, 70, 9]], "secret": {"type": "dummy", "location": [0, 0, 0]}},
              {"locations": [], "secret": {"type": "exitroute", "location": [30, 70, 15]}}
            ], "Market-5:1": [{"locations": [[20, 70, 20]], "secret": {"type": "item", "location": [21, 70, 21]}}],
            "Nowhere-3": [{"locations": [[1, 2, 3]], "secret": {"type": "item", "location": [1, 2, 3]}}],
            "f7boss": [{"locations": [[1, 2, 3]], "secret": {"type": "item", "location": [1, 2, 3]}}]}
        """.trimIndent(), names)!!
        assertEquals("Secret Routes Mod", pack.format)
        assertTrue(pack.credit.contains("Somebody"))
        assertEquals(listOf("Nowhere-3"), pack.unknown)
        val routes = pack.rooms.getValue("Market").routes
        assertEquals(listOf(4, 1), routes.map { it.size })
        val step = routes[0][0]
        assertEquals(listOf(SecretType.ETHERWARP, SecretType.STONK, SecretType.LEVER, SecretType.SUPERBOOM, SecretType.OTHER), step.helpers.map { it.type })
        assertEquals("Bonzo Staff", step.helpers.last().title)
        // A pearl without its angle is no help.
        // The file has its yaw a quarter turn off.
        assertEquals(listOf(PearlThrow(13.5, 75.0, 14.5, -30.5f, 181.25f)), step.pearls)
        assertEquals(SecretPoint(SecretType.CLICK, 15, 76, 16), step.target)
        assertEquals(SecretType.BAT, routes[0][1].target.type)
        // A step that leads nowhere in particular ends where its way does.
        assertEquals(SecretPoint(SecretType.EXIT, 4, 70, 9), routes[0][2].target)
        assertEquals(SecretType.EXIT, routes[0][3].target.type)
        // Without a list of its own a room shows what its first route visits, without the exits.
        val all = pack.rooms.getValue("Market").everything
        assertEquals(listOf(SecretType.CLICK, SecretType.BAT), all.filter { it.type.secret }.map { it.type })
        assertEquals(setOf(1), all.first { it.type == SecretType.LEVER }.groups)
    }

    @Test
    fun `a byte order mark and space around the JSON do no harm`() {
        val json = """{"Market-5": []}"""
        for (text in listOf("\uFEFF$json", "\uFEFF\n $json\n", " \n$json")) assertEquals(json, SecretFormats.json(text))
        val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write("\uFEFF\n$json".toByteArray()) } }
        assertEquals(json, SecretFormats.json(Base64.getEncoder().encodeToString(packed.toByteArray())))
    }

    @Test
    fun `a mark that is in the file twice is one`() {
        val mark = """{"secretName": "1 - Chest", "category": "chest", "x": 1, "y": 70, "z": 2}"""
        assertEquals(1, SecretFormats.parse("""{"Market-5": [$mark, $mark], "Market": [$mark]}""", names)!!.rooms.getValue("Market").points.size)
    }

    @Test
    fun `every other name leads to a room of the table, however it is spelled`() {
        val all = RoomNames(DungeonRooms.known())
        assertEquals("Dino Site", all.resolve("Dino-Dig-Site-4"))
        assertEquals("Dino Site", all.resolve("Dino Dig Site-4"))
        assertEquals("Small Waterfall", all.resolve("Waterfall-2"))
        assertEquals("Supertall", all.resolve("Super-Tall-6"))
        assertEquals("Ritual", all.resolve("Lava-Skulls-3"))
        assertEquals("Criss-Cross", all.resolve("Crypts-1"))
        assertEquals("Lower Blaze", all.resolve("Blaze-Room-1-High"))
        assertEquals("Higher Blaze", all.resolve("Blaze-Room-1-Low"))
        assertEquals("Rare Overgrown", all.resolve("Lava-Skull-3"))
        assertEquals("Three Floors", all.resolve("Hanging-Vines-1"))
        for (name in listOf("Trap-Hard-4", "Trap Very Hard-3", "Withermancers-4", "Mithril Cave-10", "Blaze-Room-1-high")) assertNotNull(all.resolve(name), name)
    }

    @Test
    fun `reads a Dungeon Rooms Mod list`() {
        val pack = SecretFormats.parse("""
            {"Slime-5": [
              {"secretName": "1 - Chest", "category": "chest", "x": 1, "y": 70, "z": 2},
              {"secretName": "1/2 - Lever", "category": "Lever", "x": 3, "y": 70, "z": 4},
              {"secretName": "3 - Wither Essence", "category": "wither", "x": 5, "y": 70, "z": 6},
              {"secretName": "4 - Push the Button", "category": "", "x": 5, "y": 70, "z": 6},
              {"secretName": "broken", "category": "chest", "x": "a", "y": 70, "z": 6}
            ]}
        """.trimIndent(), names)!!
        assertEquals("Dungeon Rooms Mod", pack.format)
        val points = pack.rooms.getValue("Slime").points
        assertEquals(listOf(SecretType.CHEST, SecretType.LEVER, SecretType.ESSENCE, SecretType.OTHER), points.map { it.type })
        assertEquals(listOf(setOf(1), setOf(1, 2), setOf(3), setOf(4)), points.map { it.groups })
        assertEquals("Push the Button", points[3].title)
        assertEquals("", points[0].title)
    }

    @Test
    fun `a list that has a room the other way round is turned, a route and other lists are not`() {
        val all = RoomNames(DungeonRooms.known())
        fun chest(name: String) = SecretFormats.parse("""{"$name": [{"secretName": "1 - Chest", "category": "chest", "x": 6, "y": 70, "z": 15}]}""", all)!!
            .rooms.values.single().points.single().let { Triple(it.x, it.y, it.z) }
        assertEquals(Triple(120, 70, 15), chest("Sewer-7"))
        assertEquals(Triple(88, 70, 15), chest("slime-5"))
        assertEquals(Triple(24, 70, 15), chest("Redstone Skull-3"))
        assertEquals(Triple(15, 70, 6), chest("Crypts-1"))
        assertEquals(Triple(6, 70, 15), chest("Market-5"))
        assertEquals(Triple(6, 70, 15), chest("Pipes"))
        val route = SecretFormats.parse("""{"Sewer-7": [{"locations": [[1, 70, 2]], "secret": {"type": "bat", "location": [6, 70, 15]}}]}""", all)!!
        assertEquals(6, route.rooms.getValue("Pipes").routes.single().single().target.x)
    }

    @Test
    fun `reads Skyblocker's file of one room and its custom waypoints`() {
        val room = SecretFormats.parse("""{"info": {"name": "Slime-5"}, "secrets": [{"secretName": "2 - Bat", "category": "bat", "x": 1, "y": 70, "z": 2}]}""", names)!!
        assertEquals(SecretType.BAT, room.rooms.getValue("Slime").points.single().type)
        val custom = SecretFormats.parse("""{"slime-5": [{"secretIndex": 3, "category": "item", "name": "Under the Bed", "pos": [1, 70, 2]}]}""", names)!!
        assertEquals(setOf(3), custom.rooms.getValue("Slime").points.single().groups)
    }

    @Test
    fun `reads Odin's waypoints, packed or not`() {
        val json = """{"Slime": [{"blockPos": {"x": 1, "y": 70, "z": 2}, "title": "", "type": "SECRET"},
            {"blockPos": {"x": 3, "y": 70, "z": 4}, "title": "Pearl from here", "type": "NORMAL"}]}"""
        val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(json.toByteArray()) } }.toByteArray()
        for (text in listOf(json, Base64.getEncoder().encodeToString(packed), Base64.getMimeEncoder().encodeToString(packed))) {
            val pack = SecretFormats.parse(SecretFormats.json(text), names)!!
            assertEquals("Odin", pack.format)
            val points = pack.rooms.getValue("Slime").points
            assertEquals(listOf(SecretType.SECRET, SecretType.PEARL), points.map { it.type })
            assertEquals("Pearl from here", points[1].title)
        }
    }

    @Test
    fun `anything else is no pack`() {
        for (text in listOf(null, "", "hello", "{", "[]", "{}", "{\"a\": 1}", "{\"Slime\": []}", "{\"Slime\": [1, null, {}]}", "H4sIAAAA"))
            assertNull(SecretFormats.parse(SecretFormats.json(text), names), "$text")
    }

    @Test
    fun `rooms are found by the names other mods give them`() {
        assertEquals("Market", names.resolve("Market-5"))
        assertEquals("Market", names.resolve("market-5:1"))
        // The number is the room's secrets; another one means another room.
        assertNull(names.resolve("Market-4"))
        assertNull(names.resolve("Nowhere-3"))
    }

    @Test
    fun `every room of the table resolves to itself`() {
        val rooms = DungeonRooms.loadTable().values.distinct()
        val all = RoomNames(rooms)
        assertTrue(rooms.size > 100)
        for (room in rooms) assertNotNull(all.resolve(room.name), room.name)
    }
}
