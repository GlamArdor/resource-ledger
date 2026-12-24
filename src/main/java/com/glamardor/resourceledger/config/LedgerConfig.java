package com.glamardor.resourceledger.config;

import com.glamardor.resourceledger.ResourceLedger;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Plain settings holder, kept as JSON in the mod's config folder.
 *
 * <p>Free of Cloth Config and Mod Menu types on purpose: both are optional, and the mod has to run
 * with neither installed. Every value is a whole number, a switch or a choice from a list, because
 * Cloth's sliders are whole numbers only.
 */
public class LedgerConfig {

	// ── Recipes ──────────────────────────────────────────────────────────────

	/** Which recipes the list is broken down with. */
	public RecipeMode recipeMode = RecipeMode.VANILLA;

	// ── What counts as collected ─────────────────────────────────────────────

	/** What the player carries counts too, not only the chests. */
	public boolean countInventory = true;

	/** Shulker boxes and bundles inside a chest are opened up and counted. */
	public boolean countNested = true;

	/** How far around the player "an area around me" reaches, in blocks. */
	public int areaRadius = 8;

	// ── Screen on the HUD ────────────────────────────────────────────────────

	/** The list stays on the screen while playing. */
	public boolean hudEnabled = true;

	public HudCorner hudCorner = HudCorner.TOP_RIGHT;

	/** How many lines the list on the screen shows at most. */
	public int hudLines = 10;

	/** Size of the list on the screen, in percent. */
	public int hudScale = 100;

	/** How dark the plate under the list on the screen is, in percent. Zero is no plate. */
	public int hudBackground = 40;

	/** The list on the screen shows what to gather rather than what to build with. */
	public boolean hudGatherView = false;

	// ── In the world ─────────────────────────────────────────────────────────

	/** Chests in the areas get a frame: red until opened once, green after. */
	public boolean outlines = true;

	/** Green frames for chests already looked into. Off, only the ones still to open are marked. */
	public boolean outlineScanned = true;

	/** The frames of the areas themselves. */
	public boolean outlineAreas = true;

	// ── Crafting table, furnaces, stonecutter ────────────────────────────────

	/** Next to the crafting table and the inventory, what from the list can be made right now. */
	public boolean craftingHelper = true;

	/** The same next to the furnace, the blast furnace and the smoker. */
	public boolean furnaceHelper = true;

	/** A furnace filled from the panel gets fuel from the inventory too, if it has too little. */
	public boolean furnaceFuel = true;

	/** An open furnace hands what it has finished straight to the inventory, if the list wants it. */
	public boolean furnaceCollect = true;

	/** The same next to the stonecutter. */
	public boolean stonecutterHelper = true;

	// ── Remembered between sessions ──────────────────────────────────────────

	/** The list being worked on. */
	public String activeList = "";

	/** The list screen shows only what is still missing. */
	public boolean onlyMissing = true;

	/** The list screen shows what to gather rather than the list itself. */
	public boolean gatherView = false;

	/** Litematica's lists come in by what is still missing from the build, not by the total. */
	public boolean importMissing = false;

	// ── Bookkeeping ──────────────────────────────────────────────────────────

	/**
	 * Deliberately starts at zero rather than at the current version: Gson runs the field
	 * initialisers and then overwrites only what the file actually contains, so a default of
	 * "current" would mark every old file as already migrated.
	 */
	public int configVersion = 0;

	private static final int CURRENT_VERSION = 1;

	public static final int MIN_RADIUS = 1;
	public static final int MAX_RADIUS = 48;
	public static final int MIN_LINES = 3;
	public static final int MAX_LINES = 40;
	public static final int MIN_SCALE = 50;
	public static final int MAX_SCALE = 200;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path PATH = ResourceLedger.folder().resolve("settings.json");

	private static LedgerConfig instance;

	public static LedgerConfig get() {
		if (instance == null) {
			load();
		}
		return instance;
	}

	public static void load() {
		LedgerConfig loaded = null;
		try {
			if (Files.exists(PATH)) {
				try (Reader reader = Files.newBufferedReader(PATH, StandardCharsets.UTF_8)) {
					JsonElement tree = JsonParser.parseReader(reader);
					if (tree != null && tree.isJsonObject()) {
						loaded = GSON.fromJson(tree, LedgerConfig.class);
					}
				}
			}
		} catch (Exception error) {
			ResourceLedger.LOGGER.warn("settings could not be read, using the defaults", error);
			loaded = null;
		}
		instance = loaded != null ? loaded : new LedgerConfig();
		instance.sanitize();
		save();
	}

	public static void save() {
		if (instance == null) {
			instance = new LedgerConfig();
		}
		instance.sanitize();
		try {
			Files.createDirectories(PATH.getParent());
			// UTF-8 spelled out: list names are Russian, and the platform default on Windows is not.
			try (Writer writer = Files.newBufferedWriter(PATH, StandardCharsets.UTF_8)) {
				GSON.toJson(instance, writer);
			}
		} catch (Exception error) {
			ResourceLedger.LOGGER.warn("settings could not be saved", error);
		}
	}

	/** Fills in anything a hand-edited or older file left null or out of range. */
	private void sanitize() {
		configVersion = CURRENT_VERSION;
		if (recipeMode == null) {
			recipeMode = RecipeMode.VANILLA;
		}
		if (hudCorner == null) {
			hudCorner = HudCorner.TOP_RIGHT;
		}
		if (activeList == null) {
			activeList = "";
		}
		areaRadius = clamp(areaRadius, MIN_RADIUS, MAX_RADIUS);
		hudLines = clamp(hudLines, MIN_LINES, MAX_LINES);
		hudScale = clamp(hudScale, MIN_SCALE, MAX_SCALE);
		hudBackground = clamp(hudBackground, 0, 100);
	}

	private static int clamp(int value, int min, int max) {
		return value < min ? min : Math.min(value, max);
	}

	/** Puts every setting back to its default, in place. Which list is open is not a setting and stays. */
	public void resetToDefaults() {
		String list = activeList;
		boolean missing = onlyMissing;
		boolean gather = gatherView;
		boolean importBy = importMissing;
		copyInto(new LedgerConfig(), this);
		activeList = list;
		onlyMissing = missing;
		gatherView = gather;
		importMissing = importBy;
		save();
	}

	/** Copies every public field across. */
	public static void copyInto(LedgerConfig from, LedgerConfig to) {
		for (Field field : LedgerConfig.class.getFields()) {
			if (Modifier.isStatic(field.getModifiers())) {
				continue;
			}
			try {
				field.set(to, field.get(from));
			} catch (IllegalAccessException ignored) {
			}
		}
	}

	/** @return a detached copy, for previewing edits that can still be discarded. */
	public LedgerConfig copy() {
		LedgerConfig copy = new LedgerConfig();
		copyInto(this, copy);
		return copy;
	}
}
