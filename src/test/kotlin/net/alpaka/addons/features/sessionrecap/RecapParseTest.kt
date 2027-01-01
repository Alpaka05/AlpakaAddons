package net.alpaka.addons.features.sessionrecap

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The lines a recap reads, as Hypixel sent them in December 2026 (colors stripped). */
class RecapParseTest {

    @Test
    fun purseFromTheSidebar() {
        assertEquals(38_429_113.0, RecapParse.purse("Purse: 38,429,113"))
        // While a change is shown it stands behind the amount.
        assertEquals(423_085_776.0, RecapParse.purse("Purse: 423,085,776 (+5)"))
        assertEquals(301_788_444.0, RecapParse.purse("Piggy: 301,788,444"))
        assertEquals(1_204.5, RecapParse.purse("Purse: 1,204.5"))
        assertNull(RecapParse.purse("Bits: 12,345"))
        assertNull(RecapParse.purse("Motes: 1,234"))
    }

    @Test
    fun purseFromAWholeSidebar() {
        val sidebar = listOf("12/15/26 m12AB", "Late Winter 3rd", "⏣ Village", "", "Purse: 1,500,000", "Bits: 300", "www.hypixel.net")
        assertEquals(1_500_000.0, RecapParse.purse(sidebar))
        assertNull(RecapParse.purse(listOf("Rift Dimension", "Motes: 1,000")))
    }

    @Test
    fun bankDeposit() {
        val t = RecapParse.bankTransfer("You have deposited 9M coins! You now have 9M coins in your account!")!!
        assertTrue(t.deposit)
        assertEquals(9_000_000.0, t.amount)
        assertEquals(-9_000_000.0, t.purseChange)
        // "9M" is anything from 8.5M to 9.5M.
        assertTrue(t.matches(-9_400_000.0))
        assertFalse(t.matches(-9_600_000.0))
        assertFalse(t.matches(9_000_000.0))
    }

    @Test
    fun bankWithdrawal() {
        val t = RecapParse.bankTransfer("You have withdrawn 9.9M coins! You now have 9.9B coins in your account!")!!
        assertFalse(t.deposit)
        assertEquals(9_900_000.0, t.amount, 1e-6)
        assertTrue(t.matches(9_912_345.0))
        assertFalse(t.matches(9_960_000.0))
    }

    @Test
    fun otherBankLinesAreNoTransfer() {
        assertNull(RecapParse.bankTransfer("Took 99k coins from your bank for auto-slayer..."))
        assertNull(RecapParse.bankTransfer("You have received 1.2M coins from interest!"))
    }

    @Test
    fun skillXpAsProgress() {
        val bar = "1,804/1,804❤     +10.9 Combat (313,937.1/600,000)     733/733✎ Mana"
        val r = RecapParse.skillReadings(bar).single()
        assertEquals("Combat", r.skill)
        assertEquals(10.9, r.gained)
        assertEquals(313_937.1, r.current)
        assertEquals(600_000.0, r.needed)
        assertNull(r.percent)
    }

    @Test
    fun skillXpAsPercentage() {
        val r = RecapParse.skillReadings("+2 Farming (1.01%)").single()
        assertEquals("Farming", r.skill)
        assertEquals(2.0, r.gained)
        assertEquals(1.01, r.percent)
        assertNull(r.current)
    }

    @Test
    fun skillXpOfRunecraftingAndAMaxedSkill() {
        assertEquals(1000.0, RecapParse.skillReadings("+30 Runecrafting (969/1000)").single().needed)
        val maxed = RecapParse.skillReadings("+207.2 Hunting (5,183,244/0)").single()
        assertEquals(0.0, maxed.needed)
        assertEquals(5_183_244.0, maxed.current)
    }

    @Test
    fun noSkillXpOnAnOrdinaryActionBar() {
        assertTrue(RecapParse.skillReadings("1,804/1,804❤     +120❈ Defense     733/733✎ Mana").isEmpty())
        assertTrue(RecapParse.skillReadings("+5 Bits (Cookie Buff)").isEmpty())
    }

    @Test
    fun theSameLineReadsTheSame() {
        val a = RecapParse.skillReadings("+10.9 Combat (313,937.1/600,000)").single()
        val b = RecapParse.skillReadings("+10.9 Combat (313,937.1/600,000)").single()
        assertEquals(a.key, b.key)
    }

    @Test
    fun levelUps() {
        assertEquals(RecapParse.LevelUp("Runecrafting", 20, 21), RecapParse.levelUp("  SKILL LEVEL UP Runecrafting 20➜21"))
        assertEquals(RecapParse.LevelUp("Farming", 44, 45), RecapParse.levelUp("  SKILL LEVEL UP Farming XLIV➜XLV"))
        assertNull(RecapParse.levelUp("  SKILL LEVEL UP Gardening 1➜2"))
    }

    @Test
    fun tabListLevels() {
        assertEquals("Farming" to 35, RecapParse.tabSkillLevel(" Farming 35: 12.4%"))
        assertEquals("Combat" to 49, RecapParse.tabSkillLevel(" Combat 49: 7,678/4M"))
        assertEquals("Farming" to 60, RecapParse.tabSkillLevel(" Farming 60: MAX"))
        assertNull(RecapParse.tabSkillLevel(" Bank: 9.9B"))
    }

    @Test
    fun dropAmountsAndTiers() {
        assertEquals(9, RecapParse.dropAmount("VERY RARE DROP! (9x Hamster Wheel) (+999 ✯ Magic Find)"))
        assertEquals(1, RecapParse.dropAmount("RARE DROP!  Fine Citrine Gemstone (+99 ✯ Magic Find)"))
        assertEquals("VERY RARE", RecapParse.dropTier("VERY RARE DROP!"))
        assertEquals("CRAZY RARE", RecapParse.dropTier("CRAZY RARE DROP!"))
        assertEquals("PET", RecapParse.dropTier("PET DROP!"))
        assertEquals("RARE DYE", RecapParse.dropTier("RARE DYE!"))
    }

    @Test
    fun theEndOfADungeonRun() {
        assertEquals("F5", RecapParse.floorLine("                         The Catacombs - Floor V"))
        assertEquals("E", RecapParse.floorLine("                         The Catacombs - Entrance"))
        assertEquals("M7", RecapParse.floorLine("                  Master Mode The Catacombs - Floor VII"))
        assertEquals(305 to "S+", RecapParse.teamScore("                Team Score: 305 (S+) (NEW RECORD!)"))
        assertEquals(270 to "S", RecapParse.teamScore("                Team Score: 270 (S)"))
        assertEquals(170, RecapParse.defeatedSeconds("            ☠ Defeated Livid in 02m 50s (NEW RECORD!)"))
        assertEquals(3_725, RecapParse.defeatedSeconds("            ☠ Defeated Maxor, Storm, Goldor, and Necron in 1h 02m 05s"))
        assertEquals(985.0, RecapParse.catacombsXp("                       +985 Catacombs Experience"))
        assertNull(RecapParse.catacombsXp("                       +881.3 Berserk Experience"))
    }

    @Test
    fun kuudra() {
        assertTrue(RecapParse.kuudraDown("                               KUUDRA DOWN!"))
        assertFalse(RecapParse.kuudraDown("KUUDRA DOWN! (just kidding)"))
        assertEquals(5, RecapParse.kuudraTier(listOf("Late Winter 3rd", "⏣ Kuudra's Hollow (T5)")))
        assertNull(RecapParse.kuudraTier(listOf("⏣ Crimson Isle")))
    }

    @Test
    fun romanNumerals() {
        assertEquals(4, RecapParse.roman("IV"))
        assertEquals(49, RecapParse.roman("XLIX"))
        assertEquals(0, RecapParse.roman("4x"))
    }
}
