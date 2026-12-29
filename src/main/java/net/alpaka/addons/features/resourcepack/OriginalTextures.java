package net.alpaka.addons.features.resourcepack;

import com.google.common.collect.ImmutableList;
import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.market.ItemIcons;
import net.alpaka.addons.features.market.LegacyItems;
import net.alpaka.addons.utils.ItemData;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ResolvableProfile;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Original Textures, a setting of Cache Resource Pack: SkyBlock without Hypixel's resource pack
 * showing, in vanilla's textures or those of the player's own packs.
 *
 * The pack is not refused. It is downloaded and loaded like always, so what the server hears about
 * it stays true, and what only the pack has - stat icons in the font, mob models, items that never
 * had another look - keeps working instead of turning into boxes and purple squares. It just no
 * longer covers anything:
 * <ul>
 *   <li>its place is under vanilla's own resources instead of above every pack, so the tooltip,
 *       armor icons, text colors, item shader and title screen it replaces are vanilla's or the
 *       player's again ({@link #arrange});</li>
 *   <li>an item wearing one of its models is drawn as the item it is underneath, and one that
 *       Hypixel turned into paper for the pack as what it was before, from a list the mod brings
 *       (tools/BuildOriginalLooks.py; {@link #model});</li>
 *   <li>its tooltip frames, one per rarity, are the plain one ({@link #tooltipStyle}).</li>
 * </ul>
 * Whatever the player's own packs bring under the pack's names is left alone: a pack made to restyle
 * Hypixel's items is meant to be seen.
 */
public final class OriginalTextures {
    static final String NAMESPACE = "hypixel_skyblock";
    private static final String LIST = "/assets/alpaka/original_looks.tsv";
    private static final Identifier ARROW = Identifier.withDefaultNamespace("arrow");
    /** The swords a Blaze Slayer dagger turns into with its attunement: Ashen, Auric, Spirit, Crystal. */
    private static final Identifier[] ATTUNEMENTS = {
            Identifier.withDefaultNamespace("stone_sword"), Identifier.withDefaultNamespace("golden_sword"),
            Identifier.withDefaultNamespace("iron_sword"), Identifier.withDefaultNamespace("diamond_sword")};

    /** What an item looked like: its item model, and for a head the texture it wears. */
    record Look(Identifier model, String skin) {}

    /** The looks by SkyBlock id, and by the pack's model for items in menus, which often have no id. */
    record Looks(Map<String, Look> byId, Map<String, Look> byModel) {}

    /** Read when the first item asks. */
    private static final class Listed {
        static final Looks LOOKS = read();
    }

    /** Head textures as profiles, built once each; only touched on the render thread. */
    private static final Map<String, ResolvableProfile> PROFILES = new HashMap<>();

    /** What the player's own packs bring under the pack's names; see {@link #ownPaths}. */
    private static volatile Set<String> own = Set.of();
    /** Whether the loaded pack was put under vanilla's resources; null while there is none. */
    private static volatile Boolean placedBelow;

    private OriginalTextures() {}

    public static boolean enabled() {
        return AlpakaConfig.instance.cacheResourcePackEnabled && AlpakaConfig.instance.originalTextures;
    }

    // ---- The pack's place ------------------------------------------------------------------------

    /** The packs of a resource load, lowest first, before the game reads them. */
    public static List<PackResources> onPacksOpened(List<PackResources> packs) {
        Set<String> skyblock = skyblockPacks(packs);
        if (skyblock.isEmpty()) {
            placedBelow = null;
            own = Set.of();
            return packs;
        }
        boolean below = enabled();
        placedBelow = below;
        own = ownPaths(packs, skyblock);
        return below ? arrange(packs, skyblock) : packs;
    }

    /**
     * The ids of the server packs that are SkyBlock's, which its namespace tells. Packs of
     * Hypixel's other games stay as they are.
     */
    static Set<String> skyblockPacks(List<PackResources> packs) {
        Set<String> ids = new HashSet<>();
        for (PackResources pack : packs) {
            if (pack.packId().startsWith("server/") && pack.getNamespaces(PackType.CLIENT_RESOURCES).contains(NAMESPACE)) {
                ids.add(pack.packId());
            }
        }
        return ids;
    }

    /** SkyBlock's pack first, where everything else covers it. Its overlays carry its id and go with it. */
    static List<PackResources> arrange(List<PackResources> packs, Set<String> skyblock) {
        List<PackResources> lowest = new ArrayList<>();
        List<PackResources> rest = new ArrayList<>();
        for (PackResources pack : packs) (skyblock.contains(pack.packId()) ? lowest : rest).add(pack);
        return ImmutableList.<PackResources>builder().addAll(lowest).addAll(rest).build();
    }

    /**
     * What the other packs bring under SkyBlock's namespace, as paths without folder and ending:
     * the item definition, model and texture of an item share one ("item/jacob/jacobs_ticket"), so
     * a pack that only has the texture counts as well.
     */
    static Set<String> ownPaths(List<PackResources> packs, Set<String> skyblock) {
        Set<String> paths = new HashSet<>();
        for (PackResources pack : packs) {
            if (skyblock.contains(pack.packId()) || !pack.getNamespaces(PackType.CLIENT_RESOURCES).contains(NAMESPACE)) continue;
            for (String folder : new String[] {"items", "models", "textures"}) {
                pack.listResources(PackType.CLIENT_RESOURCES, NAMESPACE, folder, (id, resource) -> {
                    String path = id.getPath().substring(folder.length() + 1);
                    int ending = path.indexOf('.', path.lastIndexOf('/') + 1);
                    paths.add(ending < 0 ? path : path.substring(0, ending));
                });
            }
        }
        return Set.copyOf(paths);
    }

    /**
     * Loads the resources again once the pack's place no longer fits the settings, whatever changed
     * them: either switch, a reset or an imported config.
     */
    public static void tick(Minecraft minecraft) {
        Boolean below = placedBelow;
        if (below != null && below != enabled() && minecraft.gui.overlay() == null) minecraft.reloadResourcePacks();
    }

    // ---- Items and tooltips ----------------------------------------------------------------------

    /** The model to draw the item with instead of the one it asks for, which it may well stay. */
    public static Identifier model(ItemStack stack, Identifier model) {
        if (!hides(model)) return model;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = data == null ? null : ItemData.view(data);
        if (tag != null) {
            int attunement = tag.getIntOr("td_attune_mode", -1);
            if (attunement >= 0 && attunement < ATTUNEMENTS.length) return ATTUNEMENTS[attunement];
            if (tag.contains("quiver_arrow")) return ARROW;
        }
        Look look = look(Listed.LOOKS, tag == null ? "" : tag.getStringOr("id", ""), model);
        if (look != null) return look.model();
        // Paper that is not listed never was anything else: it keeps the pack's look.
        if (stack.is(Items.PAPER)) return model;
        Identifier plain = stack.getItem().components().get(DataComponents.ITEM_MODEL);
        return plain == null ? model : plain;
    }

    /** The texture for a head that carries none itself, because Hypixel sends paper in its place. */
    public static ResolvableProfile headProfile(ItemStack stack, ResolvableProfile profile) {
        if (profile != null) return profile;
        Identifier model = stack.get(DataComponents.ITEM_MODEL);
        if (!hides(model)) return null;
        Look look = look(Listed.LOOKS, ItemData.id(stack), model);
        return look == null || look.skin() == null ? null
                : PROFILES.computeIfAbsent(look.skin(), skin -> ItemIcons.profile(textureValue(skin)));
    }

    /** The tooltip style to draw; null is the plain one. */
    public static Identifier tooltipStyle(Identifier style) {
        if (style == null || !NAMESPACE.equals(style.getNamespace()) || !enabled()) return style;
        return own.contains("gui/sprites/tooltip/" + style.getPath() + "_background") ? style : null;
    }

    /** Whether it is one of the pack's item models - its mobs are models too - and not to be seen. */
    private static boolean hides(Identifier model) {
        return model != null && NAMESPACE.equals(model.getNamespace()) && model.getPath().startsWith("item/")
                && enabled() && !own.contains(model.getPath());
    }

    static Look look(Looks looks, String id, Identifier model) {
        Look byId = looks.byId().get(id);
        return byId != null ? byId : looks.byModel().get(model.getPath());
    }

    /** A head's texture property, which wraps the address of the texture. */
    static String textureValue(String skin) {
        String json = "{\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/" + skin + "\"}}}";
        return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    // ---- The list --------------------------------------------------------------------------------

    static Looks read() {
        try (InputStream in = OriginalTextures.class.getResourceAsStream(LIST)) {
            if (in == null) throw new IOException("not in the jar");
            return parse(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList());
        } catch (IOException | RuntimeException e) {
            AlpakaAddons.LOGGER.error("Could not read {}; paper items keep Hypixel's look", LIST, e);
            return new Looks(Map.of(), Map.of());
        }
    }

    /** One item per line: SkyBlock id, the pack's model, 1.8 material, damage value and head texture. */
    static Looks parse(List<String> lines) {
        Map<String, Look> byId = new HashMap<>();
        Map<String, Look> byModel = new HashMap<>();
        for (String line : lines) {
            String[] parts = line.split("\t");
            if (parts.length < 4) continue;
            Look look = new Look(Identifier.withDefaultNamespace(LegacyItems.modernId(parts[2], Integer.parseInt(parts[3]))),
                    parts.length > 4 ? parts[4] : null);
            byId.put(parts[0], look);
            byModel.putIfAbsent("item/" + parts[1], look);
        }
        return new Looks(byId, byModel);
    }
}
