package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.alpaka.addons.features.skyblockinventory.SkyblockInventory;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.AbstractRecipeBookScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** SkyBlock Inventory's hidden recipe book: the green book button is not added either. */
@Mixin(AbstractRecipeBookScreen.class)
public abstract class AbstractRecipeBookScreenHideMixin {

    @WrapOperation(method = "initButton", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/inventory/AbstractRecipeBookScreen;addRenderableWidget(Lnet/minecraft/client/gui/components/events/GuiEventListener;)Lnet/minecraft/client/gui/components/events/GuiEventListener;"))
    private GuiEventListener alpaka$hideRecipeButton(AbstractRecipeBookScreen<?> screen, GuiEventListener button, Operation<GuiEventListener> original) {
        if (SkyblockInventory.hidesRecipeBook(((AbstractContainerScreen<?>) screen).getMenu())) return button;
        return original.call(screen, button);
    }
}
