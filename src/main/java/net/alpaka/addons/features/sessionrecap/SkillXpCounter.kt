package net.alpaka.addons.features.sessionrecap

import net.alpaka.addons.features.profile.Levels
import net.alpaka.addons.features.sessionrecap.RecapParse.SkillReading

/**
 * Turns the action bar's skill readings into the XP actually gained, each gain counted once.
 *
 * Hypixel sends the action bar again about twice a second and leaves the last gain on it for a few
 * seconds, so adding up every "+10.9 Combat" would count one kill four or five times. The XP is read
 * off where the skill stands instead: the difference between two readings is what was gained
 * between them, however many actions that was, and the same line sent again gained nothing. Summed
 * up, the differences add up to the whole way the skill moved, to the precision Hypixel shows.
 *
 * With the progress shown as a percentage, a difference is only XP once the level is known (from
 * the tab list's Skills widget or a level up in chat): the percentage is of that level's XP. Until
 * then each changed line counts what it says was gained, which misses gains that left the shown
 * percentage as it was; such a skill is listed in [approximate].
 */
class SkillXpCounter {

    private class Last(val reading: SkillReading, val level: Int?)

    private val last = HashMap<String, Last>()
    private val levels = HashMap<String, Int>()

    /** Skills whose total may be short: read as percentages before their level was known. */
    val approximate: MutableSet<String> = LinkedHashSet()

    /** Tells the counter a skill's level, from the tab list or a level up. */
    fun level(skill: String, level: Int) {
        levels[skill] = level
    }

    /** Whether a percentage reading of the skill can be turned into XP yet. */
    fun knowsLevel(skill: String): Boolean = levels.containsKey(skill)

    /**
     * Forgets where every skill stood. After a profile switch the next reading belongs to another
     * profile's skills, and its difference to this one's would be nonsense.
     */
    fun rebase() {
        last.clear()
        levels.clear()
    }

    /** The XP the reading adds; 0 for the same line again. */
    fun read(r: SkillReading): Double {
        val gained = gain(last[r.skill], r)
        // With the level as it is after this reading: a percentage that wrapped has moved it on.
        last[r.skill] = Last(r, levels[r.skill])
        return gained
    }

    private fun gain(previous: Last?, r: SkillReading): Double {
        val level = levels[r.skill]
        // The first reading is the action that put it on the action bar.
        if (previous == null) return r.gained
        val p = previous.reading
        if (p.key == r.key) return 0.0

        if (r.current != null && r.needed != null) {
            if (p.current == null || p.needed == null) return r.gained
            return progressGain(p.current, p.needed, r.current, r.needed, r.gained)
        }
        if (r.percent != null) {
            if (p.percent == null) return r.gained
            val from = previous.level ?: level
            if (from == null || levelXp(r.skill, from) == null) {
                approximate += r.skill
                return r.gained
            }
            return percentGain(r.skill, from, p.percent, r.percent, r.gained)
        }
        return 0.0
    }

    /**
     * XP between two readings shown as XP into the level over the XP it needs. A new "needed" is a
     * new level: the rest of the old one plus the way into the new. Anything that makes no sense (the
     * skill going back) counts as just the gain the line names.
     */
    private fun progressGain(fromCurrent: Double, fromNeeded: Double, current: Double, needed: Double, shown: Double): Double {
        if (needed == fromNeeded) {
            val delta = current - fromCurrent
            return if (delta >= 0) delta else shown
        }
        // Reaching the top: from then on the count goes on with nothing needed, from a new start.
        if (needed == 0.0) return shown
        val delta = (fromNeeded - fromCurrent) + current
        return if (delta >= 0 && delta <= fromNeeded + needed) delta else shown
    }

    /** XP between two percentage readings at [level]; a smaller percentage is the next level begun. */
    private fun percentGain(skill: String, level: Int, from: Double, to: Double, shown: Double): Double {
        val need = levelXp(skill, level) ?: return shown
        if (to >= from) return (to - from) / 100.0 * need
        val next = levelXp(skill, level + 1) ?: return shown
        // A level up between the two; the chat's level up has usually told the counter already.
        if (levels[skill] == level) levels[skill] = level + 1
        return (100.0 - from) / 100.0 * need + to / 100.0 * next
    }

    /**
     * The XP from [level] to the next, for the skills on the common table; null past the top level and
     * for Runecrafting and Social, whose tables the percentages would need and the action bar rarely shows.
     */
    private fun levelXp(skill: String, level: Int): Double? {
        if (skill == "Runecrafting" || skill == "Social") return null
        if (level < 0 || level >= 60) return null
        return Levels.skillXp(level, 100.0) - Levels.skillXp(level, 0.0)
    }
}
