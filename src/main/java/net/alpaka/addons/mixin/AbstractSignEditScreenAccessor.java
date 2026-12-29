package net.alpaka.addons.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * The sign editor's four lines, for the market input bar: it writes the answer into them, and
 * vanilla sends them when the editor closes, as it does for a sign typed on by hand. Writing one
 * line and the color they are drawn in are for Price Guard, which puts a suggested price on the sign.
 */
@Mixin(AbstractSignEditScreen.class)
public interface AbstractSignEditScreenAccessor {
    @Accessor("messages")
    String[] alpaka$messages();

    @Accessor("textColor")
    int alpaka$textColor();

    /** Writes a line of the sign, as typing in its field does. */
    @Invoker("setMessage")
    void alpaka$setMessage(int line, String message);
}
