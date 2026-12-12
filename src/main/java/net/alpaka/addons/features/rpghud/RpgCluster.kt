package net.alpaka.addons.features.rpghud

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import net.alpaka.addons.client.gui.AlpakaGuiElementSink
import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.GradientRoundedRectRenderState
import net.alpaka.addons.client.gui.HudPanel
import net.alpaka.addons.client.gui.ModernGuiUtils
import net.alpaka.addons.compat.GnetumCompat
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.inventoryhud.InventoryHudFeature
import net.alpaka.addons.features.inventoryhud.InventoryHudRenderer
import net.alpaka.addons.features.playermodel.CurrentPet
import net.minecraft.ChatFormatting
import net.minecraft.client.AttackIndicatorStatus
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.util.FormattedCharSequence
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.ResolvableProfile
import org.joml.Matrix3x2f

/**
 * The RPG HUD's block around the hotbar: one panel with the bars, the inventory's rows and the
 * hotbar, a panel beside it with the pet and the armor, and the held item's card next to that.
 * [ClusterLayout] says where each part stands; this draws them.
 *
 * The panels are the mod's HUD glass, as the Inventory HUD's panel is: the world blurred behind a
 * tint, a soft shadow, and that HUD's frame around it. They take the Inventory HUD's background
 * opacity and frame, so the block and an Inventory HUD that only peeks in above it are one family.
 *
 * Vanilla draws the hotbar's items itself, before the mod's HUDs are drawn, and the block's panel
 * has to lie under them. So the panels' glass goes into the layer under the whole HUD, which the
 * chat's glass uses for the same reason, and nothing is drawn from inside vanilla's hotbar. That
 * layer does not keep the order its elements come in, so only the glass goes there: the frame, the
 * line over the hotbar and the selection mark are thin lines that cross no item, and are drawn with
 * everything else. Items are drawn at 16 pixels or twice that, on whole pixels.
 */
object RpgCluster {

    private const val DIVIDER = 0x1FFFFFFF
    /** An empty armor slot shows the piece's outline, as the inventory screen does, but faint. */
    private const val EMPTY_TINT = 0x59FFFFFF
    private const val RADIUS = HudPanel.RADIUS
    /** The selection mark follows the selected slot this fast (time constant, seconds). */
    private const val SELECT_TAU = 0.045
    /** A pose scales or turns by less than this: over a whole screen that is about a pixel. */
    private const val SAME_SCALE = 1.0e-3f
    /** From one line of the card's text to the next. */
    private const val LINE = 10
    /** The card's text stands this far under the card's top edge. */
    private const val TEXT_TOP = 4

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

    private var nameStack: ItemStack? = null
    private var nameSource: Component? = null
    private var nameFont = -1
    private var nameSmooth = false
    private var nameLines: List<FormattedCharSequence> = emptyList()

    /** How tall the card stood above the block when it was last drawn there, or 0. */
    private var cardAbove = 0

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

    /** The held item's picture and name stand on the card, in place of vanilla's line over the hotbar. */
    @JvmStatic
    fun showsHeldItem(): Boolean = RpgHud.active() && AlpakaConfig.instance.rpgHudShowHeldItem

    @JvmStatic
    fun layout(): ClusterLayout.Result {
        val window = Minecraft.getInstance().window
        val cfg = AlpakaConfig.instance
        val hotbar = stylesHotbar()
        val inventory = holdsInventory()
        val bars = RpgHud.docked()
        val reserved = rightOfHotbar()
        val key = (window.guiScaledWidth.toLong() shl 32) or (window.guiScaledHeight.toLong() shl 13) or
            (reserved.toLong() shl 5) or (if (hotbar) 1L else 0L) or (if (inventory) 2L else 0L) or
            (if (cfg.rpgHudShowArmor) 4L else 0L) or (if (cfg.rpgHudShowPet) 8L else 0L) or (if (bars) 16L else 0L)
        laid?.let { if (key == laidKey) return it }
        return ClusterLayout.lay(
            window.guiScaledWidth, window.guiScaledHeight, hotbar, inventory, bars, cfg.rpgHudShowArmor, cfg.rpgHudShowPet, reserved,
        ).also {
            laid = it
            laidKey = key
        }
    }

    /**
     * How far up from the screen's bottom the block reaches in the screen's middle, the held
     * item's card included where it stands above the block.
     */
    @JvmStatic
    fun reach(): Int {
        val place = layout()
        val block = Minecraft.getInstance().window.guiScaledHeight - place.top
        return if (place.infoAbove && cardAbove > 0) block + ClusterLayout.GAP + cardAbove else block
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

    /** From the start of vanilla's hotbar: whether it is drawn in its own place this frame. */
    @JvmStatic
    fun atHotbar(graphics: GuiGraphicsExtractor) {
        hotbarHookSeen = true
        hotbarMoved = !plain(graphics.pose())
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

    /** With the mod's other HUDs: the block's panels, and everything on them that is not vanilla's. */
    fun draw(graphics: GuiGraphicsExtractor) {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return
        val font = mc.font ?: return
        val place = layout()

        place.panel?.let { glass(graphics, it.x0, it.y0, it.x1, it.y1, 1f, under = true) }
        if (place.divider >= 0) {
            val box = place.panel
            if (box != null) graphics.fill(box.x0 + ClusterLayout.INSET, place.divider, box.x1 - ClusterLayout.INSET, place.divider + 1, DIVIDER)
        }
        if (stylesHotbar()) drawSelection(graphics, place, player)
        if (place.gridY >= 0) InventoryHudRenderer.drawGrid(graphics, place.itemsX, place.gridY, ClusterLayout.PITCH)

        place.side?.let { box ->
            glass(graphics, box.x0, box.y0, box.x1, box.y1, 1f, under = true)
            if (AlpakaConfig.instance.rpgHudShowArmor) {
                for (i in 0 until ClusterLayout.ARMOR_SLOTS) {
                    val x = place.armorX[i]
                    val y = place.armorY[i]
                    val stack = player.getItemBySlot(ARMOR[i])
                    if (stack.isEmpty) {
                        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, EMPTY_ARMOR[i], x, y, 16, 16, EMPTY_TINT)
                    } else {
                        graphics.item(stack, x, y)
                        graphics.itemDecorations(font, stack, x, y)
                    }
                }
            }
            if (place.petX >= 0) {
                val stack = petHead(if (RpgHud.demo) CurrentPet.sampleHead() else CurrentPet.slotHead())
                if (!stack.isEmpty) graphics.item(stack, place.petX, place.petY)
            }
        }

        drawCard(graphics, font, place, player)
    }

    /** The selected slot: an edge in the accent around it, sliding over when the slot changes. */
    private fun drawSelection(graphics: GuiGraphicsExtractor, place: ClusterLayout.Result, player: Player) {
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
        val k = Minecraft.getInstance().window.guiScale.toFloat()
        val pose = graphics.pose()
        pose.pushMatrix()
        // On whole screen pixels, so the mark's one-pixel edge stays one pixel wide on its way.
        pose.translate((place.itemsX - 2 + selectionAt * ClusterLayout.PITCH).let { (it * k).roundToInt() / k }, (place.hotbarY - 2).toFloat())
        val sink = graphics as? AlpakaGuiElementSink
        if (sink != null) rect(sink, graphics, 0, 0, 20, 20, 3, 1, AlpakaStyle.accent(), AlpakaStyle.accent(), false, 1f)
        pose.popMatrix()
    }

    /**
     * The held item's card: its picture at twice an item's size, its name beside it, and under the
     * name whatever else the action bar says. Lines come and go with the action bar, but they do so
     * below the name, in one place, and move nothing else.
     */
    private fun drawCard(graphics: GuiGraphicsExtractor, font: Font, place: ClusterLayout.Result, player: Player) {
        val cfg = AlpakaConfig.instance
        val smooth = cfg.smoothOn(cfg.rpgHudSmoothFont)
        val held = if (cfg.rpgHudShowHeldItem) player.mainHandItem else ItemStack.EMPTY
        val name = if (held.isEmpty) emptyList() else nameOf(held, font, smooth)
        val lines = RpgHud.lines(font)
        val rows = name.size + lines.size
        if (held.isEmpty && rows == 0) {
            cardAbove = 0
            return
        }
        val text = rows * LINE + TEXT_TOP + ClusterLayout.INSET - 1
        val content = if (held.isEmpty) text else maxOf(ClusterLayout.INFO_MIN_HEIGHT, text)
        val box = place.info(content)
        cardAbove = if (place.infoAbove) box.height else 0
        glass(graphics, box.x0, box.y0, box.x1, box.y1, 1f, under = true)

        var textX = box.x0 + ClusterLayout.INSET + 2
        if (!held.isEmpty) {
            val pose = graphics.pose()
            pose.pushMatrix()
            pose.translate((box.x0 + ClusterLayout.INSET).toFloat(), (box.y0 + ClusterLayout.INSET).toFloat())
            // Twice an item's size: a whole multiple, so every texel is two pixels wide.
            pose.scale(2f, 2f)
            graphics.item(held, 0, 0)
            pose.popMatrix()
            textX = box.x0 + ClusterLayout.INSET + ClusterLayout.INFO_PICTURE + ClusterLayout.INFO_TEXT_GAP
        }
        var y = box.y0 + TEXT_TOP
        for (line in name) {
            graphics.text(font, line, textX, y, AlpakaStyle.HUD_TEXT, HudPanel.TEXT_SHADOW)
            y += LINE
        }
        for (line in lines) {
            graphics.text(font, line.text, textX, y, line.color, HudPanel.TEXT_SHADOW)
            y += LINE
        }
    }

    /**
     * The held item's name as vanilla writes it over the hotbar - in its rarity's color, slanted
     * when it was renamed - on two lines at most. Built again only for another stack with another name.
     */
    private fun nameOf(stack: ItemStack, font: Font, smooth: Boolean): List<FormattedCharSequence> {
        val generation = AlpakaStyle.fontGeneration
        if (stack === nameStack && generation == nameFont && smooth == nameSmooth) return nameLines
        val source = stack.hoverName
        val same = source == nameSource && generation == nameFont && smooth == nameSmooth
        nameStack = stack
        if (same) return nameLines
        nameSource = source
        nameFont = generation
        nameSmooth = smooth
        val name = Component.empty().append(source).withStyle(stack.rarity.color())
        if (stack.has(DataComponents.CUSTOM_NAME)) name.withStyle(ChatFormatting.ITALIC)
        nameLines = font.split(HudPanel.text(name, smooth), ClusterLayout.INFO_TEXT_WIDTH).take(2)
        return nameLines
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

    /**
     * A panel in the block's look under the current pose: the HUD glass in the Inventory HUD's
     * tint, or a plain fill with the same shadow when the blur is off, and that HUD's frame.
     *
     * @param alpha fades the panel as a whole
     * @param under into the layer under the whole HUD, for a panel vanilla's own items stand on
     * @param scale the HUD's own scale, which the pose already applies
     */
    @JvmStatic
    @JvmOverloads
    fun glass(graphics: GuiGraphicsExtractor, x0: Int, y0: Int, x1: Int, y1: Int, alpha: Float, under: Boolean, scale: Float = 1f) {
        val cfg = AlpakaConfig.instance
        val strength = (cfg.inventoryHudBackgroundOpacity / 100f * 255f).roundToInt().coerceIn(0, 255)
        val tint = (strength shl 24) or (AlpakaStyle.HUD_PANEL and 0xFFFFFF)
        val sink = graphics as? AlpakaGuiElementSink
        if (sink == null) {
            // Without the extractor mixin nothing rounded can be submitted; square is better than nothing.
            ModernGuiUtils.drawRect(graphics, x0, y0, x1 - x0, y1 - y0, fade(tint, alpha))
            return
        }
        if (cfg.blurOn(cfg.rpgHudBlur)) {
            if (under) HudPanel.submitUnderHud(graphics, x0, y0, x1, y1, scale, tint, alpha)
            else HudPanel.submit(graphics, x0, y0, x1, y1, scale, tint, alpha)
        } else if (strength > 0) {
            // A HUD cache (Gnetum) draws what it caches into a buffer of its own, where "under the
            // HUD" would mean over what that buffer already holds; the blurred panel asks the same.
            if (under) GnetumCompat.keepOutOfCache()
            // The soft shadow the blurred panel has: a few larger, fainter copies of its shape.
            for (i in 1..6) {
                val shade = (0x22 * alpha * (1f - i / 6f)).toInt()
                if (shade > 0) rect(sink, graphics, x0 - i, y0 - i, x1 + i, y1 + i, RADIUS + i, 0, shade shl 24, shade shl 24, under, scale)
            }
            rect(sink, graphics, x0, y0, x1, y1, RADIUS, 0, fade(tint, alpha), fade(tint, alpha), under, scale)
        }
        if (cfg.inventoryHudFrame) {
            // With everything else, not under the HUD: a line along the panel's edge crosses nothing.
            rect(sink, graphics, x0, y0, x1, y1, RADIUS, 1, fade(cfg.inventoryHudFrameStart, alpha), fade(cfg.inventoryHudFrameEnd, alpha), false, scale)
        }
    }

    private fun fade(argb: Int, alpha: Float): Int {
        if (alpha >= 1f) return argb
        return (((argb ushr 24) * alpha.coerceIn(0f, 1f)).roundToInt() shl 24) or (argb and 0xFFFFFF)
    }

    /**
     * A rounded rectangle in the HUD's pixels under the current pose, its color running along the
     * diagonal from [start] at the top left to [end] at the bottom right; [thickness] 0 fills it.
     */
    private fun rect(
        sink: AlpakaGuiElementSink, graphics: GuiGraphicsExtractor, x0: Int, y0: Int, x1: Int, y1: Int,
        radius: Int, thickness: Int, start: Int, end: Int, under: Boolean, scale: Float,
    ) {
        val toScreen = Minecraft.getInstance().window.guiScale.toFloat() * scale
        // The two other corners hold the midpoint, so the ramp runs straight along the diagonal.
        val mid = if (start == end) start else ModernGuiUtils.lerpColor(start, end, 0.5f)
        val state = GradientRoundedRectRenderState(
            Matrix3x2f(graphics.pose()), x0, y0, x1, y1, (radius * toScreen).roundToInt(),
            if (thickness == 0) 0 else maxOf(1, (thickness * toScreen).roundToInt()),
            start, mid, end, mid, toScreen, sink.`alpaka$currentScissor`(),
        )
        if (under) sink.`alpaka$submitUnderlay`(state) else sink.`alpaka$submitElement`(state)
    }
}
