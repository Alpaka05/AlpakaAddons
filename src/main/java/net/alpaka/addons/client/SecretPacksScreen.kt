package net.alpaka.addons.client

import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.AlpakaStyle.ButtonKind
import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.client.gui.ModernGuiUtils
import net.alpaka.addons.client.gui.NoticeHost
import net.alpaka.addons.features.dungeonsecrets.RouteDownload
import net.alpaka.addons.features.dungeonsecrets.RouteSource
import net.alpaka.addons.features.dungeonsecrets.SecretFormats
import net.alpaka.addons.features.dungeonsecrets.SecretPacks
import net.alpaka.addons.features.notification.AlpakaNotifications
import net.alpaka.addons.utils.MouseButtons
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.max
import kotlin.math.min

/**
 * The packs Dungeon Secrets takes its secrets and routes from: the routes of FlameOfWar and 3ppopka
 * and Dungeon Rooms Mod's list of all secrets, downloaded at a press of their button, and whatever is imported from the clipboard or by dropping a file onto the
 * window. Packs are switched on and off, and deleted. The first pack that is on and
 * knows a room is the one used there, so the list's order matters; it is the files' own.
 *
 * Drawn with [AlpakaStyle], like the Waypoints menu.
 */
class SecretPacksScreen(private val parent: Screen?) : Screen(GuiFont.text("Secret Packs")), NoticeHost {
    private var scrollY = 0.0
    private var targetScrollY = 0.0
    private var maxScrollY = 0.0
    private var lastFrameMs = System.currentTimeMillis()
    private var openTimeMs = 0L

    init {
        // Files may have been put into the folder since.
        SecretPacks.reload()
    }

    private class Frame(val winX: Int, val winY: Int, val winW: Int, val winH: Int,
                        val listX: Int, val listY: Int, val listW: Int, val listH: Int)

    private fun frame(): Frame {
        val winW = (this.width - MARGIN * 2).coerceIn(MIN_W, WIN_W)
        val winH = (this.height - MARGIN * 2).coerceIn(MIN_H, WIN_H)
        val winX = (this.width - winW) / 2
        val winY = maxOf(MARGIN / 2, (this.height - winH) / 2)
        val listX = winX + AlpakaStyle.PAD + 4
        val listY = winY + AlpakaStyle.HEADER_H + 4
        return Frame(winX, winY, winW, winH, listX, listY, winW - 2 * (AlpakaStyle.PAD + 4), winY + winH - AlpakaStyle.PAD - listY)
    }

    /** The header's buttons from the right: Done, Open Folder, Import. */
    private fun buttonX(f: Frame, fromRight: Int): Int {
        var x = f.winX + f.winW - AlpakaStyle.PAD
        for (i in 0..fromRight) x -= BUTTONS[i].second + if (i > 0) 4 else 0
        return x
    }

    private fun rowY(f: Frame, index: Int) = f.listY + index * (ROW_H + ROW_GAP) - scrollY.toInt()
    private fun trashX(f: Frame) = f.listX + f.listW - SMALL_BTN - 4
    /** The button of downloadable routes: at the end of their own row until they are there, then next to the bin of their pack. */
    private fun downloadX(f: Frame, there: Boolean) = if (there) trashX(f) - 6 - UPDATE_W else f.listX + f.listW - DOWNLOAD_W - 6
    /** The routes to be had by download that are not there yet, listed below the packs. */
    private fun offers() = RouteSource.entries.filter { SecretPacks.named(it.pack) == null }

    private fun inside(mx: Double, my: Double, x: Int, y: Int, w: Int, h: Int) = AlpakaStyle.inside(mx, my, x, y, w, h)

    override fun init() {
        if (openTimeMs == 0L) openTimeMs = System.currentTimeMillis()
    }

    override fun extractBackground(graphics: GuiGraphicsExtractor) {
        val mouseX = graphics.mouseX()
        val mouseY = graphics.mouseY()
        val now = System.currentTimeMillis()
        val deltaSec = min(0.1f, (now - lastFrameMs) / 1000f)
        lastFrameMs = now
        val mx = mouseX.toDouble()
        val my = mouseY.toDouble()

        AlpakaStyle.backdrop(graphics, this.width, this.height)
        val pushed = AlpakaStyle.beginOpen(graphics, openTimeMs, this.width, this.height)
        val f = frame()
        AlpakaStyle.panel(graphics, f.winX, f.winY, f.winW, f.winH)
        AlpakaStyle.header(graphics, this.font, "Secret Packs", f.winX, f.winY, f.winW)
        val by = AlpakaStyle.headerButtonY(f.winY)
        BUTTONS.forEachIndexed { i, (label, w) ->
            AlpakaStyle.button(graphics, this.font, buttonX(f, i), by, w, AlpakaStyle.BUTTON_H, label,
                inside(mx, my, buttonX(f, i), by, w, AlpakaStyle.BUTTON_H), if (i == 0) ButtonKind.PRIMARY else ButtonKind.PLAIN)
        }

        val packs = SecretPacks.all()
        val offers = offers()
        val rows = packs.size + offers.size
        maxScrollY = max(0.0, (rows * (ROW_H + ROW_GAP) - ROW_GAP - f.listH).toDouble())
        targetScrollY = targetScrollY.coerceIn(0.0, maxScrollY)
        scrollY += (targetScrollY - scrollY) * min(1.0, deltaSec * 14.0)

        graphics.enableScissor(f.listX, f.listY, f.listX + f.listW, f.listY + f.listH)
        if (packs.isEmpty()) HINTS.forEachIndexed { i, line ->
            graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, line, f.listW - 8)), f.listX + 4, rowY(f, offers.size) + 6 + i * 12,
                if (i == 0) AlpakaStyle.TEXT else AlpakaStyle.TEXT_SOFT, false)
        }
        val inList = inside(mx, my, f.listX, f.listY, f.listW, f.listH)
        packs.forEachIndexed { i, entry -> drawRow(graphics, f, entry, rowY(f, i), mx, my, inList) }
        offers.forEachIndexed { i, source -> drawOffer(graphics, f, source, rowY(f, packs.size + i), mx, my, inList) }
        AlpakaStyle.scrollFades(graphics, f.listX, f.listY, f.listW, f.listH, scrollY > 0.5, scrollY < maxScrollY - 0.5)
        graphics.disableScissor()

        AlpakaStyle.endOpen(graphics, pushed)
        AlpakaNotifications.renderOverScreen(graphics)
    }

    private fun drawRow(graphics: GuiGraphicsExtractor, f: Frame, entry: SecretPacks.Entry, y: Int, mx: Double, my: Double, inList: Boolean) {
        if (y + ROW_H < f.listY || y > f.listY + f.listH) return
        val hovered = inList && inside(mx, my, f.listX, y, f.listW, ROW_H)
        ModernGuiUtils.drawRoundedRect(graphics, f.listX, y, f.listW, ROW_H, AlpakaStyle.CARD_RADIUS,
            if (hovered) AlpakaStyle.ROW_HOVER else AlpakaStyle.ROW)
        AlpakaStyle.toggle(graphics, f.listX + 6, y + (ROW_H - TOGGLE_H) / 2, TOGGLE_W, TOGGLE_H, if (entry.enabled) 1f else 0f)

        val textX = f.listX + 6 + TOGGLE_W + 8
        val info = AlpakaStyle.ellipsize(this.font, info(entry), f.listW / 2)
        val source = RouteSource.of(entry.name)
        val right = if (source != null) downloadX(f, true) else trashX(f)
        val infoX = right - 6 - GuiFont.width(this.font, info)
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, entry.name, infoX - 6 - textX)), textX, y + 6,
            if (entry.enabled) AlpakaStyle.TEXT else AlpakaStyle.TEXT_MUTED, false)
        graphics.text(this.font, GuiFont.text(info), infoX, y + 6, AlpakaStyle.TEXT_SOFT, false)
        // Whose work it is belongs with it wherever it is shown.
        val credit = entry.pack.credit.ifEmpty { "${entry.pack.format} File" }
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, credit, right - 6 - textX)), textX, y + 18, AlpakaStyle.TEXT_MUTED, false)

        val btnY = y + (ROW_H - SMALL_BTN) / 2
        AlpakaStyle.trashButton(graphics, trashX(f), btnY, SMALL_BTN, inList && inside(mx, my, trashX(f), btnY, SMALL_BTN, SMALL_BTN))
        if (source != null) downloadButton(graphics, f, source, y, true, mx, my, inList)
    }

    /** Routes that can be had at a press of a button, as a row below the packs until they are one of them. */
    private fun drawOffer(graphics: GuiGraphicsExtractor, f: Frame, source: RouteSource, y: Int, mx: Double, my: Double, inList: Boolean) {
        if (y + ROW_H < f.listY || y > f.listY + f.listH) return
        ModernGuiUtils.drawRoundedRect(graphics, f.listX, y, f.listW, ROW_H, AlpakaStyle.CARD_RADIUS, AlpakaStyle.ROW)
        val textX = f.listX + 8
        val room = downloadX(f, false) - 6 - textX
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, source.pack, room)), textX, y + 6, AlpakaStyle.TEXT, false)
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, offered(source), room)), textX, y + 18, AlpakaStyle.TEXT_MUTED, false)
        downloadButton(graphics, f, source, y, false, mx, my, inList)
    }

    private fun downloadButton(graphics: GuiGraphicsExtractor, f: Frame, source: RouteSource, y: Int, there: Boolean, mx: Double, my: Double, inList: Boolean) {
        val x = downloadX(f, there)
        val w = if (there) UPDATE_W else DOWNLOAD_W
        val by = y + (ROW_H - AlpakaStyle.BUTTON_H) / 2
        val label = if (RouteDownload.running == source) "..." else if (there) "Update" else "Download"
        AlpakaStyle.button(graphics, this.font, x, by, w, AlpakaStyle.BUTTON_H, label,
            inList && inside(mx, my, x, by, w, AlpakaStyle.BUTTON_H), if (there) ButtonKind.PLAIN else ButtonKind.PRIMARY, RouteDownload.running == null)
    }

    private fun info(entry: SecretPacks.Entry): String {
        val secrets = entry.pack.rooms.values.map { room -> room.points.count { it.type.secret } }.filter { it > 0 }
        val parts = ArrayList<String>()
        if (entry.routeRooms > 0) parts += "Routes for ${covered(entry.routeRooms)} Rooms"
        if (secrets.isNotEmpty()) parts += "${count(secrets.sum(), "Secret")} in ${count(secrets.size, "Room")}"
        return parts.joinToString(", ").ifEmpty { count(entry.pack.rooms.size, "Room") }
    }

    private fun offered(source: RouteSource) = if (source.list) "Adds what the routes leave out, for ${covered(source.rooms)} Rooms"
        else "Routes for ${covered(source.rooms)} Rooms, from Secret Routes Mod"

    private fun covered(rooms: Int) = "$rooms of ${SecretPacks.roomsWithSecrets.size}"

    private fun count(n: Int, what: String) = "$n $what${if (n == 1) "" else "s"}"

    override fun mouseClicked(event: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (event.button() != MouseButtons.LEFT) return super.mouseClicked(event, isDoubleClick)
        val f = frame()
        val mx = event.x()
        val my = event.y()
        val by = AlpakaStyle.headerButtonY(f.winY)
        for (i in BUTTONS.indices) {
            if (!inside(mx, my, buttonX(f, i), by, BUTTONS[i].second, AlpakaStyle.BUTTON_H)) continue
            AlpakaStyle.click()
            when (i) {
                0 -> onClose()
                1 -> openFolder()
                else -> import(this.minecraft?.keyboardHandler?.clipboard)
            }
            return true
        }
        if (!inside(mx, my, f.listX, f.listY, f.listW, f.listH)) return super.mouseClicked(event, isDoubleClick)
        val packs = SecretPacks.all()
        offers().forEachIndexed { i, source ->
            if (!onDownload(f, rowY(f, packs.size + i), false, mx, my)) return@forEachIndexed
            download(source)
            return true
        }
        packs.forEachIndexed { i, entry ->
            val y = rowY(f, i)
            if (!inside(mx, my, f.listX, y, f.listW, ROW_H)) return@forEachIndexed
            val source = RouteSource.of(entry.name)
            if (source != null && onDownload(f, y, true, mx, my)) {
                download(source)
                return true
            }
            AlpakaStyle.click()
            if (inside(mx, my, trashX(f), y + (ROW_H - SMALL_BTN) / 2, SMALL_BTN, SMALL_BTN)) delete(entry) else SecretPacks.toggle(entry)
            return true
        }
        return true
    }

    private fun onDownload(f: Frame, rowY: Int, there: Boolean, mx: Double, my: Double) = inside(mx, my, downloadX(f, there),
        rowY + (ROW_H - AlpakaStyle.BUTTON_H) / 2, if (there) UPDATE_W else DOWNLOAD_W, AlpakaStyle.BUTTON_H)

    private fun download(source: RouteSource) {
        if (RouteDownload.running != null) return
        AlpakaStyle.click()
        RouteDownload.start(source) { report(it, if (source.list) "Secrets Downloaded" else "Routes Downloaded", "Nothing Downloaded") }
    }

    private fun import(text: String?) = imported(SecretPacks.import(text))

    private fun imported(result: SecretPacks.Import) = report(result, "Pack Imported", "Nothing Imported")

    private fun report(result: SecretPacks.Import, done: String, nothing: String) {
        val entry = result.entry
        if (entry == null) {
            AlpakaNotifications.send(nothing, result.problem ?: "The pack could not be read")
            return
        }
        val unknown = entry.pack.unknown.size
        AlpakaNotifications.send(done, info(entry) + if (unknown > 0) ". ${count(unknown, "Room")} not recognized" else "")
    }

    /** Files dropped onto the window, which is easier than copying a long text. */
    override fun onFilesDrop(files: List<Path>) {
        for (file in files) {
            imported(try {
                if (Files.size(file) > SecretFormats.MAX_CHARS) SecretPacks.Import(null, "${file.fileName} is too large")
                else SecretPacks.import(Files.readString(file), "${file.fileName} is no Secret Routes Mod, Odin or Dungeon Rooms Mod file")
            } catch (e: IOException) {
                SecretPacks.Import(null, "${file.fileName} could not be read")
            })
        }
    }

    private fun openFolder() {
        val folder = SecretPacks.folder()
        folder.mkdirs()
        com.mojang.blaze3d.Blaze3D.openUri(folder.toURI())
    }

    private fun delete(entry: SecretPacks.Entry) {
        this.minecraft?.gui?.setScreen(AlpakaConfirmScreen(this, "Delete ${entry.name}",
            "Its file is deleted from the packs folder. This cannot be undone.", "Delete", true) {
            if (!SecretPacks.delete(entry)) AlpakaNotifications.send("Not Deleted", "The file could not be deleted")
        })
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY == 0.0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        targetScrollY = (targetScrollY - scrollY * 24.0).coerceIn(0.0, maxScrollY)
        return true
    }

    override fun onClose() {
        this.minecraft?.gui?.setScreen(this.parent)
    }

    /** For the screenshot tour, which clicks as a player would: the middle of a control on screen. */
    fun devPoint(part: String, index: Int = 0): IntArray {
        val f = frame()
        if (part == "import") return intArrayOf(buttonX(f, 2) + BUTTONS[2].second / 2, AlpakaStyle.headerButtonY(f.winY) + AlpakaStyle.BUTTON_H / 2)
        val y = rowY(f, index) + ROW_H / 2
        if (part == "download") return intArrayOf(downloadX(f, index < SecretPacks.all().size) + 10, y)
        return if (part == "delete") intArrayOf(trashX(f) + SMALL_BTN / 2, y) else intArrayOf(f.listX + 6 + TOGGLE_W / 2, y)
    }

    companion object {
        private const val WIN_W = 400
        private const val WIN_H = 260
        private const val MIN_W = 300
        private const val MIN_H = 170
        private const val MARGIN = 8
        private const val ROW_H = 32
        private const val ROW_GAP = 3
        private const val SMALL_BTN = 14
        private const val DOWNLOAD_W = 60
        private const val UPDATE_W = 44
        private const val TOGGLE_W = 20
        private const val TOGGLE_H = 10
        private val BUTTONS = listOf("Done" to 44, "Open Folder" to 70, "Import" to 44)
        private val HINTS = listOf(
            "No packs yet. Download these, or bring a pack of your own:",
            "copy its text and press Import, or drop its file here.",
            "Reads Secret Routes Mod, Dungeon Rooms Mod, Skyblocker and Odin files.",
        )
    }
}
