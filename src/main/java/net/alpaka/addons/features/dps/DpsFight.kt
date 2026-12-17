package net.alpaka.addons.features.dps

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue

/**
 * One fight: every damage number that counted, from the first to the last, and the figures the
 * DPS meter shows of them.
 *
 * Only bookkeeping on millisecond times, so the window, the averages and the fight's end can be
 * tested without the game. Times never go back within one fight: [DpsMeter] feeds it from the
 * client tick, with the time it saw each number at.
 *
 * @param startMs  when the first number counted; [record] it right after
 * @param windowMs how far back the current DPS looks, fixed for the whole fight
 */
class DpsFight(val startMs: Long, val windowMs: Long) {

    companion object {
        /** One bar of the graph. Half a second shows a burst without turning every hit into a spike. */
        const val BUCKET_MS = 500L

        /** The graph's recent bars kept while the fight runs; more than any HUD is wide. */
        private const val RING = 128

        /** Past this many bars the whole fight's graph halves its resolution, so a long one stays small. */
        private const val MAX_SERIES = 512

        /** The shortest time the averages divide by, so one opening hit does not read as endless DPS. */
        const val MIN_SPAN_MS = 1_000L
    }

    /** When the last number counted. */
    var lastHitMs = startMs
        private set
    var total = 0L
        private set
    var hits = 0
        private set
    var crits = 0
        private set
    var biggestHit = 0L
        private set

    /**
     * Whether another player stood close at some point of the fight, so that their hits on the
     * same mobs may be in the figures. Set by [DpsMeter]; only ever goes from false to true.
     */
    var othersNear = false

    /** Hits inside the window: time and amount, one after the other, oldest first. */
    private val window = LongArrayFIFOQueue()
    private var windowSum = 0L

    /** The best full window so far, in damage per second; 0 until the fight lasted one window. */
    private var peak = 0.0

    /** The whole fight in bars of [seriesBucketMs], from [startMs] on. */
    private var series = LongArray(64)
    private var seriesSize = 0

    /** How long each bar of the whole fight's graph is: [BUCKET_MS], doubled each time it grew too long. */
    var seriesBucketMs = BUCKET_MS
        private set

    /** The recent bars of [BUCKET_MS] for the live graph, by bar number modulo [RING]. */
    private val ringValues = LongArray(RING)
    private val ringIndex = LongArray(RING) { -1L }

    /** Counts one damage number seen at [timeMs]. */
    fun record(timeMs: Long, amount: Long, crit: Boolean) {
        if (amount <= 0L) return
        val time = maxOf(timeMs, lastHitMs)
        lastHitMs = time
        total += amount
        hits++
        if (crit) crits++
        if (amount > biggestHit) biggestHit = amount

        window.enqueue(time)
        window.enqueue(amount)
        windowSum += amount

        val bar = (time - startMs) / BUCKET_MS
        val slot = (bar % RING).toInt()
        if (ringIndex[slot] != bar) {
            ringIndex[slot] = bar
            ringValues[slot] = 0L
        }
        ringValues[slot] += amount
        addToSeries(time, amount)

        tick(time)
    }

    /** Moves the window along and keeps the peak; call it every tick while the fight runs. */
    fun tick(nowMs: Long) {
        trim(nowMs)
        if (nowMs - startMs >= windowMs) {
            val full = windowSum * 1000.0 / windowMs
            if (full > peak) peak = full
        }
    }

    /**
     * The damage per second of the last window. Over the fight's first seconds it divides by the
     * time the fight has run so far (one second at least), so the number is right from the first hit
     * instead of climbing slowly to it.
     */
    fun currentDps(nowMs: Long): Double {
        trim(nowMs)
        val span = (nowMs - startMs).coerceIn(MIN_SPAN_MS, maxOf(windowMs, MIN_SPAN_MS))
        return windowSum * 1000.0 / span
    }

    /** From the first number to the last. */
    fun durationMs(): Long = lastHitMs - startMs

    /** The damage of the whole fight over its length, one second at least. */
    fun averageDps(): Double = total * 1000.0 / maxOf(durationMs(), MIN_SPAN_MS)

    /**
     * The best window of the fight in damage per second. A fight shorter than one window has no full
     * window to compare, so its peak is its average.
     */
    fun peakDps(): Double = if (peak > 0.0) peak else averageDps()

    /** Whether nothing has counted for longer than [quietMs]: the fight is over. */
    fun isOver(nowMs: Long, quietMs: Long): Boolean = nowMs - lastHitMs > quietMs

    /**
     * The last [count] bars of [BUCKET_MS] up to the one [nowMs] falls in, oldest first, into [out].
     * A bar from before the fight started is -1, so the graph can leave it empty rather than draw it
     * as a quiet half second.
     */
    fun liveBars(nowMs: Long, count: Int, out: DoubleArray) {
        val shown = minOf(count, RING, out.size)
        val nowBar = (nowMs - startMs) / BUCKET_MS
        for (i in 0 until shown) {
            val bar = nowBar - (shown - 1) + i
            out[i] = when {
                bar < 0L -> -1.0
                ringIndex[(bar % RING).toInt()] == bar -> ringValues[(bar % RING).toInt()].toDouble()
                else -> 0.0
            }
        }
    }

    /**
     * The whole fight as [count] bars, oldest first: its damage spread over equal stretches of time,
     * so a short fight's few bars widen and a long fight's many are summed. Each bar is damage per
     * [seriesBucketMs]; only their heights against each other matter for the graph.
     */
    fun fightBars(count: Int): DoubleArray {
        val bars = DoubleArray(maxOf(count, 0))
        val used = (durationMs() / seriesBucketMs + 1).toInt().coerceAtMost(seriesSize)
        if (count <= 0 || used <= 0) return bars
        return resample(series, used, count)
    }

    private fun trim(nowMs: Long) {
        while (!window.isEmpty) {
            val time = window.firstLong()
            if (nowMs - time < windowMs) break
            window.dequeueLong()
            windowSum -= window.dequeueLong()
        }
    }

    private fun addToSeries(time: Long, amount: Long) {
        var bar = ((time - startMs) / seriesBucketMs).toInt()
        while (bar >= MAX_SERIES) {
            halveSeries()
            bar = ((time - startMs) / seriesBucketMs).toInt()
        }
        if (bar >= series.size) series = series.copyOf(maxOf(bar + 1, minOf(series.size * 2, MAX_SERIES)))
        series[bar] += amount
        if (bar + 1 > seriesSize) seriesSize = bar + 1
    }

    /** Sums each pair of bars into one, so the fight's graph covers twice the time per bar. */
    private fun halveSeries() {
        val halved = (seriesSize + 1) / 2
        for (i in 0 until halved) {
            val second = if (2 * i + 1 < seriesSize) series[2 * i + 1] else 0L
            series[i] = series[2 * i] + second
        }
        for (i in halved until series.size) series[i] = 0L
        seriesSize = halved
        seriesBucketMs *= 2
    }
}

/**
 * [values]' first [size] entries spread over [count] equal parts: each part gets what falls in it,
 * divided by its length in entries, so the parts are rates of the same unit as the entries and
 * their sum times that length is the total again.
 */
internal fun resample(values: LongArray, size: Int, count: Int): DoubleArray {
    val out = DoubleArray(count)
    if (size <= 0 || count <= 0) return out
    val step = size.toDouble() / count
    for (part in 0 until count) {
        val from = part * step
        val to = from + step
        var sum = 0.0
        var index = from.toInt()
        while (index < size && index < to) {
            val overlap = minOf(to, index + 1.0) - maxOf(from, index.toDouble())
            if (overlap > 0.0) sum += values[index] * overlap
            index++
        }
        out[part] = sum / step
    }
    return out
}
