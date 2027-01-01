package net.alpaka.addons.features.gallery

import com.mojang.blaze3d.Blaze3D
import com.mojang.blaze3d.platform.InputConstants
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.textures.FilterMode
import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.client.AlpakaConfirmScreen
import net.alpaka.addons.client.gui.AlpakaGuiElementSink
import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.AlpakaStyle.ButtonKind
import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.client.gui.ModernGuiUtils
import net.alpaka.addons.client.gui.NoticeHost
import net.alpaka.addons.client.gui.RoundedImageRenderState
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.market.Coins
import net.alpaka.addons.features.market.ItemIcons
import net.alpaka.addons.features.notification.AlpakaNotifications
import net.alpaka.addons.utils.MouseButtons
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.render.TextureSetup
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.locale.Language
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import org.joml.Matrix3x2f
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * The Drop Gallery: every picture as a card in a grid, newest first, to be narrowed down by kind,
 * island and date; a click shows the picture large with everything known about the moment, and
 * steps through the others with the arrows. Drawn with [AlpakaStyle], like every window of the mod.
 *
 * The pictures are read from the folder when the gallery opens and kept on the graphics card only
 * while it is open ([GalleryTextures]).
 */
class GalleryScreen(private val parent: Screen?) : Screen(GuiFont.text("Drop Gallery")), NoticeHost {

    private var filter = GalleryFilter()

    /** Which filter's list is open: 0 kind, 1 island, 2 date; -1 none. */
    private var openFilter = -1
    private var popScroll = 0

    /** The picture shown large, by name, so a picture saved meanwhile does not move it; null for the grid. */
    private var detailBase: String? = null
    private var detailIndex = 0

    private var scrollY = 0.0
    private var targetScrollY = 0.0
    private var maxScrollY = 0.0
    private var lastFrameMs = System.currentTimeMillis()
    private var openTimeMs = 0L

    // The filtered pictures, worked out again only when they or the filter change, or a minute on
    // ("Today" moves at midnight).
    private var shown: List<GalleryEntry> = emptyList()
    private var shownVersion = -1
    private var shownFilter: GalleryFilter? = null
    private var shownMinute = -1L
    private var islands: List<String> = emptyList()

    private val icons = HashMap<String, ItemStack>()

    // ----------------------------------------------------------------- layout

    private class Frame(val winX: Int, val winY: Int, val winW: Int, val winH: Int,
                        val x: Int, val y: Int, val w: Int, val bottom: Int)

    private fun frame(): Frame {
        val winW = (this.width - MARGIN * 2).coerceIn(MIN_W, WIN_W)
        val winH = (this.height - MARGIN * 2).coerceIn(MIN_H, WIN_H)
        val winX = (this.width - winW) / 2
        val winY = maxOf(MARGIN / 2, (this.height - winH) / 2)
        val x = winX + AlpakaStyle.PAD + 4
        return Frame(winX, winY, winW, winH, x, winY + AlpakaStyle.HEADER_H + 6, winW - 2 * (AlpakaStyle.PAD + 4),
            winY + winH - AlpakaStyle.PAD)
    }

    private fun doneW() = HEADER_BTN_W
    private fun folderW() = GuiFont.width(this.font, "Open Folder") + 16
    private fun doneX(f: Frame) = f.winX + f.winW - doneW() - AlpakaStyle.PAD
    private fun folderX(f: Frame) = doneX(f) - folderW() - 4
    private fun headerBtnY(f: Frame) = AlpakaStyle.headerButtonY(f.winY)

    // The grid view: the filters in a row, the cards below.
    private fun filterW(f: Frame) = ((f.w - COUNT_W - 2 * FILTER_GAP) / 3).coerceIn(60, FILTER_MAX_W)
    private fun filterX(f: Frame, i: Int) = f.x + i * (filterW(f) + FILTER_GAP)
    private fun gridY(f: Frame) = f.y + FIELD_H + 8
    private fun gridH(f: Frame) = f.bottom - gridY(f)
    private fun columns(f: Frame) = max(1, (f.w + CARD_GAP) / (CARD_MIN_W + CARD_GAP))
    private fun cardW(f: Frame) = (f.w - (columns(f) - 1) * CARD_GAP) / columns(f)
    private fun thumbW(f: Frame) = cardW(f) - 2 * CARD_PAD
    private fun thumbH(f: Frame) = thumbW(f) * 9 / 16
    private fun cardH(f: Frame) = CARD_PAD + thumbH(f) + CARD_TEXT_H

    /** The card's top left in the grid, for the [index]th picture shown. */
    private fun cardAt(f: Frame, index: Int): IntArray {
        val cols = columns(f)
        val x = f.x + (index % cols) * (cardW(f) + CARD_GAP)
        val y = gridY(f) + 2 + (index / cols) * (cardH(f) + CARD_GAP) - scrollY.toInt()
        return intArrayOf(x, y)
    }

    private fun contentHeight(f: Frame): Int {
        val rows = (shown.size + columns(f) - 1) / columns(f)
        return if (rows == 0) 0 else 2 + rows * cardH(f) + (rows - 1) * CARD_GAP + 4
    }

    // The large view: the picture on the left, what it shows on the right.
    private fun sideW(f: Frame) = SIDE_W.coerceAtMost(f.w / 2)
    private fun sideX(f: Frame) = f.x + f.w - sideW(f)
    private fun boxW(f: Frame) = sideX(f) - 8 - f.x
    private fun boxH(f: Frame) = f.bottom - f.y
    private fun arrowY(f: Frame) = f.y + boxH(f) / 2 - ARROW / 2
    private fun previousX(f: Frame) = f.x + 4
    private fun nextX(f: Frame) = f.x + boxW(f) - 4 - ARROW
    private fun sideButtonY(f: Frame, i: Int) = f.bottom - (2 - i) * AlpakaStyle.BUTTON_H - (1 - i) * 4

    private fun inside(mx: Int, my: Int, x: Int, y: Int, w: Int, h: Int) = AlpakaStyle.inside(mx.toDouble(), my.toDouble(), x, y, w, h)

    // ------------------------------------------------------------------ data

    private fun refreshShown() {
        val entries = GalleryStore.entries().orEmpty()
        val now = System.currentTimeMillis()
        val minute = now / 60_000L
        if (shownVersion == GalleryStore.version && shownFilter == filter && shownMinute == minute) return
        islands = GalleryFilter.islands(entries)
        // An island filter whose last picture was deleted shows everything again.
        if (filter.island != null && filter.island !in islands) filter = filter.copy(island = null)
        shown = filter.apply(entries, now, ZoneId.systemDefault())
        shownVersion = GalleryStore.version
        shownFilter = filter
        shownMinute = minute
    }

    /** The picture shown large, kept on the same one as pictures come and go; null for the grid. */
    private fun detail(): GalleryEntry? {
        val base = detailBase ?: return null
        val at = shown.indexOfFirst { it.base == base }
        if (at >= 0) {
            detailIndex = at
            return shown[at]
        }
        // Deleted: the one that took its place, or the grid when none is left.
        if (shown.isEmpty()) {
            detailBase = null
            return null
        }
        detailIndex = detailIndex.coerceIn(0, shown.size - 1)
        detailBase = shown[detailIndex].base
        return shown[detailIndex]
    }

    private fun showDetail(index: Int) {
        val entry = shown.getOrNull(index) ?: return
        detailIndex = index
        detailBase = entry.base
        openFilter = -1
    }

    private fun step(by: Int) {
        val next = detailIndex + by
        if (next !in shown.indices) return
        AlpakaStyle.click()
        showDetail(next)
    }

    private fun filterLabel(i: Int): String = when (i) {
        0 -> filter.kind?.label ?: "All Moments"
        1 -> filter.island ?: "All Islands"
        else -> filter.period.label
    }

    private fun choices(i: Int): List<String> = when (i) {
        0 -> listOf("All Moments") + MomentKind.entries.map { it.label }
        1 -> listOf("All Islands") + islands
        else -> GalleryFilter.Period.entries.map { it.label }
    }

    private fun chosen(i: Int): Int = when (i) {
        0 -> filter.kind?.let { it.ordinal + 1 } ?: 0
        1 -> filter.island?.let { islands.indexOf(it) + 1 } ?: 0
        else -> filter.period.ordinal
    }

    private fun choose(i: Int, choice: Int) {
        filter = when (i) {
            0 -> filter.copy(kind = if (choice == 0) null else MomentKind.entries.getOrNull(choice - 1))
            1 -> filter.copy(island = if (choice == 0) null else islands.getOrNull(choice - 1))
            else -> filter.copy(period = GalleryFilter.Period.entries.getOrElse(choice) { GalleryFilter.Period.ALL })
        }
        targetScrollY = 0.0
    }

    /** The item that stands for a picture: the drop itself, or the moment's own (a clock for a best). */
    private fun iconFor(entry: GalleryEntry): ItemStack {
        // No item can be made before a world has bound the item components (the title screen).
        if (!Items.STONE.builtInRegistryHolder().areComponentsBound()) return ItemStack.EMPTY
        entry.itemId?.let { id ->
            if (AlpakaConfig.instance.allowApiCalls) {
                val stack = ItemIcons.forItem(id, entry.title.replace(AMOUNT, ""))
                if (!stack.isEmpty) return stack
                // Still on its way: nothing for a moment rather than a stand-in that then flips.
                if (ItemIcons.loading()) return ItemStack.EMPTY
            }
        }
        return vanilla(entry.icon ?: if (entry.kind == MomentKind.DROP) "minecraft:nether_star" else return ItemStack.EMPTY)
    }

    private fun vanilla(id: String): ItemStack = icons.getOrPut(id) {
        val item = Identifier.tryParse(id)?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) }
        if (item == null || item == Items.AIR) ItemStack.EMPTY else ItemStack(item)
    }

    // -------------------------------------------------------------- rendering

    override fun init() {
        if (openTimeMs == 0L) {
            openTimeMs = System.currentTimeMillis()
            // Read again on every opening, for pictures added or deleted outside the game.
            GalleryStore.rescan()
        }
    }

    override fun extractBackground(graphics: GuiGraphicsExtractor) {
        val mouseX = graphics.mouseX()
        val mouseY = graphics.mouseY()
        val now = System.currentTimeMillis()
        val deltaSec = min(0.1f, (now - lastFrameMs) / 1000f)
        lastFrameMs = now
        refreshShown()

        AlpakaStyle.backdrop(graphics, this.width, this.height)
        val pushed = AlpakaStyle.beginOpen(graphics, openTimeMs, this.width, this.height)
        // Items only at their own size: not while the window pops open under a fractional scale.
        val items = !pushed
        val f = frame()
        val entry = detail()
        AlpakaStyle.panel(graphics, f.winX, f.winY, f.winW, f.winH)
        AlpakaStyle.header(graphics, this.font, "Drop Gallery", f.winX, f.winY, f.winW)
        val by = headerBtnY(f)
        AlpakaStyle.button(graphics, this.font, folderX(f), by, folderW(), AlpakaStyle.BUTTON_H, "Open Folder",
            openFilter < 0 && inside(mouseX, mouseY, folderX(f), by, folderW(), AlpakaStyle.BUTTON_H), ButtonKind.PLAIN)
        AlpakaStyle.button(graphics, this.font, doneX(f), by, doneW(), AlpakaStyle.BUTTON_H, if (entry == null) "Done" else "Back",
            openFilter < 0 && inside(mouseX, mouseY, doneX(f), by, doneW(), AlpakaStyle.BUTTON_H), ButtonKind.PRIMARY)

        if (entry == null) {
            drawGrid(graphics, f, mouseX, mouseY, deltaSec, items)
            if (openFilter >= 0) drawPopover(graphics, f, mouseX, mouseY)
        } else {
            val position = "${detailIndex + 1} of ${shown.size}"
            graphics.text(this.font, GuiFont.text(position), folderX(f) - 10 - GuiFont.width(this.font, position),
                by + (AlpakaStyle.BUTTON_H - 8) / 2, AlpakaStyle.TEXT_MUTED, false)
            drawDetail(graphics, f, entry, mouseX, mouseY, items)
        }

        AlpakaStyle.endOpen(graphics, pushed)
        AlpakaNotifications.renderOverScreen(graphics)
    }

    private fun drawGrid(graphics: GuiGraphicsExtractor, f: Frame, mouseX: Int, mouseY: Int, deltaSec: Float, items: Boolean) {
        val all = GalleryStore.entries()
        for (i in 0 until 3) {
            AlpakaStyle.selectField(graphics, this.font, filterX(f, i), f.y, filterW(f), FIELD_H, filterLabel(i), openFilter == i)
        }
        if (all != null) {
            val count = if (shown.size == all.size) "${all.size} ${if (all.size == 1) "Picture" else "Pictures"}"
            else "${shown.size} of ${all.size}"
            graphics.text(this.font, GuiFont.text(count), f.x + f.w - GuiFont.width(this.font, count), f.y + (FIELD_H - 8) / 2,
                AlpakaStyle.TEXT_MUTED, false)
        }

        val gridY = gridY(f)
        val gridH = gridH(f)
        maxScrollY = max(0.0, (contentHeight(f) - gridH).toDouble())
        targetScrollY = targetScrollY.coerceIn(0.0, maxScrollY)
        scrollY += (targetScrollY - scrollY) * min(1.0, deltaSec * 14.0)

        when {
            all == null -> centeredNote(graphics, f, gridY, gridH, "Loading pictures…")
            all.isEmpty() -> centeredNote(graphics, f, gridY, gridH,
                if (AlpakaConfig.instance.dropGalleryEnabled) "No pictures yet. Your next rare drop, personal best or level up lands here."
                else "No pictures yet. Switch on the Drop Gallery in the settings, and it keeps your rare drops, personal bests and level ups here.")
            shown.isEmpty() -> {
                centeredNote(graphics, f, gridY, gridH - 30, "No pictures match these filters.")
                val bx = f.x + (f.w - SHOW_ALL_W) / 2
                val bY = gridY + (gridH - 30) / 2 + 14
                AlpakaStyle.button(graphics, this.font, bx, bY, SHOW_ALL_W, AlpakaStyle.BUTTON_H, "Show All",
                    openFilter < 0 && inside(mouseX, mouseY, bx, bY, SHOW_ALL_W, AlpakaStyle.BUTTON_H), ButtonKind.PLAIN)
            }
        }

        val inGrid = openFilter < 0 && inside(mouseX, mouseY, f.x, gridY, f.w, gridH)
        graphics.enableScissor(f.x, gridY, f.x + f.w, gridY + gridH)
        val cw = cardW(f)
        val ch = cardH(f)
        for ((i, entry) in shown.withIndex()) {
            val at = cardAt(f, i)
            if (at[1] + ch < gridY) continue
            if (at[1] > gridY + gridH) break
            drawCard(graphics, f, entry, at[0], at[1], cw, ch, inGrid && inside(mouseX, mouseY, at[0], at[1], cw, ch), items)
        }
        AlpakaStyle.scrollFades(graphics, f.x, gridY, f.w, gridH, scrollY > 0.5, scrollY < maxScrollY - 0.5)
        graphics.disableScissor()
    }

    private fun centeredNote(graphics: GuiGraphicsExtractor, f: Frame, y: Int, h: Int, text: String) {
        val lines = GuiFont.splitLines(this.font, text, min(f.w - 20, 260))
        var ly = y + (h - lines.size * LINE_H) / 2
        for (line in lines) {
            val w = this.font.width(line)
            graphics.text(this.font, Language.getInstance().getVisualOrder(line), f.x + (f.w - w) / 2, ly, AlpakaStyle.TEXT_SOFT, false)
            ly += LINE_H
        }
    }

    private fun drawCard(graphics: GuiGraphicsExtractor, f: Frame, entry: GalleryEntry, x: Int, y: Int, w: Int, h: Int,
                         hovered: Boolean, items: Boolean) {
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, AlpakaStyle.CARD_RADIUS, if (hovered) AlpakaStyle.ROW_HOVER else AlpakaStyle.ROW)
        val tx = x + CARD_PAD
        val ty = y + CARD_PAD
        val tw = thumbW(f)
        val th = thumbH(f)
        val picture = GalleryTextures.thumb(entry)
        if (picture != null) {
            drawPicture(graphics, picture, tx, ty, tw, th, AlpakaStyle.FIELD_RADIUS, 0)
        } else {
            ModernGuiUtils.drawRoundedRect(graphics, tx, ty, tw, th, AlpakaStyle.FIELD_RADIUS, AlpakaStyle.PREVIEW)
            if (GalleryTextures.failed(entry, false)) {
                ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text("Unreadable"), tx + tw / 2, ty + (th - 8) / 2, AlpakaStyle.TEXT_MUTED)
            }
        }
        if (items) {
            val icon = iconFor(entry)
            if (!icon.isEmpty) {
                val ix = tx + 4
                val iy = ty + th - 4 - ICON_BACK
                ModernGuiUtils.drawRoundedRect(graphics, ix, iy, ICON_BACK, ICON_BACK, AlpakaStyle.FIELD_RADIUS, ICON_SHADE)
                graphics.item(icon, ix + (ICON_BACK - 16) / 2, iy + (ICON_BACK - 16) / 2)
            }
        }

        val textX = x + CARD_PAD + 2
        val textW = w - 2 * CARD_PAD - 4
        val titleY = ty + th + 5
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, entry.title, textW)), textX, titleY,
            if (hovered) ModernGuiUtils.getAccentColor() else AlpakaStyle.TEXT, false)
        val value = entry.value?.let { Coins.compact(it) }
        val valueW = value?.let { GuiFont.width(this.font, it) + 6 } ?: 0
        val island = entry.island
        val meta = if (island.isEmpty()) dayLabel(entry.timeMs) else "${dayLabel(entry.timeMs)} · $island"
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, meta, textW - valueW)), textX, titleY + 11,
            AlpakaStyle.TEXT_MUTED, false)
        if (value != null) {
            graphics.text(this.font, GuiFont.text(value), textX + textW - GuiFont.width(this.font, value), titleY + 11,
                AlpakaStyle.TEXT_SOFT, false)
        }
        if (hovered) ModernGuiUtils.drawRoundedOutline(graphics, x, y, w, h, AlpakaStyle.CARD_RADIUS, ModernGuiUtils.getAccentColor())
    }

    /**
     * A picture over the box, with rounded corners through the mod's rounded-image shader; drawn
     * square-cornered where that is not at hand.
     */
    private fun drawPicture(graphics: GuiGraphicsExtractor, picture: GalleryTextures.Picture, x: Int, y: Int, w: Int, h: Int,
                            radius: Int, shadow: Int) {
        val sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)
        val sink = graphics as? AlpakaGuiElementSink
        if (sink == null) {
            graphics.blit(picture.view, sampler, x, y, x + w, y + h, 0f, 1f, 0f, 1f)
            return
        }
        val scale = max(1, this.minecraft?.window?.guiScale ?: 1)
        sink.`alpaka$submitElement`(RoundedImageRenderState(Matrix3x2f(graphics.pose()), x, y, x + w, y + h,
            radius * scale, scale.toFloat(), shadow * scale, TextureSetup.singleTexture(picture.view, sampler),
            sink.`alpaka$currentScissor`()))
    }

    private fun popBox(f: Frame, i: Int): IntArray {
        val top = f.y + FIELD_H + 2
        val room = f.bottom - top - 2 * POP_PAD
        val visible = choices(i).size.coerceAtMost(max(3, room / AlpakaStyle.ROW_H))
        val w = max(filterW(f), POP_MIN_W)
        val x = filterX(f, i).coerceAtMost(f.x + f.w - w)
        return intArrayOf(x, top, w, visible * AlpakaStyle.ROW_H + 2 * POP_PAD)
    }

    private fun drawPopover(graphics: GuiGraphicsExtractor, f: Frame, mouseX: Int, mouseY: Int) {
        graphics.nextStratum()
        val i = openFilter
        val box = popBox(f, i)
        val list = choices(i)
        val visible = (box[3] - 2 * POP_PAD) / AlpakaStyle.ROW_H
        popScroll = popScroll.coerceIn(0, max(0, list.size - visible))
        AlpakaStyle.popover(graphics, box[0], box[1], box[2], box[3])
        graphics.enableScissor(box[0], box[1] + POP_PAD, box[0] + box[2], box[1] + box[3] - POP_PAD)
        val current = chosen(i)
        for (row in 0 until visible) {
            val index = popScroll + row
            val name = list.getOrNull(index) ?: break
            val y = box[1] + POP_PAD + row * AlpakaStyle.ROW_H
            AlpakaStyle.choiceEntry(graphics, this.font, box[0] + POP_PAD, y, box[2] - 2 * POP_PAD, AlpakaStyle.ROW_H, name,
                index == current, inside(mouseX, mouseY, box[0] + POP_PAD, y, box[2] - 2 * POP_PAD, AlpakaStyle.ROW_H))
        }
        AlpakaStyle.scrollFades(graphics, box[0] + 1, box[1] + POP_PAD, box[2] - 2, visible * AlpakaStyle.ROW_H,
            popScroll > 0, popScroll + visible < list.size)
        graphics.disableScissor()
    }

    private fun drawDetail(graphics: GuiGraphicsExtractor, f: Frame, entry: GalleryEntry, mouseX: Int, mouseY: Int, items: Boolean) {
        // The picture, as large as the box allows.
        val boxW = boxW(f)
        val boxH = boxH(f)
        ModernGuiUtils.drawRoundedRect(graphics, f.x, f.y, boxW, boxH, AlpakaStyle.CARD_RADIUS, AlpakaStyle.PREVIEW)
        val window = this.minecraft?.window
        val maxW = window?.width ?: 1920
        val maxH = window?.height ?: 1080
        val picture = GalleryTextures.full(entry, maxW, maxH)
        // The pictures beside it, so stepping shows them at once.
        shown.getOrNull(detailIndex + 1)?.let { GalleryTextures.prefetch(it, maxW, maxH) }
        shown.getOrNull(detailIndex - 1)?.let { GalleryTextures.prefetch(it, maxW, maxH) }
        val picW = picture?.width ?: entry.width
        val picH = picture?.height ?: entry.height
        val fit = GalleryFiles.fitInside(if (picW > 0) picW else 16, if (picH > 0) picH else 9, boxW, boxH)
        when {
            picture != null -> drawPicture(graphics, picture, f.x + fit[0], f.y + fit[1], fit[2], fit[3], AlpakaStyle.CARD_RADIUS, 0)
            GalleryTextures.failed(entry, true) -> ModernGuiUtils.centeredText(graphics, this.font,
                GuiFont.text("This picture could not be read."), f.x + boxW / 2, f.y + (boxH - 8) / 2, AlpakaStyle.TEXT_MUTED)
            else -> GalleryTextures.thumb(entry)?.let {
                // The grid's copy until the whole picture is in: blurry for a moment, never empty.
                drawPicture(graphics, it, f.x + fit[0], f.y + fit[1], fit[2], fit[3], AlpakaStyle.CARD_RADIUS, 0)
            }
        }
        if (detailIndex > 0) arrow(graphics, previousX(f), arrowY(f), true, inside(mouseX, mouseY, previousX(f), arrowY(f), ARROW, ARROW))
        if (detailIndex < shown.size - 1) arrow(graphics, nextX(f), arrowY(f), false, inside(mouseX, mouseY, nextX(f), arrowY(f), ARROW, ARROW))

        drawFacts(graphics, f, entry, mouseX, mouseY, items)
    }

    /** A step to the picture beside, on a dark disc so it shows on a bright picture too. */
    private fun arrow(graphics: GuiGraphicsExtractor, x: Int, y: Int, left: Boolean, hover: Boolean) {
        ModernGuiUtils.drawRoundedRect(graphics, x, y, ARROW, ARROW, ARROW / 2, ICON_SHADE)
        AlpakaStyle.chevronButton(graphics, x, y, ARROW, left, hover, true)
    }

    /** Beside the picture: what it shows, when and where, and what can be done with it. */
    private fun drawFacts(graphics: GuiGraphicsExtractor, f: Frame, entry: GalleryEntry, mouseX: Int, mouseY: Int, items: Boolean) {
        val x = sideX(f)
        val w = sideW(f)
        val buttonsTop = sideButtonY(f, 0)
        graphics.enableScissor(x, f.y, x + w, buttonsTop - 4)
        var y = f.y + 2

        // The item at twice its size, on whole pixels, beside the title.
        val icon = if (items) iconFor(entry) else ItemStack.EMPTY
        val textX = if (icon.isEmpty) x else x + 32 + 8
        if (!icon.isEmpty) {
            graphics.pose().pushMatrix()
            graphics.pose().translate(x.toFloat(), y.toFloat())
            graphics.pose().scale(2f, 2f)
            graphics.item(icon, 0, 0)
            graphics.pose().popMatrix()
        }
        val titleLines = wrapped(entry.title, x + w - textX, 2)
        var ty = y + if (titleLines.size == 1) 12 else 6
        for (line in titleLines) {
            graphics.text(this.font, GuiFont.text(line), textX, ty, AlpakaStyle.TEXT, false)
            ty += LINE_H
        }
        y += 32 + 8

        if (entry.detail.isNotEmpty()) {
            for (line in wrapped(entry.detail, w, 3)) {
                graphics.text(this.font, GuiFont.text(line), x, y, AlpakaStyle.TEXT_SOFT, false)
                y += LINE_H
            }
            y += 4
        }
        ModernGuiUtils.drawRect(graphics, x, y, w, 1, AlpakaStyle.LINE)
        y += 7

        val zone = ZoneId.systemDefault()
        val time = Instant.ofEpochMilli(entry.timeMs).atZone(zone)
        val facts = buildList {
            entry.value?.let { add("Value" to "${Coins.compact(it)} Coins") }
            add("Date" to time.format(DATE))
            add("Time" to time.format(TIME))
            add("Island" to GalleryFilter.islandOf(entry))
            if (!entry.hud) add("HUD" to "Hidden")
        }
        for ((label, value) in facts) {
            graphics.text(this.font, GuiFont.text(label), x, y, AlpakaStyle.TEXT_MUTED, false)
            val shownValue = AlpakaStyle.ellipsize(this.font, value, w - 50)
            graphics.text(this.font, GuiFont.text(shownValue), x + w - GuiFont.width(this.font, shownValue), y, AlpakaStyle.TEXT, false)
            y += FACT_H
        }

        // The chat line in what room is left above the buttons, cut with an ellipsis rather than
        // by the edge.
        val room = (buttonsTop - 6 - (y + 4 + LINE_H + 1)) / LINE_H
        if (entry.line.isNotEmpty() && room >= 1) {
            y += 4
            AlpakaStyle.groupLabel(graphics, this.font, "Chat", x, y)
            y += LINE_H + 1
            for (line in wrapped(entry.line, w, min(room, 4))) {
                graphics.text(this.font, GuiFont.text(line), x, y, AlpakaStyle.TEXT_SOFT, false)
                y += LINE_H
            }
        }
        graphics.disableScissor()

        val openY = sideButtonY(f, 0)
        val deleteY = sideButtonY(f, 1)
        AlpakaStyle.button(graphics, this.font, x, openY, w, AlpakaStyle.BUTTON_H, "Open Image",
            inside(mouseX, mouseY, x, openY, w, AlpakaStyle.BUTTON_H), ButtonKind.PLAIN)
        AlpakaStyle.button(graphics, this.font, x, deleteY, w, AlpakaStyle.BUTTON_H, "Delete",
            inside(mouseX, mouseY, x, deleteY, w, AlpakaStyle.BUTTON_H), ButtonKind.DANGER)
    }

    /** [text] wrapped to [width], at most [maxLines] lines, the last cut with an ellipsis if more would follow. */
    private fun wrapped(text: String, width: Int, maxLines: Int): List<String> {
        val lines = GuiFont.splitLines(this.font, text, width).map { it.getString(Int.MAX_VALUE) }
        if (lines.size <= maxLines) return lines
        val kept = lines.take(maxLines).toMutableList()
        kept[maxLines - 1] = AlpakaStyle.ellipsize(this.font, kept[maxLines - 1] + " " + lines[maxLines], width)
        return kept
    }

    private fun dayLabel(timeMs: Long): String {
        val zone = ZoneId.systemDefault()
        val day = LocalDate.ofInstant(Instant.ofEpochMilli(timeMs), zone)
        val today = LocalDate.now(zone)
        return when {
            day == today -> "Today"
            day == today.minusDays(1) -> "Yesterday"
            day.year == today.year -> day.format(MONTH_DAY)
            else -> day.format(DATE)
        }
    }

    // ------------------------------------------------------------------ input

    override fun mouseClicked(event: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (event.button() != MouseButtons.LEFT) return super.mouseClicked(event, isDoubleClick)
        val mouseX = event.x().toInt()
        val mouseY = event.y().toInt()
        val f = frame()

        if (openFilter >= 0) {
            val i = openFilter
            val box = popBox(f, i)
            openFilter = -1
            if (inside(mouseX, mouseY, box[0], box[1] + POP_PAD, box[2], box[3] - 2 * POP_PAD)) {
                val index = popScroll + (mouseY - box[1] - POP_PAD) / AlpakaStyle.ROW_H
                if (index in choices(i).indices) {
                    AlpakaStyle.click()
                    choose(i, index)
                }
            }
            // A click beside the list only closes it.
            return true
        }

        val by = headerBtnY(f)
        val entry = detail()
        if (inside(mouseX, mouseY, doneX(f), by, doneW(), AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click()
            if (entry == null) onClose() else detailBase = null
            return true
        }
        if (inside(mouseX, mouseY, folderX(f), by, folderW(), AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click()
            open(GalleryStore.ensureFolder())
            return true
        }

        if (entry != null) {
            val x = sideX(f)
            val w = sideW(f)
            when {
                detailIndex > 0 && inside(mouseX, mouseY, previousX(f), arrowY(f), ARROW, ARROW) -> step(-1)
                detailIndex < shown.size - 1 && inside(mouseX, mouseY, nextX(f), arrowY(f), ARROW, ARROW) -> step(1)
                inside(mouseX, mouseY, x, sideButtonY(f, 0), w, AlpakaStyle.BUTTON_H) -> {
                    AlpakaStyle.click()
                    open(GalleryStore.image(entry))
                }
                inside(mouseX, mouseY, x, sideButtonY(f, 1), w, AlpakaStyle.BUTTON_H) -> {
                    AlpakaStyle.click()
                    confirmDelete(entry)
                }
            }
            return true
        }

        for (i in 0 until 3) {
            if (inside(mouseX, mouseY, filterX(f, i), f.y, filterW(f), FIELD_H)) {
                AlpakaStyle.click()
                openFilter = i
                // The list opens on the current choice.
                popScroll = max(0, chosen(i) - 2)
                return true
            }
        }
        val gridY = gridY(f)
        val gridH = gridH(f)
        if (shown.isEmpty() && !GalleryStore.entries().isNullOrEmpty()) {
            val bx = f.x + (f.w - SHOW_ALL_W) / 2
            val bY = gridY + (gridH - 30) / 2 + 14
            if (inside(mouseX, mouseY, bx, bY, SHOW_ALL_W, AlpakaStyle.BUTTON_H)) {
                AlpakaStyle.click()
                filter = GalleryFilter()
                return true
            }
        }
        if (inside(mouseX, mouseY, f.x, gridY, f.w, gridH)) {
            val cw = cardW(f)
            val ch = cardH(f)
            for (i in shown.indices) {
                val at = cardAt(f, i)
                if (at[1] > gridY + gridH) break
                if (inside(mouseX, mouseY, at[0], at[1], cw, ch)) {
                    AlpakaStyle.click()
                    showDetail(i)
                    return true
                }
            }
        }
        return super.mouseClicked(event, isDoubleClick)
    }

    private fun confirmDelete(entry: GalleryEntry) {
        this.minecraft?.gui?.setScreen(AlpakaConfirmScreen(this, "Delete Picture",
            "\"${entry.title}\" is deleted from the gallery folder with its details. This cannot be undone.", "Delete", true) {
            GalleryTextures.forget(entry)
            GalleryStore.delete(entry) { ok ->
                if (!ok) AlpakaNotifications.send("Drop Gallery", "The picture could not be deleted. Is it open in another program?")
            }
        })
    }

    /** Opens a folder or picture with the computer's own program for it. */
    private fun open(path: Path) {
        try {
            Blaze3D.openPath(path)
        } catch (e: RuntimeException) {
            AlpakaAddons.LOGGER.warn("Drop Gallery: could not open {}", path, e)
            AlpakaNotifications.send("Drop Gallery", "Could not open ${path.fileName}.")
        }
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val key = event.key()
        if (openFilter >= 0) {
            if (key == InputConstants.KEY_ESCAPE) openFilter = -1
            return true
        }
        val entry = detail()
        if (entry != null) {
            when (key) {
                InputConstants.KEY_ESCAPE, InputConstants.KEY_BACKSPACE -> detailBase = null
                InputConstants.KEY_LEFT -> step(-1)
                InputConstants.KEY_RIGHT -> step(1)
                InputConstants.KEY_DELETE -> confirmDelete(entry)
                else -> return super.keyPressed(event)
            }
            return true
        }
        return super.keyPressed(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY == 0.0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        if (openFilter >= 0) {
            popScroll -= if (scrollY > 0) 1 else -1
            return true
        }
        if (detailBase != null) return true
        targetScrollY = (targetScrollY - scrollY * 30.0).coerceIn(0.0, maxScrollY)
        return true
    }

    override fun onClose() {
        // The pictures leave the graphics card with the gallery.
        GalleryTextures.releaseAll()
        this.minecraft?.gui?.setScreen(this.parent)
    }

    /** For the screenshot tour: the gallery on its [index]th picture. */
    fun devShowDetail(index: Int): GalleryScreen {
        refreshShown()
        showDetail(index)
        return this
    }

    /** For the screenshot tour: asks whether to delete the picture shown large. */
    fun devAskDelete() {
        detail()?.let { confirmDelete(it) }
    }

    /** For the screenshot tour: the [index]th filter's list, open (0 kind, 1 island, 2 date). */
    fun devOpenFilter(index: Int): GalleryScreen {
        openFilter = index
        popScroll = 0
        return this
    }

    companion object {
        private const val WIN_W = 600
        private const val WIN_H = 372
        private const val MIN_W = 320
        private const val MIN_H = 210
        /** Space kept free around the window, as the config screen keeps. */
        private const val MARGIN = 8
        private const val HEADER_BTN_W = 44

        private const val FIELD_H = 16
        private const val FILTER_MAX_W = 118
        private const val FILTER_GAP = 6
        /** Room for "128 of 1,024" beside the filters. */
        private const val COUNT_W = 70
        private const val POP_MIN_W = 120
        private const val POP_PAD = 4

        private const val CARD_MIN_W = 116
        private const val CARD_GAP = 6
        private const val CARD_PAD = 3
        /** Below the picture: its title and a line of when, where and what it was worth. */
        private const val CARD_TEXT_H = 30
        /** The dark square behind a card's item, 16 pixels and a border. */
        private const val ICON_BACK = 20
        private const val ICON_SHADE = 0xB0101010.toInt()
        private const val SHOW_ALL_W = 70

        private const val SIDE_W = 150
        private const val ARROW = 18
        private const val LINE_H = 10
        private const val FACT_H = 12

        private val AMOUNT = Regex("""^\d+x """)
        private val MONTH_DAY = DateTimeFormatter.ofPattern("MMM d", Locale.US)
        private val DATE = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
        private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    }
}
