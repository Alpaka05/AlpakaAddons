package net.alpaka.addons.features.gallery

import net.alpaka.addons.features.gallery.GalleryLines.CatacombsLevel
import net.alpaka.addons.features.gallery.GalleryLines.Drop
import net.alpaka.addons.features.gallery.GalleryLines.DungeonFloor
import net.alpaka.addons.features.gallery.GalleryLines.DungeonRecord
import net.alpaka.addons.features.gallery.GalleryLines.RngMeter
import net.alpaka.addons.features.gallery.GalleryLines.SkillLevel
import net.alpaka.addons.features.gallery.GalleryLines.Tier
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The Drop Gallery's moments, read from chat lines as Hypixel sent them (color codes stripped). */
class GalleryLinesTest {

    private fun parse(line: String) = GalleryLines.parse(line, "Alpakaa")
    private fun drop(line: String) = parse(line) as Drop

    @Test
    fun mobDrop() {
        val line = "RARE DROP! Enchanted Ender Pearl (+137 Magic Find)"
        val found = drop(line)
        assertEquals(Tier.RARE, found.tier)
        assertEquals("Enchanted Ender Pearl", found.name)
        assertEquals(1, found.amount)
        assertFalse(found.slayer)
        assertEquals(line.indexOf("Enchanted"), found.nameStart)
    }

    @Test
    fun magicFindWithAnyStar() {
        // Hypixel's Magic Find icon is a private-use character in some lines, a star in others.
        for (star in listOf("", "✯ ", " ", "% ✯ ")) {
            assertEquals("Enchanted Ender Pearl", drop("RARE DROP! Enchanted Ender Pearl (+137$star Magic Find)").name)
        }
    }

    @Test
    fun slayerDrops() {
        val tooth = drop("VERY RARE DROP! (Golden Tooth) (+155 Magic Find)")
        assertEquals(Tier.VERY_RARE, tooth.tier)
        assertEquals("Golden Tooth", tooth.name)
        assertTrue(tooth.slayer)

        val core = drop("PRAY TO RNGESUS DROP! (Judgement Core) (+412% ✯ Magic Find)")
        assertEquals(Tier.PRAY_TO_RNGESUS, core.tier)
        assertEquals("Judgement Core", core.name)

        val omega = drop("CRAZY RARE DROP! (Soul of the Omega) (+158 Magic Find)")
        assertEquals(Tier.CRAZY_RARE, omega.tier)
        assertEquals("Soul of the Omega", omega.name)
    }

    @Test
    fun slayerDropWithMagicFindOutsideBrackets() {
        val found = drop("VERY RARE DROP!  (High Class Archfiend Dice) +305% ✯ Magic Find")
        assertEquals("High Class Archfiend Dice", found.name)
        assertTrue(found.slayer)
    }

    @Test
    fun amounts() {
        val wheels = drop("VERY RARE DROP! (4x Hamster Wheel) (+155 Magic Find)")
        assertEquals("Hamster Wheel", wheels.name)
        assertEquals(4, wheels.amount)

        val opals = drop("VERY RARE DROP! (2x  Fine Opal Gemstone) (+155 Magic Find)")
        assertEquals("Fine Opal Gemstone", opals.name)
        assertEquals(2, opals.amount)

        val wart = drop("RARE DROP! Mutant Nether Wart x9 (+134)")
        assertEquals("Mutant Nether Wart", wart.name)
        assertEquals(9, wart.amount)

        val melons = drop("RARE DROP! You dropped 48x Enchanted Melon Slice!")
        assertEquals("Enchanted Melon Slice", melons.name)
        assertEquals(48, melons.amount)
    }

    @Test
    fun gemstoneWithIconAndDoubleSpace() {
        assertEquals("Fine Aquamarine Gemstone", drop("RARE DROP!  Fine Aquamarine Gemstone (+75 Magic Find)").name)
        assertEquals("Bite Rune I", drop("RARE DROP! ◆ Bite Rune I (+120% ✯ Magic Find)").name)
    }

    @Test
    fun diggingAndPests() {
        assertEquals("Griffin Feather", drop("RARE DROP! You dug out a Griffin Feather!").name)
        assertEquals("Pretty Fly Vinyl", drop("RARE DROP! Pretty Fly Vinyl (+48.5)").name)
        // Where a pest's drop came from is not part of its name.
        assertEquals("Not Just a Pest Vinyl", drop("RARE DROP! Not Just a Pest Vinyl (Cocoaleech)").name)
    }

    @Test
    fun enchantedBookKeepsItsEnchantment() {
        assertEquals("Enchanted Book (Chimera I)", drop("CRAZY RARE DROP! Enchanted Book (Chimera I) (+120% ✯ Magic Find)").name)
        assertEquals("Smoldering VI", drop("CRAZY RARE DROP!  (Smoldering VI) (+109✯ Magic Find)").name)
    }

    @Test
    fun chatModRepeatCounter() {
        val found = drop("CRAZY RARE DROP! (Judgement Core) (+305% ✯ Magic Find) (x2)")
        assertEquals("Judgement Core", found.name)
        assertEquals(1, found.amount)
    }

    @Test
    fun petDrops() {
        val slug = drop("PET DROP! COMMON Slug (+51)")
        assertEquals(Tier.PET, slug.tier)
        assertEquals("Slug", slug.name)
        assertEquals(0, slug.petRarity)
        assertEquals(Tier.RARE.ordinal, slug.rank())

        val enderman = drop("PET DROP! RARE Enderman")
        assertEquals("Enderman", enderman.name)
        assertEquals(2, enderman.petRarity)
        assertEquals(Tier.VERY_RARE.ordinal, enderman.rank())

        // Only the color tells this one's rarity.
        val colored = drop("PET DROP! Slug (+145)")
        assertEquals(-1, colored.petRarity)
        assertEquals(Tier.CRAZY_RARE.ordinal, colored.rank(4))
        assertEquals(Tier.VERY_RARE.ordinal, colored.rank())

        assertEquals("Baby Yeti", drop("PET DROP! Baby Yeti (+168 ✯ Magic Find)").name)
    }

    @Test
    fun ownDyesOnly() {
        val midnight = drop("WOW! [MVP+] Alpakaa found a Midnight Dye! An unbelievable 1/5k (0.02%) chance! (+117 Magic Find)")
        assertEquals(Tier.DYE, midnight.tier)
        assertEquals("Midnight Dye", midnight.name)
        assertEquals(Tier.PRAY_TO_RNGESUS.ordinal, midnight.rank())

        assertEquals("Mythological Dye", drop("WOW! [MVP+] [Alpakaa head]Alpakaa found a Mythological Dye!").name)
        assertEquals("Necron Dye", drop("WOW! [MVP+] Alpakaa found a Necron Dye #1,234!").name)
        assertNull(parse("WOW! [MVP+] SomeoneElse found a Midnight Dye! An unbelievable 1/5k (0.02%) chance!"))
    }

    @Test
    fun typedLinesNeverCount() {
        assertNull(parse("[MVP+] Someone: CRAZY RARE DROP! Judgement Core"))
        assertNull(parse("Guild > [VIP] Someone: RARE DROP! Enchanted Ender Pearl"))
        assertNull(parse("Party > Someone: SKILL LEVEL UP Combat 59➜60"))
        assertNull(parse("RARE DROP!"))
    }

    @Test
    fun skillLevelUps() {
        assertEquals(SkillLevel("Enchanting", 57), parse("  SKILL LEVEL UP Enchanting 56➜57"))
        assertEquals(SkillLevel("Combat", 50), parse("  SKILL LEVEL UP Combat XLIX➜L"))
        assertEquals(SkillLevel("Combat", 25), parse("  SKILL LEVEL UP Combat XXIV➜XXV"))
        // Other level ups are no moment of the gallery's.
        assertNull(parse("  CLASS LEVEL UP Mage 30➜31"))
        assertNull(parse("  LVL UP! ➜ Enderman Slayer LVL 7!"))
    }

    @Test
    fun catacombsLevelUps() {
        assertEquals(CatacombsLevel(25), parse("  DUNGEON LEVEL UP The Catacombs 24➜25"))
        assertEquals(CatacombsLevel(10), parse("  DUNGEON LEVEL UP The Catacombs IX➜X"))
    }

    @Test
    fun dungeonRecords() {
        assertEquals(DungeonFloor("Catacombs Floor V"), parse("                         The Catacombs - Floor V"))
        assertEquals(DungeonFloor("Master Mode Catacombs Floor VII"),
            parse("                                 Master Mode The Catacombs - Floor VII"))
        assertEquals(DungeonFloor("Catacombs Entrance"), parse("   The Catacombs - Entrance"))
        assertEquals(DungeonRecord("Livid", 190_000L), parse("            ☠ Defeated Livid in 03m 10s (NEW RECORD!)"))
        assertEquals(DungeonRecord("Maxor, Storm, Goldor, and Necron", 422_000L),
            parse("  ☠ Defeated Maxor, Storm, Goldor, and Necron in 07m 02s (NEW RECORD!)"))
        // A run that is no record, and a score record, are no moments.
        assertNull(parse("            ☠ Defeated Livid in 03m 10s"))
        assertNull(parse("Team Score: 302 (S+) (NEW RECORD!)"))
    }

    @Test
    fun rngMeter() {
        assertEquals(RngMeter("Enchanted Book (Rejuvenate I)", "Catacombs - Floor 1"),
            parse("RNG METER! Reselected the Enchanted Book (Rejuvenate I) for Catacombs - Floor 1! CLICK HERE to select a new drop!"))
        assertEquals(RngMeter("Judgement Core", "Voidgloom Seraph"),
            parse("RNG METER! Reselected the Judgement Core for Voidgloom Seraph!"))
        assertNull(parse("   RNG Meter - 24,901 Stored XP"))
    }

    @Test
    fun numbers() {
        assertEquals(57, GalleryLines.number("57"))
        assertEquals(49, GalleryLines.number("XLIX"))
        assertEquals(4, GalleryLines.number("iv"))
        assertNull(GalleryLines.number("abc"))
        assertNull(GalleryLines.number(""))
    }

    @Test
    fun durations() {
        assertEquals(190_000L, GalleryLines.duration("03m 10s"))
        assertEquals(59_000L, GalleryLines.duration("59s"))
        assertEquals(3_723_000L, GalleryLines.duration("01h 02m 03s"))
        assertNull(GalleryLines.duration("soon"))
        assertEquals("3m 10s", GalleryLines.formatRun(190_000L))
        assertEquals("59s", GalleryLines.formatRun(59_400L))
        assertEquals("1h 2m 3s", GalleryLines.formatRun(3_723_000L))
    }
}
