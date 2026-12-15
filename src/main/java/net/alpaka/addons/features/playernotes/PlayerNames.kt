package net.alpaka.addons.features.playernotes

import java.util.Locale
import java.util.UUID

/**
 * Player names in the places Hypixel writes them, read from plain text (color codes taken out).
 *
 * The lines carry a lot around a name: a SkyBlock level ("[287]"), an emblem ("❤", "♲", "ᛝ"), a
 * rank ("[MVP+]"), a guild tag or guild rank behind it ("[Lemon]"), a channel in front ("Party >").
 * Every reader here takes them off and gives the name alone, or null when the line names no player.
 * The examples in the comments are real lines from the game's logs (December 2026).
 */
object PlayerNames {
    private val NAME = Regex("[A-Za-z0-9_]{1,16}")

    /** "[287] " in front of a name: the SkyBlock level. */
    private const val LEVEL = "(?:\\[\\d{1,4}\\] )?"
    /** An emblem after the level: one to three symbols that are no letter, digit or bracket. */
    private const val EMBLEM = "(?:[^A-Za-z0-9_\\s\\[\\]:]{1,3} )?"
    /** "[MVP+] ", "[YOUTUBE] " or "[ADMIN] " in front of a name. */
    private const val RANK = "(?:\\[[^\\]]{1,20}\\] )?"
    /** "[Lemon]" or "[ELITE]" behind a name: a guild rank, or a guild's tag in a lobby. */
    private const val TAG = "(?: \\[[^\\]]{1,20}\\])?"

    /**
     * Who wrote a chat line:
     * "[178] ❤ [MVP+] SeraphinaHoly: come", "[2] Ari_58_: Why are you helping me?",
     * "Party > [MVP++] FP5DROP: !warp", "Guild > [MVP+] OhSoaki [Lemon]: whats the name",
     * "From [MVP+] its_Eleminator: overflux 9m haha", "To [MVP+] its_Eleminator: ja".
     */
    private val CHAT_SENDER = Regex(
        "^(?:(?:Party|Guild|Officer|Co-op) > |(?:From|To) )?$LEVEL$EMBLEM$RANK([A-Za-z0-9_]{1,16})$TAG: ")

    /**
     * Someone joining the party, or the party joined:
     * "[MVP++] FP5DROP joined the party.", "DctrBean joined the party.",
     * "Party Finder > Tigerente10 joined the dungeon group! (Tank Level 28)",
     * "Party Finder > GhostsTM joined the group! (Combat Level 30)",
     * "You have joined [MVP+] Spacy_v2's party!", "You'll be partying with: [VIP] FungalBeatle550, [MVP+] Throwpo".
     */
    private val JOINED_PARTY = Regex("^$RANK([A-Za-z0-9_]{1,16}) joined the party\\.$")
    private val JOINED_FINDER = Regex("^Party Finder > $RANK([A-Za-z0-9_]{1,16}) joined the (?:dungeon )?group! \\(.*\\)$")
    private val YOU_JOINED = Regex("^You have joined $RANK([A-Za-z0-9_]{1,16})'s? party!$")
    private val PARTYING_WITH = Regex("^You'll be partying with: (.+)$")

    /** "Prinses's Party": a group's item in the Party Finder. */
    private val PARTY_ITEM = Regex("^$RANK([A-Za-z0-9_]{1,16})'s? Party$")

    /** " Prinses: Archer (37)": a member line of a Party Finder group, under "Members:". */
    private val FINDER_MEMBER = Regex("^\\s+$RANK([A-Za-z0-9_]{1,16}): \\S.*$")

    /**
     * A player row of the tab list: "[400] HiZe_ ▒", "[42] VoidW_", "[MVP+] Alpakaa" in a lobby,
     * "[MVP+] Name (Mage 40)" in a dungeon's party. The name has to end the row or be followed by a
     * space: "Bank: 1.2B" and the other widget rows have a colon there.
     */
    private val TAB_ROW = Regex("^\\s*$LEVEL$EMBLEM$RANK([A-Za-z0-9_]{1,16})(?: .*)?$")

    /** Hypixel's "Click here to view Throwpo's profile", over a name in the friend list and some chat. */
    private val PROFILE_HOVER = Regex("Click here to view ([A-Za-z0-9_]{1,16})'s profile")
    private val SOCIAL_OPTIONS = Regex("^/socialoptions ([A-Za-z0-9_]{1,16})$")
    private val VIEW_PROFILE = Regex("^/viewprofile (\\S+)$")

    @JvmStatic
    fun isName(text: String?): Boolean = text != null && NAME.matches(text)

    /** The key a name is looked up by: Minecraft names are unique whatever their case. */
    @JvmStatic
    fun key(name: String): String = name.lowercase(Locale.ROOT)

    /** "[MVP+] Name" or "Name" as the bare name, or null for something that is no name. */
    @JvmStatic
    fun stripRank(text: String): String? {
        val trimmed = text.trim().replaceFirst(Regex("^\\[[^\\]]{1,20}\\] "), "")
        return trimmed.takeIf { isName(it) }
    }

    /** The player who wrote a chat line, or null for a line no player wrote. */
    @JvmStatic
    fun chatSender(line: String): String? {
        val text = line.trim()
        if (text.startsWith("[NPC] ") || text.startsWith("From stash")) return null
        return CHAT_SENDER.find(text)?.groupValues?.get(1)
    }

    /** The players a line says joined the party, or whose party was joined; empty for any other line. */
    @JvmStatic
    fun partyJoins(line: String): List<String> {
        val text = line.trim()
        for (pattern in arrayOf(JOINED_PARTY, JOINED_FINDER, YOU_JOINED)) {
            pattern.matchEntire(text)?.let { return listOf(it.groupValues[1]) }
        }
        PARTYING_WITH.matchEntire(text)?.let { match ->
            return match.groupValues[1].split(", ").mapNotNull { stripRank(it) }
        }
        return emptyList()
    }

    /** The leader whose group a Party Finder item is ("Prinses's Party"), or null. */
    @JvmStatic
    fun partyItemLeader(itemName: String): String? = PARTY_ITEM.matchEntire(itemName.trim())?.groupValues?.get(1)

    /** The member a Party Finder lore line names (" Prinses: Archer (37)"), or null. */
    @JvmStatic
    fun finderMember(loreLine: String): String? =
        FINDER_MEMBER.matchEntire(loreLine)?.groupValues?.get(1)?.takeIf { !it.equals("Empty", ignoreCase = true) }

    /** The player a tab list row shows, or null for a row that is no player. */
    @JvmStatic
    fun tabRow(row: String): String? = TAB_ROW.matchEntire(row)?.groupValues?.get(1)

    /** The player a Hypixel click event on a name is about: "/socialoptions Name". */
    @JvmStatic
    fun fromSocialOptions(command: String): String? = SOCIAL_OPTIONS.matchEntire(command.trim())?.groupValues?.get(1)

    /** The account in a "/viewprofile <uuid>" click event, if it is one. */
    @JvmStatic
    fun viewProfileId(command: String): UUID? {
        val argument = VIEW_PROFILE.matchEntire(command.trim())?.groupValues?.get(1) ?: return null
        return parseUuid(argument)
    }

    /** The name in Hypixel's "Click here to view Name's profile" hover, or null. */
    @JvmStatic
    fun fromProfileHover(hover: String): String? = PROFILE_HOVER.find(hover)?.groupValues?.get(1)

    /** A UUID with or without its dashes, or null. */
    @JvmStatic
    fun parseUuid(text: String): UUID? {
        val clean = text.trim()
        val dashed = if (clean.length == 32 && clean.all { it.isLetterOrDigit() }) {
            "${clean.substring(0, 8)}-${clean.substring(8, 12)}-${clean.substring(12, 16)}-${clean.substring(16, 20)}-${clean.substring(20)}"
        } else clean
        return try {
            UUID.fromString(dashed).takeIf { dashed.length == 36 }
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
