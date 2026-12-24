package com.glamardor.resourceledger.gui;

import com.glamardor.resourceledger.Ledger;
import com.glamardor.resourceledger.config.ConfigScreenMarker;
import com.glamardor.resourceledger.config.HudCorner;
import com.glamardor.resourceledger.config.LedgerConfig;
import com.glamardor.resourceledger.config.RecipeMode;
import me.shedaniel.clothconfig2.api.ConfigBuilder;
import me.shedaniel.clothconfig2.api.ConfigCategory;
import me.shedaniel.clothconfig2.api.ConfigEntryBuilder;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Cloth Config version of the settings screen.
 *
 * <p>Only ever reached by way of {@link ConfigScreenFactory}, which checks that Cloth is installed
 * first: naming these classes anywhere that runs unconditionally would break the mod for everybody
 * who does not have it.
 */
final class ClothConfigScreens {

	/** Widgets to read back into the config every tick, so the HUD follows the edits. */
	private static final List<Runnable> LIVE = new ArrayList<>();

	private ClothConfigScreens() {
	}

	static Screen build(@Nullable Screen parent) {
		LedgerConfig config = LedgerConfig.get();
		LedgerConfig defaults = new LedgerConfig();
		LIVE.clear();

		ConfigBuilder builder = ConfigBuilder.create()
				.setParentScreen(parent)
				.setTitle(Component.translatable("resourceledger.config.title"))
				.setSavingRunnable(() -> {
					LivePreview.markSaved();
					LedgerConfig.save();
					Ledger.invalidate();
				});

		// The world stays in view behind the settings, the same in every one of these mods.
		builder.setTransparentBackground(true);
		// One long list with the categories down the side, rather than tabs. Tabbed, the search box
		// only looks inside the tab you are standing in.
		builder.setGlobalized(true);
		builder.setGlobalizedExpanded(true);

		ConfigEntryBuilder entries = builder.entryBuilder();

		ConfigCategory recipes = category(builder, "recipes");
		var mode = entries.startEnumSelector(option("recipe_mode"), RecipeMode.class, config.recipeMode)
				.setDefaultValue(defaults.recipeMode)
				.setEnumNameProvider(value -> Component.translatable(((RecipeMode) value).translationKey()))
				.setTooltip(tooltip("recipe_mode"))
				.setSaveConsumer(value -> config.recipeMode = value)
				.build();
		LIVE.add(() -> config.recipeMode = mode.getValue());
		recipes.addEntry(mode);

		ConfigCategory counting = category(builder, "counting");
		counting.addEntry(toggle(entries, "count_inventory", config.countInventory, defaults.countInventory,
				value -> config.countInventory = value));
		counting.addEntry(toggle(entries, "count_nested", config.countNested, defaults.countNested,
				value -> config.countNested = value));
		counting.addEntry(slider(entries, "area_radius", config.areaRadius, defaults.areaRadius,
				LedgerConfig.MIN_RADIUS, LedgerConfig.MAX_RADIUS, value -> config.areaRadius = value, Units::blocks));

		ConfigCategory hud = category(builder, "hud");
		hud.addEntry(toggle(entries, "hud_enabled", config.hudEnabled, defaults.hudEnabled,
				value -> config.hudEnabled = value));
		var corner = entries.startEnumSelector(option("hud_corner"), HudCorner.class, config.hudCorner)
				.setDefaultValue(defaults.hudCorner)
				.setEnumNameProvider(value -> Component.translatable(((HudCorner) value).translationKey()))
				.setTooltip(tooltip("hud_corner"))
				.setSaveConsumer(value -> config.hudCorner = value)
				.build();
		LIVE.add(() -> config.hudCorner = corner.getValue());
		hud.addEntry(corner);
		hud.addEntry(toggle(entries, "hud_gather_view", config.hudGatherView, defaults.hudGatherView,
				value -> config.hudGatherView = value));
		hud.addEntry(slider(entries, "hud_lines", config.hudLines, defaults.hudLines,
				LedgerConfig.MIN_LINES, LedgerConfig.MAX_LINES, value -> config.hudLines = value, Units::lines));
		hud.addEntry(slider(entries, "hud_scale", config.hudScale, defaults.hudScale,
				LedgerConfig.MIN_SCALE, LedgerConfig.MAX_SCALE, value -> config.hudScale = value, Units::percent));
		hud.addEntry(slider(entries, "hud_background", config.hudBackground, defaults.hudBackground,
				0, 100, value -> config.hudBackground = value, Units::percent));

		ConfigCategory world = category(builder, "world");
		world.addEntry(toggle(entries, "outlines", config.outlines, defaults.outlines,
				value -> config.outlines = value));
		world.addEntry(toggle(entries, "outline_scanned", config.outlineScanned, defaults.outlineScanned,
				value -> config.outlineScanned = value));
		world.addEntry(toggle(entries, "outline_areas", config.outlineAreas, defaults.outlineAreas,
				value -> config.outlineAreas = value));

		ConfigCategory crafting = category(builder, "crafting");
		crafting.addEntry(toggle(entries, "crafting_helper", config.craftingHelper, defaults.craftingHelper,
				value -> config.craftingHelper = value));
		crafting.addEntry(toggle(entries, "furnace_helper", config.furnaceHelper, defaults.furnaceHelper,
				value -> config.furnaceHelper = value));
		crafting.addEntry(toggle(entries, "furnace_fuel", config.furnaceFuel, defaults.furnaceFuel,
				value -> config.furnaceFuel = value));
		crafting.addEntry(toggle(entries, "furnace_collect", config.furnaceCollect, defaults.furnaceCollect,
				value -> config.furnaceCollect = value));
		crafting.addEntry(toggle(entries, "stonecutter_helper", config.stonecutterHelper, defaults.stonecutterHelper,
				value -> config.stonecutterHelper = value));

		Screen built = ConfigScreenMarker.mark(builder.build());
		LivePreview.start(built, LIVE);
		return built;
	}

	// ── helpers ─────────────────────────────────────────────────────────────

	private static ConfigCategory category(ConfigBuilder builder, String name) {
		return builder.getOrCreateCategory(Component.translatable("resourceledger.category." + name));
	}

	private static Component option(String key) {
		return Component.translatable("resourceledger.option." + key);
	}

	private static Component tooltip(String key) {
		return Component.translatable("resourceledger.option." + key + ".tooltip");
	}

	private static me.shedaniel.clothconfig2.gui.entries.BooleanListEntry toggle(
			ConfigEntryBuilder entries, String key, boolean current, boolean fallback,
			Consumer<Boolean> setter) {
		var entry = entries.startBooleanToggle(option(key), current)
				.setDefaultValue(fallback)
				.setTooltip(tooltip(key))
				.setSaveConsumer(setter)
				.build();
		LIVE.add(() -> setter.accept(entry.getValue()));
		return entry;
	}

	/** Cloth's sliders are whole numbers only, which is why every number here is one. */
	private static me.shedaniel.clothconfig2.gui.entries.IntegerSliderEntry slider(
			ConfigEntryBuilder entries, String key, int current, int fallback, int min, int max,
			Consumer<Integer> setter, Function<Integer, Component> display) {
		var entry = entries.startIntSlider(option(key), clamp(current, min, max), min, max)
				.setDefaultValue(fallback)
				.setTextGetter(display::apply)
				.setTooltip(tooltip(key))
				.setSaveConsumer(setter)
				.build();
		LIVE.add(() -> setter.accept(entry.getValue()));
		return entry;
	}

	private static int clamp(int value, int min, int max) {
		return value < min ? min : Math.min(value, max);
	}
}
