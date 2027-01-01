package net.alpaka.addons.features.minimap

/** Finds NPCs by name, for the search on the full map: those of the island first, then the other islands'. */
object NpcSearch {
    class Hit(@JvmField val npc: Npc, @JvmField val island: String)

    /**
     * The NPCs whose name has every word of [query] in it, best match first: names that begin with it, then
     * those with words that do, then the rest. Of several with one name the nearest by [distance] comes
     * first. An empty query finds everyone on [here] by name, and nobody elsewhere.
     */
    fun find(query: String, here: String, islands: Map<String, List<Npc>>, distance: (Npc) -> Double): List<Hit> {
        val wanted = plain(query)
        val words = wanted.split(' ').filter { it.isNotEmpty() }
        class Ranked(val hit: Hit, val name: String, val rank: Int, val away: Double)
        val found = ArrayList<Ranked>()
        for ((island, npcs) in islands) {
            val elsewhere = island != here
            if (elsewhere && words.isEmpty()) continue
            for (npc in npcs) {
                val name = plain(npc.name)
                val rank = rank(name, wanted, words)
                if (rank < 0) continue
                found.add(Ranked(Hit(npc, island), name, if (elsewhere) rank + ELSEWHERE else rank, if (elsewhere) 0.0 else distance(npc)))
            }
        }
        found.sortWith(compareBy<Ranked> { it.rank }.thenBy { it.name }.thenBy { it.away }.thenBy { it.hit.island })
        return found.map { it.hit }
    }

    private fun rank(name: String, wanted: String, words: List<String>): Int = when {
        words.isEmpty() -> 0
        name.startsWith(wanted) -> 0
        words.all { name.startsWith(it) || " $it" in name } -> 1
        words.all { it in name } -> 2
        else -> -1
    }

    /** Small letters and digits, one space between words: "Shen's Agent" is found by "shens agent". */
    private fun plain(text: String): String {
        val out = StringBuilder(text.length)
        for (c in text.lowercase()) {
            if (c.isLetterOrDigit()) out.append(c)
            else if ((c == ' ' || c == '-') && out.isNotEmpty() && out.last() != ' ') out.append(' ')
        }
        return out.toString().trimEnd()
    }

    private const val ELSEWHERE = 10
}
