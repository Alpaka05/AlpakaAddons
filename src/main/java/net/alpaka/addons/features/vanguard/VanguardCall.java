package net.alpaka.addons.features.vanguard;

import java.util.List;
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

        /** The command, without its slash, that calls out a Vanguard in this channel. */
        public String callOut() {
            return chatCommand + " vang";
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
     * An answer to a call: "inv", "me", "invite me pls". It is typed in a hurry, so stretched letters
     * and the usual slips ("inmvvv", "mer") count as well.
     */
    private static final Pattern REPLY = Pattern.compile(
            "(?:inm?v+(?:ite)?(?:\\s+me+)?|me+r?(?:\\s+(?:inv+|too))?)(?:\\s+(?:pls+|plz|please))?[!.?]*",
            Pattern.CASE_INSENSITIVE);

    /** A name the party can be asked to invite. A Discord name need not be one. */
    private static final Pattern PLAYER = Pattern.compile("[A-Za-z0-9_]{1,16}");

    /**
     * What the bridge bot writes for somebody on Discord: {@code Name: vang}, or {@code Name⇾Other: vang}
     * for a reply, where the first of the two wrote it. A Discord name may have spaces and any letters.
     */
    private static final Pattern RELAY = Pattern.compile("^(?<author>[^:⇾]{1,32})(?:⇾[^:]*)?: (?<text>.+)$");

    /** The mineshaft type at the end of the sidebar's date line: {@code 12/28/26 m88AP FAIR_1}. */
    private static final Pattern VANGUARD_SHAFT = Pattern.compile("^\\d+/\\d+/\\d+ +(?<server>\\w+) +FAIR_\\w+$");

    /** The date line on any Hypixel server. It names the server, and in a mineshaft its type. */
    private static final Pattern SERVER_LINE = Pattern.compile("^\\d+/\\d+/\\d+ +\\w+.*$");

    /** Whether the sidebar, color codes stripped, is that of a Vanguard mineshaft. */
    static boolean inVanguardShaft(List<String> sidebar) {
        return vanguardShaft(sidebar) != null;
    }

    /** The server of the Vanguard mineshaft the sidebar names, or null when it names none. */
    static String vanguardShaft(List<String> sidebar) {
        for (String line : sidebar) {
            Matcher matcher = VANGUARD_SHAFT.matcher(line.trim());
            if (matcher.matches()) return matcher.group("server");
        }
        return null;
    }

    /** Whether the sidebar names the server yet, which it does not for a moment after a warp. */
    static boolean namesServer(List<String> sidebar) {
        for (String line : sidebar) {
            if (SERVER_LINE.matcher(line.trim()).matches()) return true;
        }
        return false;
    }

    /**
     * The call in a chat line, or null when the line is none.
     *
     * @param bridgeBot the guild's Discord bridge bot, or empty or null when none is set. A call it relays is the
     *                  Discord author's, and an "inv" in guild chat reaches them through it. What it says itself,
     *                  like the answer to a bot command, is no call.
     */
    public static VanguardCall parse(String line, String bridgeBot) {
        return read(line, bridgeBot, CALL);
    }

    /** Somebody answering a call in a chat line, with the channel they answered in, or null when the line is no answer. */
    static VanguardCall parseReply(String line, String bridgeBot) {
        VanguardCall reply = read(line, bridgeBot, REPLY);
        return reply != null && PLAYER.matcher(reply.sender()).matches() ? reply : null;
    }

    private static VanguardCall read(String line, String bridgeBot, Pattern what) {
        if (line == null) return null;
        Matcher matcher = LINE.matcher(line.trim());
        if (!matcher.matches()) return null;
        Channel channel = matcher.group("channel").equals("Guild") ? Channel.GUILD : Channel.PARTY;
        String sender = matcher.group("sender");
        String text = matcher.group("text").trim();
        if (bridgeBot != null && sender.equalsIgnoreCase(bridgeBot.trim())) {
            Matcher relay = RELAY.matcher(text);
            if (channel != Channel.GUILD || !relay.matches()) return null;
            sender = relay.group("author").trim();
            text = relay.group("text").trim();
            if (sender.isEmpty()) return null;
        }
        return what.matcher(text).matches() ? new VanguardCall(channel, sender) : null;
    }
}
