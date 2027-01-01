package net.alpaka.addons.features.hitmarker;

import java.util.List;
import java.util.Locale;

/**
 * Whether an item's lore names a right-click ability that deals damage, so that only such a click
 * makes the damage numbers that follow count as hits.
 *
 * Hypixel writes an ability as a header, "⦾ Ability: Attunement RIGHT CLICK" in today's lore and
 * "Ability: Wither Impact  RIGHT CLICK" in older items, followed by its description up to an empty
 * line, its costs, or the next ability. Only the description of a right-click ability is read: the
 * stat lines at the top ("Damage: +260") and passive abilities below ("Ability: Burning Vengeance"
 * on the Blaze daggers, whose text speaks of dealt damage) say nothing about what a click does.
 * Abilities that only protect ("reducing damage taken") do not count either: an Aspect of the Void
 * or a Wither Shield click must not turn a teammate's hits into the player's.
 */
final class AbilityLore {

    private AbilityLore() {
    }

    /** Whether these lore lines, colors removed, describe a right-click ability that deals damage. */
    static boolean dealsDamageOnRightClick(List<String> lines) {
        // The description of the right-click ability being read, or null outside one. Its lines are
        // joined before they are judged, since "damage taken" can be broken over two lines.
        StringBuilder description = null;
        for (String raw : lines) {
            String line = raw.strip();
            boolean header = line.contains("Ability:");
            boolean end = header || line.isEmpty() || line.startsWith("Mana Cost:") || line.startsWith("Cooldown:")
                    || line.startsWith("Soulflow Cost:") || line.startsWith("Health Cost:");
            if (end && description != null) {
                if (dealsDamage(description)) return true;
                description = null;
            }
            if (header) {
                if (line.contains("RIGHT CLICK")) description = new StringBuilder();
            } else if (!end && description != null) {
                description.append(line).append(' ');
            }
        }
        return description != null && dealsDamage(description);
    }

    /**
     * "dealing 10,000 damage", "damaging up to 3 of your foes", but not "reducing damage taken", and
     * not the Critical Damage stat a shield is measured in.
     */
    private static boolean dealsDamage(CharSequence description) {
        String text = description.toString().toLowerCase(Locale.ROOT)
                .replace("damage taken", "")
                .replace("damage reduction", "")
                .replace("damage you take", "")
                .replace("critical damage", "")
                .replace("crit damage", "");
        return text.contains("damag");
    }
}
