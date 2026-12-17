package net.alpaka.addons.features.photomode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where photos go and how they are named. */
class PhotoFilesTest {

    @Test
    void besideTheGamesScreenshots() {
        File game = new File("game");
        assertEquals(new File(new File(game, "screenshots"), "alpaka"), PhotoFiles.folder(game));
    }

    @Test
    void photosInTheSameSecondGetANumber(@TempDir File folder) throws IOException {
        String stamp = "2026-12-15_14.03.22";
        File first = PhotoFiles.next(folder, stamp);
        assertEquals(stamp + ".png", first.getName());
        assertTrue(first.createNewFile());
        File second = PhotoFiles.next(folder, stamp);
        assertEquals(stamp + "_2.png", second.getName());
        assertTrue(second.createNewFile());
        assertEquals(stamp + "_3.png", PhotoFiles.next(folder, stamp).getName());
        assertEquals("2026-12-15_14.03.23.png", PhotoFiles.next(folder, "2026-12-15_14.03.23").getName());
    }
}
