package net.alpaka.addons.features.sessionrecap

import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.AlpakaStyle.ButtonKind
import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.client.gui.ModernGuiUtils
import net.alpaka.addons.features.market.Coins
import net.alpaka.addons.features.market.ItemIcons
import net.alpaka.addons.features.market.MarketIcons
import net.alpaka.addons.features.market.MarketInk
import net.alpaka.addons.features.notification.AlpakaNotifications
import net.alpaka.addons.features.slayer.SlayerType
import net.alpaka.addons.features.wheel.WheelMesh
import net.alpaka.addons.utils.MouseButtons
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The recap of a session: what it was spent on, what it made and what dropped, on one page, with
 * the arrows in the header stepping back through the sessions before it. A section with nothing in
 * it is left out, so a short evening of farming is a short page.
 *
 * [history], for the screenshot tour, stands in for the saved sessions.
 */
class SessionRecapScreen @JvmOverloads constructor(
    private val parent: Screen?,
    record: SessionRecord?,
    private val history: List<SessionRecord>? = null,
) : Screen(GuiFont.text("Session Recap")) {

    /** One part of the page, drawn at its place in the scrolling content. */
    private class Block(val height: Int, val draw: (x: Int, y: Int, w: Int) -> Unit)

    private var entries: List<SessionRecord> = emptyList()
    private var index = 0
    private var record: SessionRecord? = record

    private var blocks: List<Block> = emptyList()
    private var contentHeight = 0
    private var builtFor: SessionRecord? = null
    private var builtWidth = -1
    private var builtAtMs = 0L

    private var scrollY = 0.0
    private var targetScrollY = 0.0
    private var maxScrollY = 0.0
    private var lastFrameMs = System.currentTimeMillis()
    private var openTimeMs = 0L

    /** Set while drawing: whether the mouse is over the list, where it is, and what to say about it. */
    private var mouseX = 0
    private var mouseY = 0
    private var inList = false
    private var drawItems = true
    private var hoverText: String? = null

    private val fallbackIcon: ItemStack by lazy { ItemStack(Items.NETHER_STAR) }

    // ----------------------------------------------------------------- layout

    private class Frame(val winX: Int, val winY: Int, val winW: Int, val winH: Int,
                        val listX: Int, val listY: Int, val listW: Int, val listH: Int)

    private fun frame(): Frame {
        val winW = (this.width - MARGIN * 2).coerceIn(MIN_W, WIN_W)
        val winH = (this.height - MARGIN * 2).coerceIn(MIN_H, WIN_H)
        val winX = (this.width - winW) / 2
        val winY = maxOf(MARGIN / 2, (this.height - winH) / 2)
        val listX = winX + AlpakaStyle.PAD + 4
        val listY = winY + AlpakaStyle.HEADER_H + 2
        val listW = winW - 2 * (AlpakaStyle.PAD + 4)
        val listH = winY + winH - AlpakaStyle.PAD - listY
        return Frame(winX, winY, winW, winH, listX, listY, listW, listH)
    }

    private fun doneX(f: Frame) = f.winX + f.winW - HEADER_BTN_W - AlpakaStyle.PAD
    private fun newerX(f: Frame) = doneX(f) - 6 - CHEVRON
    private fun olderX(f: Frame) = newerX(f) - 2 - CHEVRON
    private fun chevronY(f: Frame) = f.winY + (AlpakaStyle.HEADER_H - CHEVRON) / 2

    private fun inside(x: Int, y: Int, w: Int, h: Int) = AlpakaStyle.inside(mouseX.toDouble(), mouseY.toDouble(), x, y, w, h)
    private fun hover(x: Int, y: Int, w: Int, h: Int) = inList && inside(x, y, w, h)

    private fun isLive(r: SessionRecord?) = r != null && r.endMs <= 0L

    override fun init() {
        if (openTimeMs == 0L) {
            openTimeMs = System.currentTimeMillis()
            loadEntries()
        }
    }

    private fun loadEntries() {
        val shown = record
        val list = ArrayList<SessionRecord>()
        if (history != null) list += history
        else {
            if (isLive(shown)) list += shown!!
            list += SessionStore.sessions()
        }
        if (shown != null && list.none { it === shown }) list.add(0, shown)
        entries = list
        index = entries.indexOfFirst { it === shown }.coerceAtLeast(0)
        show(entries.getOrNull(index))
    }

    private fun show(r: SessionRecord?) {
        record = r
        builtFor = null
        if (r != null && history == null && !isLive(r)) SessionRecorder.markSeen(r)
    }

    private fun step(by: Int) {
        val next = (index + by).coerceIn(0, max(0, entries.size - 1))
        if (next == index) return
        AlpakaStyle.click()
        index = next
        scrollY = 0.0
        targetScrollY = 0.0
        show(entries[index])
    }

    // -------------------------------------------------------------- rendering

    override fun extractBackground(graphics: GuiGraphicsExtractor) {
        val mouseX = graphics.mouseX()
        val mouseY = graphics.mouseY()
        val now = System.currentTimeMillis()
        val deltaSec = min(0.1f, (now - lastFrameMs) / 1000f)
        lastFrameMs = now
        this.mouseX = mouseX
        this.mouseY = mouseY
        hoverText = null

        AlpakaStyle.backdrop(graphics, this.width, this.height)
        val pushed = AlpakaStyle.beginOpen(graphics, openTimeMs, this.width, this.height)
        // Items only at whole pixels: not while the window pops open under a scaled pose.
        drawItems = !pushed

        val f = frame()
        val r = record
        AlpakaStyle.panel(graphics, f.winX, f.winY, f.winW, f.winH)
        val title = if (isLive(r)) "Session So Far" else "Session Recap"
        AlpakaStyle.header(graphics, this.font, title, f.winX, f.winY, f.winW)
        val cy = chevronY(f)
        val hasOlder = index < entries.size - 1
        val hasNewer = index > 0
        AlpakaStyle.chevronButton(graphics, olderX(f), cy, CHEVRON, true, inside(olderX(f), cy, CHEVRON, CHEVRON), hasOlder)
        AlpakaStyle.chevronButton(graphics, newerX(f), cy, CHEVRON, false, inside(newerX(f), cy, CHEVRON, CHEVRON), hasNewer)
        if (inside(olderX(f), cy, CHEVRON, CHEVRON) && hasOlder) hoverText = "Older Session"
        if (inside(newerX(f), cy, CHEVRON, CHEVRON) && hasNewer) hoverText = "Newer Session"
        val by = AlpakaStyle.headerButtonY(f.winY)
        AlpakaStyle.button(graphics, this.font, doneX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H, "Done",
            inside(doneX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H), ButtonKind.PRIMARY)

        // The session being played moves on: its figures are brought up to date once a second.
        if (isLive(r) && now - builtAtMs >= 1000L) {
            SessionRecorder.live()
            builtFor = null
        }
        if (builtFor !== r || builtWidth != f.listW) build(r, f.listW, now)
        maxScrollY = max(0.0, (contentHeight - f.listH).toDouble())
        targetScrollY = targetScrollY.coerceIn(0.0, maxScrollY)
        scrollY += (targetScrollY - scrollY) * min(1.0, deltaSec * 14.0)

        inList = inside(f.listX, f.listY, f.listW, f.listH)
        graphics.enableScissor(f.listX, f.listY, f.listX + f.listW, f.listY + f.listH)
        var y = f.listY - scrollY.roundToInt()
        for (block in blocks) {
            if (y + block.height >= f.listY && y <= f.listY + f.listH) {
                currentGraphics = graphics
                block.draw(f.listX, y, f.listW)
            }
            y += block.height
        }
        currentGraphics = null
        AlpakaStyle.scrollFades(graphics, f.listX, f.listY, f.listW, f.listH, scrollY > 0.5, scrollY < maxScrollY - 0.5)
        graphics.disableScissor()

        AlpakaStyle.endOpen(graphics, pushed)
        hoverText?.let { AlpakaStyle.tooltip(graphics, this.font, this.width, this.height, mouseX, mouseY, it) }
        AlpakaNotifications.renderOverScreen(graphics)
    }

    /** The graphics of the frame being drawn, for the blocks' drawing code. */
    private var currentGraphics: GuiGraphicsExtractor? = null
    private val g: GuiGraphicsExtractor get() = currentGraphics!!

    private fun text(s: String, x: Int, y: Int, color: Int) = g.text(this.font, GuiFont.text(s), x, y, color, false)
    private fun width(s: String) = GuiFont.width(this.font, s)
    private fun textRight(s: String, right: Int, y: Int, color: Int) = text(s, right - width(s), y, color)

    // ----------------------------------------------------------------- the page

    private fun build(r: SessionRecord?, w: Int, now: Long) {
        builtFor = r
        builtWidth = w
        builtAtMs = now
        val list = ArrayList<Block>()
        if (r == null) {
            list += Block(60) { x, y, bw ->
                val lines = listOf("No session recorded yet.",
                    "Play SkyBlock for at least five minutes; the recap opens when you leave.")
                lines.forEachIndexed { i, s -> text(s, x + (bw - width(s)) / 2, y + 20 + i * 12, if (i == 0) AlpakaStyle.TEXT_SOFT else AlpakaStyle.TEXT_MUTED) }
            }
        } else {
            val duration = r.durationMs(now)
            val before = if (history != null) RecapStats.previous(r, history) else RecapStats.previous(r, SessionStore.sessions())
            list += metaBlock(r)
            list += tilesBlock(r, duration, before)
            highlightsBlocks(r, duration, list)
            islandsBlocks(r, list)
            coinsBlocks(r, duration, list)
            skillsBlocks(r, list)
            dropsBlocks(r, w, list)
            combatBlocks(r, list)
            profitBlocks(r, list)
            list += Block(4) { _, _, _ -> }
        }
        blocks = list
        contentHeight = list.sumOf { it.height }
    }

    private fun section(label: String, list: MutableList<Block>) {
        list += Block(SECTION_H) { x, y, _ -> AlpakaStyle.groupLabel(g, this.font, label, x + 2, y + 8) }
    }

    private fun metaBlock(r: SessionRecord): Block {
        val zone = ZoneId.systemDefault()
        val start = Instant.ofEpochMilli(r.startMs).atZone(zone)
        val day = DAY.format(start)
        val from = CLOCK.format(start)
        val parts = ArrayList<String>()
        if (isLive(r)) parts += "Since $from"
        else parts += "$day · $from – ${CLOCK.format(Instant.ofEpochMilli(r.endMs).atZone(zone))}"
        r.profile?.let { parts += it }
        if (r.account.isNotEmpty()) parts += r.account
        val line = parts.joinToString(" · ")
        val position = if (entries.size > 1) "${index + 1} of ${entries.size}" else ""
        return Block(16) { x, y, w ->
            val right = x + w - 2
            val pw = if (position.isEmpty()) 0 else width(position) + 8
            text(AlpakaStyle.ellipsize(this.font, line, w - 4 - pw), x + 2, y + 4, AlpakaStyle.TEXT_SOFT)
            if (position.isNotEmpty()) textRight(position, right, y + 4, AlpakaStyle.TEXT_MUTED)
        }
    }

    /** One figure on a card: what it is, its value, a line under it, and a change against the last session. */
    private class Tile(val label: String, val value: String, val sub: String, val valueColor: Int,
                       val change: Double?, val changeNote: String?)

    private fun tilesBlock(r: SessionRecord, duration: Long, before: SessionRecord?): Block {
        val tiles = ArrayList<Tile>()
        val skyblock = RecapStats.skyblockMs(r)
        val outside = r.islands[SessionRecord.OUTSIDE] ?: 0L
        tiles += Tile("Time", RecapStats.duration(duration),
            if (outside >= 60_000L) "${RecapStats.duration(outside)} in lobbies" else "all on SkyBlock",
            AlpakaStyle.TEXT, null, null)

        // Rates over the time on SkyBlock: an hour in another game's lobby made nothing on SkyBlock.
        val hours = if (skyblock > 0L) skyblock else duration
        val compare = before?.let { "Per hour, against the session before:\n${DAY.format(Instant.ofEpochMilli(it.startMs).atZone(ZoneId.systemDefault()))}, ${RecapStats.duration(it.durationMs())}" }
        val net = r.coins.net
        if (net != 0.0 || r.coins.gained > 0.0) {
            val perHour = RecapStats.perHour(net, hours)
            val change = before?.let { RecapStats.change(perHour, RecapStats.perHour(it.coins.net, rateTime(it))) }
            tiles += Tile("Coins", signed(net), perHour?.let { "${signed(it)}/h" } ?: "in the purse",
                if (net >= 0) MarketInk.ink(UP) else MarketInk.ink(DOWN), change, compare)
        }
        val xp = RecapStats.totalXp(r)
        if (xp > 0.0) {
            val perHour = RecapStats.perHour(xp, hours)
            val change = before?.let { RecapStats.change(perHour, RecapStats.perHour(RecapStats.totalXp(it), rateTime(it))) }
            val top = r.skills.maxByOrNull { it.value }
            val share = top?.let { (it.value / xp * 100.0).roundToInt() } ?: 0
            tiles += Tile("Skill XP", Coins.compact(xp), if (top == null) "" else if (share < 100) "${top.key} $share%" else top.key,
                AlpakaStyle.TEXT, change, compare)
        }
        val drops = RecapStats.dropCount(r)
        if (drops > 0) {
            val worth = r.drops.sumOf { it.value ?: 0.0 }
            tiles += Tile("Rare Drops", drops.toString(), if (worth > 0) "worth ${Coins.compact(worth)}" else "this session",
                AlpakaStyle.TEXT, null, null)
        }
        return Block(TILE_H + 6) { x, y, w ->
            val n = tiles.size
            val tw = (w - TILE_GAP * (n - 1)) / n
            tiles.forEachIndexed { i, t ->
                val tx = x + i * (tw + TILE_GAP)
                val tWidth = if (i == n - 1) x + w - tx else tw
                ModernGuiUtils.drawRoundedRect(g, tx, y, tWidth, TILE_H, AlpakaStyle.CARD_RADIUS, AlpakaStyle.ROW)
                text(t.label, tx + 7, y + 6, AlpakaStyle.TEXT_MUTED)
                t.change?.let { c ->
                    val s = RecapStats.percent(c)
                    textRight(s, tx + tWidth - 7, y + 6, if (c >= 0.5) MarketInk.ink(UP) else if (c <= -0.5) MarketInk.ink(DOWN) else AlpakaStyle.TEXT_MUTED)
                    if (hover(tx, y, tWidth, TILE_H)) hoverText = t.changeNote
                }
                text(AlpakaStyle.ellipsize(this.font, t.value, tWidth - 14), tx + 7, y + 18, t.valueColor)
                text(AlpakaStyle.ellipsize(this.font, t.sub, tWidth - 14), tx + 7, y + 29, AlpakaStyle.TEXT_MUTED)
            }
        }
    }

    private fun rateTime(r: SessionRecord): Long = RecapStats.skyblockMs(r).takeIf { it > 0L } ?: r.durationMs()

    private fun highlightsBlocks(r: SessionRecord, duration: Long, list: MutableList<Block>) {
        val rows = ArrayList<Block>()
        RecapStats.bestHour(r, duration)?.let { (minute, made) ->
            val zone = ZoneId.systemDefault()
            val from = CLOCK.format(Instant.ofEpochMilli(r.startMs + minute * 60_000L).atZone(zone))
            val to = CLOCK.format(Instant.ofEpochMilli(r.startMs + (minute + 60) * 60_000L).atZone(zone))
            rows += highlight("Best Hour", "$from – $to", signed(made), MarketInk.ink(UP), null)
        }
        RecapStats.biggestDrop(r)?.let { d ->
            rows += highlight("Biggest Drop", d.name, d.price?.let { Coins.compact(it) } ?: d.tier.lowercase(Locale.ROOT)
                .split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Locale.ROOT) } },
                AlpakaStyle.TEXT_SOFT, d)
        }
        if (rows.size < 2) RecapStats.fastestRun(r)?.let { run ->
            rows += highlight("Fastest Run", "${floorName(run.floor)}${if (run.grade.isNotEmpty()) " · ${run.grade}" else ""}",
                RecapStats.runTime(run.seconds ?: 0), AlpakaStyle.TEXT_SOFT, null)
        }
        if (rows.isEmpty()) return
        section("Highlights", list)
        list += rows
    }

    private fun highlight(label: String, what: String, value: String, valueColor: Int, drop: SessionRecord.Drop?): Block =
        Block(HIGHLIGHT_H + 3) { x, y, w ->
            ModernGuiUtils.drawRoundedRect(g, x, y, w, HIGHLIGHT_H, AlpakaStyle.CARD_RADIUS, AlpakaStyle.ROW)
            ModernGuiUtils.drawRect(g, x + 7, y + (HIGHLIGHT_H - 4) / 2, 4, 4, AlpakaStyle.accent())
            text(label, x + 16, y + (HIGHLIGHT_H - 8) / 2, AlpakaStyle.TEXT_MUTED)
            var tx = x + 16 + LABEL_W
            if (drop != null) {
                icon(drop, tx, y + (HIGHLIGHT_H - 16) / 2)
                tx += 20
            }
            val vw = width(value)
            val nameColor = if (drop != null && drop.color >= 0) MarketInk.ink(0xFF000000.toInt() or drop.color) else AlpakaStyle.TEXT
            text(AlpakaStyle.ellipsize(this.font, what, x + w - 10 - vw - 8 - tx), tx, y + (HIGHLIGHT_H - 8) / 2, nameColor)
            textRight(value, x + w - 8, y + (HIGHLIGHT_H - 8) / 2, valueColor)
        }

    private fun islandsBlocks(r: SessionRecord, list: MutableList<Block>) {
        val shares = RecapStats.islandShares(r)
        val total = shares.sumOf { it.second }
        if (total < 60_000L || shares.isEmpty()) return
        section("Islands", list)
        list += Block(BAR_H + 6) { x, y, w ->
            var acc = 0L
            var left = x
            for ((island, ms) in shares) {
                acc += ms
                val right = x + (w * acc / total).toInt()
                if (right > left) {
                    ModernGuiUtils.drawRect(g, left, y, right - left, BAR_H, islandColor(island))
                    if (hover(left, y, right - left, BAR_H)) {
                        hoverText = "$island · ${RecapStats.duration(ms)} (${(ms * 100.0 / total).roundToInt()}%)"
                    }
                }
                left = right
            }
        }
        // The legend, as many to a line as fit.
        val lines = ArrayList<List<Pair<String, Long>>>()
        var line = ArrayList<Pair<String, Long>>()
        var used = 0
        val avail = max(100, builtWidth - 4)
        for (entry in shares) {
            val ew = width(legendText(entry)) + 14
            if (line.isNotEmpty() && used + ew > avail) {
                lines += line
                line = ArrayList()
                used = 0
            }
            line += entry
            used += ew
        }
        if (line.isNotEmpty()) lines += line
        for (entries in lines) {
            list += Block(12) { x, y, _ ->
                var lx = x + 2
                for (entry in entries) {
                    ModernGuiUtils.drawRect(g, lx, y + 2, 5, 5, islandColor(entry.first))
                    val s = legendText(entry)
                    text(s, lx + 8, y, AlpakaStyle.TEXT_SOFT)
                    lx += width(s) + 14
                }
            }
        }
    }

    private fun legendText(entry: Pair<String, Long>) = "${entry.first} ${RecapStats.duration(entry.second)}"

    private fun coinsBlocks(r: SessionRecord, duration: Long, list: MutableList<Block>) {
        val c = r.coins
        if (c.gained <= 0.0 && c.lost <= 0.0 && c.deposited <= 0.0 && c.withdrawn <= 0.0) return
        section("Coins", list)
        val minutes = max(1, (duration / 60_000L).toInt())
        val points = ArrayList<SessionRecord.CoinPoint>()
        points += SessionRecord.CoinPoint().also { it.minute = 0; it.net = 0.0 }
        r.coinTimeline.sortedBy { it.minute }.forEach { if (it.minute in 0..minutes) points += it }
        points += SessionRecord.CoinPoint().also { it.minute = minutes; it.net = c.net }
        if (r.coinTimeline.isNotEmpty() && minutes >= 2) {
            list += Block(CHART_H + 6) { x, y, w -> coinChart(r, points, minutes, x, y, w, CHART_H) }
        }
        val summary = "Earned ${signed(c.gained)}  ·  Spent ${signed(-c.lost)}  ·  Net ${signed(c.net)}"
        list += Block(12) { x, y, w -> text(AlpakaStyle.ellipsize(this.font, summary, w - 4), x + 2, y + 1, AlpakaStyle.TEXT_SOFT) }
        if (c.deposited > 0.0 || c.withdrawn > 0.0) {
            val bank = ArrayList<String>()
            if (c.deposited > 0.0) bank += "${Coins.compact(c.deposited)} deposited"
            if (c.withdrawn > 0.0) bank += "${Coins.compact(c.withdrawn)} withdrawn"
            val note = "Bank: ${bank.joinToString(", ")} (not counted)"
            list += Block(12) { x, y, w -> text(AlpakaStyle.ellipsize(this.font, note, w - 4), x + 2, y + 1, AlpakaStyle.TEXT_MUTED) }
        }
    }

    /** The net coins over the session: an area under a line, green above nothing made and red below. */
    private fun coinChart(r: SessionRecord, points: List<SessionRecord.CoinPoint>, minutes: Int, x: Int, y: Int, w: Int, h: Int) {
        ModernGuiUtils.drawRoundedRect(g, x, y, w, h, AlpakaStyle.CARD_RADIUS, AlpakaStyle.ROW)
        val px = x + 6
        val pw = w - 12
        val py = y + 6
        val ph = h - 12
        var lo = 0.0
        var hi = 0.0
        for (p in points) {
            lo = min(lo, p.net)
            hi = max(hi, p.net)
        }
        if (hi - lo < 1.0) hi = lo + 1.0
        fun xOf(minute: Int) = px + minute * pw / minutes.toFloat()
        fun yOf(v: Double) = (py + (hi - v) / (hi - lo) * ph).toFloat()
        val zero = yOf(0.0)
        if (lo < 0.0) ModernGuiUtils.drawRect(g, px, zero.roundToInt(), pw, 1, AlpakaStyle.DIVIDER)
        val color = MarketInk.ink(if (r.coins.net >= 0) UP else DOWN)
        val fill = MarketIcons.fade(color, 0.16f)
        val mesh = WheelMesh(1f / guiScale())
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            val ax = xOf(a.minute)
            val bx = xOf(b.minute)
            // The net holds until the next point: a step, as the purse changes at once.
            val ay = yOf(a.net)
            val by = yOf(b.net)
            if (bx > ax) mesh.quad(ax, ay, fill, ax, zero, fill, bx, zero, fill, bx, ay, fill)
            line(mesh, ax, ay, bx, ay, 1.1f, color)
            if (by != ay) line(mesh, bx, ay, bx, by, 1.1f, color)
        }
        mesh.submit(g)
        if (hover(px, y, pw, h)) {
            val minute = ((mouseX - px) * minutes / pw.toFloat()).roundToInt().coerceIn(0, minutes)
            val net = points.lastOrNull { it.minute <= minute }?.net ?: 0.0
            ModernGuiUtils.drawRect(g, xOf(minute).roundToInt(), py, 1, ph, AlpakaStyle.DIVIDER)
            val at = CLOCK.format(Instant.ofEpochMilli(r.startMs + minute * 60_000L).atZone(ZoneId.systemDefault()))
            hoverText = "$at · Net ${signed(net)}"
        }
    }

    private fun skillsBlocks(r: SessionRecord, list: MutableList<Block>) {
        val skills = r.skills.entries.filter { it.value > 0.0 }.sortedByDescending { it.value }
        if (skills.isEmpty() && r.levelUps.isEmpty()) return
        section("Skill XP", list)
        val top = skills.firstOrNull()?.value ?: 1.0
        val nameW = skills.maxOfOrNull { width(it.key) } ?: 0
        for ((skill, xp) in skills) {
            val up = r.levelUps[skill]
            val approximate = skill in r.approximateSkills
            val value = (if (approximate) "~" else "+") + Coins.compact(xp)
            list += Block(SKILL_H) { x, y, w ->
                text(skill, x + 2, y + 2, AlpakaStyle.TEXT_SOFT)
                val barX = x + 2 + nameW + 10
                val valueW = 46
                val upText = up?.let { "${it.from} → ${it.to}" } ?: ""
                val upW = if (up != null) width(upText) + 8 else 0
                val barW = max(10, x + w - valueW - upW - barX)
                ModernGuiUtils.drawRoundedRect(g, barX, y + 4, barW, 4, 2, AlpakaStyle.ROW)
                val filled = max(2, (barW * (xp / top)).roundToInt())
                ModernGuiUtils.drawRoundedRect(g, barX, y + 4, filled, 4, 2, skillColor(skill))
                if (up != null) text(upText, barX + barW + 6, y + 2, AlpakaStyle.accent())
                textRight(value, x + w - 2, y + 2, AlpakaStyle.TEXT)
                if (hover(x, y, w, SKILL_H)) {
                    hoverText = buildString {
                        append("$skill: ${Coins.full(xp)} XP")
                        if (up != null) append("\nLevel ${up.from} to ${up.to}")
                        if (approximate) append("\nAt least this much: the action bar showed only a percentage.")
                    }
                }
            }
        }
        // A level up in a skill the action bar never showed, such as one levelled by a reward.
        for ((skill, up) in r.levelUps) {
            if (skills.any { it.key == skill }) continue
            list += Block(SKILL_H) { x, y, w ->
                text(skill, x + 2, y + 2, AlpakaStyle.TEXT_SOFT)
                textRight("${up.from} → ${up.to}", x + w - 2, y + 2, AlpakaStyle.accent())
            }
        }
    }

    private fun dropsBlocks(r: SessionRecord, w: Int, list: MutableList<Block>) {
        val drops = RecapStats.sortedDrops(r)
        if (drops.isEmpty()) return
        section("Rare Drops", list)
        val columns = if (w >= 300) 2 else 1
        for (rowStart in drops.indices step columns) {
            val row = drops.subList(rowStart, min(drops.size, rowStart + columns))
            list += Block(DROP_H + 3) { x, y, bw ->
                val cw = (bw - DROP_GAP * (columns - 1)) / columns
                row.forEachIndexed { i, d ->
                    val cx = x + i * (cw + DROP_GAP)
                    ModernGuiUtils.drawRoundedRect(g, cx, y, cw, DROP_H, AlpakaStyle.CARD_RADIUS, AlpakaStyle.ROW)
                    icon(d, cx + 3, y + (DROP_H - 16) / 2)
                    val price = d.value?.let { Coins.compact(it) } ?: ""
                    val count = if (d.count > 1) " ×${d.count}" else ""
                    val pw = if (price.isEmpty()) 0 else width(price) + 6
                    val nameX = cx + 24
                    val nameMax = cx + cw - 6 - pw - width(count) - nameX
                    val name = AlpakaStyle.ellipsize(this.font, d.name, nameMax)
                    val color = if (d.color >= 0) MarketInk.ink(0xFF000000.toInt() or d.color) else AlpakaStyle.TEXT
                    val ty = y + (DROP_H - 8) / 2
                    text(name, nameX, ty, color)
                    if (count.isNotEmpty()) text(count, nameX + width(name), ty, AlpakaStyle.TEXT_MUTED)
                    if (price.isNotEmpty()) textRight(price, cx + cw - 6, ty, AlpakaStyle.TEXT_SOFT)
                    if (hover(cx, y, cw, DROP_H)) {
                        hoverText = buildString {
                            append(d.name)
                            if (d.count > 1) append(" ×${d.count}")
                            if (d.tier.isNotEmpty()) append("\n${d.tier.lowercase(Locale.ROOT).split(' ').joinToString(" ") { s -> s.replaceFirstChar { it.titlecase(Locale.ROOT) } }}")
                            d.price?.let { append("\n${Coins.full(it.roundToInt().toDouble())} coins each") }
                            val at = Instant.ofEpochMilli(r.startMs + d.minute * 60_000L).atZone(ZoneId.systemDefault())
                            append("\nFirst at ${CLOCK.format(at)}")
                        }
                    }
                }
            }
        }
    }

    private fun combatBlocks(r: SessionRecord, list: MutableList<Block>) {
        val rows = ArrayList<Pair<String, String>>()
        for ((key, kills) in r.slayer.entries.sortedByDescending { it.value }) {
            val (typeName, tierText) = key.split(':').let { it[0] to it.getOrElse(1) { "0" } }
            val type = runCatching { SlayerType.valueOf(typeName) }.getOrNull() ?: continue
            val tier = tierText.toIntOrNull() ?: 0
            val boss = type.bossNames.firstOrNull() ?: type.display
            rows += (if (tier in 1..5) "$boss ${ROMAN[tier]}" else boss) to "$kills ${if (kills == 1) "Kill" else "Kills"}"
        }
        for ((floor, runs) in r.dungeons.groupBy { it.floor }.entries.sortedByDescending { it.value.size }) {
            val parts = ArrayList<String>()
            parts += "${runs.size} ${if (runs.size == 1) "Run" else "Runs"}"
            runs.maxByOrNull { it.score }?.takeIf { it.grade.isNotEmpty() }?.let { parts += "Best ${it.grade}" }
            runs.mapNotNull { it.seconds }.minOrNull()?.let { parts += RecapStats.runTime(it) }
            rows += floorName(floor) to parts.joinToString(" · ")
        }
        for ((tier, runs) in r.kuudra.entries.sortedByDescending { it.value }) {
            val t = tier.toIntOrNull() ?: 0
            val name = KUUDRA_TIERS.getOrNull(t)?.let { "Kuudra, $it" } ?: "Kuudra"
            rows += name to "$runs ${if (runs == 1) "Run" else "Runs"}"
        }
        if (rows.isEmpty()) return
        section("Slayer and Dungeons", list)
        for ((name, value) in rows) {
            list += Block(SKILL_H) { x, y, w ->
                val vw = width(value)
                text(AlpakaStyle.ellipsize(this.font, name, w - vw - 12), x + 2, y + 2, AlpakaStyle.TEXT_SOFT)
                textRight(value, x + w - 2, y + 2, AlpakaStyle.TEXT)
            }
        }
    }

    private fun profitBlocks(r: SessionRecord, list: MutableList<Block>) {
        val rows = r.profit.entries.filter { it.value != 0.0 }.sortedByDescending { it.value }
        if (rows.isEmpty()) return
        section("Profit by Activity", list)
        for ((activity, coins) in rows) {
            list += Block(SKILL_H) { x, y, w ->
                text(AlpakaStyle.ellipsize(this.font, activity, w - 60), x + 2, y + 2, AlpakaStyle.TEXT_SOFT)
                textRight(signed(coins), x + w - 2, y + 2, MarketInk.ink(if (coins >= 0) UP else DOWN))
            }
        }
    }

    /** A drop's item at 16 pixels, or a stand-in while its look is unknown or items cannot be built yet. */
    private fun icon(d: SessionRecord.Drop, x: Int, y: Int) {
        if (!drawItems) return
        if (!Items.STONE.builtInRegistryHolder().areComponentsBound()) {
            ModernGuiUtils.drawRoundedRect(g, x + 2, y + 2, 12, 12, 3, AlpakaStyle.ROW_SELECTED)
            return
        }
        val stack = ItemIcons.forItem(d.id, d.name)
        g.item(if (stack.isEmpty) fallbackIcon else stack, x, y)
    }

    // ----------------------------------------------------------------- input

    override fun mouseClicked(event: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (event.button() != MouseButtons.LEFT) return super.mouseClicked(event, isDoubleClick)
        mouseX = event.x().toInt()
        mouseY = event.y().toInt()
        val f = frame()
        val by = AlpakaStyle.headerButtonY(f.winY)
        if (inside(doneX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click()
            onClose()
            return true
        }
        val cy = chevronY(f)
        if (inside(olderX(f), cy, CHEVRON, CHEVRON)) {
            step(1)
            return true
        }
        if (inside(newerX(f), cy, CHEVRON, CHEVRON)) {
            step(-1)
            return true
        }
        return super.mouseClicked(event, isDoubleClick)
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        when (event.key()) {
            InputConstants.KEY_LEFT -> { step(1); return true }
            InputConstants.KEY_RIGHT -> { step(-1); return true }
        }
        return super.keyPressed(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY == 0.0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        targetScrollY = (targetScrollY - scrollY * 24.0).coerceIn(0.0, maxScrollY)
        return true
    }

    override fun onClose() {
        this.minecraft?.gui?.setScreen(this.parent)
    }

    /** For the screenshot tour: the page scrolled by [pixels] at once. */
    fun devScroll(pixels: Int): SessionRecapScreen {
        targetScrollY = pixels.toDouble()
        scrollY = pixels.toDouble()
        return this
    }

    companion object {
        private const val WIN_W = 400
        private const val WIN_H = 300
        private const val MIN_W = 300
        private const val MIN_H = 180
        private const val MARGIN = 8
        private const val HEADER_BTN_W = 44
        private const val CHEVRON = 16

        private const val SECTION_H = 19
        private const val TILE_H = 40
        private const val TILE_GAP = 5
        private const val HIGHLIGHT_H = 20
        private const val LABEL_W = 70
        private const val BAR_H = 8
        private const val CHART_H = 54
        private const val SKILL_H = 12
        private const val DROP_H = 20
        private const val DROP_GAP = 4

        private const val UP = 0xFF5BE38A.toInt()
        private const val DOWN = 0xFFFF6B6B.toInt()

        private val CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
        private val DAY = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)
        private val ROMAN = arrayOf("", "I", "II", "III", "IV", "V")
        private val KUUDRA_TIERS = listOf("", "Basic", "Hot", "Burning", "Fiery", "Infernal")

        /** Each island in a color of its own, so the bar and its legend can be told apart. */
        private val ISLAND_COLORS = mapOf(
            "Private Island" to 0xFF8BC4FF, "Garden" to 0xFF6BD68A, "Hub" to 0xFFF2C14E,
            "Dark Auction" to 0xFF9C7BD8, "The Farming Islands" to 0xFFC9D66B, "The Park" to 0xFF4FAE6B,
            "Moonglade Marsh" to 0xFF5FC9B8, "Torrhus Canyon" to 0xFFD4935A, "Spider's Den" to 0xFFB0573F,
            "The End" to 0xFFB57BE8, "Crimson Isle" to 0xFFE0614F, "Gold Mine" to 0xFFE8C35A,
            "Deep Caverns" to 0xFF7E9BB8, "Dwarven Mines" to 0xFF6FA8DC, "Crystal Hollows" to 0xFFE07BC2,
            "Mineshaft" to 0xFF8FB3D9, "Backwater Bayou" to 0xFF5AA0A8, "Lotus Atoll" to 0xFF7FD1E0,
            "Jerry's Workshop" to 0xFFBFE3F2, "Dungeon Hub" to 0xFFB8A27A, "Catacombs" to 0xFFD9785A,
            "Kuudra" to 0xFFF08A3C, "The Rift" to 0xFFC56BD6, "Critter Safari" to 0xFF9CC26B,
        ).mapValues { it.value.toInt() }
        private val PALETTE = intArrayOf(0xFF7AA2F7.toInt(), 0xFFE0AF68.toInt(), 0xFF9ECE6A.toInt(),
            0xFFBB9AF7.toInt(), 0xFF7DCFFF.toInt(), 0xFFF7768E.toInt())

        private val SKILL_COLORS = mapOf(
            "Farming" to 0xFFE8D45A, "Mining" to 0xFF8FB3D9, "Combat" to 0xFFE0614F, "Foraging" to 0xFF4FAE6B,
            "Fishing" to 0xFF5AA0D8, "Enchanting" to 0xFFB57BE8, "Alchemy" to 0xFFD9785A, "Carpentry" to 0xFFC49A6C,
            "Runecrafting" to 0xFFE07BC2, "Social" to 0xFF7FD1E0, "Taming" to 0xFFF2C14E, "Hunting" to 0xFF9CC26B,
            "Catacombs" to 0xFFB8A27A,
        ).mapValues { it.value.toInt() }

        private fun islandColor(island: String): Int = when (island) {
            SessionRecord.OUTSIDE -> 0xFF5A5A5A.toInt()
            RecapStats.OTHER, SessionRecorder.UNKNOWN_ISLAND -> 0xFF8A8A8A.toInt()
            else -> ISLAND_COLORS[island] ?: PALETTE[(island.hashCode() and 0x7FFFFFFF) % PALETTE.size]
        }.let { MarketInk.ink(it) }

        private fun skillColor(skill: String): Int = MarketInk.ink(SKILL_COLORS[skill] ?: AlpakaStyle.accent())

        /** "Catacombs Floor 7", "Catacombs Master Mode 7", "Catacombs Entrance": a floor as the recap names it. */
        fun floorName(floor: String): String = when {
            floor == "E" || floor == "F0" -> "Catacombs Entrance"
            floor.startsWith("F") -> "Catacombs Floor ${floor.substring(1)}"
            floor.startsWith("M") -> "Catacombs Master Mode ${floor.substring(1)}"
            else -> "Catacombs"
        }

        /** Coins with their sign: "+1.2M", "-300k", "0". */
        fun signed(v: Double): String = when {
            abs(v) < 0.5 -> "0"
            v > 0 -> "+${Coins.compact(v)}"
            else -> Coins.compact(v)
        }

        private fun guiScale(): Int = max(1, Minecraft.getInstance().window.guiScale.toInt())

        private fun line(mesh: WheelMesh, xa: Float, ya: Float, xb: Float, yb: Float, width: Float, color: Int) {
            val dx = xb - xa
            val dy = yb - ya
            val len = kotlin.math.sqrt(dx * dx + dy * dy)
            if (len == 0f) return
            val nx = -dy / len * width / 2
            val ny = dx / len * width / 2
            mesh.convexPolygon(floatArrayOf(xa + nx, ya + ny, xb + nx, yb + ny, xb - nx, yb - ny, xa - nx, ya - ny), color)
        }
    }
}
