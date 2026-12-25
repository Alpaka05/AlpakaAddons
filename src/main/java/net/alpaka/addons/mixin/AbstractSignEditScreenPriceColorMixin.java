package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.alpaka.addons.features.market.SignPriceGuard;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Writes a price that Price Guard warns about in red on the sign. */
@Mixin(AbstractSignEditScreen.class)
public class AbstractSignEditScreenPriceColorMixin {
    /** Darker than the menus' red, which is made for dark panels and hard to read on oak. */
    @Unique
    private static final int PRICE_GUARD_RED = 0xFFA80000;

    /** The first use of the color, for the lines' text; the later ones draw the cursor. */
    @ModifyExpressionValue(method = "extractSignText", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/gui/screens/inventory/AbstractSignEditScreen;textColor:I", ordinal = 0))
    private int alpaka$markPrice(int color, @Local(ordinal = 0) String line) {
        return SignPriceGuard.marks((AbstractSignEditScreen) (Object) this, line) ? PRICE_GUARD_RED : color;
    }
}
