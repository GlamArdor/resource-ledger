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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Reads the game's own recipes and item tags out of its data folder.
 *
 * <p>Since 1.21.2 a client in multiplayer is no longer sent the recipes, only the handful its
 * recipe book has unlocked, and in a shape without exact ingredients. The game jar still carries
 * every vanilla recipe as JSON, though – it needs them for singleplayer – so that is where they are
 * read from, the same in the main menu, in singleplayer and on any server.
 */
public final class GameRecipes {

	/**
	 * Things that are mined, farmed or dropped rather than made, even where the game has a recipe
	 * for them too: diorite can be crafted from cobblestone and quartz, but nobody gathering for a
	 * build should be told to.
	 */
	public static final List<String> DEFAULT_BASE = List.of(
			"#minecraft:logs", "minecraft:bamboo",
			"minecraft:cobblestone", "minecraft:cobbled_deepslate", "minecraft:blackstone",
			"minecraft:granite", "minecraft:diorite", "minecraft:andesite", "minecraft:calcite",
			"minecraft:tuff", "minecraft:deepslate", "minecraft:basalt", "minecraft:netherrack",
			"minecraft:end_stone", "minecraft:sand", "minecraft:red_sand", "minecraft:gravel",
			"minecraft:dirt", "minecraft:mud", "minecraft:clay_ball", "minecraft:snowball",
			"minecraft:iron_ingot", "minecraft:gold_ingot", "minecraft:copper_ingot",
			"minecraft:coal", "minecraft:diamond", "minecraft:emerald", "minecraft:lapis_lazuli",
			"minecraft:redstone", "minecraft:quartz", "minecraft:amethyst_shard",
			"minecraft:white_wool", "minecraft:string", "minecraft:leather", "minecraft:wheat",
			"minecraft:slime_ball", "minecraft:bone_meal", "minecraft:melon_slice",
			"minecraft:honey_bottle", "minecraft:resin_clump",
			"minecraft:white_dye", "minecraft:orange_dye", "minecraft:magenta_dye",
			"minecraft:light_blue_dye", "minecraft:yellow_dye", "minecraft:lime_dye",
			"minecraft:pink_dye", "minecraft:gray_dye", "minecraft:light_gray_dye",
			"minecraft:cyan_dye", "minecraft:purple_dye", "minecraft:blue_dye",
			"minecraft:brown_dye", "minecraft:green_dye", "minecraft:red_dye", "minecraft:black_dye");

	private GameRecipes() {
	}

	/**
	 * @param root the root of the game jar (or anything laid out like it), holding
	 *             {@code data/minecraft/recipe} and {@code data/minecraft/tags/item}
	 */
	public static RecipeSet load(Path root) throws IOException {
		RecipeSet set = new RecipeSet();
		Path tags = root.resolve("data/minecraft/tags/item");
		if (Files.isDirectory(tags)) {
			try (Stream<Path> files = Files.walk(tags)) {
				for (Path file : (Iterable<Path>) files.filter(GameRecipes::isJson)::iterator) {
					String name = tags.relativize(file).toString().replace('\\', '/');
					name = name.substring(0, name.length() - ".json".length());
					JsonObject json = read(file);
					List<String> values = new ArrayList<>();
					if (json != null && json.has("values")) {
						for (JsonElement value : json.getAsJsonArray("values")) {
							if (value.isJsonPrimitive()) {
								values.add(value.getAsString());
							} else if (value.isJsonObject() && value.getAsJsonObject().has("id")) {
								values.add(value.getAsJsonObject().get("id").getAsString());
							}
						}
					}
					set.defineGroup("#minecraft:" + name, values);
				}
			}
		}
		Path recipes = root.resolve("data/minecraft/recipe");
		if (Files.isDirectory(recipes)) {
			try (Stream<Path> files = Files.walk(recipes)) {
				for (Path file : (Iterable<Path>) files.filter(GameRecipes::isJson)::iterator) {
					JsonObject json = read(file);
					if (json != null) {
						try {
							parse(set, json);
						} catch (RuntimeException ignored) {
							// One odd file is not a reason to lose the other thousand.
						}
					}
				}
			}
		}
		// The pot is a "special" recipe with no ingredients in its file. Four bricks is the plain way.
		set.add(new Recipe("minecraft:decorated_pot", 1, Map.of("minecraft:brick", 4.0),
				Recipe.Kind.CRAFTING, ""));
		DEFAULT_BASE.forEach(set::addBase);
		addWorldRecipes(set);
		return set;
	}

	private static final String[] COLORS = {"white", "orange", "magenta", "light_blue", "yellow", "lime",
			"pink", "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"};

	/**
	 * Things made in the world rather than at a table, which no recipe file mentions: a stripped log
	 * is a log with an axe taken to it, concrete is its powder that met water.
	 */
	private static void addWorldRecipes(RecipeSet set) {
		for (String member : set.members("#minecraft:logs")) {
			int at = member.indexOf(":stripped_");
			if (at < 0) {
				continue;
			}
			String plain = member.substring(0, at + 1) + member.substring(at + ":stripped_".length());
			set.add(new Recipe(member, 1, Map.of(plain, 1.0), Recipe.Kind.CUSTOM, "axe"));
			set.removeBase(member);
		}
		for (String color : COLORS) {
			set.add(new Recipe("minecraft:" + color + "_concrete", 1,
					Map.of("minecraft:" + color + "_concrete_powder", 1.0), Recipe.Kind.CUSTOM, "water"));
		}
	}

	private static boolean isJson(Path path) {
		return path.toString().endsWith(".json") && Files.isRegularFile(path);
	}

	private static JsonObject read(Path file) {
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			JsonElement tree = JsonParser.parseReader(reader);
			return tree != null && tree.isJsonObject() ? tree.getAsJsonObject() : null;
		} catch (Exception error) {
			return null;
		}
	}

	static void parse(RecipeSet set, JsonObject json) {
		String type = json.has("type") ? json.get("type").getAsString() : "";
		switch (type) {
			case "minecraft:crafting_shaped" -> {
				JsonObject keys = json.getAsJsonObject("key");
				Map<Character, Integer> uses = new LinkedHashMap<>();
				for (JsonElement row : json.getAsJsonArray("pattern")) {
					for (char c : row.getAsString().toCharArray()) {
						if (c != ' ') {
							uses.merge(c, 1, Integer::sum);
						}
					}
				}
				Map<String, Double> inputs = new LinkedHashMap<>();
				for (Map.Entry<Character, Integer> use : uses.entrySet()) {
					JsonElement key = keys.get(String.valueOf(use.getKey()));
					if (key == null) {
						return;
					}
					Recipe.put(inputs, ingredient(set, key), use.getValue());
				}
				addResult(set, json, inputs, Recipe.Kind.CRAFTING);
			}
			case "minecraft:crafting_shapeless" -> {
				Map<String, Double> inputs = new LinkedHashMap<>();
				for (JsonElement ingredient : json.getAsJsonArray("ingredients")) {
					Recipe.put(inputs, ingredient(set, ingredient), 1);
				}
				addResult(set, json, inputs, Recipe.Kind.CRAFTING);
			}
			case "minecraft:crafting_transmute" -> {
				Map<String, Double> inputs = new LinkedHashMap<>();
				Recipe.put(inputs, ingredient(set, json.get("input")), 1);
				Recipe.put(inputs, ingredient(set, json.get("material")), 1);
				addResult(set, json, inputs, Recipe.Kind.CRAFTING);
			}
			case "minecraft:stonecutting" -> {
				Map<String, Double> inputs = new LinkedHashMap<>();
				Recipe.put(inputs, ingredient(set, json.get("ingredient")), 1);
				addResult(set, json, inputs, Recipe.Kind.STONECUTTING);
			}
			// Blasting, smoking and the campfire only ever repeat what the furnace does.
			case "minecraft:smelting" -> {
				Map<String, Double> inputs = new LinkedHashMap<>();
				Recipe.put(inputs, ingredient(set, json.get("ingredient")), 1);
				addResult(set, json, inputs, Recipe.Kind.SMELTING);
			}
			default -> {
			}
		}
	}

	private static void addResult(RecipeSet set, JsonObject json, Map<String, Double> inputs, Recipe.Kind kind) {
		JsonElement result = json.get("result");
		if (result == null || inputs.isEmpty()) {
			return;
		}
		String id;
		int count = 1;
		if (result.isJsonPrimitive()) {
			id = result.getAsString();
		} else {
			JsonObject object = result.getAsJsonObject();
			id = object.get("id").getAsString();
			if (object.has("count")) {
				count = object.get("count").getAsInt();
			}
			// A result with components (a filled map, a firework of one colour) is not the plain
			// item a material list asks for.
			if (object.has("components")) {
				return;
			}
		}
		set.add(new Recipe(id, count, inputs, kind, ""));
	}

	/** An ingredient as written in a recipe file: one item, one tag, or a list of either. */
	static String ingredient(RecipeSet set, JsonElement element) {
		if (element.isJsonPrimitive()) {
			return element.getAsString();
		}
		if (element.isJsonArray()) {
			JsonArray array = element.getAsJsonArray();
			if (array.size() == 1) {
				return ingredient(set, array.get(0));
			}
			List<String> values = new ArrayList<>();
			for (JsonElement value : array) {
				values.add(ingredient(set, value));
			}
			return set.anonymousGroup(values);
		}
		JsonObject object = element.getAsJsonObject();
		if (object.has("item")) {
			return object.get("item").getAsString();
		}
		if (object.has("tag")) {
			return "#" + object.get("tag").getAsString();
		}
		throw new IllegalArgumentException("unknown ingredient " + element);
	}
}
