package net.alpaka.addons.features.deathrecap;

/**
 * What else was going on when a hit landed: the environment's part in it, where the game says so.
 *
 * <p>Two sources, the first one winning. The damage event the server sends with a hit names a
 * damage type ({@code LivingEntity.handleDamageEvent} keeps it on the client too, see
 * {@code getLastDamageSource}); {@link #ofDamageType} reads the ones that are an environment and
 * leaves a plain attack untagged. Where the server only says "generic", what the client sees about
 * the player at that tick fills in: standing in lava, burning, landing from a fall, below the world.
 * Those describe the player's state, not a claim about who dealt the damage, so the labels say
 * "Burning" rather than "Fire damage".
 */
public enum HitTag {
    NONE(""),
    LAVA("Lava"),
    FIRE("Burning"),
    FALL("Fall"),
    VOID("Void"),
    DROWNING("Drowning"),
    FREEZING("Freezing"),
    EXPLOSION("Explosion"),
    LIGHTNING("Lightning"),
    MAGIC("Magic"),
    WITHER("Wither"),
    SUFFOCATION("Suffocation"),
    CRUSHED("Crushed"),
    CACTUS("Cactus"),
    THORNS("Thorns"),
    PROJECTILE("Projectile");

    private static final HitTag[] VALUES = values();

    /** The label on the card; empty for {@link #NONE}. */
    public final String label;

    HitTag(String label) {
        this.label = label;
    }

    /** The tag stored as a byte in the health history. */
    public static HitTag ofOrdinal(int ordinal) {
        return ordinal > 0 && ordinal < VALUES.length ? VALUES[ordinal] : NONE;
    }

    /**
     * The tag for a vanilla damage type by its id's path ("lava", "fell_out_of_world"). A plain
     * attack - "generic", "mob_attack", "player_attack" and the like - is {@link #NONE}: who hit is
     * what the death line and the nearby mobs tell.
     */
    public static HitTag ofDamageType(String path) {
        if (path == null) return NONE;
        return switch (path) {
            case "lava" -> LAVA;
            case "in_fire", "on_fire", "campfire", "hot_floor", "sulfur_cube_hot" -> FIRE;
            case "fall", "fly_into_wall", "stalagmite", "ender_pearl" -> FALL;
            case "fell_out_of_world", "outside_border" -> VOID;
            case "drown", "dry_out" -> DROWNING;
            case "freeze" -> FREEZING;
            case "explosion", "player_explosion", "fireworks", "fireball", "unattributed_fireball",
                 "wither_skull", "bad_respawn_point" -> EXPLOSION;
            case "lightning_bolt" -> LIGHTNING;
            case "magic", "indirect_magic", "dragon_breath", "sonic_boom" -> MAGIC;
            case "wither" -> WITHER;
            case "in_wall", "cramming" -> SUFFOCATION;
            case "falling_block", "falling_anvil", "falling_stalactite" -> CRUSHED;
            case "cactus", "sweet_berry_bush" -> CACTUS;
            case "thorns" -> THORNS;
            case "arrow", "trident", "mob_projectile", "spit", "thrown", "wind_charge", "spear" -> PROJECTILE;
            default -> NONE;
        };
    }
}
