package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.alpaka.addons.features.rpghud.RpgHud;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * RPG HUD: takes vanilla's hearts, armor, food, air and mount hearts and the action bar line off the
 * screen while the mod's bars and chips stand in for them, and moves the held item's name above them.
 *
 * The hooks are optional, so they are built to fail safe one by one: the action bar is only hidden
 * once {@link RpgHud#onOverlayMessage} has been reached, which is what proves its text arrives at
 * the chips; without that hook the line simply stays. A missing hide hook leaves a vanilla element
 * next to the bars, which is ugly but loses nothing.
 */
@Mixin(Hud.class)
public abstract class RpgHudMixin {

    /** Every overlay message, Hypixel's action bar and client-side ones (the dismount hint, other mods) alike. */
    @Inject(method = "setOverlayMessage", at = @At("HEAD"))
    private void alpaka$rpgHudReadsOverlay(Component message, boolean animateColor, CallbackInfo ci) {
        RpgHud.onOverlayMessage(message);
    }

    @Inject(method = "extractOverlayMessage", at = @At("HEAD"), cancellable = true)
    private void alpaka$rpgHudNoActionBar(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        if (RpgHud.hidesActionBar()) ci.cancel();
    }

    /** Hearts, armor, food and air in one: the bars show health, the air is a chip. */
    @Inject(method = "extractPlayerHealth", at = @At("HEAD"), cancellable = true)
    private void alpaka$rpgHudNoHearts(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (RpgHud.active()) ci.cancel();
    }

    /** A mount's hearts would land in the bars; its health is a chip. */
    @Inject(method = "extractVehicleHealth", at = @At("HEAD"), cancellable = true)
    private void alpaka$rpgHudNoMountHearts(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (RpgHud.active()) ci.cancel();
    }

    /**
     * The held item's name, lifted above the chips. While a second chip row is up it uses that
     * line, and the name - shown for two seconds after a switch - stays away for that time.
     */
    @WrapMethod(method = "extractSelectedItemName")
    private void alpaka$rpgHudLiftsItemName(GuiGraphicsExtractor graphics, Operation<Void> original) {
        int lift = RpgHud.itemNameLift();
        if (lift == 0) {
            original.call(graphics);
            return;
        }
        if (RpgHud.getOverflowRows() > 0) return;
        graphics.pose().pushMatrix();
        graphics.pose().translate(0.0f, -lift);
        original.call(graphics);
        graphics.pose().popMatrix();
    }
}
