package net.alpaka.addons.features.deathrecap;

import net.alpaka.addons.utils.SkyblockUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Hypixel's death lines, as the Mac's game logs had them in December 2026 (the dungeon forms as
 * SkyHanni's tests list them, one of them also seen relayed in guild chat).
 */
class DeathLineTest {

    @Test
    void killedByAMob() {
        DeathLine line = DeathLine.parse(" ☠ You were killed by Glacite Mutt.");
        assertEquals("Glacite Mutt", line.killer());
        assertEquals("Killed by Glacite Mutt", line.title());
        assertEquals("Killed by ", line.titleLead());
        assertFalse(line.ghost());
    }

    @Test
    void killersWithSeveralWordsAndMarks() {
        assertEquals("Smoldering Blaze", DeathLine.parse(" ☠ You were killed by Smoldering Blaze.").killer());
        assertEquals("Stalwart Gaia Construct", DeathLine.parse(" ☠ You were killed by Stalwart Gaia Construct.").killer());
        assertEquals("Arachne's Brood", DeathLine.parse(" ☠ You were killed by Arachne's Brood.").killer());
        assertEquals("Inferno Demonlord IV", DeathLine.parse(" ☠ You were killed by Inferno Demonlord IV.").killer());
    }

    @Test
    void theEnvironment() {
        DeathLine froze = DeathLine.parse(" ☠ You froze to death.");
        assertNull(froze.killer());
        assertEquals("Froze to death", froze.title());
        assertEquals("Froze to death", froze.titleLead());
        assertEquals("Fell into the void", DeathLine.parse(" ☠ You fell into the void.").title());
        assertEquals("Burned to death", DeathLine.parse(" ☠ You burned to death.").title());
        assertEquals("Suffocated", DeathLine.parse(" ☠ You suffocated.").title());
        assertEquals("Drowned", DeathLine.parse(" ☠ You drowned.").title());
        assertEquals("Fainted from pressure", DeathLine.parse(" ☠ You fainted from pressure.").title());
    }

    @Test
    void otherVerbsWithAKiller() {
        DeathLine digested = DeathLine.parse(" ☠ You were digested by Hellwisp.");
        assertEquals("Hellwisp", digested.killer());
        assertEquals("Digested by Hellwisp", digested.title());
        DeathLine pushed = DeathLine.parse(" ☠ You fell to your death with help from Someone.");
        assertEquals("Someone", pushed.killer());
        assertEquals("Fell to your death with help from ", pushed.titleLead());
    }

    @Test
    void dungeonGhosts() {
        DeathLine mob = DeathLine.parse(" ☠ You died to a mob and became a ghost.");
        assertTrue(mob.ghost());
        assertEquals("Died to a mob", mob.title());
        assertNull(mob.killer());

        DeathLine killed = DeathLine.parse(" ☠ You were killed by Zombie Grunt and became a ghost.");
        assertTrue(killed.ghost());
        assertEquals("Zombie Grunt", killed.killer());

        assertEquals("Crushed", DeathLine.parse(" ☠ You were crushed and became a ghost.").title());
        assertEquals("Suffocated", DeathLine.parse(" ☠ You suffocated and became a ghost.").title());
        assertEquals("Fell into a deep hole", DeathLine.parse(" ☠ You fell into a deep hole and became a ghost.").title());
        assertEquals("Died to a trap", DeathLine.parse(" ☠ You died to a trap and became a ghost.").title());
        assertEquals("Died", DeathLine.parse(" ☠ You died and became a ghost.").title());
        assertEquals("Burnt to death", DeathLine.parse(" ☠ You burnt to death and became a ghost.").title());
    }

    @Test
    void withHypixelsFormattingStripped() {
        String plain = SkyblockUtils.cleanColor("§c ☠ §r§7You were killed by §r§4Murderlover§r§7§r§7.");
        assertEquals("Murderlover", DeathLine.parse(plain).killer());
    }

    @Test
    void aChatStackingCountIsNotPartOfIt() {
        DeathLine line = DeathLine.parse(" ☠ You were killed by Littlefoot. (x2)");
        assertEquals("Littlefoot", line.killer());
    }

    @Test
    void otherPlayersDeathsAreNotOurs() {
        assertNull(DeathLine.parse(" ☠ k3nato was killed by Bladesoul."));
        assertNull(DeathLine.parse(" ☠ Cn_dle fell into the void."));
        assertNull(DeathLine.parse(" ☠ MarcDerTechniker froze to death."));
        assertNull(DeathLine.parse(" ☠ Someone died to a mob and became a ghost."));
        assertNull(DeathLine.parse(SkyblockUtils.cleanColor("§c ☠ §r§7§r§bDungeonNon§7 was killed by Ghost§r§7§r§7.")));
    }

    @Test
    void chatWithASkullIsNoDeath() {
        assertNull(DeathLine.parse("[534] ☠ [MVP+] GlowHatesMarina: ty!"));
        assertNull(DeathLine.parse("SLAYER BOSS! The ☠ Packmaster Soul spawned!"));
        assertNull(DeathLine.parse("Guild > [MVP+] FreakyFemboyMage [Lime]: Party > [MVP+] FreakyFemboyMage: "
                + "Phoenix Procced! (1/3) ☠ You died to a mob and became a ghost. double lightning???"));
        assertNull(DeathLine.parse("You died and your piggy bank cracked!"));
        assertNull(DeathLine.parse(" ☠ You: hello"));
        assertNull(DeathLine.parse(null));
    }

    @Test
    void theKillersColorFromTheComponent() {
        Component line = Component.literal(" ☠ ").withStyle(ChatFormatting.RED)
                .append(Component.literal("You were killed by ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal("Murderlover").withStyle(ChatFormatting.DARK_RED))
                .append(Component.literal(".").withStyle(ChatFormatting.GRAY));
        assertEquals(TextColor.DARK_RED.getValue(), KillerColor.of(line, "Murderlover"));
    }

    @Test
    void theKillersColorFromLegacyCodes() {
        Component line = Component.literal("§c ☠ §r§7You were killed by §r§5Star Sentry§r§7§r§7.");
        assertEquals(TextColor.DARK_PURPLE.getValue(), KillerColor.of(line, "Star Sentry"));
        Component plain = Component.literal("§c ☠ §r§7You were killed by Glacite Mutt§r§7.");
        assertEquals(TextColor.GRAY.getValue(), KillerColor.of(plain, "Glacite Mutt"));
        assertNull(KillerColor.of(Component.literal(" ☠ You froze to death."), "Glacite Mutt"));
    }
}
