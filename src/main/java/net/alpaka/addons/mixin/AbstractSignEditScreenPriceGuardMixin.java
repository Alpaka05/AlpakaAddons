package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.alpaka.addons.features.market.SignPriceGuard;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Price Guard's two gates on the vanilla sign editor; see {@link SignPriceGuard}. Both only keep the
 * player's own answer back: Done does not close the editor yet, and a price nobody confirmed is taken
 * off the sign before vanilla sends its lines.
 */
@Mixin(AbstractSignEditScreen.class)
public class AbstractSignEditScreenPriceGuardMixin {
    /** At the call rather than the head: Skyblocker's calculator writes its result into the line there. */
    @WrapWithCondition(method = "onDone", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/Gui;setScreen(Lnet/minecraft/client/gui/screens/Screen;)V"))
    private boolean alpaka$holdPrice(Gui gui, Screen screen) {
        return SignPriceGuard.mayClose((AbstractSignEditScreen) (Object) this);
    }

    @Inject(method = "removed", at = @At("HEAD"))
    private void alpaka$dropUnconfirmedPrice(CallbackInfo ci) {
        SignPriceGuard.closing((AbstractSignEditScreen) (Object) this);
    }
}
