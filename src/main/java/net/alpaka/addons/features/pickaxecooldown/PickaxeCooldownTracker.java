package net.alpaka.addons.features.pickaxecooldown;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * When the pickaxe ability (the one selected in the Heart of the Mountain) can be used again.
 *
 * <p>Hypixel says so in several places, none of them exact on its own:
 * <ul>
 *   <li>"You used your Pickobulus Pickaxe Ability!" when it is used: the cooldown starts there.</li>
 *   <li>The tab list's "Pickaxe Ability:" widget ("Pickobulus: 23s", "Pickobulus: Available"),
 *       which the player has to switch on in /widgets. It counts whole seconds, rounded up.</li>
 *   <li>"This ability is on cooldown for 23s." when it is tried too early.</li>
 *   <li>"Pickobulus is now available!" when it is ready: usually within half a second, some seconds
 *       late when the lobby lags. Not sent after a server switch.</li>
 * </ul>
 *
 * <p>The ring follows the worked out time, but "ready" waits for Hypixel to say so, in chat or in
 * the widget, and only goes by the worked out time when neither comes for {@link #CONFIRM_MS}.
 * Both trail behind: used the moment it is ready, the ability is on its next cooldown while the
 * widget still counts "1s" and the chat line about the last one is yet to come. Neither may be
 * taken for news about the new cooldown (see widgetBehind and announcementOwed).
 *
 * <p>The cooldown's length comes from the held tool's lore ("Cooldown: 50s"), or the table below,
 * less a fifth while the Sky Mall's "-20% Pickaxe Ability cooldowns" buff is on. Each reading of
 * the widget then narrows down when the ability is ready: "23s" means between 22 and 23 seconds
 * from when it came in. A guess that fits the readings stays; when it does not, whatever the lore
 * did not know (the Sky Mall, the Mineshaft Mayhem) is corrected to the whole second from the use
 * that does.
 *
 * <p>Times are on a clock that runs with the server's ticks (see {@link PaceClock}), as Hypixel's
 * cooldowns do: a lagging lobby slows them down. Pure; the caller passes in the time and what it
 * read, so tests can drive it.
 */
public final class PickaxeCooldownTracker {

    static final Pattern USED = Pattern.compile("^You used your (.+?) Pickaxe Ability!$");
    static final Pattern AVAILABLE = Pattern.compile("^(.+?) is now available!$");
    static final Pattern ON_COOLDOWN = Pattern.compile(
            "^(?:This ability|Your pickaxe ability) is on cooldown for (\\d+(?:\\.\\d+)?)s\\.?$");
    static final Pattern TAB_LINE = Pattern.compile("^\\s*(.+?): (?:(Available)|((?:\\d+[hms] ?)+))\\s*$");
    static final Pattern SKY_MALL_BUFF = Pattern.compile("^New buff: (.+)$");
    static final Pattern LORE_ABILITY = Pattern.compile("^(?:⦾ )?Ability: (.+?) {1,2}RIGHT CLICK$");
    static final Pattern LORE_COOLDOWN = Pattern.compile("^Cooldown: (\\d+(?:\\.\\d+)?)s$");
    /** A tool's rarity line: "LEGENDARY DRILL", with the recombobulator's "a" around it when it has one. */
    static final Pattern LORE_TOOL = Pattern.compile(
            "(?:^|\\s)(?:COMMON|UNCOMMON|RARE|EPIC|LEGENDARY|MYTHIC|DIVINE|SPECIAL|VERY SPECIAL|ULTIMATE|ADMIN)\\s+"
                    + "(?:DUNGEON\\s+)?(?:PICKAXE|DRILL|GAUNTLET)(?:\\s|$)");

    /**
     * Cooldowns in seconds for when the lore says nothing, as SkyHanni's HOTM table has them at the
     * level most players have (Core of the Mountain unlocked).
     */
    static final Map<String, Integer> BASE_COOLDOWN_S = Map.of(
            "Mining Speed Boost", 120,
            "Pickobulus", 50,
            "Maniac Miner", 60,
            "Anomalous Desire", 110,
            "Tunnel Vision", 110,
            "Gemstone Infusion", 140,
            "Sheer Force", 140);
    private static final int UNKNOWN_COOLDOWN_S = 120;

    /** How long past the worked out time to wait for Hypixel to say the ability is ready. */
    static final long CONFIRM_MS = 2000L;
    /** The most the widget and the chat line are taken to trail behind a use or the ability coming ready. */
    static final long BEHIND_MS = 10_000L;
    /** The same for a chat line when no cooldown before this one is known. */
    static final long STALE_AVAILABLE_MS = 3000L;
    /** A reading can come in a little after the server made it, and the server's second has edges. */
    private static final long EARLY_SLACK_MS = 200L;
    private static final long LATE_SLACK_MS = 50L;
    /** As far as the ring fills while Hypixel has not said the ability is ready. */
    private static final float ALMOST = 0.99f;

    private String ability;
    private boolean cooling;
    /** When the cooldown started, or Long.MIN_VALUE when it was joined midway. */
    private long usedAt = Long.MIN_VALUE;
    /** Best guess of when it is ready, and the window the readings so far leave for it. */
    private long readyAt;
    private long readyLo = Long.MIN_VALUE;
    private long readyHi = Long.MAX_VALUE;
    /** How long the cooldown is thought to be in all, for the ring's fraction. */
    private long totalMs;
    private boolean readyPending;
    /** Whether the chat line about the cooldown before this one was still to come at the use. */
    private boolean announcementOwed;
    /** Whether a cooldown is known whose chat line has not come yet. */
    private boolean unannounced;

    private String lastTabLine;
    /** What the widget counted last, 0 for "Available". */
    private long lastCountMs;
    /** Since when the widget may still be on the cooldown before; only a higher count is a new one. */
    private boolean widgetBehind;
    private long behindSince;
    private String loreAbility;
    private int loreCooldownS = -1;
    private boolean skyMallCooldownBuff;
    private boolean skyMallApplies;

    /** Whether the player is where the Sky Mall's buffs count (Dwarven Mines, Crystal Hollows, Mineshaft). */
    public void setSkyMallApplies(boolean applies) {
        skyMallApplies = applies;
    }

    public void reset() {
        ability = null;
        cooling = false;
        usedAt = Long.MIN_VALUE;
        readyLo = Long.MIN_VALUE;
        readyHi = Long.MAX_VALUE;
        readyPending = false;
        announcementOwed = false;
        unannounced = false;
        lastTabLine = null;
        lastCountMs = 0;
        widgetBehind = false;
        loreAbility = null;
        loreCooldownS = -1;
    }

    /** One chat line, without formatting codes. */
    public void onChat(String line, long now, boolean holdingTool) {
        Matcher m = USED.matcher(line);
        if (m.matches()) {
            startCooldown(m.group(1), now);
            return;
        }
        m = ON_COOLDOWN.matcher(line);
        if (m.matches()) {
            // Every item ability says this; only with a mining tool in hand is it this one.
            if (!holdingTool || ability == null) return;
            long ms = Math.round(Double.parseDouble(m.group(1)) * 1000);
            // Rounding of this one is not known, so a second either way.
            observe(now, now + ms - 1000 - EARLY_SLACK_MS, now + ms + 1000);
            return;
        }
        m = AVAILABLE.matcher(line);
        if (m.matches()) {
            if (!m.group(1).equals(ability)) return;
            if (cooling && usedAt != Long.MIN_VALUE
                    && now - usedAt < (announcementOwed ? BEHIND_MS : STALE_AVAILABLE_MS)) {
                // About the cooldown before: used again before Hypixel got round to saying it.
                announcementOwed = false;
                return;
            }
            unannounced = false;
            if (cooling) becomeReady(now);
            return;
        }
        m = SKY_MALL_BUFF.matcher(line);
        if (m.matches()) skyMallCooldownBuff = m.group(1).contains("Pickaxe Ability cooldown");
    }

    /** The tab list's lines, without formatting codes; read every tick, acted on when they change. */
    public void onTabList(List<String> lines, long now) {
        // The lines come in no order (SkyblockUtils reads a hash set), so the widget's header says
        // nothing about where its line is; the ability's own name does.
        String line = null;
        Matcher m = null;
        for (String candidate : lines) {
            int colon = candidate.indexOf(": ");
            if (colon < 0 || !isAbility(candidate.substring(0, colon).trim())) continue;
            m = TAB_LINE.matcher(candidate);
            if (m.matches()) {
                line = candidate;
                break;
            }
        }
        if (line == null) return;
        if (widgetBehind && now - behindSince >= BEHIND_MS) {
            // It had its time to catch up, so what it shows is meant, changed or not.
            widgetBehind = false;
            lastTabLine = null;
        }
        // An unchanged line is the same old reading, not a new one a tick later.
        if (line.equals(lastTabLine)) return;
        lastTabLine = line;
        String name = m.group(1).trim();
        boolean switched = ability != null && !ability.equals(name);
        ability = name;
        if (switched) {
            // Another ability selected: what was known was about the old one.
            cooling = false;
            usedAt = Long.MIN_VALUE;
            unannounced = false;
            widgetBehind = false;
        }

        if (m.group(2) != null) {
            lastCountMs = 0;
            if (!cooling) widgetBehind = false;
            else if (!widgetBehind) becomeReady(now);
            return;
        }
        long ms = parseDuration(m.group(3));
        boolean jumpedUp = ms > lastCountMs;
        lastCountMs = ms;
        // Still counting down the cooldown before.
        if (widgetBehind && !jumpedUp) return;
        widgetBehind = false;
        if (!cooling) {
            // Running without a use seen: joined midway, or the message went past.
            cooling = true;
            unannounced = true;
            usedAt = Long.MIN_VALUE;
            readyLo = Long.MIN_VALUE;
            readyHi = Long.MAX_VALUE;
            // The latest it can be; the next readings only bring it forward.
            readyAt = now + ms;
            totalMs = Math.max(cooldownMs(name), ms);
        }
        // Rounded up: "23s" is more than 22 and at most 23 seconds.
        observe(now, now + ms - 1000 - EARLY_SLACK_MS, now + ms + LATE_SLACK_MS);
    }

    /** Whether this names a pickaxe ability: one from the table, or one chat or a tool has named. */
    private boolean isAbility(String name) {
        return BASE_COOLDOWN_S.containsKey(name) || name.equals(ability) || name.equals(loreAbility);
    }

    /** The held item's lore, without formatting codes. Remembers its ability and cooldown. */
    public void onHeldLore(List<String> lore) {
        for (int i = 0; i < lore.size(); i++) {
            Matcher m = LORE_ABILITY.matcher(lore.get(i).trim());
            if (!m.matches()) continue;
            loreAbility = m.group(1).trim();
            if (ability == null) ability = loreAbility;
            for (int j = i + 1; j < lore.size() && j <= i + 8; j++) {
                Matcher c = LORE_COOLDOWN.matcher(lore.get(j).trim());
                if (c.matches()) {
                    loreCooldownS = (int) Math.round(Double.parseDouble(c.group(1)));
                    break;
                }
            }
            return;
        }
    }

    /** Whether a lore is a pickaxe, drill or gauntlet's. */
    public static boolean isMiningTool(List<String> lore) {
        for (int i = lore.size() - 1; i >= 0; i--) {
            if (LORE_TOOL.matcher(lore.get(i)).find()) return true;
        }
        return false;
    }

    private void startCooldown(String name, long now) {
        ability = name;
        cooling = true;
        usedAt = now;
        readyLo = Long.MIN_VALUE;
        readyHi = Long.MAX_VALUE;
        totalMs = cooldownMs(name);
        readyAt = now + totalMs;
        // Used in the same moment it came ready: too late for a notice.
        readyPending = false;
        announcementOwed = unannounced;
        unannounced = true;
        widgetIsBehind(now);
    }

    private void widgetIsBehind(long now) {
        widgetBehind = true;
        behindSince = now;
    }

    /** One reading: the ability is ready somewhere in [lo, hi]. */
    private void observe(long now, long lo, long hi) {
        if (!cooling) {
            // A reading while ready means a cooldown is running after all.
            cooling = true;
            unannounced = true;
            usedAt = Long.MIN_VALUE;
            readyLo = Long.MIN_VALUE;
            readyHi = Long.MAX_VALUE;
            readyAt = (lo + hi) / 2;
            totalMs = Math.max(cooldownMs(ability), hi - now);
        }
        long newLo = Math.max(readyLo, lo);
        long newHi = Math.min(readyHi, hi);
        if (newLo > newHi) {
            // Contradicts what came before: the cooldown was cut short (Mayhem) or the guess was
            // off. The newest reading wins.
            newLo = lo;
            newHi = hi;
        }
        readyLo = newLo;
        readyHi = newHi;
        if (usedAt != Long.MIN_VALUE) {
            // A guess that fits stays: with the Sky Mall's buff 48 seconds become 38.4.
            if (readyAt >= readyLo && readyAt <= readyHi) return;
            // Whole seconds from the use: the second that falls in the window, nearest to the guess.
            long best = Long.MIN_VALUE;
            for (long s = Math.floorDiv(readyLo - usedAt, 1000); s * 1000 + usedAt <= readyHi; s++) {
                long at = usedAt + s * 1000;
                if (at < readyLo) continue;
                if (best == Long.MIN_VALUE || Math.abs(at - readyAt) < Math.abs(best - readyAt)) best = at;
            }
            readyAt = best != Long.MIN_VALUE ? best : clamp(readyAt, readyLo, readyHi);
            totalMs = Math.max(1, readyAt - usedAt);
        } else {
            readyAt = clamp(readyAt, readyLo, readyHi);
            totalMs = Math.max(totalMs, readyAt - now);
        }
    }

    private void becomeReady(long now) {
        cooling = false;
        readyPending = true;
        if (lastCountMs > 0) widgetIsBehind(now);
    }

    /**
     * Moves the time on. True once, the moment the ability became ready again after a cooldown;
     * the caller's cue for the notice.
     */
    public boolean pollReady(long now) {
        if (cooling && now >= readyAt + CONFIRM_MS) becomeReady(now);
        boolean ready = readyPending;
        readyPending = false;
        return ready;
    }

    /** 1 when ready, and only then; 0 right after the use, and in between as the cooldown runs out. */
    public float progress(long now) {
        if (!cooling) return 1.0f;
        long start = usedAt != Long.MIN_VALUE ? usedAt : readyAt - totalMs;
        long total = readyAt - start;
        if (total <= 0) return ALMOST;
        return Math.min(ALMOST, (float) clamp(now - start, 0, total) / total);
    }

    public boolean knowsAbility() {
        return ability != null;
    }

    public String abilityName() {
        return ability;
    }

    public boolean isCooling() {
        return cooling;
    }

    /** When the ability is worked out to be ready; only meaningful while {@link #isCooling()}. */
    public long readyAt() {
        return readyAt;
    }

    private long cooldownMs(String name) {
        int seconds;
        if (loreCooldownS > 0 && name != null && name.equals(loreAbility)) seconds = loreCooldownS;
        else seconds = name == null ? UNKNOWN_COOLDOWN_S : BASE_COOLDOWN_S.getOrDefault(name, UNKNOWN_COOLDOWN_S);
        long ms = seconds * 1000L;
        return skyMallCooldownBuff && skyMallApplies ? ms * 4 / 5 : ms;
    }

    /** "1m 46s" in milliseconds. */
    static long parseDuration(String text) {
        long ms = 0;
        Matcher m = Pattern.compile("(\\d+)([hms])").matcher(text);
        while (m.find()) {
            long n = Long.parseLong(m.group(1));
            ms += switch (m.group(2)) {
                case "h" -> n * 3_600_000L;
                case "m" -> n * 60_000L;
                default -> n * 1000L;
            };
        }
        return ms;
    }

    private static long clamp(long v, long lo, long hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
