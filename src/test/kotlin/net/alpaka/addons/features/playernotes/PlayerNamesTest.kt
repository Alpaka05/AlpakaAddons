package net.alpaka.addons.features.playernotes

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

/** The name readers, on lines as Hypixel sends them (from the game's logs, color codes taken out). */
class PlayerNamesTest {

    @Test
    fun `the sender of a chat line comes without level, emblem, rank or guild tag`() {
        assertEquals("SeraphinaHoly", PlayerNames.chatSender("[178] ❤ [MVP+] SeraphinaHoly: come"))
        assertEquals("Ari_58_", PlayerNames.chatSender("[2] Ari_58_: Why are you helping me?"))
        assertEquals("Alpakaa", PlayerNames.chatSender("[620] 〣 [MVP+] Alpakaa: ty"))
        assertEquals("Throwpo", PlayerNames.chatSender("[287] ♲ [VIP] Throwpo: anyone selling"))
        assertEquals("DctrBean", PlayerNames.chatSender("Party > [MVP+] DctrBean: ty"))
        assertEquals("FP5DROP", PlayerNames.chatSender("Party > [MVP++] FP5DROP: !warp"))
        assertEquals("OhSoaki", PlayerNames.chatSender("Guild > [MVP+] OhSoaki [Lemon]: whats the name"))
        assertEquals("its_Eleminator", PlayerNames.chatSender("From [MVP+] its_Eleminator: overflux 9m haha"))
        assertEquals("its_Eleminator", PlayerNames.chatSender("To [MVP+] its_Eleminator: ja"))
    }

    @Test
    fun `lines no player wrote have no sender`() {
        assertNull(PlayerNames.chatSender("[NPC] Kat: Hello there!"))
        assertNull(PlayerNames.chatSender("You have joined [MVP+] Spacy_v2's party!"))
        assertNull(PlayerNames.chatSender("Party Leader, [MVP+] Spacy_v2, summoned you to their server."))
        assertNull(PlayerNames.chatSender("RARE DROP! Enchanted Book (+182 ✯ Magic Find)"))
    }

    @Test
    fun `party joins name who joined`() {
        assertEquals(listOf("FP5DROP"), PlayerNames.partyJoins("[MVP++] FP5DROP joined the party."))
        assertEquals(listOf("DctrBean"), PlayerNames.partyJoins("DctrBean joined the party."))
        assertEquals(listOf("BigMinor31"), PlayerNames.partyJoins("BigMinor31 joined the party."))
        assertEquals(listOf("Tigerente10"),
            PlayerNames.partyJoins("Party Finder > Tigerente10 joined the dungeon group! (Tank Level 28)"))
        assertEquals(listOf("GhostsTM"), PlayerNames.partyJoins("Party Finder > GhostsTM joined the group! (Combat Level 30)"))
        assertEquals(listOf("Spacy_v2"), PlayerNames.partyJoins("You have joined [MVP+] Spacy_v2's party!"))
        assertEquals(listOf("FungalBeatle550", "Throwpo"),
            PlayerNames.partyJoins("You'll be partying with: [VIP] FungalBeatle550, [MVP+] Throwpo"))
    }

    @Test
    fun `other party lines name nobody`() {
        assertEquals(emptyList<String>(), PlayerNames.partyJoins("Party Leader, [MVP+] Spacy_v2, summoned you to their server."))
        assertEquals(emptyList<String>(), PlayerNames.partyJoins("[MVP+] DctrBean has left the party."))
        assertEquals(emptyList<String>(), PlayerNames.partyJoins("Party > [MVP+] DctrBean: joined the party."))
    }

    @Test
    fun `party finder items and member lines`() {
        assertEquals("Prinses", PlayerNames.partyItemLeader("Prinses's Party"))
        assertEquals("Spacy_v2", PlayerNames.partyItemLeader("Spacy_v2's Party"))
        assertNull(PlayerNames.partyItemLeader("Create Party"))
        assertEquals("Prinses", PlayerNames.finderMember(" Prinses: Archer (37)"))
        assertEquals("Spacy_v2", PlayerNames.finderMember(" Spacy_v2: Mage (40)"))
        assertNull(PlayerNames.finderMember(" Empty"))
        assertNull(PlayerNames.finderMember("Note: 41"))
    }

    @Test
    fun `tab rows give the player and leave the widgets alone`() {
        assertEquals("HiZe_", PlayerNames.tabRow("[400] HiZe_ ▒"))
        assertEquals("VoidW_", PlayerNames.tabRow("[42] VoidW_"))
        assertEquals("Alpakaa", PlayerNames.tabRow("[MVP+] Alpakaa"))
        assertEquals("Throwpo", PlayerNames.tabRow(" [MVP+] Throwpo (Mage 40)"))
        assertNull(PlayerNames.tabRow(" Bank: 1.2B"))
        assertNull(PlayerNames.tabRow("Area: Hub"))
        assertNull(PlayerNames.tabRow(""))
    }

    @Test
    fun `click events and hovers on names`() {
        assertEquals("Alpakaa", PlayerNames.fromSocialOptions("/socialoptions Alpakaa"))
        assertNull(PlayerNames.fromSocialOptions("/viewprofile Alpakaa"))
        assertEquals("Throwpo", PlayerNames.fromProfileHover("Click here to view Throwpo's profile"))
        val id = UUID.fromString("8f16a1b2-3c4d-4e5f-8a9b-0c1d2e3f4a5b")
        assertEquals(id, PlayerNames.viewProfileId("/viewprofile 8f16a1b2-3c4d-4e5f-8a9b-0c1d2e3f4a5b"))
        assertEquals(id, PlayerNames.viewProfileId("/viewprofile 8f16a1b23c4d4e5f8a9b0c1d2e3f4a5b"))
        assertNull(PlayerNames.viewProfileId("/viewprofile Throwpo"))
    }

    @Test
    fun `names are what Minecraft allows`() {
        assertTrue(PlayerNames.isName("its_Eleminator"))
        assertTrue(PlayerNames.isName("Ari_58_"))
        assertFalse(PlayerNames.isName("Seventeen_Letters"))
        assertFalse(PlayerNames.isName("[MVP+] Alpakaa"))
        assertFalse(PlayerNames.isName(""))
        assertEquals("Alpakaa", PlayerNames.stripRank("[MVP+] Alpakaa"))
        assertEquals(PlayerNames.key("ALPAKAA"), PlayerNames.key("alpakaa"))
    }
}
