package com.glamardor.resourceledger.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Every recipe the planner may use, plus what it needs to read them: the item groups the recipes
 * refer to, and which things are not to be broken down any further.
 *
 * <p>A group id starts with {@code #}. Its members can be items or other groups, exactly like a
 * tag file of the game; {@link #members(String)} flattens that.
 */
public final class RecipeSet {

	private final Map<String, List<Recipe>> byOutput = new HashMap<>();
	private final Map<String, List<String>> groups = new HashMap<>();
	private final Set<String> base = new HashSet<>();
	private final Set<String> notBase = new HashSet<>();
	private final Map<String, String> names = new HashMap<>();
	private final Map<String, String> icons = new HashMap<>();
	private final Map<String, List<String>> flat = new HashMap<>();
	/** Smelting input to what comes out, filled the first time it is asked for. */
	private Map<String, String> smelted;
	private int anonymous;

	public RecipeSet copy() {
		RecipeSet copy = new RecipeSet();
		byOutput.forEach((output, list) -> copy.byOutput.put(output, new ArrayList<>(list)));
		groups.forEach((group, list) -> copy.groups.put(group, new ArrayList<>(list)));
		copy.base.addAll(base);
		copy.notBase.addAll(notBase);
		copy.names.putAll(names);
		copy.icons.putAll(icons);
		copy.anonymous = anonymous;
		return copy;
	}

	// ---- recipes ------------------------------------------------------------------------------

	public void add(Recipe recipe) {
		byOutput.computeIfAbsent(recipe.output(), key -> new ArrayList<>()).add(recipe);
		smelted = null;
	}

	/** Drops every way of making {@code output}, which is what a recipe file overriding it starts with. */
	public void removeAll(String output) {
		byOutput.remove(output);
		smelted = null;
	}

	public List<Recipe> recipesFor(String output) {
		return byOutput.getOrDefault(output, List.of());
	}

	public Set<String> outputs() {
		return byOutput.keySet();
	}

	/** What a furnace turns {@code input} into, or null if it does not smelt. */
	public String smeltingResult(String input) {
		if (smelted == null) {
			Map<String, String> map = new HashMap<>();
			for (List<Recipe> recipes : byOutput.values()) {
				for (Recipe recipe : recipes) {
					if (recipe.kind() != Recipe.Kind.SMELTING || recipe.inputs().size() != 1) {
						continue;
					}
					String from = recipe.inputs().keySet().iterator().next();
					if (isGroup(from)) {
						for (String member : members(from)) {
							map.putIfAbsent(member, recipe.output());
						}
					} else {
						map.putIfAbsent(from, recipe.output());
					}
				}
			}
			smelted = map;
		}
		return smelted.get(input);
	}

	// ---- groups -------------------------------------------------------------------------------

	/** @param id with the leading {@code #} */
	public void defineGroup(String id, Collection<String> values) {
		groups.put(id, new ArrayList<>(values));
		flat.clear();
		smelted = null;
	}

	/** Gives an unnamed list of alternatives (a recipe slot that takes any of several items) an id. */
	public String anonymousGroup(Collection<String> values) {
		String id = "#ledger:any_" + (++anonymous);
		defineGroup(id, values);
		return id;
	}

	public boolean hasGroup(String id) {
		return groups.containsKey(id);
	}

	public static boolean isGroup(String id) {
		return id.startsWith("#");
	}

	/** The direct entries of a group, as written: items and nested groups. */
	public List<String> entries(String group) {
		return groups.getOrDefault(group, List.of());
	}

	/** Every item a group stands for, nested groups opened up, first-mentioned first. */
	public List<String> members(String group) {
		List<String> cached = flat.get(group);
		if (cached != null) {
			return cached;
		}
		LinkedHashSet<String> out = new LinkedHashSet<>();
		collect(group, out, new HashSet<>());
		List<String> result = List.copyOf(out);
		flat.put(group, result);
		return result;
	}

	private void collect(String group, Set<String> out, Set<String> seen) {
		if (!seen.add(group)) {
			return;
		}
		for (String entry : groups.getOrDefault(group, List.of())) {
			if (isGroup(entry)) {
				collect(entry, out, seen);
			} else {
				out.add(entry);
			}
		}
	}

	// ---- what is not broken down --------------------------------------------------------------

	public void addBase(String id) {
		notBase.remove(id);
		base.add(id);
	}

	public void removeBase(String id) {
		base.remove(id);
		notBase.add(id);
	}

	/**
	 * Whether this is something to go and get rather than to make. Listed directly, or a member of a
	 * listed group – unless a recipe file took that particular item off the list again.
	 */
	public boolean isBase(String id) {
		if (notBase.contains(id)) {
			return false;
		}
		if (base.contains(id)) {
			return true;
		}
		if (isGroup(id)) {
			List<String> members = members(id);
			if (members.isEmpty()) {
				return true;
			}
			for (String member : members) {
				if (!isBase(member)) {
					return false;
				}
			}
			return true;
		}
		for (String entry : base) {
			if (isGroup(entry) && members(entry).contains(id)) {
				return true;
			}
		}
		return false;
	}

	// ---- names for things the game does not know ----------------------------------------------

	public void name(String id, String name) {
		names.put(id, name);
	}

	public String nameOf(String id) {
		return names.get(id);
	}

	public void icon(String id, String item) {
		icons.put(id, item);
	}

	public String iconOf(String id) {
		return icons.get(id);
	}

	public Map<String, String> names() {
		return new LinkedHashMap<>(names);
	}
}
