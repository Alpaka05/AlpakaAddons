package net.alpaka.addons.features.chat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ChatHeadsFeatureTest {
    @Test
    void findsTheSenderInEveryChannel() {
        assertEquals("Alpaka", ChatHeadsFeature.sender("[MVP+] Alpaka: anyone selling a hyperion"));
        assertEquals("Alpaka", ChatHeadsFeature.sender("§7[§822§7] §b[MVP§c+§b] Alpaka§f: hi"));
        assertEquals("Alpaka", ChatHeadsFeature.sender("Party > [MVP+] Alpaka: ready?"));
        assertEquals("Some_one", ChatHeadsFeature.sender("Guild > [VIP] Some_one [MEMBER]: gg"));
        assertEquals("Some_one", ChatHeadsFeature.sender("Officer > Some_one [Officer]: gg"));
        assertEquals("Mate", ChatHeadsFeature.sender("Co-op > [VIP] Mate: chest"));
        assertEquals("Friend", ChatHeadsFeature.sender("From [MVP++] Friend: dungeons?"));
        assertEquals("Friend", ChatHeadsFeature.sender("To Friend: sure"));
        assertEquals("NoRank", ChatHeadsFeature.sender("NoRank: hello"));
    }

    @Test
    void leavesNpcsNoticesAndTheStashAlone() {
        assertNull(ChatHeadsFeature.sender("[NPC] Gavin: You can view it through the Fishing Skill menu"));
        assertNull(ChatHeadsFeature.sender("From stash: 3 items"));
        assertNull(ChatHeadsFeature.sender("RARE DROP! Walker Scute (+87✯ Magic Find)"));
        assertNull(ChatHeadsFeature.sender("You caught a Sea Walker! (x6)"));
        assertNull(ChatHeadsFeature.sender("HUB FISHING CHALLENGE! You caught your first Sea Archer!"));
    }
}
