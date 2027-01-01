package net.alpaka.addons.features.sound;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers which entities the local player has recently swung at, so that a mob dying can be
 * attributed to this client rather than to another player standing nearby.
 *
 * Hypixel resolves all combat server-side, so no client-side event ever says "you got the kill" -
 * a mob's death sound arrives the same way whoever landed the hit. The one thing this client does
 * know for certain is which entity <em>it</em> attacked, because that swing is our own input on its
 * way out. Matching that against the entity a death sound came from is enough to tell our kills
 * apart from someone else's, without reading anything the server has not already sent for display.
 *
 * The questions are asked from {@code SoundEngine.play}, which is not always the client thread: Raise
 * Sound Limit Simplified plays every sound on the sound engine's own thread. Nothing here may search
 * the level for entities, because even a search by class writes to the level's entity lists, and doing
 * that from a second thread broke them under the client thread and got the player disconnected with a
 * "Network Protocol Error". So the attacked entities themselves are remembered, and only their own
 * fields are read.
 */
public final class LocalAttackTracker {

    /** How long after our last swing at an entity its death still counts as ours. */
    private static final long ATTACK_MEMORY_MS = 5_000L;

    /**
     * How far a death sound may sit from an entity and still be taken as that entity's.
     *
     * Entity death sounds are emitted at the entity's own position, so this only has to absorb the
     * drift between the sound being created and us looking the entity up a moment later.
     */
    private static final double SOUND_MATCH_RADIUS = 2.0d;

    /** An entity we swung at, and when we last did. */
    private record Attack(Entity entity, long atMs) {}

    /** By entity id. Written on the client thread, read on whichever thread plays the sound. */
    private static final Map<Integer, Attack> attacks = new ConcurrentHashMap<>();

    /** How recently a right-click still makes an item sound count as the player's own. */
    private static final long USE_MEMORY_MS = 300L;

    private static volatile long usedItemAtMs = 0L;

    /** Records that the local player just right-clicked, with an item or on a block. */
    public static void noteUse() {
        usedItemAtMs = System.currentTimeMillis();
    }

    /**
     * Whether the local player right-clicked within the last {@link #USE_MEMORY_MS}. An ability's
     * sound plays where the player stands, but so does another player's standing next to them; the
     * click is what tells the two apart.
     */
    public static boolean usedItemRecently() {
        return System.currentTimeMillis() - usedItemAtMs <= USE_MEMORY_MS;
    }

    /** Whether the local player right-clicked within the last {@code ms} milliseconds. */
    public static boolean usedItemWithin(long ms) {
        return System.currentTimeMillis() - usedItemAtMs <= ms;
    }

    private LocalAttackTracker() {}

    /** Records that the local player just attacked this entity. */
    public static void noteAttack(Entity entity) {
        long now = System.currentTimeMillis();
        attacks.put(entity.getId(), new Attack(entity, now));

        // Swept here rather than on a timer: this runs only on the player's own attacks, which is
        // both rare enough to be free and the only moment the map can grow.
        attacks.values().removeIf(attack -> now - attack.atMs() > ATTACK_MEMORY_MS);
    }

    /** On a world change or disconnect: the entities of the old world must not be kept alive here. */
    public static void reset() {
        attacks.clear();
    }

    /**
     * Whether an entity of the given type near this position is one the local player attacked
     * within the last {@link #ATTACK_MEMORY_MS}. Safe to call from any thread.
     *
     * Returns false when the entity has already been removed from the world, which means a kill
     * whose sound arrives after the corpse is gone is credited to nobody. That is the safe way
     * round: the point of this check is to stay quiet for other people's kills.
     */
    public static boolean wasAttackedByUsNear(Class<? extends Entity> type, double x, double y, double z) {
        long now = System.currentTimeMillis();
        for (Attack attack : attacks.values()) {
            Entity entity = attack.entity();
            if (type.isInstance(entity) && !entity.isRemoved()
                    && counts(attack.atMs(), now, entity.getBoundingBox(), x, y, z)) {
                return true;
            }
        }
        return false;
    }

    /** Whether a swing at {@code attackedAt} is recent enough, and the entity's box close enough to the sound. */
    static boolean counts(long attackedAt, long now, AABB box, double x, double y, double z) {
        return now - attackedAt <= ATTACK_MEMORY_MS
                && box.intersects(new AABB(x, y, z, x, y, z).inflate(SOUND_MATCH_RADIUS));
    }
}
