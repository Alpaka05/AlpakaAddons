package net.alpaka.addons.features.hitmarker;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which right-click abilities deal damage, read from item lore with the colors removed. The ability
 * headers are as Hypixel writes them today ("⦾ Ability: Attunement RIGHT CLICK" and "Ability:
 * Burning Vengeance ﬗ", from a fight log on Hypixel) and as older items and the SkyBlock test server
 * write them ("Ability: Dragon Rage  RIGHT CLICK"). The descriptions are the items' texts, wrapped
 * the way Hypixel wraps lore; the ones marked as made up only test a rule.
 */
class AbilityLoreTest {

    /** A Hyperion with its three scrolls, as Hypixel wraps the lore. */
    private static final List<String> HYPERION = List.of(
            "Gear Score: 615",
            "Damage: +260",
            "Strength: +150",
            "Ferocity: +30",
            "Intelligence: +350",
            "",
            "Deals +50% damage to ☠ Wither mobs.",
            "Grants +1 ❁ Damage and +2 ✎",
            "Intelligence per Catacombs level.",
            "",
            "Scroll Abilities:",
            "⦾ Ability: Wither Impact RIGHT CLICK",
            "Teleport 10 blocks ahead of you.",
            "Then implode dealing 10,000",
            "damage to nearby enemies. Also",
            "applies the wither shield scroll",
            "ability reducing damage taken and",
            "granting an absorption shield for 5",
            "seconds.",
            "Mana Cost: 150",
            "",
            "This item can be reforged!",
            "LEGENDARY DUNGEON SWORD");

    /** The same sword without scrolls (from SkyHanni's tests): only stats and a passive line. */
    private static final List<String> HYPERION_NO_SCROLLS = List.of(
            "Gear Score: 615",
            "Damage: +260",
            "Strength: +150",
            "Ferocity: +30",
            "Intelligence: +350",
            "Gemstones: [✎] [⚔]",
            "",
            "Deals +50% damage to ☠ Wither mobs.",
            "Grants +1 ❁ Damage and +2 ✎",
            "Intelligence per Catacombs level.",
            "",
            "Right-click to use your class ability!",
            "",
            "This item can be reforged!",
            "❣ Requires The Catacombs Floor VII Completion.",
            "LEGENDARY DUNGEON SWORD");

    private static final List<String> ASPECT_OF_THE_VOID = List.of(
            "Damage: +120",
            "Strength: +100",
            "",
            "⦾ Ability: Instant Transmission RIGHT CLICK",
            "Teleport 12 blocks ahead of you and",
            "gain +50 ✦ Speed for 3 seconds.",
            "Mana Cost: 45",
            "",
            "⦾ Ability: Ether Transmission SNEAK RIGHT CLICK",
            "Teleport to your targeted block up",
            "to 61 blocks away.",
            "Soulflow Cost: 1",
            "Mana Cost: 180",
            "Cooldown: 1s",
            "",
            "EPIC SWORD");

    /**
     * The Blaze slayer daggers: a right-click that only switches the attunement, then a passive. The
     * headers, "Attuned: Ashen" and the last description line are from the fight log.
     */
    private static final List<String> PYROCHAOS_DAGGER = List.of(
            "Damage: +200",
            "Strength: +100",
            "",
            "⦾ Ability: Attunement RIGHT CLICK",
            "Switch the dagger's attunement",
            "between Ashen and Auric.",
            "Attuned: Ashen",
            "",
            "Ability: Burning Vengeance ﬗ",
            "Every 5 hits deal true damage to the",
            "enemy, and every player that",
            "has switched attunement.",
            "",
            "LEGENDARY DAGGER");

    @Test
    void witherImpactDealsDamage() {
        assertTrue(AbilityLore.dealsDamageOnRightClick(HYPERION));
    }

    @Test
    void statsAndPassiveLinesSayNothingAboutAClick() {
        assertFalse(AbilityLore.dealsDamageOnRightClick(HYPERION_NO_SCROLLS));
    }

    @Test
    void teleportsDealNoDamage() {
        assertFalse(AbilityLore.dealsDamageOnRightClick(ASPECT_OF_THE_VOID));
    }

    @Test
    void aPassiveAbilityBelowARightClickOneDoesNotCount() {
        assertFalse(AbilityLore.dealsDamageOnRightClick(PYROCHAOS_DAGGER));
    }

    @Test
    void protectionAloneIsNoDamage() {
        assertFalse(AbilityLore.dealsDamageOnRightClick(List.of(
                "⦾ Ability: Wither Shield RIGHT CLICK",
                "Reduces damage taken by 10% for 5",
                "seconds. Also grants an absorption",
                "shield which gives 150% of your",
                "Critical Damage as health.",
                "Mana Cost: 150")));
        // Even with "damage taken" broken over two lines (made up).
        assertFalse(AbilityLore.dealsDamageOnRightClick(List.of(
                "⦾ Ability: Guard RIGHT CLICK",
                "Halves the damage",
                "taken for 5 seconds.",
                "Cooldown: 20s")));
    }

    @Test
    void theOlderHeaderCountsToo() {
        assertTrue(AbilityLore.dealsDamageOnRightClick(List.of(
                "Ability: Dragon Rage  RIGHT CLICK",
                "All Monsters in front of you take 12,000 damage. Hit monsters take large knockback.",
                "Mana Cost: 100")));
    }

    @Test
    void anAbilityAtTheVeryEndIsRead() {
        // Made up: lore that ends right after the description.
        assertTrue(AbilityLore.dealsDamageOnRightClick(List.of(
                "⦾ Ability: Spirit Bomb RIGHT CLICK",
                "Damages enemies near your cursor.")));
    }

    @Test
    void otherClicksDoNotCount() {
        // Made up: a left-click ability, which the player's swing already covers or not.
        assertFalse(AbilityLore.dealsDamageOnRightClick(List.of(
                "⦾ Ability: Shockwave LEFT CLICK",
                "Deals 20,000 damage to enemies in a line.",
                "Mana Cost: 50")));
        assertFalse(AbilityLore.dealsDamageOnRightClick(List.of()));
    }
}
