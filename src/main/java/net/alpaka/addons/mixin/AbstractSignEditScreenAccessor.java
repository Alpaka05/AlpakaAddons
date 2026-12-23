package net.alpaka.addons.mixin;

import net.minecraft.client.gui.font.TextFieldHelper;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * The sign editor's four lines, for the market input bar: it writes the answer into them, and
 * vanilla sends them when the editor closes, as it does for a sign typed on by hand. The line being
 * edited and its cursor are for Price Guard, which puts a suggested price on the sign.
 */
@Mixin(AbstractSignEditScreen.class)
public interface AbstractSignEditScreenAccessor {
    @Accessor("messages")
    String[] alpaka$messages();

    @Accessor("line")
    int alpaka$getLine();

    @Accessor("line")
    void alpaka$setLine(int line);

    @Accessor("signField")
    TextFieldHelper alpaka$signField();

    /** Writes the line being edited, as typing does. */
    @Invoker("setMessage")
    void alpaka$setMessage(String message);
}
