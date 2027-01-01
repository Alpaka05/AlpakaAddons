package net.alpaka.addons.features.playernotes

import com.mojang.blaze3d.platform.InputConstants
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import net.alpaka.addons.client.AlpakaKeyBinds
import net.alpaka.addons.client.AlpakaKeyCategory
import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.notification.AlpakaNotifications
import net.alpaka.addons.utils.AlpakaPrefix
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.command.v2.ClientCommands
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.commands.suggestions.SuggestionContext
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.Style
import java.util.Optional
import java.util.UUID

/**
 * Player Notes: private tags and a line of text on other players, shown where they are met: in the
 * Party Finder, the tab list, chat, and as a notice when a noted player joins the party.
 *
 * Everything stays on this computer ([PlayerNotesStore]); nothing here sends anything to the server.
 * The notes are opened with a right-click on a name in chat, the key over a Party Finder group or
 * anywhere else, and "/anote [player]".
 *
 * Unlike SkyHanni's Marked Players this marks nobody in the world: no glow, no highlight. A note is
 * for reading the moment a name comes up, not for spotting someone.
 */
object PlayerNotesFeature {
    @JvmField var KEY: KeyMapping? = null

    private var ticks = 0
    /** When each noted player last raised the party notice, so a join and the party list after it raise one. */
    private val noticed = HashMap<String, Long>()
    private const val NOTICE_GAP_MS = 30_000L

    @JvmStatic fun enabled() = AlpakaConfig.instance.playerNotesEnabled
    @JvmStatic fun chatEnabled() = enabled() && AlpakaConfig.instance.playerNotesChat
    @JvmStatic fun tabListEnabled() = enabled() && AlpakaConfig.instance.playerNotesTabList
    @JvmStatic fun partyFinderEnabled() = enabled() && AlpakaConfig.instance.playerNotesPartyFinder
    @JvmStatic fun partyNoticeEnabled() = enabled() && AlpakaConfig.instance.playerNotesPartyNotice

    @JvmStatic
    fun register() {
        PlayerNotesStore.load()
        // Unbound until the player picks a key, like every key of the mod.
        KEY = AlpakaKeyBinds.register(KeyMapping("key.alpaka.player_notes", InputConstants.Type.KEYBOARD,
            InputConstants.UNKNOWN.value, AlpakaKeyCategory.CATEGORY))

        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
        ClientReceiveMessageEvents.GAME.register { message, overlay -> if (!overlay) onChat(message) }
        ItemTooltipCallback.EVENT.register { stack, _, _, lines -> PartyFinderNotes.tooltip(stack, lines) }
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen !is AbstractContainerScreen<*>) return@register
            ScreenKeyboardEvents.allowKeyPress(screen).register { s, event ->
                val key = KEY
                key == null || !key.matches(event) || !PartyFinderNotes.keyPressed(s)
            }
            ScreenMouseEvents.allowMouseClick(screen).register { s, event ->
                val key = KEY
                key == null || !key.matchesMouse(event) || !PartyFinderNotes.keyPressed(s)
            }
        }
        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            for (alias in arrayOf("alpakanote", "anote")) dispatcher.register(command(alias))
        }
    }

    private fun tick(mc: Minecraft) {
        var pressed = false
        // Drained while switched off too, so a press from then does nothing once it is on.
        while (KEY?.consumeClick() == true) pressed = true
        if (!enabled()) return
        if (pressed && mc.gui.screen() == null && mc.player != null) openList(null, "")
        if (ticks++ % 40 == 0) observePlayers(mc)
    }

    /**
     * Hands the players of the server's list to the store, which fills in the accounts of notes known
     * by name only and follows name changes. On Hypixel the list holds the players around you,
     * hidden ones too, under their real accounts; NPCs and SkyBlock's tab rows are accounts of
     * another kind (not version 4) and are left out.
     */
    private fun observePlayers(mc: Minecraft) {
        if (PlayerNotesStore.isEmpty()) return
        val connection = mc.connection ?: return
        for (info in connection.onlinePlayers) {
            val profile = info.profile
            val id = profile.id() ?: continue
            val name = profile.name() ?: continue
            if (id.version() != 4) continue
            if (PlayerNotesStore.find(id, null) == null && PlayerNotesStore.findByName(name) == null) continue
            val skin = profile.properties()["textures"].firstOrNull()
            PlayerNotesStore.observe(name, id, skin?.value(), skin?.signature())
        }
    }

    // ------------------------------------------------------------------------------------ chat

    private fun onChat(message: Component) {
        if (!enabled() || PlayerNotesStore.isEmpty()) return
        learnAccounts(message)
        if (!partyNoticeEnabled()) return
        val text = message.string.let { if (it.indexOf('§') < 0) it else it.replace(Regex("§."), "") }
        if (text.length > 400) return
        for (line in text.split('\n')) {
            for (name in PlayerNames.partyJoins(line)) notice(name)
        }
    }

    /**
     * Hypixel's friend list puts "/viewprofile <account>" on every name, with "Click here to view
     * Name's profile" over it: an account for a name, read where it already is.
     */
    private fun learnAccounts(message: Component) {
        message.visitWithoutResult({ style: Style, _: String ->
            val click = style.clickEvent as? ClickEvent.RunCommand
            val id = click?.let { PlayerNames.viewProfileId(it.command()) }
            val hover = style.hoverEvent as? HoverEvent.ShowText
            if (id != null && hover != null) {
                PlayerNames.fromProfileHover(hover.value().string.replace(Regex("§."), ""))?.let { name ->
                    if (PlayerNotesStore.find(id, null) != null || PlayerNotesStore.findByName(name) != null) {
                        PlayerNotesStore.observe(name, id, null, null)
                    }
                }
            }
            Optional.empty()
        }, Style.EMPTY)
    }

    /** The quiet notice that a noted player is now in the party, with what the note says. */
    private fun notice(name: String) {
        val note = PlayerNotesStore.findByName(name) ?: return
        val key = PlayerNames.key(name)
        val now = System.currentTimeMillis()
        if (now - (noticed[key] ?: 0L) < NOTICE_GAP_MS) return
        noticed[key] = now
        val lines = ArrayList<Component>()
        if (PlayerNotesStore.tagsOf(note).isNotEmpty()) lines.add(NoteText.tags(note))
        if (note.text.isNotBlank()) lines.add(Component.literal(note.text.trim()).withColor(0xBDBDBD))
        AlpakaNotifications.sendLines("${note.name.ifEmpty { name }} Is in Your Party", lines, NoteText.color(note))
    }

    // ----------------------------------------------------------------------------- the screens

    /** A player to write about: the name, and the account when the game knows it. */
    data class Target(val name: String, val id: UUID?)

    /** The account the game knows for a name: from the server's player list, if the player is around. */
    @JvmStatic
    fun accountOf(name: String): UUID? {
        val info = Minecraft.getInstance().connection?.getPlayerInfo(name) ?: return null
        return info.profile.id()?.takeIf { it.version() == 4 && info.profile.name().equals(name, ignoreCase = true) }
    }

    /** Opens the note editor on [names], the first one shown; [parent] comes back when it closes. */
    @JvmStatic
    fun openEditor(parent: Screen?, names: List<String>) {
        val targets = names.filter { PlayerNames.isName(it) }.distinctBy { PlayerNames.key(it) }.map { Target(it, accountOf(it)) }
        if (targets.isEmpty()) return
        Minecraft.getInstance().gui.setScreen(PlayerNoteScreen(parent, targets))
    }

    /**
     * The window to go back to when a note window closes. A menu only while it is still the one open:
     * the server may have closed it meanwhile, and a dead menu must not come back.
     */
    @JvmStatic
    fun returnTo(parent: Screen?): Screen? {
        if (parent is AbstractContainerScreen<*>) {
            val player = Minecraft.getInstance().player ?: return null
            if (player.containerMenu !== parent.menu) return null
        }
        return parent
    }

    /** After notes changed: chat lines already shown get their hovers again. Tab list and tooltips follow by themselves. */
    @JvmStatic
    fun notesChanged() {
        if (chatEnabled()) GuiFont.refreshChat()
    }

    /** Opens the list of every note, with [search] already typed in. */
    @JvmStatic
    fun openList(parent: Screen?, search: String) {
        Minecraft.getInstance().gui.setScreen(PlayerNotesScreen(parent, search, false))
    }

    // -------------------------------------------------------------------------------- command

    private fun command(alias: String): LiteralArgumentBuilder<FabricClientCommandSource> =
        ClientCommands.literal(alias)
            .executes { later { openList(null, "") } }
            .then(ClientCommands.argument("player", StringArgumentType.word())
                .suggests { _, builder -> SuggestionContext.suggest(suggestions(), builder) }
                .executes { context ->
                    val name = StringArgumentType.getString(context, "player")
                    later {
                        if (!enabled()) {
                            AlpakaPrefix.send(Component.literal("§7Player Notes are switched off: §f/aa player notes"))
                        } else if (!PlayerNames.isName(name)) {
                            AlpakaPrefix.send(Component.literal("§7That is no player name: §f$name"))
                        } else {
                            openEditor(null, listOf(PlayerNotesStore.findByName(name)?.name ?: name))
                        }
                    }
                })

    /** The noted players first, then the players around: the names worth completing. */
    private fun suggestions(): List<String> {
        val out = LinkedHashMap<String, String>()
        for (note in PlayerNotesStore.all()) if (note.name.isNotEmpty()) out.putIfAbsent(PlayerNames.key(note.name), note.name)
        Minecraft.getInstance().connection?.onlinePlayers?.forEach { info ->
            val name = info.profile.name()
            if (info.profile.id()?.version() == 4 && PlayerNames.isName(name)) out.putIfAbsent(PlayerNames.key(name), name)
        }
        return out.values.toList()
    }

    /** Runs after the command, once the chat screen it was typed in has closed. */
    private fun later(action: () -> Unit): Int {
        Minecraft.getInstance().execute(action)
        return 1
    }
}
