package com.glamardor.resourceledger.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Works out what is still missing and what has to be gathered for it.
 *
 * <p>Two steps. First every thing on the list takes what the chests already hold of it, so a
 * finished item is crossed out. Then whatever is still short is broken down recipe by recipe, and
 * at every level the stock is asked first: planks in a chest lower the logs needed for stairs,
 * sandstone lowers the sand.
 *
 * <p>Of several recipes for one thing, the one needing the fewest gathered items wins: the
 * stonecutter makes one stair from one block where the crafting table needs one and a half, so
 * the stonecutter is the one planned for. Amounts stay fractional all the way through and are
 * rounded up only for display, the way a person would count them on paper.
 */
public final class Planner {

	private static final double EPSILON = 1e-6;
	private static final double INFINITE = Double.POSITIVE_INFINITY;

	private final RecipeSet set;
	private final Map<String, Recipe> chosen = new HashMap<>();
	private final Map<String, Double> costs = new HashMap<>();
	private final Map<String, GroupChoice> groupChoices = new HashMap<>();
	private final Set<String> visiting = new HashSet<>();

	public Planner(RecipeSet set) {
		this.set = set;
	}

	public RecipeSet recipes() {
		return set;
	}

	// ---- the result ----------------------------------------------------------------------------

	/** One line of the list after the stock has been taken into account. */
	public record Line(String id, long needed, long have) {
		public boolean done() {
			return have >= needed;
		}

		public long missing() {
			return Math.max(0, needed - have);
		}
	}

	/**
	 * @param lines    the list, in its own order
	 * @param gather   what has to be mined, farmed or bought, after the stock was used up
	 * @param stocked  how much of each gathered thing the stock already covers, for "have/need"
	 * @param craft    everything that still has to be made on the way, list items included
	 * @param smelts   how many items go through a furnace
	 * @param uses     for each gathered thing, how much of it each list line takes, largest first
	 */
	public record Plan(List<Line> lines, Map<String, Double> gather, Map<String, Double> stocked,
			Map<String, Double> craft, double smelts, Map<String, Map<String, Double>> uses) {
	}

	/**
	 * @param list  what is wanted, id to amount, in display order
	 * @param stock what is already there, id to amount; not modified
	 */
	public Plan plan(Map<String, Long> list, Map<String, Long> stock) {
		Map<String, Double> pool = new HashMap<>();
		stock.forEach((id, count) -> pool.put(id, count.doubleValue()));

		List<Line> lines = new ArrayList<>();
		Map<String, Double> remaining = new LinkedHashMap<>();
		for (Map.Entry<String, Long> entry : list.entrySet()) {
			String id = entry.getKey();
			long needed = entry.getValue();
			double have = take(pool, id, needed);
			lines.add(new Line(id, needed, Math.round(Math.floor(have + EPSILON))));
			if (needed - have > EPSILON) {
				remaining.put(id, needed - have);
			}
		}

		Expansion expansion = new Expansion(pool);
		remaining.forEach((id, amount) -> expansion.need(id, amount, true, 0, id));
		Map<String, Map<String, Double>> uses = new HashMap<>();
		expansion.uses.forEach((id, by) -> {
			Map<String, Double> sorted = new LinkedHashMap<>();
			by.entrySet().stream()
					.sorted(Map.Entry.<String, Double>comparingByValue().reversed())
					.forEach(entry -> sorted.put(entry.getKey(), entry.getValue()));
			uses.put(id, sorted);
		});
		return new Plan(lines, expansion.gather, expansion.stocked, expansion.craft, expansion.smelts, uses);
	}

	/** What a single thing breaks down to, ignoring any stock: for the tooltip of a line. */
	public Map<String, Double> breakdown(String id, double amount) {
		Expansion expansion = new Expansion(new HashMap<>());
		expansion.need(id, amount, true, 0, id);
		return expansion.gather;
	}

	/** The recipe the planner makes {@code id} with, or null if it is gathered as it is. */
	public Recipe recipeFor(String id) {
		if (RecipeSet.isGroup(id) || set.isBase(id)) {
			return null;
		}
		cost(id);
		return chosen.get(id);
	}

	/** Takes up to {@code amount} of {@code id} out of the pool; a group takes from any member. */
	private double take(Map<String, Double> pool, String id, double amount) {
		if (amount <= EPSILON) {
			return 0;
		}
		if (RecipeSet.isGroup(id)) {
			double taken = 0;
			for (String member : set.members(id)) {
				taken += take(pool, member, amount - taken);
				if (amount - taken <= EPSILON) {
					break;
				}
			}
			return taken;
		}
		Double available = pool.get(id);
		if (available == null || available <= EPSILON) {
			return 0;
		}
		double taken = Math.min(available, amount);
		pool.put(id, available - taken);
		return taken;
	}

	private final class Expansion {
		final Map<String, Double> pool;
		final Map<String, Double> gather = new LinkedHashMap<>();
		final Map<String, Double> stocked = new LinkedHashMap<>();
		final Map<String, Double> craft = new LinkedHashMap<>();
		final Map<String, Map<String, Double>> uses = new HashMap<>();
		double smelts;

		Expansion(Map<String, Double> pool) {
			this.pool = pool;
		}

		private void gathered(String id, double amount, String line) {
			gather.merge(id, amount, Double::sum);
			uses.computeIfAbsent(id, key -> new HashMap<>()).merge(line, amount, Double::sum);
		}

		/**
		 * @param top  true for a list line, whose stock was already taken in the first step
		 * @param line the list line this is all for
		 */
		void need(String id, double amount, boolean top, int depth, String line) {
			if (amount <= EPSILON || depth > 64) {
				return;
			}
			if (!top) {
				double taken = take(pool, id, amount);
				if (taken > EPSILON && isGathered(id)) {
					stocked.merge(id, taken, Double::sum);
				}
				amount -= taken;
				if (amount <= EPSILON) {
					return;
				}
			}
			if (RecipeSet.isGroup(id)) {
				GroupChoice choice = choose(id);
				if (choice.gatherAsIs()) {
					gathered(id, amount, line);
				} else {
					need(choice.target(), amount * choice.factor(), false, depth + 1, line);
				}
				return;
			}
			Recipe recipe = recipeFor(id);
			if (recipe == null) {
				gathered(id, amount, line);
				return;
			}
			craft.merge(id, amount, Double::sum);
			double crafts = amount / recipe.count();
			if (recipe.kind() == Recipe.Kind.SMELTING) {
				smelts += crafts;
			}
			for (Map.Entry<String, Double> input : recipe.inputs().entrySet()) {
				need(input.getKey(), crafts * input.getValue(), false, depth + 1, line);
			}
		}

		private boolean isGathered(String id) {
			if (RecipeSet.isGroup(id)) {
				return choose(id).gatherAsIs();
			}
			return recipeFor(id) == null;
		}
	}

	// ---- choosing ------------------------------------------------------------------------------

	/**
	 * How many gathered items one of {@code id} costs by the cheapest way of making it. Something
	 * with no recipe at all is gathered, and costs one. Something whose every recipe loops back
	 * into what is being worked out right now is not makeable from here, and costs infinity – but
	 * only for this one question, so that is not remembered.
	 */
	double cost(String id) {
		if (RecipeSet.isGroup(id)) {
			GroupChoice choice = choose(id);
			return choice.gatherAsIs() ? 1 : cost(choice.target()) * choice.factor();
		}
		if (set.isBase(id)) {
			return 1;
		}
		Double known = costs.get(id);
		if (known != null) {
			return known;
		}
		List<Recipe> recipes = set.recipesFor(id);
		if (recipes.isEmpty()) {
			costs.put(id, 1.0);
			return 1;
		}
		if (!visiting.add(id)) {
			return INFINITE;
		}
		double best = INFINITE;
		Recipe bestRecipe = null;
		try {
			for (Recipe recipe : recipes) {
				double total = 0;
				for (Map.Entry<String, Double> input : recipe.inputs().entrySet()) {
					total += cost(input.getKey()) * input.getValue();
					if (total == INFINITE) {
						break;
					}
				}
				double each = total / recipe.count();
				if (each < best - EPSILON) {
					best = each;
					bestRecipe = recipe;
				}
			}
		} finally {
			visiting.remove(id);
		}
		if (bestRecipe == null) {
			if (!visiting.isEmpty()) {
				return INFINITE;
			}
			// Asked directly and every recipe goes round in a circle: treat it as gathered.
			costs.put(id, 1.0);
			return 1;
		}
		costs.put(id, best);
		chosen.put(id, bestRecipe);
		return best;
	}

	/**
	 * What a group of interchangeable items stands for when it has to be made.
	 *
	 * @param target    the item or group to make instead, or the group itself when gathered as is
	 * @param factor    how many of {@code target} one of the group takes
	 */
	record GroupChoice(String target, double factor, boolean gatherAsIs) {
	}

	/**
	 * Decides what a group turns into.
	 *
	 * <ul>
	 * <li>Every member gathered as is (oak logs, oak wood, stripped oak logs): the group is gathered,
	 *     and any of them will do.</li>
	 * <li>Some member gathered as is (any wool for dyeing, one of which is white): that one.</li>
	 * <li>Otherwise the cheapest members are looked at. If each of them is made from one thing in the
	 *     same proportion – planks of every wood from their own logs – the group becomes "any of those
	 *     things": any planks for a chest, any logs for the planks.</li>
	 * <li>Failing that, simply the cheapest member.</li>
	 * </ul>
	 */
	GroupChoice choose(String group) {
		GroupChoice known = groupChoices.get(group);
		if (known != null) {
			return known;
		}
		GroupChoice choice = decide(group);
		groupChoices.put(group, choice);
		return choice;
	}

	private GroupChoice decide(String group) {
		List<String> members = set.members(group);
		if (members.isEmpty() || set.isBase(group)) {
			return new GroupChoice(group, 1, true);
		}
		for (String member : members) {
			if (set.isBase(member)) {
				return new GroupChoice(member, 1, false);
			}
		}
		double best = INFINITE;
		for (String member : members) {
			best = Math.min(best, cost(member));
		}
		if (best == INFINITE) {
			return new GroupChoice(group, 1, true);
		}
		List<String> cheapest = new ArrayList<>();
		for (String member : members) {
			if (cost(member) <= best + EPSILON) {
				cheapest.add(member);
			}
		}
		if (cheapest.size() > 1) {
			List<String> sources = new ArrayList<>();
			double ratio = -1;
			boolean uniform = true;
			for (String member : cheapest) {
				Recipe recipe = recipeFor(member);
				if (recipe == null || recipe.inputs().size() != 1) {
					uniform = false;
					break;
				}
				Map.Entry<String, Double> input = recipe.inputs().entrySet().iterator().next();
				double each = input.getValue() / recipe.count();
				if (ratio < 0) {
					ratio = each;
				} else if (Math.abs(ratio - each) > EPSILON) {
					uniform = false;
					break;
				}
				if (!sources.contains(input.getKey())) {
					sources.add(input.getKey());
				}
			}
			if (uniform && sources.size() > 1) {
				return new GroupChoice(unionOf(group, sources), ratio, false);
			}
		}
		return new GroupChoice(cheapest.get(0), 1, false);
	}

	/**
	 * A group for "any of these sources". When a group already gathered as a whole covers all of
	 * them – any logs for planks of every wood – that one is used, so a chest and a stack of sticks
	 * end up on one line of logs rather than two.
	 */
	private String unionOf(String group, List<String> sources) {
		Set<String> flattened = new HashSet<>();
		for (String source : sources) {
			if (RecipeSet.isGroup(source)) {
				flattened.addAll(set.members(source));
			} else {
				flattened.add(source);
			}
		}
		for (String candidate : GameRecipes.DEFAULT_BASE) {
			if (RecipeSet.isGroup(candidate) && set.isBase(candidate)
					&& set.members(candidate).containsAll(flattened)) {
				return candidate;
			}
		}
		String union = "#ledger:made_from/" + group.substring(1);
		set.defineGroup(union, sources);
		return union;
	}
}
