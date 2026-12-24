package com.glamardor.resourceledger.data;

import com.glamardor.resourceledger.ResourceLedger;
import com.glamardor.resourceledger.storage.Storage;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Vanilla recipes a server turned out not to have: laid out on the grid, they gave no result. Kept
 * per server, across restarts, so each is tried once and then never offered there again.
 * {@code /ledger reload} does not forget them; deleting the file does.
 */
public final class RejectedRecipes {

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final String FILE = "rejected_recipes.json";

	private static Map<String, Set<String>> rejected;

	private RejectedRecipes() {
	}

	public static boolean isRejected(String recipe) {
		Set<String> set = all().get(Storage.worldKey());
		return set != null && set.contains(recipe);
	}

	public static void reject(String recipe) {
		String key = Storage.worldKey();
		if (key.isEmpty()) {
			return;
		}
		if (all().computeIfAbsent(key, k -> new TreeSet<>()).add(recipe)) {
			save();
		}
	}

	private static Map<String, Set<String>> all() {
		if (rejected == null) {
			rejected = new HashMap<>();
			Path path = ResourceLedger.folder().resolve(FILE);
			if (Files.exists(path)) {
				try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
					Map<String, Set<String>> loaded = GSON.fromJson(reader,
							new TypeToken<Map<String, TreeSet<String>>>() { }.getType());
					if (loaded != null) {
						rejected.putAll(loaded);
					}
				} catch (Exception error) {
					ResourceLedger.LOGGER.warn("{} could not be read", FILE, error);
				}
			}
		}
		return rejected;
	}

	private static void save() {
		Path path = ResourceLedger.folder().resolve(FILE);
		try {
			Files.createDirectories(path.getParent());
			try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
				GSON.toJson(rejected, writer);
			}
		} catch (Exception error) {
			ResourceLedger.LOGGER.warn("{} could not be saved", FILE, error);
		}
	}
}
