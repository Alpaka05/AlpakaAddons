package net.alpaka.addons.features.chat;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.StringDecomposer;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a Hypixel chat line for Overhead Chat Bubbles: who said it, in which chat, and what they
 * said, with Hypixel's colors kept.
 *
 * Hypixel writes a line with its color codes inside the text, and puts in front of the name
 * whatever the player has on: the SkyBlock level, an emblem, the Ironman or Stranded mark, a rank,
 * and behind it, in guild chat, the guild rank. As the lines arrive today:
 *
 * <pre>
 *   [613] ⚛ §b[MVP§0+§b] Name§f: hello              public chat, an emblem
 *   [202] ▒ ♲ [VIP] Name: hello                     an emblem and the Ironman mark
 *   [32] §7Name§7: hello                            no rank: name and text in gray
 *   Party > ♲ [MVP+] Name: hello
 *   §2Guild > §a[VIP] Name §e[Helper]§f: hello
 *   §bName§f§r§f: hello                             a lobby, outside SkyBlock
 * </pre>
 *
 * The emblem may be a character of Hypixel's own font (U+E000 and up), so any run of characters
 * that is not a name, a bracket or a colon counts as one. What NPCs, bosses and statues say has the
 * same shape behind a tag of theirs ({@code [NPC] Kat:}, {@code [BOSS] Maxor:}) and is kept out;
 * a mod's tag ({@code [SkyOcean] Version:}) has small letters, which no rank has. The feature only
 * shows a bubble over a player standing in the world under the name read here, which keeps
 * anything else that merely looks like a chat line ("Goal: ...") from getting one.
 *
 * Private messages, the Party Finder's notices and Hypixel's own lines are not chat a player said
 * out loud, and are not read.
 */
public final class OverheadChatLine {

    /** Who said what, in which chat; {@code start} is where the message begins in the line without its color codes. */
    public record Said(String sender, ChatTab channel, int start) {}

    private static final Pattern LINE = Pattern.compile(
            "^\\s*(?:(Party|Guild|Officer|Co-op) > )?"
                    // the SkyBlock level
                    + "(?:\\[\\d{1,4}\\]\\s+)?"
                    // emblems and the Ironman and Stranded marks, any number of them
                    + "(?:[^\\[\\]\\sA-Za-z0-9_:]+\\s+)*"
                    // a rank: capitals, plus signs or Hypixel's staff mark, never a speaker's tag
                    + "(?:\\[(?!(?:NPC|BOSS|STATUE|CROWD|SKULL)\\])[^\\]a-z\\s]{1,20}\\]\\s+)?"
                    + "([A-Za-z0-9_]{1,16})"
                    // the guild rank
                    + "(?:\\s+\\[[^\\]]{1,32}\\])?"
                    + ": ");

    private OverheadChatLine() {}

    /**
     * Who said a line, or null when no player said it out loud.
     *
     * @param plain the line without its color codes, as {@link #plain(String)} makes it
     */
    public static Said read(String plain) {
        Matcher m = LINE.matcher(plain);
        if (!m.find()) return null;
        int start = m.end();
        if (plain.substring(start).isBlank()) return null;
        String channel = m.group(1);
        ChatTab tab = channel == null ? ChatTab.ALL : switch (channel) {
            case "Party" -> ChatTab.PARTY;
            case "Guild", "Officer" -> ChatTab.GUILD;
            default -> ChatTab.COOP;
        };
        return new Said(m.group(2), tab, start);
    }

    /**
     * A line without its color codes. Nothing is trimmed, so {@link Said#start} stays a place in it.
     * As Minecraft draws text, a section sign hides the character after it, code or not.
     */
    public static String plain(String raw) {
        if (raw.indexOf('§') < 0) return raw;
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '§') {
                i++;
                continue;
            }
            out.append(c);
        }
        return out.toString();
    }

    /** Where the {@code plainIndex}-th character of {@link #plain(String)} is in the line with its codes. */
    static int rawIndex(String raw, int plainIndex) {
        int seen = 0;
        for (int i = 0; i < raw.length(); i++) {
            if (raw.charAt(i) == '§') {
                i++;
                continue;
            }
            if (seen == plainIndex) return i;
            seen++;
        }
        return raw.length();
    }

    /**
     * What was said: the line from {@code plainStart} on, with its color codes turned into styles.
     * A code Hypixel put before the colon colors the words after it too ("§7Name§7: hi" is gray all
     * through), and the bubble wraps the text into lines, which would lose a code left in the text
     * on every line but the one it stands on.
     */
    public static Component message(Component line, int plainStart) {
        int cut = rawIndex(line.getString(), plainStart);
        MutableComponent out = Component.empty();
        StringBuilder run = new StringBuilder();
        Style[] runStyle = {null};
        int[] at = {0};
        line.visit((style, text) -> {
            int from = at[0];
            at[0] = from + text.length();
            if (at[0] <= cut) return Optional.empty();
            StringDecomposer.iterateFormatted(text, style, (index, charStyle, codepoint) -> {
                if (from + index < cut) return true;
                if (runStyle[0] != null && !charStyle.equals(runStyle[0])) {
                    out.append(Component.literal(run.toString()).setStyle(runStyle[0]));
                    run.setLength(0);
                }
                runStyle[0] = charStyle;
                run.appendCodePoint(codepoint);
                return true;
            });
            return Optional.empty();
        }, Style.EMPTY);
        if (!run.isEmpty()) out.append(Component.literal(run.toString()).setStyle(runStyle[0]));
        return out;
    }
}
