package net.alpaka.addons.features.deathrecap;

import net.alpaka.addons.utils.SkyblockUtils;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** SkyBlock name tags as Hypixel draws them over mobs (lines from the mod's and SkyHanni's tests). */
class MobNameTagTest {

    @Test
    void levelNameAndHealth() {
        assertEquals("Pack Enforcer", MobNameTag.name("[Lv88] Pack Enforcer 50k/500k❤"));
        assertEquals("Graveyard Zombie", MobNameTag.name("[Lv1]  Graveyard Zombie 100/100❤"));
        assertEquals("Crypt Ghoul", MobNameTag.name("[Lv30]  Crypt Ghoul 2,000/2,000❤"));
    }

    @Test
    void marksInFrontAreDropped() {
        assertEquals("Voidgloom Seraph IV", MobNameTag.name("[Lv655] ☠ Voidgloom Seraph IV 143.2M/210M❤"));
        assertEquals("Packmaster Soul", MobNameTag.name("[Lv487]  ☠ Packmaster Soul 28.4M/40M❤"));
        assertEquals("Revenant Horror IV", MobNameTag.name("☠ Revenant Horror IV 1.5M❤"));
        assertEquals("Zombie Commander", MobNameTag.name("✯ Zombie Commander 1.2M❤"));
    }

    @Test
    void marksAfterTheHealth() {
        assertEquals("Bloodfiend III", MobNameTag.name("Bloodfiend III 312/1,800❤ ҉"));
    }

    @Test
    void fromTheColoredTag() {
        assertEquals("Blaze", MobNameTag.name(SkyblockUtils.cleanColor("§8[§7Lv15§8] §cBlaze §a1,234§f/§a1,234§c❤")));
    }

    @Test
    void aDyingMobIsLeftOut() {
        assertNull(MobNameTag.name("[Lv88] Pack Enforcer 0/500k❤"));
        assertNull(MobNameTag.name("✯ Zombie Commander 0❤"));
    }

    @Test
    void noHealthNoMob() {
        assertNull(MobNameTag.name("[MVP+] Alpakaa"));
        assertNull(MobNameTag.name("[Lv100] Silverfish"));
        assertNull(MobNameTag.name("Spawned by: Alpakaa"));
        assertNull(MobNameTag.name("CLICK"));
        assertNull(MobNameTag.name("Dragon HP: 14,659,354 ❤"));
        assertNull(MobNameTag.name(null));
    }
}
