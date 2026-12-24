package com.glamardor.resourceledger;

import com.glamardor.resourceledger.config.LedgerConfig;
import com.glamardor.resourceledger.config.RecipeMode;
import com.glamardor.resourceledger.data.ListStore;
import com.glamardor.resourceledger.data.Litematica;
import com.glamardor.resourceledger.data.Recipes;
import com.glamardor.resourceledger.gui.ConfigScreenFactory;
import com.glamardor.resourceledger.gui.CraftingHelper;
import com.glamardor.resourceledger.gui.ImportScreen;
import com.glamardor.resourceledger.gui.LedgerScreen;
import com.glamardor.resourceledger.gui.LivePreview;
import com.glamardor.resourceledger.render.AreaRenderer;
import com.glamardor.resourceledger.render.LedgerHud;
import com.glamardor.resourceledger.storage.Storage;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.Map;
import java.util.function.Supplier;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

/** Wires the mod up. Everything it does is client side; the server is never told it exists. */
public class ResourceLedgerClient implements ClientModInitializer {

	private static final KeyMapping.Category CATEGORY =
			KeyMapping.Category.register(Identifier.fromNamespaceAndPath(ResourceLedger.MOD_ID, "main"));

	private static KeyMapping openKey;
	private static KeyMapping hudKey;
	private static KeyMapping viewKey;
	private static KeyMapping cornerKey;

	@Override
	public void onInitializeClient() {
		LedgerConfig.load();
		Recipes.ensureFiles();
		ListStore.loadActive();
		CraftingHelper.install();

		openKey = key("open", InputConstants.UNKNOWN.getValue());
		// J: free in vanilla, and the one key in reach that the usual mods leave alone.
		hudKey = key("hud", InputConstants.KEY_J);
		viewKey = key("view", InputConstants.UNKNOWN.getValue());
		cornerKey = key("corner", InputConstants.UNKNOWN.getValue());

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			LivePreview.tick(client);
			Storage.tick(client);
			Ledger.tick(client);
			while (openKey.consumeClick()) {
				client.gui.setScreen(new LedgerScreen(client.gui.screen()));
			}
			while (hudKey.consumeClick()) {
				toggleHud(client);
			}
			while (viewKey.consumeClick()) {
				LedgerConfig config = LedgerConfig.get();
				config.hudGatherView = !config.hudGatherView;
				LedgerConfig.save();
			}
			while (cornerKey.consumeClick()) {
				markCorner(client);
			}
		});

		UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
			if (world.isClientSide()) {
				Storage.used(hit.getBlockPos());
			}
			return InteractionResult.PASS;
		});

		LevelRenderEvents.COLLECT_SUBMITS.register(AreaRenderer::render);
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(ResourceLedger.MOD_ID, "list"), LedgerHud::render);
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> Storage.flush());
		if (Boolean.getBoolean("resourceledger.selftest")) {
			ClientLifecycleEvents.CLIENT_STARTED.register(client -> selfTest());
		}

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(commands()));
	}

	/** The key that shows and hides the list, for the screens that have to catch it themselves. */
	public static KeyMapping hudKey() {
		return hudKey;
	}

	private static KeyMapping key(String name, int fallback) {
		return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.resourceledger." + name,
				InputConstants.Type.KEYBOARD, fallback, CATEGORY));
	}

	private static LiteralArgumentBuilder<FabricClientCommandSource> commands() {
		return literal("ledger")
				.executes(context -> open(context.getSource(), () -> new LedgerScreen(null)))
				.then(literal("import").executes(context -> open(context.getSource(),
						() -> new ImportScreen(new LedgerScreen(null)))))
				.then(literal("litematica").executes(context -> fromLitematica(context.getSource())))
				.then(literal("settings").executes(context -> open(context.getSource(),
						() -> ConfigScreenFactory.create(null))))
				.then(literal("hud").executes(context -> {
					toggleHud(context.getSource().getClient());
					return 1;
				}))
				.then(literal("mode")
						.then(literal("vanilla").executes(context -> mode(context.getSource(), RecipeMode.VANILLA)))
						.then(literal("custom").executes(context -> mode(context.getSource(), RecipeMode.CUSTOM)))
						.then(literal("reign").executes(context -> mode(context.getSource(), RecipeMode.REIGN))))
				.then(literal("area")
						.then(literal("corner").executes(context -> {
							markCorner(context.getSource().getClient());
							return 1;
						}))
						.then(literal("around")
								.executes(context -> around(context.getSource(), LedgerConfig.get().areaRadius))
								.then(argument("radius", IntegerArgumentType.integer(LedgerConfig.MIN_RADIUS, LedgerConfig.MAX_RADIUS))
										.executes(context -> around(context.getSource(),
												IntegerArgumentType.getInteger(context, "radius")))))
						.then(literal("clear").executes(context -> {
							context.getSource().sendFeedback(Storage.clearAreas());
							return 1;
						})))
				.then(literal("forget").executes(context -> {
					Storage.forgetContents();
					context.getSource().sendFeedback(Component.translatable("resourceledger.command.forgot"));
					return 1;
				}))
				.then(literal("reload").executes(context -> {
					Recipes.reload();
					ListStore.loadActive();
					Ledger.invalidate();
					context.getSource().sendFeedback(Component.translatable("resourceledger.command.reloaded"));
					return 1;
				}));
	}

	private static int open(FabricClientCommandSource source, Supplier<Screen> screen) {
		Minecraft client = source.getClient();
		// Straight from a command, the chat screen is still open; the new screen has to wait for it
		// to close or it will be closed with it.
		client.schedule(() -> client.gui.setScreen(screen.get()));
		return 1;
	}

	private static int mode(FabricClientCommandSource source, RecipeMode mode) {
		LedgerConfig.get().recipeMode = mode;
		LedgerConfig.save();
		Ledger.invalidate();
		source.sendFeedback(Component.translatable("resourceledger.command.mode", Component.translatable(mode.translationKey())));
		return 1;
	}

	private static int around(FabricClientCommandSource source, int radius) {
		if (source.getClient().player != null) {
			source.sendFeedback(Storage.addAround(source.getClient().player.blockPosition(), radius));
		}
		return 1;
	}

	private static int fromLitematica(FabricClientCommandSource source) {
		Litematica.Result result = Litematica.read(LedgerConfig.get().importMissing);
		if (result.problem() != null) {
			source.sendError(result.problem());
			return 0;
		}
		String name = ListStore.save(result.name() == null ? "litematica" : result.name(), result.list(), Map.of());
		Ledger.invalidate();
		source.sendFeedback(Component.translatable("resourceledger.command.imported", name, result.list().size()));
		return 1;
	}

	/** Shows or hides the list on the screen, and says which, since a hidden list is easy to forget. */
	public static void toggleHud(Minecraft client) {
		LedgerConfig config = LedgerConfig.get();
		config.hudEnabled = !config.hudEnabled;
		LedgerConfig.save();
		if (client.player != null) {
			client.player.sendOverlayMessage(Component.translatable(config.hudEnabled
					? "resourceledger.hud.shown" : "resourceledger.hud.hidden"));
		}
	}

	/**
	 * Development only: reads the recipes of every mode and matches a few names, so a run of the
	 * development client shows in its log whether the game jar was found and the names resolve.
	 */
	private static void selfTest() {
		for (RecipeMode mode : RecipeMode.values()) {
			com.glamardor.resourceledger.core.RecipeSet set = Recipes.forMode(mode);
			com.glamardor.resourceledger.core.Planner planner = new com.glamardor.resourceledger.core.Planner(set);
			var plan = planner.plan(Map.of("minecraft:spruce_stairs", 100L, "minecraft:red_wool", 10L), Map.of());
			ResourceLedger.LOGGER.info("selftest {}: {} outputs, problems {}, plan {}", mode, set.outputs().size(),
					Recipes.problems(), plan.gather());
		}
		for (String name : new String[]{"Stone", "Spruce Planks", "minecraft:oak_log", "Jungle Planks"}) {
			ResourceLedger.LOGGER.info("selftest name {} -> {}", name, com.glamardor.resourceledger.data.ItemNames.resolve(name));
		}
	}

	/** The block under the crosshair, or the one under the feet when looking at the sky. */
	private static void markCorner(Minecraft client) {
		if (client.player == null) {
			return;
		}
		BlockPos pos = client.player.blockPosition();
		HitResult target = client.hitResult;
		if (target instanceof BlockHitResult block && target.getType() == HitResult.Type.BLOCK) {
			pos = block.getBlockPos();
		}
		client.player.sendOverlayMessage(Storage.markCorner(pos));
	}
}
