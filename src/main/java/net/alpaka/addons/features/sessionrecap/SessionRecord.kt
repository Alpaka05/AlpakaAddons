package net.alpaka.addons.features.sessionrecap

/**
 * One play session on SkyBlock, as it is kept in `config/alpaka-session-recap/`: from the moment
 * SkyBlock was first reached to leaving Hypixel.
 *
 * Plain fields with defaults, so Gson can read a file from an older or newer version: what a file
 * leaves out keeps its default, and what this version does not know is skipped. [SessionStore]
 * repairs what a hand-edited file left null.
 */
class SessionRecord {
    /** The layout this file was written in; see [SessionStore.VERSION]. */
    @JvmField var version: Int = SessionStore.VERSION

    /** The Minecraft account's name when the session was played, and its UUID, which does not change. */
    @JvmField var account: String = ""
    @JvmField var accountId: String = ""
    /** The SkyBlock profile last played on, as Hypixel named it ("Kiwi"); null if it never said. */
    @JvmField var profile: String? = null

    @JvmField var startMs: Long = 0L
    /** 0 while the session is being played. */
    @JvmField var endMs: Long = 0L
    /** When a session being played was last written; its end, should the game not get to end it. */
    @JvmField var savedMs: Long = 0L
    /** Whether the player has seen the recap; an unseen one opens in the next menu. */
    @JvmField var seen: Boolean = false

    /** Time on each island in milliseconds, by the tab list's name; [OUTSIDE] for Hypixel's lobbies. */
    @JvmField var islands: MutableMap<String, Long> = LinkedHashMap()

    @JvmField var coins: Coins = Coins()
    /** The net coins at the end of each minute in which they changed, counted from the start. */
    @JvmField var coinTimeline: MutableList<CoinPoint> = ArrayList()

    /** XP gained per skill ("Farming"), and "Catacombs" from dungeon runs. */
    @JvmField var skills: MutableMap<String, Double> = LinkedHashMap()
    /** Skills whose XP may be short: shown as percentages before their level was known. */
    @JvmField var approximateSkills: MutableList<String> = ArrayList()
    /** The levels each skill went from and to over the session. */
    @JvmField var levelUps: MutableMap<String, LevelSpan> = LinkedHashMap()

    @JvmField var drops: MutableList<Drop> = ArrayList()
    /** Slayer bosses killed, by slayer and tier: "ZOMBIE:4". */
    @JvmField var slayer: MutableMap<String, Int> = LinkedHashMap()
    @JvmField var dungeons: MutableList<DungeonRun> = ArrayList()
    /** Kuudra runs finished, by tier: "5". */
    @JvmField var kuudra: MutableMap<String, Int> = LinkedHashMap()

    /**
     * Profit by activity, for another tracker to fill in ([SessionRecorder.recordProfit]); shown as a
     * section of its own when anything is in it.
     */
    @JvmField var profit: MutableMap<String, Double> = LinkedHashMap()

    class Coins {
        /** Purse changes up and down, the bank left out. */
        @JvmField var gained: Double = 0.0
        @JvmField var lost: Double = 0.0
        @JvmField var deposited: Double = 0.0
        @JvmField var withdrawn: Double = 0.0
        @JvmField var purseStart: Double? = null
        @JvmField var purseEnd: Double? = null

        val net: Double get() = gained - lost
    }

    class CoinPoint() {
        @JvmField var minute: Int = 0
        @JvmField var net: Double = 0.0

        constructor(minute: Int, net: Double) : this() {
            this.minute = minute
            this.net = net
        }
    }

    class LevelSpan() {
        @JvmField var from: Int = 0
        @JvmField var to: Int = 0

        constructor(from: Int, to: Int) : this() {
            this.from = from
            this.to = to
        }
    }

    /**
     * A rare drop, or the same item dropped several times. [kind] is RareDrops' kind ("DROP", "PET",
     * "DYE", "DUNGEON"), [tier] the heading's rarity word ("CRAZY RARE"); [color] the name's color,
     * which is its rarity; [id] and [price] each once the item lists and prices knew them.
     */
    class Drop {
        @JvmField var name: String = ""
        @JvmField var kind: String = "DROP"
        @JvmField var tier: String = ""
        @JvmField var color: Int = -1
        @JvmField var id: String? = null
        @JvmField var price: Double? = null
        @JvmField var count: Int = 0
        @JvmField var minute: Int = 0

        val value: Double? get() = price?.let { it * count }
    }

    class DungeonRun {
        /** As the sidebar writes it: "F5", "M7", "E". */
        @JvmField var floor: String = ""
        @JvmField var score: Int = 0
        @JvmField var grade: String = ""
        /** Seconds to the boss's defeat; null when the end screen did not say. */
        @JvmField var seconds: Int? = null
        @JvmField var minute: Int = 0
    }

    /** How long the session lasted, up to [now] for one still going. */
    fun durationMs(now: Long = System.currentTimeMillis()): Long = ((if (endMs > 0) endMs else now) - startMs).coerceAtLeast(0L)

    companion object {
        /** Where time off SkyBlock goes: Hypixel's lobbies and Limbo. */
        const val OUTSIDE = "Outside SkyBlock"
    }
}
