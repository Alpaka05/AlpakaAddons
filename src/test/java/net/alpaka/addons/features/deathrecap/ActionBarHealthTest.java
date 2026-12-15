package net.alpaka.addons.features.deathrecap;

import net.alpaka.addons.utils.SkyblockUtils;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** SkyBlock action bars as Hypixel sends them (the lines SkyHanni's tests hold). */
class ActionBarHealthTest {

    private static ActionBarHealth read(String raw) {
        return ActionBarHealth.parse(SkyblockUtils.cleanColor(raw));
    }

    @Test
    void healthAboveTheMaximumInGold() {
        ActionBarHealth health = read("§66,171/4,422❤  §6§l10ᝐ§r     §a1,295§a❈ Defense     §b525/1,355✎ §3400ʬ");
        assertEquals(6171.0f, health.health());
        assertEquals(4422.0f, health.max());
    }

    @Test
    void withAnAbilityInTheMiddle() {
        ActionBarHealth health = read("§63,848/3,473❤     §b-24 Mana (§6Instant Transmission§b)     §b2,507/2,507✎ Mana");
        assertEquals(3848.0f, health.health());
        assertEquals(3473.0f, health.max());
    }

    @Test
    void behindAnotherCode() {
        ActionBarHealth health = read("§7§65,453/5,078❤     §a927§a❈ Defense     §3§lTREASURE: §b79.2m§r");
        assertEquals(5453.0f, health.health());
        assertEquals(5078.0f, health.max());
    }

    @Test
    void lowHealthInRed() {
        ActionBarHealth health = read("§c312/5,000❤     §a1,295§a❈ Defense");
        assertEquals(312.0f, health.health());
        assertEquals(5000.0f, health.max());
    }

    @Test
    void noHealthNoReading() {
        assertNull(read("§b-150 Mana (§6Wither Impact§b)     §b1,016/1,355✎ §3400ʬ"));
        assertNull(read("Dragon HP: §a14,659,354 §c❤"));
        assertNull(read(""));
        assertNull(ActionBarHealth.parse(null));
    }

    @Test
    void numbers() {
        assertEquals(6171.0f, ActionBarHealth.number("6,171"));
        assertEquals(1_200_000.0f, ActionBarHealth.number("1.2M"));
        assertEquals(12_500.0f, ActionBarHealth.number("12.5k"));
        assertEquals(1234.0f, ActionBarHealth.number("1.234"));
    }
}
