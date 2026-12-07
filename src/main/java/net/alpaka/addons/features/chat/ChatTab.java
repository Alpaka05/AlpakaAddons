package net.alpaka.addons.features.chat;

import net.alpaka.addons.utils.SkyblockUtils;

import java.util.regex.Pattern;

/**
 * The channels the chat can be narrowed to, and how a Hypixel line is sorted into one.
 *
 * Sorting works on the line as Hypixel sent it, with the color codes stripped, so it does not care
 * what the mod's own formatting later does to the copy that gets drawn - the custom guild tag
 * replaces "Guild >" on screen, but the stored message still starts with it and lands on the guild
 * tab all the same.
 *
 * In three steps. A channel's own prefix decides first: {@code Party > name: msg},
 * {@code Guild > name [Rank]: msg}, {@code Officer > ...}, {@code Co-op > name: msg},
 * {@code From name: msg} / {@code To name: msg} for private messages, with "From stash:" being the
 * one look-alike to keep out, and {@code [NPC] name: msg} for what an NPC says. Then anything a player said in public goes to All, whatever it is
 * about. Only what is left - Hypixel's own notices - is matched against the shapes those notices
 * take: joins, leaves, invites, disbands, the party list, guild promotions and quests. Matching the
 * channel's name anywhere in the line, as this used to, put public chat that merely mentioned
 * "the party" or "my guild" on those tabs.
 */
public enum ChatTab {
    ALL("All"),
    PARTY("Party"),
    GUILD("Guild"),
    COOP("Co-op"),
    PRIVATE("PMs"),
    NPC("NPCs");

    public final String label;

    ChatTab(String label) {
        this.label = label;
    }

    private static final Pattern PRIVATE_CHAT = Pattern.compile("^(?!From stash: )(?:From|To) (?:\\[[^\\]]+\\] )?[^:]{1,40}: ");

    /**
     * A line a player wrote in public: an optional SkyBlock level, an optional emblem, an optional
     * rank, the name, an optional suffix tag, then a colon. Modelled on SkyHanni's generic chat
     * pattern.
     */
    private static final Pattern PLAYER_LINE = Pattern.compile(
            "^(?:\\[\\d+\\] )?(?:\\S )?(?:\\[[^\\]]+\\] )?[A-Za-z0-9_]{1,16}(?: \\[[^\\]]+\\])?: ");

    /** An optional rank and a player name, as notices write a player. */
    private static final String NAME = "(?:\\[[^\\]]+\\] )?[A-Za-z0-9_]{1,16}";

    /** Hypixel's party notices. */
    private static final Pattern PARTY_NOTICE = Pattern.compile(
            "^(?:" + NAME + " (?:joined|has left|has been removed from|has disbanded) the party"
                    + "|" + NAME + " invited " + NAME + " to the party"
                    + "|" + NAME + " has invited you to join their party"
                    + "|The party (?:was|has been) (?:disbanded|transferred)"
                    + "|The party leader"
                    + "|You (?:left|have been kicked from|have been removed from) the party"
                    + "|You have joined " + NAME + "'s? party"
                    + "|You are not (?:currently )?in a party"
                    + "|Party (?:Leader|Moderators|Members|Finder)"
                    + ")");

    /** Hypixel's guild notices. */
    private static final Pattern GUILD_NOTICE = Pattern.compile(
            "^(?:" + NAME + " (?:joined|left) the guild"
                    + "|" + NAME + " was (?:promoted|demoted) from"
                    + "|" + NAME + " was kicked from the guild"
                    + "|" + NAME + " has (?:invited you to join their|requested to join your) guild"
                    + "|The guild has (?:completed|reached|been)"
                    + "|You (?:left|have joined|have been kicked from) the guild"
                    + "|Guild (?:Name|MOTD|Level|Quest|Experience)"
                    + ")");

    /**
     * A party invite waiting for the player: shown on every tab while it can still be accepted.
     * Anchored, so a player who pastes an invite into guild or party chat does not get that line
     * onto every tab as well.
     */
    private static final Pattern PARTY_INVITE = Pattern.compile("^" + NAME + " has invited you to join their party");

    /** The tab a color-stripped, trimmed message belongs on besides All. Never returns null; a line nobody claims is ALL. */
    public static ChatTab classify(String text) {
        text = withoutLeadingRule(text);
        if (text.isEmpty()) return ALL;
        char c0 = text.charAt(0);
        if (c0 == 'P' && (text.startsWith("Party > ") || text.startsWith("Party Finder > "))) return PARTY;
        if ((c0 == 'G' && text.startsWith("Guild > ")) || (c0 == 'O' && text.startsWith("Officer > "))) return GUILD;
        if (c0 == 'C' && text.startsWith("Co-op > ")) return COOP;
        if ((c0 == 'F' && text.startsWith("From ") && !text.startsWith("From stash: "))
                || (c0 == 'T' && text.startsWith("To "))) {
            if (text.indexOf(": ") > 0 && PRIVATE_CHAT.matcher(text).find()) return PRIVATE;
        }
        // Before the player line, which "[NPC] name:" would pass for with [NPC] as the rank.
        if (c0 == '[' && text.startsWith("[NPC] ")) return NPC;
        if (text.indexOf(": ") > 0 && PLAYER_LINE.matcher(text).find()) return ALL;
        if ((text.contains("party") || text.startsWith("Party ")) && PARTY_NOTICE.matcher(text).find()) return PARTY;
        if ((text.contains("guild") || text.contains("promoted") || text.contains("demoted") || text.startsWith("Guild "))
                && GUILD_NOTICE.matcher(text).find()) return GUILD;
        return ALL;
    }

    /** Whether a line must stay visible on every tab: an invite the player has to answer. */
    public static boolean isUrgent(String text) {
        if (!text.contains(" has invited you to join their party")) return false;
        return PARTY_INVITE.matcher(withoutLeadingRule(text)).find();
    }

    /** Strips a leading boxed-notice rule ({@code ^[-▬]{10,}\s*}) so anchored patterns see the notice. */
    private static String withoutLeadingRule(String text) {
        if (text.isEmpty() || (text.charAt(0) != '-' && text.charAt(0) != '▬')) return text;
        int len = text.length();
        int i = 0;
        while (i < len && (text.charAt(i) == '-' || text.charAt(i) == '▬')) i++;
        if (i < 10) return text;
        while (i < len && SkyblockUtils.isRegexSpace(text.charAt(i))) i++;
        return text.substring(i);
    }

    static String strip(String raw) {
        int first = raw.indexOf('§');
        if (first < 0) return raw.trim();
        int len = raw.length();
        StringBuilder out = new StringBuilder(len);
        out.append(raw, 0, first);
        int i = first;
        while (i < len) {
            char c = raw.charAt(i);
            if (c == '§' && i + 1 < len && SkyblockUtils.isFormatCode(raw.charAt(i + 1))) {
                i += 2;
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString().trim();
    }
}
