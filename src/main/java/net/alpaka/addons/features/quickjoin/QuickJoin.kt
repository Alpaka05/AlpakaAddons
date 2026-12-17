package net.alpaka.addons.features.quickjoin

import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.mainmenu.CustomMainMenuScreen
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.ConnectScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.client.multiplayer.ServerData
import net.minecraft.client.multiplayer.ServerList
import net.minecraft.client.multiplayer.resolver.ServerAddress

/**
 * Quick Join: onto Hypixel as soon as the game has started. Going on into SkyBlock is left to
 * SkyHanni's Auto Join SkyBlock.
 */
object QuickJoin {

    /** Whether the first main menu of this launch has been seen, or a server joined before it. */
    private var launchHandled = false

    @JvmStatic
    fun register() {
        // A server joined before the first main menu (a quick-play launch) counts as handled.
        ClientPlayConnectionEvents.JOIN.register { _, _, _ -> launchHandled = true }
        ClientTickEvents.END_CLIENT_TICK.register { if (!launchHandled) tickLaunch(it) }
    }

    /** Connects to [ip] the way the server list would, with the player's own entry if there is one. */
    @JvmStatic
    fun connect(parent: Screen, mc: Minecraft, ip: String) {
        // The player's own server-list entry when there is one, as the server list itself would
        // join: its resource pack choice stands. A fresh entry is always set to prompt, so Hypixel's
        // pack was asked about again on every join from here.
        val data = savedEntryFor(mc, ip)
            ?: ServerData(if (ip.contains("alpha")) "Hypixel Alpha" else "Hypixel Network", ip, ServerData.Type.OTHER)
        ConnectScreen.startConnecting(parent, mc, ServerAddress.parseString(ip), data, false, null)
    }

    /** Once the first main menu is up, connects to Hypixel if Quick Join is on. */
    private fun tickLaunch(mc: Minecraft) {
        val screen = mc.gui.screen()
        if (mc.gui.overlay() != null || mc.level != null) return
        if (screen !is TitleScreen && screen !is CustomMainMenuScreen) return
        launchHandled = true
        // Shift is the way out for a launch that should stay in the menu, for singleplayer say.
        if (!AlpakaConfig.instance.quickJoinEnabled || mc.hasShiftDown()) return
        connect(screen, mc, "mc.hypixel.net")
    }

    /** The first server-list entry for the same Hypixel network as [ip], or null; alpha only matches alpha. */
    private fun savedEntryFor(mc: Minecraft, ip: String): ServerData? {
        val wanted = hostOf(ip)
        val alpha = wanted.startsWith("alpha.")
        val list = ServerList(mc)
        list.load()
        for (i in 0 until list.size()) {
            val entry = list.get(i)
            val host = hostOf(entry.ip)
            val same = if (alpha) host == wanted else isHypixel(host) && !host.startsWith("alpha.")
            if (same) return entry
        }
        return null
    }

    private fun isHypixel(host: String): Boolean = host == "hypixel.net" || host.endsWith(".hypixel.net")

    private fun hostOf(ip: String): String = ip.trim().lowercase().substringBefore(':').trimEnd('.')
}
