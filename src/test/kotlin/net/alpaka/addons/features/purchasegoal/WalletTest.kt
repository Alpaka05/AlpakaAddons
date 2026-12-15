package net.alpaka.addons.features.purchasegoal

import net.alpaka.addons.features.purchasegoal.WalletParse.BankMenu
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WalletTest {
    private val t0 = 1_000_000_000_000L

    private fun line(text: String) = WalletParse.bankLine(text)!!

    private fun earned(wallet: Wallet): Double = wallet.data.earnings.buckets.sumOf { it.net }

    /** A wallet whose bank is known to the coin, as the bank's menu shows it. */
    private fun walletWithBank(balance: Double, purse: Double): Wallet {
        val wallet = Wallet(ProfileWallet())
        wallet.menu(BankMenu.PERSONAL, WalletParse.balance("Current balance: ${"%,.0f".format(java.util.Locale.ROOT, balance)}"), t0)
        wallet.purse(purse, t0)
        return wallet
    }

    @Test
    fun `the first purse of a session is where it starts, not income`() {
        val wallet = Wallet(ProfileWallet())
        wallet.purse(500e6, t0)
        wallet.tick(t0 + 10_000, 0)
        assertEquals(0.0, earned(wallet))
        assertEquals(500e6, wallet.purseOrLast())
    }

    @Test
    fun `a deposit is no spending, whichever arrives first`() {
        val purseFirst = walletWithBank(2_400_000_000.0, 700e6)
        purseFirst.purse(100e6, t0 + 1_000)
        purseFirst.chat(line("You have deposited 600M coins! You now have 3B coins in your account!"), t0 + 1_200)
        purseFirst.tick(t0 + 20_000, 0)
        assertEquals(0.0, earned(purseFirst))
        // Matched with the exact purse change, the bank is known to the coin again.
        assertEquals(3_000_000_000.0, purseFirst.bank())
        assertTrue(purseFirst.data.shared!!.exact)

        val chatFirst = walletWithBank(2_400_000_000.0, 700e6)
        chatFirst.chat(line("You have deposited 600M coins! You now have 3B coins in your account!"), t0 + 1_000)
        chatFirst.purse(100e6, t0 + 1_400)
        chatFirst.tick(t0 + 20_000, 0)
        assertEquals(0.0, earned(chatFirst))
        assertEquals(3_000_000_000.0, chatFirst.bank())
    }

    @Test
    fun `a withdrawal is no income`() {
        val wallet = walletWithBank(3_001_234_567.0, 5e6)
        wallet.purse(606e6, t0 + 1_000)
        wallet.chat(line("You have withdrawn 601M coins! You now have 2.4B coins in your account!"), t0 + 1_300)
        wallet.tick(t0 + 20_000, 0)
        assertEquals(0.0, earned(wallet))
        assertEquals(2_400_234_567.0, wallet.bank())
    }

    @Test
    fun `coins that no transfer explains are earnings`() {
        val wallet = walletWithBank(1e9, 10e6)
        wallet.purse(12e6, t0 + 1_000)
        assertTrue(wallet.settling())
        wallet.tick(t0 + 2_000, 0)
        assertEquals(0.0, earned(wallet), "still waiting for a transfer of that size")
        wallet.tick(t0 + 1_000 + Wallet.MATCH_MS + 1, 0)
        assertEquals(2e6, earned(wallet))
        assertFalse(wallet.settling())
    }

    @Test
    fun `a transfer of another size does not hide spending`() {
        val wallet = walletWithBank(1e9, 700e6)
        wallet.purse(100e6, t0 + 1_000)
        wallet.chat(line("You have deposited 4M coins! You now have 4M coins in your account!"), t0 + 1_100)
        wallet.tick(t0 + 20_000, 0)
        assertEquals(-600e6, earned(wallet))
    }

    @Test
    fun `the tab list's rounded bank keeps an exact balance that it still stands for`() {
        val wallet = walletWithBank(2_412_345_678.0, 1e6)
        wallet.tab(WalletParse.tabBank("Bank: 2.4B")!!, t0 + 1_000)
        assertEquals(2_412_345_678.0, wallet.bank())
        wallet.tab(WalletParse.tabBank("Bank: 2.5B")!!, t0 + 2_000)
        assertEquals(2.5e9, wallet.bank()!!, 1.0)
        assertFalse(wallet.data.shared!!.exact)
        assertTrue(wallet.bankLive(t0 + 3_000))
        assertFalse(wallet.bankLive(t0 + 2_000 + Wallet.LIVE_MS + 1))
    }

    @Test
    fun `a co-op has two accounts`() {
        val wallet = Wallet(ProfileWallet())
        wallet.tab(WalletParse.tabBank("Bank: 1.2B / 45.3M")!!, t0)
        assertTrue(wallet.data.coop)
        assertEquals(1.2e9 + 45.3e6, wallet.bank()!!, 1.0)
        // The personal menu on a co-op is the member's own account.
        wallet.menu(BankMenu.PERSONAL, WalletParse.balance("Current balance: 45,321,000"), t0 + 1_000)
        assertEquals(45_321_000.0, wallet.data.personal!!.value)
        wallet.chat(line("You have just received 1,007,378 coins as interest in your co-op bank account!"), t0 + 2_000)
        assertEquals(1.2e9 + 1_007_378.0, wallet.data.shared!!.value, 1.0)
        wallet.chat(line("You have just received 86,598 coins as interest in your personal bank account!"), t0 + 3_000)
        assertEquals(45_321_000.0 + 86_598.0, wallet.data.personal!!.value)
    }

    @Test
    fun `a solo profile's personal bank is its only one`() {
        val wallet = Wallet(ProfileWallet())
        wallet.menu(BankMenu.PERSONAL, WalletParse.balance("Current balance: 10,000,000"), t0)
        assertEquals(10e6, wallet.data.shared!!.value)
        assertNull(wallet.data.personal)
        wallet.chat(line("You have just received 86,598 coins as interest in your personal bank account!"), t0 + 1_000)
        assertEquals(10_086_598.0, wallet.bank())
        wallet.chat(line("Took 120k coins from your bank for auto-slayer..."), t0 + 2_000)
        assertEquals(9_966_598.0, wallet.bank())
    }

    @Test
    fun `a deposit goes to the account whose menu was open`() {
        val wallet = Wallet(ProfileWallet())
        wallet.tab(WalletParse.tabBank("Bank: 1B / 0")!!, t0)
        wallet.menu(BankMenu.PERSONAL, null, t0 + 1_000)
        wallet.menu(BankMenu.DEPOSIT, null, t0 + 2_000)
        wallet.chat(line("You have deposited 4M coins! You now have 4M coins in your account!"), t0 + 3_000)
        assertEquals(4e6, wallet.data.personal!!.value)
        assertEquals(1e9, wallet.data.shared!!.value)
    }

    @Test
    fun `play time is counted while active`() {
        val wallet = Wallet(ProfileWallet())
        wallet.purse(1e6, t0)
        wallet.tick(t0 + 50, 50)
        wallet.tick(t0 + 100, 0)
        assertEquals(50L, wallet.data.earnings.buckets.sumOf { it.activeMs })
    }
}
