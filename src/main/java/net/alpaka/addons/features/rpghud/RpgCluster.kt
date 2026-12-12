package net.alpaka.addons.features.rpghud

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import net.alpaka.addons.client.gui.AlpakaGuiElementSink
import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.GradientRoundedRectRenderState
import net.alpaka.addons.client.gui.HudPanel
import net.alpaka.addons.client.gui.ModernGuiUtils
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.inventoryhud.InventoryHudFeature
import net.alpaka.addons.features.inventoryhud.InventoryHudRenderer
import net.alpaka.addons.features.playermodel.CurrentPet
import net.minecraft.client.AttackIndicatorStatus
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.core.component.DataComponents
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.ResolvableProfile
import org.joml.Matrix3x2f

/**
 * The RPG HUD's block around the hotbar: the hotbar on a panel in the HUD's look, the inventory's
 * rows on top of it, and the armor and the pet in slots to the right. [ClusterLayout] says where
 * each part stands; this draws them.
 *
 * The panel under the hotbar has to be on screen before vanilla draws the hotbar's items, so it is
 * drawn from a hook at the start of vanilla's hotbar; everything else is drawn with the mod's other
 * HUDs. Items are drawn at their plain 16 pixels on whole pixels, never under a scale.
 */
object RpgCluster {

    private const val PANEL = 0xD1160E0B.toInt()
    private const val EDGE = 0x1FFFFFFF
    private const val WELL = 0x12FFFFFF
    private const val DIVIDER = 0x24FFFFFF
    private const val SELECTED = 0x24FFFFFF
    /** An empty armor slot shows the piece's outline, as the inventory screen does, but faint. */
    private const val EMPTY_TINT = 0x59FFFFFF
    private const val RADIUS = HudPanel.RADIUS
    /** The selection mark follows the selected slot this fast (time constant, seconds). */
    private const val SELECT_TAU = 0.045
    /** A pose scales or turns by less than this: over a whole screen that is under a pixel. */
    private const val SAME_SCALE = 1.0e-3f

    private val HOTBAR_SPRITE: Identifier = Identifier.withDefaultNamespace("hud/hotbar")
    private val SELECTION_SPRITE: Identifier = Identifier.withDefaultNamespace("hud/hotbar_selection")
    private val EMPTY_ARMOR: Array<Identifier> = arrayOf(
        Identifier.withDefaultNamespace("container/slot/helmet"),
        Identifier.withDefaultNamespace("container/slot/chestplate"),
        Identifier.withDefaultNamespace("container/slot/leggings"),
        Identifier.withDefaultNamespace("container/slot/boots"),
    )
    private val ARMOR = arrayOf(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)

    /** Whether vanilla's hotbar hook has run: the hotbar only loses its texture once the panel can replace it. */
    private var hotbarHookSeen = false

    /**
     * Whether another mod draws the hotbar somewhere else or at another size (VanillaHUD does, by
     * a transform around vanilla's whole hotbar method). The block is built around the hotbar's own
     * place, so a moved hotbar keeps vanilla's look and the block does without it.
     */
    private var hotbarMoved = false

    private var selectionAt = -1f
    private var selectionMs = 0L

    private var petProfile: ResolvableProfile? = null
    private var petStack: ItemStack = ItemStack.EMPTY

    private var laid: ClusterLayout.Result? = null
    private var laidKey = -1L

    /** The hotbar on the HUD's own panel instead of vanilla's texture. */
    @JvmStatic
    fun stylesHotbar(): Boolean =
        hotbarHookSeen && !hotbarMoved && AlpakaConfig.instance.rpgHudHotbar && RpgHud.active()

    /**
     * The inventory's rows are part of the block: the Inventory HUD is attached to the hotbar and up
     * for good. One that only peeks in cannot be, or the bars above it would jump with every peek.
     */
    @JvmStatic
    fun holdsInventory(): Boolean =
        RpgHud.active() && AlpakaConfig.instance.inventoryHudAttachToHotbar && InventoryHudFeature.standing()

    /** An attached Inventory HUD wears the block's look and grid, in the block or peeking in above it. */
    @JvmStatic
    fun stylesInventory(): Boolean = RpgHud.active() && AlpakaConfig.instance.inventoryHudAttachToHotbar

    @JvmStatic
    fun layout(): ClusterLayout.Result {
        val window = Minecraft.getInstance().window
        val cfg = AlpakaConfig.instance
        val hotbar = stylesHotbar()
        val inventory = holdsInventory()
        val reserved = rightOfHotbar()
        val key = (window.guiScaledWidth.toLong() shl 32) or (window.guiScaledHeight.toLong() shl 12) or
            (reserved.toLong() shl 4) or (if (hotbar) 1L else 0L) or (if (inventory) 2L else 0L) or
            (if (cfg.rpgHudShowArmor) 4L else 0L) or (if (cfg.rpgHudShowPet) 8L else 0L)
        laid?.let { if (key == laidKey) return it }
        return ClusterLayout.lay(
            window.guiScaledWidth, window.guiScaledHeight, hotbar, inventory, cfg.rpgHudShowArmor, cfg.rpgHudShowPet, reserved,
        ).also {
            laid = it
            laidKey = key
        }
    }

    /**
     * How much room vanilla needs right of the hotbar. The attack indicator comes and goes with
     * every swing, so its place is kept free for as long as the option puts it there.
     */
    private fun rightOfHotbar(): Int {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return 0
        // Vanilla draws the offhand slot on the side of the arm that holds it, the indicator on the other.
        val offhandRight = player.mainArm == HumanoidArm.LEFT
        return when {
            offhandRight -> if (player.offhandItem.isEmpty) 0 else ClusterLayout.OFFHAND_WIDTH
            mc.options.attackIndicator().get() == AttackIndicatorStatus.HOTBAR -> ClusterLayout.ATTACK_INDICATOR_WIDTH
            else -> 0
        }
    }

    /** Whether this is one of the two hotbar sprites the panel and the selection mark stand in for. */
    @JvmStatic
    fun replaces(sprite: Identifier): Boolean =
        stylesHotbar() && (sprite == HOTBAR_SPRITE || sprite == SELECTION_SPRITE)

    /** From the start of vanilla's hotbar, before its items: the panel they stand on. */
    @JvmStatic
    fun drawUnderHotbar(graphics: GuiGraphicsExtractor) {
        hotbarHookSeen = true
        hotbarMoved = !plain(graphics.pose())
        if (!stylesHotbar()) return
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        val place = layout()
        drawPanel(graphics, place)

        // The selected slot: a lighter well with an edge in the accent, sliding over when it changes.
        val selected = player.inventory.selectedSlot.toFloat()
        val now = System.currentTimeMillis()
        if (selectionAt < 0f || AlpakaConfig.instance.rpgHudReduceMotion) {
            selectionAt = selected
        } else {
            val dt = (now - selectionMs).coerceIn(0L, 100L) / 1000.0
            selectionAt += (selected - selectionAt) * (1.0 - exp(-dt / SELECT_TAU)).toFloat()
            if (abs(selected - selectionAt) < 0.01f) selectionAt = selected
        }
        selectionMs = now
        val sink = graphics as? AlpakaGuiElementSink ?: return
        val k = mc.window.guiScale.toFloat()
        val pose = graphics.pose()
        pose.pushMatrix()
        // On whole screen pixels, so the mark's one-pixel edge stays one pixel wide on its way.
        pose.translate((place.itemsX - 2 + selectionAt * ClusterLayout.PITCH).let { (it * k).roundToInt() / k }, (place.hotbarY - 2).toFloat())
        rect(sink, graphics, 0, 0, 20, 20, 3, 0, SELECTED, k)
        rect(sink, graphics, 0, 0, 20, 20, 3, 1, AlpakaStyle.accent(), k)
        pose.popMatrix()
    }

    /**
     * Whether [pose] leaves everything where it is drawn: vanilla draws its hotbar under such a one.
     * A mod that puts the hotbar back where it was does so by adding and taking away an offset,
     * which at large coordinates leaves a rounding error; under half a screen pixel is not moved.
     */
    private fun plain(pose: Matrix3x2f): Boolean {
        val toScreen = Minecraft.getInstance().window.guiScale.toFloat()
        return abs(pose.m00 - 1f) < SAME_SCALE && abs(pose.m11 - 1f) < SAME_SCALE &&
            abs(pose.m01) < SAME_SCALE && abs(pose.m10) < SAME_SCALE &&
            abs(pose.m20) * toScreen < 0.5f && abs(pose.m21) * toScreen < 0.5f
    }

    /** With the mod's other HUDs: what is not under vanilla's hotbar items. */
    fun draw(graphics: GuiGraphicsExtractor) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        val place = layout()
        // Without the hotbar's panel under it the inventory still needs one of its own.
        if (!stylesHotbar()) drawPanel(graphics, place)
        if (place.gridY >= 0) {
            InventoryHudRenderer.drawGrid(graphics, place.itemsX, place.gridY, ClusterLayout.PITCH)
        }

        place.armor?.let { box ->
            panel(graphics, box.x0, box.y0, box.x1, box.y1, 1f)
            for (i in 0 until ClusterLayout.ARMOR_SLOTS) {
                val x = place.armorX[i]
                val y = place.armorY[i]
                well(graphics, x, y, 1f)
                val stack = player.getItemBySlot(ARMOR[i])
                if (stack.isEmpty) {
                    graphics.blitSprite(RenderPipelines.GUI_TEXTURED, EMPTY_ARMOR[i], x, y, 16, 16, EMPTY_TINT)
                } else {
                    graphics.item(stack, x, y)
                    graphics.itemDecorations(mc.font, stack, x, y)
                }
            }
        }
        place.pet?.let { box ->
            panel(graphics, box.x0, box.y0, box.x1, box.y1, 1f)
            well(graphics, place.petX, place.petY, 1f)
            val stack = petHead(if (RpgHud.demo) CurrentPet.sampleHead() else CurrentPet.slotHead())
            if (!stack.isEmpty) graphics.item(stack, place.petX, place.petY)
        }
    }

    /** The pet's head as an item, built once per head. */
    private fun petHead(profile: ResolvableProfile?): ItemStack {
        if (profile == null) return ItemStack.EMPTY
        if (profile !== petProfile) {
            petProfile = profile
            petStack = ItemStack(Items.PLAYER_HEAD).also { it.set(DataComponents.PROFILE, profile) }
        }
        return petStack
    }

    /** The block's own panel: under the hotbar, the inventory's rows, or both with a line between them. */
    private fun drawPanel(graphics: GuiGraphicsExtractor, place: ClusterLayout.Result) {
        val box = place.panel ?: return
        panel(graphics, box.x0, box.y0, box.x1, box.y1, 1f)
        if (place.divider >= 0) graphics.fill(box.x0 + 3, place.divider, box.x1 - 3, place.divider + 1, DIVIDER)
        if (place.gridY >= 0) wells(graphics, place.itemsX, place.gridY, ClusterLayout.ROWS, 1f)
        if (stylesHotbar()) wells(graphics, place.itemsX, place.hotbarY, 1, 1f)
    }

    /** A panel in the block's look; [alpha] fades it as a whole. */
    @JvmStatic
    fun panel(graphics: GuiGraphicsExtractor, x0: Int, y0: Int, x1: Int, y1: Int, alpha: Float) {
        val sink = graphics as? AlpakaGuiElementSink
        if (sink == null) {
            ModernGuiUtils.drawRect(graphics, x0, y0, x1 - x0, y1 - y0, fade(PANEL, alpha))
            return
        }
        val k = Minecraft.getInstance().window.guiScale.toFloat()
        val pose = graphics.pose()
        pose.pushMatrix()
        pose.translate(x0.toFloat(), y0.toFloat())
        rect(sink, graphics, 0, 0, x1 - x0, y1 - y0, RADIUS, 0, fade(PANEL, alpha), k)
        rect(sink, graphics, 0, 0, x1 - x0, y1 - y0, RADIUS, 1, fade(EDGE, alpha), k)
        pose.popMatrix()
    }

    /** [rows] rows of nine slot wells; ([x], [y]) is the first item's corner. */
    @JvmStatic
    fun wells(graphics: GuiGraphicsExtractor, x: Int, y: Int, rows: Int, alpha: Float) {
        for (row in 0 until rows) {
            for (column in 0 until ClusterLayout.COLUMNS) {
                well(graphics, x + column * ClusterLayout.PITCH, y + row * ClusterLayout.PITCH, alpha)
            }
        }
    }

    /** The well of the slot whose item stands at ([x], [y]): a hair lighter than the panel, a pixel around the item. */
    private fun well(graphics: GuiGraphicsExtractor, x: Int, y: Int, alpha: Float) {
        graphics.fill(x - 1, y - 1, x + 17, y + 17, fade(WELL, alpha))
    }

    private fun fade(argb: Int, alpha: Float): Int {
        if (alpha >= 1f) return argb
        return (((argb ushr 24) * alpha.coerceIn(0f, 1f)).roundToInt() shl 24) or (argb and 0xFFFFFF)
    }

    /** A rounded rectangle in GUI pixels under the current pose; [thickness] 0 fills it. */
    private fun rect(
        sink: AlpakaGuiElementSink, graphics: GuiGraphicsExtractor, x0: Int, y0: Int, x1: Int, y1: Int,
        radius: Int, thickness: Int, color: Int, toScreen: Float,
    ) {
        sink.`alpaka$submitElement`(
            GradientRoundedRectRenderState(
                Matrix3x2f(graphics.pose()), x0, y0, x1, y1, (radius * toScreen).roundToInt(),
                if (thickness == 0) 0 else maxOf(1, (thickness * toScreen).roundToInt()),
                color, color, color, color, toScreen, sink.`alpaka$currentScissor`(),
            )
        )
    }
}
