package net.alpaka.addons.features.slayer

import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.notification.AlpakaNotifications
import net.alpaka.addons.features.sound.CustomSoundFeature
import net.alpaka.addons.config.AlpakaStats

/**
 * Times a single slayer boss fight, from the boss appearing to it dying.
 *
 * Measured over the boss entity's own lifetime, watched by [SlayerBossEntityTracker]: it is timed
 * from the boss reaching the world to its health reaching zero. That is what SkyHanni reports and so
 * what a slayer time means to anyone comparing one.
 *
 * The sidebar is the fallback, not the method. Its progress line entering and leaving "Slay the
 * boss!" is the only thing Hypixel ever *states* about a boss fight, but it flips a second or two
 * before the boss is in the world and again after it is gone, so a sidebar-timed fight carries
 * seconds that were not fight. It is used per end of the fight, only where the entity could not be
 * watched - which yields the longer of the two numbers, so a fight this mod could not follow
 * properly under-reports itself rather than inventing a personal best.
 *
 * Which slayer the fight belongs to comes from the sidebar regardless, and so does the fact that a
 * fight ended at all - a cancelled quest and a player death both have to be told apart from a kill,
 * and only [SlayerQuestDetector] can do that.
 *
 * Kept separate from [SlayerSessionTracker] even though that also times bosses. The session's timing
 * feeds an average across a session and is meaningless on its own; this is one fight, shown live and
 * announced when it ends, and it works with the session HUD switched off.
 */
object SlayerTimer {

    /**
     * How long after the boss entity died that death still counts as the kill being reported.
     *
     * The sidebar catches up within a tick or two, so this only has to cover that hop. It matters
     * that it expires at all: losing the boss to render distance mid-fight also reads as a death,
     * and timing a kill from that moment would report a fight that never finished.
     */
    private const val ENTITY_DEATH_WINDOW_MS = 5_000L

    /**
     * How long the clock waits for the boss to turn up before starting from the sidebar instead.
     *
     * Generously past the delay actually measured between Hypixel announcing a boss and putting it
     * in the world - under half a second for an Inferno Demonlord - so a slow spawn is still timed
     * properly. What this is for is the case where the boss is never found at all: without it the
     * HUD would sit blank for the whole fight and only produce a number at the end.
     */
    private const val SIDEBAR_FALLBACK_MS = 5_000L

    /**
     * When the sidebar announced the boss, or 0 while no fight is running.
     *
     * Recorded whichever mode is on. It is what says a fight is in progress, and it is what the
     * entity mode falls back to when the boss entity is never found.
     */
    private var sidebarStartMs = 0L

    /**
     * When the clock being shown started, or 0 while it has not started yet.
     *
     * In entity mode this stays 0 until the boss is actually in the world, which is the point of
     * that mode: the spawn animation is not part of the fight, so there is nothing to time yet.
     */
    private var startMs = 0L

    /** Which slayer the running fight belongs to, for the announcement. */
    private var runningType: SlayerType? = null

    /** The running fight's quest tier, 1-5, or 0 when the sidebar did not say. */
    private var runningTier = 0

    /** Whether the fight just finished set a new personal best, for the HUD's color. */
    var lastResultWasBest = false
        private set

    /**
     * The last completed fight, kept briefly so the HUD can show the final time rather than blanking
     * the instant the boss dies.
     */
    private var lastResultMs: Long? = null
    private var lastResultAtMs = 0L

    /** How long the finished time stays on the HUD after the kill. */
    private const val RESULT_LINGER_MS = 5_000L

    /**
     * True while the clock is running.
     *
     * Not quite the same as "a boss is up": in entity mode a fight is under way but nothing is being
     * timed yet for the second or two between the sidebar announcing the boss and the boss arriving.
     */
    val isRunning: Boolean get() = startMs != 0L

    /**
     * The time to display: the running fight's, or the one just finished for [RESULT_LINGER_MS].
     * Null when there is nothing to show.
     */
    fun displayMs(): Long? {
        if (startMs != 0L) return System.currentTimeMillis() - startMs

        val last = lastResultMs ?: return null
        if (System.currentTimeMillis() - lastResultAtMs > RESULT_LINGER_MS) return null
        return last
    }

    /** Whether what [displayMs] returns is a finished time rather than a running one. */
    fun isShowingResult(): Boolean = startMs == 0L && displayMs() != null

    /** The boss the running - or just finished - fight belongs to. */
    fun currentType(): SlayerType? = runningType

    /** The fastest kill ever recorded for one tier of a slayer, or null if it has none yet. */
    fun personalBest(type: SlayerType, tier: Int): Long? {
        val best = AlpakaStats.slayerBossMap()[type]?.bestBossMsByTier?.get(tier) ?: return null
        return if (best > 0L) best else null
    }

    /** Every recorded best of a slayer, by tier, lowest tier first. Empty when it has none. */
    fun personalBests(type: SlayerType): List<Pair<Int, Long>> {
        val bests = AlpakaStats.slayerBossMap()[type]?.bestBossMsByTier ?: return emptyList()
        return bests.entries
            .filter { it.key != null && it.value != null && it.value > 0L }
            .map { it.key to it.value }
            .sortedBy { it.first }
    }

    /** A slayer and tier as Hypixel writes them, e.g. "Revenant Horror IV"; no numeral for tier 0. */
    @JvmStatic
    fun bossLabel(type: SlayerType, tier: Int): String {
        val numeral = when (tier) {
            1 -> "I"
            2 -> "II"
            3 -> "III"
            4 -> "IV"
            5 -> "V"
            else -> return type.display
        }
        return type.display + " " + numeral
    }

    /**
     * Whether the sidebar showed the running fight rising out of grinding, in this world. One of the
     * two ways a fight earns the right to set a personal best; see [entityStartSeen] for the other.
     */
    private var fightVerified = false

    /**
     * Whether the clock was started from the boss entity itself arriving within the start window.
     *
     * The other way a fight is verified, and the more direct one: the boss was watched reaching the
     * world as the sidebar announced it, so the start is known. Needed because the sidebar can skip
     * the grinding phase entirely - a quest whose kills finish between two samples, straight after a
     * cocooned boss, went from "Boss slain!" to "Slay the boss!" and was marked unverified although
     * its time matched SkyHanni's to the tenth.
     */
    private var entityStartSeen = false

    /**
     * How far the boss entity's own arrival may sit from the sidebar's "Slay the boss!" and still be
     * taken as the start, in milliseconds before and after. A boss found much later - picked up only
     * when a shield phase ended, or after rejoining - would shorten the fight and fake a best time.
     */
    private const val ENTITY_START_EARLY_MS = 2_000L
    private const val ENTITY_START_LATE_MS = 3_000L

    /**
     * Hypixel says the slayer boss was cocooned. Only an alert: what hatches is a boss of its own,
     * a whole new fight that the sidebar reports as an ordinary spawn a few seconds later, and its
     * entity is new, so it is timed and can set a best like any other.
     */
    fun onBossCocooned(type: SlayerType?) {
        // A setting of Boss Spawn Alert, so it stays quiet while that is off.
        val config = AlpakaConfig.instance
        if (!config.bossSpawnAlertEnabled || !config.bossCocoonAlertEnabled) return
        val who = type?.let { it.display + " slayer boss" } ?: "Slayer boss"
        AlpakaNotifications.send("Boss Cocooned", "$who is hatching")
    }

    /**
     * The sidebar says the boss is up. [tier]: the quest's tier off the sidebar, 0 when unknown.
     * [verified]: it rose out of grinding in this world.
     */
    fun onBossSpawned(type: SlayerType, tier: Int, verified: Boolean = true) {
        // Announced before the timer's own switch is consulted, because the alert is a separate
        // feature that happens to hang off the same moment.
        if (AlpakaConfig.instance.bossSpawnAlertEnabled) {
            AlpakaNotifications.send("Boss Spawned", type.display + " slayer boss is up",
                sound = !CustomSoundFeature.bossSpawnSoundPlays())
        }

        if (!AlpakaConfig.instance.slayerTimerEnabled) return
        sidebarStartMs = System.currentTimeMillis()
        runningType = type
        runningTier = tier
        lastResultMs = null
        lastResultWasBest = false
        fightVerified = verified
        entityStartSeen = false

        // Whatever the tracker already has stands, if it is close enough to the sidebar's moment:
        // it watches the whole quest, so a boss that reached the world before the scoreboard caught
        // up is already stamped. Otherwise this stays 0 until [tick] sees the boss arrive, or gives
        // up waiting for it.
        startMs = SlayerBossEntityTracker.spawnedAtMs?.takeIf { inStartWindow(it) } ?: 0L
        entityStartSeen = startMs != 0L
    }

    private fun inStartWindow(entityStart: Long): Boolean {
        val offset = entityStart - sidebarStartMs
        return offset >= -ENTITY_START_EARLY_MS && offset <= ENTITY_START_LATE_MS
    }

    /**
     * The boss died. Closes the clock, records a personal best, and announces the time.
     *
     * Does nothing when no fight was running: a kill can be reported without a spawn ever having
     * been seen - joining mid-fight, or the sidebar skipping straight past "Slay the boss!" - and
     * timing that from nothing would invent a number.
     *
     * [stated]: Hypixel said the boss died, rather than the fight only vanishing off the sidebar.
     */
    fun onBossKilled(
        type: SlayerType,
        killedAtMs: Long = System.currentTimeMillis(),
        timed: Boolean = true,
        stated: Boolean = true,
    ) {
        // Taken whatever the toggles say: handing the death over also forgets the boss, so the next
        // one is never mistaken for this one.
        val death = SlayerBossEntityTracker.takeDeath()
        if (!AlpakaConfig.instance.slayerTimerEnabled) return
        if (sidebarStartMs == 0L) return
        if (!timed) {
            clear()
            return
        }

        val fight = stopClock(type, killedAtMs, death, stated)
        lastFight = fight
        val elapsed = fight.reportedMs
        val notCounted = fight.notCounted

        val tier = fight.tier
        val data = AlpakaStats.slayerBossMap().getOrPut(type) { AlpakaConfig.SlayerData() }
        if (data.bestBossMsByTier == null) data.bestBossMsByTier = HashMap()
        val previousBest = personalBest(type, tier)
        val isBest = notCounted == null && (previousBest == null || elapsed < previousBest)
        if (isBest) {
            data.recordBest(tier, elapsed)
            AlpakaStats.markDirty()
        }
        lastResultWasBest = isBest
        // Only a best that beat an earlier one is a moment: the first kill of a tier is always one.
        if (isBest && previousBest != null) {
            net.alpaka.addons.features.gallery.DropGallery.onSlayerBest(type, tier, elapsed, previousBest)
        }

        if (AlpakaConfig.instance.slayerTimerChatEnabled) {
            announce(bossLabel(type, tier), elapsed, previousBest, isBest, notCounted)
        }
    }

    /**
     * Stops the running fight's clock and says what it measured. Reads neither the settings nor the
     * stats, so tests can drive it.
     *
     * [death]: the boss's death as the entity tracker saw it, or null when it saw none.
     */
    internal fun stopClock(
        type: SlayerType,
        killedAtMs: Long,
        death: SlayerBossEntityTracker.Death?,
        stated: Boolean,
    ): FightBreakdown {
        // The moment the kill was *noticed*, not the moment it is being acted on. An inferred kill
        // is held back for a second so that dying can still veto it, and timing the fight to the end
        // of that hold would add the hold onto every reported time.
        val now = killedAtMs
        // Either end falls back to the sidebar's own moment when the boss entity was not seen - in
        // the Rift, say, where Hypixel puts no owner tag on the Bloodfiend. That is the longer of
        // the two numbers, so a fight this mod could not watch properly under-reports itself rather
        // than inventing a personal best.
        val from = if (startMs != 0L) startMs else sidebarStartMs
        val deathMs = death?.atMs?.takeIf { now - it <= ENTITY_DEATH_WINDOW_MS }
        val elapsed = ((deathMs ?: now) - from).coerceAtLeast(0L)

        val fight = FightBreakdown(
            type = type,
            sidebarStartMs = sidebarStartMs,
            entityStartMs = if (startMs != 0L && startMs != sidebarStartMs) startMs else null,
            entityDeathMs = deathMs,
            sidebarKillMs = now,
            reportedMs = elapsed,
            tier = runningTier,
            notCounted = whyNotABest(runningTier, deathMs != null && death?.byHealth == true, stated),
        )

        sidebarStartMs = 0L
        startMs = 0L
        runningType = type
        lastResultMs = elapsed
        // Wall clock, not the kill's own moment: this only drives how long the finished time lingers
        // on the HUD, which should be counted from when it went up.
        lastResultAtMs = System.currentTimeMillis()
        return fight
    }

    /** For tests: a fight running as [onBossSpawned] and [tick] would have started it. */
    internal fun startForTest(type: SlayerType, tier: Int, sidebarStartMs: Long, entityStartMs: Long?, verified: Boolean) {
        this.sidebarStartMs = sidebarStartMs
        startMs = entityStartMs ?: sidebarStartMs
        runningType = type
        runningTier = tier
        fightVerified = verified
        entityStartSeen = entityStartMs != null
    }

    /**
     * Why the fight just ended cannot stand as a personal best, or null when it can.
     *
     * A best is all-time, so one wrong figure stays on screen for good. It therefore needs the fight
     * watched at both ends: the start seen as the boss rising out of grinding or arriving in the
     * world, the end seen as the boss's health running out or stated by Hypixel. The quest lines
     * dropping off the sidebar for a moment mid-fight used to pass for a kill, and the boss picked up
     * again afterwards for a fresh arrival, which turned one fight into two short ones.
     */
    private fun whyNotABest(tier: Int, deathSeen: Boolean, stated: Boolean): String? = when {
        tier !in 1..5 -> "tier unknown"
        !fightVerified && !entityStartSeen -> "start not seen"
        !deathSeen && !stated -> "end not confirmed"
        else -> null
    }

    private fun announce(boss: String, elapsed: Long, previousBest: Long?, isBest: Boolean, notCounted: String?) {
        val time = format(elapsed)
        if (notCounted != null) {
            // The time is shown, but the fight was not watched well enough to be a best.
            SlayerDropTracker.sendModMessage("§7$boss boss killed in §e$time §8($notCounted, not counted as a best)")
            return
        }
        if (previousBest == null && !isBest) return
        if (isBest) {
            val suffix = if (previousBest == null) "" else " §7(was §e${format(previousBest)}§7)"
            SlayerDropTracker.sendModMessage(
                "§7$boss boss killed in §a$time §7- §6New PB!$suffix",
            )
        } else {
            SlayerDropTracker.sendModMessage(
                "§7$boss boss killed in §e$time §7(best §a${format(previousBest!!)}§7)",
            )
        }
    }

    /**
     * What [format] depends on: two times with the same key are written the same way. Lets the HUD
     * build its text only when the key moves on.
     */
    fun formatKey(ms: Long): Long = when {
        ms < 0L -> ms // its own key; never shared with a non-negative time, whose keys are 0 and up
        ms < 60_000L -> (ms + 50L) / 100L
        else -> 1_000_000L + ms / 1000L
    }

    /**
     * A duration as the slayer community quotes boss times: seconds with one decimal below a
     * minute, minutes and seconds above it.
     */
    fun format(ms: Long): String {
        // Locale.ROOT, not the system default: on a German machine the default renders the decimal
        // as a comma, which lands next to figures like "1,284,500" that use the comma as a thousands
        // separator. The mod's text is English throughout, so the separator should be too.
        if (ms < 60_000L) {
            // The HUD asks every frame; for whole non-negative milliseconds "%.1f" of ms / 1000 is the
            // tenths rounded half up, written out here without a Formatter (SlayerTimerFormatTest
            // checks every value against String.format).
            if (ms < 0L) return String.format(java.util.Locale.ROOT, "%.1fs", ms / 1000.0)
            val tenths = (ms + 50L) / 100L
            return "${tenths / 10L}.${tenths % 10L}s"
        }
        val totalSeconds = ms / 1000L
        return String.format(java.util.Locale.ROOT, "%dm %02ds", totalSeconds / 60L, totalSeconds % 60L)
    }

    /**
     * Called once per client tick. Drops a running fight when the world underneath it changes.
     *
     * Not an optional tidy-up: on Hypixel every warp is a new server, and a fight cannot survive
     * one. Without this the clock would keep counting across the switch and announce a boss time
     * that is mostly loading screen. Leaving the game does the same.
     */
    fun tick() {
        val level = net.minecraft.client.Minecraft.getInstance().level
        if (level !== trackedLevel) {
            trackedLevel = level
            clear()
            // The session's own boss clock cannot survive the switch either; see clearBossClock.
            SlayerSessionTracker.clearBossClock()
        }

        // Driven off the quest rather than off a running fight. Hypixel does not promise to update
        // the scoreboard before it puts the boss in the world, and a boss that arrives first would
        // otherwise be timed from the sidebar catching up instead of from its own arrival.
        //
        // currentOrRecent rather than activeType, and that is not a detail: Hypixel clears the quest
        // off the sidebar the instant the boss dies, so reading activeType switched the tracker off
        // in the very tick it had to watch the death happen. Every fight then reported "boss death
        // never seen" and fell back to the sidebar's kill. The recent-quest memory keeps it running
        // past the moment the sidebar goes quiet.
        // Nothing to watch while neither the timer nor the boss highlight needs the boss; the
        // tracker is also reset on every kill.
        val cfg = AlpakaConfig.instance
        if (!cfg.slayerTimerEnabled && !cfg.slayerBossHighlightEnabled) return

        val quest = SlayerQuestDetector.currentOrRecent() ?: return
        SlayerBossEntityTracker.tick(quest, SlayerQuestDetector.inBossFight)

        if (sidebarStartMs == 0L) return

        val entityStart = SlayerBossEntityTracker.spawnedAtMs
        if (entityStart != null && inStartWindow(entityStart)) {
            // Assigned even over a fallback already taken. A boss that turns up a moment late is
            // still the better answer, and correcting the clock costs one visible jump on the HUD
            // against a reported time that would otherwise be seconds too long. A boss found well
            // outside the window is not this fight's start, and the fallback stands.
            startMs = entityStart
            entityStartSeen = true
        } else if (startMs == 0L && System.currentTimeMillis() - sidebarStartMs >= SIDEBAR_FALLBACK_MS) {
            startMs = sidebarStartMs
        }
    }

    /**
     * What the last finished fight was measured from and to, for `/alpakadebug`.
     *
     * Kept because "my time does not match SkyHanni's" is answerable only by seeing which end
     * differs, and by how much - that is what turned a several-second discrepancy into two concrete
     * bugs. Every figure is a wall-clock instant so the offsets can be worked out against each
     * other; [entityStartMs] and [entityDeathMs] are null where the fight fell back to the sidebar,
     * which is itself the answer in that case.
     */
    class FightBreakdown(
        val type: SlayerType,
        val sidebarStartMs: Long,
        val entityStartMs: Long?,
        val entityDeathMs: Long?,
        val sidebarKillMs: Long,
        val reportedMs: Long,
        /** The quest's tier, 1-5, or 0 when the sidebar did not say. */
        val tier: Int,
        /** Why the time cannot stand as a personal best, or null when it can. */
        val notCounted: String?,
    ) {

        /** The breakdown as chat lines, for `/alpakadebug`. */
        fun lines(): List<String> = buildList {
            add("§7${type.display}: reported §a${format(reportedMs)}§7, sidebar would say §e${format(sidebarKillMs - sidebarStartMs)}")
            add(
                if (entityStartMs == null) "§c  boss entity never found §7- start fell back to the sidebar"
                else "§7  entity appeared §f${offset(entityStartMs - sidebarStartMs)} §7vs the sidebar's \"Slay the boss!\"",
            )
            add(
                if (entityDeathMs == null) "§c  boss death never seen §7- end fell back to the sidebar"
                else "§7  entity died §f${offset(entityDeathMs - sidebarKillMs)} §7vs the sidebar's kill",
            )
        }

        /** A signed offset in seconds, e.g. "+1.35s" or "-0.62s". */
        private fun offset(ms: Long): String = String.format(java.util.Locale.ROOT, "%+.2fs", ms / 1000.0)
    }

    var lastFight: FightBreakdown? = null
        private set

    private var trackedLevel: Any? = null

    /**
     * Forgets the recorded bests of one slayer, every tier, or of all of them when [type] is null.
     *
     * Returns how many were actually cleared, so the command can say so rather than claim to have
     * reset something that was never set. Exists because a best is all-time and nothing else can
     * remove one - and the detector used to record phantom bests from cancelled quests, which left
     * a figure on screen that no fight had ever produced.
     */
    fun clearPersonalBest(type: SlayerType?): Int {
        var cleared = 0
        for ((slayer, data) in AlpakaStats.slayerBossMap()) {
            if (type != null && slayer != type) continue
            // Cleared with the moment it happened, so the merge with the file does not bring the
            // bests straight back from the copy still on disk.
            if (data.clearBests()) cleared++
        }
        if (cleared > 0) AlpakaStats.markDirty()
        return cleared
    }

    /** Drops a running fight, for a world change or a session reset. */
    fun clear() {
        sidebarStartMs = 0L
        startMs = 0L
        runningType = null
        runningTier = 0
        lastResultMs = null
        lastResultWasBest = false
        SlayerBossEntityTracker.reset()
    }
}
