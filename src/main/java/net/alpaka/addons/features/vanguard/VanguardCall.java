package net.alpaka.addons.features.vanguard;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Somebody calling out a Vanguard mineshaft in guild or party chat, read from the color-stripped
 * line: who it was, and the channel an answer belongs in.
 *
 * Nearly every call is the bare word "vang", some come with more ("vang join"), so the word counts
 * anywhere in the message, in any case, but only as a word of its own: "vangs" and "Vanguards" are
 * talk and statistics. What else holds the word without being a call are lines other mods write,
 * SkyHanni's "Profit for Vanguard Corpse" above all, which every looter posts a minute later.
 */
public record VanguardCall(Channel channel, String sender) {

    /** Where the call was made, and the command that writes back there. */
    public enum Channel {
        GUILD("gc"),
        PARTY("pc");

        private final String chatCommand;

        Channel(String chatCommand) {
            this.chatCommand = chatCommand;
        }

        /** The command, without its slash, that asks for an invite in this channel. */
        public String askForInvite() {
            return chatCommand + " inv";
        }
    }

    /**
     * An optional SkyBlock level, emblem and rank, the name, an optional emblem and guild rank, then
     * the colon: {@code Guild > ♲ [MVP+] Name [Rank]: vang}. Only the line's own prefix counts, so a
     * player quoting guild chat in another channel does not match.
     */
    private static final Pattern LINE = Pattern.compile(
            "^(?<channel>Guild|Party) > (?:\\[\\d+] )?(?:\\S )?(?:\\[[^\\]]+] )?(?<sender>[A-Za-z0-9_]{1,16})"
                    + "(?: [^\\sA-Za-z0-9_\\[:])?(?: \\[[^\\]]+])?: (?<text>.+)$");

    private static final Pattern WORD = Pattern.compile(
            "(?<![A-Za-z0-9_])vang(?:uard)?(?![A-Za-z0-9_])", Pattern.CASE_INSENSITIVE);

    /** SkyHanni's profit line, and the corpse coordinates mods share with those already inside. */
    private static final Pattern WRITTEN_BY_MOD = Pattern.compile("^\\[SkyHanni] |^x: .*\\(Vanguard Corpse\\)");

    /**
     * The call in a chat line, or null when the line is none.
     *
     * @param bridgeBot the guild's Discord bridge bot, or an empty string. What it posts is written
     *                  on Discord or is an answer to a bot command, and it cannot warp anyone in.
     */
    public static VanguardCall parse(String line, String bridgeBot) {
        if (line == null) return null;
        Matcher matcher = LINE.matcher(line.trim());
        if (!matcher.matches()) return null;
        String text = matcher.group("text");
        if (!WORD.matcher(text).find() || WRITTEN_BY_MOD.matcher(text).find()) return null;
        String sender = matcher.group("sender");
        if (sender.equalsIgnoreCase(bridgeBot.trim())) return null;
        return new VanguardCall(matcher.group("channel").equals("Guild") ? Channel.GUILD : Channel.PARTY, sender);
    }
}
