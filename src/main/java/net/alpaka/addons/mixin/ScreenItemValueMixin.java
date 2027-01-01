package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.alpaka.addons.client.gui.MenuMouse;
import net.alpaka.addons.features.chestvalue.ChestValuePanel;
import net.alpaka.addons.features.itemvalue.ItemValuePopup;
import net.alpaka.addons.features.storagepreview.StoragePreviewFreeze;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The Item Value popup over a menu, the Chest Value panel beside it (with the Profit Tracker under
 * both, when it only shows in menus), and a frozen Storage Preview: drawn after the menu and
 * before the tooltips, so they sit over the slots and under the tooltip of a slot beside them. The
 * popup comes last, above the panel it may be opened from. Listed after ScreenMixin, so both also
 * come out above the chat held open there with Chat Peek.
 */
@Mixin(Screen.class)
public abstract class ScreenItemValueMixin {

    @Inject(
        method = "extractRenderStateWithTooltipAndSubtitles",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;extractDeferredElements()V")
    )
    private void alpaka$itemValueOverMenu(GuiGraphicsExtractor graphicsExtractor, CallbackInfo ci) {
        net.alpaka.addons.features.profittracker.ProfitTrackerHudRenderer.renderOverMenu(graphicsExtractor, (Screen) (Object) this);
        ChestValuePanel.render(graphicsExtractor, (Screen) (Object) this);
        StoragePreviewFreeze.render(graphicsExtractor, (Screen) (Object) this);
        ItemValuePopup.render(graphicsExtractor);
    }

    /**
     * With the mouse on the popup, the panel or a frozen Storage Preview, the menu is drawn as if the mouse
     * were nowhere, so the slot under it neither lights up nor shows its tooltip through it.
     */
    @WrapOperation(method = "extractRenderStateWithTooltipAndSubtitles", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;extractBackground(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V")
    })
    private void alpaka$noMouseUnderItemValue(Screen screen, GuiGraphicsExtractor graphics, Operation<Void> original) {
        if (MenuMouse.covered(screen)) {
            graphics.extractWithoutMouse(() -> original.call(screen, graphics));
        } else {
            original.call(screen, graphics);
        }
    }
}
