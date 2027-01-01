package net.alpaka.addons.features.sessionrecap

import net.alpaka.addons.features.sessionrecap.RecapParse.BankTransfer
import kotlin.math.abs

/**
 * The purse's changes over a session, with what went into or came out of the bank taken out.
 *
 * The sidebar only shows the purse, so a deposit reads as coins lost and a withdrawal as coins made.
 * Hypixel confirms each transfer in chat with the amount rounded ("You have deposited 9.9M coins!"),
 * and the change of the purse that matches it within that rounding is the transfer. The chat line
 * and the sidebar's update come in either order, so a change waits [holdMs] before it counts, and a
 * transfer waits as long for its change.
 *
 * Should a transfer and another change land in the same sidebar update, no single change matches;
 * the transfer's rounded amount is then taken out of what was counted, which keeps the net right
 * to within the rounding.
 */
class PurseLedger(private val holdMs: Long = 5_000L) {

    /** Everything the purse went up by, bank left out. */
    var gained = 0.0
        private set
    /** Everything the purse went down by, bank left out. */
    var lost = 0.0
        private set
    var deposited = 0.0
        private set
    var withdrawn = 0.0
        private set
    /** The first purse read, and the last; null before one. */
    var first: Double? = null
        private set
    var last: Double? = null
        private set

    val net: Double get() = gained - lost

    /** Called with each change once it counts, and the time it happened, for the timeline. */
    var onCount: ((Double, Long) -> Unit)? = null

    private class Change(val delta: Double, val at: Long)
    private class Transfer(val transfer: BankTransfer, val at: Long)

    private val changes = ArrayDeque<Change>()
    private val transfers = ArrayDeque<Transfer>()
    /** When the purse last moved; null before it did, or after a flush. */
    private var lastChangeAt: Long? = null

    /** A purse read off the sidebar. Only a change from the read before means anything. */
    fun purse(value: Double, now: Long) {
        if (first == null) first = value
        val previous = last
        last = value
        if (previous == null || value == previous) return
        val delta = value - previous
        lastChangeAt = now
        val waiting = transfers.firstOrNull { it.transfer.matches(delta) }
        if (waiting != null) {
            transfers.remove(waiting)
            bank(delta)
            return
        }
        changes.addLast(Change(delta, now))
    }

    /** A transfer the chat confirmed. */
    fun transfer(transfer: BankTransfer, now: Long) {
        val change = changes.firstOrNull { transfer.matches(it.delta) }
        if (change != null) {
            changes.remove(change)
            bank(change.delta)
            return
        }
        transfers.addLast(Transfer(transfer, now))
    }

    /** Counts the changes no transfer claimed in time, and gives up on transfers that found no change. */
    fun tick(now: Long) {
        while (changes.isNotEmpty() && now - changes.first().at >= holdMs) count(changes.removeFirst())
        while (transfers.isNotEmpty() && now - transfers.first().at >= holdMs) expire(transfers.removeFirst())
    }

    /** Counts everything still waiting; at the end of a session. */
    fun flush(now: Long) {
        while (changes.isNotEmpty()) count(changes.removeFirst())
        while (transfers.isNotEmpty()) expire(transfers.removeFirst())
        lastChangeAt = null
        tick(now)
    }

    /**
     * Forgets the purse read last, so the next read is a new start rather than a change: after a
     * profile switch it is another profile's purse.
     */
    fun rebase(now: Long) {
        flush(now)
        last = null
    }

    /**
     * Starts counting from these totals: a session's own when it goes on, nothing for a new one. The
     * purse read before is forgotten, so whatever it did in between is no change.
     */
    fun resume(gained: Double, lost: Double, deposited: Double, withdrawn: Double, first: Double?) {
        this.gained = gained
        this.lost = lost
        this.deposited = deposited
        this.withdrawn = withdrawn
        this.first = first
        last = null
        changes.clear()
        transfers.clear()
        lastChangeAt = null
    }

    private fun count(change: Change) {
        if (change.delta > 0) gained += change.delta else lost -= change.delta
        onCount?.invoke(change.delta, change.at)
    }

    private fun bank(delta: Double) {
        if (delta < 0) deposited -= delta else withdrawn += delta
    }

    /**
     * A transfer whose change never came alone. If the purse moved around it, the transfer was part
     * of that move and comes out of it: out of the change still waiting, or out of the totals the
     * move already went into. If the purse did not move at all, it was not on the sidebar (in the
     * Rift, say) and the transfer will show as one jump later, too late to be told apart.
     */
    private fun expire(waiting: Transfer) {
        val movedAt = lastChangeAt ?: return
        if (abs(movedAt - waiting.at) > holdMs) return
        val change = waiting.transfer.purseChange
        bank(change)
        val merged = changes.minByOrNull { abs(it.at - waiting.at) }
        if (merged != null) {
            val rest = merged.delta - change
            val index = changes.indexOf(merged)
            if (rest == 0.0) changes.removeAt(index) else changes[index] = Change(rest, merged.at)
            return
        }
        // Already counted: a deposit made the loss look bigger, a withdrawal the gain.
        if (change < 0) {
            val back = -change
            val fromLost = minOf(lost, back)
            lost -= fromLost
            gained += back - fromLost
        } else {
            val fromGained = minOf(gained, change)
            gained -= fromGained
            lost += change - fromGained
        }
        onCount?.invoke(-change, waiting.at)
    }
}
