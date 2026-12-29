package net.alpaka.addons.features.skyblockinventory

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mojang.serialization.JsonOps
import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.client.StartupNotices
import net.alpaka.addons.config.AtomicJsonFile
import net.alpaka.addons.features.playermodel.CurrentPet
import net.alpaka.addons.features.playermodel.PetText
import net.alpaka.addons.features.slayer.SkyblockProfileTracker
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.world.inventory.ChestMenu
import net.minecraft.world.item.ItemStack
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/**
 * The full item of the pets the player had out, as Hypixel's Pets menu (/pets) showed them, for
 * the pet slot's tooltip: stats, ability and held item. Chat and the tab list only name the pet.
 *
 * The Pets menu marks the pet that is out with "Click to despawn!". That item is kept per account
 * and SkyBlock profile and per pet ([PetText.key]), on disk, with the level it had and when it was
 * seen: the lore is a picture of that moment, and the slot says so.
 *
 * Only reads what the open menu shows; nothing is sent to the server.
 */
object PetMenuItems {

    /** A pet item as the menu showed it. */
    class Seen(val stack: ItemStack, val level: Int, val seenAtMs: Long)

    /** Ticks between two looks at an open Pets menu; it changes when the player clicks in it. */
    private const val SCAN_TICKS = 5

    private const val FILE_NAME = "alpaka-pet-items.json"
    private val GSON = GsonBuilder().create()
    private const val WRITER_WAIT_MS = 3_000L
    private val WRITER = Executors.newSingleThreadExecutor { r ->
        Thread(r, "Alpaka Pet items writer").apply { isDaemon = true }
    }

    /** "account/profile" -> pet key -> what the menu last showed. */
    private val kept = HashMap<String, HashMap<String, Seen>>()

    /** The file's content as read, kept current, already encoded. */
    private var fileData: JsonObject? = null

    private var ticks = 0
    private var titleRead: Component? = null
    private var titleIsPets = false
    /** The active pet's item as last read in the open menu, so the pet is only told when it changes. */
    private var told: ItemStack? = null

    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
        ClientLifecycleEvents.CLIENT_STOPPING.register { onStopping() }
    }

    /** What the menu last showed of the pet [key], on the current profile; null if it never did. */
    /** For the screenshot tour, which is not on SkyBlock: what the menu would have shown. */
    @JvmField
    var devSeen: Seen? = null

    @JvmStatic
    fun seen(key: String): Seen? {
        devSeen?.let { return it }
        val profile = profileKey(Minecraft.getInstance()) ?: return null
        return profilePets(profile)[key]
    }

    private fun profileKey(mc: Minecraft): String? {
        val account = mc.user?.profileId?.toString() ?: return null
        val profile = SkyblockProfileTracker.currentFor(account) ?: return null
        return "$account/$profile"
    }

    private fun tick(mc: Minecraft) {
        if (++ticks < SCAN_TICKS) return
        ticks = 0
        if (!CurrentPet.followed()) return
        val screen = mc.gui.screen() as? AbstractContainerScreen<*> ?: return
        val menu = screen.menu as? ChestMenu ?: return
        if (screen.title !== titleRead) {
            titleRead = screen.title
            told = null
            titleIsPets = PetText.isPetsMenu(SkyblockUtils.cleanColor(screen.title.string))
        }
        if (!titleIsPets || !SkyblockUtils.isOnSkyblock()) return
        val profile = profileKey(mc) ?: return
        for (i in 0 until menu.rowCount * 9) {
            val stack = menu.getSlot(i).item
            if (stack.isEmpty) continue
            val lore = stack.get(DataComponents.LORE)?.lines()?.map { it.string } ?: continue
            if (!PetText.isActiveInMenu(lore)) continue
            val update = PetText.parseTab(PetText.Colored.of(stack.hoverName)) ?: continue
            val pet = update.pet ?: continue
            if (told?.let { ItemStack.matches(it, stack) } != true) {
                told = stack.copy()
                CurrentPet.tell(update)
            }
            if (SkyblockInventory.tracksPet()) store(profile, PetText.key(pet), stack, update.level)
            // Only one pet is out at a time.
            return
        }
    }

    private fun store(profile: String, key: String, stack: ItemStack, level: Int) {
        val pets = profilePets(profile)
        val before = pets[key]
        val now = System.currentTimeMillis()
        if (before != null && ItemStack.matches(before.stack, stack)) {
            // The same picture: only when it was seen changes, which is worth a write now and then.
            if (now - before.seenAtMs < 60_000L) return
        }
        pets[key] = Seen(stack.copy(), level, now)
        val connection = Minecraft.getInstance().connection ?: return
        val ops = connection.registryAccess().createSerializationContext(JsonOps.INSTANCE)
        val entry = JsonObject()
        entry.add("item", ItemStack.OPTIONAL_CODEC.encodeStart(ops, stack).result().orElse(JsonObject()))
        entry.addProperty("level", level)
        entry.addProperty("seen", now)
        // A hand-edited entry that is no object is replaced rather than thrown over.
        val profileJson = file().get(profile) as? JsonObject ?: JsonObject().also { file().add(profile, it) }
        profileJson.add(key, entry)
        save()
    }

    /** The pets kept for [profile], read from the file the first time. */
    private fun profilePets(profile: String): HashMap<String, Seen> {
        kept[profile]?.let { return it }
        val pets = HashMap<String, Seen>()
        val stored = file().get(profile) as? JsonObject
        val connection = Minecraft.getInstance().connection
        if (stored == null || connection == null) {
            // Without a connection nothing can be decoded yet; asked again once there is one.
            if (connection != null) kept[profile] = pets
            return pets
        }
        val ops = connection.registryAccess().createSerializationContext(JsonOps.INSTANCE)
        for ((key, value) in stored.entrySet()) {
            val entry = value as? JsonObject ?: continue
            // A damaged or hand-edited entry is left out rather than crashing the inventory.
            val stack = entry.get("item")?.let { ItemStack.OPTIONAL_CODEC.parse(ops, it).result().orElse(null) } ?: continue
            if (stack.isEmpty) continue
            pets[key] = Seen(stack, number(entry, "level")?.toInt() ?: -1, number(entry, "seen")?.toLong() ?: 0L)
        }
        kept[profile] = pets
        return pets
    }

    /** A number field, or null when it is missing or anything else. */
    private fun number(entry: JsonObject, name: String): Number? {
        val value = entry.get(name)
        return if (value != null && value.isJsonPrimitive && value.asJsonPrimitive.isNumber) value.asNumber else null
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
                        AlpakaAddons.LOGGER.warn("Could not read {}, starting with no pet items", FILE_NAME, e)
                        val aside = AtomicJsonFile.quarantine(f)
                        if (aside == null) readFailed = true
                        StartupNotices.fileProblem(
                            if (aside != null) "Your remembered pet items file was damaged, so it starts empty. The old file was kept as ${aside.name}."
                            else "Your remembered pet items file is damaged, so changes this session aren't saved."
                        )
                    }
                }
            } catch (e: IOException) {
                // There but unreadable (locked by a sync tool, say): it may be fine, so it is left
                // alone and not written over this session.
                AlpakaAddons.LOGGER.warn("Could not read {}; it is not saved this session", FILE_NAME, e)
                readFailed = true
                StartupNotices.fileProblem("Your remembered pet items file couldn't be read, so changes this session aren't saved. Restart the game to try again.")
            }
        }
        fileData = data
        return data
    }

    /** Writes the file in the background, from a copy. */
    private fun save() {
        // Read first, so a file that couldn't be read is known before anything is written over it.
        file()
        if (readFailed) return
        val snapshot = file().deepCopy()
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
