package com.glamardor.resourceledger;

import com.glamardor.resourceledger.config.LedgerConfig;
import com.glamardor.resourceledger.core.Planner;
import com.glamardor.resourceledger.core.RecipeSet;
import com.glamardor.resourceledger.data.ListStore;
import com.glamardor.resourceledger.data.Recipes;
import com.glamardor.resourceledger.storage.Storage;
import net.minecraft.client.MinecraftClient;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;

/**
 * The current state of things: which list, against which recipes, with what in the chests – and
 * the plan worked out of the three. Redone twice a second when any of them changed, which for a
 * few hundred lines is well under a millisecond.
 */
public final class Ledger {

	@Nullable
	private static Planner.Plan plan;
	@Nullable
	private static Planner planner;
	@Nullable
	private static RecipeSet recipes;
	private static Map<String, Long> stock = Map.of();
	private static String lastState = "";
	private static int ticks;

	private Ledger() {
	}

	@Nullable
	public static Planner.Plan plan() {
		return plan;
	}

	@Nullable
	public static Planner planner() {
		return planner;
	}

	@Nullable
	public static RecipeSet recipes() {
		return recipes;
	}

	public static Map<String, Long> stock() {
		return stock;
	}

	/** Makes the next tick work everything out again. */
	public static void invalidate() {
		lastState = "";
	}

	public static void tick(MinecraftClient client) {
		if (++ticks % 10 != 0 && !lastState.isEmpty()) {
			return;
		}
		ListStore.Loaded list = ListStore.active();
		if (list.isEmpty()) {
			plan = null;
			lastState = "empty";
			return;
		}
		LedgerConfig config = LedgerConfig.get();
		RecipeSet set = Recipes.forMode(config.recipeMode);
		Map<String, Long> now = Storage.stock(client);
		String state = ListStore.revision() + "|" + System.identityHashCode(set) + "|" + Storage.revision()
				+ "|" + now.hashCode() + "|" + config.countInventory;
		if (Objects.equals(state, lastState)) {
			return;
		}
		lastState = state;
		if (set != recipes || planner == null) {
			recipes = set;
			planner = new Planner(set);
		}
		stock = now;
		try {
			plan = planner.plan(list.items(), now);
		} catch (RuntimeException error) {
			ResourceLedger.LOGGER.error("the plan could not be worked out", error);
			plan = null;
		}
	}
}
