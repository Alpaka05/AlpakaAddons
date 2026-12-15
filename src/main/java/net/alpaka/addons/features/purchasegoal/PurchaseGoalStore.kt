package net.alpaka.addons.features.purchasegoal

import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import net.alpaka.addons.AlpakaAddons
import net.alpaka.addons.config.AtomicJsonFile
import net.fabricmc.loader.api.FabricLoader
import java.io.File
import java.util.UUID

/**
 * Something the player saves up for: an item, priced on the Bazaar or the Auction House, or a plain
 * amount of coins.
 */
internal class Goal(
    @JvmField var id: String = "",
    /** The item's SkyBlock id; null for an amount of coins. */
    @JvmField var itemId: String? = null,
    @JvmField var name: String = "",
    /** The amount for a goal of coins; unused for an item. */
    @JvmField var coins: Double = 0.0,
    @JvmField var createdAt: Long = 0L,
    /** The item's price when it was set, or when a price first came after; 0 while none came. */
    @JvmField var startPrice: Double = 0.0,
    /** The item's price as last seen; 0 while none came. */
    @JvmField var price: Double = 0.0,
    @JvmField var priceAt: Long = 0L,
    /** "BAZAAR" or "AUCTION_HOUSE", where [price] is from. */
    @JvmField var market: String? = null,
    /** When it was first in reach, and the notice was shown; 0 until then. */
    @JvmField var reachedAt: Long = 0L,
) {
    val isItem: Boolean get() = itemId != null

    /** What it costs now; 0 while an item's price is not known. */
    fun target(): Double = if (isItem) price else coins

    /** The price's change since the goal was set, as a share of the price then; null without both. */
    fun priceChange(): Double? {
        if (!isItem || startPrice <= 0.0 || price <= 0.0) return null
        return (price - startPrice) / startPrice
    }

    companion object {
        fun newId(): String = UUID.randomUUID().toString().substring(0, 8)
    }
}

/**
 * The goals and the coins seen on each profile, each in its own file under
 * `config/alpaka-purchase-goal/`, so a reset of the settings does not take them along.
 *
 * A file that cannot be read is moved aside ([AtomicJsonFile.quarantine]) instead of overwritten, and
 * every entry read is checked: a hand edit or an older version may leave fields out, which Gson then
 * leaves null.
 */
internal object PurchaseGoalStore {
    private val GSON = GsonBuilder().setPrettyPrinting().create()
    private const val VERSION = 1

    private class SavedGoals {
        @JvmField var version: Int = VERSION
        @JvmField var active: String? = null
        @JvmField var goals: MutableList<Goal>? = ArrayList()
    }

    private class SavedWallets {
        @JvmField var version: Int = VERSION
        /** By "account uuid/profile name". */
        @JvmField var profiles: MutableMap<String, ProfileWallet>? = HashMap()
        /** The profile each account played last, by account uuid; used until Hypixel names the profile again. */
        @JvmField var lastProfile: MutableMap<String, String>? = HashMap()
    }

    @JvmStatic
    var goals: MutableList<Goal> = ArrayList()
        private set

    /** The goal the HUD shows; null for none. */
    var activeId: String? = null

    val active: Goal? get() = activeId?.let { id -> goals.firstOrNull { it.id == id } }

    private var wallets: MutableMap<String, ProfileWallet> = HashMap()
    private var lastProfile: MutableMap<String, String> = HashMap()

    private var folder: File? = null

    private fun folder(): File =
        folder ?: FabricLoader.getInstance().configDir.resolve("alpaka-purchase-goal").toFile().also { folder = it }

    private fun goalsFile() = File(folder(), "goals.json")
    private fun walletsFile() = File(folder(), "wallets.json")

    /** Keeps everything in another folder, starting empty; for the tests and the screenshot tour. */
    fun useFolder(other: File) {
        folder = other
        goals = ArrayList()
        activeId = null
        wallets = HashMap()
        lastProfile = HashMap()
    }

    fun load() {
        loadGoals()
        loadWallets()
    }

    private fun loadGoals() {
        val file = goalsFile()
        try {
            val json = AtomicJsonFile.read(file) ?: return
            val saved = GSON.fromJson(json, SavedGoals::class.java) ?: return
            goals = sanitize(saved.goals)
            activeId = saved.active?.takeIf { id -> goals.any { it.id == id } }
        } catch (e: Exception) {
            val aside = AtomicJsonFile.quarantine(file)
            AlpakaAddons.LOGGER.warn("Could not read the purchase goals; the file was moved to {}", aside, e)
        }
    }

    /** Leaves out what cannot be a goal, and fills in what an older or edited file left out. */
    @Suppress("SENSELESS_COMPARISON", "USELESS_ELVIS")
    internal fun sanitize(read: List<Goal?>?): MutableList<Goal> {
        val out = ArrayList<Goal>()
        val ids = HashSet<String>()
        for (goal in read ?: return out) {
            if (goal == null) continue
            goal.name = goal.name ?: ""
            goal.itemId = goal.itemId?.trim()?.takeIf { it.isNotEmpty() }
            if (!goal.isItem && !(goal.coins.isFinite() && goal.coins > 0.0)) continue
            if (goal.name.isBlank()) goal.name = goal.itemId ?: continue
            if (!goal.price.isFinite() || goal.price < 0.0) goal.price = 0.0
            if (!goal.startPrice.isFinite() || goal.startPrice < 0.0) goal.startPrice = 0.0
            if ((goal.id as String?).isNullOrBlank() || !ids.add(goal.id)) {
                goal.id = Goal.newId()
                ids.add(goal.id)
            }
            out.add(goal)
        }
        return out
    }

    private fun loadWallets() {
        val file = walletsFile()
        try {
            val json = AtomicJsonFile.read(file) ?: return
            // A wallet file of the wrong shape is no wallet at all; JsonParser says so before Gson guesses.
            if (!JsonParser.parseString(json).isJsonObject) throw IllegalStateException("not an object")
            val saved = GSON.fromJson(json, SavedWallets::class.java) ?: return
            val now = System.currentTimeMillis()
            wallets = HashMap()
            for ((key, wallet) in saved.profiles ?: emptyMap()) {
                @Suppress("SENSELESS_COMPARISON")
                if (key == null || wallet == null) continue
                wallets[key] = sanitize(wallet, now)
            }
            lastProfile = HashMap((saved.lastProfile ?: emptyMap()).filter { (k, v) ->
                @Suppress("SENSELESS_COMPARISON") (k != null && v != null)
            })
        } catch (e: Exception) {
            val aside = AtomicJsonFile.quarantine(file)
            AlpakaAddons.LOGGER.warn("Could not read the coins kept for the purchase goals; the file was moved to {}", aside, e)
        }
    }

    @Suppress("SENSELESS_COMPARISON", "USELESS_ELVIS")
    internal fun sanitize(wallet: ProfileWallet, now: Long): ProfileWallet {
        if (wallet.earnings == null) wallet.earnings = Earnings()
        if (wallet.earnings.buckets == null) wallet.earnings.buckets = ArrayList()
        wallet.earnings.buckets = wallet.earnings.buckets.filterNotNullTo(ArrayList())
        wallet.earnings.prune(now)
        for (slot in listOfNotNull(wallet.shared, wallet.personal)) {
            if (!slot.value.isFinite() || slot.value < 0.0) slot.value = 0.0
        }
        if (!wallet.purse.isFinite()) wallet.purse = -1.0
        return wallet
    }

    /** The coins kept for a profile, made on first use. */
    fun wallet(key: String): ProfileWallet = wallets.getOrPut(key) { ProfileWallet() }

    fun lastProfile(account: String): String? = lastProfile[account]

    fun rememberProfile(account: String, profile: String) {
        if (lastProfile.put(account, profile) != profile) walletsDirty = true
    }

    /** Whether the wallets changed since they were last written; they are written at most once a minute. */
    @Volatile var walletsDirty = false

    fun saveGoals() {
        val saved = SavedGoals()
        saved.active = activeId
        saved.goals = goals
        try {
            AtomicJsonFile.write(goalsFile(), GSON.toJson(saved))
        } catch (e: Exception) {
            AlpakaAddons.LOGGER.warn("Could not save the purchase goals", e)
        }
    }

    fun saveWallets() {
        walletsDirty = false
        val saved = SavedWallets()
        saved.profiles = wallets
        saved.lastProfile = lastProfile
        try {
            AtomicJsonFile.write(walletsFile(), GSON.toJson(saved))
        } catch (e: Exception) {
            AlpakaAddons.LOGGER.warn("Could not save the coins kept for the purchase goals", e)
        }
    }

    fun add(goal: Goal) {
        goals.add(goal)
        activeId = goal.id
        saveGoals()
    }

    fun remove(goal: Goal) {
        goals.remove(goal)
        if (activeId == goal.id) activeId = null
        saveGoals()
    }

    fun activate(goal: Goal?) {
        activeId = goal?.id
        saveGoals()
    }
}
