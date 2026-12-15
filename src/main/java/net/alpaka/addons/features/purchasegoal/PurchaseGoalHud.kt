package net.alpaka.addons.features.purchasegoal

import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.client.gui.HudPanel
import net.alpaka.addons.client.hud.HudBounds
import net.alpaka.addons.client.hud.HudDefaults
import net.alpaka.addons.client.hud.HudElement
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.market.Coins
import net.alpaka.addons.features.market.ItemIcons
import net.alpaka.addons.utils.SkyblockUtils
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.Style
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The goal on the HUD: its item, how far the coins are, what is left and the ETA, on the mod's
 * glass panel.
 *
 * The text is built at most twice a second (the coins change with the sidebar, once a tick at most),
 * so a frame only draws what is there. The item is drawn outside the HUD's scale, at 16 pixels or a
 * whole multiple of it on whole pixels, and the text moves over to make room for it.
 */
object PurchaseGoalHud {
    private const val REBUILD_MS = 500L

    private const val NAME_H = 9
    private const val BAR_Y = 11
    private const val BAR_H = 3
    private const val FIRST_LINE_Y = 18
    private const val LINE_H = 11
    private const val ICON_GAP = 5
    private const val MIN_TEXT_W = 120

    private const val WHITE = 0xFFFFFF
    private const val GRAY = 0xAAAAAA
    private const val DIM = 0x8A8A8A
    private const val GREEN = 0x55FF55
    private const val RED = 0xFF5555
    private const val TRACK = 0x40FFFFFF

    private class Layout(
        val builtAt: Long,
        val key: String,
        val style: Style,
        val generation: Int,
        val icon: ItemStack,
        val name: Component,
        val percent: Component,
        val percentW: Int,
        val progress: Float,
        val lines: List<Component>,
        val textW: Int,
    ) {
        val textH: Int get() = FIRST_LINE_Y + LINE_H * (lines.size - 1) + NAME_H
    }

    private var layout: Layout? = null
    private var nugget: ItemStack? = null

    /** Called every frame from the HUD hook. */
    @JvmStatic
    fun render(graphics: GuiGraphicsExtractor) {
        val cfg = AlpakaConfig.instance
        if (!cfg.purchaseGoalEnabled || PurchaseGoalStore.active == null) return
        val mc = Minecraft.getInstance()
        if (mc.gui.hud.isHidden() || mc.level == null || mc.player == null) return
        if (mc.gui.screen() != null && mc.gui.screen() !is ChatScreen) return
        if (!SkyblockUtils.isOnSkyblock()) return
        val placement = PurchaseGoalHudElement.visiblePlacement(mc.window.guiScaledWidth, mc.window.guiScaledHeight)
        renderHud(graphics, placement.anchorX, placement.anchorY, cfg.purchaseGoalHudScale)
    }

    /** The item's size on screen: 16 pixels times the HUD's scale, rounded to a whole multiple. */
    private fun iconScale(scale: Float): Int = max(1, scale.roundToInt())

    /** How much room the item takes in the HUD's own pixels. */
    private fun iconUnits(scale: Float): Int = ceil(16f * iconScale(scale) / scale - 0.001f).toInt()

    /** Draws the HUD with its top-left corner at [x], [y]; the editor shows a sample without a goal. */
    fun renderHud(graphics: GuiGraphicsExtractor, x: Int, y: Int, scale: Float) {
        val l = layout() ?: return
        val font = Minecraft.getInstance().font
        val cfg = AlpakaConfig.instance
        val textX = iconUnits(scale) + ICON_GAP
        val width = textX + l.textW
        val height = max(l.textH, iconUnits(scale))

        graphics.pose().pushMatrix()
        graphics.pose().translate(x.toFloat(), y.toFloat())
        graphics.pose().scale(scale, scale)
        if (cfg.blurOn(cfg.purchaseGoalHudBlur)) HudPanel.aroundText(graphics, width, height, scale)
        val shadow = HudPanel.TEXT_SHADOW
        graphics.text(font, l.name, textX, 0, 0xFFFFFFFF.toInt(), shadow)
        graphics.text(font, l.percent, textX + l.textW - l.percentW, 0, 0xFFFFFFFF.toInt(), shadow)
        graphics.fill(textX, BAR_Y, textX + l.textW, BAR_Y + BAR_H, TRACK)
        val filled = (l.textW * l.progress).roundToInt()
        if (filled > 0) graphics.fill(textX, BAR_Y, textX + filled, BAR_Y + BAR_H, cfg.purchaseGoalBarColor or 0xFF000000.toInt())
        l.lines.forEachIndexed { i, line ->
            graphics.text(font, line, textX, FIRST_LINE_Y + i * LINE_H, 0xFFFFFFFF.toInt(), shadow)
        }
        graphics.pose().popMatrix()

        // Outside the HUD's scale, at a whole multiple of 16 on whole pixels; see AGENTS.md.
        if (!l.icon.isEmpty) {
            val k = iconScale(scale)
            graphics.pose().pushMatrix()
            graphics.pose().translate(x.toFloat(), y.toFloat())
            if (k > 1) graphics.pose().scale(k.toFloat(), k.toFloat())
            graphics.item(l.icon, 0, 0)
            graphics.pose().popMatrix()
        }
    }

    /** The HUD's size in GUI pixels at [scale], panel padding left out. */
    internal fun size(scale: Float): IntArray {
        val l = layout() ?: return intArrayOf(0, 0)
        val iconUnits = iconUnits(scale)
        val width = iconUnits + ICON_GAP + l.textW
        val height = max(l.textH, iconUnits)
        return intArrayOf(ceil(width * scale).toInt(), ceil(height * scale).toInt())
    }

    // ---- Text -------------------------------------------------------------------------------------

    private fun layout(): Layout? {
        val now = System.currentTimeMillis()
        val cfg = AlpakaConfig.instance
        val goal = PurchaseGoalStore.active
        val smooth = cfg.smoothOn(cfg.purchaseGoalHudSmoothFont)
        val style = if (smooth) GuiFont.style() else Style.EMPTY
        val key = (goal?.id ?: "preview") + "/" + cfg.purchaseGoalCountBank
        val old = layout
        if (old != null && old.key == key && old.style == style && old.generation == AlpakaStyle.fontGeneration &&
            now - old.builtAt < REBUILD_MS) return old
        val built = build(goal, now, smooth, style, key)
        layout = built
        return built
    }

    private fun build(goal: Goal?, now: Long, smooth: Boolean, style: Style, key: String): Layout? {
        val font = Minecraft.getInstance().font ?: return null
        val shown = goal ?: sampleGoal()
        val status = if (goal != null) PurchaseGoalFeature.status(goal, now) else sampleStatus(shown)
        val cfg = AlpakaConfig.instance

        val name = HudPanel.text(Component.literal(shown.name).withColor(WHITE), smooth)
        val percentText = if (status.target > 0.0 && status.coins != null)
            String.format(Locale.ROOT, "%d%%", (status.progress * 100f).toInt()) else ""
        val percent = HudPanel.text(Component.literal(percentText).withColor(cfg.purchaseGoalBarColor and 0xFFFFFF), smooth)

        val lines = ArrayList<Component>()
        lines.add(amountLine(status))
        lines.add(etaLine(status, now))
        detailLine(status, now)?.let { lines.add(it) }
        val styled = lines.map { HudPanel.text(it, smooth) }

        val nameW = font.width(name)
        val percentW = font.width(percent)
        var textW = max(MIN_TEXT_W, nameW + 8 + percentW)
        for (line in styled) textW = max(textW, font.width(line))
        return Layout(now, key, style, AlpakaStyle.fontGeneration, icon(shown, goal == null), name, percent, percentW,
            status.progress, styled, textW)
    }

    private fun amountLine(status: PurchaseGoalFeature.Status): Component {
        if (status.target <= 0.0) {
            val why = if (!AlpakaConfig.instance.allowApiCalls) "No price: Network Features are off" else "Waiting for a price"
            return Component.literal(why).withColor(GRAY)
        }
        val coins = status.coins ?: return Component.literal("Waiting for your purse")
            .withColor(GRAY).append(Component.literal(" · ${Coins.compact(status.target)}").withColor(DIM))
        val line: MutableComponent = Component.literal(Coins.compact(coins)).withColor(WHITE)
            .append(Component.literal(" / ").withColor(GRAY))
            .append(Component.literal(Coins.compact(status.target)).withColor(WHITE))
        if (!status.inReach) line.append(Component.literal(" · ${Coins.compact(status.remaining)} to go").withColor(GRAY))
        return line
    }

    private fun etaLine(status: PurchaseGoalFeature.Status, now: Long): Component {
        if (status.inReach) return Component.literal("You can afford it").withColor(GREEN)
        if (status.target <= 0.0 || status.coins == null) return Component.literal("ETA: collecting data").withColor(GRAY)
        return when (val e = status.estimate) {
            null, is Earnings.Estimate.Collecting -> Component.literal("ETA: collecting data").withColor(GRAY)
            Earnings.Estimate.NoGain -> Component.literal("ETA: no gain over your last play").withColor(GRAY)
            is Earnings.Estimate.Pace -> {
                val eta = Earnings.etaMs(status.remaining, e.coinsPerHour)
                Component.literal("ETA ").withColor(GRAY)
                    .append(Component.literal(GoalText.duration(eta)).withColor(WHITE))
                    .append(Component.literal(" of play · ${Coins.compact(e.coinsPerHour)}/h").withColor(GRAY))
            }
        }
    }

    /** The price's change and the bank's age, where there is something to say. */
    private fun detailLine(status: PurchaseGoalFeature.Status, now: Long): Component? {
        val line = Component.empty()
        var any = false
        status.goal.priceChange()?.let { change ->
            if (kotlin.math.abs(change) < GoalText.STEADY) return@let
            val up = change > 0
            line.append(Component.literal(if (up) "Price up " else "Price down ").withColor(DIM))
            line.append(Component.literal(GoalText.percent(change)).withColor(if (up) RED else GREEN))
            any = true
        }
        if (AlpakaConfig.instance.purchaseGoalCountBank && !status.bankLive) {
            if (any) line.append(Component.literal(" · ").withColor(DIM))
            val text = if (status.bankSeenAt <= 0L) "Bank not seen yet" else "Bank seen ${GoalText.ago(now - status.bankSeenAt)}"
            line.append(Component.literal(text).withColor(DIM))
            any = true
        }
        return if (any) line else null
    }

    private fun icon(goal: Goal, preview: Boolean): ItemStack {
        val id = goal.itemId
        if (id != null) {
            val stack = ItemIcons.forItem(id, goal.name)
            if (!stack.isEmpty || !preview) return stack
        }
        if (!Items.STONE.builtInRegistryHolder().areComponentsBound()) return ItemStack.EMPTY
        return nugget ?: ItemStack(Items.GOLD_NUGGET).also { nugget = it }
    }

    // ---- The editor's sample ----------------------------------------------------------------------

    private fun sampleGoal() = Goal(id = "preview", itemId = "HYPERION", name = "Hyperion", startPrice = 1.14e9,
        price = 1.19e9, market = "AUCTION_HOUSE")

    private fun sampleStatus(goal: Goal): PurchaseGoalFeature.Status {
        val now = System.currentTimeMillis()
        return PurchaseGoalFeature.Status(goal, goal.price, 742_000_000.0, 98_400_000.0, 643_600_000.0,
            now - 2 * 3_600_000L, false, Earnings.Estimate.Pace(13_400_000.0, Earnings.WINDOW_MS))
    }
}

/** The Purchase Goal HUD in the HUD editor. */
object PurchaseGoalHudElement : HudElement {
    private const val MIN_SCALE = 0.5f
    private const val MAX_SCALE = 3.0f
    private const val SCALE_PER_NOTCH = 0.1
    private const val TEXT_MARGIN = 2

    override val id: String = "purchase_goal"
    override val name: String = "Purchase Goal"
    override val isFeatureEnabled: Boolean get() = AlpakaConfig.instance.purchaseGoalEnabled
    override val settingsOptionId: String = "purchase_goal"

    override var anchorX: Int
        get() = AlpakaConfig.instance.purchaseGoalHudX
        set(value) { AlpakaConfig.instance.purchaseGoalHudX = value }

    override var anchorY: Int
        get() = AlpakaConfig.instance.purchaseGoalHudY
        set(value) { AlpakaConfig.instance.purchaseGoalHudY = value }

    override fun bounds(): HudBounds {
        val cfg = AlpakaConfig.instance
        val size = PurchaseGoalHud.size(cfg.purchaseGoalHudScale)
        val margin = HudPanel.margin(cfg.blurOn(cfg.purchaseGoalHudBlur), cfg.purchaseGoalHudScale, TEXT_MARGIN)
        val x = cfg.purchaseGoalHudX
        val y = cfg.purchaseGoalHudY
        return HudBounds(x - margin, y - margin, x + size[0] + margin, y + size[1] + margin)
    }

    override fun adjustScale(notches: Double) {
        val cfg = AlpakaConfig.instance
        val raw = (cfg.purchaseGoalHudScale + (notches * SCALE_PER_NOTCH).toFloat()).coerceIn(MIN_SCALE, MAX_SCALE)
        cfg.purchaseGoalHudScale = (raw * 100.0f).roundToInt() / 100.0f
    }

    override fun reset() {
        val cfg = AlpakaConfig.instance
        cfg.purchaseGoalHudX = HudDefaults.PURCHASE_GOAL_X
        cfg.purchaseGoalHudY = HudDefaults.PURCHASE_GOAL_Y
        cfg.purchaseGoalHudScale = 1.0f
    }

    override fun render(graphics: GuiGraphicsExtractor, x: Int, y: Int) {
        PurchaseGoalHud.renderHud(graphics, x, y, AlpakaConfig.instance.purchaseGoalHudScale)
    }

    override fun scaleValue(): Float = AlpakaConfig.instance.purchaseGoalHudScale

    override fun scaleLabel(): String = String.format(Locale.ROOT, "%.2fx", AlpakaConfig.instance.purchaseGoalHudScale)
}
