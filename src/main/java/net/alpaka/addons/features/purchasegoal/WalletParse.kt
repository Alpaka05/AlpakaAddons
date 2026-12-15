package net.alpaka.addons.features.purchasegoal

/**
 * Coins as Hypixel writes them: in the sidebar, the tab list, the bank's menus and its chat lines.
 * Every line handed in here has its color codes stripped already ([net.alpaka.addons.utils.SkyblockUtils.cleanColor]).
 *
 * The lines it was written against, from real play:
 *  - sidebar: "Purse: 311,732,284" (sent as "Purse: §6311,732§s§6,284", split by a filler code),
 *    "Purse: 423,085,776 (+5)" right after a change, "Piggy: 423,085,766" while a Piggy Bank holds
 *  - tab list, the Profile widget: " Bank: 1B", and on a co-op whose members have personal banks
 *    "Bank: <co-op> / <personal>", the co-op side "..." while it loads
 *  - chat: "You have deposited 600M coins! You now have 3B coins in your account!",
 *    "You have withdrawn 2.4M coins! You now have 0 coins in your account!",
 *    "You have just received 1,007,378 coins as interest in your co-op bank account!",
 *    "Since you've been away you earned 0 coins as interest in your personal bank account!",
 *    "Took 120k coins from your bank for auto-slayer..."
 *  - the bank's menus, "Personal Bank Account" and "Co-op Bank Account" with "Bank Deposit" and
 *    "Bank Withdrawal" behind them, each with "Current balance: 1,234,567.8" in its lore
 */
internal object WalletParse {

    /**
     * An amount as it was written, and how much its last digit stands for: a full number is good to
     * the coin, "2.4B" only to a tenth of a billion.
     */
    data class Amount(val value: Double, val step: Double) {
        /** Whether this is the amount to the coin, as the purse and the bank menu write it. */
        val exact: Boolean get() = step <= 1.0

        /**
         * Whether an exact amount comes out as this when written. Whether Hypixel rounds or cuts
         * off its short form is not known, so both are let through: from half a step below to a
         * whole step above.
         */
        fun matches(exactCoins: Double): Boolean = exactCoins >= value - step / 2 && exactCoins < value + step
    }

    /** "311,732,284", "1,234.5", "600M", "2.4B", "913k". A thousands comma always has three digits after it. */
    private val NUMBER = Regex("""(\d{1,3}(?:,\d{3})+|\d+)(?:\.(\d+))?([kKmMbB])?""")

    /** The amount a number stands for; null for anything that is not one ("...", "OFF"). */
    fun amount(text: String): Amount? {
        val match = NUMBER.matchEntire(text.trim()) ?: return null
        val whole = match.groupValues[1].replace(",", "")
        val decimals = match.groupValues[2]
        val unit = when (match.groupValues[3].lowercase()) {
            "k" -> 1e3
            "m" -> 1e6
            "b" -> 1e9
            else -> 1.0
        }
        val number = (if (decimals.isEmpty()) whole else "$whole.$decimals").toDoubleOrNull() ?: return null
        val step = if (unit == 1.0) {
            if (decimals.isEmpty()) 1.0 else Math.pow(10.0, -decimals.length.toDouble())
        } else {
            // The short form leaves ".0" off ("3B" is 3.0B), so its last digit is at least a tenth.
            unit * Math.pow(10.0, -maxOf(1, decimals.length).toDouble())
        }
        return Amount(number * unit, step)
    }

    private val PURSE = Regex("""^(?:Purse|Piggy): ([\d,.]+[kKmMbB]?)""")

    /** The coins on a sidebar line "Purse: 1,234,567 (+50)" or "Piggy: ..."; null for any other line. */
    fun purse(line: String): Double? {
        val match = PURSE.find(line.trim()) ?: return null
        return amount(match.groupValues[1])?.value
    }

    /** The tab list's bank line: the shared (or only) bank, and a co-op member's personal one. */
    data class TabBank(val shared: Amount?, val personal: Amount?, val sharedText: String, val personalText: String?) {
        /** Two amounts are only written on a co-op. */
        val coop: Boolean get() = personalText != null
    }

    private val TAB_BANK = Regex("""^Bank: (\S+)(?: / (\S+))?$""")

    fun tabBank(line: String): TabBank? {
        val match = TAB_BANK.find(line.trim()) ?: return null
        val first = match.groupValues[1]
        val second = match.groupValues[2].ifEmpty { null }
        val shared = amount(first)
        val personal = second?.let { amount(it) }
        if (shared == null && personal == null) return null
        return TabBank(shared, personal, first, second)
    }

    /** Which of the bank's menus is open. */
    enum class BankMenu { COOP, PERSONAL, ACCOUNT, DEPOSIT, WITHDRAWAL }

    private val BANK_MENU = Regex("""^(?:(Co-op|Personal) )?Bank (Account|Deposit|Withdrawal)$""", RegexOption.IGNORE_CASE)

    fun bankMenu(title: String): BankMenu? {
        val match = BANK_MENU.find(title.trim()) ?: return null
        return when (match.groupValues[2].lowercase()) {
            "deposit" -> BankMenu.DEPOSIT
            "withdrawal" -> BankMenu.WITHDRAWAL
            else -> when (match.groupValues[1].lowercase()) {
                "co-op" -> BankMenu.COOP
                "personal" -> BankMenu.PERSONAL
                else -> BankMenu.ACCOUNT
            }
        }
    }

    private val BALANCE = Regex("""^Current balance: ([\d,.]+[kKmMbB]?)(?: coins)?$""", RegexOption.IGNORE_CASE)

    /** The balance on a lore line of the bank's menus, "Current balance: 1,234,567.8". */
    fun balance(loreLine: String): Amount? {
        val match = BALANCE.find(loreLine.trim()) ?: return null
        return amount(match.groupValues[1])
    }

    /** What a chat line says about the bank. */
    sealed interface BankLine

    /** Coins moved between purse and bank, and what the account holds after it. */
    data class Transfer(val deposit: Boolean, val amount: Amount, val balance: Amount) : BankLine

    /** Interest paid into the co-op's bank or into the player's own. */
    data class Interest(val coins: Double, val coop: Boolean) : BankLine

    /** Coins taken from the bank for something, auto-slayer's quests. */
    data class Fee(val coins: Double) : BankLine

    private const val COINS = """([\d,.]+[kKmMbB]?)"""
    private val TRANSFER = Regex("""^You have (deposited|withdrawn) $COINS coins! You now have $COINS coins in your account[.!]$""")
    private val INTEREST = Regex(
        """^(?:You have just received|Since you've been away you earned) $COINS coins as interest in your (co-op|personal) bank account!$""")
    private val FEE = Regex("""^Took $COINS coins from your bank for auto-slayer\.*$""")

    fun bankLine(line: String): BankLine? {
        val text = line.trim()
        // Most chat is not about coins; this keeps the regexes off it.
        if (!text.contains("coins")) return null
        TRANSFER.find(text)?.let { m ->
            val amount = amount(m.groupValues[2]) ?: return null
            val balance = amount(m.groupValues[3]) ?: return null
            return Transfer(m.groupValues[1] == "deposited", amount, balance)
        }
        INTEREST.find(text)?.let { m ->
            val coins = amount(m.groupValues[1]) ?: return null
            return Interest(coins.value, m.groupValues[2] == "co-op")
        }
        FEE.find(text)?.let { m ->
            val coins = amount(m.groupValues[1]) ?: return null
            return Fee(coins.value)
        }
        return null
    }
}
