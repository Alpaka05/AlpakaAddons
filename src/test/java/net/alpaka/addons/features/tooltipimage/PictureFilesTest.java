package net.alpaka.addons.features.tooltipimage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PictureFilesTest {

    @Test
    void hypixelItemNamesKeepTheirWords() {
        // Hypixel's names as getHoverName().getString() gives them: the symbols are part of the text.
        assertEquals("Heroic_Hyperion", PictureFiles.slug("⚚ Heroic Hyperion ✪✪✪✪✪➎", "Picture"));
        assertEquals("Withered_Dark_Claymore", PictureFiles.slug("Withered Dark Claymore ✪✪✪✪✪", "Picture"));
        assertEquals("Lvl_100_Golden_Dragon", PictureFiles.slug("[Lvl 100] Golden Dragon", "Picture"));
        assertEquals("Enchanted_Book", PictureFiles.slug("Enchanted Book", "Picture"));
        assertEquals("Ender_Artifact", PictureFiles.slug("Ender Artifact", "Picture"));
    }

    @Test
    void formattingCodesDropOutWithTheirCharacter() {
        assertEquals("Heroic_Hyperion", PictureFiles.slug("§6⚚ §dHeroic Hyperion §6✪✪✪✪✪§c➎", "Picture"));
        assertEquals("Necron_s_Chestplate", PictureFiles.slug("§x§f§f§0§0§0§0Necron's Chestplate", "Picture"));
        // A code cut off at the end does not take anything with it.
        assertEquals("Sword", PictureFiles.slug("Sword§", "Picture"));
    }

    @Test
    void menuTitlesWithTheirPage() {
        assertEquals("Accessory_Bag_1_6", PictureFiles.slug("Accessory Bag (1/6)", "Menu"));
        assertEquals("1_6_Accessory_Bag", PictureFiles.slug("(1/6) Accessory Bag", "Menu"));
        assertEquals("SkyBlock_Menu", PictureFiles.slug("SkyBlock Menu", "Menu"));
        assertEquals("Auctions_Browser", PictureFiles.slug("Auctions Browser", "Menu"));
    }

    @Test
    void lettersOfOtherLanguagesStay() {
        assertEquals("Größe_Ärmel", PictureFiles.slug("Größe - Ärmel", "Picture"));
    }

    @Test
    void nothingLeftGivesTheFallback() {
        assertEquals("Picture", PictureFiles.slug("", "Picture"));
        assertEquals("Picture", PictureFiles.slug(null, "Picture"));
        assertEquals("Picture", PictureFiles.slug("✪✪✪ ➎ ⚚", "Picture"));
        assertEquals("Picture", PictureFiles.slug("§6§l", "Picture"));
    }

    @Test
    void longNamesAreCutWithoutATrailingUnderscore() {
        String slug = PictureFiles.slug("Very ".repeat(30), "Picture");
        assertTrue(slug.length() <= PictureFiles.MAX_NAME, slug);
        assertFalse(slug.endsWith("_"), slug);
        assertTrue(slug.startsWith("Very_Very_"), slug);

        // A word ending right where the next underscore would no longer fit.
        String edge = PictureFiles.slug("a".repeat(PictureFiles.MAX_NAME - 1) + " b", "Picture");
        assertEquals("a".repeat(PictureFiles.MAX_NAME - 1), edge);
    }

    @Test
    void theNameEndsInTheTimeAsVanillaWritesIt() {
        LocalDateTime time = LocalDateTime.of(2026, 12, 15, 21, 4, 33);
        assertEquals("Heroic_Hyperion_2026-12-15_21.04.33", PictureFiles.baseName("⚚ Heroic Hyperion ✪✪✪✪✪➎", "Picture", time));
        assertEquals("Picture_2026-01-02_03.04.05", PictureFiles.baseName("", "Picture", LocalDateTime.of(2026, 1, 2, 3, 4, 5)));
    }

    @Test
    void picturesOfTheSameSecondAreNumbered(@TempDir Path dir) throws IOException {
        String base = "Heroic_Hyperion_2026-12-15_21.04.33";
        Path first = PictureFiles.uniquePath(dir, base);
        assertEquals(dir.resolve(base + ".png"), first);
        Files.createFile(first);
        Path second = PictureFiles.uniquePath(dir, base);
        assertEquals(dir.resolve(base + "_2.png"), second);
        Files.createFile(second);
        assertEquals(dir.resolve(base + "_3.png"), PictureFiles.uniquePath(dir, base));
    }
}
