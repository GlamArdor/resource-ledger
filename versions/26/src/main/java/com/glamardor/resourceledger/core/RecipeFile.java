package com.glamardor.resourceledger.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A player's own recipes, laid over the game's.
 *
 * <pre>{@code
 * {
 *   "names":    { "reign:fluff": "Пух" },
 *   "icons":    { "reign:fluff": "minecraft:white_wool" },
 *   "groups":   { "#my:stones": ["minecraft:stone", "minecraft:andesite"] },
 *   "base":     ["reign:fluff"],
 *   "not_base": ["minecraft:string"],
 *   "remove":   ["minecraft:bread"],
 *   "recipes": [
 *     { "result": "minecraft:oak_planks", "count": 3,
 *       "ingredients": { "#minecraft:oak_logs": 1 }, "station": "Пень" }
 *   ]
 * }
 * }</pre>
 *
 * <p>A recipe here replaces every recipe the game has for the same result, because a server that
 * changes how planks are made has usually taken the old way away. {@code "keep_vanilla": true} on a
 * recipe keeps the game's ones next to it instead, and the planner takes the cheaper. Comments with
 * {@code //} are allowed, the file is meant to be edited by hand.
 */
public final class RecipeFile {

	private RecipeFile() {
	}

	/** Problems found while reading, one line each, for the log and the screen. */
	@SuppressWarnings("deprecation")
	public static List<String> apply(RecipeSet set, String text) {
		List<String> problems = new ArrayList<>();
		JsonObject json;
		try {
			JsonReader reader = new JsonReader(new StringReader(text));
			reader.setLenient(true);
			JsonElement tree = JsonParser.parseReader(reader);
			if (tree == null || !tree.isJsonObject()) {
				problems.add("not a JSON object");
				return problems;
			}
			json = tree.getAsJsonObject();
		} catch (Exception error) {
			problems.add(String.valueOf(error.getMessage()));
			return problems;
		}

		if (json.has("names")) {
			for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("names").entrySet()) {
				set.name(entry.getKey(), entry.getValue().getAsString());
			}
		}
		if (json.has("icons")) {
			for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("icons").entrySet()) {
				set.icon(entry.getKey(), entry.getValue().getAsString());
			}
		}
		if (json.has("groups")) {
			for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("groups").entrySet()) {
				List<String> values = new ArrayList<>();
				for (JsonElement value : entry.getValue().getAsJsonArray()) {
					values.add(value.getAsString());
				}
				String id = entry.getKey().startsWith("#") ? entry.getKey() : "#" + entry.getKey();
				set.defineGroup(id, values);
			}
		}
		for (String id : strings(json, "base")) {
			set.addBase(id);
		}
		for (String id : strings(json, "not_base")) {
			set.removeBase(id);
		}
		for (String id : strings(json, "remove")) {
			set.removeAll(id);
		}

		if (json.has("recipes")) {
			List<Recipe> replacing = new ArrayList<>();
			List<Recipe> keeping = new ArrayList<>();
			int index = 0;
			for (JsonElement element : json.getAsJsonArray("recipes")) {
				index++;
				try {
					JsonObject object = element.getAsJsonObject();
					String result = object.get("result").getAsString();
					double count = object.has("count") ? object.get("count").getAsDouble() : 1;
					if (count <= 0) {
						throw new IllegalArgumentException("count must be above zero");
					}
					Map<String, Double> inputs = new LinkedHashMap<>();
					JsonElement ingredients = object.get("ingredients");
					if (ingredients.isJsonObject()) {
						for (Map.Entry<String, JsonElement> entry : ingredients.getAsJsonObject().entrySet()) {
							Recipe.put(inputs, entry.getKey(), entry.getValue().getAsDouble());
						}
					} else {
						// The game's own list form: every entry is one of an item.
						for (JsonElement ingredient : ingredients.getAsJsonArray()) {
							Recipe.put(inputs, GameRecipes.ingredient(set, ingredient), 1);
						}
					}
					if (inputs.isEmpty()) {
						throw new IllegalArgumentException("no ingredients");
					}
					Recipe.Kind kind = Recipe.Kind.CUSTOM;
					if (object.has("type")) {
						kind = Recipe.Kind.valueOf(object.get("type").getAsString().toUpperCase(java.util.Locale.ROOT));
					}
					String station = object.has("station") ? object.get("station").getAsString() : "";
					Recipe recipe = new Recipe(result, count, inputs, kind, station);
					boolean keep = object.has("keep_vanilla") && object.get("keep_vanilla").getAsBoolean();
					(keep ? keeping : replacing).add(recipe);
				} catch (Exception error) {
					problems.add("recipe #" + index + ": " + error.getMessage());
				}
			}
			for (Recipe recipe : replacing) {
				set.removeAll(recipe.output());
			}
			replacing.forEach(set::add);
			keeping.forEach(set::add);
		}
		return problems;
	}

	private static List<String> strings(JsonObject json, String key) {
		List<String> out = new ArrayList<>();
		if (json.has(key)) {
			JsonArray array = json.getAsJsonArray(key);
			for (JsonElement element : array) {
				out.add(element.getAsString());
			}
		}
		return out;
	}

	// ---- the files a fresh install starts with ------------------------------------------------

	/** The kinds of wood whose logs the Reign stump turns into planks. */
	private static final String[][] WOODS = {
			{"oak", "#minecraft:oak_logs"}, {"spruce", "#minecraft:spruce_logs"},
			{"birch", "#minecraft:birch_logs"}, {"jungle", "#minecraft:jungle_logs"},
			{"acacia", "#minecraft:acacia_logs"}, {"dark_oak", "#minecraft:dark_oak_logs"},
			{"mangrove", "#minecraft:mangrove_logs"}, {"cherry", "#minecraft:cherry_logs"},
			{"pale_oak", "#minecraft:pale_oak_logs"}, {"crimson", "#minecraft:crimson_stems"},
			{"warped", "#minecraft:warped_stems"}};

	/**
	 * What the Reign server changes. A log is split on a stump into three billets on average
	 * (sixteen logs make forty-eight), a billet is one board, a board is four sticks or one block of
	 * planks. Wool is spun from thread four to four, thread from three fluff.
	 */
	public static String defaultReign() {
		StringBuilder out = new StringBuilder();
		out.append("// Рецепты сервера Reign. Файл можно править: каждый рецепт заменяет все\n");
		out.append("// ванильные рецепты того же предмета, если не указать \"keep_vanilla\": true.\n");
		out.append("// Количество может быть дробным: \"count\": 3 значит в среднем 3 штуки с одного раза.\n");
		out.append("{\n");
		out.append("  \"names\": { \"reign:fluff\": \"Пух\" },\n");
		out.append("  \"icons\": { \"reign:fluff\": \"minecraft:white_wool\" },\n");
		out.append("  \"base\": [ \"reign:fluff\" ],\n");
		out.append("  \"not_base\": [ \"minecraft:white_wool\", \"minecraft:string\" ],\n");
		out.append("  \"recipes\": [\n");
		for (String[] wood : WOODS) {
			out.append("    { \"result\": \"minecraft:").append(wood[0]).append("_planks\", \"count\": 3, ")
					.append("\"ingredients\": { \"").append(wood[1]).append("\": 1 }, \"station\": \"Пень\" },\n");
		}
		out.append("    { \"result\": \"minecraft:stick\", \"count\": 12, \"ingredients\": { \"#minecraft:logs\": 1 },")
				.append(" \"station\": \"Пень: бревно → 3 доски, доска → 4 палки\" },\n");
		out.append("    { \"result\": \"minecraft:white_wool\", \"count\": 4, \"ingredients\": { \"minecraft:string\": 4 } },\n");
		out.append("    { \"result\": \"minecraft:string\", \"count\": 1, \"ingredients\": { \"reign:fluff\": 3 } }\n");
		out.append("  ]\n");
		out.append("}\n");
		return out.toString();
	}

	/** An empty file of one's own recipes, with an example that does nothing until uncommented. */
	public static String defaultCustom() {
		return """
				// Свои рецепты. Каждый рецепт заменяет все ванильные рецепты того же предмета,
				// если не указать "keep_vanilla": true. Строки с // – комментарии.
				//
				// Пример: доски по 3 из бревна, палки по 12 из любого бревна.
				//   { "result": "minecraft:oak_planks", "count": 3, "ingredients": { "#minecraft:oak_logs": 1 } },
				//   { "result": "minecraft:stick", "count": 12, "ingredients": { "#minecraft:logs": 1 } }
				//
				// "base" – что не раскладывать дальше (добывается как есть), "not_base" – наоборот.
				// "names" – названия для предметов, которых нет в игре, например "my:fluff": "Пух".
				{
				  "names": {},
				  "base": [],
				  "not_base": [],
				  "remove": [],
				  "recipes": [
				  ]
				}
				""";
	}
}
