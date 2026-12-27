package net.alpaka.addons.features.playermodel

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.mojang.serialization.JsonOps
import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.client.StartupNotices
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.config.AtomicJsonFile
import net.alpaka.addons.features.market.ItemIcons
import net.alpaka.addons.features.playermodel.EquipmentText.Kind
import net.alpaka.addons.features.playermodel.EquipmentText.Menu
import net.alpaka.addons.features.playermodel.EquipmentText.SlotView
import net.alpaka.addons.features.skyblockinventory.SkyblockInventory
import net.alpaka.addons.features.slayer.SkyblockProfileTracker
import net.alpaka.addons.features.slayer.SlayerDropTracker
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.world.inventory.ChestMenu
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.ItemLore
import java.io.File
import java.io.IOException
import java.util.ArrayDeque
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/**
 * The SkyBlock equipment the player wears (necklace, cloak, belt, gloves or bracelet), for the
 * Player Model HUD and SkyBlock Inventory.
 *
 * Hypixel keeps it on the server and shows it only in its menus, so this is what those last showed,
 * as the other SkyBlock mods do it ([EquipmentText]):
 *
 * - Stats & Equipment (/equipment) and Loadouts list what is worn; they are read every tick while
 *   open, so a piece put in or taken out there counts at once.
 * - The equipment wardrobe (Equipment Sets) marks the worn set; its column is what is worn, and
 *   no set marked any more after one was means the set was taken off.
 * - A right-click with a piece in hand equips it, and the chat says "You equipped a ...!"; the
 *   piece is the one that was in hand a moment before.
 * - A loadout, by /loadout 7 or its menu, only says "You equipped <its name>!". Which pieces that
 *   means is what the Loadouts menu last listed for it, by name; the pieces themselves are the ones
 *   any of the menus has shown. A slot this leaves open is unknown again, as the piece worn before
 *   is gone. Whatever menu the player uses teaches it, none has to be opened for it: a loadout
 *   edited on its own page, or a set changed in the wardrobe, counts from then on. The pet of the loadout goes to [CurrentPet], as nothing else names it.
 *
 * It is kept per account, SkyBlock profile and world (the Rift and the Safari have equipment of
 * their own), on disk, so it is there right after joining. A slot nothing has shown yet is unknown
 * and not drawn rather than guessed: the kept Profile Dashboard data can be days old.
 *
 * Only reads what is on screen and in chat; nothing is sent to the server.
 */
object CurrentEquipment {

    /** Ticks between two looks at where the player is: once a second. */
    private const val PLACE_TICKS = 20

    /**
     * How many ticks running a menu has to show the same thing before it counts. Hypixel sends a
     * changed menu slot by slot, and in between it would read as half the old and half the new set;
     * a set taken off shows no marked set until the next one is put on.
     */
    private const val STEADY_TICKS = 4
    private const val SETS_OFF_TICKS = 10

    /** How long after a piece was last in hand the chat's "You equipped" is matched to it. */
    private const val HELD_FOR_MS = 3_000L
    private const val HELD_KEPT = 8

    /** How long a loadout equipped while the profile was not known yet, on joining, waits for it. */
    private const val WAITING_MS = 15_000L

    /** How long a menu that was open during a loadout change has to stay the same to count again. */
    private const val RESEND_TICKS = 20

    private const val LOADOUTS_PER_PAGE = 12
    private const val LOADOUTS_MAX = 36
    private const val SETS_MAX = 36

    /** How long after a loadout was edited one of a new name counts as that one, renamed. */
    private const val RENAME_MS = 120_000L

    private const val FILE_NAME = "alpaka-equipment.json"
    private val GSON = GsonBuilder().create()
    private const val WRITER_WAIT_MS = 3_000L
    private val WRITER = Executors.newSingleThreadExecutor { r ->
        Thread(r, "Alpaka Equipment writer").apply { isDaemon = true }
    }

    /**
     * "account/profile" plus "/rift" or "/safari" -> the four slots, top to bottom: the piece,
     * [ItemStack.EMPTY] for an empty slot, or null where nothing has shown it yet.
     */
    private val worn = HashMap<String, Array<ItemStack?>>()

    /** The file's content as read, kept current, already encoded; profiles are decoded from it when first needed. */
    private var fileData: JsonObject? = null

    /** Where the player is, worked out once a second; null off SkyBlock or before the profile is known. */
    private var place: String? = null
    private var ticks = 0

    /** For the screenshot tour, which is not on SkyBlock: what to show instead. */
    private var devWorn: Array<ItemStack?>? = null

    @JvmStatic
    fun devWorn(items: List<ItemStack?>?) {
        devWorn = items?.toTypedArray()
    }

    /** The main hand's recent items, newest last, for "You equipped". */
    private class Held(val stack: ItemStack, val name: String, val kind: Kind, var lastAtMs: Long)
    private val held = ArrayDeque<Held>()

    /** The last stack in hand that [rememberHeld] found not to be equipment. */
    private var notEquipment: ItemStack? = null

    // The open menu, while it is one of the three.
    private var watched: AbstractContainerScreen<*>? = null
    private var pending: List<ItemStack>? = null
    private var pendingTicks = 0
    private var setsColumnSeen = false
    private var setsOffTicks = 0
    private var setsFirstNumber: Int? = null

    /** The loadout icons as last read in the open menu; a changed slot brings a new stack. */
    private val iconsRead = arrayOfNulls<ItemStack>(LOADOUTS_PER_PAGE)

    // The equipment wardrobe's sets while it is open: their slots as last seen, and for how long.
    private val setsShown = arrayOfNulls<ItemStack>(Kind.entries.size * 9 + 9)
    private var setsStill = 0

    // The page to edit a loadout, while it is open.
    private var editScreen: AbstractContainerScreen<*>? = null
    private var editRead: Pair<String, List<ItemStack>>? = null
    private var editTicks = 0
    /** The loadout edited last, and when: a page of a name not known yet is that one, renamed. */
    private var editedId: String? = null
    private var editedAtMs = 0L

    /** Names of worn pieces no menu has shown the item of, until the item list gives them a look. */
    private var nameless: Pair<String, Array<String?>>? = null

    /** The pet as last read in the open Loadouts menu, so it is only told when it changes. */
    private var petTold: ItemStack? = null

    /**
     * A piece or loadout as a menu showed it, kept in the file beside the worn slots: pieces under
     * "place#piece/NECKLACE/molten necklace", loadouts under "place#loadout/3", the names in a set of
     * the equipment wardrobe under "place#set/3".
     */
    private val pieces = HashMap<String, ItemStack>()

    /** Whether the open menu has shown what is worn once; a change after that was made in it. */
    private var wornRead = false

    private var waitingLoadout: String? = null
    private var waitingSinceMs = 0L

    private var dirty = false

    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
        ClientReceiveMessageEvents.GAME.register { message, overlay -> if (!overlay) onChat(message) }
        // A line another mod hid still says what was equipped.
        ClientReceiveMessageEvents.GAME_CANCELED.register { message, overlay -> if (!overlay) onChat(message) }
        ClientLifecycleEvents.CLIENT_STOPPING.register { onStopping() }
    }

    /** Read while something shows it: the Player Model HUD's column or SkyBlock Inventory's. */
    private fun wanted(): Boolean {
        val cfg = AlpakaConfig.instance
        return (cfg.playerModelEnabled && cfg.playerModelShowEquipment) || SkyblockInventory.tracksEquipment()
    }

    /** The menus are also read for the pet, which a loadout changes along with the equipment. */
    private fun followed(): Boolean = wanted() || CurrentPet.followed()

    /**
     * The four slots, necklace to gloves: the piece, [ItemStack.EMPTY] for an empty slot, null for
     * one not known yet. Null altogether off SkyBlock or with nothing known.
     */
    @JvmStatic
    fun items(): Array<ItemStack?>? {
        devWorn?.let { return it }
        if (!wanted()) return null
        val key = place ?: return null
        return slotsOf(key, create = false)
    }

    /** A Molten set, for the HUD editor while nothing is known; empty slots until the item list is in. */
    @JvmStatic
    fun sampleItems(): Array<ItemStack?> = arrayOf(
        ItemIcons.forItem("MOLTEN_NECKLACE", "Molten Necklace"),
        ItemIcons.forItem("MOLTEN_CLOAK", "Molten Cloak"),
        ItemIcons.forItem("MOLTEN_BELT", "Molten Belt"),
        ItemIcons.forItem("MOLTEN_BRACELET", "Molten Bracelet"),
    )

    private fun tick(mc: Minecraft) {
        if (!followed() || mc.player == null) {
            leaveMenu()
            return
        }
        if (++ticks >= PLACE_TICKS || place == null) {
            if (ticks >= PLACE_TICKS) ticks = 0
            place = placeKey(mc)
        }
        val key = place
        if (key == null) {
            leaveMenu()
            return
        }
        waitingLoadout?.let {
            waitingLoadout = null
            if (System.currentTimeMillis() - waitingSinceMs <= WAITING_MS) equipLoadout(key, it)
        }
        if (ticks == 0) drawNameless(key)
        rememberHeld(mc)
        watchMenu(mc, key)
    }

    /** "account/profile", plus "/rift" in the Rift and "/safari" on the Safari; null off SkyBlock or before Hypixel named the profile. */
    private fun placeKey(mc: Minecraft): String? {
        if (!SkyblockUtils.isOnSkyblock()) return null
        val account = mc.user?.profileId?.toString() ?: return null
        val profile = SkyblockProfileTracker.currentFor(account) ?: return null
        val base = "$account/$profile"
        if (SlayerDropTracker.isInRift()) return "$base/rift"
        for (line in SkyblockUtils.getTabListLines()) {
            if (!line.startsWith("Area: ")) continue
            if (line.contains("Rift")) return "$base/rift"
            if (line.contains("Safari")) return "$base/safari"
            break
        }
        return base
    }

    // ---- Menus ----------------------------------------------------------------------------------

    private fun watchMenu(mc: Minecraft, key: String) {
        val screen = mc.gui.screen() as? AbstractContainerScreen<*>
        val menu = screen?.menu as? ChestMenu
        val kind = if (screen == null || menu == null) null else menuOf(screen.title)
        if (screen == null || menu == null || kind == null) {
            leaveMenu()
            learnEdited(screen, menu, key)
            return
        }
        if (screen !== watched) {
            leaveMenu()
            watched = screen
        }
        // At once, so a loadout clicked right after the menu opened is known when the chat names it.
        when (kind) {
            Menu.LOADOUTS -> learnLoadouts(menu, key, titleText)
            Menu.EQUIPMENT_SETS -> learnSets(menu, key)
            Menu.STATS -> {}
        }

        val read: List<ItemStack>? = when (kind) {
            Menu.STATS, Menu.LOADOUTS -> readColumn(menu, EquipmentText.WORN_SLOTS)
            Menu.EQUIPMENT_SETS -> readSets(menu)
        }
        if (read == null) {
            pending = null
            return
        }
        // Applied once the menu has shown the same for a few ticks; see STEADY_TICKS.
        val before = pending
        if (before != null && sameItems(before, read)) pendingTicks++ else {
            pending = read
            pendingTicks = 1
        }
        if (pendingTicks == STEADY_TICKS) {
            for ((i, stack) in read.withIndex()) learnPiece(key, Kind.entries[i], stack)
            // A piece changed in Stats & Equipment; the other menus change whole sets or loadouts.
            if (wornRead && kind == Menu.STATS) slotsOf(key, create = false)?.let { wornSetChanged(key, it, read) }
            wornRead = true
            setAll(key, read)
        }
    }

    /** The last title read and what it is: a menu's title stays the same object while it is open, and is read every tick. */
    private var titleRead: Component? = null
    private var titleText = ""
    private var titleMenu: Menu? = null

    private fun menuOf(title: Component): Menu? {
        if (title !== titleRead) {
            titleText = SkyblockUtils.cleanColor(title.string).trim()
            titleMenu = EquipmentText.menu(titleText)
            titleRead = title
        }
        return titleMenu
    }

    /**
     * The pieces in four slots of [menu], [ItemStack.EMPTY] for an empty one; null while the menu
     * is on its way or when it is not laid out as expected ([EquipmentText.worn]).
     */
    private fun readColumn(menu: ChestMenu, slots: IntArray): List<ItemStack>? {
        val size = menu.rowCount * 9
        if (slots.any { it >= size }) return null
        val stacks = slots.map { menu.getSlot(it).item }
        val worn = EquipmentText.worn(stacks.map { view(it) }) ?: return null
        return stacks.mapIndexed { i, stack -> if (worn[i]) stack.copy() else ItemStack.EMPTY }
    }

    /**
     * The worn set on an equipment wardrobe page: its column, or four empty slots once no set is
     * marked any more where one was a moment ago (the set was taken off). A page that never showed
     * a marked set says nothing; the worn one may be on another page.
     */
    private fun readSets(menu: ChestMenu): List<ItemStack>? {
        if (menu.rowCount < 5) return null
        val buttons = (0 until 9).map { view(menu.getSlot(EquipmentText.SET_BUTTONS + it).item) }
        if (EquipmentText.picksForLoadout(buttons)) return null
        val column = EquipmentText.equippedColumn(buttons) ?: return null
        // Another page in the same menu: the worn set may just be on the page left.
        val first = EquipmentText.firstSetNumber(buttons)
        if (first != setsFirstNumber) {
            setsFirstNumber = first
            setsColumnSeen = false
            setsOffTicks = 0
        }
        if (column >= 0) {
            setsColumnSeen = true
            setsOffTicks = 0
            return readColumn(menu, intArrayOf(column, column + 9, column + 18, column + 27))
        }
        if (!setsColumnSeen) return null
        if (++setsOffTicks < SETS_OFF_TICKS) return null
        return List(Kind.entries.size) { ItemStack.EMPTY }
    }

    private fun view(stack: ItemStack): SlotView? {
        if (stack.isEmpty) return null
        val lore = stack.get(DataComponents.LORE)?.lines()?.map { it.string } ?: emptyList()
        val pane = BuiltInRegistries.ITEM.getKey(stack.item).path.endsWith("glass_pane")
        return SlotView(stack.hoverName.string, lore, pane)
    }

    private fun sameItems(a: List<ItemStack>, b: List<ItemStack>): Boolean =
        a.size == b.size && a.indices.all { ItemStack.matches(a[it], b[it]) }

    /** The menu closed or another took its place: write what it showed. */
    private fun leaveMenu() {
        watched = null
        pending = null
        pendingTicks = 0
        setsColumnSeen = false
        setsOffTicks = 0
        setsFirstNumber = null
        iconsRead.fill(null)
        setsShown.fill(null)
        setsStill = 0
        petTold = null
        wornRead = false
        if (dirty) {
            dirty = false
            save()
        }
    }

    // ---- Loadouts -------------------------------------------------------------------------------

    /** What each loadout on the open page lists, and the pet that is out. */
    private fun learnLoadouts(menu: ChestMenu, key: String, title: String) {
        val size = menu.rowCount * 9
        if (EquipmentText.LOADOUT_SLOTS.any { it >= size }) return
        val first = (EquipmentText.loadoutsPage(title) - 1) * LOADOUTS_PER_PAGE
        for ((i, slot) in EquipmentText.LOADOUT_SLOTS.withIndex()) {
            val stack = menu.getSlot(slot).item
            if (stack.isEmpty || stack === iconsRead[i]) continue
            iconsRead[i] = stack
            val lore = stack.get(DataComponents.LORE)?.lines() ?: continue
            val listed = EquipmentText.loadoutPieces(lore.map { it.string }) ?: continue
            val entry = JsonObject()
            entry.addProperty("name", loadoutName(stack))
            entry.add("pieces", namesJson(listed))
            lore.firstNotNullOfOrNull { PetText.parseLoadout(PetText.Colored.of(it)) }?.let { entry.add("pet", petJson(it)) }
            keep("$key#loadout/${first + i}", entry)
        }

        val pet = menu.getSlot(EquipmentText.LOADOUTS_PET_SLOT).item
        if (pet.isEmpty || petTold?.let { ItemStack.matches(it, pet) } == true) return
        petTold = pet.copy()
        PetText.parseTab(PetText.Colored.of(pet.hoverName))?.let { CurrentPet.tell(it) }
    }

    /**
     * Every piece on an equipment wardrobe page, worn or not, as a loadout may bring any of them,
     * and what each set holds: the loadouts that bring a set follow its changes.
     */
    private fun learnSets(menu: ChestMenu, key: String) {
        if (menu.rowCount < 5) return
        var changed = false
        for (i in setsShown.indices) {
            val stack = menu.getSlot(i).item
            if (stack === setsShown[i]) continue
            setsShown[i] = stack
            changed = true
        }
        if (changed) setsStill = 0
        if (++setsStill != STEADY_TICKS) return

        // Two sets may hold pieces of the same name. The first counts, so they don't replace each
        // other at every look.
        val named = HashSet<String>()
        for (slot in 0 until Kind.entries.size * 9) {
            val stack = menu.getSlot(slot).item
            if (stack.isEmpty || !named.add("${slot / 9}/${stack.hoverName.string}")) continue
            learnPiece(key, Kind.entries[slot / 9], stack)
        }

        val first = EquipmentText.firstSetNumber((0 until 9).map { view(menu.getSlot(EquipmentText.SET_BUTTONS + it).item) }) ?: return
        val before = (1..SETS_MAX).associateWith { names(file().get("$key#set/$it")) }
        val changes = ArrayList<Pair<List<String?>, List<String?>>>()
        val changedSets = HashSet<Int>()
        for (column in 0 until 9) {
            val number = first + column
            val now = readColumn(menu, intArrayOf(column, column + 9, column + 18, column + 27))?.map { pieceName(it) } ?: continue
            val old = before[number]
            if (old != null && !EquipmentText.samePieces(old, now)) {
                changes += old to now
                changedSets += number
            }
            keep("$key#set/$number", namesJson(now))
        }
        if (changes.isNotEmpty()) followSets(key, changes, before.filterKeys { it !in changedSets }.values.filterNotNull())
    }

    private fun followSets(key: String, changes: List<Pair<List<String?>, List<String?>>>, others: List<List<String?>>) {
        val ids = (0 until LOADOUTS_MAX).map { "$key#loadout/$it" }.filter { names((file().get(it) as? JsonObject)?.get("pieces")) != null }
        val listed = ids.map { names((file().get(it) as JsonObject).get("pieces"))!! }
        for ((i, pieces) in EquipmentText.followSets(listed, changes, others).withIndex()) {
            if (pieces != null) keepPieces(ids[i], pieces)
        }
    }

    /** Puts other [pieces] into the loadout kept under [id]. */
    private fun keepPieces(id: String, pieces: List<String?>) {
        val changed = (file().get(id) as? JsonObject ?: return).deepCopy()
        changed.add("pieces", namesJson(pieces))
        keep(id, changed)
    }

    /**
     * The page to edit a loadout shows the pieces and pet it brings, where the Loadouts menu shows
     * what is worn. Read there too, so an edited loadout is known without going back to that menu.
     */
    private fun learnEdited(screen: AbstractContainerScreen<*>?, menu: ChestMenu?, key: String) {
        if (screen !== editScreen) {
            editScreen = screen
            editRead = null
        }
        if (screen == null || menu == null || menu.rowCount < 6) return
        val label = menu.getSlot(EquipmentText.EDIT_NAME_SLOT).item
        if (!label.`is`(Items.NAME_TAG)) return
        val name = EquipmentText.editedLoadout(view(label)) ?: return
        val shown = readColumn(menu, EquipmentText.WORN_SLOTS) ?: return
        val pet = menu.getSlot(EquipmentText.LOADOUTS_PET_SLOT).item
        val all = shown + pet
        val before = editRead
        if (before != null && before.first == name && sameItems(before.second, all)) editTicks++ else {
            editRead = name to all.map { it.copy() }
            editTicks = 1
        }
        if (editTicks != STEADY_TICKS) return

        val ids = (0 until LOADOUTS_MAX).map { "$key#loadout/$it" }
        val known = ids.filter { ((file().get(it) as? JsonObject)?.get("name") as? JsonPrimitive)?.asString == name }
        val now = System.currentTimeMillis()
        val id = known.singleOrNull()
            ?: editedId.takeIf { it != null && now - editedAtMs <= RENAME_MS && it.startsWith("$key#") && (known.isEmpty() || it in known) }
            ?: return
        val entry = JsonObject()
        entry.addProperty("name", name)
        entry.add("pieces", namesJson(shown.map { pieceName(it) }))
        val brings = PetText.parseTab(PetText.Colored.of(pet.hoverName))
            ?: pet.get(DataComponents.LORE)?.lines()?.firstNotNullOfOrNull { PetText.parseLoadout(PetText.Colored.of(it)) }
        if (brings != null) entry.add("pet", petJson(brings))
        keep(id, entry)
        editedId = id
        editedAtMs = now
    }

    /** Gives the worn pieces only known by name the look the item list has for them, once it is there. */
    private fun drawNameless(key: String) {
        val (place, names) = nameless ?: return
        val slots = slotsOf(key, create = false)
        if (place != key || slots == null) return
        var found = false
        val filled = slots.copyOf()
        for ((i, name) in names.withIndex()) {
            if (name == null) continue
            // A menu has shown it meanwhile.
            if (slots[i] == null) {
                filled[i] = EquipmentText.plainNames(name).firstNotNullOfOrNull { plain ->
                    ItemIcons.forName(plain).takeUnless { it.isEmpty }
                }?.copy()?.apply {
                    set(DataComponents.CUSTOM_NAME, Component.literal(name).withStyle { it.withItalic(false) })
                    set(DataComponents.LORE, ItemLore(listOf(STATS_UNSEEN)))
                } ?: continue
                found = true
            }
            names[i] = null
        }
        if (found) store(key, filled)
        if (names.all { it == null }) nameless = null
    }

    private val STATS_UNSEEN = Component.literal("Stats not seen yet.")
        .withStyle { it.withItalic(false).withColor(ChatFormatting.GRAY) }

    private fun learnPiece(key: String, kind: Kind, stack: ItemStack) {
        if (stack.isEmpty) return
        val id = "$key#piece/${EquipmentText.pieceKey(kind, stack.hoverName.string)}"
        if (pieces[id]?.let { ItemStack.matches(it, stack) } == true) return
        if (EquipmentText.kind(stack.get(DataComponents.LORE)?.lines()?.map { it.string } ?: emptyList()) != kind) return
        val ops = ops() ?: return
        val encoded = ItemStack.OPTIONAL_CODEC.encodeStart(ops, stack).result().orElse(null) ?: return
        pieces[id] = stack.copy()
        keep(id, encoded)
    }

    /** A loadout's pet for the file; an empty object for none chosen, as the file leaves out nulls. */
    private fun petJson(update: PetText.Update): JsonElement {
        val pet = update.pet ?: return JsonObject()
        val json = JsonObject()
        json.addProperty("name", pet.name)
        json.addProperty("rarity", pet.rarity)
        json.addProperty("skinned", pet.skinned)
        json.addProperty("level", update.level)
        return json
    }

    private fun loadoutName(stack: ItemStack): String = SkyblockUtils.cleanColor(stack.hoverName.string).trim()

    private fun namesJson(names: List<String?>): JsonArray {
        val array = JsonArray()
        for (name in names) if (name == null) array.add(JsonNull.INSTANCE) else array.add(name)
        return array
    }

    /** The names in a [namesJson] array; null for anything else a hand-edited file may hold. */
    private fun names(json: JsonElement?): List<String?>? {
        val array = json as? JsonArray ?: return null
        if (array.size() != Kind.entries.size) return null
        return array.map { if (it.isJsonPrimitive) it.asString else null }
    }

    /** The kept piece called [name], read from the file the first time; null when no menu showed it yet. */
    private fun piece(key: String, kind: Kind, name: String): ItemStack? {
        val id = "$key#piece/${EquipmentText.pieceKey(kind, name)}"
        pieces[id]?.let { return it }
        val ops = ops() ?: return null
        val stored = file().get(id) ?: return null
        val stack = ItemStack.OPTIONAL_CODEC.parse(ops, stored).result().orElse(null) ?: return null
        if (stack.isEmpty) return null
        pieces[id] = stack
        return stack
    }

    /** The loadout called [name] was equipped: put on what is known of it, and forget the rest. */
    private fun equipLoadout(key: String, name: String) {
        val loadouts = (0 until LOADOUTS_MAX).mapNotNull { file().get("$key#loadout/$it") as? JsonObject }
            .filter { (it.get("name") as? JsonPrimitive)?.asString == name }
        val listed = loadouts.mapNotNull { names(it.get("pieces")) }
        // "You equipped a ...!" is a piece's line, unless a loadout is really called that.
        if (listed.isEmpty() && EquipmentText.equippedName("You equipped $name!") != null) return

        // A loadout with no pet chosen leaves the one that is out.
        if (loadouts.isEmpty() || loadouts.any { it.get("pet") != JsonObject() }) CurrentPet.loadoutEquipped(petOf(loadouts))

        // An open menu shows the old pieces until Hypixel sends the new ones, and may have shown the
        // new ones before this line: what it shows counts again when it changes or stays for a while.
        if (pending != null) pendingTicks = STEADY_TICKS - RESEND_TICKS
        wornRead = false
        if (!wanted() || EquipmentText.keepsWorn(listed)) return
        val brings = EquipmentText.agreed(listed)
        nameless = key to Array(Kind.entries.size) { i -> brings[i]?.takeIf { it.isNotEmpty() && piece(key, Kind.entries[i], it) == null } }
        store(key, Array(Kind.entries.size) { i ->
            when (val piece = brings[i]) {
                null -> null
                "" -> ItemStack.EMPTY
                else -> piece(key, Kind.entries[i], piece)?.copy()
            }
        })
        drawNameless(key)
    }

    /**
     * A single piece was put on or taken off, which changes the worn set itself: the loadouts that
     * listed the set as it was [before] bring it as it is now.
     */
    private fun wornSetChanged(key: String, before: Array<ItemStack?>, after: List<ItemStack?>) {
        if (before.any { it == null } || after.any { it == null } || before.all { it!!.isEmpty }) return
        val old = before.map { pieceName(it!!) }
        val now = after.map { pieceName(it!!) }
        for (i in 0 until LOADOUTS_MAX) {
            val loadout = file().get("$key#loadout/$i") as? JsonObject ?: continue
            if (!EquipmentText.samePieces(names(loadout.get("pieces")) ?: continue, old)) continue
            keepPieces("$key#loadout/$i", now)
        }
    }

    private fun pieceName(stack: ItemStack): String? =
        if (stack.isEmpty) null else SkyblockUtils.cleanColor(stack.hoverName.string).trim()

    /** The pet all of these [loadouts] bring, or null when that is not known. */
    private fun petOf(loadouts: List<JsonObject>): PetText.Update? {
        val pet = loadouts.firstOrNull()?.get("pet") as? JsonObject ?: return null
        if (pet.isEmpty || loadouts.any { it.get("pet") != pet }) return null
        return try {
            PetText.Update(
                PetText.Pet(pet.get("name").asString, pet.get("rarity").asInt, pet.get("skinned").asBoolean),
                pet.get("level").asInt,
            )
        } catch (e: RuntimeException) {
            // A hand-edited entry: as if the pet were not known.
            null
        }
    }

    // ---- Chat -----------------------------------------------------------------------------------

    /** Keeps the last few equipment pieces held in the main hand, for [onChat]. */
    private fun rememberHeld(mc: Minecraft) {
        val stack = mc.player?.mainHandItem ?: return
        if (stack.isEmpty) return
        // The same stack as last tick, already known not to be equipment: its lore is not read and
        // matched again every tick while it stays in hand. A change in the slot brings a new stack.
        if (stack === notEquipment) return
        val now = System.currentTimeMillis()
        val last = held.peekLast()
        if (last != null && ItemStack.matches(last.stack, stack)) {
            last.lastAtMs = now
            return
        }
        val kind = EquipmentText.kind(stack.get(DataComponents.LORE)?.lines()?.map { it.string } ?: emptyList())
        if (kind == null) {
            notEquipment = stack
            return
        }
        held.addLast(Held(stack.copy(), stack.hoverName.string, kind, now))
        while (held.size > HELD_KEPT) held.removeFirst()
    }

    private fun onChat(message: Component) {
        if (!followed()) return
        val text = SkyblockUtils.cleanColor(message.string).trim()
        val loadout = EquipmentText.equippedLoadout(text) ?: return
        val now = System.currentTimeMillis()
        val key = place
        if (key == null) {
            waitingLoadout = loadout
            waitingSinceMs = now
            return
        }
        val name = EquipmentText.equippedName(text)
        val piece = if (name == null) null else held.reversed().firstOrNull {
            now - it.lastAtMs <= HELD_FOR_MS && EquipmentText.sameName(name, it.name)
        }
        if (piece == null) {
            equipLoadout(key, loadout)
            return
        }
        learnPiece(key, piece.kind, piece.stack)
        if (!wanted()) return
        val before = slotsOf(key, create = true)!!
        val slots = before.copyOf()
        slots[piece.kind.ordinal] = piece.stack.copy()
        wornSetChanged(key, before, slots.asList())
        held.remove(piece)
        store(key, slots)
        if (watched == null) {
            dirty = false
            save()
        }
    }

    // ---- Keeping it ------------------------------------------------------------------------------

    private fun setAll(key: String, items: List<ItemStack>) {
        nameless = null
        val known = slotsOf(key, create = false)
        if (known != null && known.indices.all { known[it] != null && ItemStack.matches(known[it]!!, items[it]) }) return
        store(key, items.toTypedArray())
    }

    private fun ops() = Minecraft.getInstance().connection?.registryAccess()?.createSerializationContext(JsonOps.INSTANCE)

    /** Puts [value] into the file's content, when it is news. It must not be changed afterwards: [save] writes it from another thread. */
    private fun keep(id: String, value: JsonElement) {
        if (file().get(id) == value) return
        file().add(id, value)
        dirty = true
    }

    /** Puts the slots in place and into the file's content, encoded now while the registries are at hand. */
    private fun store(key: String, slots: Array<ItemStack?>) {
        worn[key] = slots
        val connection = Minecraft.getInstance().connection ?: return
        val ops = connection.registryAccess().createSerializationContext(JsonOps.INSTANCE)
        val array = JsonArray()
        for (stack in slots) {
            array.add(
                if (stack == null) JsonNull.INSTANCE
                else ItemStack.OPTIONAL_CODEC.encodeStart(ops, stack).result().orElse(JsonObject())
            )
        }
        file().add(key, array)
        dirty = true
    }

    /** The slots kept for [key], read from the file the first time; null without any unless [create]. */
    private fun slotsOf(key: String, create: Boolean): Array<ItemStack?>? {
        worn[key]?.let { return it }
        val stored = file().get(key) as? JsonArray
        val connection = Minecraft.getInstance().connection
        if (stored == null || connection == null) {
            if (!create) return null
            return arrayOfNulls<ItemStack>(Kind.entries.size).also { worn[key] = it }
        }
        val ops = connection.registryAccess().createSerializationContext(JsonOps.INSTANCE)
        val slots = arrayOfNulls<ItemStack>(Kind.entries.size)
        for (i in slots.indices) {
            val item = if (i < stored.size()) stored[i] else null
            // A damaged or hand-edited entry: that slot stays unknown rather than crashing the HUD.
            slots[i] = if (item == null || item.isJsonNull) null
            else ItemStack.OPTIONAL_CODEC.parse(ops, item).result().orElse(null)
        }
        worn[key] = slots
        return slots
    }

    private fun storageFile(): File = FabricLoader.getInstance().configDir.resolve(FILE_NAME).toFile()

    /** The file was there but couldn't be read or moved aside: nothing is written over it this session. */
    @Volatile private var readFailed = false

    private fun file(): JsonObject {
        fileData?.let { return it }
        var data = JsonObject()
        val f = storageFile()
        if (f.isFile) {
            try {
                val bytes = AtomicJsonFile.readBytes(f)
                if (bytes != null && bytes.isNotEmpty()) {
                    try {
                        // Decoded here: bytes that are no UTF-8 are damage, like JSON that doesn't parse.
                        data = JsonParser.parseString(AtomicJsonFile.text(bytes)).asJsonObject
                    } catch (e: RuntimeException) {
                        // Moved aside, so the next save does not replace what may still be recovered
                        // by hand; if it can't be moved, nothing is written over it this session.
                        AlpakaAddons.LOGGER.warn("Could not read {}, starting with no equipment", FILE_NAME, e)
                        val aside = AtomicJsonFile.quarantine(f)
                        if (aside == null) readFailed = true
                        StartupNotices.fileProblem(
                            if (aside != null) "Your remembered equipment file was damaged, so it starts empty. The old file was kept as ${aside.name}."
                            else "Your remembered equipment file is damaged, so changes this session aren't saved."
                        )
                    }
                }
            } catch (e: IOException) {
                // There but unreadable (locked by a sync tool, say): it may be fine, so it is left
                // alone and not written over this session.
                AlpakaAddons.LOGGER.warn("Could not read {}; it is not saved this session", FILE_NAME, e)
                readFailed = true
                StartupNotices.fileProblem("Your remembered equipment file couldn't be read, so changes this session aren't saved. Restart the game to try again.")
            }
        }
        fileData = data
        return data
    }

    /** Writes the file in the background, from a copy, as the Storage Preview does. */
    private fun save() {
        // Read first, so a file that couldn't be read is known before anything is written over it.
        file()
        if (readFailed) return
        val snapshot = JsonObject()
        for ((k, v) in file().entrySet()) snapshot.add(k, v)
        val file = storageFile()
        val write = Runnable {
            try {
                AtomicJsonFile.write(file, GSON.toJson(snapshot))
            } catch (e: IOException) {
                AlpakaAddons.LOGGER.warn("Could not write {}", FILE_NAME, e)
            } catch (e: RuntimeException) {
                AlpakaAddons.LOGGER.warn("Could not write {}", FILE_NAME, e)
            }
        }
        try {
            WRITER.execute(write)
        } catch (stopped: RejectedExecutionException) {
            write.run()
        }
    }

    private fun onStopping() {
        leaveMenu()
        WRITER.shutdown()
        try {
            if (!WRITER.awaitTermination(WRITER_WAIT_MS, TimeUnit.MILLISECONDS)) {
                AlpakaAddons.LOGGER.warn("{} was still being written as the game closed", FILE_NAME)
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}
