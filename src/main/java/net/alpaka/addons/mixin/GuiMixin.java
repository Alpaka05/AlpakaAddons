package net.alpaka.addons.mixin;

import net.alpaka.addons.features.guifade.GuiFadeTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.alpaka.addons.features.chat.ChatOverHud;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Watches screens open and close, and puts the chat over the finished HUD.
 *
 * Since 26.2 the current screen lives on {@link Gui} rather than on {@link Minecraft}: Gui.setScreen
 * is the single place every screen change passes through.
 */
@Mixin(Gui.class)
public abstract class GuiMixin {
    @Shadow private Screen screen;

    @Inject(method = "setScreen", at = @At("HEAD"))
    private void onSetScreen(Screen screen, CallbackInfo ci) {
        Screen oldScreen = this.screen;

        boolean isOldInventory = oldScreen instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen
            || oldScreen instanceof net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
        boolean isNewInventory = screen instanceof net.minecraft.client.gui.screens.inventory.InventoryScreen
            || screen instanceof net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;

        GuiFadeTracker.onScreenChange(oldScreen != null, screen != null, isNewInventory);

        if (isOldInventory && !isNewInventory) {
            net.alpaka.addons.features.sound.CustomSoundFeature.playInventoryCloseSound();
        } else if (!isOldInventory && isNewInventory) {
            net.alpaka.addons.features.sound.CustomSoundFeature.playInventoryOpenSound();
        }
    }

    /** Better Chat: the chat goes on top of the finished HUD; see ChatOverHud. */
    @WrapOperation(
            method = "extractRenderState",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Hud;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V")
    )
    private void alpaka$chatAfterHud(Hud hud, GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, Operation<Void> original) {
        original.call(hud, graphics, deltaTracker);
        ChatOverHud.extractAfterHud(hud, graphics, deltaTracker);
    }
}
