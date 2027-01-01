package net.alpaka.addons.features.sound;

import net.alpaka.addons.config.AlpakaConfig;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.core.Holder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

public class CustomSoundFeature {
    public static SoundEvent BUTTON_CLICK_SOUND;
    public static SoundEvent BLAZE_DEATH_SOUND;
    public static SoundEvent INVENTORY_CLICK_SOUND;
    public static SoundEvent INVENTORY_OPEN_SOUND;
    public static SoundEvent INVENTORY_CLOSE_SOUND;
    public static SoundEvent DAMAGE_SOUND;
    public static SoundEvent HEARTBEAT_SOUND;
    public static SoundEvent BOSS_SPAWN_SOUND;
    public static SoundEvent ZOMBIE_REMEDY_SOUND;
    public static SoundEvent SUCCESSFUL_HIT_SOUND;
    public static SoundEvent HOTBAR_EQUIP_SOUND;
    public static SoundEvent RARE_DROP_SOUND;
    public static SoundEvent INSANE_DROP_SOUND;
    /**
     * The chimes under every notification, one of which plays; see AlpakaNotifications. Indexed by
     * the config's notificationSoundIndex; the order matches AlpakaNotifications.SOUND_NAMES.
     */
    public static SoundEvent[] NOTIFICATION_SOUNDS = new SoundEvent[0];
    /**
     * Stand-ins for Hypixel's Etherwarp cue, played by EtherwarpOverlayFeature under its own toggle.
     * Indexed by the config's etherwarpSoundIndex; the order matches EtherwarpOverlayFeature.SOUND_NAMES.
     */
    public static SoundEvent[] ETHERWARP_SOUNDS = new SoundEvent[0];
    /** The Hit Markers' hit and kill sounds, played by HitMarkerFeature under its own switch. */
    public static SoundEvent HIT_MARKER_SOUND;
    public static SoundEvent HIT_MARKER_KILL_SOUND;

    private static long lastHeartbeatTime = 0;
    private static int lastSelectedSlot = -1;
    /** The player the hotbar slot belongs to; a new one (join, server switch, respawn) starts over. */
    private static LocalPlayer hotbarPlayer;
    /**
     * Ticks after a new player during which slot changes are the server's, not the player's: it sends
     * the held slot shortly after the join, which should not sound like equipping something.
     */
    private static final int HOTBAR_SETTLE_TICKS = 20;
    private static int hotbarSettleTicks = 0;

    public static void register() {
        BUTTON_CLICK_SOUND = registerSound("alpaka:button_click");
        BLAZE_DEATH_SOUND = registerSound("alpaka:blaze_death");
        INVENTORY_CLICK_SOUND = registerSound("alpaka:inventory_click");
        INVENTORY_OPEN_SOUND = registerSound("alpaka:inventory_open");
        INVENTORY_CLOSE_SOUND = registerSound("alpaka:inventory_close");
        DAMAGE_SOUND = registerSound("alpaka:player_hurt");
        HEARTBEAT_SOUND = registerSound("alpaka:heartbeat");
        BOSS_SPAWN_SOUND = registerSound("alpaka:boss_spawn");
        ZOMBIE_REMEDY_SOUND = registerSound("alpaka:zombie_remedy");
        SUCCESSFUL_HIT_SOUND = registerSound("alpaka:successful_hit");
        HOTBAR_EQUIP_SOUND = registerSound("alpaka:hotbar_equip");
        RARE_DROP_SOUND = registerSound("alpaka:rare_drop");
        INSANE_DROP_SOUND = registerSound("alpaka:insane_drop");
        NOTIFICATION_SOUNDS = new SoundEvent[] {
                registerSound("alpaka:notification_falling"),
                registerSound("alpaka:notification_warm"),
                registerSound("alpaka:notification_chord"),
                registerSound("alpaka:notification_muted"),
                registerSound("alpaka:notification_wood"),
                registerSound("alpaka:notification_drop"),
        };
        ETHERWARP_SOUNDS = new SoundEvent[] {
                registerSound("alpaka:etherwarp"),
                registerSound("alpaka:etherwarp_pling"),
                registerSound("alpaka:etherwarp_thud"),
                registerSound("alpaka:etherwarp_chime"),
                registerSound("alpaka:etherwarp_pop"),
        };
        HIT_MARKER_SOUND = registerSound("alpaka:hit_marker");
        HIT_MARKER_KILL_SOUND = registerSound("alpaka:hit_marker_kill");

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player != hotbarPlayer) {
                hotbarPlayer = client.player;
                lastSelectedSlot = -1;
                hotbarSettleTicks = HOTBAR_SETTLE_TICKS;
            }
            if (!AlpakaConfig.instance.customSoundsEnabled) {
                lastSelectedSlot = -1;
                return;
            }
            if (client.player != null && client.level != null) {
                LocalPlayer player = client.player;

                // 1. Low Health Heartbeat (only in Survival/Adventure mode when low HP and alive)
                if (AlpakaConfig.instance.customSoundLowHpHeartbeat && !player.isCreative() && !player.isSpectator() && player.isAlive()) {
                    float healthRatio = player.getHealth() / player.getMaxHealth();
                    if (healthRatio > 0 && healthRatio <= AlpakaConfig.instance.lowHpHeartbeatThreshold) {
                        long now = System.currentTimeMillis();
                        if (now - lastHeartbeatTime >= 900) {
                            lastHeartbeatTime = now;
                            playHeartbeatSound();
                        }
                    }
                }

                // 2. Hotbar Slot Equip Sound
                int currentSlot = player.getInventory().getSelectedSlot();
                if (hotbarSettleTicks > 0) {
                    hotbarSettleTicks--;
                } else if (lastSelectedSlot != -1 && currentSlot != lastSelectedSlot) {
                    playHotbarEquipSound();
                }
                lastSelectedSlot = currentSlot;
            }
        });
    }

    private static SoundEvent registerSound(String path) {
        Identifier id = Identifier.parse(path);
        SoundEvent event = SoundEvent.createVariableRangeEvent(id);
        Registry.register(BuiltInRegistries.SOUND_EVENT, id, event);
        return event;
    }

    public static void playButtonClickSound() {
        if (!AlpakaConfig.instance.customSoundButtonClick) return;
        playSound(BUTTON_CLICK_SOUND, AlpakaConfig.instance.customSoundButtonClickVolume);
    }

    public static void playBlazeDeathSound() {
        if (!AlpakaConfig.instance.customSoundBlazeDeath) return;
        playSound(BLAZE_DEATH_SOUND, AlpakaConfig.instance.customSoundBlazeDeathVolume);
    }

    public static void playInventoryClickSound() {
        if (!AlpakaConfig.instance.customSoundInventoryClick) return;
        playSound(INVENTORY_CLICK_SOUND, AlpakaConfig.instance.customSoundInventoryClickVolume);
    }

    /**
     * The custom hurt sound, for when the server plays the hurt sound itself rather than letting
     * {@code Player.getHurtSound} choose it. See the player-hurt branch in SoundEngineMixin.
     */
    public static void playDamageSound() {
        if (!AlpakaConfig.instance.customSoundPlayerHurt) return;
        playSound(DAMAGE_SOUND, AlpakaConfig.instance.customSoundPlayerHurtVolume);
    }

    public static void playHeartbeatSound() {
        if (!AlpakaConfig.instance.customSoundLowHpHeartbeat) return;
        playSound(HEARTBEAT_SOUND, AlpakaConfig.instance.customSoundLowHpHeartbeatVolume);
    }

    public static void playBossSpawnSound() {
        if (!AlpakaConfig.instance.customSoundNotification) return;
        playSound(BOSS_SPAWN_SOUND, AlpakaConfig.instance.customSoundNotificationVolume);
    }

    public static void playInventoryOpenSound() {
        if (!AlpakaConfig.instance.customSoundInventoryOpenClose) return;
        playSound(INVENTORY_OPEN_SOUND, AlpakaConfig.instance.customSoundInventoryOpenCloseVolume);
    }

    public static void playInventoryCloseSound() {
        if (!AlpakaConfig.instance.customSoundInventoryOpenClose) return;
        playSound(INVENTORY_CLOSE_SOUND, AlpakaConfig.instance.customSoundInventoryOpenCloseVolume);
    }

    public static void playZombieRemedySound() {
        if (!AlpakaConfig.instance.customSoundZombieRemedy) return;
        playSound(ZOMBIE_REMEDY_SOUND, AlpakaConfig.instance.customSoundZombieRemedyVolume);
    }

    public static void playHitSound() {
        if (!AlpakaConfig.instance.customSoundSuccessfulHit) return;
        playSound(SUCCESSFUL_HIT_SOUND, AlpakaConfig.instance.customSoundSuccessfulHitVolume);
    }

    public static void playHotbarEquipSound() {
        if (!AlpakaConfig.instance.customSoundHotbarScroll) return;
        playSound(HOTBAR_EQUIP_SOUND, AlpakaConfig.instance.customSoundHotbarScrollVolume);
    }

    /**
     * The hotbar swap sound for the command wheel's hover. It has its own switch in the wheel's
     * settings, so it plays even while the custom sounds are off, at the hotbar sound's volume.
     */
    public static void playCommandWheelHoverSound() {
        if (!AlpakaConfig.instance.commandWheelHoverSound) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getSoundManager() != null && HOTBAR_EQUIP_SOUND != null) {
            float vol = AlpakaConfig.instance.customSoundsVolume * AlpakaConfig.instance.customSoundHotbarScrollVolume;
            mc.getSoundManager().play(SimpleSoundInstance.forUI(Holder.direct(HOTBAR_EQUIP_SOUND), 1.0f, vol));
        }
    }

    /**
     * Whether the boss spawn sound plays when a slayer boss spawns. Its notice then stays silent,
     * so the two sounds don't play over each other.
     */
    public static boolean bossSpawnSoundPlays() {
        return AlpakaConfig.instance.customSoundsEnabled && AlpakaConfig.instance.customSoundNotification;
    }

    /**
     * The notification chime. It belongs to the notifications rather than to the custom sounds, so
     * it has its own switch and volume in Notification Customization and plays while the custom
     * sounds are off.
     */
    public static void playNotificationSound() {
        if (!AlpakaConfig.instance.notificationSound) return;
        playSelectedNotificationSound();
    }

    /** Plays the chosen chime even while the switch is off, for the choice in the settings. */
    public static void previewNotificationSound() {
        playSelectedNotificationSound();
    }

    private static void playSelectedNotificationSound() {
        playNotificationSound(AlpakaConfig.instance.notificationSoundIndex);
    }

    /**
     * Plays one of the notification sounds, at their volume, whatever is chosen for the
     * notifications: a Message Filter alert picks its own.
     */
    public static void playNotificationSound(int index) {
        // Checked first: before register() (and in unit tests) there is no sound and no game.
        SoundEvent[] sounds = NOTIFICATION_SOUNDS;
        if (sounds.length == 0) return;
        SoundEvent sound = sounds[Math.clamp(index, 0, sounds.length - 1)];
        float vol = AlpakaConfig.instance.notificationSoundVolume;
        if (sound == null || vol <= 0.0f) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;
        // Notices may be queued off the game thread; the sound manager is only used on it.
        mc.execute(() -> {
            if (mc.getSoundManager() != null) {
                mc.getSoundManager().play(SimpleSoundInstance.forUI(Holder.direct(sound), 1.0f, vol));
            }
        });
    }

    public static void playRareDropSound() {
        if (!AlpakaConfig.instance.customSoundRareDrop) return;
        playSound(RARE_DROP_SOUND, AlpakaConfig.instance.customSoundRareDropVolume);
    }

    public static void playInsaneDropSound() {
        if (!AlpakaConfig.instance.customSoundRareDrop) return;
        playSound(INSANE_DROP_SOUND, AlpakaConfig.instance.customSoundRareDropVolume);
    }

    /**
     * A Hit Markers sound. It belongs to the hit markers, with its own switch and volumes in their
     * settings, so it plays while the custom sounds are off.
     */
    public static void playHitMarkerSound(boolean kill, float pitch, float volume) {
        SoundEvent sound = kill ? HIT_MARKER_KILL_SOUND : HIT_MARKER_SOUND;
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getSoundManager() != null && sound != null && volume > 0.0f) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(Holder.direct(sound), pitch, volume));
        }
    }

    /**
     * Plays a sound for the Test Sound buttons in the settings, at the volume it would have in game,
     * even while its switch or the custom sounds are off, so a sound can be heard before turning it on.
     */
    public static void testSound(SoundEvent sound, float volume) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getSoundManager() != null && sound != null) {
            float vol = AlpakaConfig.instance.customSoundsVolume * volume;
            mc.getSoundManager().play(SimpleSoundInstance.forUI(Holder.direct(sound), 1.0f, vol));
        }
    }

    /** Plays at the sound's own volume, scaled by the shared custom sounds volume. */
    private static void playSound(SoundEvent sound, float volume) {
        if (!AlpakaConfig.instance.customSoundsEnabled) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getSoundManager() != null && sound != null) {
            float vol = AlpakaConfig.instance.customSoundsVolume * volume;
            mc.getSoundManager().play(SimpleSoundInstance.forUI(Holder.direct(sound), 1.0f, vol));
        }
    }
}
