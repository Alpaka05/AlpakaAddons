package net.alpaka.addons.features.rpghud

/**
 * Tells Hypixel's action bar from other overlay text on its way through Fabric's message events.
 *
 * Two things make that harder than listening for one event. Other mods rewrite the action bar at
 * MODIFY_GAME (Skyblocker's status bars and SkyHanni take health and mana out), so it has to be
 * read at ALLOW_GAME, and a mod that cancels there before this one's turn only leaves
 * GAME_CANCELED to read it from. And since 26.3 a client-side overlay message
 * (`LocalPlayer.sendOverlayMessage`) runs through the same events as the server's, so the packet
 * handler marks the server's with [serverPacket]; anything else is some mod's notice.
 *
 * Messages are compared by identity, which is why this takes them as plain objects.
 */
internal class BarRouting {

    private var fromServer = false
    /** Until the packet hook has run once nothing proves it exists; every message then counts as the server's. */
    private var hookSeen = false
    /** The action bar ALLOW_GAME has read and the later events have not seen yet. */
    private var readAtAllow: Any? = null
    private var handed: Any? = null
    private var handedPlain: String? = null

    /** Around the server's overlay packet: [inside] true before the events run, false after. */
    fun serverPacket(inside: Boolean) {
        hookSeen = true
        fromServer = inside
    }

    private fun servers(): Boolean = fromServer || !hookSeen

    /** ALLOW_GAME. True when [message] is the action bar and is to be read now, unmodified. */
    fun allow(message: Any): Boolean {
        if (!servers()) return false
        readAtAllow = message
        return true
    }

    /**
     * GAME, with the message as vanilla is about to be handed it; [plain] is its text, or null
     * where nobody will ask. True when it still has to be read because ALLOW_GAME never saw it.
     */
    fun game(message: Any, plain: String?): Boolean {
        if (!servers()) return false
        val unread = readAtAllow == null
        readAtAllow = null
        handed = message
        handedPlain = plain
        return unread
    }

    /** GAME_CANCELED. True when [message] has to be read here because ALLOW_GAME never saw it. */
    fun canceled(message: Any): Boolean {
        if (!servers()) return false
        val unread = readAtAllow !== message
        readAtAllow = null
        return unread
    }

    /** Whether an overlay message vanilla is showing is the action bar that came through [game]. */
    fun isActionBar(message: Any, plain: String): Boolean = message === handed || plain == handedPlain

    /** A new world: nothing handed over before belongs to it. */
    fun reset() {
        readAtAllow = null
        handed = null
        handedPlain = null
    }
}
