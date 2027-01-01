package net.alpaka.addons.features.dungeonsecrets

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.GZIPOutputStream

/** What a downloaded pack does to the ones that are there. The routes are made up. */
class SecretPacksTest {
    @TempDir lateinit var folder: File

    private fun routes(y: Int) = """{"#copyright": "Somebody", "Market-5": [{"locations": [[1, $y, 2]], "secret": {"type": "item", "location": [2, $y, 3]}}]}"""

    private fun install(name: String, text: String) = SecretPacks.install(name, SecretPacks.read(text))

    @Test
    fun `a newer download takes the place of the one before`() {
        SecretPacks.useFolder(folder)
        assertNotNull(install("Some Routes", routes(70)).entry)
        assertEquals("You have the newest version", install("Some Routes", routes(70)).problem)
        val newer = install("Some Routes", routes(71)).entry!!
        assertEquals("Somebody", newer.pack.credit)
        assertEquals(listOf("Some Routes"), SecretPacks.all().map { it.name })
        assertEquals(71, SecretPacks.forRoom("Market")!!.routes.single().single().target.y)
    }

    @Test
    fun `a download that is no pack leaves the one before alone`() {
        SecretPacks.useFolder(folder)
        install("Some Routes", routes(70))
        assertNull(install("Some Routes", "404: Not Found").entry)
        assertNull(install("Some Routes", "{}").entry)
        assertEquals(70, SecretPacks.forRoom("Market")!!.routes.single().single().target.y)
    }

    @Test
    fun `counts the rooms with secrets a pack has routes for`() {
        SecretPacks.useFolder(folder)
        val step = """[{"locations": [[1, 70, 2]], "secret": {"type": "item", "location": [2, 70, 3]}}]"""
        // Two ways through one room, a puzzle without secrets, and a room that only has a list.
        val entry = SecretPacks.import("""{"Market-5": $step, "Market-5:1": $step, "Slime-5": $step, "Creeper-Room": $step,
            "Altar-6": [{"secretName": "1 - Chest", "category": "chest", "x": 1, "y": 70, "z": 2}]}""").entry!!
        assertEquals(4, entry.pack.rooms.size)
        assertEquals(2, entry.routeRooms)
        assertEquals(122, SecretPacks.roomsWithSecrets.size)
    }

    @Test
    fun `a pack is taken in where the folder would have it`() {
        SecretPacks.useFolder(folder)
        install("B Routes", routes(70))
        install("a Routes", routes(71))
        assertEquals(listOf("a Routes", "B Routes"), SecretPacks.all().map { it.name })
        SecretPacks.reload()
        assertEquals(listOf("a Routes", "B Routes"), SecretPacks.all().map { it.name })
        assertEquals(71, SecretPacks.forRoom("Market")!!.routes.single().single().target.y)
    }

    @Test
    fun `what is imported while a download is on its way counts`() {
        SecretPacks.useFolder(folder)
        val download = SecretPacks.read(routes(70))
        val mine = SecretPacks.import(routes(70)).entry!!
        assertEquals("You already have it as ${mine.name}", SecretPacks.install("Some Routes", download).problem)
        assertEquals(1, folder.listFiles()!!.size)
    }

    @Test
    fun `a room's data stays the same one until something about it changes`() {
        SecretPacks.useFolder(folder)
        install("Some Routes", routes(70))
        val before = SecretPacks.forRoom("Market")!!
        SecretPacks.reload()
        assertTrue(SecretPacks.forRoom("Market")!!.sameAs(before))
        // A pack for another room.
        SecretPacks.import("""{"Slime-5": [{"secretName": "1 - Chest", "category": "chest", "x": 1, "y": 70, "z": 2}]}""")
        assertTrue(SecretPacks.forRoom("Market")!!.sameAs(before))
        install("Some Routes", routes(71))
        assertFalse(SecretPacks.forRoom("Market")!!.sameAs(before))
    }

    @Test
    fun `a deleted pack is gone, from the list and the folder`() {
        SecretPacks.useFolder(folder)
        SecretPacks.delete(install("Some Routes", routes(70)).entry!!)
        assertNull(SecretPacks.named("Some Routes"))
        assertEquals(0, folder.listFiles()!!.size)
        assertNotNull(install("Some Routes", routes(70)).entry)
    }

    @Test
    fun `a file put there by hand is known again however it is written`() {
        val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(routes(70).toByteArray()) } }
        File(folder, "Packed.json").writeText(Base64.getEncoder().encodeToString(packed.toByteArray()))
        File(folder, "Marked.json").writeText("\uFEFF" + routes(71))
        SecretPacks.useFolder(folder)
        assertEquals("You already have it as Packed", SecretPacks.import(routes(70)).problem)
        assertEquals("You already have it as Marked", SecretPacks.import(routes(71)).problem)
    }

    @Test
    fun `a pack imported by hand is not downloaded a second time`() {
        SecretPacks.useFolder(folder)
        val mine = SecretPacks.import(routes(70)).entry!!
        assertEquals("You already have it as ${mine.name}", install("Some Routes", routes(70)).problem)
        assertEquals(1, SecretPacks.all().size)
    }
}
