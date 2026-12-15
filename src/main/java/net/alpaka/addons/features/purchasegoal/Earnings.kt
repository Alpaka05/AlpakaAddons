package net.alpaka.addons.features.purchasegoal

import kotlin.math.abs
import kotlin.math.max

/**
 * How fast the player's coins grow while playing, for the goal's ETA.
 *
 * Play time is cut into buckets of [BUCKET_MS] of active play (moving, looking around or working in
 * a menu; standing idle does not count), and every change of the purse that is not a bank transfer
 * goes into the bucket it happened in: coins earned, coins spent. The pace is worked out over the
 * newest [WINDOW_MS] of play, across sessions, as
 *
 *     sum over the buckets of max(net, -m)  /  play time,   m = the median of |net| over them
 *
 * A bucket can pull the pace down by at most as much as a typical bucket moves at all. Costs that
 * come back all the time (slayer quests, supplies) are what a typical bucket holds, so they count in
 * full; one large purchase is far outside it and counts like an ordinary bucket's spending. The
 * purchase still shows where it belongs, in the amount left to save, so it is not counted a second
 * time as a slower pace. Income is not cut: a sale of the drops gathered over an hour arrives in one
 * bucket, and is what that hour earned.
 *
 * Deposits and withdrawals never reach this: [Wallet] takes the purse changes that match a bank
 * transfer out first.
 */
internal class Earnings {
    class Bucket(
        /** When its first change or second of play came. */
        @JvmField var startedAt: Long = 0L,
        /** Play counted into it, at most [BUCKET_MS]. */
        @JvmField var activeMs: Long = 0L,
        /** Coins in minus coins out while it was open. */
        @JvmField var net: Double = 0.0,
    )

    /** What [estimate] can say. */
    sealed interface Estimate {
        /** Not enough play yet to tell a pace from chance. */
        data class Collecting(val playedMs: Long) : Estimate

        /** Enough play, but the coins did not grow over it. */
        data object NoGain : Estimate

        data class Pace(val coinsPerHour: Double, val playedMs: Long) : Estimate
    }

    /** Oldest first; the last one is filled until it holds [BUCKET_MS] of play. */
    @JvmField var buckets: MutableList<Bucket> = ArrayList()

    private fun open(now: Long): Bucket {
        val last = buckets.lastOrNull()
        if (last != null && last.activeMs < BUCKET_MS) return last
        val fresh = Bucket(startedAt = now)
        buckets.add(fresh)
        while (buckets.size > MAX_BUCKETS) buckets.removeAt(0)
        return fresh
    }

    /** A change of the purse that is not a bank transfer. */
    fun add(coins: Double, now: Long) {
        if (coins == 0.0 || !coins.isFinite()) return
        open(now).net += coins
    }

    /** Play time, split over buckets as they fill. */
    fun addActive(ms: Long, now: Long) {
        var left = ms
        while (left > 0) {
            val bucket = open(now)
            val taken = minOf(left, BUCKET_MS - bucket.activeMs)
            bucket.activeMs += taken
            left -= taken
        }
    }

    fun estimate(now: Long): Estimate {
        var played = 0L
        val used = ArrayList<Bucket>()
        for (i in buckets.indices.reversed()) {
            if (played >= WINDOW_MS) break
            val bucket = buckets[i]
            // Play from a month ago says little about the pace now.
            if (now - bucket.startedAt > MAX_AGE_MS) break
            used.add(bucket)
            played += bucket.activeMs
        }
        if (played < MIN_PLAY_MS) return Estimate.Collecting(played)
        val floor = median(used.map { abs(it.net) })
        val sum = used.sumOf { max(it.net, -floor) }
        val perHour = sum / played * HOUR_MS
        return if (perHour > 0.0) Estimate.Pace(perHour, played) else Estimate.NoGain
    }

    /** Drops buckets nothing will read any more, after a load. */
    fun prune(now: Long) {
        buckets.removeAll { now - it.startedAt > MAX_AGE_MS || it.activeMs < 0 || !it.net.isFinite() }
        while (buckets.size > MAX_BUCKETS) buckets.removeAt(0)
    }

    companion object {
        const val HOUR_MS = 3_600_000.0
        const val BUCKET_MS = 5 * 60_000L
        /** The newest two hours of play: long enough for a slow sale cycle, short enough to follow a change of activity. */
        const val WINDOW_MS = 2 * 3_600_000L
        /** A quarter of an hour before there is any ETA at all. */
        const val MIN_PLAY_MS = 15 * 60_000L
        /** Kept: more than the window, so the window stays full after a session that ended mid-bucket. */
        const val MAX_BUCKETS = 48
        const val MAX_AGE_MS = 30L * 24 * 3_600_000L

        fun median(values: List<Double>): Double {
            if (values.isEmpty()) return 0.0
            val sorted = values.sorted()
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
        }

        /** How long saving [remaining] takes at [coinsPerHour], in milliseconds of play. */
        fun etaMs(remaining: Double, coinsPerHour: Double): Long {
            if (remaining <= 0.0) return 0L
            if (coinsPerHour <= 0.0) return Long.MAX_VALUE
            val ms = remaining / coinsPerHour * HOUR_MS
            return if (ms >= Long.MAX_VALUE.toDouble()) Long.MAX_VALUE else ms.toLong()
        }
    }
}
