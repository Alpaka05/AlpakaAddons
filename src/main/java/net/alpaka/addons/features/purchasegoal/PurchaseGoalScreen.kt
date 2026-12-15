package net.alpaka.addons.features.purchasegoal

import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.AlpakaConfirmScreen
import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.AlpakaStyle.ButtonKind
import net.alpaka.addons.client.gui.EditableText
import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.client.gui.ModernGuiUtils
import net.alpaka.addons.client.gui.NoticeHost
import net.alpaka.addons.client.gui.TakesTypedText
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.itemvalue.ItemPrices
import net.alpaka.addons.features.market.Coins
import net.alpaka.addons.features.market.ItemIcons
import net.alpaka.addons.features.market.ItemNames
import net.alpaka.addons.features.market.MarketKind
import net.alpaka.addons.features.market.SearchSuggestions
import net.alpaka.addons.features.notification.AlpakaNotifications
import net.alpaka.addons.utils.MouseButtons
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * The Purchase Goals menu: every goal with its progress, the one on the HUD marked, and a search
 * for a new one, an item by name or id, or an amount of coins. Drawn with [AlpakaStyle], like the
 * Waypoints menu; a goal is deleted only after [AlpakaConfirmScreen] asked.
 */
class PurchaseGoalScreen(private val parent: Screen?) : Screen(GuiFont.text("Purchase Goals")), NoticeHost, TakesTypedText {

    private enum class Kind { WALLET, SECTION, HINT, GOAL, ADD, SEARCH, RESULT }

    private class Row(val kind: Kind, val index: Int, val y: Int, val height: Int, val text: String = "")

    /** Something the search offers: an amount of coins, or an item with its price as last seen. */
    private class Result(val id: String?, val name: String, val coins: Double, val price: Double?, val market: MarketKind?)

    /** Whether the search for a new goal is shown instead of the list. */
    private var adding = false
    private val search = EditableText(64).filter { it >= 32 && it != 127 && it != '§'.code }
    private var results: List<Result> = emptyList()
    private var resultsQuery: String? = null
    private var resultsPrices = -1
    /** The two lists [nameIds] was built from, compared by identity: each is a new map when it changes. */
    private var hypixelNames: Map<String, String>? = null
    private var coflNames: Map<String, String>? = null
    /** The result Enter picks, moved with the arrow keys. */
    private var selected = 0

    private var scrollY = 0.0
    private var targetScrollY = 0.0
    private var maxScrollY = 0.0
    private var lastFrameMs = System.currentTimeMillis()
    private var openTimeMs = 0L
    private var caretFrom = 0L

    private var rows: List<Row> = emptyList()
    private var contentHeight = 0
    private var nugget: ItemStack? = null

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

    private fun buildRows() {
        val list = ArrayList<Row>()
        var y = 2
        fun add(kind: Kind, index: Int, h: Int, text: String = "") {
            list.add(Row(kind, index, y, h, text))
            y += h
        }
        if (!adding) {
            add(Kind.WALLET, 0, WALLET_H)
            y += SECTION_GAP
            add(Kind.SECTION, 0, SECTION_H, "Goals")
            val goals = PurchaseGoalStore.goals
            if (goals.isEmpty()) {
                add(Kind.HINT, 0, HINT_H, "No goals yet. Add an item or an amount of coins to save up for;")
                add(Kind.HINT, 1, HINT_H + 4, "the one you click is shown on the HUD.")
            }
            for (i in goals.indices) { add(Kind.GOAL, i, GOAL_H); y += ITEM_GAP }
            add(Kind.ADD, 0, ITEM_H)
        } else {
            add(Kind.SEARCH, 0, ITEM_H)
            y += ITEM_GAP
            for (hint in searchHints()) add(Kind.HINT, 0, HINT_H, hint)
            if (results.isNotEmpty()) y += 2
            for (i in results.indices) { add(Kind.RESULT, i, RESULT_H); y += RESULT_GAP }
        }
        y += 4
        rows = list
        contentHeight = y
    }

    private fun searchHints(): List<String> {
        val hints = ArrayList<String>()
        val query = search.text.trim()
        if (query.isEmpty()) {
            hints.add("Type an item's name or ID, or an amount of coins like 500m.")
        }
        if (!AlpakaConfig.instance.allowApiCalls) {
            hints.add("Network Features are off: no item list and no prices,")
            hints.add("so only an amount of coins can be a goal.")
        } else if (names().isEmpty()) {
            hints.add(if (ItemNames.failed() && !ItemIcons.loading()) "The item list could not be loaded." else "Loading the item list...")
        } else if (query.isNotEmpty() && results.isEmpty()) {
            hints.add("No item is called that.")
        }
        return hints
    }

    private fun delX(rowX: Int, rowW: Int) = rowX + rowW - SMALL_BTN - 4
    private fun rightBtnX(f: Frame) = f.winX + f.winW - HEADER_BTN_W - AlpakaStyle.PAD
    private fun headerBtnY(f: Frame) = AlpakaStyle.headerButtonY(f.winY)
    private fun inside(mx: Int, my: Int, x: Int, y: Int, w: Int, h: Int) = AlpakaStyle.inside(mx.toDouble(), my.toDouble(), x, y, w, h)

    // -------------------------------------------------------------- rendering

    override fun init() {
        if (openTimeMs == 0L) openTimeMs = System.currentTimeMillis()
        if (AlpakaConfig.instance.allowApiCalls) {
            ItemPrices.refresh()
            ItemNames.refresh()
        }
    }

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        val now = System.currentTimeMillis()
        val deltaSec = min(0.1f, (now - lastFrameMs) / 1000f)
        lastFrameMs = now

        AlpakaStyle.backdrop(graphics, this.width, this.height)
        val pushed = AlpakaStyle.beginOpen(graphics, openTimeMs, this.width, this.height)
        val f = frame()
        AlpakaStyle.panel(graphics, f.winX, f.winY, f.winW, f.winH)
        AlpakaStyle.header(graphics, this.font, if (adding) "New Goal" else "Purchase Goals", f.winX, f.winY, f.winW)
        val by = headerBtnY(f)
        AlpakaStyle.button(graphics, this.font, rightBtnX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H, if (adding) "Back" else "Done",
            inside(mouseX, mouseY, rightBtnX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H), ButtonKind.PRIMARY)

        if (adding) updateResults()
        buildRows()
        maxScrollY = max(0.0, (contentHeight - f.listH).toDouble())
        targetScrollY = targetScrollY.coerceIn(0.0, maxScrollY)
        scrollY += (targetScrollY - scrollY) * min(1.0, deltaSec * 14.0)

        val inList = inside(mouseX, mouseY, f.listX, f.listY, f.listW, f.listH)
        graphics.enableScissor(f.listX, f.listY, f.listX + f.listW, f.listY + f.listH)
        val rowX = f.listX
        val rowW = f.listW
        for (row in rows) {
            val y = f.listY + row.y - scrollY.toInt()
            if (y + row.height < f.listY || y > f.listY + f.listH) continue
            val hovered = inList && inside(mouseX, mouseY, rowX, y, rowW, row.height)
            when (row.kind) {
                Kind.WALLET -> drawWallet(graphics, rowX, y, rowW, row.height, now)
                Kind.SECTION -> AlpakaStyle.groupLabel(graphics, this.font, row.text, rowX + 4, y + 8)
                Kind.HINT -> graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, row.text, rowW - 8)),
                    rowX + 4, y + 3, AlpakaStyle.TEXT_SOFT, false)
                Kind.GOAL -> drawGoal(graphics, row, rowX, y, rowW, mouseX, mouseY, inList, hovered, now)
                Kind.ADD -> addButton(graphics, rowX, y, rowW, row.height, "New Goal", hovered)
                Kind.SEARCH -> AlpakaStyle.textField(graphics, this.font, rowX, y + (row.height - FIELD_H) / 2, rowW, FIELD_H,
                    search, null, "Item name, ID or amount", true, hovered, caretFrom)
                Kind.RESULT -> drawResult(graphics, row, rowX, y, rowW, hovered)
            }
        }
        AlpakaStyle.scrollFades(graphics, f.listX, f.listY, f.listW, f.listH, scrollY > 0.5, scrollY < maxScrollY - 0.5)
        graphics.disableScissor()

        AlpakaStyle.endOpen(graphics, pushed)
        AlpakaNotifications.renderOverScreen(graphics)
    }

    private fun addButton(graphics: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, label: String, hovered: Boolean) {
        val accent = ModernGuiUtils.getAccentColor()
        ModernGuiUtils.drawRoundedOutline(graphics, x, y, w, h, AlpakaStyle.CARD_RADIUS, if (hovered) accent else AlpakaStyle.DIVIDER)
        val color = if (hovered) accent else AlpakaStyle.TEXT_MUTED
        val lw = GuiFont.width(this.font, label)
        val cx = x + w / 2
        AlpakaStyle.plus(graphics, (cx - lw / 2 - 6).toFloat(), y + h / 2f, 3f, color)
        graphics.text(this.font, GuiFont.text(label), cx - lw / 2 + 2, y + (h - 8) / 2, color, false)
    }

    /** What the goals are measured against: the purse, the bank and the pace, as last seen. */
    private fun drawWallet(graphics: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, now: Long) {
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, AlpakaStyle.CARD_RADIUS, AlpakaStyle.ROW)
        val wallet = PurchaseGoalFeature.wallet()
        val purse = wallet?.purseOrLast()
        val countBank = AlpakaConfig.instance.purchaseGoalCountBank
        val bank = if (countBank) wallet?.bank() else null
        val first = when {
            purse == null -> "Your purse is read from the scoreboard on SkyBlock."
            !countBank -> "Purse ${Coins.compact(purse)}"
            bank == null -> "Purse ${Coins.compact(purse)} · Bank not seen yet"
            else -> "Purse ${Coins.compact(purse)} · Bank ${Coins.compact(bank)} · ${Coins.compact(purse + bank)} in all"
        }
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, first, w - 12)), x + 6, y + 5, AlpakaStyle.TEXT, false)

        val parts = ArrayList<String>()
        if (countBank) {
            when {
                wallet == null -> {}
                wallet.bankLive(now) -> parts.add("Bank from the tab list")
                bank == null -> parts.add("Open the bank or show the tab list once")
                else -> parts.add("Bank seen ${GoalText.ago(now - wallet.bankSeenAt())}")
            }
        }
        when (val e = wallet?.estimate(now)) {
            null -> {}
            is Earnings.Estimate.Collecting ->
                parts.add("Pace: collecting data (${e.playedMs / 60_000} of ${Earnings.MIN_PLAY_MS / 60_000} min played)")
            Earnings.Estimate.NoGain -> parts.add("No gain over your last ${GoalText.duration(Earnings.WINDOW_MS)} of play")
            is Earnings.Estimate.Pace -> parts.add("${Coins.compact(e.coinsPerHour)} an hour over ${GoalText.duration(e.playedMs)} of play")
        }
        if (parts.isNotEmpty()) {
            graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, parts.joinToString(" · "), w - 12)),
                x + 6, y + 17, AlpakaStyle.TEXT_MUTED, false)
        }
    }

    private fun drawGoal(graphics: GuiGraphicsExtractor, row: Row, x: Int, y: Int, w: Int, mouseX: Int, mouseY: Int,
                         inList: Boolean, hovered: Boolean, now: Long) {
        val goal = PurchaseGoalStore.goals.getOrNull(row.index) ?: return
        val active = goal.id == PurchaseGoalStore.activeId
        val accent = ModernGuiUtils.getAccentColor()
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, row.height, AlpakaStyle.CARD_RADIUS,
            if (hovered) AlpakaStyle.ROW_HOVER else AlpakaStyle.ROW)
        // The goal on the HUD: a dot and its name in the accent, as the config's sidebar marks its page.
        if (active) ModernGuiUtils.drawRoundedRect(graphics, x + 6, y + row.height / 2 - 2, 4, 4, 2, accent)
        else ModernGuiUtils.drawRoundedOutline(graphics, x + 6, y + row.height / 2 - 2, 4, 4, 2, AlpakaStyle.DIVIDER)

        val icon = icon(goal)
        if (!icon.isEmpty) graphics.item(icon, x + ICON_X, y + (row.height - 16) / 2)

        val status = PurchaseGoalFeature.status(goal, now)
        val textX = x + TEXT_X
        val right = delX(x, w) - 6

        // Right of the name: the price's change since the goal was set.
        val change = goal.priceChange()?.takeIf { kotlin.math.abs(it) >= GoalText.STEADY }
        val changeText = change?.let { (if (it > 0) "Up " else "Down ") + GoalText.percent(it) }
        val changeW = changeText?.let { GuiFont.width(this.font, it) + 6 } ?: 0
        val name = AlpakaStyle.ellipsize(this.font, goal.name, right - textX - changeW)
        graphics.text(this.font, GuiFont.text(name), textX, y + 5, if (active) accent else AlpakaStyle.TEXT, false)
        if (changeText != null) {
            graphics.text(this.font, GuiFont.text(changeText), right - GuiFont.width(this.font, changeText), y + 5,
                if (change > 0) AlpakaStyle.DANGER else GOOD, false)
        }

        val detail = when {
            status.target <= 0.0 -> if (AlpakaConfig.instance.allowApiCalls) "No price yet" else "No price: Network Features are off"
            status.coins == null -> "Costs ${Coins.compact(status.target)}"
            status.inReach -> "${Coins.compact(status.target)} · You can afford it"
            else -> "${Coins.compact(status.coins)} of ${Coins.compact(status.target)} · ${Coins.compact(status.remaining)} to go"
        }
        val where = when {
            !goal.isItem -> "Coins"
            goal.market == MarketKind.BAZAAR.name -> MarketKind.BAZAAR.displayName
            goal.market == MarketKind.AUCTION_HOUSE.name -> "Lowest BIN"
            else -> ""
        }
        val whereW = if (where.isEmpty()) 0 else GuiFont.width(this.font, where) + 6
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, detail, right - textX - whereW)), textX, y + 16,
            if (status.inReach) GOOD else AlpakaStyle.TEXT_SOFT, false)
        if (where.isNotEmpty()) {
            graphics.text(this.font, GuiFont.text(where), right - GuiFont.width(this.font, where), y + 16, AlpakaStyle.TEXT_MUTED, false)
        }

        val barW = right - textX
        ModernGuiUtils.drawRect(graphics, textX, y + row.height - 5, barW, 2, AlpakaStyle.TRACK)
        val filled = (barW * status.progress).toInt()
        if (filled > 0) {
            ModernGuiUtils.drawRect(graphics, textX, y + row.height - 5, filled, 2, AlpakaConfig.instance.purchaseGoalBarColor or 0xFF000000.toInt())
        }

        val btnY = y + (row.height - SMALL_BTN) / 2
        AlpakaStyle.trashButton(graphics, delX(x, w), btnY, SMALL_BTN, inList && inside(mouseX, mouseY, delX(x, w), btnY, SMALL_BTN, SMALL_BTN))
    }

    private fun drawResult(graphics: GuiGraphicsExtractor, row: Row, x: Int, y: Int, w: Int, hovered: Boolean) {
        val result = results.getOrNull(row.index) ?: return
        val chosen = row.index == selected
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, row.height, AlpakaStyle.CARD_RADIUS,
            if (hovered || chosen) AlpakaStyle.ROW_HOVER else AlpakaStyle.ROW)
        val icon = if (result.id == null) nugget() else ItemIcons.forItem(result.id, result.name)
        if (!icon.isEmpty) graphics.item(icon, x + 4, y + (row.height - 16) / 2)

        val priceText = when {
            result.id == null -> "Amount of Coins"
            result.price == null -> "No price"
            else -> Coins.compact(result.price) + " · " +
                (if (result.market == MarketKind.BAZAAR) MarketKind.BAZAAR.displayName else "Lowest BIN")
        }
        val priceW = GuiFont.width(this.font, priceText)
        val right = x + w - 6
        graphics.text(this.font, GuiFont.text(priceText), right - priceW, y + (row.height - 8) / 2,
            if (result.price == null && result.id != null) AlpakaStyle.TEXT_MUTED else AlpakaStyle.TEXT_SOFT, false)
        val name = AlpakaStyle.ellipsize(this.font, result.name, right - priceW - 8 - (x + 26))
        graphics.text(this.font, GuiFont.text(name), x + 26, y + (row.height - 8) / 2,
            if (chosen) ModernGuiUtils.getAccentColor() else AlpakaStyle.TEXT, false)
    }

    private fun icon(goal: Goal): ItemStack {
        val id = goal.itemId ?: return nugget()
        return ItemIcons.forItem(id, goal.name)
    }

    private fun nugget(): ItemStack {
        if (!Items.STONE.builtInRegistryHolder().areComponentsBound()) return ItemStack.EMPTY
        return nugget ?: ItemStack(Items.GOLD_NUGGET).also { nugget = it }
    }

    // ---------------------------------------------------------------- search

    /** Every item name with the ids that carry it, from Hypixel's list and SkyCofl's, which also has pets and the like. */
    private var nameIds: Map<String, List<String>> = emptyMap()

    private fun names(): Map<String, List<String>> {
        val hypixel = ItemIcons.skyblockItems()
        val cofl = ItemNames.all()
        if (hypixel === hypixelNames && cofl === coflNames) return nameIds
        hypixelNames = hypixel
        coflNames = cofl
        val out = LinkedHashMap<String, MutableList<String>>()
        for (map in listOfNotNull(hypixel, cofl)) {
            for ((id, raw) in map) {
                val name = raw.replace(COLOR_CODE, "").trim()
                if (name.isEmpty()) continue
                val ids = out.getOrPut(name) { ArrayList() }
                if (id !in ids) ids.add(id)
            }
        }
        nameIds = out
        resultsQuery = null
        return out
    }

    /** The search's results, worked out again when the text, the price lists or the item lists change. */
    private fun updateResults() {
        val query = search.text.trim()
        val names = names()
        if (query == resultsQuery && resultsPrices == ItemPrices.version()) return
        resultsQuery = query
        resultsPrices = ItemPrices.version()
        val out = ArrayList<Result>()
        if (query.isNotEmpty()) {
            Coins.parseInput(query)?.takeIf { it >= 1.0 && it < 1e15 }?.let {
                out.add(Result(null, "${Coins.compact(it)} Coins", it, null, null))
            }
            val seen = HashSet<String>()
            fun addItem(id: String, name: String) {
                if (!seen.add(id) || out.size >= MAX_RESULTS) return
                val quote = PurchaseGoalFeature.quote(id)
                out.add(Result(id, name, 0.0, quote?.first, quote?.second))
            }
            // An id typed as it is ("HYPERION", "hyperion") first.
            val asId = query.uppercase(Locale.ROOT).replace(' ', '_')
            names.entries.firstOrNull { asId in it.value }?.let { addItem(asId, it.key) }
            for (match in SearchSuggestions.rank(query, names.keys, MAX_RESULTS)) {
                for (id in names[match.name()].orEmpty()) addItem(id, match.name())
            }
        }
        results = out
        selected = selected.coerceIn(0, max(0, out.size - 1))
    }

    private fun pick(result: Result) {
        AlpakaStyle.click()
        val goal = if (result.id == null) Goal(id = Goal.newId(), name = result.name, coins = result.coins)
        else Goal(id = Goal.newId(), itemId = result.id, name = result.name)
        PurchaseGoalFeature.create(goal)
        showList()
    }

    // ------------------------------------------------------------------ input

    override fun mouseClicked(event: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (event.button() != MouseButtons.LEFT) return super.mouseClicked(event, isDoubleClick)
        val mouseX = event.x().toInt()
        val mouseY = event.y().toInt()
        val f = frame()
        val by = headerBtnY(f)
        if (inside(mouseX, mouseY, rightBtnX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click()
            if (adding) showList() else onClose()
            return true
        }
        if (!inside(mouseX, mouseY, f.listX, f.listY, f.listW, f.listH)) return super.mouseClicked(event, isDoubleClick)
        val rowX = f.listX
        val rowW = f.listW
        for (row in rows) {
            val y = f.listY + row.y - scrollY.toInt()
            if (!inside(mouseX, mouseY, rowX, y, rowW, row.height)) continue
            when (row.kind) {
                Kind.GOAL -> {
                    val goal = PurchaseGoalStore.goals.getOrNull(row.index) ?: return true
                    val btnY = y + (row.height - SMALL_BTN) / 2
                    AlpakaStyle.click()
                    if (inside(mouseX, mouseY, delX(rowX, rowW), btnY, SMALL_BTN, SMALL_BTN)) delete(goal)
                    // A click on the goal on the HUD takes it off; the HUD then hides.
                    else PurchaseGoalStore.activate(if (goal.id == PurchaseGoalStore.activeId) null else goal)
                }
                Kind.ADD -> {
                    AlpakaStyle.click()
                    showSearch()
                }
                Kind.SEARCH -> {
                    caretFrom = System.currentTimeMillis()
                    AlpakaStyle.clickTextField(this.font, search, null, rowX, rowW, event.x(), true, event.hasShiftDown())
                }
                Kind.RESULT -> results.getOrNull(row.index)?.let { pick(it) }
                else -> {}
            }
            return true
        }
        return true
    }

    private fun delete(goal: Goal) {
        this.minecraft?.gui?.setScreen(AlpakaConfirmScreen(this, "Delete ${goal.name}",
            "This goal is deleted. This cannot be undone.", "Delete", true) { PurchaseGoalStore.remove(goal) })
    }

    private fun showSearch() {
        adding = true
        search.setText("")
        resultsQuery = null
        selected = 0
        caretFrom = System.currentTimeMillis()
        scrollY = 0.0
        targetScrollY = 0.0
        if (AlpakaConfig.instance.allowApiCalls) {
            ItemPrices.refresh()
            ItemNames.refresh()
        }
    }

    private fun showList() {
        adding = false
        scrollY = 0.0
        targetScrollY = 0.0
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        if (!adding) return super.charTyped(event)
        if (search.insert(event.codepoint())) selected = 0
        caretFrom = System.currentTimeMillis()
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (!adding) return super.keyPressed(event)
        when (event.key()) {
            InputConstants.KEY_ESCAPE -> {
                showList()
                return true
            }
            InputConstants.KEY_DOWN -> {
                if (results.isNotEmpty()) selected = (selected + 1).coerceAtMost(results.size - 1)
                keepSelectedInView()
                return true
            }
            InputConstants.KEY_UP -> {
                selected = (selected - 1).coerceAtLeast(0)
                keepSelectedInView()
                return true
            }
            InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                updateResults()
                results.getOrNull(selected)?.let { pick(it) }
                return true
            }
        }
        val before = search.text
        if (search.keyPressed(event)) {
            if (search.text != before) selected = 0
            caretFrom = System.currentTimeMillis()
            return true
        }
        return super.keyPressed(event)
    }

    private fun keepSelectedInView() {
        val f = frame()
        val row = rows.firstOrNull { it.kind == Kind.RESULT && it.index == selected } ?: return
        if (row.y < targetScrollY) targetScrollY = row.y.toDouble()
        else if (row.y + row.height > targetScrollY + f.listH) targetScrollY = (row.y + row.height - f.listH).toDouble()
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY == 0.0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        targetScrollY = (targetScrollY - scrollY * 24.0).coerceIn(0.0, maxScrollY)
        return true
    }

    override fun onClose() {
        this.minecraft?.gui?.setScreen(this.parent)
    }

    /** For the screenshot tour: the search for a new goal, with [query] typed into it. */
    fun devSearch(query: String): PurchaseGoalScreen {
        showSearch()
        search.setText(query)
        return this
    }

    companion object {
        private const val WIN_W = 380
        private const val WIN_H = 300
        private const val MIN_W = 300
        private const val MIN_H = 180
        private const val MARGIN = 8
        private const val HEADER_BTN_W = 44

        private const val WALLET_H = 30
        private const val SECTION_H = 19
        private const val SECTION_GAP = 2
        private const val HINT_H = 13
        private const val ITEM_H = 20
        private const val ITEM_GAP = 3
        private const val GOAL_H = 32
        private const val RESULT_H = 22
        private const val RESULT_GAP = 2
        private const val FIELD_H = 16
        private const val SMALL_BTN = 14
        private const val ICON_X = 15
        private const val TEXT_X = 37
        private const val MAX_RESULTS = 40
        private val COLOR_CODE = Regex("§.")

        /** "You can afford it", and a price that fell: the HUD's green, a shade softer for the menu. */
        private const val GOOD = 0xFF6BCB77.toInt()
    }
}
