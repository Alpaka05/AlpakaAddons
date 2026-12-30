package net.alpaka.addons.features.resourcepack;

import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OriginalTexturesTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** A pack with these files under assets/, as far as the feature looks at one. */
    private static PackResources pack(String id, String... files) {
        return (PackResources) Proxy.newProxyInstance(PackResources.class.getClassLoader(), new Class<?>[] {PackResources.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "packId", "toString" -> id;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "getNamespaces" -> {
                        assertEquals(PackType.CLIENT_RESOURCES, args[0]);
                        yield Set.copyOf(List.of(files).stream().map(f -> f.substring(0, f.indexOf('/'))).distinct().toList());
                    }
                    case "listResources" -> {
                        String prefix = args[1] + "/" + args[2] + "/";
                        for (String file : files) {
                            if (file.startsWith(prefix)) {
                                ((PackResources.ResourceOutput) args[3]).accept(
                                        Identifier.fromNamespaceAndPath((String) args[1], file.substring(file.indexOf('/') + 1)), null);
                            }
                        }
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    @Test
    void skyblocksPackAndItsOverlaysGoUnderEverythingElse() {
        PackResources vanilla = pack("vanilla", "minecraft/textures/a.png");
        PackResources mine = pack("file/mine", "minecraft/textures/a.png");
        PackResources lobby = pack("server/00000001/x", "pack/models/npc.json");
        PackResources skyblock = pack("server/00000000/y", "minecraft/textures/a.png", "hypixel_skyblock/items/item/a.json");
        PackResources overlay = pack("server/00000000/y", "minecraft/shaders/core/item.fsh");
        List<PackResources> packs = List.of(vanilla, mine, lobby, skyblock, overlay);
        Set<String> ids = OriginalTextures.skyblockPacks(packs);
        assertEquals(Set.of("server/00000000/y"), ids);
        assertEquals(List.of(skyblock, overlay, vanilla, mine, lobby), OriginalTextures.arrange(packs, ids));
    }

    @Test
    void aPlayersPackForSkyblocksNamesIsNotTheServersPack() {
        assertTrue(OriginalTextures.skyblockPacks(List.of(pack("file/classic", "hypixel_skyblock/items/item/a.json"))).isEmpty());
    }

    @Test
    void whatThePlayersPacksRestyleIsKnownByItsPath() {
        List<PackResources> packs = List.of(
                pack("server/00000000/y", "hypixel_skyblock/items/item/not_mine.json"),
                pack("file/mine", "hypixel_skyblock/items/item/jacob/jacobs_ticket.json", "hypixel_skyblock/textures/item/b.png",
                        "hypixel_skyblock/textures/item/c.png.mcmeta",
                        "hypixel_skyblock/textures/gui/sprites/tooltip/epic_background.png"));
        assertEquals(Set.of("item/jacob/jacobs_ticket", "item/b", "item/c", "gui/sprites/tooltip/epic_background"),
                OriginalTextures.ownPaths(packs, OriginalTextures.skyblockPacks(packs)));
    }

    @Test
    void anItemIsFoundByItsIdAndInMenusByItsModel() {
        OriginalTextures.Looks looks = OriginalTextures.parse(List.of(
                "JACOBS_TICKET\tjacob/jacobs_ticket\tname_tag\t0", "SOME_HEAD\tmisc/head\tskull_item\t3\tabc123", "broken line"));
        Identifier ticket = Identifier.parse("hypixel_skyblock:item/jacob/jacobs_ticket");
        assertEquals("minecraft:name_tag", OriginalTextures.look(looks, "", ticket).model().toString());
        OriginalTextures.Look head = OriginalTextures.look(looks, "SOME_HEAD", ticket);
        assertEquals("minecraft:player_head", head.model().toString());
        assertEquals("abc123", head.skin());
        assertNull(OriginalTextures.look(looks, "UNKNOWN", Identifier.parse("hypixel_skyblock:item/unknown")));
    }

    @Test
    void theListOnlyNamesItemsThisMinecraftHas() {
        OriginalTextures.Looks looks = OriginalTextures.read();
        assertTrue(looks.byId().size() > 900, "only " + looks.byId().size() + " items");
        looks.byId().forEach((id, look) -> {
            assertTrue(BuiltInRegistries.ITEM.containsKey(look.model()), id + " was a " + look.model());
            if (look.model().getPath().equals("player_head")) {
                assertTrue(look.skin() != null && look.skin().matches("[0-9a-f]{50,64}"), id + " has no head texture");
            }
        });
    }

    @Test
    void aHeadsTextureIsWrappedTheWayMinecraftReadsIt() {
        assertEquals("{\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/abc\"}}}",
                new String(Base64.getDecoder().decode(OriginalTextures.textureValue("abc")), StandardCharsets.UTF_8));
    }
}
