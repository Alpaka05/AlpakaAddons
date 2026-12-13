package net.alpaka.addons.features.skyblockinventory

import net.alpaka.addons.compliance.Outbound
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.playermodel.CurrentEquipment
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
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.InventoryMenu
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack
import java.util.Optional

/**
 * SkyBlock Inventory: the player's own inventory (E) made for SkyBlock.
 *
 * - The worn SkyBlock equipment shows in a column right of the player, where Skyblocker puts it,
 *   with the offhand slot moved one column to the right to make room. What it shows is
 *   [CurrentEquipment]: what Hypixel's menus and the "You equipped" chat line last said, kept per
 *   profile, Rift and Safari. A slot nothing has shown yet says so instead of guessing; a click
 *   opens Stats & Equipment, which reads all four at once.
 * - The recipe book and its button are gone: SkyBlock crafts in its own menu. The book's state
 *   in vanilla's settings is left as it is, so nothing is sent and it is back off SkyBlock.
 * - The 2x2 crafting grid is gone while it is empty; its slots can then not be clicked either. A
 *   grid with something in it stays, so no item is ever out of reach.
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

    /** The crafting grid, its arrow and the result slot, which are covered while hidden. */
    private const val CRAFT_LEFT = 96
    private const val CRAFT_TOP = 16
    private const val CRAFT_RIGHT = 172
    private const val CRAFT_BOTTOM = 54

    /**
     * Plain background rows of the inventory texture right under the crafting area, the same
     * columns, which are laid over it; a resource pack's own background then still matches.
     */
    private const val PLAIN_TOP = 54
    private const val PLAIN_ROWS = 7

    private val SLOT_SPRITE = Identifier.withDefaultNamespace("container/slot")
    private val HIGHLIGHT_BACK = Identifier.withDefaultNamespace("container/slot_highlight_back")
    private val HIGHLIGHT_FRONT = Identifier.withDefaultNamespace("container/slot_highlight_front")

    private val SLOT_NAMES = arrayOf("Necklace", "Cloak", "Belt", "Gloves or Bracelet")

    /** The inventory screen the offhand slot was moved for, while it is open. */
    private var equipmentScreen: Screen? = null

    /** A press on an equipment slot, so its release is kept from the screen too. */
    private var pressConsumed = false

    @JvmStatic
    fun register() {
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen !is InventoryScreen) return@register
            placeOffhand(screen)
            ScreenEvents.afterBackground(screen).register { s, graphics, mouseX, mouseY, _ ->
                extract(s as InventoryScreen, graphics, mouseX, mouseY)
            }
            ScreenMouseEvents.allowMouseClick(screen).register { s, event ->
                if (equipmentSlotAt(s as InventoryScreen, event.x(), event.y()) < 0) return@register true
                pressConsumed = true
                if (event.button() == MouseButtons.LEFT && s.menu.carried.isEmpty) {
                    // Stats & Equipment lists all four worn pieces, in the Rift and on the Safari too.
                    Outbound.command("stats", Outbound.Cause.MENU_CLICK)
                }
                false
            }
            ScreenMouseEvents.allowMouseRelease(screen).register { _, _ ->
                if (!pressConsumed) return@register true
                pressConsumed = false
                false
            }
            ScreenEvents.remove(screen).register { s -> restoreOffhand(s as InventoryScreen) }
        }
    }

    /** For the screenshot tour, which is not on SkyBlock: act as if it were. */
    @JvmField
    var devOnSkyblock = false

    private fun active(): Boolean =
        AlpakaConfig.instance.skyblockInventoryEnabled && (devOnSkyblock || SkyblockUtils.isOnSkyblock())

    /**
     * Whether the equipment column goes on [screen]: only vanilla's own inventory screen, not a
     * subclass another mod puts in its place (Skyblocker's, which has a column of its own).
     */
    private fun wantsEquipment(screen: Screen): Boolean =
        active() && AlpakaConfig.instance.skyblockInventoryShowEquipment && screen.javaClass == InventoryScreen::class.java

    /** Whether the equipment is read from Hypixel's menus for this inventory. */
    @JvmStatic
    fun tracksEquipment(): Boolean {
        val cfg = AlpakaConfig.instance
        return cfg.skyblockInventoryEnabled && cfg.skyblockInventoryShowEquipment
    }

    /** Whether the recipe book of [menu] stays closed and its button away. */
    @JvmStatic
    fun hidesRecipeBook(menu: AbstractContainerMenu?): Boolean =
        menu is InventoryMenu && active() && AlpakaConfig.instance.skyblockInventoryHideRecipeBook

    /** Whether the crafting grid of [screen] is hidden: only while all of it is empty. */
    @JvmStatic
    fun hidesCrafting(screen: Screen): Boolean {
        if (screen !is InventoryScreen) return false
        if (!active() || !AlpakaConfig.instance.skyblockInventoryHideCrafting) return false
        val slots = screen.menu.slots
        for (i in InventoryMenu.RESULT_SLOT until InventoryMenu.CRAFT_SLOT_END) {
            if (i >= slots.size || slots[i].hasItem()) return false
        }
        return true
    }

    /** Whether [slot] of [screen] is left out: drawn, hovered and clicked as if it were not there. */
    @JvmStatic
    fun hidesSlot(screen: AbstractContainerScreen<*>, slot: Slot): Boolean =
        slot.index < InventoryMenu.CRAFT_SLOT_END && screen is InventoryScreen && slot === screen.menu.slots.getOrNull(slot.index) &&
            hidesCrafting(screen)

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
    }

    private fun restoreOffhand(screen: InventoryScreen) {
        if (equipmentScreen !== screen) return
        equipmentScreen = null
        val slot = offhand(screen) ?: return
        if (slot.x == OFFHAND_MOVED_X) (slot as SlotAccessor).`alpaka$setX`(OFFHAND_X)
    }

    // ---- Drawing --------------------------------------------------------------------------------

    private fun origin(screen: InventoryScreen): IntArray {
        val a = screen as AbstractContainerScreenAccessor
        return intArrayOf(a.`alpaka$leftPos`(), a.`alpaka$topPos`())
    }

    /** The equipment slot under the mouse, 0 to 3, or -1. */
    private fun equipmentSlotAt(screen: InventoryScreen, mouseX: Double, mouseY: Double): Int {
        if (equipmentScreen !== screen || !wantsEquipment(screen)) return -1
        val (left, top) = origin(screen).let { it[0] to it[1] }
        val x = mouseX - (left + EQUIP_X)
        if (x < -1 || x >= 17) return -1
        for (i in 0 until 4) {
            val y = mouseY - (top + EQUIP_Y + i * 18)
            if (y >= -1 && y < 17) return i
        }
        return -1
    }

    private fun extract(screen: InventoryScreen, graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val (left, top) = origin(screen).let { it[0] to it[1] }
        if (hidesCrafting(screen)) coverCrafting(graphics, left, top)
        if (equipmentScreen === screen && wantsEquipment(screen)) {
            extractEquipment(screen, graphics, left, top, mouseX, mouseY)
        }
    }

    private fun coverCrafting(graphics: GuiGraphicsExtractor, left: Int, top: Int) {
        val width = CRAFT_RIGHT - CRAFT_LEFT
        var y = CRAFT_TOP
        while (y < CRAFT_BOTTOM) {
            val rows = minOf(PLAIN_ROWS, CRAFT_BOTTOM - y)
            graphics.blit(
                RenderPipelines.GUI_TEXTURED, AbstractContainerScreen.INVENTORY_LOCATION,
                left + CRAFT_LEFT, top + y, CRAFT_LEFT.toFloat(), PLAIN_TOP.toFloat(), width, rows, 256, 256,
            )
            y += rows
        }
    }

    private fun extractEquipment(screen: InventoryScreen, graphics: GuiGraphicsExtractor, left: Int, top: Int, mouseX: Int, mouseY: Int) {
        val font = Minecraft.getInstance().font
        val items = CurrentEquipment.items()
        val hovered = equipmentSlotAt(screen, mouseX.toDouble(), mouseY.toDouble())
        // The column's last slot is vanilla's offhand frame; the offhand gets a frame where it went.
        for (i in 0 until 3) {
            graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SLOT_SPRITE, left + EQUIP_X - 1, top + EQUIP_Y - 1 + i * 18, 18, 18)
        }
        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SLOT_SPRITE, left + OFFHAND_MOVED_X - 1, top + EQUIP_Y - 1 + 3 * 18, 18, 18)

        for (i in 0 until 4) {
            val x = left + EQUIP_X
            val y = top + EQUIP_Y + i * 18
            if (i == hovered) graphics.blitSprite(RenderPipelines.GUI_TEXTURED, HIGHLIGHT_BACK, x - 4, y - 4, 24, 24)
            val stack = items?.getOrNull(i)
            when {
                stack == null -> graphics.centeredText(font, "?", x + 8, y + 4, UNKNOWN_COLOR)
                !stack.isEmpty -> {
                    graphics.item(stack, x, y)
                    graphics.itemDecorations(font, stack, x, y)
                }
            }
            if (i == hovered) graphics.blitSprite(RenderPipelines.GUI_TEXTURED, HIGHLIGHT_FRONT, x - 4, y - 4, 24, 24)
        }

        if (hovered >= 0 && screen.menu.carried.isEmpty) {
            val stack = items?.getOrNull(hovered)
            if (stack != null && !stack.isEmpty) {
                graphics.setTooltipForNextFrame(font, stack, mouseX, mouseY)
            } else {
                graphics.setTooltipForNextFrame(font, tooltip(hovered, stack), Optional.empty(), mouseX, mouseY, null, true)
            }
        }
    }

    private const val UNKNOWN_COLOR = 0xFF8B8B8B.toInt()

    private fun tooltip(slot: Int, stack: ItemStack?): List<Component> {
        val lines = ArrayList<Component>()
        lines += Component.literal(SLOT_NAMES[slot])
        if (stack == null) {
            lines += Component.literal("Not seen yet.").withStyle(ChatFormatting.GRAY)
        } else {
            lines += Component.literal("Empty").withStyle(ChatFormatting.GRAY)
        }
        lines += Component.literal("Click to open Stats & Equipment.").withStyle(ChatFormatting.YELLOW)
        return lines
    }
}
