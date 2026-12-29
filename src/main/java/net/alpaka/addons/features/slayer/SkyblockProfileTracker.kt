package net.alpaka.addons.features.slayer

import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.config.AlpakaConfig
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
     * The profile [account] played last, from an earlier session if none was announced yet. Only a
     * guess, since the profile can be switched elsewhere: fine for picking what to show, never for
     * deciding where something is filed.
     */
    fun lastPlayedBy(account: String): String? =
        currentFor(account) ?: AlpakaConfig.instance.lastSkyblockProfiles[account]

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
        val match = PROFILE_PATTERN.find(clean) ?: return
        val name = match.groups["profile"]?.value?.trim()?.lowercase() ?: return
        if (name.isEmpty()) return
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
        if (account != null) rememberLastPlayed(account, name)
    }

    /** Forgets the profile, for a disconnect. The next join announces it again. */
    @JvmStatic
    fun clear() {
        current = null
        announcedFor = null
    }
}
