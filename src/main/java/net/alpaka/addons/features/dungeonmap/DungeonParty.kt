package net.alpaka.addons.features.dungeonmap

import net.alpaka.addons.features.colorblind.ColorblindMode
import net.alpaka.addons.utils.SkyblockUtils
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.PlayerInfo
import net.minecraft.world.level.GameType
import java.lang.ref.WeakReference

/** One row of the tab list's party section. */
data class PartyMember(val name: String, val dungeonClass: String) {
    /** Dead players show `(DEAD)`, and before the run starts everyone is `(EMPTY)`. */
    val alive get() = dungeonClass != "DEAD" && dungeonClass != "EMPTY"
}

/**
 * The run's party, in the order the tab list shows it.
 *
 * Hypixel sends the other players' map markers in this same order and leaves out the dead, which is
 * how a marker gets a name (Skyblocker, Odin and NoFrills pair them the same way). The client keeps
 * tab entries in a hash set, so the order is restored the way the tab list sorts them.
 */
object DungeonParty {
    // "[303] AzureAaron ⚡ (Mage XL)", "[12] Someone (DEAD)", "[220] [MVP+] Name ♲ (Tank V)"
    private val LINE = Regex("""^\[\d+] (?:\[[^\]]+] )*([A-Za-z0-9_]{1,16})(?: .*?)? \(([A-Za-z]+)(?: [IVXLC0-9]+)?\)$""")
    private val CLASSES = setOf("Healer", "Mage", "Berserk", "Archer", "Tank", "DEAD", "EMPTY")

    // PlayerTabOverlay's own comparator in 26.2 (checked with javap), rebuilt here rather than read
    // through an accessor: tab order first, spectators last, then team name, then profile name.
    private val TAB_ORDER = compareBy<PlayerInfo>({ -it.tabListOrder }, { if (it.gameMode == GameType.SPECTATOR) 1 else 0 },
        { it.team?.name ?: "" }).thenComparing({ it.profile.name() }, String.CASE_INSENSITIVE_ORDER)

    /**
     * Each class in Hypixel's color, the same as the Leap Menu's, as Colorblind Mode has it; null
     * for a class not known.
     */
    fun classColor(dungeonClass: String?): Int? = when (dungeonClass) {
        "Archer" -> 0xFFFFAA00.toInt()
        "Berserk" -> 0xFFD83A3A.toInt()
        "Healer" -> 0xFFFF55FF.toInt()
        "Mage" -> 0xFF55FFFF.toInt()
        "Tank" -> 0xFF2EB82E.toInt()
        else -> null
    }?.let { ColorblindMode.signal(it) }

    fun parse(line: String): PartyMember? {
        val match = LINE.matchEntire(line.trim()) ?: return null
        val dungeonClass = match.groupValues[2]
        return if (dungeonClass in CLASSES) PartyMember(match.groupValues[1], dungeonClass) else null
    }

    /** The party rows among the tab lines, in their order, each name once. */
    fun parseAll(lines: List<String>): List<PartyMember> =
        lines.mapNotNull(::parse).distinctBy { it.name.lowercase() }

    /** How long one read of the tab list is shared, in nanoseconds: a little under the map's reads. */
    private const val SHARED_NANOS = 200_000_000L

    private var shared: List<PartyMember> = emptyList()
    private var sharedAt = 0L
    /** Weak: the connection holds the level and every entity in it, long after a disconnect. */
    private var sharedFrom: WeakReference<Any>? = null

    /**
     * The party as the tab list shows it now. The Dungeon Map, Teammate Class Glow and the Leap Menu
     * each ask a few times a second; one read (sorting the whole tab list and reading every line) is
     * shared between them for a moment. Client thread only.
     */
    fun read(mc: Minecraft): List<PartyMember> {
        val connection = mc.connection ?: return emptyList()
        val now = System.nanoTime()
        if (sharedFrom?.get() === connection && now - sharedAt < SHARED_NANOS) return shared
        val lines = connection.listedOnlinePlayers
            .sortedWith(TAB_ORDER)
            .mapNotNull { info -> info.tabListDisplayName?.let { SkyblockUtils.cleanColor(it.string) } }
        shared = parseAll(lines)
        sharedAt = now
        if (sharedFrom?.get() !== connection) sharedFrom = WeakReference(connection)
        return shared
    }
}
