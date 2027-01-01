package net.alpaka.addons.features.playermodel

import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.market.ItemIcons
import net.alpaka.addons.features.profile.KeptPets
import net.alpaka.addons.features.profile.PetIcons
import net.alpaka.addons.features.skyblockinventory.SkyblockInventory
import net.alpaka.addons.mixin.PlayerTabOverlayAccessor
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.world.item.component.ResolvableProfile

/**
 * The pet the player has out on SkyBlock, for the Player Model HUD and the RPG HUD's pet slot: which
 * one it is, and the head it wears.
 *
 * Which pet comes from text ([PetText]): the chat lines say it the moment it changes, the tab
 * list's Pet widget says it at any time, also right after joining. The Pets and Loadouts menus mark
 * it too, and a loadout, whose chat line names no pet, brings the one its menu listed for it
 * ([CurrentEquipment]). The head comes from the NEU
 * repository ([PetIcons]) by the pet's type. Text only marks a skin with a ✦, so which skin it is
 * comes from the player's own profile as the Profile Dashboard last kept it ([KeptPets]).
 *
 * The pet in the world is no help: its name tag, "[Lv100] Silverfish", names no owner and is
 * usually switched off, so nothing tells the player's pet from the one of somebody standing by.
 *
 * Everything here reads what the client was sent. Nothing is asked of the server.
 */
object CurrentPet {

    /** Ticks between two looks at the tab list: once a second. */
    private const val POLL_TICKS = 20

    /**
     * How long the tab list is not believed after a chat line or a menu. The widget follows a pet
     * change a moment late, and until then still names the pet before.
     */
    private const val CHAT_WINS_MS = 5_000L

    private const val TAB_HEADER = "Pet:"

    private var pet: PetText.Pet? = null
    /** The pet's level, or -1 until a line says it. */
    private var level = -1
    /** The name tag for [pet] and [level], built again only when either changes. */
    private var nameTag: Component? = null
    private var toldAtMs = 0L
    private var ticks = 0

    /** Whether the last look found the player on SkyBlock; elsewhere there is no pet to show. */
    private var onSkyblock = false

    private var head: ResolvableProfile? = null

    /** Whether a chat line or the tab list has said which pet is out, or that none is, since joining SkyBlock. */
    private var known = false

    /** The pet as an item for a slot, built again only when its head or name tag changes. */
    private var item: net.minecraft.world.item.ItemStack? = null
    private var itemHead: ResolvableProfile? = null
    private var itemName: Component? = null

    /** For the screenshot tour, which is not on SkyBlock: what to show instead. */
    private var devPet: View? = null

    /**
     * What a slot shows for the pet: [known] is false while nothing has said which pet is out,
     * [name] is null for no pet, and [item] is null while its head is not known yet. [key] tells
     * pets apart by name, rarity and skin ([PetText.key]), [level] is -1 while no line said it.
     */
    class View @JvmOverloads constructor(
        val known: Boolean,
        val name: Component?,
        val item: net.minecraft.world.item.ItemStack?,
        val key: String? = null,
        val level: Int = -1,
    )

    @JvmStatic
    fun devPet(view: View?) {
        devPet = view
    }

    /** Whether the pet is followed at all: for the HUD, or for SkyBlock Inventory's pet slot. */
    @JvmStatic
    fun followed(): Boolean = wanted() || SkyblockInventory.tracksPet()

    /** The pet for SkyBlock Inventory's slot (the HUD's own switches do not matter for it). */
    @JvmStatic
    fun view(): View {
        devPet?.let { return it }
        if (!onSkyblock || !SkyblockInventory.tracksPet() || !known) return View(false, null, null)
        val current = pet ?: return View(true, null, null)
        val name = nameTag ?: PetText.nameTag(current, level).also { nameTag = it }
        val key = PetText.key(current)
        val currentHead = head ?: return View(true, name, null, key, level)
        if (item == null || itemHead !== currentHead || itemName !== name) {
            item = net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.PLAYER_HEAD).apply {
                set(net.minecraft.core.component.DataComponents.PROFILE, currentHead)
                set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, name)
            }
            itemHead = currentHead
            itemName = name
        }
        return View(true, name, item, key, level)
    }

    /** One profile per head texture: the skin cache holds a skin per profile it is asked about. */
    private val heads = HashMap<String, ResolvableProfile>()

    fun register() {
        ClientReceiveMessageEvents.GAME.register { message, overlay -> if (!overlay) onChat(message) }
        // A line another mod hid still says which pet is out.
        ClientReceiveMessageEvents.GAME_CANCELED.register { message, overlay -> if (!overlay) onChat(message) }
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
    }

    /** The head of the pet that is out, or null with no pet, off SkyBlock, or before it is known. */
    @JvmStatic
    fun head(): ResolvableProfile? = if (onSkyblock && modelWants()) head else null

    /** The same head for the RPG HUD's pet slot, which shows it whether or not the model does. */
    @JvmStatic
    fun slotHead(): ResolvableProfile? = if (onSkyblock && slotWants()) head else null

    /** The pet's name tag, "[Lv100] Golden Dragon", whenever [head] has a head to wear it over. */
    @JvmStatic
    fun nameTag(): Component? {
        val current = pet ?: return null
        if (head() == null) return null
        return nameTag ?: PetText.nameTag(current, level).also { nameTag = it }
    }

    /** The sample pet's name tag, for the HUD editor while no pet is out. */
    @JvmStatic
    fun sampleNameTag(): Component = SAMPLE_NAME_TAG

    private val SAMPLE_NAME_TAG: Component = PetText.nameTag(PetText.Pet("Golden Dragon", 4, false), 100)

    /** A Golden Dragon's head, for the HUD editor while no pet is out. */
    @JvmStatic
    fun sampleHead(): ResolvableProfile = profileOf(SAMPLE_TEXTURE)

    private const val SAMPLE_TEXTURE =
        "eyJ0ZXh0dXJlcyI6eyJTS0lOIjp7InVybCI6Imh0dHA6Ly90ZXh0dXJlcy5taW5lY3JhZnQubmV0L3RleHR1cmUvMmU5ZjliMWZj" +
            "MDE0MTY2Y2I0NmEwOTNlNTM0OWIyYmY2ZWRkMjAxYjY4MGQ2MmU0OGRiZjNhZjliMDQ1OTExNiJ9fX0="

    private fun modelWants(): Boolean {
        val cfg = AlpakaConfig.instance
        return cfg.playerModelEnabled && cfg.playerModelShowPet
    }

    private fun slotWants(): Boolean {
        val cfg = AlpakaConfig.instance
        return cfg.rpgHudEnabled && cfg.rpgHudShowPet
    }

    /** Nothing is read while neither of the two places that show the pet is on. */
    private fun wanted(): Boolean = modelWants() || slotWants()

    private fun onChat(message: Component) {
        if (!followed()) return
        // All three lines hold this; the rest of the chat is not looked at any closer.
        if (!message.string.contains("ed your ")) return
        val update = PetText.parseChat(PetText.Colored.of(message)) ?: return
        tell(update)
    }

    /**
     * What something surer than the tab list says about the pet: a chat line, or a menu the moment
     * it shows another pet than before.
     */
    internal fun tell(update: PetText.Update) {
        if (!followed()) return
        toldAtMs = System.currentTimeMillis()
        setPet(update.pet, update.level)
        resolveHead()
    }

    /**
     * A loadout was equipped, which may have changed the pet without a word. [update] is the pet it
     * brings, or null when that is not known: then the tab list says it, and without its Pet widget
     * the pet is unknown rather than possibly the wrong one.
     */
    internal fun loadoutEquipped(update: PetText.Update?) {
        if (!followed()) return
        if (update != null) {
            tell(update)
            return
        }
        toldAtMs = 0L
        if (readTab(Minecraft.getInstance()) != null) return
        setPet(null, -1)
        head = null
        known = false
    }

    private fun tick(mc: Minecraft) {
        if (++ticks < POLL_TICKS) return
        ticks = 0
        if (!followed()) return
        if (mc.player == null) return
        onSkyblock = SkyblockUtils.isOnSkyblock()
        if (!onSkyblock) {
            // Another profile may have another pet out; it is not known again until a line says so.
            known = false
            return
        }

        if (System.currentTimeMillis() - toldAtMs >= CHAT_WINS_MS) {
            readTab(mc)?.let { setPet(it.pet, it.level) }
        }
        resolveHead()
    }

    /** The row under the Pet widget's header, or null while the tab list has no such widget. */
    private fun readTab(mc: Minecraft): PetText.Update? {
        // In the order they are drawn: the pet is the row after the header, and other widgets
        // (Pet Training) list pets in the same form.
        val rows = try {
            (mc.gui.hud.tabList as PlayerTabOverlayAccessor).`alpaka$getPlayerInfos`()
        } catch (e: RuntimeException) {
            return null
        }
        for (i in 0 until rows.size - 1) {
            val name = rows[i].tabListDisplayName ?: continue
            if (name.string.trim() != TAB_HEADER) continue
            val row = rows[i + 1].tabListDisplayName ?: return null
            return PetText.parseTab(PetText.Colored.of(row))
        }
        return null
    }

    private fun setPet(next: PetText.Pet?, nextLevel: Int) {
        known = true
        val now = pet
        val samePet = next != null && now != null && next.name == now.name && next.skinned == now.skinned &&
            (next.rarity == now.rarity || next.rarity < 0)
        if (samePet || (next == null && now == null)) {
            // The same pet from a line without a color or a level is not news; what it had stays.
            if (nextLevel >= 0 && nextLevel != level) {
                level = nextLevel
                nameTag = null
            }
            return
        }
        pet = next
        level = nextLevel
        nameTag = null
        head = null
    }

    /**
     * Looked at again every second: the repository and the kept profile answer in the background,
     * and a skin's head replaces the plain one once both have.
     */
    private fun resolveHead() {
        val current = pet
        head = if (current == null) null else skinHead(current) ?: plainHead(current)
    }

    /** The head of the skin the pet wears, or null without one or while it is not known. */
    private fun skinHead(current: PetText.Pet): ResolvableProfile? {
        if (!current.skinned) return null
        val skin = KeptPets.skin(current.type, current.rarity) ?: return null
        return PetIcons.skinTexture(skin)?.let { profileOf(it) }
    }

    /** The pet's head without a skin; null until the repository has answered. */
    private fun plainHead(current: PetText.Pet): ResolvableProfile? =
        PetIcons.headTexture(current.type, current.rarity)?.let { profileOf(it) }

    private fun profileOf(texture: String): ResolvableProfile = heads.getOrPut(texture) { ItemIcons.profile(texture) }
}
