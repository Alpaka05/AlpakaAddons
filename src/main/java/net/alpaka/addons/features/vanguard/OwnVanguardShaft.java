package net.alpaka.addons.features.vanguard;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Whether the Vanguard mineshaft the player is in is one they found, rather than one they were
 * warped into. Fed with Hypixel's chat lines and the sidebar, both color-stripped.
 */
final class OwnVanguardShaft {

    enum Step {
        /** Nothing new. */
        NONE,
        /** The player just walked into a Vanguard mineshaft of their own for the first time. */
        FOUND,
        /** The player is no longer in the mineshaft they were in. */
        LEFT
    }

    private static final Pattern PORTAL = Pattern.compile("^WOW! You found a Glacite Mineshaft portal!$");
    private static final Pattern SUMMONED = Pattern.compile("^Party Leader, .+, summoned you to their server\\.$");
    /** Hypixel puts a pickaxe in front of the name. */
    private static final Pattern ENTERED = Pattern.compile(
            "^[^\\w\\[:>]*(?:\\[[^\\]]+] )?(?<player>\\w{1,16}) entered the mineshaft!$");

    /** How long after finding a portal an entered mineshaft is taken to be that one. */
    private static final long PORTAL_MS = 120_000L;
    /** How long a party warp may take, Hypixel's queue for the server included. */
    private static final long SUMMON_MS = 30_000L;
    /** Somebody who entered this shortly before the player was there first. */
    private static final long ENTERED_MS = 10_000L;

    private static final long NEVER = Long.MIN_VALUE / 2;

    private long portalAt = NEVER;
    private long summonedAt = NEVER;
    private long otherEnteredAt = NEVER;

    /** The server of the Vanguard mineshaft the player is in, or null outside of one. */
    private String current = null;
    /** The server of the last one that was their own. Coming back to it is not a new find. */
    private String own = null;

    void onChat(String line, String self, long now) {
        if (PORTAL.matcher(line).matches()) {
            portalAt = now;
        } else if (SUMMONED.matcher(line).matches()) {
            summonedAt = now;
        } else {
            Matcher entered = ENTERED.matcher(line);
            if (entered.matches() && !entered.group("player").equalsIgnoreCase(self)) otherEnteredAt = now;
        }
    }

    Step onSidebar(List<String> sidebar, long now) {
        String shaft = VanguardCall.vanguardShaft(sidebar);
        if (shaft == null) {
            // Without the server's name the sidebar is only being rebuilt.
            if (current == null || !VanguardCall.namesServer(sidebar)) return Step.NONE;
            current = null;
            return Step.LEFT;
        }
        if (shaft.equals(current)) return Step.NONE;
        boolean moved = current != null;
        current = shaft;
        if (!shaft.equals(own) && isOwn(now)) {
            own = shaft;
            return Step.FOUND;
        }
        return moved ? Step.LEFT : Step.NONE;
    }

    private boolean isOwn(long now) {
        // A portal found after the last warp is the player's, even when a friend went in first.
        if (portalAt > summonedAt && now - portalAt <= PORTAL_MS) return true;
        return now - summonedAt > SUMMON_MS && now - otherEnteredAt > ENTERED_MS;
    }

    /** Whether the player is in a Vanguard mineshaft they found. */
    boolean inside() {
        return current != null && current.equals(own);
    }

    void reset() {
        portalAt = summonedAt = otherEnteredAt = NEVER;
        current = own = null;
    }
}
