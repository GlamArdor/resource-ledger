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
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.glfw.GLFW;

import java.util.Map;
import java.util.function.Supplier;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

/** Wires the mod up. Everything it does is client side; the server is never told it exists. */
public class ResourceLedgerClient implements ClientModInitializer {

	private static final String CATEGORY = "key.categories.resourceledger";

	private static KeyBinding openKey;
	private static KeyBinding hudKey;
	private static KeyBinding viewKey;
	private static KeyBinding cornerKey;

	@Override
	public void onInitializeClient() {
		LedgerConfig.load();
		Recipes.ensureFiles();
		ListStore.loadActive();
		CraftingHelper.install();

		openKey = key("open", GLFW.GLFW_KEY_UNKNOWN);
		// J: free in vanilla, and the one key in reach that the usual mods leave alone.
		hudKey = key("hud", GLFW.GLFW_KEY_J);
		viewKey = key("view", GLFW.GLFW_KEY_UNKNOWN);
		cornerKey = key("corner", GLFW.GLFW_KEY_UNKNOWN);

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			LivePreview.tick(client);
			Storage.tick(client);
			Ledger.tick(client);
			while (openKey.wasPressed()) {
				client.setScreen(new LedgerScreen(client.currentScreen));
			}
			while (hudKey.wasPressed()) {
				toggleHud(client);
			}
			while (viewKey.wasPressed()) {
				LedgerConfig config = LedgerConfig.get();
				config.hudGatherView = !config.hudGatherView;
				LedgerConfig.save();
			}
			while (cornerKey.wasPressed()) {
				markCorner(client);
			}
		});

		UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
			if (world.isClient()) {
				Storage.used(hit.getBlockPos());
			}
			return ActionResult.PASS;
		});

		WorldRenderEvents.BEFORE_DEBUG_RENDER.register(AreaRenderer::render);
		HudElementRegistry.addLast(Identifier.of(ResourceLedger.MOD_ID, "list"), LedgerHud::render);
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> Storage.flush());
		if (Boolean.getBoolean("resourceledger.selftest")) {
			ClientLifecycleEvents.CLIENT_STARTED.register(client -> selfTest());
		}

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(commands()));
	}

	/** The key that shows and hides the list, for the screens that have to catch it themselves. */
	public static KeyBinding hudKey() {
		return hudKey;
	}

	private static KeyBinding key(String name, int fallback) {
		return KeyBindingHelper.registerKeyBinding(new KeyBinding("key.resourceledger." + name,
				InputUtil.Type.KEYSYM, fallback, CATEGORY));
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
					context.getSource().sendFeedback(Text.translatable("resourceledger.command.forgot"));
					return 1;
				}))
				.then(literal("reload").executes(context -> {
					Recipes.reload();
					ListStore.loadActive();
					Ledger.invalidate();
					context.getSource().sendFeedback(Text.translatable("resourceledger.command.reloaded"));
					return 1;
				}));
	}

	private static int open(FabricClientCommandSource source, Supplier<Screen> screen) {
		MinecraftClient client = source.getClient();
		// Straight from a command, the chat screen is still open; the new screen has to wait for it
		// to close or it will be closed with it.
		client.send(() -> client.setScreen(screen.get()));
		return 1;
	}

	private static int mode(FabricClientCommandSource source, RecipeMode mode) {
		LedgerConfig.get().recipeMode = mode;
		LedgerConfig.save();
		Ledger.invalidate();
		source.sendFeedback(Text.translatable("resourceledger.command.mode", Text.translatable(mode.translationKey())));
		return 1;
	}

	private static int around(FabricClientCommandSource source, int radius) {
		if (source.getClient().player != null) {
			source.sendFeedback(Storage.addAround(source.getClient().player.getBlockPos(), radius));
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
		source.sendFeedback(Text.translatable("resourceledger.command.imported", name, result.list().size()));
		return 1;
	}

	/** Shows or hides the list on the screen, and says which, since a hidden list is easy to forget. */
	public static void toggleHud(MinecraftClient client) {
		LedgerConfig config = LedgerConfig.get();
		config.hudEnabled = !config.hudEnabled;
		LedgerConfig.save();
		if (client.player != null) {
			client.player.sendMessage(Text.translatable(config.hudEnabled
					? "resourceledger.hud.shown" : "resourceledger.hud.hidden"), true);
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
	private static void markCorner(MinecraftClient client) {
		if (client.player == null) {
			return;
		}
		BlockPos pos = client.player.getBlockPos();
		HitResult target = client.crosshairTarget;
		if (target instanceof BlockHitResult block && target.getType() == HitResult.Type.BLOCK) {
			pos = block.getBlockPos();
		}
		client.player.sendMessage(Storage.markCorner(pos), true);
	}
}
