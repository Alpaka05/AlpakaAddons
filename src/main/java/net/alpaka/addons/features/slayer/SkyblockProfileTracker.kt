package net.alpaka.addons.features.slayer

import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.resourcepack.ServerPackCache
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents

/**
 * Remembers which Skyblock profile the player is on.
 *
 * Hypixel never sends the profile to the client as data, but it does say it in chat, on every join
 * and on every switch. Those two lines are the whole source:
 *
 * ```
 * §aYou are playing on profile: §eKiwi
 * §aYour profile was changed to: §ePeach§b (Co-op)
 * ```
 *
 * Both captured from real logs, which is also where the "(Co-op)" suffix comes from - it is part of
 * the line, not part of the profile name, and has to come off or the same profile would be filed
 * under two different names depending on how it was joined.
 *
 * Registered separately from [SlayerDropTracker.onChat] on purpose: that one returns immediately
 * when the drop tracker is switched off, and the profile has to be known regardless of which
 * features are enabled.
 *
 * Listens to cancelled messages as well as delivered ones. SkyHanni's chat filter has a switch that
 * hides exactly these two lines ("profileJoin"), and it hides them by answering Fabric's
 * `ALLOW_GAME` with no - after which Fabric fires only `GAME_CANCELED` and never `GAME`. With that
 * filter on, a tracker listening to `GAME` alone never learns the profile, and every kill of the
 * session is filed under the placeholder bucket. The line still shows up in the game log because
 * SkyHanni writes hidden messages there itself, which made this very hard to see.
 */
object SkyblockProfileTracker {

    /**
     * Matches both announcements and takes the name off the end.
     *
     * The name is captured lazily so the optional "(Co-op)" is stripped rather than swallowed into
     * it. Case insensitive because only the wording is guaranteed, not its capitalisation.
     */
    private val PROFILE_PATTERN = Regex(
        """^(?:You are playing on profile|Your profile was changed to):\s*(?<profile>.+?)(?:\s*\(Co-op\))?$""",
        RegexOption.IGNORE_CASE,
    )

    /** What a switch starts with, some five seconds before "Your profile was changed to". */
    private val SWITCHING_PATTERN = Regex("""^Switching to profile (?<profile>.+?)\.{3}$""", RegexOption.IGNORE_CASE)

    /** The tab list's profile line; symbols for the kind of profile can follow the name. */
    private val TAB_PATTERN = Regex("""^\s*Profile: (?<profile>\w[\w ]*)""")

    /** A switch takes up to eleven seconds in real logs. One not confirmed after this long failed. */
    private const val SWITCH_TIMEOUT_MS = 20_000L

    /** A switch Hypixel has started but not confirmed yet. */
    private class PendingSwitch(val account: String, val profile: String, val startedAtMs: Long)

    private var pendingSwitch: PendingSwitch? = null

    /** The profile last announced, lowercased, or null before one has been seen this session. */
    var current: String? = null
        private set

    /**
     * The account the profile was announced to, as a UUID string. A profile belongs to the account
     * that was playing when Hypixel named it; after switching accounts it says nothing about the new
     * one, whose kills would otherwise be filed under the old account's profile name.
     */
    private var announcedFor: String? = null

    /** Account and profile the slayer session was last known to belong to. Outlives a disconnect. */
    private var sessionOwner: String? = null

    /** The profile announced to [account], or null when none was announced to that account. */
    fun currentFor(account: String): String? = if (account == announcedFor) current else null

    /**
     * The profile [account] is most likely on, known sooner than [currentFor]: the one a switch is
     * under way to, the announced one, the one in the tab list, and last the one played in an earlier
     * session. Only a guess, since a switch can fail and the profile can be switched elsewhere: fine
     * for picking what to show, never for deciding where something is filed.
     *
     * [tabLines] is only asked while nothing was announced. After a switch the tab list can still
     * show the old profile, and the chat knows better by then.
     */
    internal fun likelyFor(
        account: String,
        onHypixel: Boolean,
        tabLines: () -> List<String>,
        now: Long = System.currentTimeMillis(),
    ): String? {
        pendingSwitch?.let { if (it.account == account && now - it.startedAtMs in 0..SWITCH_TIMEOUT_MS) return it.profile }
        currentFor(account)?.let { return it }
        if (!onHypixel) return null
        return fromTabLines(tabLines()) ?: AlpakaConfig.instance.lastSkyblockProfiles[account]
    }

    internal fun fromTabLines(lines: List<String>): String? =
        lines.firstNotNullOfOrNull { TAB_PATTERN.find(it)?.groups?.get("profile")?.value?.trim()?.lowercase() }

    /** The profile a chat line says a switch has started to, lowercased, or null for any other line. */
    internal fun switchingTo(clean: String): String? =
        SWITCHING_PATTERN.find(clean.trim())?.groups?.get("profile")?.value?.trim()?.lowercase()

    internal fun onSwitchStarted(account: String, profile: String, now: Long = System.currentTimeMillis()) {
        pendingSwitch = PendingSwitch(account, profile, now)
    }

    /**
     * Ends the pending switch when the announcement [clean] of [profile] settles it. Right after a
     * switch has started, the "You are playing on" line of the world just joined can still come in
     * with the old profile; that one says nothing about the switch.
     */
    internal fun onAnnounced(clean: String, profile: String) {
        if (profile == pendingSwitch?.profile || clean.startsWith("Your profile was changed", ignoreCase = true)) pendingSwitch = null
    }

    internal fun rememberLastPlayed(account: String, profile: String) {
        if (AlpakaConfig.instance.lastSkyblockProfiles.put(account, profile) != profile) AlpakaConfig.save()
    }

    fun register() {
        ClientReceiveMessageEvents.GAME.register { message, overlay ->
            if (!overlay) onChat(message.string)
        }
        ClientReceiveMessageEvents.GAME_CANCELED.register { message, overlay ->
            if (!overlay) onChat(message.string)
        }
        ClientReceiveMessageEvents.CHAT.register { message, _, _, _, _ ->
            onChat(message.string)
        }
        ClientReceiveMessageEvents.CHAT_CANCELED.register { message, _, _, _, _ ->
            onChat(message.string)
        }
    }

    private fun onChat(raw: String) {
        val clean = SkyblockUtils.cleanColor(raw)
        val target = switchingTo(clean)
        if (target != null) {
            net.minecraft.client.Minecraft.getInstance().user?.profileId?.let { onSwitchStarted(it.toString(), target) }
            return
        }
        val match = PROFILE_PATTERN.find(clean) ?: return
        val name = match.groups["profile"]?.value?.trim()?.lowercase() ?: return
        if (name.isEmpty()) return
        onAnnounced(clean, name)
        val account = net.minecraft.client.Minecraft.getInstance().user?.profileId?.toString()
        // What the old profile earned is filed before the new one is known, or it lands there.
        if (current != null && (name != current || account != announcedFor)) SlayerDropTracker.settle()
        val owner = "$account/$name"
        // The session on the HUD belongs to one profile. Rejoining on the same one keeps it.
        if (sessionOwner != null && sessionOwner != owner) SlayerSessionTracker.reset()
        sessionOwner = owner
        if (name != current) {
            // Logged because the record is keyed by this: when kills land in the wrong bucket, the
            // first question is whether the profile was ever recognised.
            AlpakaAddons.LOGGER.info("Skyblock profile: {}", name)
        }
        current = name
        announcedFor = account
        // Alpha and other Skyblock servers have profiles of their own, which say nothing about the next
        // join of the real one.
        if (account != null && ServerPackCache.isMainHypixel(net.minecraft.client.Minecraft.getInstance().currentServer)) {
            rememberLastPlayed(account, name)
        }
    }

    /** Forgets the profile, for a disconnect. The next join announces it again. */
    @JvmStatic
    fun clear() {
        current = null
        announcedFor = null
        pendingSwitch = null
    }
}
