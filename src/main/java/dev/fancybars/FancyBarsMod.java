package dev.fancybars;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.brigadier.Command;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.Identifier;

import dev.fancybars.bars.BarEditorScreen;
import dev.fancybars.bars.BarsMenuScreen;
import dev.fancybars.bars.FancyStatusBars;
import dev.fancybars.bars.HeldItemName;
import dev.fancybars.dungeons.DungeonSecrets;
import dev.fancybars.gifs.GifInventory;
import dev.fancybars.storage.BackpackPreview;
import dev.fancybars.protection.ItemProtection;
import dev.fancybars.bars.StatusBarTracker;
import dev.fancybars.bars.VanillaStyleManaBar;
import dev.fancybars.config.FancyBarsConfig;
import dev.fancybars.util.SkyblockLocation;

/**
 * Standalone port of Skyblocker's Fancy Status Bars.
 * Original code by the Skyblocker team (https://github.com/SkyblockerMod/Skyblocker), licensed under LGPL-3.0-or-later.
 */
public class FancyBarsMod implements ClientModInitializer {
	public static final String NAMESPACE = "fancybars";
	public static final Logger LOGGER = LoggerFactory.getLogger("FancyBars");
	public static final Path CONFIG_DIR = FabricLoader.getInstance().getConfigDir().resolve(NAMESPACE);
	public static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	public static final String VERSION = FabricLoader.getInstance().getModContainer(NAMESPACE)
			.map(container -> container.getMetadata().getVersion().getFriendlyString().split("\\+")[0])
			.orElse("?");
	public static final ExecutorService VIRTUAL_THREAD_EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(NAMESPACE, path);
	}

	/** /sgu nick [list] | /sgu nick remove &lt;ign&gt; | /sgu nick &lt;ign&gt; &lt;name&gt; (name may use &amp; colour codes). */
	private static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> nickCommand() {
		com.mojang.brigadier.suggestion.SuggestionProvider<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> online =
				(_, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(dev.fancybars.players.Nicknames.onlineNames(), builder);
		com.mojang.brigadier.suggestion.SuggestionProvider<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> nicknamed =
				(_, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
						FancyBarsConfig.get().nicknames.stream().map(n -> n.ign.trim()).filter(s -> !s.isEmpty()).toList(), builder);
		return ClientCommands.literal("nick")
				.executes(_ -> {
					dev.fancybars.players.Nicknames.list();
					return Command.SINGLE_SUCCESS;
				})
				.then(ClientCommands.literal("list").executes(_ -> {
					dev.fancybars.players.Nicknames.list();
					return Command.SINGLE_SUCCESS;
				}))
				.then(ClientCommands.literal("remove").then(ClientCommands.argument("ign", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests(nicknamed)
						.executes(ctx -> {
							dev.fancybars.players.Nicknames.remove(com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "ign"));
							return Command.SINGLE_SUCCESS;
						})))
				.then(ClientCommands.argument("ign", com.mojang.brigadier.arguments.StringArgumentType.word()).suggests(online)
						.then(ClientCommands.argument("name", com.mojang.brigadier.arguments.StringArgumentType.greedyString())
								.executes(ctx -> {
									dev.fancybars.players.Nicknames.set(com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "ign"),
											com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "name"));
									return Command.SINGLE_SUCCESS;
								})));
	}

	@Override
	public void onInitializeClient() {
		// the menu remembers where you were until you log off
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> BarsMenuScreen.resetMemory());
		try {
			Files.createDirectories(CONFIG_DIR);
		} catch (Exception e) {
			LOGGER.error("[FancyBars] Failed to create config directory", e);
		}

		FancyBarsConfig.load();
		SkyblockLocation.init();
		StatusBarTracker.init();
		FancyStatusBars.initStatic();
		VanillaStyleManaBar.init();
		HeldItemName.init();
		ItemProtection.init();
		GifInventory.init();
		DungeonSecrets.init();
		dev.fancybars.dungeons.RareDropTracker.init();
		dev.fancybars.dungeons.F7Phase.init();
		dev.fancybars.dungeons.MelodyMessage.init();
		dev.fancybars.dungeons.TerminalsStatus.init();
		dev.fancybars.actionbar.ActionBar.init();
		dev.fancybars.hud.InventoryHud.init();
		dev.fancybars.hud.Keystrokes.init();
		dev.fancybars.hud.PerformanceHud.init();
		dev.fancybars.hud.ClockHud.init();
		dev.fancybars.dungeons.LagTracker.init();
		dev.fancybars.items.ItemValue.init();
		dev.fancybars.items.MaxEnchantChroma.init();
		dev.fancybars.storage.StorageOverlay.init();
		dev.fancybars.items.EtherwarpOutline.init();
		dev.fancybars.items.list.ItemList.init();
		dev.fancybars.hud.VanillaHudToggles.init();
		dev.fancybars.hud.ArmorHud.init();
		dev.fancybars.util.Perf.init();
		dev.fancybars.hud.PetHud.init();
		dev.fancybars.hud.GummyHud.init();
		dev.fancybars.items.GlintCustomizer.init();
		dev.fancybars.hud.CompactTabList.init();
		dev.fancybars.hud.IslandScoreboard.init();
		dev.fancybars.hud.Fullbright.init();
		dev.fancybars.util.gui.Chroma.init();
		dev.fancybars.items.ItemOutline.init();
		dev.fancybars.util.gui.SharpItem.init();
		dev.fancybars.util.SkyblockLocation.onLocationChange(dev.fancybars.hud.PerformanceHud::reset);
		dev.fancybars.mining.Commissions.init();
		dev.fancybars.mining.Ghosts.init();
		dev.fancybars.mining.ForgeTracker.init();
		dev.fancybars.mining.ForgeCost.init();
		dev.fancybars.mining.PickaxeAbility.init();
		dev.fancybars.combat.BestiaryTracker.init();
		dev.fancybars.players.PlayerSizes.init();
		dev.fancybars.players.SharedNames.init();		dev.fancybars.fun.WallLicker.init();
		dev.fancybars.capes.Capes.init();
		dev.fancybars.gifs.ScreenImages.init();
		dev.fancybars.hud.TitlesAndHotbar.init();
		dev.fancybars.chat.ChatFilters.init();
		dev.fancybars.chat.ChatTabs.init();
		dev.fancybars.crosshair.Crosshair.init();
		dev.fancybars.spotify.Spotify.init();
		dev.fancybars.commands.Commands.init();
		dev.fancybars.spotify.SpotifyHud.init();
		dev.fancybars.spotify.SpotifyInventoryPanel.init();
		dev.fancybars.items.Customization.init();
		dev.fancybars.items.ItemChanger.init();
		BackpackPreview.init();
		dev.fancybars.items.EquipmentDisplay.init();
		dev.fancybars.kuudra.KuudraKick.init();
		dev.fancybars.items.RareDropEffect.init();
		dev.fancybars.combat.VoidgloomLasers.init();
		dev.fancybars.combat.EndProtectorAlert.init();
		dev.fancybars.combat.BossTagHud.init();

		// /sgu (or /SGU) opens the mod
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, _) -> {
			dev.fancybars.commands.Commands.register(dispatcher);
			for (String name : new String[]{"sgu", "SGU"}) {
				dispatcher.register(ClientCommands.literal(name)
						.executes(_ -> queueOpenScreen(BarsMenuScreen.openLast(null)))
						.then(ClientCommands.literal("edit").executes(_ -> queueOpenScreen(new BarEditorScreen(null))))
						.then(ClientCommands.literal("protect").executes(_ -> ItemProtection.protectHeldCommand()))
						.then(nickCommand())
						.then(ClientCommands.literal("petdebug").executes(_ -> {
							dev.fancybars.hud.PetHud.debug();
							return Command.SINGLE_SUCCESS;
						}))
						.then(ClientCommands.literal("perf").executes(_ -> {
							dev.fancybars.util.Perf.start();
							return Command.SINGLE_SUCCESS;
						}).then(ClientCommands.literal("hud").executes(_ -> {
							dev.fancybars.util.Perf.startHudTest();
							return Command.SINGLE_SUCCESS;
						})))
						.then(ClientCommands.literal("bestiarydebug").executes(_ -> {
							dev.fancybars.combat.BestiaryTracker.debug();
							return Command.SINGLE_SUCCESS;
						}))
						.then(ClientCommands.literal("ghostdebug").executes(_ -> {
							dev.fancybars.mining.Ghosts.debug();
							return Command.SINGLE_SUCCESS;
						}))
						.then(ClientCommands.literal("ghostreset").executes(_ -> {
							dev.fancybars.mining.Ghosts.reset();
							return Command.SINGLE_SUCCESS;
						}))
						.then(ClientCommands.literal("nametagdebug").executes(_ -> {
							dev.fancybars.players.NameTagDebug.report();
							return Command.SINGLE_SUCCESS;
						}))
						.then(ClientCommands.literal("names").executes(_ -> {
							dev.fancybars.players.Nicknames.listShared();
							return Command.SINGLE_SUCCESS;
						}))
						.then(ClientCommands.literal("items").executes(_ -> queueOpenScreen(new dev.fancybars.items.ItemChangerScreen(null))))
						.then(ClientCommands.literal("spotify").executes(_ -> queueOpenScreen(new dev.fancybars.spotify.SpotifyScreen(null))))
						.then(ClientCommands.literal("crosshair").executes(_ -> queueOpenScreen(new dev.fancybars.crosshair.CrosshairEditorScreen(null))))
						.then(ClientCommands.literal("config").executes(_ -> queueOpenScreen(BarsMenuScreen.openAt(null, BarsMenuScreen.Category.GENERAL)))));
			}
		});
	}

	/**
	 * Opens a screen on the next tick so it isn't immediately closed by the chat screen closing.
	 */
	public static int queueOpenScreen(Screen screen) {
		Minecraft.getInstance().schedule(() -> Minecraft.getInstance().gui.setScreen(screen));
		return Command.SINGLE_SUCCESS;
	}
}
