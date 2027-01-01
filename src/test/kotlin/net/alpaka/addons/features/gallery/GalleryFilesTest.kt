package net.alpaka.addons.features.gallery

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime

/** The gallery's folder and the arithmetic of fitting its pictures into cards and windows. */
class GalleryFilesTest {

    @Test
    fun coverCropTakesTheMiddle() {
        assertArrayEquals(intArrayOf(0, 0, 1920, 1080), GalleryFiles.coverCrop(1920, 1080, 480, 270))
        // Wider than 16:9: cut at the sides.
        assertArrayEquals(intArrayOf(320, 0, 1920, 1080), GalleryFiles.coverCrop(2560, 1080, 480, 270))
        // Taller: cut at top and bottom.
        assertArrayEquals(intArrayOf(0, 656, 1080, 608), GalleryFiles.coverCrop(1080, 1920, 480, 270))
        // A Mac's 16:10 window.
        assertArrayEquals(intArrayOf(0, 90, 2880, 1620), GalleryFiles.coverCrop(2880, 1800, 480, 270))
    }

    @Test
    fun coverCropStaysInsideTinyPictures() {
        val crop = GalleryFiles.coverCrop(1, 1, 480, 270)
        assertTrue(crop[2] >= 1 && crop[3] >= 1)
        assertTrue(crop[0] + crop[2] <= 1 && crop[1] + crop[3] <= 1)
        assertArrayEquals(intArrayOf(0, 0, 0, 0), GalleryFiles.coverCrop(0, 0, 480, 270))
    }

    @Test
    fun fitInsideCentersTheWholePicture() {
        assertArrayEquals(intArrayOf(0, 37, 400, 225), GalleryFiles.fitInside(1920, 1080, 400, 300))
        assertArrayEquals(intArrayOf(115, 0, 169, 300), GalleryFiles.fitInside(1080, 1920, 400, 300))
        assertArrayEquals(intArrayOf(0, 0, 320, 180), GalleryFiles.fitInside(1920, 1080, 320, 180))
        // A box with no room gets the box, never a negative size.
        assertArrayEquals(intArrayOf(0, 0, 0, 0), GalleryFiles.fitInside(1920, 1080, 0, -4))
    }

    @Test
    fun shrinkToFitOnlyShrinks() {
        assertArrayEquals(intArrayOf(1920, 1080), GalleryFiles.shrinkToFit(1920, 1080, 3840, 2160))
        assertArrayEquals(intArrayOf(1920, 1080), GalleryFiles.shrinkToFit(3840, 2160, 1920, 1080))
        assertArrayEquals(intArrayOf(1728, 1080), GalleryFiles.shrinkToFit(2880, 1800, 1920, 1080))
    }

    @Test
    fun scanReadsPicturesWithTheirJson(@TempDir dir: Path) {
        val drop = GalleryEntry("2026-12-15_21.04.33_judgement-core", MomentKind.DROP, "Judgement Core",
            itemId = "JUDGEMENT_CORE", timeMs = 3_000L, island = "The End")
        Files.writeString(dir.resolve("${drop.base}.png"), "png")
        Files.writeString(dir.resolve("${drop.base}.json"), drop.toJson())

        // Copied in by hand: no JSON, dated by the file.
        val plain = dir.resolve("holiday.png")
        Files.writeString(plain, "png")
        Files.setLastModifiedTime(plain, FileTime.fromMillis(2_000L))

        // A broken JSON still shows the picture.
        val broken = dir.resolve("broken.png")
        Files.writeString(broken, "png")
        Files.setLastModifiedTime(broken, FileTime.fromMillis(1_000L))
        Files.writeString(dir.resolve("broken.json"), "{\"title\": ")

        // Not pictures of the gallery: one still being written, hidden files, other files.
        Files.writeString(dir.resolve(".2026-12-15_21.05.00_x.png.part"), "png")
        Files.writeString(dir.resolve(".hidden.png"), "png")
        Files.writeString(dir.resolve("notes.txt"), "hi")
        Files.writeString(dir.resolve("orphan.json"), drop.toJson())
        Files.createDirectories(dir.resolve(GalleryFiles.THUMBS))
        Files.writeString(dir.resolve(GalleryFiles.THUMBS).resolve("${drop.base}.png"), "png")

        val found = GalleryFiles.scan(dir)
        assertEquals(listOf(drop.base, "holiday", "broken"), found.map { it.base })
        assertEquals(drop, found[0])
        assertNull(found[1].kind)
        assertEquals("holiday", found[1].title)
        assertEquals(2_000L, found[1].timeMs)
        assertEquals("broken", found[2].title)
    }

    @Test
    fun scanOfAMissingFolderIsEmpty(@TempDir dir: Path) {
        assertEquals(emptyList<GalleryEntry>(), GalleryFiles.scan(dir.resolve("not-there")))
    }

    @Test
    fun newestFirstThenByName() {
        val a = GalleryEntry("a", null, "a", timeMs = 5L)
        val b = GalleryEntry("b", null, "b", timeMs = 5L)
        val c = GalleryEntry("c", null, "c", timeMs = 9L)
        assertEquals(listOf(c, b, a), GalleryFiles.sortNewestFirst(listOf(a, b, c)))
    }
}
