package net.alpaka.addons.features.purchasegoal

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class PurchaseGoalStoreTest {
    @TempDir
    lateinit var dir: File

    @BeforeEach
    fun setUp() {
        PurchaseGoalStore.useFolder(dir)
    }

    @Test
    fun `goals and wallets come back as they were saved`() {
        val goal = Goal(id = "a1", itemId = "HYPERION", name = "Hyperion", startPrice = 1.1e9, price = 1.2e9, market = "AUCTION_HOUSE")
        PurchaseGoalStore.add(goal)
        PurchaseGoalStore.add(Goal(id = "b2", name = "1B Coins", coins = 1e9))
        PurchaseGoalStore.activate(goal)
        val wallet = PurchaseGoalStore.wallet("account/Raspberry")
        wallet.shared = BankSlot(2.4e9, true, 123L)
        wallet.earnings.addActive(Earnings.BUCKET_MS, System.currentTimeMillis())
        wallet.earnings.add(5e6, System.currentTimeMillis())
        PurchaseGoalStore.rememberProfile("account", "Raspberry")
        PurchaseGoalStore.saveWallets()

        PurchaseGoalStore.useFolder(dir)
        PurchaseGoalStore.load()
        assertEquals(listOf("a1", "b2"), PurchaseGoalStore.goals.map { it.id })
        assertEquals("a1", PurchaseGoalStore.activeId)
        assertEquals(0.1 / 1.1, PurchaseGoalStore.active!!.priceChange()!!, 1e-9)
        assertEquals(1e9, PurchaseGoalStore.goals[1].target())
        assertEquals("Raspberry", PurchaseGoalStore.lastProfile("account"))
        val read = PurchaseGoalStore.wallet("account/Raspberry")
        assertEquals(2.4e9, read.shared!!.value)
        assertEquals(5e6, read.earnings.buckets.sumOf { it.net })
    }

    @Test
    fun `an unreadable file is moved aside, not overwritten`() {
        File(dir, "goals.json").writeText("{ this is not json")
        File(dir, "wallets.json").writeText("[1, 2, 3]")
        PurchaseGoalStore.load()
        assertTrue(PurchaseGoalStore.goals.isEmpty())
        assertNull(PurchaseGoalStore.lastProfile("account"))
        val names = dir.list()!!.toList()
        assertTrue(names.any { it.startsWith("goals.json.corrupt-") }, names.toString())
        assertTrue(names.any { it.startsWith("wallets.json.corrupt-") }, names.toString())
    }

    @Test
    fun `entries an edit or an older version broke are fixed or left out`() {
        File(dir, "goals.json").writeText("""
            {"version": 1, "active": "gone", "goals": [
              null,
              {"id": "x", "name": "Nothing", "coins": 0},
              {"id": "x", "itemId": "  ", "name": "Bad Item"},
              {"id": "y", "itemId": "HYPERION", "price": -5},
              {"id": "y", "name": "500M Coins", "coins": 5e8},
              {"name": "No Id", "coins": 10}
            ]}
        """.trimIndent())
        PurchaseGoalStore.load()
        val goals = PurchaseGoalStore.goals
        assertEquals(listOf("HYPERION", "500M Coins", "No Id"), goals.map { it.name })
        assertEquals(0.0, goals[0].price)
        assertEquals(3, goals.map { it.id }.toSet().size)
        assertNotEquals("", goals[2].id)
        assertNull(PurchaseGoalStore.activeId)
    }

    @Test
    fun `a wallet with a broken earnings list still loads`() {
        File(dir, "wallets.json").writeText("""
            {"version": 1, "profiles": {"account/Apple": {"purse": 12.0, "earnings": {"buckets": [null, {"startedAt": 1, "activeMs": 300000, "net": 1.0}]}},
                                         "account/Banana": {"shared": {"value": -4, "exact": true, "seenAt": 5}}},
             "lastProfile": {"account": "Apple"}}
        """.trimIndent())
        PurchaseGoalStore.load()
        val apple = PurchaseGoalStore.wallet("account/Apple")
        assertEquals(12.0, apple.purse)
        // The bucket from 1970 is too old to say anything about the pace now.
        assertTrue(apple.earnings.buckets.isEmpty())
        assertEquals(0.0, PurchaseGoalStore.wallet("account/Banana").shared!!.value)
    }
}
