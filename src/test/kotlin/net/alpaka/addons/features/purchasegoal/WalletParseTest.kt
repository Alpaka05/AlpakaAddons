package net.alpaka.addons.features.purchasegoal

import net.alpaka.addons.features.purchasegoal.WalletParse.BankMenu
import net.alpaka.addons.utils.SkyblockUtils
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The lines are Hypixel's own, from the maintainer's logs and from other mods' captures of real play. */
class WalletParseTest {

    @Test
    fun `reads the purse from the sidebar`() {
        // As sent: a filler color code splits the number.
        assertEquals(311_732_284.0, WalletParse.purse(SkyblockUtils.cleanColor("Purse: §6311,732§s§6,284")))
        assertEquals(423_085_776.0, WalletParse.purse("Purse: 423,085,776 (+5)"))
        assertEquals(423_085_766.0, WalletParse.purse("Piggy: 423,085,766"))
        assertEquals(0.0, WalletParse.purse("Purse: 0"))
        assertEquals(12.5, WalletParse.purse("Purse: 12.5"))
    }

    @Test
    fun `leaves other sidebar lines alone`() {
        assertNull(WalletParse.purse("Bits: 1,234"))
        assertNull(WalletParse.purse("Motes: 1,234"))
        assertNull(WalletParse.purse("Copper: 512"))
        assertNull(WalletParse.purse("www.hypixel.net"))
    }

    @Test
    fun `reads the bank from the tab list`() {
        val solo = WalletParse.tabBank(" Bank: 1B")
        assertNotNull(solo)
        assertEquals(1e9, solo!!.shared!!.value)
        assertFalse(solo.shared!!.exact)
        assertFalse(solo.coop)
        assertNull(solo.personal)

        val coop = WalletParse.tabBank("Bank: 1.2B / 45.3M")!!
        assertTrue(coop.coop)
        assertEquals(1.2e9, coop.shared!!.value, 1.0)
        assertEquals(45.3e6, coop.personal!!.value, 1.0)
        assertEquals(1e5, coop.personal!!.step, 1e-6)

        val loading = WalletParse.tabBank("Bank: ... / 45.3M")!!
        assertNull(loading.shared)
        assertEquals(45.3e6, loading.personal!!.value, 1.0)

        val full = WalletParse.tabBank("Bank: 123,456,789")!!
        assertTrue(full.shared!!.exact)
        assertEquals(123_456_789.0, full.shared!!.value)
    }

    @Test
    fun `leaves the profile widget's other lines alone`() {
        assertNull(WalletParse.tabBank(" Interest: 17 Hours (913k)"))
        assertNull(WalletParse.tabBank("Profile: Raspberry"))
        assertNull(WalletParse.tabBank("Bank: ..."))
    }

    @Test
    fun `knows the bank's menus`() {
        assertEquals(BankMenu.PERSONAL, WalletParse.bankMenu("Personal Bank Account"))
        assertEquals(BankMenu.COOP, WalletParse.bankMenu("Co-op Bank Account"))
        assertEquals(BankMenu.ACCOUNT, WalletParse.bankMenu("Bank Account"))
        assertEquals(BankMenu.DEPOSIT, WalletParse.bankMenu("Bank Deposit"))
        assertEquals(BankMenu.WITHDRAWAL, WalletParse.bankMenu("Bank Withdrawal"))
        assertNull(WalletParse.bankMenu("Bazaar"))
        assertNull(WalletParse.bankMenu("Bank Account Upgrades"))
    }

    @Test
    fun `reads the balance from the bank's lore`() {
        val full = WalletParse.balance("Current balance: 1,234,567.8")!!
        assertEquals(1_234_567.8, full.value, 1e-6)
        assertTrue(full.exact)
        assertEquals(2.4e9, WalletParse.balance("Current balance: 2.4B")!!.value, 1.0)
        assertNull(WalletParse.balance("Bank Level: Gold Account"))
    }

    @Test
    fun `reads deposits and withdrawals`() {
        val deposit = WalletParse.bankLine("You have deposited 600M coins! You now have 3B coins in your account!")
        assertTrue(deposit is WalletParse.Transfer)
        deposit as WalletParse.Transfer
        assertTrue(deposit.deposit)
        assertEquals(600e6, deposit.amount.value)
        assertEquals(3e9, deposit.balance.value)

        val withdrawal = WalletParse.bankLine("You have withdrawn 601M coins! You now have 2.4B coins in your account!") as WalletParse.Transfer
        assertFalse(withdrawal.deposit)
        assertEquals(601e6, withdrawal.amount.value)
        assertEquals(2.4e9, withdrawal.balance.value, 1.0)

        val emptied = WalletParse.bankLine("You have withdrawn 2.4M coins! You now have 0 coins in your account!") as WalletParse.Transfer
        assertEquals(0.0, emptied.balance.value)
        assertTrue(emptied.balance.exact)

        val small = WalletParse.bankLine("You have deposited 4M coins! You now have 4M coins in your account!") as WalletParse.Transfer
        assertEquals(4e6, small.amount.value)
    }

    @Test
    fun `reads interest and fees`() {
        val coop = WalletParse.bankLine("You have just received 1,007,378 coins as interest in your co-op bank account!")
        assertEquals(WalletParse.Interest(1_007_378.0, true), coop)
        val personal = WalletParse.bankLine("You have just received 86,598 coins as interest in your personal bank account!")
        assertEquals(WalletParse.Interest(86_598.0, false), personal)
        val away = WalletParse.bankLine("Since you've been away you earned 0 coins as interest in your personal bank account!")
        assertEquals(WalletParse.Interest(0.0, false), away)
        assertEquals(WalletParse.Fee(120e3), WalletParse.bankLine("Took 120k coins from your bank for auto-slayer..."))
    }

    @Test
    fun `ignores other chat`() {
        assertNull(WalletParse.bankLine("Withdrawing coins..."))
        assertNull(WalletParse.bankLine("Depositing coins..."))
        assertNull(WalletParse.bankLine("You died and your piggy bank cracked!"))
        assertNull(WalletParse.bankLine("[NPC] Banker: You have 3 coins in your purse."))
        assertNull(WalletParse.bankLine("Party > [MVP+] Someone: You have deposited 600M coins! You now have 3B coins in your account!"))
    }

    @Test
    fun `a rounded amount matches the exact amounts it stands for`() {
        val amount = WalletParse.amount("2.4B")!!
        assertEquals(1e8, amount.step, 1e-3)
        assertTrue(amount.matches(2_412_345_678.0))
        assertTrue(amount.matches(2_350_000_000.0))
        assertFalse(amount.matches(2_349_000_000.0))
        assertFalse(amount.matches(2_500_000_000.0))
        // "3B" has its ".0" left off: good to a tenth of a billion, not a whole one.
        assertEquals(1e8, WalletParse.amount("3B")!!.step, 1e-3)
        assertEquals(1.0, WalletParse.amount("311,732,284")!!.step)
        assertNull(WalletParse.amount("..."))
        assertNull(WalletParse.amount("1,23"))
    }
}
