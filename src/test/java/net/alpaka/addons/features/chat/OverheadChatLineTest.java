package net.alpaka.addons.features.chat;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The line shapes are Hypixel's as they arrive in December 2026 (taken from client logs, the
 * players' names swapped for made-up ones), color codes and all.
 */
class OverheadChatLineTest {

    private static OverheadChatLine.Said said(String raw) {
        return OverheadChatLine.read(OverheadChatLine.plain(raw));
    }

    private static void assertSaid(String sender, ChatTab channel, String message, String raw) {
        OverheadChatLine.Said said = said(raw);
        assertNotNull(said, raw);
        assertEquals(sender, said.sender(), raw);
        assertEquals(channel, said.channel(), raw);
        assertEquals(message, OverheadChatLine.message(Component.literal(raw), said.start()).getString(), raw);
    }

    @Test
    void readsPublicChatWithLevelEmblemsAndRank() {
        assertSaid("Quartz_Fox", ChatTab.ALL, "anyone selling a hyperion",
                "§7[§8613§7] §5⚛ §b[MVP§0+§b] Quartz_Fox§f: anyone selling a hyperion");
        // An emblem and the Ironman mark.
        assertSaid("BigPlayer", ChatTab.ALL, "lf carry", "[202] ▒ ♲ [VIP] BigPlayer: lf carry");
        // An emblem from Hypixel's own font, and one the log could not show, leaving two spaces.
        assertSaid("Alpaka", ChatTab.ALL, "67?", "[221]  ♲ [MVP+] Alpaka: 67?");
        assertSaid("Antar", ChatTab.ALL, "hi", "[248]  [VIP] Antar: hi");
        assertSaid("Clover", ChatTab.ALL, "gg", "[300] ☘ [MVP++] Clover: gg");
        // No rank: name and words in gray.
        assertSaid("m1ky", ChatTab.ALL, "holis", "[32] §7m1ky§7: holis");
    }

    @Test
    void readsLobbyChatWithoutALevel() {
        assertSaid("Terra", ChatTab.ALL, "a ok", "§bTerra§f§r§f: a ok");
        assertSaid("Kingly", ChatTab.ALL, "hello", "§6[MVP§2++§6] Kingly§f: hello");
        assertSaid("Gray_one", ChatTab.ALL, "holis", "§7Gray_one§7: holis");
    }

    @Test
    void readsPartyGuildAndCoopChat() {
        assertSaid("Alpaka", ChatTab.PARTY, "hey", "§9Party §8> §b♲ [MVP§c+§b] Alpaka§f: hey");
        assertSaid("Alpaka", ChatTab.GUILD, "!nw", "§2Guild > §b♲ [MVP§c+§b] Alpaka §3[ELITE]§f: !nw");
        assertSaid("Pina", ChatTab.GUILD, "[617]  ♲ [MVP+] Pina ♲ is holding [Booger the Fish]",
                "Guild > Pina [Manage]: [617]  ♲ [MVP+] Pina ♲ is holding [Booger the Fish]");
        assertSaid("Some_one", ChatTab.GUILD, "gg", "§3Officer > Some_one §3[Officer]§f: gg");
        assertSaid("Mate", ChatTab.COOP, "Level 624 ➡ [625]", "§bCo-op > §aMate§f: Level 624 ➡ [625]");
    }

    @Test
    void readsABridgeBotAsItsOwnName() {
        // The bot is a guild member like any other; the feature leaves its lines out by the configured name.
        assertSaid("Bridgey", ChatTab.GUILD, "Someone: hi there",
                "§2Guild > §a[VIP] Bridgey §e[Helper]§f: Someone: hi there");
        assertSaid("Bridgey", ChatTab.GUILD, "Someone: hi there",
                "§2Guild > §bBridgey §e[Helper]§f: Someone: hi there");
    }

    @Test
    void leavesNpcsBossesModsAndHypixelAlone() {
        assertNull(said("§e[NPC] §fKat§f: Hey there! I can help you with your pets."));
        assertNull(said("§c[BOSS] Maxor§r§c: WELL WELL WELL LOOK WHO'S HERE!"));
        assertNull(said("[STATUE] Oruo the Omniscient: You have forsaken me"));
        assertNull(said("§b[SkyOcean] §fVersion: 1.4.2"));
        assertNull(said("[202] [MVP+] Holder is holding [Tiki Mask]"));
        assertNull(said("[143] ⸎ ♲ [MVP+] Holder ♲ is holding [Salty Rod of the Sea]"));
        assertNull(said("§eYour stash isn't holding any items or materials!"));
        assertNull(said("RARE DROP! Walker Scute (+87✯ Magic Find)"));
        assertNull(said("§9Party §8> §b[MVP§c+§b] Alpaka §ejoined the party."));
    }

    @Test
    void leavesPrivateMessagesAndEmptyLinesAlone() {
        assertNull(said("§dFrom §a[VIP] _Berry_§7: dungeons?"));
        assertNull(said("§dTo §b[MVP§c+§b] Friend§7: sure"));
        assertNull(said("From stash: 3 items"));
        assertNull(said("[VIP] Someone:  "));
        assertNull(said(""));
    }

    @Test
    void plainDropsCodesAsMinecraftDraws() {
        assertEquals("[MVP+] Name: hi", OverheadChatLine.plain("§b[MVP§c+§b] Name§f: hi"));
        // A section sign hides the character after it even when that is no code.
        assertEquals("ab", OverheadChatLine.plain("a§zb"));
        String raw = "§7[§822§7] §bName§f: hi";
        int start = said(raw).start();
        assertEquals('h', raw.charAt(OverheadChatLine.rawIndex(raw, start)));
    }

    @Test
    void messageKeepsTheColorsInForceAtTheColon() {
        Component message = OverheadChatLine.message(Component.literal("[32] §7m1ky§7: holis"), said("[32] §7m1ky§7: holis").start());
        List<Run> runs = runs(message);
        assertEquals(List.of(new Run("holis", TextColor.fromLegacyFormat(ChatFormatting.GRAY))), runs);
    }

    @Test
    void messageTurnsCodesInsideIntoStyles() {
        String raw = "§bName§f: §aRARE §cdrop§r here";
        Component message = OverheadChatLine.message(Component.literal(raw), said(raw).start());
        assertEquals("RARE drop here", message.getString());
        assertFalse(message.getString().contains("§"));
        assertEquals(List.of(
                new Run("RARE ", TextColor.fromLegacyFormat(ChatFormatting.GREEN)),
                new Run("drop", TextColor.fromLegacyFormat(ChatFormatting.RED)),
                new Run(" here", null)), runs(message));
    }

    @Test
    void messageCutsAcrossComponentParts() {
        Component line = Component.literal("Party > ")
                .append(Component.literal("[MVP+] Alpaka").withStyle(ChatFormatting.AQUA))
                .append(Component.literal(": hey ").withStyle(ChatFormatting.WHITE))
                .append(Component.literal("there").withStyle(ChatFormatting.YELLOW));
        OverheadChatLine.Said said = OverheadChatLine.read(OverheadChatLine.plain(line.getString()));
        assertNotNull(said);
        assertEquals("Alpaka", said.sender());
        assertEquals(ChatTab.PARTY, said.channel());
        assertEquals(List.of(
                new Run("hey ", TextColor.fromLegacyFormat(ChatFormatting.WHITE)),
                new Run("there", TextColor.fromLegacyFormat(ChatFormatting.YELLOW))),
                runs(OverheadChatLine.message(line, said.start())));
    }

    private record Run(String text, TextColor color) {}

    private static List<Run> runs(Component component) {
        List<Run> runs = new ArrayList<>();
        component.visit((Style style, String text) -> {
            if (!text.isEmpty()) runs.add(new Run(text, style.getColor()));
            return Optional.empty();
        }, Style.EMPTY);
        return runs;
    }

    // ------------------------------------------------------------------------------------ timing and size

    @Test
    void longMessagesStayLongerUpToTwiceTheTime() {
        assertEquals(8000, OverheadChatBubbles.life(8, 12));
        assertEquals(8000, OverheadChatBubbles.life(8, OverheadChatBubbles.FREE_CHARS));
        assertEquals(8000 + 50 * OverheadChatBubbles.PER_CHAR_MS, OverheadChatBubbles.life(8, OverheadChatBubbles.FREE_CHARS + 50));
        assertEquals(16000, OverheadChatBubbles.life(8, 1000));
    }

    @Test
    void theOldestBubbleAlwaysLeavesFirst() {
        OverheadChatBubbles.Stack stack = new OverheadChatBubbles.Stack("Alpaka");
        OverheadChatBubbles.Bubble first = new OverheadChatBubbles.Bubble(Component.literal("a long one"), 0, 1000, 12000);
        OverheadChatBubbles.Bubble second = new OverheadChatBubbles.Bubble(Component.literal("ok"), 0, 1500, 8000);
        stack.add(first, 1000);
        stack.add(second, 1500);
        assertEquals(13000, first.end);
        assertEquals(13000 + OverheadChatBubbles.STAGGER_MS, second.end);
    }

    @Test
    void aFourthBubbleSendsTheOldestAway() {
        OverheadChatBubbles.Stack stack = new OverheadChatBubbles.Stack("Alpaka");
        List<OverheadChatBubbles.Bubble> added = new ArrayList<>();
        for (int i = 0; i <= OverheadChatBubbles.MAX_PER_PLAYER; i++) {
            long now = 1000 + i * 100L;
            OverheadChatBubbles.Bubble bubble = new OverheadChatBubbles.Bubble(Component.literal("m" + i), 0, now, 8000);
            added.add(bubble);
            stack.add(bubble, now);
        }
        long now = 1000 + OverheadChatBubbles.MAX_PER_PLAYER * 100L;
        assertTrue(added.get(0).leaving(now));
        for (int i = 1; i < added.size(); i++) assertFalse(added.get(i).leaving(now), "bubble " + i);
        stack.prune(now + OverheadChatBubbles.LEAVE_MS);
        assertEquals(added.subList(1, added.size()), stack.bubbles);
    }

    @Test
    void aBubbleNeverGrowsOnScreenAsItGetsFurther() {
        // Its size on screen goes with its size over the distance.
        double previous = Double.MAX_VALUE;
        for (double d = 0.5; d <= 64.0; d += 0.25) {
            double onScreen = OverheadBubbleRenderer.sizeFactor(d) / d;
            assertTrue(onScreen <= previous * (1.0 + 1e-6), "at " + d);
            previous = onScreen;
        }
        assertEquals(OverheadBubbleRenderer.sizeFactor(2.0) / 2.0, OverheadBubbleRenderer.sizeFactor(5.0) / 5.0, 1e-6);
        assertEquals(1.0f, OverheadBubbleRenderer.sizeFactor(OverheadBubbleRenderer.NEAR), 1e-6);
        // Still readable at the default reach: more than half its size up close.
        double near = OverheadBubbleRenderer.sizeFactor(OverheadBubbleRenderer.NEAR) / OverheadBubbleRenderer.NEAR;
        assertTrue(OverheadBubbleRenderer.sizeFactor(24.0) / 24.0 > 0.5 * near);
    }
}
