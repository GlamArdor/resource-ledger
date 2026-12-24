package com.glamardor.resourceledger.config;

/** Which recipes the list is broken down with. */
public enum RecipeMode {
	/** The game's own recipes, as in singleplayer. */
	VANILLA,
	/** The game's recipes with the player's own file laid over them. */
	CUSTOM,
	/** The Reign server: stump, boards, sticks, wool from thread, plus what its recipe book sends. */
	REIGN;

	public String translationKey() {
		return "resourceledger.mode." + name().toLowerCase(java.util.Locale.ROOT);
	}

	public RecipeMode next() {
		return values()[(ordinal() + 1) % values().length];
	}
}
