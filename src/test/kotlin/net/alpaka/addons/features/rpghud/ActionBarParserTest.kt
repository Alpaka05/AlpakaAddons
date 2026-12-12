package net.alpaka.addons.features.rpghud

import net.alpaka.addons.features.rpghud.ActionBarParser.Kind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ActionBarParserTest {

    private fun kinds(text: String): List<Kind> = ActionBarParser.parse(text).parts.map { it.kind }

    private fun texts(text: String, kind: Kind): List<String> =
        ActionBarParser.parse(text).parts.filter { it.kind == kind }.map { it.text }

    @Test
    fun theNormalBarWithTodaysIcons() {
        val r = ActionBarParser.parse("1,250/1,250     300 Defense     200/200 Mana")
        assertEquals(1250, r.health)
        assertEquals(1250, r.maxHealth)
        assertEquals(300, r.defense)
        assertEquals(200, r.mana)
        assertEquals(200, r.maxMana)
        assertEquals(listOf(Kind.HEALTH, Kind.DEFENSE, Kind.MANA), r.parts.map { it.kind })
    }

    @Test
    fun theOldIconsAndMissingWordsStillRead() {
        val r = ActionBarParser.parse("2,902/2,527❤     189❈     548/548✎")
        assertEquals(2902, r.health)
        assertEquals(2527, r.maxHealth)
        assertEquals(189, r.defense)
        assertEquals(548, r.mana)
        assertEquals(listOf(Kind.HEALTH, Kind.DEFENSE, Kind.MANA), r.parts.map { it.kind })
    }

    @Test
    fun aRunningHealBelongsToHealth() {
        val r = ActionBarParser.parse("2484/2484❤+120▄     300❈ Defense     200/200✎ Mana")
        assertEquals(2484, r.health)
        assertEquals(120, r.healAmount)
        assertEquals(4, r.healLevel)
        assertEquals("2484/2484❤+120▄", r.first(Kind.HEALTH)!!.text)
    }

    @Test
    fun overflowManaStandsInForTheWord() {
        val r = ActionBarParser.parse("1,250/1,250❤     300❈ Defense     548/548✎ 200ʬ")
        assertEquals(548, r.mana)
        assertEquals(200, r.overflowMana)
        assertEquals(listOf(Kind.HEALTH, Kind.DEFENSE, Kind.MANA), r.parts.map { it.kind })
    }

    @Test
    fun anAbilityTakesTheMiddleAndNamesItsCost() {
        val r = ActionBarParser.parse("1,250/1,250     -24 Mana (Instant Transmission)     176/200 Mana")
        assertEquals(24, r.manaUsed)
        assertEquals("Instant Transmission", r.ability)
        assertEquals(176, r.mana)
        assertNull(r.defense)
    }

    @Test
    fun notEnoughManaTakesTheManaSlotAndTickersMayFollow() {
        val r = ActionBarParser.parse("2,902/2,527❤     189❈ Defense     NOT ENOUGH MANAⓩⓩⓩⓄⓄ")
        assertTrue(r.notEnoughMana)
        assertNull(r.mana)
        assertEquals(listOf("ⓩⓩⓩⓄⓄ"), r.parts.filter { it.kind == Kind.TICKERS }.map { it.text })
    }

    @Test
    fun tickersGluedToManaAreTheirOwnPart() {
        val r = ActionBarParser.parse("1,250/1,250     300 Defense     692/736 ManaⓩⓩⓩⓄⓄ")
        assertEquals(692, r.mana)
        assertEquals("692/736 Mana", r.first(Kind.MANA)!!.text)
        assertEquals("ⓩⓩⓩⓄⓄ", r.first(Kind.TICKERS)!!.text)
    }

    @Test
    fun armorStacksAlignAndTether() {
        assertEquals(listOf("5Ѫ", "10⁑"), texts("6,171/4,422❤  5Ѫ 10⁑     300❈ Defense     200/200✎ Mana", Kind.ARMOR_STACK))
        assertEquals(
            listOf(Kind.HEALTH, Kind.DEFENSE, Kind.ALIGN, Kind.TETHER, Kind.MANA),
            kinds("1,250/1,250❤     1039❈ Defense |||  T3!     200/200✎ Mana"),
        )
    }

    @Test
    fun skillAndSkyBlockExperience() {
        assertEquals(listOf("+10.9 Combat (313,937.1/600,000)"), texts("1,250/1,250❤     +10.9 Combat (313,937.1/600,000)     200/200✎ Mana", Kind.SKILL_XP))
        assertEquals(listOf("+2 Farming (1.01%)"), texts("1,250/1,250❤     +2 Farming (1.01%)     200/200✎ Mana", Kind.SKILL_XP))
        assertEquals(listOf("+30 Runecrafting (969/1000)"), texts("1,250/1,250❤     +30 Runecrafting (969/1000)     200/200✎ Mana", Kind.SKILL_XP))
        // Not a skill: the Skill XP chip is off by default, so this must not be taken for one.
        assertEquals(emptyList<String>(), texts("1,250/1,250❤     +5 Gemstone Powder (1,200/5,000)     200/200✎ Mana", Kind.SKILL_XP))
        assertEquals(listOf("+5 Gemstone Powder (1,200/5,000)"), texts("1,250/1,250❤     +5 Gemstone Powder (1,200/5,000)     200/200✎ Mana", Kind.UNKNOWN))
        assertEquals(
            listOf("+3 SkyBlock XP (Accessory Bag) (68/100)"),
            texts("1,250/1,250❤     +3 SkyBlock XP (Accessory Bag) (68/100)     200/200✎ Mana", Kind.SKYBLOCK_XP),
        )
    }

    @Test
    fun whatAnActivityAddsOrSwapsIn() {
        assertEquals(listOf("5/7 Secrets"), texts("1,250/1,250❤     300❈ Defense     200/200✎ Mana     5/7 Secrets", Kind.SECRETS))
        assertEquals(listOf("Pressure: ❍38%"), texts("3,938/3,837     Pressure: ❍38%     858/858 Mana", Kind.PRESSURE))
        assertEquals(listOf("1,798/3k Drill Fuel"), texts("1,250/1,250❤     300❈ Defense     1,798/3k Drill Fuel", Kind.DRILL_FUEL))
        assertEquals(listOf("TREASURE: 79.2m"), texts("5,453/5,078❤     927❈ Defense     TREASURE: 79.2m", Kind.TREASURE))
        assertEquals(listOf("⏣ Lava Springs"), texts("1,250/1,250❤     ⏣ Lava Springs     200/200✎ Mana", Kind.LOCATION))
        assertEquals(listOf("10 DPS", "1 second"), texts("1078/1078❤   10 DPS   1 second     421/421✎ Mana", Kind.DPS))
        assertEquals(listOf("Armadillo Energy:                 248.5/250"), texts("Armadillo Energy:                 248.5/250", Kind.ARMADILLO).map { it })
    }

    @Test
    fun theRiftHasTimeWhereHealthWas() {
        val r = ActionBarParser.parse("71m31sф Left     ⏣ Wizard Tower     209/209✎ Mana")
        assertNull(r.health)
        assertEquals(209, r.mana)
        assertEquals(listOf(Kind.RIFT_TIME, Kind.LOCATION, Kind.MANA), r.parts.map { it.kind })
        assertEquals(listOf("45s Left +30s!"), texts("45s Left +30s!     209/209 Mana", Kind.RIFT_TIME))
    }

    @Test
    fun aRaceTakesWhatItBroughtAlong() {
        assertEquals(listOf(Kind.RACE, Kind.MANA), kinds("THE END RACE 00:52.370            147/147✎ Mana"))
        // The chicken race replaces the whole bar; its checkpoint count and prompt belong to it.
        assertEquals(listOf(Kind.RACE, Kind.RACE, Kind.RACE), kinds("CHICKEN RACING 00:26.842     2/9   JUMP"))
    }

    @Test
    fun whatNoPatternKnowsIsKeptAsItCame() {
        val r = ActionBarParser.parse("1,250/1,250❤     Some New Thing 12     200/200✎ Mana")
        assertEquals(listOf("Some New Thing 12"), r.parts.filter { it.kind == Kind.UNKNOWN }.map { it.text })
        assertEquals(listOf("Press Shift to dismount"), texts("Press Shift to dismount", Kind.UNKNOWN))
        assertEquals(listOf("Chest Value: 1,250,000 coins"), texts("Chest Value: 1,250,000 coins", Kind.UNKNOWN))
    }

    @Test
    fun everyPartSitsWhereItsTextIs() {
        val text = "6,171/4,422❤  10ᝐ     -24 Mana (Wither Impact)     692/736✎ ManaⓩⓩⓄ     5/7 Secrets"
        for (part in ActionBarParser.parse(text).parts) {
            assertEquals(part.text, text.substring(part.start, part.end))
        }
    }

    @Test
    fun emptyAndOddInputDoesNotThrow() {
        assertTrue(ActionBarParser.parse("").parts.isEmpty())
        assertTrue(ActionBarParser.parse("       ").parts.isEmpty())
        // A number too long for an int reads as no number; the part is still claimed.
        val r = ActionBarParser.parse("99999999999999/100❤")
        assertNull(r.health)
        assertEquals(100, r.maxHealth)
        assertFalse(r.notEnoughMana)
    }

    @Test
    fun ragnarocksCastIsItsOwnPart() {
        val bar = "1,250/1,250❤     CASTING IN 3s     200/200✎ Mana"
        assertEquals(listOf("CASTING IN 3s"), texts(bar, Kind.CASTING))
        assertEquals(emptyList<String>(), texts(bar, Kind.UNKNOWN))
        assertEquals(listOf("CASTING"), texts("1,250/1,250❤     CASTING     200/200✎ Mana", Kind.CASTING))
    }
}
