package net.alpaka.addons.mixin;

import net.minecraft.client.gui.Hud;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** What is up above the hotbar, for the inventory HUD to clear it while attached there. */
@Mixin(Hud.class)
public interface HudOverlayAccessor {
    /** Ticks left on the action bar message; zero when none is showing. */
    @Accessor("overlayMessageTime")
    int alpaka$getOverlayMessageTime();

    /** The health the hearts are drawn for, which trails the real one after a hit. */
    @Accessor("displayHealth")
    int alpaka$getDisplayHealth();

    /** The mount whose hearts are drawn, or null. */
    @Invoker("getPlayerVehicleWithHealth")
    LivingEntity alpaka$getPlayerVehicleWithHealth();

    /** How many hearts a mount shows; zero for none. */
    @Invoker("getVehicleMaxHearts")
    int alpaka$getVehicleMaxHearts(LivingEntity vehicle);
}
