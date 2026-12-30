package net.alpaka.addons.features.slayer

import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.config.AlpakaStats
import net.alpaka.addons.features.chat.MessageAlerts
import net.alpaka.addons.features.sound.CustomSoundFeature
import net.alpaka.addons.mixin.PlayerTabOverlayAccessor
import net.alpaka.addons.utils.DungeonState
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component

/**
 * The time left on Smoldering Polarization - the slayer buff a Re-heated Gummy Polar Bear gives -
 * for the slayer HUD's "Bear" line.
 *
 * While the tab list names the effect, in the Active Effects widget or the footer, the line shows
 * exactly what Hypixel writes there, `Smoldering Polarization I: 1h 12m`. Hypixel does not refresh
 * the tab on the minute, so a countdown of our own on screen kept being pulled back and forth
 * against it.
 *
 * But neither place names every effect: with many active, the bear is often in none of them, so a
 * missing line does not mean the effect is over. A [BearTimer] runs along for that case. A bear's
 * chat line adds its hour, the tab list corrects it whenever it does name the effect, and only when
 * the timer has run out as well does the effect count as inactive.
 *
 * A bear eaten before the mod could see it leaves nothing to go by. That is [unclear], not inactive.
 */
object SmolderingPolarization {

    /** How often the tab list is read and the timer moved on. */
    private const val READ_INTERVAL_TICKS = 20

    /** A gap longer than this between two reads was not played, e.g. a computer that slept. */
    private const val LONGEST_GAP_MS = 60_000L

    /** How often the running timer is written, in case the game does not get to close properly. */
    private const val SAVE_INTERVAL_MS = 5 * 60_000L

    /** How many reads in a row have to be unclear before chat says so; the tab list fills in after a join. */
    private const val UNCLEAR_READS = 15

    private var ticks = 0

    private var timer = BearTimer()

    /** The "account/profile" [timer] belongs to; effects are per profile. */
    private var timerKey: String? = null

    /** When the timer was last moved on, or 0 while the effect stands still. */
    private var lastReadMs = 0L
    private var lastSaveMs = 0L

    /** The time to show, e.g. "1h 12m"; null while the effect is not active. */
    @JvmStatic
    var shownTime: String? = null
        private set

    /** Whether the effect may be active without the mod knowing: never seen, and the tab list does not name every effect. */
    @JvmStatic
    var unclear: Boolean = false
        private set

    private var unclearReads = 0

    /** The profiles chat was already told about being unclear, once each per game start. */
    private val toldUnclear = HashSet<String>()

    @JvmStatic
    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
        ClientReceiveMessageEvents.GAME.register { message, overlay -> if (!overlay) onChat(message) }
        // The same line hidden from chat by another mod still counts.
        ClientReceiveMessageEvents.GAME_CANCELED.register { message, overlay -> if (!overlay) onChat(message) }
    }

    private fun tick(mc: Minecraft) {
        if (++ticks % READ_INTERVAL_TICKS != 0) return
        if (mc.player == null || !SkyblockUtils.isOnSkyblock()) {
            lastReadMs = 0L
            shownTime = null
            unclear = false
            unclearReads = 0
            return
        }
        val now = System.currentTimeMillis()
        switchTo(profileKey(mc))

        // Effects stand still in the Catacombs.
        val elapsed = if (lastReadMs == 0L || DungeonState.inDungeon()) 0L else now - lastReadMs
        lastReadMs = now
        val wasActive = timer.remainingMs > 0L
        if (elapsed in 1..LONGEST_GAP_MS) timer.advance(elapsed)

        val cfg = AlpakaConfig.instance
        // Without the "Bear" line, its messages and its alert nothing needs the tab list, so it is left alone.
        val needed = cfg.slayerHudShowBear || cfg.slayerHudBearMessages || cfg.slayerHudBearAlert
        val lines = if (cfg.slayerHudEnabled && needed) readTabList(mc) else emptyList()
        val tabTime = lines.firstNotNullOfOrNull { BearTimer.tabTime(it) }
        if (tabTime != null) timer.follow(tabTime, now)
        shownTime = tabTime ?: timer.text()
        unclear = !timer.known && !BearTimer.namesEveryEffect(lines)

        val active = timer.remainingMs > 0L
        if (active != wasActive || (active && now - lastSaveMs >= SAVE_INTERVAL_MS)) save()

        if (!cfg.slayerHudEnabled) return
        if (wasActive && !active) tellRanOut(cfg)
        if (cfg.slayerHudBearMessages) tellIfUnclear(cfg)
    }

    /** Says that the effect is over: in chat, and with a title and a sound, as the line alone is easily missed. */
    @JvmStatic
    fun tellRanOut(cfg: AlpakaConfig) {
        if (cfg.slayerHudBearMessages) SlayerDropTracker.sendModMessage("§cYour Re-heated Gummy Polar Bear ran out.")
        if (!cfg.slayerHudBearAlert) return
        MessageAlerts.showTitle("Polar Bear Ran Out")
        CustomSoundFeature.playNotificationSound(cfg.notificationSoundIndex)
    }

    /** Says once that the effect cannot be told, and only during a quest it matters for. */
    private fun tellIfUnclear(cfg: AlpakaConfig) {
        val quest = SlayerQuestDetector.activeType
        val matters = quest != null && (!cfg.slayerHudBearBlazeOnly || quest == SlayerType.BLAZE)
        unclearReads = if (unclear && matters) unclearReads + 1 else 0
        if (unclearReads < UNCLEAR_READS || !toldUnclear.add(timerKey ?: return)) return
        SlayerDropTracker.sendModMessage(
            "§eCan't tell whether a Re-heated Gummy Polar Bear is active: §7the tab list doesn't show it. Check §f/effects§7."
        )
    }

    /** The tab list's lines and its footer's, color codes stripped. */
    private fun readTabList(mc: Minecraft): List<String> {
        val footer = (mc.gui.hud.tabList as PlayerTabOverlayAccessor).`alpaka$getFooter`()
        return SkyblockUtils.getTabListLines() + (footer?.string?.split('\n')?.map(SkyblockUtils::cleanColor) ?: emptyList())
    }

    private fun onChat(message: Component) {
        val line = SkyblockUtils.cleanColor(message.string)
        val ate = BearTimer.isBearEaten(line)
        if (!ate && !BearTimer.isEffectsCleared(line)) return
        val mc = Minecraft.getInstance()
        if (!SkyblockUtils.isOnSkyblock()) return
        switchTo(profileKey(mc))
        if (ate) timer.ate(System.currentTimeMillis()) else timer.clear()
        save()
    }

    /** The account and profile in play; the profile is empty for an account whose profile was never announced. */
    private fun profileKey(mc: Minecraft): String =
        "${mc.user?.profileId}/${AlpakaStats.currentProfileLabel().lowercase()}"

    /** Puts the timer of the profile in play in place of the last one's. */
    private fun switchTo(key: String) {
        if (key == timerKey) return
        save()
        timerKey = key
        timer = BearTimer(AlpakaConfig.instance.smolderingPolarizationMs[key])
        unclearReads = 0
        lastSaveMs = System.currentTimeMillis()
    }

    /** Writes the timer to the config if it moved since the last time; also called on disconnect and exit. */
    @JvmStatic
    fun save() {
        val key = timerKey ?: return
        if (!timer.known) return
        lastSaveMs = System.currentTimeMillis()
        val saved = AlpakaConfig.instance.smolderingPolarizationMs
        val left = timer.remainingMs
        if (left == saved[key]) return
        saved[key] = left
        AlpakaConfig.save()
    }
}
