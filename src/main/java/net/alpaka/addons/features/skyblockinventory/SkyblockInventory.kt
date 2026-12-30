package net.alpaka.addons.features.skyblockinventory

import net.alpaka.addons.client.gui.MenuMouse
import net.alpaka.addons.client.gui.TitledTooltip
import net.alpaka.addons.compliance.Outbound
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.playermodel.CurrentEquipment
import net.alpaka.addons.features.playermodel.CurrentPet
import net.alpaka.addons.features.playermodel.PetText
import net.alpaka.addons.mixin.AbstractContainerScreenAccessor
import net.alpaka.addons.mixin.SlotAccessor
import net.alpaka.addons.utils.MouseButtons
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.client.gui.GuiPipeline
import net.minecraft.data.AtlasIds
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.InventoryMenu
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack

/**
 * SkyBlock Inventory: the player's own inventory (E) made for SkyBlock.
 *
 * - The worn SkyBlock equipment shows in a column right of the player, where Skyblocker puts it,
 *   with the offhand slot moved one column to the right to make room. What it shows is
 *   [CurrentEquipment]: what Hypixel's menus and the "You equipped" chat line last said, kept per
 *   profile, Rift and Safari. A slot nothing has shown yet says so instead of guessing; a click
 *   opens Stats & Equipment, which reads all four at once.
 * - SkyBlock has no use for the offhand, so the pet that is out ([CurrentPet]) takes its slot. The
 *   offhand stays while something is in it. Its tooltip is the pet's full item from the Pets menu
 *   ([PetMenuItems]) once that has shown it, marked with when it was seen.
 * - The recipe book and its button are gone: SkyBlock crafts in its own menu. The book's state
 *   in vanilla's settings is left as it is, so nothing is sent and it is back off SkyBlock.
 *
 * Off SkyBlock the inventory is vanilla.
 */
object SkyblockInventory {

    /** Where the equipment column starts, in the inventory's own pixels: right of the player box. */
    private const val EQUIP_X = 77
    private const val EQUIP_Y = 8

    /** The offhand slot's x in vanilla, and where it goes while the equipment takes its place. */
    private const val OFFHAND_X = 77
    private const val OFFHAND_MOVED_X = 98

    /** The mod's slots: the four equipment slots, necklace to gloves, then the pet. */
    private const val PET = 4

    private val SLOT_SPRITE = Identifier.withDefaultNamespace("container/slot")

    /**
     * For resource packs only, the mod has none itself: the frame of the moved offhand (or pet) slot.
     * A pack that draws the slots into its inventory picture leaves [SLOT_SPRITE] transparent, and
     * cannot paint this slot there either, since it is only in use while the equipment shows.
     * 22x22, so [PACK_FRAME_MARGIN] pixels wider than the slot on every side, for a border around it.
     */
    private val PACK_OFFHAND_FRAME = Identifier.fromNamespaceAndPath("alpaka", "container/slot/offhand_moved")
    private const val PACK_FRAME_MARGIN = 2

    private val HIGHLIGHT_BACK = Identifier.withDefaultNamespace("container/slot_highlight_back")
    private val HIGHLIGHT_FRONT = Identifier.withDefaultNamespace("container/slot_highlight_front")

    /** Outlines of what goes into an empty slot, as vanilla has them for armor. */
    private val EMPTY_ICONS = arrayOf("necklace", "cloak", "belt", "gloves", "pet")
        .map { Identifier.fromNamespaceAndPath("alpaka", "container/slot/$it") }

    private val SLOT_NAMES = arrayOf("Necklace", "Cloak", "Belt", "Gloves or Bracelet", "Pet")

    private const val UNKNOWN_COLOR = 0xFF8B8B8B.toInt()

    /** The inventory screen the offhand slot was moved for, while it is open. */
    private var equipmentScreen: Screen? = null

    /**
     * The screen in which a press landed on one of the mod's slots, so the release there is kept
     * from it too. Tied to the screen: when the menu the press asked for replaced it before the
     * release, the next inventory's first release is its own.
     */
    private var pressedIn: Screen? = null

    @JvmStatic
    fun register() {
        PetMenuItems.register()
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen !is InventoryScreen) return@register
            placeOffhand(screen)
            ScreenEvents.afterBackground(screen).register { s, graphics ->
                extract(s as InventoryScreen, graphics, MenuMouse.x(s, graphics), MenuMouse.y(s, graphics))
            }
            ScreenMouseEvents.allowMouseClick(screen).register { s, event ->
                val slot = slotAt(s as InventoryScreen, event.x(), event.y())
                if (slot < 0) return@register true
                pressedIn = s
                if (event.button() == MouseButtons.LEFT && s.menu.carried.isEmpty) {
                    // Stats & Equipment lists all four worn pieces, in the Rift and on the Safari too.
                    Outbound.command(if (slot == PET) "pets" else "stats", Outbound.Cause.MENU_CLICK)
                }
                false
            }
            ScreenMouseEvents.allowMouseRelease(screen).register { s, _ ->
                if (pressedIn !== s) return@register true
                pressedIn = null
                false
            }
            ScreenEvents.remove(screen).register { s ->
                if (pressedIn === s) pressedIn = null
                restoreOffhand(s as InventoryScreen)
            }
        }
    }

    /** For the screenshot tour, which is not on SkyBlock: act as if it were. */
    @JvmField
    var devOnSkyblock = false

    private fun active(): Boolean =
        AlpakaConfig.instance.skyblockInventoryEnabled && (devOnSkyblock || SkyblockUtils.isOnSkyblock())

    /**
     * Whether the mod's own slots go on [screen]: only vanilla's own inventory screen, not a
     * subclass another mod puts in its place (Skyblocker's, which has an equipment column of its own).
     */
    private fun ownScreen(screen: Screen): Boolean = screen.javaClass == InventoryScreen::class.java

    private fun wantsEquipment(screen: Screen): Boolean =
        active() && AlpakaConfig.instance.skyblockInventoryShowEquipment && ownScreen(screen)

    /** Whether the pet takes the offhand's place: only while the offhand is empty. */
    private fun wantsPet(screen: Screen): Boolean {
        if (!active() || !AlpakaConfig.instance.skyblockInventoryPetSlot || !ownScreen(screen)) return false
        val offhand = offhand(screen as InventoryScreen) ?: return false
        return !offhand.hasItem()
    }

    /** Whether the equipment is read from Hypixel's menus for this inventory. */
    @JvmStatic
    fun tracksEquipment(): Boolean {
        val cfg = AlpakaConfig.instance
        return cfg.skyblockInventoryEnabled && cfg.skyblockInventoryShowEquipment
    }

    /** Whether the pet that is out is followed for this inventory. */
    @JvmStatic
    fun tracksPet(): Boolean {
        val cfg = AlpakaConfig.instance
        return cfg.skyblockInventoryEnabled && cfg.skyblockInventoryPetSlot
    }

    /** Whether the recipe book of [menu] stays closed and its button away. */
    @JvmStatic
    fun hidesRecipeBook(menu: AbstractContainerMenu?): Boolean =
        menu is InventoryMenu && active() && AlpakaConfig.instance.skyblockInventoryHideRecipeBook

    /** Whether [slot] of [screen] is left out: drawn, hovered and clicked as if it were not there. */
    @JvmStatic
    fun hidesSlot(screen: AbstractContainerScreen<*>, slot: Slot): Boolean {
        if (screen !is InventoryScreen || slot !== screen.menu.slots.getOrNull(slot.index)) return false
        return slot.index == InventoryMenu.SHIELD_SLOT && wantsPet(screen)
    }

    // ---- Offhand --------------------------------------------------------------------------------

    private fun offhand(screen: InventoryScreen): Slot? = screen.menu.slots.getOrNull(InventoryMenu.SHIELD_SLOT)

    /**
     * Moves the offhand slot out of the equipment column's way, or back. The menu is the player's
     * own and outlives the screen, so it is put back when the screen closes. A slot another mod has
     * moved somewhere else is left there.
     */
    private fun placeOffhand(screen: InventoryScreen) {
        val slot = offhand(screen) ?: return
        val want = wantsEquipment(screen)
        if (want && slot.x == OFFHAND_X) (slot as SlotAccessor).`alpaka$setX`(OFFHAND_MOVED_X)
        if (!want && slot.x == OFFHAND_MOVED_X && equipmentScreen != null) (slot as SlotAccessor).`alpaka$setX`(OFFHAND_X)
        equipmentScreen = if (want && slot.x == OFFHAND_MOVED_X) screen else null
        // The screen has laid out a widget for the slot already, where it was before.
        screen.updateScreenPositions()
    }

    private fun restoreOffhand(screen: InventoryScreen) {
        if (equipmentScreen !== screen) return
        equipmentScreen = null
        val slot = offhand(screen) ?: return
        if (slot.x == OFFHAND_MOVED_X) (slot as SlotAccessor).`alpaka$setX`(OFFHAND_X)
    }

    // ---- Slots ----------------------------------------------------------------------------------

    private fun showsEquipment(screen: InventoryScreen): Boolean = equipmentScreen === screen && wantsEquipment(screen)

    /** Where the mod's slot [slot] sits, in the inventory's own pixels; null while it is not shown. */
    private fun slotPos(screen: InventoryScreen, slot: Int): IntArray? {
        if (slot == PET) {
            if (!wantsPet(screen)) return null
            // Wherever the offhand is: moved beside the equipment, or vanilla's place without it.
            val offhand = offhand(screen) ?: return null
            return intArrayOf(offhand.x, offhand.y)
        }
        if (!showsEquipment(screen)) return null
        return intArrayOf(EQUIP_X, EQUIP_Y + slot * 18)
    }

    private fun origin(screen: InventoryScreen): IntArray {
        val a = screen as AbstractContainerScreenAccessor
        return intArrayOf(a.`alpaka$leftPos`(), a.`alpaka$topPos`())
    }

    /** The mod's slot under the mouse, 0 to [PET], or -1. */
    private fun slotAt(screen: InventoryScreen, mouseX: Double, mouseY: Double): Int {
        val (left, top) = origin(screen)
        for (i in 0..PET) {
            val pos = slotPos(screen, i) ?: continue
            val x = mouseX - (left + pos[0])
            val y = mouseY - (top + pos[1])
            if (x >= -1 && x < 17 && y >= -1 && y < 17) return i
        }
        return -1
    }

    // ---- Drawing --------------------------------------------------------------------------------

    /** The frame of the moved offhand slot at [x], [y]: the resource pack's own, or vanilla's slot. */
    private fun extractOffhandFrame(graphics: GuiGraphicsExtractor, x: Int, y: Int) {
        val atlas = Minecraft.getInstance().atlasManager.getAtlasOrThrow(AtlasIds.GUI)
        val packFrame = atlas.getSprite(PACK_OFFHAND_FRAME)
        if (packFrame === atlas.missingSprite()) {
            graphics.blitSprite(GuiPipeline.TEXTURED, SLOT_SPRITE, x, y, 18, 18)
            return
        }
        val size = 18 + 2 * PACK_FRAME_MARGIN
        graphics.blitSprite(GuiPipeline.TEXTURED, packFrame, x - PACK_FRAME_MARGIN, y - PACK_FRAME_MARGIN, size, size)
    }

    private fun extract(screen: InventoryScreen, graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val (left, top) = origin(screen)
        if (showsEquipment(screen)) {
            // The column's last slot is vanilla's offhand frame; the offhand (or the pet) gets a
            // frame where it went.
            for (i in 0 until 3) {
                graphics.blitSprite(GuiPipeline.TEXTURED, SLOT_SPRITE, left + EQUIP_X - 1, top + EQUIP_Y - 1 + i * 18, 18, 18)
            }
            extractOffhandFrame(graphics, left + OFFHAND_MOVED_X - 1, top + EQUIP_Y - 1 + 3 * 18)
        }

        val equipment = if (showsEquipment(screen)) CurrentEquipment.items() else null
        val pet = if (wantsPet(screen)) CurrentPet.view() else null
        val petSeen = pet?.key?.let { PetMenuItems.seen(it) }
        val hovered = slotAt(screen, mouseX.toDouble(), mouseY.toDouble())
        val font = Minecraft.getInstance().font
        for (i in 0..PET) {
            val pos = slotPos(screen, i) ?: continue
            val x = left + pos[0]
            val y = top + pos[1]
            if (i == hovered) graphics.blitSprite(GuiPipeline.TEXTURED, HIGHLIGHT_BACK, x - 4, y - 4, 24, 24)
            val known: Boolean
            val stack: ItemStack?
            if (i == PET) {
                // The menu's item wears the pet's own head, skin included.
                stack = petSeen?.stack ?: pet!!.item
                known = pet!!.known && (pet.name == null || stack != null)
            } else {
                stack = equipment?.getOrNull(i)
                known = stack != null
            }
            when {
                !known -> graphics.centeredText(font, "?", x + 8, y + 4, UNKNOWN_COLOR)
                stack == null || stack.isEmpty ->
                    graphics.blitSprite(GuiPipeline.TEXTURED, EMPTY_ICONS[i], x, y, 16, 16)
                else -> {
                    graphics.item(stack, x, y)
                    graphics.itemDecorations(font, stack, x, y)
                }
            }
            if (i == hovered) graphics.blitSprite(GuiPipeline.TEXTURED, HIGHLIGHT_FRONT, x - 4, y - 4, 24, 24)
        }

        if (hovered < 0 || !screen.menu.carried.isEmpty) return
        if (hovered == PET) {
            TitledTooltip.show(graphics, font, petTooltip(pet!!, petSeen), mouseX, mouseY)
            return
        }
        val stack = equipment?.getOrNull(hovered)
        if (stack != null && !stack.isEmpty) {
            graphics.setTooltipForNextFrame(font, stack, mouseX, mouseY)
        } else {
            TitledTooltip.show(graphics, font, equipmentTooltip(hovered, stack), mouseX, mouseY)
        }
    }

    private fun equipmentTooltip(slot: Int, stack: ItemStack?): List<Component> = listOf(
        Component.literal(SLOT_NAMES[slot]),
        Component.literal(if (stack == null) "Not seen yet." else "Empty").withStyle(ChatFormatting.GRAY),
        Component.literal("Click to open Stats & Equipment.").withStyle(ChatFormatting.YELLOW),
    )

    private fun petTooltip(pet: CurrentPet.View, seen: PetMenuItems.Seen?): List<Component> {
        if (seen != null && pet.name != null) return seenPetTooltip(pet, seen)
        return shortPetTooltip(pet)
    }

    /**
     * The item as the Pets menu showed it, without the menu's click hints, and when that was. A pet
     * that has levelled up since keeps its current level in the title, and the stats say which
     * level they are from.
     */
    private fun seenPetTooltip(pet: CurrentPet.View, seen: PetMenuItems.Seen): List<Component> {
        val lines = Screen.getTooltipFromItem(Minecraft.getInstance(), seen.stack)
            .filterNot { PetText.isClickHint(it.string) }
            .toMutableList()
        while (lines.size > 1 && lines.last().string.isBlank()) lines.removeAt(lines.size - 1)
        val levelledUp = pet.level >= 0 && seen.level >= 0 && pet.level != seen.level
        if (levelledUp && lines.isNotEmpty()) lines[0] = pet.name!!
        val age = age(System.currentTimeMillis() - seen.seenAtMs)
        lines += Component.empty()
        lines += Component.literal(
            if (levelledUp) "Stats as of Lvl ${seen.level}, seen in Pets $age." else "As seen in Pets $age."
        ).withStyle(ChatFormatting.DARK_GRAY)
        lines += Component.literal("Click to open Pets.").withStyle(ChatFormatting.YELLOW)
        return lines
    }

    private fun age(ms: Long): String {
        val minutes = ms / 60_000L
        return when {
            minutes < 1 -> "just now"
            minutes < 60 -> "${minutes} min ago"
            minutes < 48 * 60 -> "${minutes / 60} h ago"
            else -> "${minutes / (24 * 60)} days ago"
        }
    }

    private fun shortPetTooltip(pet: CurrentPet.View): List<Component> = listOf(
        pet.name ?: Component.literal(SLOT_NAMES[PET]),
        Component.literal(
            when {
                !pet.known -> "Not seen yet: summon a pet, or turn on the Pet widget of the tab list."
                pet.name == null -> "No pet out."
                else -> "Open Pets once to see its stats here."
            }
        ).withStyle(ChatFormatting.GRAY),
        Component.literal("Click to open Pets.").withStyle(ChatFormatting.YELLOW),
    )
}
