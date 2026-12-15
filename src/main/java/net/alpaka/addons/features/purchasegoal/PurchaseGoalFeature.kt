package net.alpaka.addons.features.purchasegoal

import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.AlpakaKeyBinds
import net.alpaka.addons.client.AlpakaKeyCategory
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.itemvalue.ItemPrices
import net.alpaka.addons.features.market.Coins
import net.alpaka.addons.features.market.MarketKind
import net.alpaka.addons.features.notification.AlpakaNotifications
import net.alpaka.addons.features.slayer.SkyblockProfileTracker
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.command.v2.ClientCommands
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.PauseScreen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import kotlin.math.abs

/**
 * Purchase Goal: the player picks something to save up for, an item or an amount of coins, and a
 * small HUD shows how close the purse and the bank are to it, what is left, and when it will be
 * reached at the pace of the last hours of play. Once it is in reach, a notice says so, once.
 *
 * Everything is read from what Hypixel shows the player anyway: the purse from the sidebar, the
 * bank from the tab list's Profile widget, from the bank's menus while one is open, and from its
 * chat lines (see [WalletParse]). Prices come from the lists the other market features load
 * ([ItemPrices]), only with Network Features on. Nothing is sent to the server.
 */
object PurchaseGoalFeature {
    @JvmField var OPEN_KEY: KeyMapping? = null

    /** How long the coins have to stay at the price before the goal counts as reached. */
    private const val REACH_HOLD_MS = 5_000L
    /** Without moving, looking around or the mouse moving in a menu, play time stops counting after this. */
    private const val IDLE_MS = 90_000L
    /** How often the price lists are asked for again while a goal has its price. */
    private const val PRICE_EVERY_MS = 10 * 60_000L
    /** While a goal still waits for its first price. */
    private const val PRICE_RETRY_MS = 20_000L
    private const val SAVE_EVERY_MS = 60_000L

    private var walletKey: String? = null
    private var wallet: Wallet? = null

    private var ticks = 0
    private var lastTickAt = 0L
    private var lastInputAt = 0L
    private var lastX = 0.0
    private var lastY = 0.0
    private var lastZ = 0.0
    private var lastYaw = 0f
    private var lastPitch = 0f
    private var lastMouseX = 0.0
    private var lastMouseY = 0.0

    private var pricesAskedAt = 0L
    private var pricesVersion = -1
    private var savedAt = 0L
    private var goalsDirty = false
    private val reachSince = HashMap<String, Long>()

    /** The bank menu open now, read again whenever its items change. */
    private var menuScreen: AbstractContainerScreen<*>? = null
    private var menuKind: WalletParse.BankMenu? = null
    private var menuSignature = 0L

    @JvmStatic
    fun register() {
        PurchaseGoalStore.load()
        OPEN_KEY = AlpakaKeyBinds.register(KeyMapping("key.alpaka.purchase_goal_menu", InputConstants.Type.KEYBOARD,
            InputConstants.UNKNOWN.value, AlpakaKeyCategory.CATEGORY))
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
        // Cancelled lines too: another mod's chat filter may hide the bank's lines from the chat.
        ClientReceiveMessageEvents.GAME.register { message, overlay -> if (!overlay) onChat(message.string) }
        ClientReceiveMessageEvents.GAME_CANCELED.register { message, overlay -> if (!overlay) onChat(message.string) }
        ClientPlayConnectionEvents.DISCONNECT.register { _, client -> client.execute { leave() } }
        // Quitting the game may skip the disconnect: what changed in the last minute is kept anyway.
        ClientLifecycleEvents.CLIENT_STOPPING.register { leave() }
        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            for (alias in arrayOf("alpakagoal", "agoal")) {
                dispatcher.register(ClientCommands.literal(alias).executes {
                    // After the chat screen the command was typed in has closed.
                    Minecraft.getInstance().execute { Minecraft.getInstance().gui.setScreen(PurchaseGoalScreen(null)) }
                    1
                })
            }
        }
    }

    // ---- The profile's coins ----------------------------------------------------------------------

    /**
     * The wallet of the profile in play. Until Hypixel names the profile, the one the account played
     * last; an account seen for the first time gets a wallet that is not kept, so nothing is filed
     * under the wrong profile.
     */
    internal fun wallet(): Wallet? {
        val mc = Minecraft.getInstance()
        if (mc.player == null) return wallet
        val account = mc.user.profileId.toString()
        val named = SkyblockProfileTracker.currentFor(account)
        if (named != null) PurchaseGoalStore.rememberProfile(account, named)
        val profile = named ?: PurchaseGoalStore.lastProfile(account)
        val key = if (profile == null) "$account/?" else "$account/$profile"
        if (key != walletKey || wallet == null) {
            walletKey = key
            wallet = Wallet(if (profile == null) ProfileWallet() else PurchaseGoalStore.wallet(key))
        }
        return wallet
    }

    /** Disconnected: saved, and the next session starts the purse afresh. */
    private fun leave() {
        if (PurchaseGoalStore.walletsDirty) PurchaseGoalStore.saveWallets()
        if (goalsDirty) PurchaseGoalStore.saveGoals()
        goalsDirty = false
        wallet = null
        walletKey = null
        menuScreen = null
        reachSince.clear()
    }

    private fun onChat(raw: String) {
        if (!AlpakaConfig.instance.purchaseGoalEnabled) return
        val line = WalletParse.bankLine(SkyblockUtils.cleanColor(raw)) ?: return
        val w = wallet() ?: return
        w.chat(line, System.currentTimeMillis())
        PurchaseGoalStore.walletsDirty = true
    }

    // ---- Every tick -------------------------------------------------------------------------------

    private fun tick(mc: Minecraft) {
        var open = false
        // Drained while switched off too, so a press from then does nothing once it is on.
        while (OPEN_KEY?.consumeClick() == true) open = true
        val now = System.currentTimeMillis()
        val elapsed = (now - lastTickAt).coerceIn(0L, 1_000L)
        lastTickAt = now
        val cfg = AlpakaConfig.instance
        if (!cfg.purchaseGoalEnabled || mc.player == null || mc.level == null) return
        if (open && mc.gui.screen() == null) mc.gui.setScreen(PurchaseGoalScreen(null))
        if (!SkyblockUtils.isOnSkyblock()) return

        val w = wallet() ?: return
        ticks++
        if (ticks % 5 == 0) {
            SkyblockUtils.getSidebarLines().firstNotNullOfOrNull { WalletParse.purse(it) }?.let { w.purse(it, now) }
        }
        if (ticks % 20 == 0) {
            SkyblockUtils.getTabListLines().firstNotNullOfOrNull { WalletParse.tabBank(it) }?.let { w.tab(it, now) }
        }
        readBankMenu(mc, w, now)
        val active = active(mc, now) && w.purse != null
        w.tick(now, if (active) elapsed else 0L)
        if (active) PurchaseGoalStore.walletsDirty = true

        if (ticks % 20 == 0) {
            refreshPrices(now)
            checkReached(w, now)
        }
        if (now - savedAt > SAVE_EVERY_MS) {
            savedAt = now
            if (PurchaseGoalStore.walletsDirty) PurchaseGoalStore.saveWallets()
            if (goalsDirty) {
                goalsDirty = false
                PurchaseGoalStore.saveGoals()
            }
        }
    }

    /**
     * Whether the player is playing rather than standing idle: moved, looked around or moved the
     * mouse in a menu within [IDLE_MS].
     */
    private fun active(mc: Minecraft, now: Long): Boolean {
        val player = mc.player ?: return false
        val mouseX = mc.mouseHandler.xpos()
        val mouseY = mc.mouseHandler.ypos()
        val screen = mc.gui.screen()
        val moved = abs(player.x - lastX) + abs(player.y - lastY) + abs(player.z - lastZ) > 0.05 ||
            abs(player.yRot - lastYaw) + abs(player.xRot - lastPitch) > 0.5f ||
            (screen != null && screen !is PauseScreen && abs(mouseX - lastMouseX) + abs(mouseY - lastMouseY) > 2.0)
        lastX = player.x
        lastY = player.y
        lastZ = player.z
        lastYaw = player.yRot
        lastPitch = player.xRot
        lastMouseX = mouseX
        lastMouseY = mouseY
        if (moved) lastInputAt = now
        return now - lastInputAt < IDLE_MS
    }

    /**
     * Reads "Current balance" from a bank menu while it is open. Hypixel sends a menu's items a
     * moment after the menu, so it is read again whenever they change; each update is new stacks.
     */
    private fun readBankMenu(mc: Minecraft, w: Wallet, now: Long) {
        val screen = mc.gui.screen() as? AbstractContainerScreen<*>
        if (screen == null) {
            menuScreen = null
            return
        }
        if (screen !== menuScreen) {
            menuScreen = screen
            menuKind = WalletParse.bankMenu(SkyblockUtils.cleanColor(screen.title.string))
            menuSignature = 0L
            menuKind?.let { w.menu(it, null, now) }
        }
        val kind = menuKind ?: return
        var signature = 17L
        for (slot in screen.menu.slots) signature = signature * 31 + System.identityHashCode(slot.item)
        if (signature == menuSignature) return
        menuSignature = signature
        for (slot in screen.menu.slots) {
            // The menu's own items; the player's inventory under it says nothing about the bank.
            if (slot.container is Inventory || slot.item.isEmpty) continue
            val lore = slot.item.get(DataComponents.LORE) ?: continue
            for (line in lore.lines()) {
                val balance = WalletParse.balance(SkyblockUtils.cleanColor(line.string)) ?: continue
                w.menu(kind, balance, now)
                PurchaseGoalStore.walletsDirty = true
                return
            }
        }
    }

    // ---- Prices -----------------------------------------------------------------------------------

    /** What an item costs to buy now: the Bazaar's instant buy price, else its lowest BIN. */
    internal fun quote(itemId: String): Pair<Double, MarketKind>? {
        ItemPrices.bazaar(itemId)?.let { product ->
            val price = if (!product.buy().isNaN()) product.buy() else product.sell()
            if (!price.isNaN() && price > 0.0) return price to MarketKind.BAZAAR
        }
        val quote = ItemPrices.quote(itemId) ?: return null
        return if (quote.price() > 0.0) quote.price() to quote.market() else null
    }

    private fun refreshPrices(now: Long) {
        val items = PurchaseGoalStore.goals.filter { it.isItem }
        if (items.isEmpty() || !AlpakaConfig.instance.allowApiCalls) return
        val waiting = items.any { it.price <= 0.0 }
        if (now - pricesAskedAt > (if (waiting) PRICE_RETRY_MS else PRICE_EVERY_MS)) {
            pricesAskedAt = now
            ItemPrices.refresh()
        }
        // The lists change in the background; the goals only need a look when they did.
        val version = ItemPrices.version()
        if (version == pricesVersion) return
        pricesVersion = version
        for (goal in items) updatePrice(goal, now)
    }

    /** Takes the item's price from the lists, if they have one; true when it changed. */
    internal fun updatePrice(goal: Goal, now: Long): Boolean {
        val id = goal.itemId ?: return false
        val (price, market) = quote(id) ?: return false
        val changed = price != goal.price
        goal.price = price
        goal.market = market.name
        goal.priceAt = now
        if (goal.startPrice <= 0.0) goal.startPrice = price
        if (changed) goalsDirty = true
        return changed
    }

    // ---- Progress ---------------------------------------------------------------------------------

    /** Everything the HUD and the menu show about a goal. */
    internal class Status(
        val goal: Goal,
        /** What it costs; 0 while not known. */
        val target: Double,
        /** Purse plus bank as far as they are counted; null before the purse was seen. */
        val coins: Double?,
        val purse: Double?,
        val bank: Double?,
        val bankSeenAt: Long,
        val bankLive: Boolean,
        val estimate: Earnings.Estimate?,
    ) {
        val progress: Float
            get() = if (target <= 0.0 || coins == null) 0f else (coins / target).coerceIn(0.0, 1.0).toFloat()
        val remaining: Double get() = if (coins == null) target else maxOf(0.0, target - coins)
        val inReach: Boolean get() = target > 0.0 && coins != null && coins >= target
    }

    internal fun status(goal: Goal, now: Long): Status {
        val w = wallet
        val purse = w?.purseOrLast()
        val bank = if (AlpakaConfig.instance.purchaseGoalCountBank) w?.bank() else null
        val coins = purse?.let { it + (bank ?: 0.0) }
        return Status(goal, goal.target(), coins, purse, bank, w?.bankSeenAt() ?: 0L, w?.bankLive(now) == true,
            w?.estimate(now))
    }

    /** The coins counted now, purse plus bank; null before the purse was seen. */
    internal fun coins(): Double? {
        val w = wallet ?: return null
        val purse = w.purseOrLast() ?: return null
        val bank = if (AlpakaConfig.instance.purchaseGoalCountBank) w.bank() ?: 0.0 else 0.0
        return purse + bank
    }

    private fun checkReached(w: Wallet, now: Long) {
        val coins = coins() ?: return
        // A transfer still on its way can count the same coins in purse and bank for a moment.
        if (w.settling()) return
        for (goal in PurchaseGoalStore.goals) {
            val target = goal.target()
            if (goal.reachedAt != 0L || target <= 0.0 || coins < target) {
                reachSince.remove(goal.id)
                continue
            }
            val since = reachSince.getOrPut(goal.id) { now }
            if (now - since < REACH_HOLD_MS) continue
            reachSince.remove(goal.id)
            goal.reachedAt = now
            PurchaseGoalStore.saveGoals()
            if (AlpakaConfig.instance.purchaseGoalNotice) announce(goal, coins)
        }
    }

    /** The one notice a goal gets, the moment it comes in reach. */
    private fun announce(goal: Goal, coins: Double) {
        val gold = AlpakaConfig.instance.purchaseGoalBarColor
        val lines = listOf(
            Component.literal("You can afford ").withStyle { it.withColor(0xBDBDBD) }
                .append(Component.literal(goal.name).withStyle { it.withColor(gold and 0xFFFFFF) })
                .append(Component.literal(" now.").withStyle { it.withColor(0xBDBDBD) }),
            Component.literal("You have ").withStyle { it.withColor(0x8A8A8A) }
                .append(Component.literal(Coins.compact(coins)).withStyle { it.withColor(0xEDEDED) })
                .append(Component.literal(", it costs ").withStyle { it.withColor(0x8A8A8A) })
                .append(Component.literal(Coins.compact(goal.target())).withStyle { it.withColor(0xEDEDED) })
                .append(Component.literal(".").withStyle { it.withColor(0x8A8A8A) }),
        )
        AlpakaNotifications.sendLines("Purchase Goal Reached", lines, gold, 9_000L)
    }

    /**
     * A new goal from the menu. One already in reach is marked so at once: the menu shows that, and
     * a notice for something the player could already afford when picking it would only be noise.
     */
    internal fun create(goal: Goal) {
        val now = System.currentTimeMillis()
        goal.createdAt = now
        if (goal.isItem) updatePrice(goal, now)
        val coins = coins()
        if (coins != null && goal.target() > 0.0 && coins >= goal.target()) goal.reachedAt = now
        PurchaseGoalStore.add(goal)
    }

    /** For the screenshot tour: goals kept in [folder], an item on each market and an amount of coins. */
    @JvmStatic
    fun devGoals(folder: java.io.File) {
        PurchaseGoalStore.useFolder(folder)
        val now = System.currentTimeMillis()
        val hyperion = Goal(id = Goal.newId(), itemId = "HYPERION", name = "Hyperion", createdAt = now, startPrice = 1.14e9,
            price = 1.19e9, priceAt = now, market = "AUCTION_HOUSE")
        PurchaseGoalStore.goals.add(Goal(id = Goal.newId(), itemId = "ENCHANTED_DIAMOND_BLOCK", name = "Enchanted Diamond Block",
            createdAt = now, startPrice = 214_000.0, price = 201_500.0, priceAt = now, market = "BAZAAR",
            // Affordable from the start, as create() marks such a goal: no notice for it.
            reachedAt = now))
        PurchaseGoalStore.goals.add(Goal(id = Goal.newId(), name = "2B Coins", coins = 2e9, createdAt = now))
        PurchaseGoalStore.add(hyperion)
    }

    /** For the screenshot tour: an amount of coins just in reach, made the goal on the HUD. */
    @JvmStatic
    fun devReachable(coins: Double) {
        PurchaseGoalStore.add(Goal(id = Goal.newId(), name = "${Coins.compact(coins)} Coins", coins = coins,
            createdAt = System.currentTimeMillis()))
    }

    /**
     * For the screenshot tour: the player's wallet on a profile "Tour", with [purse] seen this session
     * (it should match the tour's sidebar), a bank seen [bankAgeMs] ago, and two hours of play at
     * about [coinsPerHour] with a purchase in the middle.
     */
    @JvmStatic
    fun devWallet(purse: Double, bank: Double, bankAgeMs: Long, coinsPerHour: Double) {
        val mc = Minecraft.getInstance()
        val now = System.currentTimeMillis()
        val account = mc.user.profileId.toString()
        PurchaseGoalStore.rememberProfile(account, "Tour")
        val key = "$account/Tour"
        val data = PurchaseGoalStore.wallet(key)
        data.shared = BankSlot(bank, true, now - bankAgeMs)
        data.earnings = Earnings()
        val buckets = (Earnings.WINDOW_MS / Earnings.BUCKET_MS).toInt()
        for (i in 0 until buckets) {
            val at = now - (buckets - i) * Earnings.BUCKET_MS
            data.earnings.add(coinsPerHour * Earnings.BUCKET_MS / Earnings.HOUR_MS * (if (i % 3 == 0) 2.2 else 0.4), at)
            data.earnings.addActive(Earnings.BUCKET_MS, at)
            if (i == buckets / 2) data.earnings.add(-40_000_000.0, at)
        }
        val w = Wallet(data)
        w.purse(purse, now)
        wallet = w
        walletKey = key
    }
}
