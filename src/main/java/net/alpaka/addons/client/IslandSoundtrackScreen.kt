package net.alpaka.addons.client

import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.AlpakaStyle.ButtonKind
import net.alpaka.addons.client.gui.EditableText
import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.client.gui.ModernGuiUtils
import net.alpaka.addons.client.gui.NoticeHost
import net.alpaka.addons.client.gui.TakesTypedText
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.notification.AlpakaNotifications
import net.alpaka.addons.features.soundtrack.IslandSoundtrackFeature
import net.alpaka.addons.features.soundtrack.SoundtrackCatalog
import net.alpaka.addons.features.soundtrack.SoundtrackLibrary
import net.alpaka.addons.utils.MouseButtons
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Manager screen for Island Soundtrack: preview all 24 SkyBlock islands and 3 boss themes, assign
 * local {@code .ogg} overrides via the native file dialog, mute individual islands, or add custom
 * zone overrides.
 */
class IslandSoundtrackScreen(private val parent: Screen?) :
    Screen(GuiFont.text("Island Soundtrack")), NoticeHost, TakesTypedText {

    private enum class Tab(val label: String) {
        ALL("All"),
        ISLANDS("Islands"),
        BOSSES("Bosses"),
        ZONES("Zones"),
    }

    private data class Entry(
        val key: String,
        val title: String,
        val builtinSubtitle: String,
        val isZone: Boolean,
        val isBoss: Boolean,
        val slug: String,
        val dropInOnlyZone: Boolean = false,
    )

    private var activeTab = Tab.ALL
    private val searchInput = EditableText(64)
    private val zoneInput = EditableText(64)
    private var focusedField = 0 // 0 = none, 1 = search, 2 = zone

    private var scrollY = 0.0
    private var targetScrollY = 0.0
    private var maxScrollY = 0.0
    private var lastFrameMs = System.currentTimeMillis()
    private var openTimeMs = 0L
    private var caretFrom = 0L
    private var hoverHint: String? = null

    private val overrides: MutableMap<String, String>
        get() = AlpakaConfig.instance.islandSoundtrackOverrides

    private class Frame(
        val winX: Int, val winY: Int, val winW: Int, val winH: Int,
        val contentX: Int, val contentW: Int,
        val barY: Int, val searchX: Int, val searchW: Int,
        val listY: Int, val listH: Int,
        val hintY: Int, val footerY: Int,
        val zoneFieldW: Int,
    )

    private fun frame(): Frame {
        val winW = (this.width - MARGIN * 2).coerceIn(MIN_W, WIN_W)
        val winH = (this.height - MARGIN * 2).coerceIn(MIN_H, WIN_H)
        val winX = (this.width - winW) / 2
        val winY = maxOf(MARGIN / 2, (this.height - winH) / 2)
        val contentX = winX + AlpakaStyle.PAD + 4
        val contentW = winW - 2 * (AlpakaStyle.PAD + 4)
        val barY = winY + AlpakaStyle.HEADER_H + 6
        val tabsTotalW = Tab.entries.size * TAB_W + (Tab.entries.size - 1) * 4
        val searchX = contentX + tabsTotalW + 8
        val searchW = max(80, contentX + contentW - searchX)
        val listY = barY + AlpakaStyle.BUTTON_H + 8
        val footerY = winY + winH - AlpakaStyle.PAD - AlpakaStyle.BUTTON_H
        val hintY = footerY - 8 - 13
        val listH = max(40, hintY - 6 - listY)
        val zoneFieldW = max(80, contentW - CUR_ZONE_W - ADD_ZONE_W - FOLDER_W - 18)
        return Frame(winX, winY, winW, winH, contentX, contentW, barY, searchX, searchW, listY, listH, hintY, footerY, zoneFieldW)
    }

    override fun init() {
        if (openTimeMs == 0L) openTimeMs = System.currentTimeMillis()
        SoundtrackLibrary.availableFiles()
    }

    override fun onClose() {
        this.minecraft.gui.setScreen(this.parent)
    }

    override fun removed() {
        IslandSoundtrackFeature.onManagerScreenClosed()
        AlpakaConfig.save()
        super.removed()
    }

    private fun filteredEntries(): List<Entry> {
        val query = searchInput.text.trim().lowercase(Locale.ROOT)
        val list = ArrayList<Entry>()
        if (activeTab == Tab.ALL || activeTab == Tab.ISLANDS) {
            for (def in SoundtrackCatalog.islands()) {
                list.add(Entry(def.slug(), def.displayName(), "${def.trackTitle()} · ${def.mood()}", false, false, def.slug()))
            }
        }
        if (activeTab == Tab.ALL || activeTab == Tab.BOSSES) {
            for (def in SoundtrackCatalog.bosses()) {
                list.add(Entry(def.slug(), def.displayName(), "${def.trackTitle()} · ${def.mood()}", false, true, def.slug()))
            }
        }
        if (activeTab == Tab.ALL || activeTab == Tab.ZONES) {
            val seenZoneSlugs = HashSet<String>()
            val zoneKeys = overrides.keys
                .filter { it.startsWith(SoundtrackLibrary.ZONE_KEY_PREFIX) }
                .sortedWith(String.CASE_INSENSITIVE_ORDER)
            for (key in zoneKeys) {
                val zoneName = key.substring(SoundtrackLibrary.ZONE_KEY_PREFIX.length)
                val slug = "zone_" + SoundtrackCatalog.slugify(zoneName)
                seenZoneSlugs.add(slug)
                list.add(Entry(key, "Zone: $zoneName", "Custom zone override", true, false, slug))
            }
            for (fileName in SoundtrackLibrary.dropInZoneFiles()) {
                val stem = fileName.substring(0, fileName.length - 4).lowercase(Locale.ROOT)
                if (seenZoneSlugs.add(stem)) {
                    val pretty = stem.removePrefix("zone_").replace('_', ' ')
                    list.add(Entry(
                        SoundtrackLibrary.ZONE_KEY_PREFIX + pretty,
                        "Zone: $pretty",
                        "Drop-in folder file",
                        isZone = true,
                        isBoss = false,
                        slug = stem,
                        dropInOnlyZone = true,
                    ))
                }
            }
        }
        if (query.isEmpty()) return list
        return list.filter { e ->
            e.title.lowercase(Locale.ROOT).contains(query)
                || e.builtinSubtitle.lowercase(Locale.ROOT).contains(query)
                || e.slug.contains(query)
                || (overrides[e.key]?.lowercase(Locale.ROOT)?.contains(query) == true)
        }
    }

    private fun statusLine(entry: Entry): Pair<String, Int> {
        val raw = overrides[entry.key]
        if (raw == SoundtrackLibrary.VALUE_MUTED) {
            return (if (entry.isBoss) "Muted (keeps island music)" else "Muted (silent)") to AlpakaStyle.DANGER
        }
        if (raw != null && raw.isNotBlank() && raw != SoundtrackLibrary.VALUE_BUILTIN) {
            val invalid = SoundtrackLibrary.invalidReasonForFile(raw)
            if (invalid != null) return "Invalid .ogg: $raw" to AlpakaStyle.DANGER
            val exists = SoundtrackLibrary.resolveExistingFile(raw) != null
            return if (exists) "Custom: $raw" to AlpakaStyle.accent()
            else "Missing file: $raw" to AlpakaStyle.DANGER
        }
        if (raw != SoundtrackLibrary.VALUE_BUILTIN) {
            val dropInvalid = SoundtrackLibrary.invalidReasonForDropIn(entry.slug)
            if (dropInvalid != null) return "Invalid folder file: ${entry.slug}.ogg" to AlpakaStyle.DANGER
            val dropIn = SoundtrackLibrary.resolveDropIn(entry.slug)
            if (dropIn != null) {
                return "Folder: ${dropIn.fileName}" to AlpakaStyle.accent()
            }
        }
        if (entry.isZone) {
            return "No .ogg assigned yet — click Pick .ogg" to AlpakaStyle.TEXT_MUTED
        }
        return entry.builtinSubtitle to AlpakaStyle.TEXT_MUTED
    }

    // -------------------------------------------------------------- rendering

    override fun extractBackground(graphics: GuiGraphicsExtractor) {
        val mouseX = graphics.mouseX()
        val mouseY = graphics.mouseY()
        val now = System.currentTimeMillis()
        val deltaSec = min(0.1f, (now - lastFrameMs) / 1000f)
        lastFrameMs = now

        AlpakaStyle.backdrop(graphics, this.width, this.height)
        val pushed = AlpakaStyle.beginOpen(graphics, openTimeMs, this.width, this.height)

        val f = frame()
        AlpakaStyle.panel(graphics, f.winX, f.winY, f.winW, f.winH)
        AlpakaStyle.header(graphics, this.font, "Island Soundtrack", f.winX, f.winY, f.winW)

        // Header buttons: Done + Stop Preview (when previewing) + live Now Playing status
        val doneX = doneX(f)
        val doneY = doneY(f)
        val hoverDone = inside(mouseX, mouseY, doneX, doneY, DONE_W, AlpakaStyle.BUTTON_H)
        AlpakaStyle.button(graphics, this.font, doneX, doneY, DONE_W, AlpakaStyle.BUTTON_H, "Done", hoverDone, ButtonKind.PRIMARY)

        var rightEdge = doneX - 6
        if (IslandSoundtrackFeature.isPreviewing()) {
            val stopX = rightEdge - STOP_W
            val hoverStop = inside(mouseX, mouseY, stopX, doneY, STOP_W, AlpakaStyle.BUTTON_H)
            AlpakaStyle.button(graphics, this.font, stopX, doneY, STOP_W, AlpakaStyle.BUTTON_H, "Stop Preview", hoverStop, ButtonKind.DANGER)
            rightEdge = stopX - 8
        }
        val titleEndX = f.winX + AlpakaStyle.PAD + GuiFont.width(this.font, "Island Soundtrack") + 14
        val statusAvailW = rightEdge - titleEndX
        if (statusAvailW > 60) {
            val playing = IslandSoundtrackFeature.nowPlayingLabel()
            val text = AlpakaStyle.ellipsize(this.font, "♪ $playing", statusAvailW)
            val color = if (IslandSoundtrackFeature.activeTrackKey() != null) AlpakaStyle.accent() else AlpakaStyle.TEXT_MUTED
            graphics.text(this.font, GuiFont.text(text), titleEndX, f.winY + (AlpakaStyle.HEADER_H - 8) / 2, color, false)
        }

        // Filter tabs + search field
        var tabX = f.contentX
        for (tab in Tab.entries) {
            val hoverTab = inside(mouseX, mouseY, tabX, f.barY, TAB_W, AlpakaStyle.BUTTON_H)
            val kind = if (tab == activeTab) ButtonKind.PRIMARY else ButtonKind.PLAIN
            AlpakaStyle.button(graphics, this.font, tabX, f.barY, TAB_W, AlpakaStyle.BUTTON_H, tab.label, hoverTab, kind)
            tabX += TAB_W + 4
        }
        drawTextField(graphics, searchInput, focusedField == 1, f.searchX, f.barY, f.searchW, AlpakaStyle.BUTTON_H,
            "Search islands, bosses, zones…", mouseX, mouseY)

        // Track list
        val entries = filteredEntries()
        val contentHeight = entries.size * (ITEM_H + ITEM_GAP)
        maxScrollY = max(0.0, (contentHeight - f.listH).toDouble())
        targetScrollY = targetScrollY.coerceIn(0.0, maxScrollY)
        scrollY += (targetScrollY - scrollY) * min(1.0, deltaSec * 14.0)

        if (entries.isEmpty()) {
            val emptyMsg = if (activeTab == Tab.ZONES) "No custom zone overrides yet." else "No matching tracks."
            ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text(emptyMsg),
                f.contentX + f.contentW / 2, f.listY + f.listH / 2 - 4, AlpakaStyle.TEXT_MUTED)
        }

        val inList = inside(mouseX, mouseY, f.contentX, f.listY, f.contentW, f.listH)
        hoverHint = null
        val activeKey = IslandSoundtrackFeature.activeTrackKey()
        graphics.enableScissor(f.contentX, f.listY, f.contentX + f.contentW, f.listY + f.listH)
        for (i in entries.indices) {
            val y = rowY(f, i)
            if (y + ITEM_H < f.listY || y > f.listY + f.listH) continue
            drawRow(graphics, entries[i], f.contentX, y, f.contentW, mouseX, mouseY, inList, activeKey)
        }
        AlpakaStyle.scrollFades(graphics, f.contentX, f.listY, f.contentW, f.listH, scrollY > 0.5, scrollY < maxScrollY - 0.5)
        graphics.disableScissor()

        // Compute footer button hovers BEFORE drawing the hint bar so footer hints actually show.
        val curZoneX = f.contentX + f.zoneFieldW + 6
        val addZoneX = curZoneX + CUR_ZONE_W + 6
        val folderX = addZoneX + ADD_ZONE_W + 6
        val curZoneHover = inside(mouseX, mouseY, curZoneX, f.footerY, CUR_ZONE_W, AlpakaStyle.BUTTON_H)
        val addZoneHover = inside(mouseX, mouseY, addZoneX, f.footerY, ADD_ZONE_W, AlpakaStyle.BUTTON_H)
        val folderHover = inside(mouseX, mouseY, folderX, f.footerY, FOLDER_W, AlpakaStyle.BUTTON_H)
        if (hoverHint == null) {
            hoverHint = when {
                curZoneHover -> {
                    val z = IslandSoundtrackFeature.currentZone()
                    if (z.isNotBlank()) "Fill with current SkyBlock zone: $z" else "Join SkyBlock to fill your current sidebar zone."
                }
                addZoneHover -> "Add a custom music rule for the typed SkyBlock zone."
                folderHover -> "Open config/alpaka-soundtracks/ to drop in .ogg files."
                else -> null
            }
        }

        // Footer: hint line + add custom zone + Open Folder
        ModernGuiUtils.drawRect(graphics, f.winX + AlpakaStyle.PAD, f.hintY - 5, f.winW - AlpakaStyle.PAD * 2, 1, AlpakaStyle.LINE)
        val defaultHint = "Drop <slug>.ogg into config/alpaka-soundtracks/ or click Pick .ogg on any row."
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, hoverHint ?: defaultHint, f.contentW)),
            f.contentX, f.hintY + 2, AlpakaStyle.TEXT_MUTED, false)

        drawTextField(graphics, zoneInput, focusedField == 2, f.contentX, f.footerY, f.zoneFieldW, AlpakaStyle.BUTTON_H,
            "Zone name (e.g. Dragon's Nest)", mouseX, mouseY)
        AlpakaStyle.button(graphics, this.font, curZoneX, f.footerY, CUR_ZONE_W, AlpakaStyle.BUTTON_H, "Current", curZoneHover, ButtonKind.PLAIN)
        AlpakaStyle.button(graphics, this.font, addZoneX, f.footerY, ADD_ZONE_W, AlpakaStyle.BUTTON_H, "+ Zone", addZoneHover, ButtonKind.PRIMARY)
        AlpakaStyle.button(graphics, this.font, folderX, f.footerY, FOLDER_W, AlpakaStyle.BUTTON_H, "Open Folder", folderHover, ButtonKind.PLAIN)

        AlpakaStyle.endOpen(graphics, pushed)
        AlpakaNotifications.renderOverScreen(graphics)
    }

    private fun drawRow(
        graphics: GuiGraphicsExtractor, entry: Entry,
        x: Int, y: Int, w: Int, mouseX: Int, mouseY: Int, inList: Boolean, activeKey: String?
    ) {
        val hovered = inList && inside(mouseX, mouseY, x, y, w, ITEM_H)
        val previewingThis = IslandSoundtrackFeature.isPreviewingKey(entry.key)
        val playingThis = entry.key == activeKey || previewingThis

        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, ITEM_H, AlpakaStyle.CARD_RADIUS,
            if (hovered) AlpakaStyle.ROW_HOVER else AlpakaStyle.ROW)

        val btnY = y + (ITEM_H - SMALL_BTN) / 2
        val resetX = rowResetX(x, w)
        val pickX = rowPickX(x, w)
        val playX = rowPlayX(x, w)

        val textX = x + 8
        val textW = max(40, playX - 8 - textX)
        val prefix = if (playingThis) "• " else ""
        val titleColor = if (playingThis) AlpakaStyle.accent() else AlpakaStyle.TEXT
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, prefix + entry.title, textW)),
            textX, y + 4, titleColor, false)

        val (subText, subColor) = statusLine(entry)
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, subText, textW)),
            textX, y + 15, subColor, false)

        // Play / Stop preview button (disabled on unassigned zone rows)
        val canPlay = previewingThis || IslandSoundtrackFeature.canPreviewKey(entry.key)
        val playHover = canPlay && inList && inside(mouseX, mouseY, playX, btnY, PLAY_W, SMALL_BTN)
        val playLabel = if (previewingThis) "Stop" else "Play"
        val playKind = if (previewingThis) ButtonKind.PRIMARY else ButtonKind.PLAIN
        if (canPlay) {
            AlpakaStyle.button(graphics, this.font, playX, btnY, PLAY_W, SMALL_BTN, playLabel, playHover, playKind)
        } else {
            ModernGuiUtils.drawRoundedRect(graphics, playX, btnY, PLAY_W, SMALL_BTN, AlpakaStyle.FIELD_RADIUS, AlpakaStyle.FIELD)
            val tw = GuiFont.width(this.font, playLabel)
            graphics.text(this.font, GuiFont.text(playLabel), playX + (PLAY_W - tw) / 2, btnY + (SMALL_BTN - 8) / 2, AlpakaStyle.TEXT_MUTED, false)
        }
        if (inList && inside(mouseX, mouseY, playX, btnY, PLAY_W, SMALL_BTN)) {
            hoverHint = when {
                !canPlay -> "Pick an .ogg file first before previewing this zone."
                previewingThis -> "Stop previewing and return to live island music."
                else -> "Preview this track with crossfading."
            }
        }

        // Pick .ogg button
        val pickHover = inList && inside(mouseX, mouseY, pickX, btnY, PICK_W, SMALL_BTN)
        AlpakaStyle.button(graphics, this.font, pickX, btnY, PICK_W, SMALL_BTN, "Pick .ogg", pickHover, ButtonKind.PLAIN)
        if (pickHover) hoverHint = "Choose a local mono or stereo .ogg Vorbis file for ${entry.title}."

        // Mute / Reset / Delete button
        val raw = overrides[entry.key]
        val hasOverride = raw != null && raw.isNotBlank()
        val resetLabel = when {
            entry.dropInOnlyZone -> "Folder"
            entry.isZone -> "Remove"
            raw == SoundtrackLibrary.VALUE_MUTED -> "Unmute"
            hasOverride -> "Reset"
            else -> "Mute"
        }
        val resetKind = if ((entry.isZone && !entry.dropInOnlyZone) || raw == SoundtrackLibrary.VALUE_MUTED) ButtonKind.DANGER else ButtonKind.PLAIN
        val resetHover = !entry.dropInOnlyZone && inList && inside(mouseX, mouseY, resetX, btnY, RESET_W, SMALL_BTN)
        AlpakaStyle.button(graphics, this.font, resetX, btnY, RESET_W, SMALL_BTN, resetLabel, resetHover, resetKind)
        if (inList && inside(mouseX, mouseY, resetX, btnY, RESET_W, SMALL_BTN)) {
            hoverHint = when {
                entry.dropInOnlyZone -> "Auto-loaded from config/alpaka-soundtracks/${entry.slug}.ogg."
                entry.isZone -> "Remove this custom zone override."
                raw == SoundtrackLibrary.VALUE_MUTED -> "Unmute ${entry.title} and restore its music."
                hasOverride -> "Clear custom .ogg and return to default / built-in track."
                entry.isBoss -> "Mute ${entry.title} (keeps current island music during the fight)."
                else -> "Silence music on ${entry.title}."
            }
        }
    }

    private fun drawTextField(
        graphics: GuiGraphicsExtractor, field: EditableText, focused: Boolean,
        x: Int, y: Int, w: Int, h: Int, placeholder: String, mouseX: Int, mouseY: Int
    ) {
        val hovered = inside(mouseX, mouseY, x, y, w, h)
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, AlpakaStyle.FIELD_RADIUS,
            if (hovered && !focused) AlpakaStyle.ROW_HOVER else AlpakaStyle.FIELD)
        AlpakaStyle.fieldEdge(graphics, x, y, w, h, hovered && !focused)
        AlpakaStyle.fieldUnderline(graphics, x, y, w, h, focused)

        val textY = y + (h - 8) / 2
        val text = field.text
        if (text.isEmpty() && !focused) {
            graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, placeholder, w - 10)),
                x + 5, textY, AlpakaStyle.TEXT_MUTED, false)
            return
        }
        val maxW = max(10, w - 10)
        var start = 0
        while (start < field.caret && GuiFont.width(this.font, text.substring(start, field.caret)) > maxW) start++
        graphics.enableScissor(x + 2, y, x + w - 2, y + h)
        if (focused && field.hasSelection()) {
            val sx = x + 5 + GuiFont.width(this.font, text.substring(start, max(field.selectionStart, start)))
            val ex = x + 5 + GuiFont.width(this.font, text.substring(start, max(field.selectionEnd, start)))
            ModernGuiUtils.drawRect(graphics, sx, textY - 1, ex - sx, 10, AlpakaStyle.accentDim())
        }
        graphics.text(this.font, GuiFont.text(text.substring(start)), x + 5, textY, AlpakaStyle.TEXT, false)
        if (focused && (System.currentTimeMillis() - caretFrom) / 500 % 2 == 0L) {
            val caretX = x + 5 + GuiFont.width(this.font, text.substring(start, max(start, field.caret)))
            ModernGuiUtils.drawRect(graphics, caretX, textY - 1, 1, 10, AlpakaStyle.TEXT)
        }
        graphics.disableScissor()
    }

    // ------------------------------------------------------------------ input

    override fun mouseClicked(event: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (event.button() != MouseButtons.LEFT) return super.mouseClicked(event, isDoubleClick)
        val mx = event.x().toInt()
        val my = event.y().toInt()
        val f = frame()

        if (inside(mx, my, doneX(f), doneY(f), DONE_W, AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click()
            onClose()
            return true
        }
        if (IslandSoundtrackFeature.isPreviewing()) {
            val stopX = doneX(f) - 6 - STOP_W
            if (inside(mx, my, stopX, doneY(f), STOP_W, AlpakaStyle.BUTTON_H)) {
                AlpakaStyle.click()
                IslandSoundtrackFeature.stopPreview()
                return true
            }
        }

        // Tabs
        var tabX = f.contentX
        for (tab in Tab.entries) {
            if (inside(mx, my, tabX, f.barY, TAB_W, AlpakaStyle.BUTTON_H)) {
                AlpakaStyle.click()
                activeTab = tab
                scrollY = 0.0
                targetScrollY = 0.0
                return true
            }
            tabX += TAB_W + 4
        }

        // Search field
        if (inside(mx, my, f.searchX, f.barY, f.searchW, AlpakaStyle.BUTTON_H)) {
            focusedField = 1
            caretFrom = System.currentTimeMillis()
            return true
        }

        // Footer controls
        if (inside(mx, my, f.contentX, f.footerY, f.zoneFieldW, AlpakaStyle.BUTTON_H)) {
            focusedField = 2
            caretFrom = System.currentTimeMillis()
            return true
        }
        val curZoneX = f.contentX + f.zoneFieldW + 6
        if (inside(mx, my, curZoneX, f.footerY, CUR_ZONE_W, AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click()
            val z = IslandSoundtrackFeature.currentZone()
            if (z.isNotBlank()) {
                zoneInput.setText(z)
                focusedField = 2
                caretFrom = System.currentTimeMillis()
            } else {
                AlpakaNotifications.send("No Active Zone", "Join SkyBlock to copy your current sidebar zone.")
            }
            return true
        }
        val addZoneX = curZoneX + CUR_ZONE_W + 6
        if (inside(mx, my, addZoneX, f.footerY, ADD_ZONE_W, AlpakaStyle.BUTTON_H)) {
            addZoneRule()
            return true
        }
        val folderX = addZoneX + ADD_ZONE_W + 6
        if (inside(mx, my, folderX, f.footerY, FOLDER_W, AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click()
            SoundtrackLibrary.openFolder()
            return true
        }

        // Row actions
        if (inside(mx, my, f.contentX, f.listY, f.contentW, f.listH)) {
            val entries = filteredEntries()
            for (i in entries.indices) {
                val y = rowY(f, i)
                if (!inside(mx, my, f.contentX, y, f.contentW, ITEM_H)) continue
                val entry = entries[i]
                val btnY = y + (ITEM_H - SMALL_BTN) / 2
                val playX = rowPlayX(f.contentX, f.contentW)
                val pickX = rowPickX(f.contentX, f.contentW)
                val resetX = rowResetX(f.contentX, f.contentW)
                when {
                    inside(mx, my, playX, btnY, PLAY_W, SMALL_BTN) -> {
                        if (IslandSoundtrackFeature.isPreviewingKey(entry.key)) {
                            AlpakaStyle.click()
                            IslandSoundtrackFeature.stopPreview()
                        } else if (IslandSoundtrackFeature.startPreview(entry.key, true) != null) {
                            AlpakaStyle.click()
                        }
                        return true
                    }
                    inside(mx, my, pickX, btnY, PICK_W, SMALL_BTN) -> {
                        AlpakaStyle.click()
                        SoundtrackLibrary.pickOggFor(entry.key, entry.title, null)
                        return true
                    }
                    inside(mx, my, resetX, btnY, RESET_W, SMALL_BTN) -> {
                        if (entry.dropInOnlyZone) return true
                        AlpakaStyle.click()
                        val raw = overrides[entry.key]
                        when {
                            entry.isZone -> {
                                overrides.remove(entry.key)
                                if (IslandSoundtrackFeature.isPreviewingKey(entry.key)) {
                                    IslandSoundtrackFeature.stopPreview()
                                }
                            }
                            raw == SoundtrackLibrary.VALUE_MUTED -> overrides.remove(entry.key)
                            raw != null && raw.isNotBlank() -> overrides.remove(entry.key)
                            else -> overrides[entry.key] = SoundtrackLibrary.VALUE_MUTED
                        }
                        AlpakaConfig.save()
                        IslandSoundtrackFeature.onConfigChanged()
                        return true
                    }
                }
            }
        }

        focusedField = 0
        return super.mouseClicked(event, isDoubleClick)
    }

    private fun addZoneRule() {
        val name = zoneInput.text.trim()
        if (name.isEmpty()) return
        AlpakaStyle.click()
        // Reuse existing case-insensitive or slug-equivalent zone key instead of creating duplicates.
        val slug = SoundtrackCatalog.slugify(name)
        val existingKey = overrides.keys.firstOrNull { k ->
            if (!k.startsWith(SoundtrackLibrary.ZONE_KEY_PREFIX)) return@firstOrNull false
            val existing = k.substring(SoundtrackLibrary.ZONE_KEY_PREFIX.length).trim()
            existing.equals(name, ignoreCase = true)
                || (slug.isNotEmpty() && SoundtrackCatalog.slugify(existing) == slug)
        }
        val key = existingKey ?: (SoundtrackLibrary.ZONE_KEY_PREFIX + name)
        if (!overrides.containsKey(key)) {
            overrides[key] = ""
            AlpakaConfig.save()
        }
        zoneInput.setText("")
        activeTab = Tab.ZONES
        scrollY = 0.0
        targetScrollY = 0.0
        SoundtrackLibrary.pickOggFor(key, "Zone: ${key.removePrefix(SoundtrackLibrary.ZONE_KEY_PREFIX)}", null)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY != 0.0) {
            targetScrollY = (targetScrollY - scrollY * 28.0).coerceIn(0.0, maxScrollY)
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        val field = activeField() ?: return super.charTyped(event)
        field.insert(event.codepoint())
        caretFrom = System.currentTimeMillis()
        if (focusedField == 1) {
            scrollY = 0.0
            targetScrollY = 0.0
        }
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val field = activeField()
        if (field != null) {
            when (event.key()) {
                InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                    if (focusedField == 2) addZoneRule() else focusedField = 0
                    return true
                }
                InputConstants.KEY_ESCAPE -> {
                    focusedField = 0
                    return true
                }
            }
            if (field.keyPressed(event)) {
                caretFrom = System.currentTimeMillis()
                if (focusedField == 1) {
                    scrollY = 0.0
                    targetScrollY = 0.0
                }
                return true
            }
        }
        return super.keyPressed(event)
    }

    private fun activeField(): EditableText? = when (focusedField) {
        1 -> searchInput
        2 -> zoneInput
        else -> null
    }

    private fun inside(mx: Int, my: Int, x: Int, y: Int, w: Int, h: Int) =
        AlpakaStyle.inside(mx.toDouble(), my.toDouble(), x, y, w, h)

    private fun rowY(f: Frame, index: Int) = f.listY + index * (ITEM_H + ITEM_GAP) - scrollY.toInt()
    private fun doneX(f: Frame) = f.winX + f.winW - DONE_W - AlpakaStyle.PAD
    private fun doneY(f: Frame) = f.winY + (AlpakaStyle.HEADER_H - AlpakaStyle.BUTTON_H) / 2
    private fun rowResetX(x: Int, w: Int) = x + w - RESET_W - 6
    private fun rowPickX(x: Int, w: Int) = rowResetX(x, w) - PICK_W - 4
    private fun rowPlayX(x: Int, w: Int) = rowPickX(x, w) - PLAY_W - 4

    companion object {
        private const val WIN_W = 580
        private const val WIN_H = 360
        private const val MIN_W = 380
        private const val MIN_H = 220
        private const val MARGIN = 8
        private const val DONE_W = 56
        private const val STOP_W = 84
        private const val TAB_W = 58
        private const val CUR_ZONE_W = 58
        private const val ADD_ZONE_W = 56
        private const val FOLDER_W = 78

        private const val ITEM_H = 28
        private const val ITEM_GAP = 4
        private const val SMALL_BTN = 16
        private const val PLAY_W = 38
        private const val PICK_W = 58
        private const val RESET_W = 52
    }
}
