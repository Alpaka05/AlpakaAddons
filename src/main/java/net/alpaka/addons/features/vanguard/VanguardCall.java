package net.alpaka.addons.features.vanguard;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Somebody calling out a Vanguard mineshaft in guild or party chat, read from the color-stripped
 * line: who it was, and the channel an answer belongs in.
 *
 * Match the whole message so conversations and loot reports mentioning a Vanguard stay quiet.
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

    private static final Pattern CALL = Pattern.compile(
            "(?:(?:i\\s+)?(?:found|got|entered)\\s+(?:a\\s+)?)?"
                    + "vang(?:uard)?(?:\\s+mineshaft)?(?:\\s+join)?[!.]*",
            Pattern.CASE_INSENSITIVE);

    /**
     * The call in a chat line, or null when the line is none.
     *
     * @param bridgeBot the guild's Discord bridge bot, or empty or null when none is set. What it posts is written
     *                  on Discord or is an answer to a bot command, and it cannot warp anyone in.
     */
    public static VanguardCall parse(String line, String bridgeBot) {
        if (line == null) return null;
        Matcher matcher = LINE.matcher(line.trim());
        if (!matcher.matches()) return null;
        if (!CALL.matcher(matcher.group("text").trim()).matches()) return null;
        String sender = matcher.group("sender");
        if (bridgeBot != null && sender.equalsIgnoreCase(bridgeBot.trim())) return null;
        return new VanguardCall(matcher.group("channel").equals("Guild") ? Channel.GUILD : Channel.PARTY, sender);
    }
}
