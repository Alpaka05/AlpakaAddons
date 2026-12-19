package net.alpaka.addons.features.playermodel

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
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
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.world.inventory.ChestMenu
import net.minecraft.world.item.ItemStack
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
        if (!wanted() || mc.player == null) {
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
            return
        }
        if (screen !== watched) {
            leaveMenu()
            watched = screen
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
        if (pendingTicks == STEADY_TICKS) setAll(key, read)
    }

    /** The last title read and what it is: a menu's title stays the same object while it is open, and is read every tick. */
    private var titleRead: Component? = null
    private var titleMenu: Menu? = null

    private fun menuOf(title: Component): Menu? {
        if (title !== titleRead) {
            titleMenu = EquipmentText.menu(SkyblockUtils.cleanColor(title.string).trim())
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
        if (dirty) {
            dirty = false
            save()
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
        if (!wanted()) return
        val name = EquipmentText.equippedName(SkyblockUtils.cleanColor(message.string).trim()) ?: return
        val key = place ?: return
        val now = System.currentTimeMillis()
        val piece = held.reversed().firstOrNull {
            now - it.lastAtMs <= HELD_FOR_MS && EquipmentText.sameName(name, it.name)
        } ?: return
        val slots = slotsOf(key, create = true)!!.copyOf()
        slots[piece.kind.ordinal] = piece.stack.copy()
        held.remove(piece)
        store(key, slots)
        if (watched == null) {
            dirty = false
            save()
        }
    }

    // ---- Keeping it ------------------------------------------------------------------------------

    private fun setAll(key: String, items: List<ItemStack>) {
        val known = slotsOf(key, create = false)
        if (known != null && known.indices.all { known[it] != null && ItemStack.matches(known[it]!!, items[it]) }) return
        store(key, items.toTypedArray())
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
