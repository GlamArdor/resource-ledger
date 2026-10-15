package com.glamardor.resourceledger.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The vanilla crafting recipes with their layout, cell by cell, for laying a recipe out on the grid
 * by hand when the recipe book has not unlocked it.
 *
 * <p>These are what the game jar says, not what the server has: a server can drop or change any of
 * them. Whoever lays one out has to check that the server agrees, by whether a result shows up.
 */
public final class GridRecipes {

	/**
	 * @param name   the recipe file, {@code oak_stairs}: what a rejection is remembered by
	 * @param width  for a shaped recipe; a shapeless one is laid out row by row
	 * @param cells  {@code width * height} for a shaped recipe, row by row, an empty list for an empty
	 *               cell; for a shapeless one, one entry per ingredient. Each entry lists the items
	 *               that fit there.
	 */
	public record Layout(String name, String output, int count, boolean shaped, int width, int height,
			List<List<String>> cells) {

		public boolean fits(int gridWidth, int gridHeight) {
			return shaped ? width <= gridWidth && height <= gridHeight : cells.size() <= gridWidth * gridHeight;
		}
	}

	private final Map<String, List<Layout>> byOutput = new HashMap<>();

	private GridRecipes() {
	}

	public static GridRecipes empty() {
		return new GridRecipes();
	}

	public List<Layout> forOutput(String output) {
		return byOutput.getOrDefault(output, List.of());
	}

	/**
	 * @param root   the game jar root
	 * @param groups the tags, as read by {@link GameRecipes}
	 */
	public static GridRecipes load(Path root, RecipeSet groups) throws IOException {
		GridRecipes out = new GridRecipes();
		Path recipes = root.resolve("data/minecraft/recipe");
		if (!Files.isDirectory(recipes)) {
			return out;
		}
		try (Stream<Path> files = Files.walk(recipes)) {
			for (Path file : (Iterable<Path>) files.filter(path -> path.toString().endsWith(".json"))::iterator) {
				String name = recipes.relativize(file).toString().replace('\\', '/');
				name = name.substring(0, name.length() - ".json".length());
				try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
					JsonElement tree = JsonParser.parseReader(reader);
					if (tree != null && tree.isJsonObject()) {
						Layout layout = parse(name, tree.getAsJsonObject(), groups);
						if (layout != null) {
							out.byOutput.computeIfAbsent(layout.output(), key -> new ArrayList<>()).add(layout);
						}
					}
				} catch (Exception ignored) {
					// One odd file is not a reason to lose the others.
				}
			}
		}
		return out;
	}

	static Layout parse(String name, JsonObject json, RecipeSet groups) {
		String type = json.has("type") ? json.get("type").getAsString() : "";
		JsonElement result = json.get("result");
		if (result == null || !result.isJsonObject()) {
			return null;
		}
		JsonObject resultObject = result.getAsJsonObject();
		// A result with components is not the plain item a list asks for.
		if (resultObject.has("components") || !resultObject.has("id")) {
			return null;
		}
		String output = resultObject.get("id").getAsString();
		int count = resultObject.has("count") ? resultObject.get("count").getAsInt() : 1;
		switch (type) {
			case "minecraft:crafting_shaped" -> {
				JsonObject keys = json.getAsJsonObject("key");
				JsonArray pattern = json.getAsJsonArray("pattern");
				int height = pattern.size();
				int width = 0;
				for (JsonElement row : pattern) {
					width = Math.max(width, row.getAsString().length());
				}
				List<List<String>> cells = new ArrayList<>();
				for (JsonElement row : pattern) {
					String line = row.getAsString();
					for (int column = 0; column < width; column++) {
						char c = column < line.length() ? line.charAt(column) : ' ';
						if (c == ' ') {
							cells.add(List.of());
							continue;
						}
						JsonElement key = keys.get(String.valueOf(c));
						if (key == null) {
							return null;
						}
						List<String> items = items(key, groups);
						if (items.isEmpty()) {
							return null;
						}
						cells.add(items);
					}
				}
				return new Layout(name, output, count, true, width, height, cells);
			}
			case "minecraft:crafting_shapeless" -> {
				List<List<String>> cells = new ArrayList<>();
				for (JsonElement ingredient : json.getAsJsonArray("ingredients")) {
					List<String> items = items(ingredient, groups);
					if (items.isEmpty()) {
						return null;
					}
					cells.add(items);
				}
				return cells.isEmpty() ? null : new Layout(name, output, count, false, 0, 0, cells);
			}
			default -> {
				return null;
			}
		}
	}

	/** Every item an ingredient accepts: one item, a tag opened up, or a list of either. */
	private static List<String> items(JsonElement element, RecipeSet groups) {
		Set<String> out = new LinkedHashSet<>();
		collect(element, groups, out);
		return List.copyOf(out);
	}

	private static void collect(JsonElement element, RecipeSet groups, Set<String> out) {
		if (element.isJsonPrimitive()) {
			String value = element.getAsString();
			if (RecipeSet.isGroup(value)) {
				out.addAll(groups.members(value));
			} else {
				out.add(value);
			}
		} else if (element.isJsonArray()) {
			for (JsonElement value : element.getAsJsonArray()) {
				collect(value, groups, out);
			}
		} else if (element.isJsonObject()) {
			JsonObject object = element.getAsJsonObject();
			if (object.has("item")) {
				out.add(object.get("item").getAsString());
			} else if (object.has("tag")) {
				out.addAll(groups.members("#" + object.get("tag").getAsString()));
			}
		}
	}
}
