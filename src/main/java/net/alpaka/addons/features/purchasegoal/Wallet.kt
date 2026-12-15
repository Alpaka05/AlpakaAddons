package net.alpaka.addons.features.purchasegoal

import net.alpaka.addons.features.purchasegoal.WalletParse.Amount
import net.alpaka.addons.features.purchasegoal.WalletParse.BankLine
import net.alpaka.addons.features.purchasegoal.WalletParse.BankMenu

/** A bank account's balance as last seen, and whether it is known to the coin. */
internal class BankSlot(
    @JvmField var value: Double = 0.0,
    @JvmField var exact: Boolean = false,
    @JvmField var seenAt: Long = 0L,
)

/**
 * What is kept of one profile's coins between sessions: its bank accounts as last seen, the purse as
 * last seen (for the Rift and dungeons, where the sidebar leaves it out), and its earnings for the ETA.
 */
internal class ProfileWallet {
    /** The profile's bank: a solo profile's only one, or a co-op's shared one. */
    @JvmField var shared: BankSlot? = null
    /** A co-op member's own bank, the second number in the tab list. */
    @JvmField var personal: BankSlot? = null
    @JvmField var coop: Boolean = false
    /** -1 for never seen. */
    @JvmField var purse: Double = -1.0
    @JvmField var purseAt: Long = 0L
    @JvmField var earnings: Earnings = Earnings()
}

/**
 * One profile's coins while it is played: the purse from the sidebar, the bank from the tab list,
 * the bank's menus and its chat lines, and every other change of the purse handed to [Earnings].
 *
 * A deposit or withdrawal moves coins without earning or spending any. Its chat line and the
 * purse's change on the sidebar arrive in either order, a moment apart, so a purse change waits
 * [MATCH_MS] for a transfer of the same size before it counts as earned or spent. A matched change
 * also makes the bank exact again: the purse changes by the exact amount, which the chat line only
 * gives rounded ("600M").
 *
 * Every method takes the time, so the tests can run it without a clock.
 */
internal class Wallet(@JvmField val data: ProfileWallet) {

    /** The purse as read this session; null until the sidebar has shown it. */
    var purse: Double? = null
        private set

    private class Change(val coins: Double, val at: Long)

    private class Pending(val transfer: WalletParse.Transfer, val account: Account, val before: BankSlot?, val at: Long)

    enum class Account { SHARED, PERSONAL }

    private val changes = ArrayDeque<Change>()
    private val transfers = ArrayList<Pending>()

    /** The bank account whose menu was open last, which deposits and withdrawals go to. */
    private var menuAccount: Account? = null
    private var menuAt = 0L

    /** The tab list's text for each account as last applied: a value is taken again only when it changes. */
    private var tabShared: String? = null
    private var tabPersonal: String? = null
    /** When the tab list last showed the bank; while it does, the bank is live. */
    var tabSeenAt = 0L
        private set

    // ---- Purse ------------------------------------------------------------------------------------

    fun purse(value: Double, now: Long) {
        val before = purse
        purse = value
        data.purse = value
        data.purseAt = now
        // The first reading of a session is where it starts, not a change.
        if (before == null) return
        val delta = value - before
        if (delta == 0.0) return
        changes.addLast(Change(delta, now))
        match()
    }

    /** The purse this session, or as last seen in an earlier one; null if never. */
    fun purseOrLast(): Double? = purse ?: data.purse.takeIf { it >= 0.0 }

    // ---- Bank -------------------------------------------------------------------------------------

    private fun slot(account: Account): BankSlot? = if (account == Account.SHARED) data.shared else data.personal

    private fun set(account: Account, value: Double, exact: Boolean, now: Long) {
        val slot = BankSlot(maxOf(0.0, value), exact, now)
        if (account == Account.SHARED) data.shared = slot else data.personal = slot
    }

    /** The account a menu of this kind shows. A solo profile's bank is called personal too. */
    private fun account(menu: BankMenu, now: Long): Account = when (menu) {
        BankMenu.COOP -> Account.SHARED
        BankMenu.PERSONAL -> if (data.coop) Account.PERSONAL else Account.SHARED
        BankMenu.ACCOUNT -> Account.SHARED
        BankMenu.DEPOSIT, BankMenu.WITHDRAWAL ->
            menuAccount?.takeIf { now - menuAt < MENU_MEMORY_MS } ?: Account.SHARED
    }

    /** A bank menu is open; [balance] is its "Current balance", if it showed one. */
    fun menu(menu: BankMenu, balance: Amount?, now: Long) {
        if (menu == BankMenu.COOP) data.coop = true
        val account = account(menu, now)
        menuAccount = account
        menuAt = now
        if (balance != null) set(account, balance.value, balance.exact, now)
    }

    /** The tab list's bank line, read again every second while it shows. */
    fun tab(bank: WalletParse.TabBank, now: Long) {
        tabSeenAt = now
        if (bank.coop) data.coop = true
        if (bank.shared != null) {
            if (bank.sharedText != tabShared) {
                tabShared = bank.sharedText
                take(Account.SHARED, bank.shared, now)
            } else {
                slot(Account.SHARED)?.seenAt = now
            }
        }
        if (bank.personal != null) {
            if (bank.personalText != tabPersonal) {
                tabPersonal = bank.personalText
                take(Account.PERSONAL, bank.personal, now)
            } else {
                slot(Account.PERSONAL)?.seenAt = now
            }
        }
    }

    /** A rounded amount replaces an exact balance only if the balance no longer comes out as it. */
    private fun take(account: Account, amount: Amount, now: Long) {
        val slot = slot(account)
        if (slot != null && slot.exact && !amount.exact && amount.matches(slot.value)) {
            slot.seenAt = now
            return
        }
        set(account, amount.value, amount.exact, now)
    }

    fun chat(line: BankLine, now: Long) {
        when (line) {
            is WalletParse.Transfer -> {
                val account = menuAccount?.takeIf { now - menuAt < MENU_MEMORY_MS } ?: Account.SHARED
                val before = slot(account)?.let { BankSlot(it.value, it.exact, it.seenAt) }
                // Right away, so the coins are not counted in purse and bank at once for long.
                set(account, line.balance.value, line.balance.exact, now)
                transfers.add(Pending(line, account, before, now))
                match()
            }
            is WalletParse.Interest -> {
                val account = if (line.coop || !data.coop) Account.SHARED else Account.PERSONAL
                slot(account)?.let { it.value += line.coins; it.seenAt = now }
            }
            is WalletParse.Fee -> {
                val slot = data.shared ?: data.personal ?: return
                slot.value = maxOf(0.0, slot.value - line.coins)
                slot.seenAt = now
            }
        }
    }

    /** The bank's balance over every account seen; null before any was. */
    fun bank(): Double? {
        val shared = data.shared
        val personal = data.personal
        if (shared == null && personal == null) return null
        return (shared?.value ?: 0.0) + (personal?.value ?: 0.0)
    }

    /** When the oldest of the accounts was last seen; 0 before any was. */
    fun bankSeenAt(): Long {
        val times = listOfNotNull(data.shared?.seenAt, data.personal?.seenAt)
        return times.minOrNull() ?: 0L
    }

    /** Whether the tab list shows the bank right now, so the balance is as current as it gets. */
    fun bankLive(now: Long): Boolean = tabSeenAt > 0L && now - tabSeenAt < LIVE_MS

    // ---- Transfers and earnings -------------------------------------------------------------------

    /**
     * Pairs every transfer with the purse change of its size within [MATCH_MS] of it. A paired change
     * is no income; the account's balance before plus the exact change is its exact balance now, when
     * that still comes out as the rounded balance the chat line gave.
     */
    private fun match() {
        val iterator = transfers.iterator()
        while (iterator.hasNext()) {
            val pending = iterator.next()
            val t = pending.transfer
            val change = changes.firstOrNull { c ->
                (if (t.deposit) c.coins < 0 else c.coins > 0) && t.amount.matches(kotlin.math.abs(c.coins)) &&
                    kotlin.math.abs(c.at - pending.at) <= MATCH_MS
            } ?: continue
            changes.remove(change)
            iterator.remove()
            val before = pending.before ?: continue
            if (!before.exact) continue
            val after = before.value - change.coins
            if (t.balance.matches(after)) {
                val slot = slot(pending.account) ?: continue
                slot.value = maxOf(0.0, after)
                slot.exact = true
            }
        }
    }

    /**
     * Called every client tick: purse changes no transfer claimed go into the earnings, and the
     * play time since the last tick is counted. [activeMs] is 0 while the player is idle.
     */
    fun tick(now: Long, activeMs: Long) {
        match()
        while (changes.isNotEmpty() && now - changes.first().at > MATCH_MS) {
            data.earnings.add(changes.removeFirst().coins, now)
        }
        transfers.removeAll { now - it.at > MATCH_MS }
        if (activeMs > 0) data.earnings.addActive(activeMs, now)
    }

    /** Whether a purse change or a transfer is still waiting for its other half. */
    fun settling(): Boolean = changes.isNotEmpty() || transfers.isNotEmpty()

    fun estimate(now: Long): Earnings.Estimate = data.earnings.estimate(now)

    companion object {
        /** How far apart a transfer's chat line and its purse change may arrive. */
        const val MATCH_MS = 5_000L
        /** How long a bank menu decides which account a deposit goes to. */
        const val MENU_MEMORY_MS = 5 * 60_000L
        /** The tab list rewrites its widgets every few seconds; a bank line older than this is gone. */
        const val LIVE_MS = 10_000L
    }
}
