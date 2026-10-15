package com.glamardor.resourceledger.core;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** The recipe layouts against the real recipe files of the game. */
class GridRecipesTest {

	private static GridRecipes load() throws Exception {
		Path jar = Path.of(System.getProperty("ledger.clientJar"));
		URI uri = URI.create("jar:" + jar.toUri());
		FileSystem zip;
		try {
			zip = FileSystems.newFileSystem(uri, Map.of());
		} catch (java.nio.file.FileSystemAlreadyExistsException opened) {
			// The other test class in this run opened the jar already.
			zip = FileSystems.getFileSystem(uri);
		}
		Path root = zip.getPath("/");
		return GridRecipes.load(root, GameRecipes.load(root));
	}

	@Test
	void layouts() throws Exception {
		GridRecipes recipes = load();

		GridRecipes.Layout stairs = recipes.forOutput("minecraft:oak_stairs").get(0);
		Assertions.assertTrue(stairs.shaped());
		Assertions.assertEquals(3, stairs.width());
		Assertions.assertEquals(3, stairs.height());
		Assertions.assertEquals(4, stairs.count());
		long filled = stairs.cells().stream().filter(cell -> !cell.isEmpty()).count();
		Assertions.assertEquals(6, filled);
		Assertions.assertFalse(stairs.fits(2, 2));

		// A tag is opened up into every item it stands for.
		GridRecipes.Layout chest = recipes.forOutput("minecraft:chest").get(0);
		Assertions.assertTrue(chest.cells().get(0).contains("minecraft:oak_planks"));
		Assertions.assertTrue(chest.cells().get(0).contains("minecraft:cherry_planks"));
		Assertions.assertTrue(chest.cells().get(4).isEmpty());

		// Two by two fits the inventory grid.
		GridRecipes.Layout table = recipes.forOutput("minecraft:crafting_table").get(0);
		Assertions.assertTrue(table.fits(2, 2));
		Assertions.assertEquals(List.of(2, 2), List.of(table.width(), table.height()));

		GridRecipes.Layout planks = recipes.forOutput("minecraft:oak_planks").get(0);
		Assertions.assertFalse(planks.shaped());
		Assertions.assertEquals(1, planks.cells().size());
		Assertions.assertTrue(planks.cells().get(0).contains("minecraft:stripped_oak_log"));
		Assertions.assertEquals("oak_planks", planks.name());
	}
}
