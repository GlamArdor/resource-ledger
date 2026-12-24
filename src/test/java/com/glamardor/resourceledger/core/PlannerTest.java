package com.glamardor.resourceledger.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The planner against the real recipes of the game and the real list it was written for. */
class PlannerTest {

	private static RecipeSet vanilla() throws Exception {
		Path jar = Path.of(System.getProperty("ledger.clientJar"));
		URI uri = URI.create("jar:" + jar.toUri());
		FileSystem zip;
		try {
			zip = FileSystems.newFileSystem(uri, Map.of());
		} catch (java.nio.file.FileSystemAlreadyExistsException opened) {
			// The other test class in this run opened the jar already.
			zip = FileSystems.getFileSystem(uri);
		}
		return GameRecipes.load(zip.getPath("/"));
	}

	/** Russian item names from the game's assets, name to id, the way the mod builds it in game. */
	private static Map<String, String> russianNames() throws Exception {
		Path assets = Path.of(System.getProperty("user.home"), ".gradle/caches/fabric-loom/assets");
		Path index = assets.resolve("indexes/1.21.8-26.json");
		Assumptions.assumeTrue(Files.exists(index), "the game's assets are not downloaded");
		JsonObject objects = JsonParser.parseString(Files.readString(index)).getAsJsonObject().getAsJsonObject("objects");
		String hash = objects.getAsJsonObject("minecraft/lang/ru_ru.json").get("hash").getAsString();
		Path lang = assets.resolve("objects/" + hash.substring(0, 2) + "/" + hash);
		JsonObject json = JsonParser.parseString(Files.readString(lang, StandardCharsets.UTF_8)).getAsJsonObject();
		Map<String, String> out = new HashMap<>();
		for (String key : json.keySet()) {
			String[] parts = key.split("\\.");
			if (parts.length == 3 && (parts[0].equals("item") || parts[0].equals("block"))) {
				out.putIfAbsent(normal(json.get(key).getAsString()), parts[1] + ":" + parts[2]);
			}
		}
		return out;
	}

	private static String normal(String name) {
		return name.toLowerCase(Locale.ROOT).replace('ё', 'е').strip();
	}

	@Test
	void reignList() throws Exception {
		RecipeSet reign = vanilla();
		List<String> problems = RecipeFile.apply(reign, RecipeFile.defaultReign());
		Assertions.assertTrue(problems.isEmpty(), problems.toString());

		// a real list of materials, not part of the repository: -Dledger.list or run/list.txt
		Path listFile = Path.of(System.getProperty("ledger.list", "run/list.txt"));
		Assumptions.assumeTrue(Files.exists(listFile), "no list of materials to check against");
		Map<String, String> names = russianNames();
		Map<String, Long> list = new LinkedHashMap<>();
		for (ListText.Entry entry : ListText.parse(Files.readString(listFile, StandardCharsets.UTF_8))) {
			String id = names.get(normal(entry.name()));
			if (id == null) {
				System.out.println("unknown name: " + entry.name());
				continue;
			}
			list.merge(id, entry.count(), Long::sum);
		}
		System.out.println("list lines: " + list.size());

		Planner planner = new Planner(reign);
		Planner.Plan plan = planner.plan(list, Map.of());
		plan.gather().entrySet().stream()
				.sorted((a, b) -> Double.compare(b.getValue(), a.getValue()))
				.forEach(e -> System.out.printf("%-45s %8.1f%n", e.getKey(), e.getValue()));
		System.out.printf("smelts %.0f%n", plan.smelts());

		// Figures worked out by hand for the same list on the same rules.
		Assertions.assertEquals(4256, Math.ceil(plan.gather().get("minecraft:clay_ball") - 1e-6), 1.0);
		Assertions.assertEquals(17544, Math.ceil(plan.gather().get("minecraft:prismarine_shard") - 1e-6), 1.0);

		// Where each gathered thing goes adds up to how much of it is gathered.
		plan.gather().forEach((id, amount) -> Assertions.assertEquals(amount,
				plan.uses().get(id).values().stream().mapToDouble(Double::doubleValue).sum(), 1e-6, id));
		System.out.println("clay goes into: " + plan.uses().get("minecraft:clay_ball"));

		// With planks in the chest, fewer spruce logs are needed for the spruce stairs.
		Planner.Plan stocked = new Planner(reign).plan(Map.of("minecraft:spruce_stairs", 4L),
				Map.of("minecraft:spruce_planks", 6L));
		Assertions.assertNull(stocked.gather().get("#minecraft:spruce_logs"));
	}

	@Test
	void parsesEveryFormat() {
		Assertions.assertEquals(List.of(new ListText.Entry("Камень", 94)), ListText.parse("Камень 94 (1 ст. + 30 шт.)"));
		Assertions.assertEquals(List.of(new ListText.Entry("Лук-батун", 1)), ListText.parse(" Лук-батун 1 "));
		Assertions.assertEquals(List.of(new ListText.Entry("Box", 5)), ListText.parse("Box 5"));
		Assertions.assertEquals(List.of(new ListText.Entry("Stone", 64)), ListText.parse("Stone x64"));
		Assertions.assertEquals(List.of(new ListText.Entry("Jungle Planks", 807)),
				ListText.parse("\"Item\",\"Total\",\"Missing\",\"Available\"\n\"Jungle Planks\",807,0,0"));
		Assertions.assertEquals(List.of(new ListText.Entry("Еловые доски", 929)), ListText.parse(
				"+----+\n| Item | Total | Missing | Available |\n| Еловые доски    |   929 |       0 |         1 |"));
	}

	@Test
	void readsTheMissingColumn() {
		String table = "| Item | Total | Missing | Available |\n| Камень | 94 | 30 | 0 |\n| Доски | 10 | 0 | 0 |";
		Assertions.assertEquals(List.of(new ListText.Entry("Камень", 30)), ListText.parse(table, true));
		Assertions.assertEquals(List.of(new ListText.Entry("Камень", 94), new ListText.Entry("Доски", 10)),
				ListText.parse(table, false));
		Assertions.assertEquals(List.of(new ListText.Entry("Jungle Planks", 7)),
				ListText.parse("\"Jungle Planks\",807,7,0", true));
		Assertions.assertEquals(List.of(new ListText.Entry("Камень", 94)), ListText.parse("Камень 94", true));
	}
}
