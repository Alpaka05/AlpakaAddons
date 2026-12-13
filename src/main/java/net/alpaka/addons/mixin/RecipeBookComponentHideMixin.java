package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.alpaka.addons.features.skyblockinventory.SkyblockInventory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.world.inventory.RecipeBookMenu;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * SkyBlock Inventory's hidden recipe book: the inventory's book counts as closed whatever the
 * player's recipe book settings say. Decided when the screen is laid out, so the book never closes
 * through setVisible, which would store that and send it to the server; the settings stay as they
 * are and the book is back off SkyBlock.
 */
@Mixin(RecipeBookComponent.class)
public abstract class RecipeBookComponentHideMixin {
    @Shadow @Final protected RecipeBookMenu menu;

    @Unique private boolean alpaka$hidden;

    @Inject(method = "init", at = @At("HEAD"))
    private void alpaka$decideHidden(int width, int height, Minecraft minecraft, boolean widthTooNarrow, CallbackInfo ci) {
        alpaka$hidden = SkyblockInventory.hidesRecipeBook(menu);
    }

    @ModifyReturnValue(method = "isVisibleAccordingToBookData", at = @At("RETURN"))
    private boolean alpaka$hideRecipeBook(boolean open) {
        return open && !alpaka$hidden;
    }
}
