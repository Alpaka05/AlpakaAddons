package net.alpaka.addons.features.slayer

/**
 * Which Alpha Chief the Packmaster Soul (Sven Packmaster V) is possessing, worked out from evidence
 * that piles up over a few ticks and fades again.
 *
 * Nothing Hypixel sends says outright which chief is possessed. Two things give it away: the boss's
 * own name tag stays visible while its body turns invisible and floats over the possessed chief,
 * and the possessed chief gives off soul particles now and then. Either on its own flickers - the
 * chiefs run past each other, and a particle can land between two of them - so each sighting only
 * adds to a score that decays quickly, and the pick changes only when another chief clearly leads.
 * The same idea CaribouStonks' Sven solver settled on after testing it live.
 *
 * Kept apart from the world so it can be tested: chiefs are entity ids, and the caller says which
 * one each sighting points at.
 */
class AlphaChiefScores {

    companion object {
        /** Each tick the boss's name tag floats over a chief. */
        const val NEAR_TAG = 1.5

        /** Each soul particle on a chief. Rarer than the tag, so it counts for more. */
        const val SOUL_PARTICLE = 4.0

        /** Kept per tick; with this a chief's score halves in about seven ticks. */
        const val DECAY = 0.9

        /** Below this nobody is picked: about two ticks of the tag over a chief. */
        const val MIN_SCORE = 3.0

        /** How far another chief has to lead before the pick moves to it. */
        const val SWITCH_MARGIN = 2.0
    }

    private val scores = HashMap<Int, Double>()

    /** The chief currently picked, or -1. */
    var picked: Int = -1
        private set

    /** Forgets everything, for a new fight or the boss showing itself again. */
    fun clear() {
        scores.clear()
        picked = -1
    }

    /** One tick passes: every score fades. */
    fun tick() {
        val it = scores.entries.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            val faded = entry.value * DECAY
            if (faded < 0.01) it.remove() else entry.setValue(faded)
        }
    }

    fun add(chief: Int, amount: Double) {
        scores.merge(chief, amount, Double::plus)
    }

    /** Drops a chief that can't be possessed right now (stunned) or has left the world. */
    fun drop(chief: Int) {
        scores.remove(chief)
        if (picked == chief) picked = -1
    }

    fun score(chief: Int): Double = scores[chief] ?: 0.0

    /** Updates and returns [picked]. */
    fun pick(): Int {
        var best = -1
        var bestScore = MIN_SCORE
        for ((chief, score) in scores) {
            if (score > bestScore) {
                best = chief
                bestScore = score
            }
        }
        if (best == -1 || best == picked) return picked
        if (picked != -1 && bestScore < score(picked) + SWITCH_MARGIN) return picked
        picked = best
        return picked
    }
}
