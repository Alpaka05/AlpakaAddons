package net.alpaka.addons.features.hitmarker;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.IntConsumer;

/**
 * Which hits were the player's own, by entity id and time. No game code: {@link HitMarkerFeature}
 * feeds it what the client saw and asks it what that means, which is what the tests do too.
 *
 * Hypixel decides every hit on the server, and nothing it sends says "your hit landed". What the
 * client does know is its own part: the swing it just sent at an entity, its own arrows, the ability
 * it just used. A sign of damage on that entity shortly after answers the swing. There are two such
 * signs, and one hit usually brings both: the entity's hurt animation and a damage number next to it.
 * The second one to arrive belongs to the same hit and answers nothing; it can only tell that the hit
 * was a crit. A target that dies shortly after one of these hits was a kill.
 */
final class HitAttribution {

    /**
     * How long after a swing a sign of damage still answers it. The answer takes a round trip to
     * the server, about 180 ms in the game logs; this leaves room for a lag spike.
     */
    static final long ATTACK_WINDOW_MS = 1000L;
    /** How long after a landed hit the target's death still counts as the player's kill. */
    static final long KILL_WINDOW_MS = 600L;
    /**
     * How far apart the two signs of one hit can arrive: the server sends them in the same tick, so
     * they normally reach the client together, at most a tick or two apart.
     */
    static final long PAIR_MS = 150L;
    /** How long after a damaging ability its damage numbers count. */
    static final long ABILITY_WINDOW_MS = 700L;

    /** The two signs of damage the client sees. */
    enum Sign { HURT, NUMBER }

    /** What a sign of damage meant. */
    enum Answer {
        /** Nothing of the player's: no swing was waiting for it. */
        NONE,
        /** It answered a swing: a new hit of the player's landed. */
        NEW_HIT,
        /** It is the second sign of a hit that was counted a moment ago. */
        SAME_HIT
    }

    /** A target a hit of the player's landed on. */
    private static final class Target {
        long hitAt;
        /** The sign that told of the latest hit, and whether its partner has come too. */
        Sign sign;
        boolean paired;
        boolean killed;
    }

    /** Swings that are not answered yet, oldest first, by target. */
    private final Map<Integer, ArrayDeque<Long>> pending = new HashMap<>();
    /** Targets of landed hits, while their death or the hit's second sign can still come. */
    private final Map<Integer, Target> targets = new HashMap<>();
    private long abilityAt = Long.MIN_VALUE;
    private boolean abilityAnswered = true;

    /** The player swung at this entity. */
    void attack(int id, long now) {
        pending.computeIfAbsent(id, k -> new ArrayDeque<>(2)).addLast(now);
    }

    /** Whether a swing at this entity is waiting for its answer. */
    boolean isPending(int id, long now) {
        ArrayDeque<Long> swings = pending.get(id);
        if (swings == null) return false;
        while (!swings.isEmpty() && now - swings.peekFirst() > ATTACK_WINDOW_MS) swings.pollFirst();
        if (!swings.isEmpty()) return true;
        pending.remove(id);
        return false;
    }

    /**
     * A sign of damage on this entity. The other sign of a hit counted a moment ago belongs to that
     * hit. Anything else answers the oldest swing at the entity that is still waiting, if there is
     * one: one answer per swing, so a mob that a whole party is hitting cannot light the marker up
     * more often than the player swings.
     */
    Answer answer(int id, Sign sign, long now) {
        Target target = targets.get(id);
        if (target != null && !target.paired && target.sign != sign && now - target.hitAt <= PAIR_MS) {
            target.paired = true;
            return Answer.SAME_HIT;
        }
        if (!isPending(id, now)) return Answer.NONE;
        ArrayDeque<Long> swings = pending.get(id);
        swings.pollFirst();
        if (swings.isEmpty()) pending.remove(id);
        landed(id, sign, now);
        return Answer.NEW_HIT;
    }

    /**
     * A hit of the player's landed on this entity, told by this sign, without a swing to answer:
     * one of the player's arrows, or an ability.
     */
    void landed(int id, Sign sign, long now) {
        Target target = targets.computeIfAbsent(id, k -> new Target());
        target.hitAt = now;
        target.sign = sign;
        target.paired = false;
    }

    /**
     * This entity died: whether that was the player's kill. It was if one of the player's hits
     * landed on it a moment ago, or a swing at it is still on its way - a hit that kills often comes
     * back as the death alone. Each target is counted once, however often its death is seen.
     */
    boolean died(int id, long now) {
        Target target = targets.get(id);
        boolean ours = target != null && now - target.hitAt <= KILL_WINDOW_MS;
        if (!ours && isPending(id, now)) {
            pending.remove(id);
            landed(id, Sign.HURT, now);
            target = targets.get(id);
            ours = true;
        }
        if (!ours || target.killed) return false;
        target.killed = true;
        return true;
    }

    /** The player used an ability that deals damage. */
    void abilityUsed(long now) {
        abilityAt = now;
        abilityAnswered = false;
    }

    boolean inAbilityWindow(long now) {
        return abilityAt != Long.MIN_VALUE && now - abilityAt <= ABILITY_WINDOW_MS;
    }

    /**
     * A damage number turned up while an ability's window is open: whether it is the first one, the
     * one that shows the marker. One ability use shows one marker, however many mobs it hit.
     */
    boolean answerAbility(long now) {
        if (abilityAnswered || !inAbilityWindow(now)) return false;
        abilityAnswered = true;
        return true;
    }

    /**
     * Whether a damage number could mean anything right now: a swing is waiting, a hit's second sign
     * may still come, or an ability's numbers are due. Otherwise there is no need to look for them.
     */
    boolean wantsDamageNumbers(long now) {
        if (inAbilityWindow(now) || !pending.isEmpty()) return true;
        for (Target target : targets.values()) {
            if (!target.paired && target.sign == Sign.HURT && now - target.hitAt <= PAIR_MS) return true;
        }
        return false;
    }

    /**
     * Every entity a damage number could belong to: a swing at it is waiting, or a hit on it was told
     * by its hurt animation alone so far. An entity may be visited twice.
     */
    void forEachNumberCandidate(long now, IntConsumer action) {
        for (Integer id : pending.keySet()) action.accept(id);
        for (Map.Entry<Integer, Target> entry : targets.entrySet()) {
            Target target = entry.getValue();
            if (!target.paired && target.sign == Sign.HURT && now - target.hitAt <= PAIR_MS) action.accept(entry.getKey());
        }
    }

    /** Every entity whose death would be a kill of the player's right now. */
    void forEachKillCandidate(long now, IntConsumer action) {
        for (Integer id : pending.keySet()) action.accept(id);
        for (Map.Entry<Integer, Target> entry : targets.entrySet()) {
            Target target = entry.getValue();
            if (!target.killed && now - target.hitAt <= KILL_WINDOW_MS) action.accept(entry.getKey());
        }
    }

    /** Whether anything is tracked at all; most of the time nothing is. */
    boolean isIdle(long now) {
        return pending.isEmpty() && targets.isEmpty() && !inAbilityWindow(now);
    }

    /** Forgets swings nobody answered and targets that can no longer die as kills. */
    void prune(long now) {
        // Runs every frame; with nothing tracked, which is most of the time, it builds no iterator.
        if (!pending.isEmpty()) {
            Iterator<ArrayDeque<Long>> swings = pending.values().iterator();
            while (swings.hasNext()) {
                ArrayDeque<Long> queue = swings.next();
                while (!queue.isEmpty() && now - queue.peekFirst() > ATTACK_WINDOW_MS) queue.pollFirst();
                if (queue.isEmpty()) swings.remove();
            }
        }
        if (!targets.isEmpty()) {
            Iterator<Target> recent = targets.values().iterator();
            while (recent.hasNext()) {
                if (now - recent.next().hitAt > KILL_WINDOW_MS) recent.remove();
            }
        }
    }

    void clear() {
        pending.clear();
        targets.clear();
        abilityAt = Long.MIN_VALUE;
        abilityAnswered = true;
    }
}
