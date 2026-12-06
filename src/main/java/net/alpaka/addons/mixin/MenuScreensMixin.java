package net.alpaka.addons.mixin;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.dungeon.terminal.TerminalScreen;
import net.alpaka.addons.features.dungeon.terminal.TerminalSession;
import net.alpaka.addons.features.market.Markets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Opens the F7/M7 terminals in the terminal window with the Custom Terminal GUI, instead of the
 * vanilla chest screen. The chest itself is made exactly as vanilla makes it; only the screen showing
 * it differs. Every other menu is left to vanilla. Also notes whether a menu belongs to the Auction
 * House or the Bazaar, for the sign input's searches.
 */
@Mixin(MenuScreens.class)
public class MenuScreensMixin {
    @Inject(method = "create", at = @At("HEAD"), cancellable = true)
    private static <T extends AbstractContainerMenu> void alpaka$openMarket(MenuType<T> type, Minecraft minecraft, int containerId,
                                                                          Component title, CallbackInfo ci) {
        boolean terminals = AlpakaConfig.instance.terminalSolversEnabled;
        // Before anything replaces it: whether an open terminal is being swapped for a new window.
        if (terminals) TerminalSession.beforeMenuOpens(minecraft);
        Markets.menuOpening(type, minecraft, containerId, title);
        if (terminals && TerminalScreen.tryOpen(type, minecraft, containerId, title)) {
            ci.cancel();
        }
    }

    /**
     * A chest vanilla opened in its own screen: a terminal gets its session here (the custom window
     * starts its own). Not reached when the head above took the chest over.
     */
    @Inject(method = "create", at = @At("RETURN"))
    private static <T extends AbstractContainerMenu> void alpaka$vanillaMenuOpened(MenuType<T> type, Minecraft minecraft,
                                                                                 int containerId, Component title,
                                                                                 CallbackInfo ci) {
        TerminalSession.onVanillaMenuOpened(minecraft, containerId, title);
    }
}
