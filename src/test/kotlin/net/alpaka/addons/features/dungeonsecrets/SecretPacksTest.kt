package net.alpaka.addons.features.dungeonsecrets

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** What a downloaded pack does to the ones that are there. The routes are made up. */
class SecretPacksTest {
    @TempDir lateinit var folder: File

    private fun routes(y: Int) = """{"#copyright": "Somebody", "Market-5": [{"locations": [[1, $y, 2]], "secret": {"type": "item", "location": [2, $y, 3]}}]}"""

    @Test
    fun `a newer download takes the place of the one before`() {
        SecretPacks.useFolder(folder)
        assertNotNull(SecretPacks.install("Some Routes", routes(70)).entry)
        assertEquals("You have the newest version", SecretPacks.install("Some Routes", routes(70)).problem)
        val newer = SecretPacks.install("Some Routes", routes(71)).entry!!
        assertEquals("Somebody", newer.pack.credit)
        assertEquals(listOf("Some Routes"), SecretPacks.all().map { it.name })
        assertEquals(71, SecretPacks.forRoom("Market")!!.routes.single().single().target.y)
    }

    @Test
    fun `a download that is no pack leaves the one before alone`() {
        SecretPacks.useFolder(folder)
        SecretPacks.install("Some Routes", routes(70))
        assertNull(SecretPacks.install("Some Routes", "404: Not Found").entry)
        assertNull(SecretPacks.install("Some Routes", "{}").entry)
        assertEquals(70, SecretPacks.forRoom("Market")!!.routes.single().single().target.y)
    }

    @Test
    fun `a pack imported by hand is not downloaded a second time`() {
        SecretPacks.useFolder(folder)
        val mine = SecretPacks.import(routes(70)).entry!!
        assertEquals("You already have it as ${mine.name}", SecretPacks.install("Some Routes", routes(70)).problem)
        assertEquals(1, SecretPacks.all().size)
    }
}
