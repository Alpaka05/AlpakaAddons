package net.alpaka.addons.features.market;

import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;

import java.util.List;

/**
 * Hypixel's sign prompts in the input bar, on signs written locally the way Hypixel writes them,
 * for the screenshot tour: the input bar can be looked at without a server. Nothing here is sent
 * anywhere.
 */
public final class MarketPreview {
    private MarketPreview() {}

    // ---- The input bar --------------------------------------------------------------------------

    /** The input bar on a sign with these four lines, written like one of Hypixel's prompts. */
    public static MarketInputScreen input(String[] lines, MarketKind context, String typed) {
        Minecraft mc = Minecraft.getInstance();
        BlockPos pos = mc.player.blockPosition().above(2);
        SignBlockEntity sign = new SignBlockEntity(pos, Blocks.OAK_SIGN.defaultBlockState());
        sign.setLevel(mc.level);
        SignText.Mutable text = SignText.EMPTY.asMutable();
        for (int i = 0; i < 4; i++) text = text.setLine(i, Component.literal(lines[i]));
        sign.setText(text.asImmutable(), SignTextSlot.FRONT);
        sign.setAllowedPlayerEditor(mc.player.getUUID());
        if (context == MarketKind.AUCTION_HOUSE && Markets.recentSearches(context).isEmpty()) {
            for (String q : List.of("juju shortbow", "terminator", "aotv", "hyperion")) Markets.rememberSearch(context, q);
        }
        if (context == MarketKind.AUCTION_HOUSE && Markets.recentPrices(context).isEmpty()) {
            for (double p : new double[] {450_000_000, 439_000_000}) Markets.rememberPrice(context, p);
        }
        MarketInputScreen screen = new MarketInputScreen(sign, SignTextSlot.FRONT, false, SignPrompt.of(lines), context);
        return typed == null ? screen : screen.typed(typed);
    }

    /** The price sign of "Create BIN Auction", as Hypixel writes it, with this typed. */
    public static MarketInputScreen binPrice(String typed) {
        Markets.menuOpened("Create BIN Auction");
        LowestBin.devSelling(new LowestBin.Item("HYPERION", null, 1, "Hyperion"), 444_000_000);
        return input(new String[] {"", "^^^^^^^^^^^^^^^", "Your auction", "starting bid"}, MarketKind.AUCTION_HOUSE, typed);
    }

    /**
     * Opens a sign with these lines the way the game opens one Hypixel sends - through the player's
     * sign opening, where the input bar hooks in - so the tour sees whether it is recognised.
     */
    public static void openLikeHypixel(String[] lines) {
        Minecraft mc = Minecraft.getInstance();
        MarketInputScreen made = input(lines, null, null);
        Markets.devAnywhere = true;
        try {
            mc.player.openTextEdit(made.sign(), SignTextSlot.FRONT);
        } finally {
            Markets.devAnywhere = false;
        }
    }
}
