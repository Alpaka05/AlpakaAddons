package net.alpaka.addons.client;

import net.alpaka.addons.client.hud.HudEditorScreen;
import net.alpaka.addons.features.inventoryhud.InventoryHudFeature;
import net.alpaka.addons.features.dungeon.terminal.TerminalKind;
import net.alpaka.addons.features.dungeon.terminal.TerminalPractice;
import net.alpaka.addons.features.slayer.SlayerDropTracker;
import net.alpaka.addons.utils.AlpakaDiagnostics;
import net.alpaka.addons.features.sound.CustomSoundFeature;
import net.alpaka.addons.features.wheel.CommandWheelFeature;
import net.alpaka.addons.features.zoom.ZoomFeature;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.alpaka.addons.config.AlpakaConfig;
import net.minecraft.client.Minecraft;


public class AlpakaClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        // Before anything else reads them. The slayer record is loaded separately because it is keyed
        // by account and Skyblock profile rather than by instance; see AlpakaStats.
        AlpakaConfig.load();
        // Once the game is up, settings outside their slider's range are brought back inside it;
        // see AlpakaConfigRegistry.clampStoredValues for why not here.
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STARTED.register(
                client -> net.alpaka.addons.client.gui.AlpakaConfigRegistry.clampStoredValues());
        net.alpaka.addons.features.profile.PlayerNameSuggestions.register();
        // A player who used the Profile Dashboard before gets its login renewed in the background,
        // so the first opening doesn't wait for it.
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STARTED.register(
                client -> net.alpaka.addons.features.profile.ProfileApi.warmUpLogin());
        net.alpaka.addons.config.AlpakaStats.load();
        net.alpaka.addons.AlpakaAddons.LOGGER.info("Alpaka Addons {} loaded", net.alpaka.addons.utils.ModVersion.mod());
        // Has to run here, before the game first scans its resource packs, so the cached server
        // pack joins that first load instead of costing a second one.
        net.alpaka.addons.features.resourcepack.ServerPackCache.restoreAtStartup();

        // Next, so the overlay's own render pipeline is registered before the shader manager
        // precompiles vanilla's; see BlockOverlayRenderTypes.
        net.alpaka.addons.features.blockoverlay.BlockOverlayRenderTypes.init();
        net.alpaka.addons.client.gui.AlpakaGuiPipelines.init();
        net.alpaka.addons.features.minimap.IslandMapPipelines.init();
        net.alpaka.addons.features.chat.ChatBlurFeature.init();
        net.alpaka.addons.features.viewmodel.HandItemGlowFeature.init();
        net.alpaka.addons.features.cosmetics.AuraFeature.init();
        net.alpaka.addons.features.viewmodel.HandItemLightingFeature.init();
        CustomSoundFeature.register();
        net.alpaka.addons.features.soundtrack.IslandSoundtrackFeature.register();
        net.alpaka.addons.client.gui.TypedTextInput.register();
        SessionLifecycle.register();
        StartupNotices.register();
        net.alpaka.addons.utils.UpdateChecker.register();
        net.alpaka.addons.features.slayer.SmolderingPolarization.register();
        net.alpaka.addons.features.slayer.HamRadio.register();
        net.alpaka.addons.features.slayer.BurningVengeanceTimer.register();
        net.alpaka.addons.features.slayer.MinibossAlert.register();
        net.alpaka.addons.features.slayer.BurningVengeanceLog.register();
        DevScreenshotTour.register();
        DevClutterBenchmark.register();
        // After the fonts, so cut labels measured with the old glyphs are dropped once the new ones are in.
        net.minecraft.resources.Identifier fitsReload = net.minecraft.resources.Identifier.fromNamespaceAndPath("alpaka", "text_fits");
        net.fabricmc.fabric.api.resource.v1.ResourceLoader resources =
                net.fabricmc.fabric.api.resource.v1.ResourceLoader.get(net.minecraft.server.packs.PackType.CLIENT_RESOURCES);
        resources.registerReloadListener(fitsReload,
                (net.minecraft.server.packs.resources.ResourceManagerReloadListener) manager ->
                        net.alpaka.addons.client.gui.AlpakaStyle.onResourcesReloaded());
        resources.addListenerOrdering(net.fabricmc.fabric.api.resource.v1.reloader.ResourceReloaderKeys.Client.FONTS, fitsReload);
        resources.registerReloadListener(net.minecraft.resources.Identifier.fromNamespaceAndPath("alpaka", "container_background"),
                (net.minecraft.server.packs.resources.ResourceManagerReloadListener)
                        net.alpaka.addons.features.inventorybackground.InventoryBackground::onResourcesReloaded);
        net.alpaka.addons.features.inventorybackground.InventoryBackground.register();
        SlayerDropTracker.registerEvents();
        net.alpaka.addons.features.slayer.SkyblockProfileTracker.INSTANCE.register();
        net.alpaka.addons.features.playermodel.CurrentPet.INSTANCE.register();
        net.alpaka.addons.features.playermodel.CurrentEquipment.INSTANCE.register();
        // The slayer record waits for its folder when a cloud drive comes up after the game did;
        // polled from the tick so the wait ends even while nothing reads the record.
        // The same tick writes the record once if anything changed it; see AlpakaStats.markDirty.
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(
                client -> net.alpaka.addons.config.AlpakaStats.tick());
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(
                net.alpaka.addons.features.resourcepack.OriginalTextures::tick);
        net.alpaka.addons.features.market.Markets.register();
        net.alpaka.addons.features.market.PriceGuard.register();
        ZoomFeature.register();
        net.alpaka.addons.features.viewmodel.ItemInspectFeature.register();
        net.alpaka.addons.features.chat.ChatPeekFeature.register();
        net.alpaka.addons.features.chat.MenuChatFeature.register();
        // Before ChatOverHud, which hands the player list over as it stands after this replaced it.
        net.alpaka.addons.features.chat.ChatOverHud.register();
        net.alpaka.addons.features.chat.ChatSearchFeature.register();
        net.alpaka.addons.features.itemvalue.ItemValueFeature.register();
        net.alpaka.addons.features.itemprotection.ItemProtectionFeature.register();
        net.alpaka.addons.features.itemvalue.PriceTooltipFeature.register();
        net.alpaka.addons.features.chestvalue.ChestValueFeature.register();
        net.alpaka.addons.features.profittracker.ProfitTracker.INSTANCE.register();
        CommandWheelFeature.register();
        net.alpaka.addons.features.shortcuts.CommandShortcuts.register();
        net.alpaka.addons.features.inventorybuttons.InventoryButtonsFeature.register();
        net.alpaka.addons.features.waypoints.WaypointsFeature.register();
        net.alpaka.addons.features.dungeonsecrets.DungeonSecrets.registerKeys();
        net.alpaka.addons.features.minimap.IslandMinimap.register();
        net.alpaka.addons.features.gallery.DropGallery.register();
        net.alpaka.addons.features.sessionrecap.SessionRecorder.register();
        net.alpaka.addons.features.playernotes.PlayerNotesFeature.register();
        net.alpaka.addons.features.skyblockinventory.SkyblockInventory.register();
        InventoryHudFeature.register();
        net.alpaka.addons.features.rpghud.RpgHud.register();
        net.alpaka.addons.features.storagepreview.StoragePreviewFreeze.register();
        // After the last of the mod's keys above; see AlpakaKeyBinds.
        AlpakaKeyBinds.finishRegistration();
        net.alpaka.addons.features.blaze.FirePitFeature.register();
        net.alpaka.addons.features.cosmetics.AuraFeature.register();
        net.alpaka.addons.features.cosmetics.RareDropAnimation.register();
        net.alpaka.addons.features.slayer.AlphaChiefSolver.register();
        net.alpaka.addons.features.damagetags.CustomDamageTagFeature.register();
        net.alpaka.addons.utils.DungeonState.register();
        net.alpaka.addons.features.dungeonmap.DungeonMapFeature.register();
        net.alpaka.addons.features.dungeonmobs.StarredMobsHighlight.register();
        net.alpaka.addons.features.teammateglow.TeammateClassGlow.register();
        // After DungeonState, so a chat line that starts the boss room has been seen by it first.
        net.alpaka.addons.features.dungeon.DungeonSolvers.register();
        // After DungeonMapFeature, which tells the room the player is in.
        net.alpaka.addons.features.dungeonsecrets.DungeonSecrets.register();
        net.alpaka.addons.features.leapmenu.LeapMenu.register();
        net.alpaka.addons.features.dungeonmap.DoorHighlight.register();
        net.alpaka.addons.features.dungeonrun.DungeonRunTimeline.register();
        net.alpaka.addons.features.notification.MentionNotifier.register();
        net.alpaka.addons.features.chat.MessageAlerts.register();
        net.alpaka.addons.features.party.PartyInviteFeature.register();
        net.alpaka.addons.features.prompts.ChatPromptsFeature.register();
        net.alpaka.addons.features.quickjoin.QuickJoin.register();
        net.alpaka.addons.features.party.PartyCommandsFeature.register();
        net.alpaka.addons.features.vanguard.VanguardHelper.register();
        net.alpaka.addons.features.chat.MessageFilterFeature.register();
        net.alpaka.addons.features.clutter.HideVisualClutterFeature.register();
        net.alpaka.addons.features.tooltip.OldMasterStarsFeature.register();
        net.alpaka.addons.features.storagepreview.StoragePreviewFeature.register();
        net.alpaka.addons.features.ragnarock.RagnarockFeature.register();
        net.alpaka.addons.features.notification.AlpakaNotifications.register();
        net.alpaka.addons.features.breakreminder.BreakReminderFeature.register();
        net.alpaka.addons.features.dps.DpsMeter.register();
        net.alpaka.addons.features.hitdirection.HitDirectionFeature.register();
        net.alpaka.addons.features.hitmarker.HitMarkerFeature.register();
        net.alpaka.addons.features.pickaxecooldown.PickaxeCooldownFeature.register();
        net.alpaka.addons.features.dopamine.DopamineMining.register();
        net.alpaka.addons.features.performance.PerformanceStats.register();
        net.alpaka.addons.features.market.LowestBin.register();

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            // Every alias takes an optional search term: "/aa" opens the config as before, and
            // "/aa snow" opens it with that already typed into the search box. greedyString is what
            // lets the term contain spaces, since it swallows the rest of the line.
            for (String alias : new String[]{"alpakaconfig", "alpaka", "alpakaddons", "aa"}) {
                dispatcher.register(ClientCommands.literal(alias)
                    .executes(context -> openConfig(""))
                    .then(ClientCommands.argument("search", com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                        .executes(context -> openConfig(
                                com.mojang.brigadier.arguments.StringArgumentType.getString(context, "search"))))
                );
            }

            // Registered on their own rather than folded into the alias loop above: that loop is
            // specifically the aliases that open the config screen with an optional search term.
            // These two open something else, which is how they came to be dropped when the loop was
            // introduced - they simply were not on the alias list.

            /** Opens the HUD editor. Also reachable from the edit buttons in the config. */
            dispatcher.register(ClientCommands.literal("alpakahud")
                .executes(context -> {
                    Minecraft.getInstance().execute(() -> {
                        Minecraft.getInstance().gui.setScreen(new HudEditorScreen(null));
                    });
                    return 1;
                })
            );

            // The Profile Dashboard: the player's own profile, or another player's by name, which Tab
            // completes from the lobby, friends and party as Hypixel's own commands do.
            for (String alias : new String[]{"alpakaprofile", "alpakadashboard", "aprofile", "ad"}) {
                dispatcher.register(ClientCommands.literal(alias)
                    .executes(context -> openProfile(null))
                    .then(ClientCommands.argument("player", com.mojang.brigadier.arguments.StringArgumentType.word())
                        .suggests(net.alpaka.addons.features.profile.PlayerNameSuggestions::suggest)
                        .executes(context -> openProfile(
                                com.mojang.brigadier.arguments.StringArgumentType.getString(context, "player"))))
                );
            }

            // "/alpakaterminal [terminal] [ping]": terminal practice, anywhere. A random terminal each
            // round without a name; the ping holds every click back that long, as a slow connection
            // would. Everything stays on the client.
            var terminal = ClientCommands.literal("alpakaterminal")
                .executes(context -> openTerminalPractice(null, 0));
            String[][] terminals = {
                {"random", null}, {"panes", "PANES"}, {"rubix", "RUBIX"}, {"numbers", "NUMBERS"},
                {"startswith", "STARTS_WITH"}, {"selectall", "SELECT_ALL"}, {"melody", "MELODY"}};
            for (String[] entry : terminals) {
                TerminalKind kind = entry[1] == null ? null : TerminalKind.valueOf(entry[1]);
                terminal.then(ClientCommands.literal(entry[0])
                    .executes(context -> openTerminalPractice(kind, 0))
                    .then(ClientCommands.argument("ping", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, TerminalPractice.MAX_PING_MS))
                        .executes(context -> openTerminalPractice(kind,
                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context, "ping")))));
            }
            dispatcher.register(terminal);

            /** Prints what the mod currently detects - Skyblock, island, sidebar - into chat. */
            dispatcher.register(ClientCommands.literal("alpakadebug")
                .executes(context -> {
                    Minecraft.getInstance().execute(AlpakaDiagnostics::print);
                    return 1;
                })
                // "/alpakadebug perf": the mod's own frame and tick time, from the same sections that
                // show in vanilla's profiler. Off until "perf start", which starts from zero; "perf
                // stop" ends it and prints the totals, "perf reset" starts over.
                .then(ClientCommands.literal("perf")
                    .executes(context -> {
                        Minecraft.getInstance().execute(AlpakaClient::printPerf);
                        return 1;
                    })
                    .then(ClientCommands.literal("start")
                        .executes(context -> {
                            Minecraft.getInstance().execute(() -> {
                                net.alpaka.addons.utils.AlpakaPerf.start();
                                SlayerDropTracker.sendModMessage("§7Measuring. §f/alpakadebug perf§7 shows the numbers, "
                                        + "§f/alpakadebug perf stop§7 ends.");
                            });
                            return 1;
                        })
                    )
                    .then(ClientCommands.literal("stop")
                        .executes(context -> {
                            Minecraft.getInstance().execute(() -> {
                                net.alpaka.addons.utils.AlpakaPerf.stop();
                                printPerf();
                            });
                            return 1;
                        })
                    )
                    .then(ClientCommands.literal("reset")
                        .executes(context -> {
                            Minecraft.getInstance().execute(() -> {
                                net.alpaka.addons.utils.AlpakaPerf.reset();
                                SlayerDropTracker.sendModMessage("§7Performance counters reset.");
                            });
                            return 1;
                        })
                    )
                )
                // "/alpakadebug damagetags": a few sample splashes in front of the player, to see
                // the custom damage tags without hitting anything on SkyBlock.
                .then(ClientCommands.literal("damagetags")
                    .executes(context -> {
                        Minecraft.getInstance().execute(
                                net.alpaka.addons.features.damagetags.CustomDamageTagFeature::spawnPreview);
                        return 1;
                    })
                )
                // "/alpakadebug hitmarkers": two hits, a crit and a kill at the crosshair, to see the
                // hit markers without hitting anything.
                .then(ClientCommands.literal("hitmarkers")
                    .executes(context -> {
                        Minecraft.getInstance().execute(net.alpaka.addons.features.hitmarker.HitMarkerFeature::preview);
                        return 1;
                    })
                )
                // "/alpakadebug dungeon": the run, room frame, tab list puzzles and solvers as the
                // dungeon solvers see them; "dungeon terminal" writes every terminal chest that opens
                // to the log, to check the layouts in a real run. Both only read and print locally.
                .then(ClientCommands.literal("dungeon")
                    .executes(context -> {
                        Minecraft.getInstance().execute(net.alpaka.addons.features.dungeon.DungeonDebug::printRoom);
                        return 1;
                    })
                    .then(ClientCommands.literal("terminal")
                        .executes(context -> {
                            Minecraft.getInstance().execute(() -> {
                                boolean on = net.alpaka.addons.features.dungeon.DungeonDebug.toggleTerminalDump();
                                SlayerDropTracker.sendModMessage(on
                                        ? "§7Terminal dump §aon§7: every terminal chest is written to the log as it opens."
                                        : "§7Terminal dump §coff§7.");
                            });
                            return 1;
                        })
                    )
                )
                // "/alpakadebug doors": what Door Highlight reads off the map and the doorways, for a
                // door that is not marked. Only reads and prints locally.
                .then(ClientCommands.literal("doors")
                    .executes(context -> {
                        Minecraft.getInstance().execute(net.alpaka.addons.features.dungeonmap.DoorHighlight::printDebug);
                        return 1;
                    })
                )
                // "/alpakadebug firepits": runs the fire pit highlight without a Blaze boss, so a
                // clay block placed in a test world (/setblock) shows how the column looks.
                .then(ClientCommands.literal("firepits")
                    .executes(context -> {
                        Minecraft.getInstance().execute(() -> {
                            boolean on = net.alpaka.addons.features.blaze.FirePitFeature.togglePreview();
                            SlayerDropTracker.sendModMessage(on
                                    ? "§7Fire pit preview §aon§7: blocks turned into clay or terracotta are marked."
                                    : "§7Fire pit preview §coff§7.");
                        });
                        return 1;
                    })
                )
            );

            net.alpaka.addons.features.profittracker.ProfitCommands.register(dispatcher);

            dispatcher.register(ClientCommands.literal("alpakaslayer")
                .executes(context -> {
                    Minecraft.getInstance().execute(() -> {
                        SlayerDropTracker.printKills(Minecraft.getInstance().player);
                    });
                    return 1;
                })
                // The overview only lists each slayer's headline RNG drop; naming a slayer here
                // prints its full drop history. Declared after the "reset" literal below matters
                // not at all - brigadier tries literals before arguments, so "reset" still lands
                // on the literal rather than being read as a slayer name.
                .then(ClientCommands.argument("slayer", com.mojang.brigadier.arguments.StringArgumentType.word())
                    .executes(context -> {
                        String raw = com.mojang.brigadier.arguments.StringArgumentType.getString(context, "slayer");
                        Minecraft.getInstance().execute(() -> {
                            net.alpaka.addons.features.slayer.SlayerType type =
                                    net.alpaka.addons.features.slayer.SlayerType.fromUserInput(raw);
                            if (type == null) {
                                SlayerDropTracker.sendModMessage("§cUnknown slayer '" + raw + "'. Try: §7"
                                        + net.alpaka.addons.features.slayer.SlayerType.userInputNames());
                            } else {
                                SlayerDropTracker.printDropsFor(Minecraft.getInstance().player, type);
                            }
                        });
                        return 1;
                    })
                )
                // "/alpakaslayer since <item>": how many bosses ago a drop last came, answered locally
                // with buttons that put it in the chat box. The player asks, the player sends.
                .then(ClientCommands.literal("since")
                    .then(ClientCommands.argument("item", com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                        .executes(context -> {
                            String item = com.mojang.brigadier.arguments.StringArgumentType.getString(context, "item");
                            Minecraft.getInstance().execute(() -> SlayerDropTracker.printSince(item));
                            return 1;
                        })
                    )
                )
                // Clears the live session stats behind the slayer HUD. Lifetime kill and drop
                // history is untouched - that is the persisted record, not part of a session.
                // Only when typed: a command run on the player's behalf - a server's click event, a
                // macro - cannot wipe anything. The same holds for every command below that deletes
                // or moves data.
                .then(ClientCommands.literal("reset")
                    .requires(FabricClientCommandSource::attended)
                    .executes(context -> {
                        Minecraft.getInstance().execute(() -> {
                            net.alpaka.addons.features.slayer.SlayerType cleared =
                                    net.alpaka.addons.features.slayer.SlayerSessionTracker.INSTANCE.resetCurrent();
                            if (cleared != null) {
                                SlayerDropTracker.sendModMessage("§7Reset the §e" + cleared.display + "§7 slayer session.");
                            } else {
                                SlayerDropTracker.sendModMessage("§7Reset all slayer sessions.");
                            }
                        });
                        return 1;
                    })
                    // Personal bests are all-time and survive a session reset, so clearing one needs
                    // its own command. Kills and drop history are deliberately left alone.
                    .then(ClientCommands.literal("pb")
                        .executes(context -> {
                            Minecraft.getInstance().execute(() -> clearPersonalBests(null, "all slayers"));
                            return 1;
                        })
                        .then(ClientCommands.argument("slayer", com.mojang.brigadier.arguments.StringArgumentType.word())
                            .executes(context -> {
                                String raw = com.mojang.brigadier.arguments.StringArgumentType.getString(context, "slayer");
                                Minecraft.getInstance().execute(() -> {
                                    net.alpaka.addons.features.slayer.SlayerType type =
                                            net.alpaka.addons.features.slayer.SlayerType.fromUserInput(raw);
                                    if (type == null) {
                                        SlayerDropTracker.sendModMessage("§cUnknown slayer '" + raw + "'. Try: §7"
                                                + net.alpaka.addons.features.slayer.SlayerType.userInputNames());
                                    } else {
                                        clearPersonalBests(type, type.display);
                                    }
                                });
                                return 1;
                            })
                        )
                    )
                )
            );

            // --- Viewmodel Preset Command ---
            // "/alpakapreset <n>" switches to a preset, "/alpakapreset save <n>" writes the current
            // viewmodel settings into one - the same as the Load and Save buttons under Viewmodel >
            // Presets, reachable without opening the menu. n counts in the order the menu lists them.
            dispatcher.register(ClientCommands.literal("alpakapreset")
                .then(ClientCommands.argument("number", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                    // Loading a preset rewrites settings, so like saving one it only runs when the
                    // player typed it, not from a server's click event.
                    .requires(FabricClientCommandSource::attended)
                    .executes(context -> {
                        int num = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context, "number");
                        Minecraft.getInstance().execute(() -> {
                            net.alpaka.addons.config.AlpakaConfig config = net.alpaka.addons.config.AlpakaConfig.instance;
                            if (num > config.itemPresets.size()) {
                                SlayerDropTracker.sendModMessage(noSuchPreset(num));
                                return;
                            }
                            config.loadPreset(num - 1);
                            SlayerDropTracker.sendModMessage("§aSwitched to " + config.presetName(num - 1) + ".");
                            try { CustomSoundFeature.playButtonClickSound(); } catch (Throwable ignored) {}
                        });
                        return 1;
                    })
                )
                .then(ClientCommands.literal("save")
                    .requires(FabricClientCommandSource::attended)
                    .then(ClientCommands.argument("number", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1))
                        .executes(context -> {
                            int num = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context, "number");
                            Minecraft.getInstance().execute(() -> {
                                net.alpaka.addons.config.AlpakaConfig config = net.alpaka.addons.config.AlpakaConfig.instance;
                                if (num > config.itemPresets.size()) {
                                    SlayerDropTracker.sendModMessage(noSuchPreset(num));
                                    return;
                                }
                                config.savePreset(num - 1);
                                SlayerDropTracker.sendModMessage("§aSaved your viewmodel and swing settings to " + config.presetName(num - 1) + ".");
                                try { CustomSoundFeature.playButtonClickSound(); } catch (Throwable ignored) {}
                            });
                            return 1;
                        })
                    )
                    .executes(context -> {
                        Minecraft.getInstance().execute(() ->
                                SlayerDropTracker.sendModMessage("§7Usage: §6/alpakapreset save <number>"));
                        return 1;
                    })
                )
                .executes(context -> {
                    Minecraft.getInstance().execute(() -> {
                        net.alpaka.addons.config.AlpakaConfig config = net.alpaka.addons.config.AlpakaConfig.instance;
                        int active = config.activeItemPresetIndex;
                        String current = active >= 0 && active < config.itemPresets.size() ? config.presetName(active) : "none";
                        SlayerDropTracker.sendModMessage("§7Current preset: §e" + current
                                + "§7. Usage: §6/alpakapreset <number> §7to switch, §6/alpakapreset save <number> §7to save.");
                    });
                    return 1;
                })
            );

            // Where the slayer record is kept. A command rather than a field in the config screen
            // because the value is a filesystem path: too long for a card that has to fit a label
            // beside it, and normally pasted rather than typed.
            dispatcher.register(ClientCommands.literal("alpakastats")
                .executes(context -> {
                    Minecraft.getInstance().execute(AlpakaClient::printStatsLocation);
                    return 1;
                })
                .then(ClientCommands.literal("folder")
                    .requires(FabricClientCommandSource::attended)
                    .then(ClientCommands.literal("default")
                        .executes(context -> {
                            Minecraft.getInstance().execute(() -> setStatsDirectory(""));
                            return 1;
                        })
                    )
                    .then(ClientCommands.argument("path", com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                        .executes(context -> {
                            String path = com.mojang.brigadier.arguments.StringArgumentType.getString(context, "path");
                            Minecraft.getInstance().execute(() -> setStatsDirectory(path));
                            return 1;
                        })
                    )
                )
            );

            // "/alpakasoundtrack [play <slug> | stop | reload]": inspect or test any Island Soundtrack
            // track (with crossfade) directly from chat, even outside SkyBlock.
            dispatcher.register(ClientCommands.literal("alpakasoundtrack")
                .executes(context -> {
                    Minecraft.getInstance().execute(() -> {
                        for (String line : net.alpaka.addons.features.soundtrack.IslandSoundtrackFeature.statusLines()) {
                            SlayerDropTracker.sendModMessage(line);
                        }
                    });
                    return 1;
                })
                .then(ClientCommands.literal("play")
                    .then(ClientCommands.argument("track", com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                        .suggests((ctx, builder) -> {
                            String rem = builder.getRemainingLowerCase();
                            for (var def : net.alpaka.addons.features.soundtrack.SoundtrackCatalog.all()) {
                                if (def.slug().contains(rem) || def.displayName().toLowerCase(java.util.Locale.ROOT).contains(rem)) {
                                    builder.suggest(def.slug());
                                }
                            }
                            return builder.buildFuture();
                        })
                        .executes(context -> {
                            String arg = com.mojang.brigadier.arguments.StringArgumentType.getString(context, "track").trim();
                            Minecraft.getInstance().execute(() -> {
                                var def = net.alpaka.addons.features.soundtrack.SoundtrackCatalog.bySlug(arg);
                                if (def == null) def = net.alpaka.addons.features.soundtrack.SoundtrackCatalog.byIslandName(arg);
                                String key = def != null ? def.slug() : arg;
                                var resolved = net.alpaka.addons.features.soundtrack.IslandSoundtrackFeature.startPreview(key, false);
                                if (resolved == null) {
                                    SlayerDropTracker.sendModMessage("§cUnknown soundtrack track '" + arg + "'. Tab-complete a slug after §f/alpakasoundtrack play §c.");
                                } else {
                                    SlayerDropTracker.sendModMessage("§7Previewing soundtrack: §e" + resolved.displayTitle()
                                            + "§7. Run §f/alpakasoundtrack stop§7 to return to automatic mode.");
                                }
                            });
                            return 1;
                        })
                    )
                )
                .then(ClientCommands.literal("stop")
                    .executes(context -> {
                        Minecraft.getInstance().execute(() -> {
                            net.alpaka.addons.features.soundtrack.IslandSoundtrackFeature.stopPreview();
                            SlayerDropTracker.sendModMessage("§7Stopped soundtrack preview.");
                        });
                        return 1;
                    })
                )
                .then(ClientCommands.literal("reload")
                    .executes(context -> {
                        Minecraft.getInstance().execute(() -> {
                            int count = net.alpaka.addons.features.soundtrack.SoundtrackLibrary.rescanNow().size();
                            net.alpaka.addons.features.soundtrack.IslandSoundtrackFeature.onConfigChanged();
                            SlayerDropTracker.sendModMessage("§7Reloaded soundtrack folder: §f" + count + " §7local .ogg file(s).");
                        });
                        return 1;
                    })
                )
            );

            // The update the chat notice offers, for when that line has scrolled away. "install"
            // still asks on a screen before anything is downloaded; it and "cancel" change the mods
            // folder at exit, so like the other commands that change files they only run typed.
            dispatcher.register(ClientCommands.literal("alpakaupdate")
                .executes(context -> {
                    Minecraft.getInstance().execute(net.alpaka.addons.utils.UpdateChecker::status);
                    return 1;
                })
                .then(ClientCommands.literal("check")
                    .executes(context -> {
                        Minecraft.getInstance().execute(net.alpaka.addons.utils.UpdateChecker::checkNow);
                        return 1;
                    })
                )
                .then(ClientCommands.literal("install")
                    .requires(FabricClientCommandSource::attended)
                    .executes(context -> {
                        Minecraft.getInstance().execute(net.alpaka.addons.utils.UpdateInstaller::confirm);
                        return 1;
                    })
                )
                .then(ClientCommands.literal("cancel")
                    .requires(FabricClientCommandSource::attended)
                    .executes(context -> {
                        Minecraft.getInstance().execute(net.alpaka.addons.utils.UpdateInstaller::cancel);
                        return 1;
                    })
                )
            );
        });
    }

    private static int openProfile(String player) {
        Minecraft.getInstance().execute(() -> {
            if (!AlpakaConfig.instance.profileDashboardEnabled) {
                SlayerDropTracker.sendModMessage("§7The Profile Dashboard is off. Turn it on in §f/aa profile§7.");
                return;
            }
            net.alpaka.addons.features.profile.ProfileDashboardScreen.open(player);
        });
        return 1;
    }

    /** "/alpakadebug perf": what was measured, or how to start measuring. */
    private static void printPerf() {
        SlayerDropTracker.sendModMessage("§6--- Performance ---");
        for (String line : net.alpaka.addons.utils.AlpakaPerf.report()) {
            SlayerDropTracker.sendModMessage("§7" + line);
        }
    }

    /** Reports where the slayer record lives and whether it is actually there. */
    private static void printStatsLocation() {
        net.alpaka.addons.config.AlpakaStats.retryLoadIfAwaiting();
        java.io.File file = net.alpaka.addons.config.AlpakaStats.file();
        boolean custom = !AlpakaConfig.instance.statsDirectory.isBlank();

        SlayerDropTracker.sendModMessage("§7Slayer stats: §f" + file.getAbsolutePath());
        SlayerDropTracker.sendModMessage(custom
                ? "§8  Custom folder. /alpakastats folder default goes back to the shared one."
                : "§8  Shared default. /alpakastats folder <path> points it at a synced folder.");
        if (net.alpaka.addons.config.AlpakaStats.isAwaitingStore()) {
            SlayerDropTracker.sendModMessage("§e  Folder not available. Is the drive mounted? Kills wait in memory until it appears.");
            net.alpaka.addons.features.slayer.SlayerKillLog.INSTANCE.reportLocation(file.getParentFile());
            return;
        }
        // Asked off the render thread: on a network or cloud drive that stopped answering, even
        // asking whether a file exists hangs the thread that asks. The answer follows in chat.
        java.util.concurrent.CompletableFuture.supplyAsync(() -> file.exists() ? file.length() : -1L,
                        net.minecraft.util.Util.ioPool())
                .whenCompleteAsync((length, error) -> {
                    if (error != null) {
                        SlayerDropTracker.sendModMessage("§e  The file could not be checked.");
                    } else {
                        SlayerDropTracker.sendModMessage(length >= 0L
                                ? "§8  File present (" + length + " bytes)."
                                : "§8  No file yet. It is written on the next kill.");
                    }
                    net.alpaka.addons.features.slayer.SlayerKillLog.INSTANCE.reportLocation(file.getParentFile());
                }, Minecraft.getInstance());
    }

    /** What looking at a folder given to /alpakastats folder found. */
    private enum StatsFolderCheck { READY, IS_FILE, NOT_CREATED }

    /**
     * Points the record at another folder and moves the current one into it.
     *
     * Saved through rather than only remembered, so the change takes effect without a restart: the
     * record in memory is written to the new location immediately, which is also what creates it.
     */
    private static void setStatsDirectory(String path) {
        String cleaned = path == null ? "" : path.trim();

        // Pasted paths often arrive wrapped in quotes. A quote is a legal character in a path as far
        // as Java is concerned, so "D:\..." was resolved relative to the game folder and failed there.
        if (cleaned.length() >= 2
                && (cleaned.startsWith("\"") && cleaned.endsWith("\"") || cleaned.startsWith("'") && cleaned.endsWith("'"))) {
            cleaned = cleaned.substring(1, cleaned.length() - 1).trim();
        }

        // The default folder is created on demand by the first write, so only a chosen one is
        // looked at first.
        if (cleaned.isEmpty()) {
            applyStatsDirectory(cleaned);
            return;
        }

        java.io.File candidate = new java.io.File(cleaned);
        String chosen = cleaned;
        // Looked at and created off the render thread: on a network or cloud drive that stopped
        // answering, even asking whether a folder exists hangs the thread that asks.
        java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                    // The setting names the folder the record lives in, not the record. Pointed at the file
                    // itself, the mod looked for alpaka-stats.json inside alpaka-stats.json, found nothing,
                    // started from zero and failed every save - for a whole night.
                    if (candidate.isFile() || candidate.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".json")) {
                        return StatsFolderCheck.IS_FILE;
                    }
                    return candidate.isDirectory() || candidate.mkdirs() ? StatsFolderCheck.READY : StatsFolderCheck.NOT_CREATED;
                }, net.minecraft.util.Util.ioPool())
                .whenCompleteAsync((check, error) -> {
                    if (check == StatsFolderCheck.IS_FILE) {
                        java.io.File parent = candidate.getAbsoluteFile().getParentFile();
                        SlayerDropTracker.sendModMessage("§cThat is a file, not a folder: §f" + candidate.getAbsolutePath());
                        if (parent != null) {
                            SlayerDropTracker.sendModMessage("§7Give the folder it is in: §f/alpakastats folder " + parent.getAbsolutePath());
                        }
                        SlayerDropTracker.sendModMessage("§7The setting was not changed.");
                    } else if (check != StatsFolderCheck.READY) {
                        SlayerDropTracker.sendModMessage("§cCouldn't create §f" + candidate.getAbsolutePath());
                        SlayerDropTracker.sendModMessage("§7The setting was not changed; check the path and try again.");
                    } else {
                        applyStatsDirectory(chosen);
                    }
                }, Minecraft.getInstance());
    }

    /** Switches the record to a folder that is there (or the default one); on the render thread. */
    private static void applyStatsDirectory(String cleaned) {
        java.io.File previousDir = net.alpaka.addons.config.AlpakaStats.directory();
        AlpakaConfig.instance.statsDirectory = cleaned;
        // A new folder has never held the record, so an empty one is not a folder still syncing.
        AlpakaConfig.instance.statsDirectoryHadFile = false;
        java.io.File dir = net.alpaka.addons.config.AlpakaStats.directory();
        AlpakaConfig.save();

        // Merges with whatever is already there rather than replacing it, so pointing a second PC
        // at a folder that already holds a record adds to it instead of flattening it.
        net.alpaka.addons.config.AlpakaStats.save();
        net.alpaka.addons.features.slayer.SlayerKillLog.INSTANCE.onFolderChanged(previousDir, dir);
        printStatsLocation();
    }

    /** Clears recorded best boss times and reports what was actually removed. */
    private static void clearPersonalBests(net.alpaka.addons.features.slayer.SlayerType type, String label) {
        int cleared = net.alpaka.addons.features.slayer.SlayerTimer.INSTANCE.clearPersonalBest(type);
        if (cleared > 0) {
            SlayerDropTracker.sendModMessage("§7Cleared the personal best for §e" + label + "§7.");
        } else {
            SlayerDropTracker.sendModMessage("§7No personal best recorded for §e" + label + "§7.");
        }
    }

    /** Opens terminal practice; {@code kind} null deals a random terminal each round. */
    private static int openTerminalPractice(TerminalKind kind, int pingMs) {
        Minecraft.getInstance().execute(() -> {
            if (!TerminalPractice.open(kind, pingMs)) {
                SlayerDropTracker.sendModMessage("§cJoin a world first to practice terminals.");
            }
        });
        return 1;
    }

    /** Opens the config screen, optionally with a search term already applied. */
    private static int openConfig(String search) {
        Minecraft.getInstance().execute(() ->
                Minecraft.getInstance().gui.setScreen(new AlpakaConfigScreen(null, search)));
        return 1;
    }

    /** The reply to a preset number past the end of the list. */
    private static String noSuchPreset(int num) {
        int count = net.alpaka.addons.config.AlpakaConfig.instance.itemPresets.size();
        return count == 0
                ? "§cThere are no presets yet. Make one under Viewmodel > Presets."
                : "§cThere is no Preset " + num + ". You have " + count + (count == 1 ? " preset." : " presets.");
    }
}
