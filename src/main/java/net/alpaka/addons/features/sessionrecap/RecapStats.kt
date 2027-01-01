package net.alpaka.addons.features.sessionrecap

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * What the recap says about a session, worked out from its record: totals, rates, the highlights and
 * how it compares with the session before. Pure, so every figure the window shows is tested.
 */
object RecapStats {

    /** Below this a session is too short to be worth a recap of its own, or a rate worth comparing. */
    const val MIN_SESSION_MS = 5 * 60_000L

    /** Time on SkyBlock itself, the lobbies left out. */
    fun skyblockMs(r: SessionRecord): Long = r.islands.filterKeys { it != SessionRecord.OUTSIDE }.values.sum()

    fun totalXp(r: SessionRecord): Double = r.skills.values.sum()

    fun dropCount(r: SessionRecord): Int = r.drops.sumOf { it.count }

    fun slayerKills(r: SessionRecord): Int = r.slayer.values.sum()

    /** How much of an hour of the session's time [amount] is: null for a session too short to say. */
    fun perHour(amount: Double, durationMs: Long): Double? =
        if (durationMs < MIN_SESSION_MS) null else amount * 3_600_000.0 / durationMs

    /**
     * The change from [before] to [now] in percent, for "+20% vs. last session"; null when there is
     * nothing to compare with or [before] was nothing.
     */
    fun change(now: Double?, before: Double?): Double? {
        if (now == null || before == null || abs(before) < 1e-9) return null
        return (now - before) / abs(before) * 100.0
    }

    /**
     * The session's best hour for coins: the sixty minutes in which the net went up the most, as the
     * minute it began and what it made. Only for a session of more than an hour, and only when that
     * hour made anything.
     */
    fun bestHour(r: SessionRecord, durationMs: Long): Pair<Int, Double>? {
        val minutes = (durationMs / 60_000L).toInt()
        if (minutes <= 60 || r.coinTimeline.isEmpty()) return null
        val at = netByMinute(r, minutes)
        var bestStart = -1
        var best = 0.0
        for (start in 0..minutes - 60) {
            val made = at[start + 60] - at[start]
            if (made > best + 1e-9) {
                best = made
                bestStart = start
            }
        }
        return if (bestStart < 0) null else bestStart to best
    }

    /** The net coins at the end of every minute up to [minutes]: the last point at or before it. */
    fun netByMinute(r: SessionRecord, minutes: Int): DoubleArray {
        val out = DoubleArray(minutes + 1)
        val points = r.coinTimeline.sortedBy { it.minute }
        var i = 0
        var value = 0.0
        for (m in 0..minutes) {
            while (i < points.size && points[i].minute <= m) value = points[i++].net
            out[m] = value
        }
        return out
    }

    /** How a drop's tier ranks, for the drops nobody knows a price of. */
    fun tierRank(tier: String): Int = when (tier.uppercase(Locale.ROOT)) {
        "PRAY TO RNGESUS" -> 6
        "INSANE" -> 5
        "CRAZY RARE" -> 4
        "RARE DYE" -> 4
        "VERY RARE" -> 3
        "PET" -> 3
        "RARE REWARD" -> 3
        "RARE" -> 1
        else -> 0
    }

    /** Below this a drop with a known price is no highlight: a Cropie is a rare drop, but no event. */
    const val HIGHLIGHT_PRICE = 500_000.0

    /**
     * The drop worth the most on its own: by price where one is known and worth a highlight, else
     * the rarest tier among them. Several of a cheap item do not make it big; a single drop does.
     */
    fun biggestDrop(r: SessionRecord): SessionRecord.Drop? {
        val priced = r.drops.filter { (it.price ?: 0.0) >= HIGHLIGHT_PRICE }
        if (priced.isNotEmpty()) return priced.maxBy { it.price!! }
        return r.drops.filter { tierRank(it.tier) >= 3 }
            .maxWithOrNull(compareBy({ tierRank(it.tier) }, { it.price ?: 0.0 }, { -it.minute }))
    }

    /** The drops in the order the recap lists them: worth most first, then rarest, then most often. */
    fun sortedDrops(r: SessionRecord): List<SessionRecord.Drop> =
        r.drops.sortedWith(compareByDescending<SessionRecord.Drop> { it.value ?: -1.0 }
            .thenByDescending { tierRank(it.tier) }
            .thenByDescending { it.count }
            .thenBy { it.name })

    /** The fastest timed run, for a highlight; null without one. */
    fun fastestRun(r: SessionRecord): SessionRecord.DungeonRun? =
        r.dungeons.filter { it.seconds != null }.minByOrNull { it.seconds!! }

    /** Islands by time, the longest first; ones under [minShare] of the whole go into one "Other". */
    fun islandShares(r: SessionRecord, minShare: Double = 0.03): List<Pair<String, Long>> {
        val total = r.islands.values.sum()
        if (total <= 0L) return emptyList()
        val sorted = r.islands.entries.filter { it.value > 0 }.sortedByDescending { it.value }
        val out = ArrayList<Pair<String, Long>>()
        var other = 0L
        for ((island, ms) in sorted) {
            if (ms.toDouble() / total < minShare && island != SessionRecord.OUTSIDE) other += ms else out += island to ms
        }
        if (other > 0) out += OTHER to other
        return out
    }

    const val OTHER = "Other"

    /**
     * The session before this one on the same account, to compare with: the newest of [history]
     * that began before it. Too short a session is not worth comparing with.
     */
    fun previous(r: SessionRecord, history: List<SessionRecord>): SessionRecord? =
        history.filter { it !== r && it.accountId == r.accountId && it.startMs < r.startMs && it.durationMs() >= MIN_SESSION_MS }
            .maxByOrNull { it.startMs }

    // ------------------------------------------------------------------ text

    /** "2h 14m", "45m", "under a minute" as "<1m". */
    fun duration(ms: Long): String {
        val minutes = ms / 60_000L
        if (minutes < 1) return "<1m"
        val h = minutes / 60
        val m = minutes % 60
        return if (h == 0L) "${m}m" else if (m == 0L) "${h}h" else "${h}h ${m}m"
    }

    /** A run's time as Hypixel writes it: "02m 50s". */
    fun runTime(seconds: Int): String = String.format(Locale.ROOT, "%02dm %02ds", seconds / 60, seconds % 60)

    /** A change in percent, rounded and signed: "+20%", "-7%". Tiny changes read as "±0%". */
    fun percent(change: Double): String {
        val rounded = change.roundToLong()
        return when {
            rounded > 0 -> "+$rounded%"
            rounded < 0 -> "$rounded%"
            else -> "±0%"
        }
    }
}
