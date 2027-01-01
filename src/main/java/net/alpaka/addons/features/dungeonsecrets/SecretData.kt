package net.alpaka.addons.features.dungeonsecrets

import kotlin.math.abs

/**
 * What a mark in a dungeon room is for. A [secret] is something to find; the rest helps to get
 * there. [label] is what the mark is called in the world.
 */
enum class SecretType(val label: String, val secret: Boolean) {
    CHEST("Chest", true),
    ITEM("Item", true),
    BAT("Bat", true),
    ESSENCE("Wither Essence", true),
    /** The redstone skull some rooms have carried to another place. The room's count leaves it out. */
    KEY("Redstone Key", false),
    /** Something to click whose kind the data leaves open; the block there tells it (see [RoomMemory]). */
    CLICK("Secret", true),
    /** A secret the data says nothing more about. */
    SECRET("Secret", true),
    /** Worth a bonus point of its own, but not one of the room's secrets. */
    PRINCE("Prince", false),
    FAIRY_SOUL("Fairy Soul", false),
    LEVER("Lever", false),
    ENTRANCE("Entrance", false),
    SUPERBOOM("Superboom", false),
    STONK("Mine", false),
    ETHERWARP("Etherwarp", false),
    PEARL("Pearl", false),
    /** Where a route leaves the room. */
    EXIT("Exit", false),
    OTHER("", false);

    companion object {
        /** The type a category or a title names, whatever mod wrote it; null if it names none. */
        fun of(text: String?): SecretType? {
            val word = text?.lowercase()?.filter { it in 'a'..'z' } ?: return null
            return when {
                word.isEmpty() -> null
                "chest" in word -> CHEST
                "essence" in word || "wither" in word -> ESSENCE
                "bat" == word || word.endsWith("bat") -> BAT
                "key" in word -> KEY
                "lever" in word -> LEVER
                "item" in word -> ITEM
                "fairy" in word -> FAIRY_SOUL
                "superboom" in word || "tnt" in word || "crypt" in word -> SUPERBOOM
                "stonk" in word || word == "mine" -> STONK
                "etherwarp" in word || word == "aotv" -> ETHERWARP
                "pearl" in word -> PEARL
                "prince" in word -> PRINCE
                "entrance" in word -> ENTRANCE
                "exit" in word -> EXIT
                "interact" in word -> CLICK
                else -> null
            }
        }
    }
}

/**
 * One mark, in the room's own coordinates (see RoomFrame). [groups] are the numbers of the secrets
 * it belongs to: a lever numbered like the chest it opens goes away with that chest.
 */
data class SecretPoint(
    val type: SecretType,
    val x: Int,
    val y: Int,
    val z: Int,
    val groups: Set<Int> = emptySet(),
    /** A title of the data's own, shown instead of the type's name. */
    val title: String = "",
) {
    fun distanceSq(other: SecretPoint): Int {
        val dx = x - other.x
        val dy = y - other.y
        val dz = z - other.z
        return dx * dx + dy * dy + dz * dz
    }
}

/**
 * The items that lie around as a secret. Mobs drop things next to them all the time, and only the
 * name tells the two apart. A secret item missing here is still found by the room's count.
 */
object SecretItems {
    private val NAMES = listOf("Healing VIII", "Healing 8", "Healing Potion VIII", "Healing Potion 8", "Health Potion VIII",
        "Decoy", "Inflatable Jerry", "Spirit Leap", "Trap", "Training Weights", "Defuse Kit", "Dungeon Chest Key",
        "Treasure Talisman", "Revive Stone", "Architect's First Draft", "Secret Dye", "Candycomb")

    fun isSecret(name: String) = NAMES.any { name.contains(it, ignoreCase = true) }
}

/** Where to stand and which way to look when throwing a pearl; the yaw is F3's in the room unturned. */
data class PearlThrow(val x: Double, val y: Double, val z: Double, val pitch: Float, val yaw: Float)

/** One step of a route: the way, what is used along it, and the secret (or the exit) at its end. */
class RouteStep(
    val path: List<SecretPoint>,
    val helpers: List<SecretPoint>,
    val pearls: List<PearlThrow>,
    val target: SecretPoint,
) {
    /** The way, up to the step's end. */
    val way: List<SecretPoint> = path.filterIndexed { i, point -> i < path.size - 1 || !same(point, target) } + target

    /** The blocks to etherwarp to, in the order they are used. */
    val warps: List<SecretPoint> = helpers.filter { it.type == SecretType.ETHERWARP }

    /** The points of [way] one gets to by etherwarp: those on top of the [warps], which come in the same order. */
    val hops: Set<Int> = buildSet {
        var from = 0
        for (warp in warps) {
            val at = (from until way.size).firstOrNull { i ->
                val point = way[i]
                abs(point.x - warp.x) <= 1 && abs(point.z - warp.z) <= 1 && abs(point.y - warp.y - 1) <= 1
            } ?: continue
            add(at)
            from = at + 1
        }
    }

    private fun same(a: SecretPoint, b: SecretPoint) = a.x == b.x && a.y == b.y && a.z == b.z
}

/** What a pack knows about one room. A room may have several routes, for coming in at different doors. */
class RoomSecrets(val points: List<SecretPoint>, val routes: List<List<RouteStep>>) {
    /**
     * [route] with a step for every secret it leaves out, taken from the room's own list ([points]):
     * the authors of routes skip what is not worth their time, a bat or an item far down mostly, and
     * the room is only done with all [total] of them. A route that has them all stays as it is, and so
     * does one of a room without a list. The added steps come before the way out, each the nearest to
     * the one before it, with the levers and entrances the list has for them.
     */
    fun completed(route: List<RouteStep>, total: Int): List<RouteStep> {
        val visited = route.map { it.target }.filter { it.type.secret }.distinctBy { Triple(it.x, it.y, it.z) }
        if (visited.size >= total) return route
        val left = leftOut(visited)
        if (left.isEmpty()) return route
        val out = route.lastOrNull()?.takeIf { it.target.type == SecretType.EXIT }
        val steps = ArrayList(if (out == null) route else route.dropLast(1))
        var at = visited.lastOrNull() ?: left[0]
        while (left.isNotEmpty()) {
            at = left.minBy { it.distanceSq(at) }
            left -= at
            steps += RouteStep(emptyList(), helpersOf(at), emptyList(), at)
        }
        if (out != null) steps += out
        return steps
    }

    /**
     * The list's secrets that are none of [visited]. The two never agree to the block: a route notes
     * where its author stood when they had the item, or where the bat died. So the closest pairs are
     * matched first, and each secret only once.
     */
    private fun leftOut(visited: List<SecretPoint>): MutableList<SecretPoint> {
        val left = points.filter { it.type.secret }.toMutableList()
        val open = visited.toMutableList()
        val pairs = open.flatMap { a -> left.filter { b -> sameSecret(a, b) }.map { b -> a to b } }.sortedBy { (a, b) -> a.distanceSq(b) }
        for ((a, b) in pairs) if (a in open && b in left) {
            open -= a
            left -= b
        }
        return left
    }

    private fun sameSecret(a: SecretPoint, b: SecretPoint): Boolean {
        val reach = when {
            a.type == SecretType.SECRET || b.type == SecretType.SECRET -> if (a.type == SecretType.BAT || b.type == SecretType.BAT) BAT_REACH else ITEM_REACH
            a.type == SecretType.BAT && b.type == SecretType.BAT -> BAT_REACH
            a.type == SecretType.ITEM && b.type == SecretType.ITEM -> ITEM_REACH
            a.type in BLOCKS && b.type in BLOCKS -> BLOCK_REACH
            else -> return false
        }
        return a.distanceSq(b) <= reach * reach
    }

    private fun helpersOf(secret: SecretPoint) = points.filter { point ->
        !point.type.secret && point.type != SecretType.FAIRY_SOUL && point.groups.any { it in secret.groups }
    }

    /** Whether both come from the same reading of the same packs. */
    fun sameAs(other: RoomSecrets) = points === other.points && routes === other.routes

    /**
     * Every mark at once: the pack's own list, or without one what the first route visits. A route's
     * marks are numbered by its steps, so finding a step's secret takes its helpers with it.
     */
    val everything: List<SecretPoint> by lazy {
        points.ifEmpty {
            routes.firstOrNull().orEmpty().flatMapIndexed { index, step ->
                val group = setOf(index + 1)
                step.helpers.map { it.copy(groups = group) } +
                    if (step.target.type == SecretType.EXIT) emptyList() else listOf(step.target.copy(groups = group))
            }
        }
    }

    companion object {
        /**
         * An item lies about where its mark says. Secret Routes Mod notes where the player stood when they
         * had picked it up, which is up to seven blocks away in the routes there are.
         */
        const val ITEM_REACH = 8.0
        /** Bats fly around before anybody gets to them. */
        const val BAT_REACH = 14.0
        /** The other half of a double chest, or a slip by a block or two. */
        private const val BLOCK_REACH = 3.0
        private val BLOCKS = setOf(SecretType.CHEST, SecretType.ESSENCE, SecretType.CLICK)
    }
}

/** A file of routes and secrets by the name our room table has for each room. */
class SecretPack(
    val rooms: Map<String, RoomSecrets>,
    /** Rooms of the file that belong to no room of the table; their data is left out. */
    val unknown: List<String>,
    /** Which mod's format it is. */
    val format: String,
    /** The file's own copyright line, shown in the menu. */
    val credit: String,
)
