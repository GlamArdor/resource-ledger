package com.glamardor.resourceledger.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One way of making something.
 *
 * <p>Everything is a plain string here: an item id ({@code minecraft:stone}), a group of
 * interchangeable items ({@code #minecraft:oak_logs}), or an id the game does not know at all
 * ({@code reign:fluff}) for things a server makes out of renamed items. Keeping the game's classes
 * out of this package is what lets the planner be checked by a plain test against the real recipes.
 *
 * @param output  what comes out
 * @param count   how many come out of one craft; a fraction is fine (sixteen logs make forty-eight
 *                planks on average, say)
 * @param inputs  what one craft takes, in the order the recipe lists it
 * @param kind    where it is made, which decides what the crafting helper can do with it
 * @param station free text for recipes the game does not know, shown next to the result
 */
public record Recipe(String output, double count, Map<String, Double> inputs, Kind kind, String station) {

	public enum Kind {
		CRAFTING,
		SMELTING,
		STONECUTTING,
		/** From a recipe file: a stump, a server's own machine, anything. */
		CUSTOM
	}

	public Recipe {
		inputs = Collections.unmodifiableMap(new LinkedHashMap<>(inputs));
		station = station == null ? "" : station;
	}

	/** Adds {@code amount} of {@code id} to an input map, merging repeats (a pattern names a key many times). */
	static void put(Map<String, Double> inputs, String id, double amount) {
		inputs.merge(id, amount, Double::sum);
	}
}
