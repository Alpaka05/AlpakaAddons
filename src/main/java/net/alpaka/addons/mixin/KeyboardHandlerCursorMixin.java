package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.InputType;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Keeps the mouse cursor in the mod's own screens. Since 26.4 a press of Tab, an arrow, Enter or
 * space means the player moves through a screen with the keyboard, and the cursor is hidden until
 * the mouse is moved again. The mod's screens have nothing to move through that way, but fields to
 * type into, where a space made the cursor go.
 */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerCursorMixin {
    @WrapWithCondition(method = "keyPress", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Minecraft;setLastInputType(Lnet/minecraft/client/InputType;)V"))
    private boolean alpaka$keepCursorInOwnScreens(Minecraft minecraft, InputType type) {
        Screen screen = minecraft.gui.screen();
        return screen == null || !screen.getClass().getName().startsWith("net.alpaka.addons.");
    }
}
