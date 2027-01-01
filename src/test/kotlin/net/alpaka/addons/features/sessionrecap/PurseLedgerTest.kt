package net.alpaka.addons.features.sessionrecap

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PurseLedgerTest {

    private val ledger = PurseLedger(holdMs = 5_000L)

    private fun deposit(amount: String) =
        RecapParse.bankTransfer("You have deposited $amount coins! You now have 1B coins in your account!")!!

    private fun withdrawal(amount: String) =
        RecapParse.bankTransfer("You have withdrawn $amount coins! You now have 1B coins in your account!")!!

    @Test
    fun gainsAndLossesCountAfterTheHold() {
        ledger.purse(100.0, 1_000)
        ledger.purse(150.0, 2_000)
        ledger.purse(120.0, 3_000)
        ledger.tick(6_000)
        assertEquals(0.0, ledger.gained)
        ledger.tick(8_000)
        assertEquals(50.0, ledger.gained)
        assertEquals(30.0, ledger.lost)
        assertEquals(20.0, ledger.net)
    }

    @Test
    fun theFirstReadIsNoChange() {
        ledger.purse(5_000_000.0, 1_000)
        ledger.flush(2_000)
        assertEquals(0.0, ledger.gained)
        assertEquals(5_000_000.0, ledger.first)
    }

    @Test
    fun aDepositConfirmedAfterTheSidebar() {
        ledger.purse(10_000_000.0, 1_000)
        ledger.purse(1_000_000.0, 2_000)
        ledger.transfer(deposit("9M"), 2_500)
        ledger.tick(20_000)
        assertEquals(0.0, ledger.lost)
        assertEquals(9_000_000.0, ledger.deposited)
    }

    @Test
    fun aDepositConfirmedBeforeTheSidebar() {
        ledger.purse(10_000_000.0, 1_000)
        ledger.transfer(deposit("9M"), 2_000)
        ledger.purse(1_000_000.0, 2_300)
        ledger.tick(20_000)
        assertEquals(0.0, ledger.lost)
        assertEquals(9_000_000.0, ledger.deposited)
    }

    @Test
    fun aRoundedWithdrawal() {
        ledger.purse(0.0, 1_000)
        ledger.transfer(withdrawal("9.9M"), 2_000)
        ledger.purse(9_912_345.0, 2_100)
        ledger.tick(20_000)
        assertEquals(0.0, ledger.gained)
        assertEquals(9_912_345.0, ledger.withdrawn)
    }

    @Test
    fun aDepositInTheSameUpdateAsASpendStillWaiting() {
        // The deposit came first; the sidebar then showed it together with 1M spent.
        ledger.transfer(deposit("9M"), 0)
        ledger.purse(10_000_000.0, 100)
        ledger.purse(0.0, 3_000)
        ledger.tick(5_000)
        assertEquals(9_000_000.0, ledger.deposited)
        ledger.tick(8_000)
        assertEquals(1_000_000.0, ledger.lost)
        assertEquals(0.0, ledger.gained)
    }

    @Test
    fun aDepositInTheSameUpdateAsASpendAlreadyCounted() {
        val points = ArrayList<Double>()
        ledger.onCount = { delta, _ -> points += delta }
        ledger.purse(10_000_000.0, 0)
        ledger.purse(0.0, 1_000)
        ledger.transfer(deposit("9M"), 1_200)
        ledger.tick(6_200)
        assertEquals(1_000_000.0, ledger.lost)
        assertEquals(9_000_000.0, ledger.deposited)
        assertEquals(-1_000_000.0, points.sum())
    }

    @Test
    fun aTransferWithoutAPurseOnTheSidebar() {
        // In the Rift the sidebar shows motes, not the purse: the deposit leaves nothing to match.
        ledger.purse(5_000_000.0, 0)
        ledger.transfer(deposit("1M"), 60_000)
        ledger.tick(70_000)
        assertEquals(0.0, ledger.deposited)
        assertEquals(0.0, ledger.lost)
    }

    @Test
    fun aProfileSwitchIsNoChange() {
        ledger.purse(100.0, 0)
        ledger.purse(150.0, 1_000)
        ledger.rebase(2_000)
        assertEquals(50.0, ledger.gained)
        ledger.purse(900_000_000.0, 3_000)
        ledger.flush(4_000)
        assertEquals(50.0, ledger.gained)
        assertEquals(0.0, ledger.lost)
    }

    @Test
    fun resumesFromSavedTotals() {
        ledger.resume(gained = 1_000.0, lost = 400.0, deposited = 0.0, withdrawn = 0.0, first = 50.0)
        ledger.purse(100.0, 0)
        ledger.purse(300.0, 1_000)
        ledger.flush(2_000)
        assertEquals(1_200.0, ledger.gained)
        assertEquals(800.0, ledger.net)
        assertEquals(50.0, ledger.first)
    }
}
