package net.alpaka.addons.features.sessionrecap

import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.AlpakaKeyBinds
import net.alpaka.addons.client.AlpakaKeyCategory
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.cosmetics.RareDropAnimation
import net.alpaka.addons.features.cosmetics.RareDrops
import net.alpaka.addons.features.itemvalue.ItemPrices
import net.alpaka.addons.features.mainmenu.CustomMainMenuScreen
import net.alpaka.addons.features.market.ItemIcons
import net.alpaka.addons.features.market.ItemNames
import net.alpaka.addons.features.slayer.SkyblockProfileTracker
import net.alpaka.addons.features.slayer.SlayerType
import net.alpaka.addons.features.waypoints.Islands
import net.alpaka.addons.utils.DungeonState
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.DisconnectedScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen
import net.minecraft.network.chat.Component
import java.lang.ref.WeakReference
import java.util.Locale

/**
 * Records the session being played for its recap: from the moment SkyBlock is reached to leaving
 * Hypixel, then files it with [SessionStore] and opens it in the next menu.
 *
 * Everything comes from what the game already shows: the sidebar's purse, the tab list's island,
 * the action bar's skill XP and Hypixel's chat lines; slayer kills come from the slayer tracker's own
 * kill detection. Nothing is sent anywhere, and nothing is read that the player could not read.
 *
 * Coming back within [CONTINUE_MS] of leaving, before the recap was looked at, goes on with the same
 * session: a kick or a quick reconnect does not split an evening in two.
 */
object SessionRecorder {
    /** Back within this long, the session that just ended goes on. */
    private const val CONTINUE_MS = 10 * 60_000L
    /** A session left unseen at the end of a game opens at the next start, if it is no older than this. */
    private const val SHOW_AT_LAUNCH_MS = 3 * 24 * 3_600_000L
    /** One client tick's worth of work for the clock, the purse and the island, every second. */
    private const val UPDATE_TICKS = 20
    private const val SAVE_MS = 60_000L
    /** Time beyond this between two updates is not counted: the game was frozen or the computer slept. */
    private const val MAX_STEP_MS = 60_000L
    /** How long a drop's id and price are looked for while the item lists and prices load. */
    private const val RESOLVE_MS = 3 * 60_000L
    /** The lines under a dungeon's end screen belong to its run for this long. */
    private const val RUN_LINES_MS = 10_000L
    /** Where SkyBlock time goes while the tab list names no island. */
    const val UNKNOWN_ISLAND = "SkyBlock"

    @JvmField var OPEN_KEY: KeyMapping? = null

    private var current: SessionRecord? = null
    /** The session that ended last, until the next one starts; to go on with it after a reconnect. */
    private var lastEnded: SessionRecord? = null
    /** An ended session waiting for the next menu to open in. */
    private var pending: SessionRecord? = null
    /** A disconnect screen came up since the session ended: the server list after it is no time for a recap. */
    private var kicked = false
    /** Whether the first menu of this game has been seen, for the recap a last game left unseen. */
    private var launchChecked = false

    private val ledger = PurseLedger()
    private val skills = SkillXpCounter()

    private var ticks = 0
    private var lastStepMs = 0L
    private var lastSaveMs = 0L
    private var level: WeakReference<Any>? = null
    private var island: String? = null
    private var worldSinceMs = 0L
    /** SkyBlock time not yet given to an island: the moments after a world change. */
    private var unassignedMs = 0L
    private var profile: String? = null

    private var floorLine: String? = null
    private var lastRun: SessionRecord.DungeonRun? = null
    private var lastRunAtMs = 0L
    private val unresolved = ArrayList<Pair<SessionRecord.Drop, Long>>()
    /** Dye and dungeon chest lines Hypixel may repeat, by name, and when they last counted. */
    private val recentRare = HashMap<String, Long>()

    @JvmStatic
    fun register() {
        OPEN_KEY = AlpakaKeyBinds.register(KeyMapping("key.alpaka.session_recap", InputConstants.Type.KEYBOARD,
            InputConstants.UNKNOWN.value, AlpakaKeyCategory.CATEGORY))
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> end(System.currentTimeMillis()) }
        ClientLifecycleEvents.CLIENT_STOPPING.register { end(System.currentTimeMillis()) }
        // The action bar before other mods rewrite it: SkyHanni can cut the skill part out of it.
        // A line read here and again as cancelled is the same reading, which counts nothing twice.
        ClientReceiveMessageEvents.ALLOW_GAME.register { message, overlay ->
            if (overlay) onActionBar(message)
            true
        }
        ClientReceiveMessageEvents.GAME.register { message, overlay -> if (!overlay) onChat(message) }
        // Lines another mod's filter hides still happened.
        ClientReceiveMessageEvents.GAME_CANCELED.register { message, overlay ->
            if (overlay) onActionBar(message) else onChat(message)
        }
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ -> if (screen is DisconnectedScreen) kicked = true }
        // A session the game did not get to finish: it crashed or was killed.
        SessionStore.takeCurrent()?.let { crashed ->
            if (crashed.endMs <= 0L) crashed.endMs = maxOf(crashed.savedMs, crashed.startMs)
            if (RecapStats.skyblockMs(crashed) >= RecapStats.MIN_SESSION_MS) SessionStore.add(crashed)
        }
    }

    /** The session being played, or null; what the key's "so far" shows. */
    @JvmStatic
    fun live(): SessionRecord? = current?.also { sync(it, System.currentTimeMillis()) }

    /**
     * Adds coins made in [activity] to the session's profit by activity. For a profit tracker that
     * knows what the purse alone cannot tell, such as items worth coins; the recap shows the list as a
     * section of its own.
     */
    @JvmStatic
    fun recordProfit(activity: String, coins: Double) {
        val r = current ?: return
        if (activity.isBlank() || !coins.isFinite() || coins == 0.0) return
        r.profit.merge(activity, coins, Double::plus)
    }

    /** A slayer boss the slayer tracker counted, at the tier the sidebar last showed. */
    @JvmStatic
    fun onSlayerKill(type: SlayerType?, tier: Int) {
        val r = current ?: return
        if (type == null || type == SlayerType.GUARDIAN) return
        r.slayer.merge("${type.name}:${tier.coerceIn(0, 5)}", 1, Int::plus)
    }

    // ------------------------------------------------------------------ session start and end

    private fun start(mc: Minecraft, now: Long) {
        val user = mc.user
        val accountId = user.profileId.toString()
        val resumed = lastEnded?.takeIf { !it.seen && it.accountId == accountId && now - it.endMs < CONTINUE_MS }
        val r = if (resumed != null) {
            SessionStore.remove(resumed)
            if (pending === resumed) pending = null
            resumed.endMs = 0L
            ledger.resume(resumed.coins.gained, resumed.coins.lost, resumed.coins.deposited,
                resumed.coins.withdrawn, resumed.coins.purseStart)
            resumed
        } else {
            ledger.resume(0.0, 0.0, 0.0, 0.0, null)
            SessionRecord().also {
                it.startMs = now
                it.accountId = accountId
            }
        }
        r.account = user.name
        lastEnded = null
        current = r
        ledger.onCount = { _, at -> timeline(r, at) }
        lastStepMs = now
        lastSaveMs = now
        level = null
        island = null
        unassignedMs = 0L
        profile = null
        kicked = false
        if (AlpakaConfig.instance.allowApiCalls) {
            ItemIcons.ready()
            ItemNames.refresh()
            ItemPrices.refresh()
        }
    }

    private fun end(now: Long) {
        val r = current ?: return
        ledger.flush(now)
        step(now, onSkyblock = false, ended = true)
        current = null
        r.endMs = now
        sync(r, now)
        ledger.onCount = null
        skills.rebase()
        unresolved.clear()
        recentRare.clear()
        lastRun = null
        floorLine = null
        SessionStore.clearCurrent()
        lastEnded = r
        // Hypixel's lobbies alone make no SkyBlock session.
        if (RecapStats.skyblockMs(r) < RecapStats.MIN_SESSION_MS) return
        SessionStore.add(r)
        pending = r
    }

    /** Copies what the counters hold into the record. */
    private fun sync(r: SessionRecord, now: Long) {
        r.coins.gained = ledger.gained
        r.coins.lost = ledger.lost
        r.coins.deposited = ledger.deposited
        r.coins.withdrawn = ledger.withdrawn
        r.coins.purseStart = ledger.first
        r.coins.purseEnd = ledger.last
        r.approximateSkills = skills.approximate.filterTo(ArrayList()) { r.skills.containsKey(it) }
        if (r.coinTimeline.isNotEmpty() || r.coins.net != 0.0) timeline(r, now)
    }

    /**
     * The net coins at [at], as the point of its minute. A change counts a few seconds after it
     * happened, possibly once the next minute has its point; it then goes into that point.
     */
    private fun timeline(r: SessionRecord, at: Long) {
        val last = r.coinTimeline.lastOrNull()
        val minute = maxOf(minuteOf(r, at), last?.minute ?: 0)
        if (last != null && last.minute == minute) last.net = ledger.net
        else r.coinTimeline += SessionRecord.CoinPoint(minute, ledger.net)
    }

    // ------------------------------------------------------------------ every tick

    private fun tick(mc: Minecraft) {
        var pressed = false
        while (OPEN_KEY?.consumeClick() == true) pressed = true
        val cfg = AlpakaConfig.instance
        val now = System.currentTimeMillis()

        if (mc.level == null) {
            // Between two servers a reconfiguration may leave no world for a moment; only a closed
            // connection ends the session (the disconnect event usually has already).
            if (current != null && mc.connection == null) end(now)
            showPending(mc, now)
            return
        }
        if (!cfg.sessionRecapEnabled) {
            if (current != null) end(now)
            return
        }
        if (pressed && mc.gui.screen() == null) open(mc, null)

        if (current == null) {
            if (!SkyblockUtils.isOnSkyblock()) return
            start(mc, now)
        }
        val session = current ?: return
        ledger.tick(now)
        if (++ticks % UPDATE_TICKS != 0) return

        val onSkyblock = SkyblockUtils.isOnSkyblock()
        step(now, onSkyblock, ended = false)
        if (onSkyblock) {
            checkProfile(now, session)
            RecapParse.purse(SkyblockUtils.getSidebarLines())?.let { ledger.purse(it, now) }
        }
        resolveDrops(now)
        if (now - lastSaveMs >= SAVE_MS) {
            lastSaveMs = now
            sync(session, now)
            session.savedMs = now
            SessionStore.saveCurrent(session)
        }
    }

    /**
     * Gives the time since the last step to the island the player is on. After a world change the tab
     * list is not read for a moment, as it may still name the island just left; that time goes to the
     * island once it is known.
     */
    private fun step(now: Long, onSkyblock: Boolean, ended: Boolean) {
        val r = current ?: return
        val dt = (now - lastStepMs).coerceIn(0L, MAX_STEP_MS)
        lastStepMs = now
        val world = Minecraft.getInstance().level
        if (ended || world !== level?.get()) {
            // The moments of the world just left without a name go to its island, or to SkyBlock;
            // the last ones before leaving to where the player was.
            val place = island ?: if (unassignedMs > 0L) UNKNOWN_ISLAND else SessionRecord.OUTSIDE
            if (unassignedMs > 0L || ended) r.islands.merge(place, unassignedMs + (if (ended) dt else 0L), Long::plus)
            unassignedMs = 0L
            if (ended) return
            level = world?.let { WeakReference(it) }
            island = null
            worldSinceMs = now
            floorLine = null
        }
        if (!onSkyblock) {
            r.islands.merge(SessionRecord.OUTSIDE, dt, Long::plus)
            return
        }
        if (island == null && now - worldSinceMs >= Islands.SETTLE_MS) {
            island = Islands.fromTabLines(SkyblockUtils.getTabListLines())
        }
        val here = island
        if (here == null) {
            unassignedMs += dt
            return
        }
        r.islands.merge(here, dt + unassignedMs, Long::plus)
        unassignedMs = 0L
    }

    /** A switch to another profile: its purse and skills are not this one's to compare with. */
    private fun checkProfile(now: Long, r: SessionRecord) {
        val announced = SkyblockProfileTracker.current ?: return
        if (announced == profile) return
        if (profile != null) {
            ledger.rebase(now)
            skills.rebase()
        }
        profile = announced
        r.profile = announced.split(' ').joinToString(" ") { word ->
            word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
        }
    }

    // ------------------------------------------------------------------ what the game shows

    private fun onActionBar(message: Component) {
        val r = current ?: return
        val text = SkyblockUtils.cleanColor(message.string)
        for (reading in RecapParse.skillReadings(text)) {
            if (reading.percent != null && !skills.knowsLevel(reading.skill)) readTabLevels()
            val gained = skills.read(reading)
            if (gained > 0.0 && gained.isFinite()) r.skills.merge(reading.skill, gained, Double::plus)
        }
    }

    /** The levels the tab list's Skills widget shows, for percentages on the action bar. */
    private fun readTabLevels() {
        for (line in SkyblockUtils.getTabListLines()) {
            val (skill, level) = RecapParse.tabSkillLevel(line) ?: continue
            skills.level(skill, level)
        }
    }

    private fun onChat(message: Component) {
        val r = current ?: return
        val text = SkyblockUtils.cleanColor(message.string)
        val now = System.currentTimeMillis()

        RecapParse.bankTransfer(text)?.let {
            ledger.transfer(it, now)
            return
        }
        RecapParse.levelUp(text)?.let { up ->
            skills.level(up.skill, up.to)
            val span = r.levelUps[up.skill]
            if (span == null) r.levelUps[up.skill] = SessionRecord.LevelSpan(up.from, up.to)
            else span.to = maxOf(span.to, up.to)
            return
        }
        RecapParse.floorLine(text)?.let {
            floorLine = it
            return
        }
        RecapParse.teamScore(text)?.let { (score, grade) ->
            val run = SessionRecord.DungeonRun()
            run.floor = DungeonState.floor ?: floorLine ?: ""
            run.score = score
            run.grade = grade
            run.minute = minuteOf(r, now)
            r.dungeons += run
            lastRun = run
            lastRunAtMs = now
            return
        }
        val run = lastRun?.takeIf { now - lastRunAtMs < RUN_LINES_MS }
        if (run != null) {
            RecapParse.defeatedSeconds(text)?.let {
                if (run.seconds == null) run.seconds = it
                return
            }
            RecapParse.catacombsXp(text)?.let {
                r.skills.merge("Catacombs", it, Double::plus)
                return
            }
        }
        if (RecapParse.kuudraDown(text)) {
            val tier = RecapParse.kuudraTier(SkyblockUtils.getSidebarLines()) ?: 0
            r.kuudra.merge(tier.toString(), 1, Int::plus)
            return
        }
        val player = Minecraft.getInstance().user.name
        RareDrops.parse(text, player)?.let { found -> onDrop(r, message, text, found, now) }
    }

    private fun onDrop(r: SessionRecord, message: Component, text: String, found: RareDrops.Found, now: Long) {
        // A dye is announced to the whole lobby and a chest's reward may be listed again; one each.
        if (found.kind == RareDrops.Kind.DYE || found.kind == RareDrops.Kind.DUNGEON) {
            recentRare.entries.removeIf { now - it.value > RUN_LINES_MS }
            if (recentRare.put(found.name.lowercase(Locale.ROOT), now) != null) return
        }
        val color = RareDropAnimation.colorAt(message, found.nameStart) ?: -1
        val amount = RecapParse.dropAmount(text)
        val existing = r.drops.firstOrNull { it.name == found.name && it.color == color && it.kind == found.kind.name }
        if (existing != null) {
            existing.count += amount
            return
        }
        val drop = SessionRecord.Drop()
        drop.name = found.name
        drop.kind = found.kind.name
        drop.tier = RecapParse.dropTier(found.heading)
        drop.color = color
        drop.count = amount
        drop.minute = minuteOf(r, now)
        r.drops += drop
        if (!resolve(drop)) unresolved += drop to now
    }

    /** Looks up the drop's id and price; true once both are known, or nothing more can be known. */
    private fun resolve(drop: SessionRecord.Drop): Boolean {
        if (!AlpakaConfig.instance.allowApiCalls) return true
        val kind = runCatching { RareDrops.Kind.valueOf(drop.kind) }.getOrDefault(RareDrops.Kind.DROP)
        if (drop.id == null) drop.id = RareDropAnimation.idFor(kind, drop.name, drop.color.takeIf { it >= 0 })
        val id = drop.id ?: return false
        if (drop.price == null) drop.price = ItemPrices.quote(id)?.price()?.takeIf { it > 0.0 }
        return drop.price != null
    }

    private fun resolveDrops(now: Long) {
        if (unresolved.isEmpty() || ticks % (UPDATE_TICKS * 5) != 0) return
        unresolved.removeAll { (drop, since) -> resolve(drop) || now - since > RESOLVE_MS }
    }

    private fun minuteOf(r: SessionRecord, now: Long) = ((now - r.startMs) / 60_000L).toInt().coerceAtLeast(0)

    // ------------------------------------------------------------------ showing it

    /** Opens the recap: the session being played, or the last one. */
    @JvmStatic
    fun open(mc: Minecraft, parent: Screen?) {
        mc.gui.setScreen(SessionRecapScreen(parent, live() ?: SessionStore.sessions().firstOrNull()))
    }

    /**
     * Opens an ended session's recap in the first menu after it: the title screen, the main menu, or
     * the server list unless a disconnect screen came first (after a kick the player wants back in,
     * and the session goes on if they are quick). At the start of the game, the one a last game left
     * unseen, unless Quick Join is about to connect.
     */
    private fun showPending(mc: Minecraft, now: Long) {
        val cfg = AlpakaConfig.instance
        if (mc.gui.overlay() != null) return
        val screen = mc.gui.screen() ?: return
        val menu = screen is TitleScreen || screen is CustomMainMenuScreen
        if (!launchChecked && menu) {
            launchChecked = true
            if (pending == null && !(cfg.quickJoinEnabled && cfg.quickJoinOnLaunch)) {
                pending = SessionStore.sessions().firstOrNull()?.takeIf { !it.seen && now - it.endMs < SHOW_AT_LAUNCH_MS }
            }
        }
        val r = pending ?: return
        if (!cfg.sessionRecapEnabled || !cfg.sessionRecapShowAfterLeaving) {
            pending = null
            return
        }
        if (!menu && !(screen is JoinMultiplayerScreen && !kicked)) return
        pending = null
        mc.gui.setScreen(SessionRecapScreen(screen, r))
    }

    /** Marks a finished session as seen, so it does not open by itself again. */
    @JvmStatic
    fun markSeen(r: SessionRecord) {
        if (r.seen || r === current) return
        r.seen = true
        SessionStore.update(r)
    }
}
