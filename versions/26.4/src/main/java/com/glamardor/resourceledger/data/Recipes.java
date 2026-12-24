package com.glamardor.resourceledger.data;

import com.glamardor.resourceledger.ResourceLedger;
import com.glamardor.resourceledger.config.RecipeMode;
import com.glamardor.resourceledger.core.GameRecipes;
import com.glamardor.resourceledger.core.GridRecipes;
import com.glamardor.resourceledger.core.Recipe;
import com.glamardor.resourceledger.core.RecipeFile;
import com.glamardor.resourceledger.core.RecipeSet;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.recipebook.RecipeCollection;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.RecipeDisplayEntry;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;

/**
 * The recipes for each mode, built on demand and rebuilt when a recipe file is edited.
 *
 * <ul>
 * <li>Vanilla: the game's own, read from its jar.</li>
 * <li>Custom: vanilla with {@code recipes_custom.json} laid over it.</li>
 * <li>Reign: vanilla, plus whatever the server's recipe book sent that the game does not have,
 *     with {@code recipes_reign.json} laid over both.</li>
 * </ul>
 */
public final class Recipes {

	public static final String CUSTOM_FILE = "recipes_custom.json";
	public static final String REIGN_FILE = "recipes_reign.json";

	@Nullable
	private static RecipeSet vanilla;
	@Nullable
	private static RecipeSet current;
	private static String currentKey = "";
	private static List<String> problems = List.of();

	private Recipes() {
	}

	/** The recipes for a mode. Cheap to call every tick: rebuilt only when something changed. */
	public static RecipeSet forMode(RecipeMode mode) {
		String key = mode + "|" + stamp(mode);
		if (current != null && key.equals(currentKey)) {
			return current;
		}
		RecipeSet set = vanilla().copy();
		List<String> found = new ArrayList<>();
		switch (mode) {
			case VANILLA -> {
			}
			case CUSTOM -> found.addAll(RecipeFile.apply(set, read(CUSTOM_FILE, RecipeFile.defaultCustom())));
			case REIGN -> {
				addServerRecipes(set);
				found.addAll(RecipeFile.apply(set, read(REIGN_FILE, RecipeFile.defaultReign())));
			}
		}
		for (String problem : found) {
			ResourceLedger.LOGGER.warn("recipe file: {}", problem);
		}
		problems = List.copyOf(found);
		current = set;
		currentKey = key;
		return set;
	}

	/** What was wrong with the recipe file of the current mode, if anything. */
	public static List<String> problems() {
		return problems;
	}

	/** Forgets everything built, so the next call reads the files again. */
	public static void reload() {
		current = null;
		currentKey = "";
	}

	public static Path file(String name) {
		return ResourceLedger.folder().resolve(name);
	}

	/** Writes the starting files on a fresh install, so there is something to open and edit. */
	public static void ensureFiles() {
		read(CUSTOM_FILE, RecipeFile.defaultCustom());
		read(REIGN_FILE, RecipeFile.defaultReign());
	}

	@Nullable
	private static GridRecipes grid;

	/** The vanilla crafting recipes with their layout, for laying out what the book has not unlocked. */
	public static GridRecipes grid() {
		if (grid == null) {
			Path root = GameFiles.rootWith("data/minecraft/recipe");
			GridRecipes loaded = null;
			if (root != null) {
				try {
					loaded = GridRecipes.load(root, vanilla());
				} catch (Exception error) {
					ResourceLedger.LOGGER.error("the game's recipe layouts could not be read", error);
				}
			}
			grid = loaded != null ? loaded : GridRecipes.empty();
		}
		return grid;
	}

	private static RecipeSet vanilla() {
		if (vanilla == null) {
			RecipeSet loaded = null;
			Path root = GameFiles.rootWith("data/minecraft/recipe");
			if (root != null) {
				try {
					long start = System.currentTimeMillis();
					loaded = GameRecipes.load(root);
					ResourceLedger.LOGGER.info("read {} recipe results from the game in {} ms",
							loaded.outputs().size(), System.currentTimeMillis() - start);
				} catch (Exception error) {
					ResourceLedger.LOGGER.error("the game's recipes could not be read", error);
				}
			} else {
				ResourceLedger.LOGGER.error("the game's recipes were not found in its jar");
			}
			vanilla = loaded != null ? loaded : new RecipeSet();
		}
		return vanilla;
	}

	/** What decides whether a mode's recipes are still current: its file, and the recipe book. */
	private static String stamp(RecipeMode mode) {
		return switch (mode) {
			case VANILLA -> "";
			case CUSTOM -> modified(CUSTOM_FILE);
			case REIGN -> modified(REIGN_FILE) + "|" + bookSize();
		};
	}

	private static String modified(String name) {
		try {
			Path path = file(name);
			return Files.exists(path) ? String.valueOf(Files.getLastModifiedTime(path).toMillis()) : "none";
		} catch (Exception error) {
			return "error";
		}
	}

	private static String read(String name, String fallback) {
		Path path = file(name);
		try {
			if (!Files.exists(path)) {
				Files.createDirectories(path.getParent());
				Files.writeString(path, fallback, StandardCharsets.UTF_8);
				return fallback;
			}
			return Files.readString(path, StandardCharsets.UTF_8);
		} catch (Exception error) {
			ResourceLedger.LOGGER.warn("{} could not be read", name, error);
			return fallback;
		}
	}

	// ---- the server's recipe book -------------------------------------------------------------

	private static int bookSize() {
		Minecraft client = Minecraft.getInstance();
		if (client.player == null) {
			return 0;
		}
		int size = 0;
		for (RecipeCollection collection : client.player.getRecipeBook().getCollections()) {
			size += collection.getRecipes().size();
		}
		return size;
	}

	/**
	 * Crafting-table recipes from the recipe book, the only recipes a server still sends. Mostly the
	 * vanilla ones again, which costs nothing since the cheapest wins; what a server adds of its own
	 * comes in this way.
	 */
	private static void addServerRecipes(RecipeSet set) {
		Minecraft client = Minecraft.getInstance();
		if (client.player == null) {
			return;
		}
		for (RecipeCollection collection : client.player.getRecipeBook().getCollections()) {
			for (RecipeDisplayEntry entry : collection.getRecipes()) {
				try {
					Recipe recipe = convert(set, entry.display());
					if (recipe != null && !alreadyKnown(set, recipe)) {
						set.add(recipe);
					}
				} catch (RuntimeException ignored) {
				}
			}
		}
	}

	private static boolean alreadyKnown(RecipeSet set, Recipe recipe) {
		for (Recipe known : set.recipesFor(recipe.output())) {
			if (known.count() == recipe.count() && known.inputs().keySet().equals(recipe.inputs().keySet())) {
				return true;
			}
		}
		return false;
	}

	@Nullable
	private static Recipe convert(RecipeSet set, RecipeDisplay display) {
		List<SlotDisplay> ingredients;
		SlotDisplay result;
		if (display instanceof ShapedCraftingRecipeDisplay shaped) {
			ingredients = shaped.ingredients();
			result = shaped.result();
		} else if (display instanceof ShapelessCraftingRecipeDisplay shapeless) {
			ingredients = shapeless.ingredients();
			result = shapeless.result();
		} else {
			return null;
		}
		ItemStack out;
		if (result instanceof SlotDisplay.ItemStackSlotDisplay stack) {
			out = stack.stack().create();
		} else if (result instanceof SlotDisplay.ItemSlotDisplay item) {
			out = new ItemStack(item.item());
		} else {
			return null;
		}
		if (out.isEmpty()) {
			return null;
		}
		Map<String, Double> inputs = new LinkedHashMap<>();
		for (SlotDisplay slot : ingredients) {
			if (slot instanceof SlotDisplay.Empty) {
				continue;
			}
			String id = ingredient(set, slot);
			if (id == null) {
				return null;
			}
			inputs.merge(id, 1.0, Double::sum);
		}
		if (inputs.isEmpty()) {
			return null;
		}
		return new Recipe(BuiltInRegistries.ITEM.getKey(out.getItem()).toString(), out.getCount(), inputs,
				Recipe.Kind.CRAFTING, "");
	}

	@Nullable
	private static String ingredient(RecipeSet set, SlotDisplay slot) {
		if (slot instanceof SlotDisplay.ItemSlotDisplay item) {
			return BuiltInRegistries.ITEM.getKey(item.item().value()).toString();
		}
		if (slot instanceof SlotDisplay.ItemStackSlotDisplay stack) {
			return BuiltInRegistries.ITEM.getKey(stack.stack().item().value()).toString();
		}
		if (slot instanceof SlotDisplay.TagSlotDisplay tag) {
			String id = tag.tag().unwrapKey().map(key -> "#" + key.location()).orElse(null);
			return id != null && set.hasGroup(id) ? id : null;
		}
		if (slot instanceof SlotDisplay.WithRemainder remainder) {
			return ingredient(set, remainder.input());
		}
		if (slot instanceof SlotDisplay.Composite composite) {
			List<String> values = new ArrayList<>();
			for (SlotDisplay part : composite.contents()) {
				String id = ingredient(set, part);
				if (id != null) {
					values.add(id);
				}
			}
			if (values.isEmpty()) {
				return null;
			}
			return values.size() == 1 ? values.get(0) : set.anonymousGroup(values);
		}
		return null;
	}
}
