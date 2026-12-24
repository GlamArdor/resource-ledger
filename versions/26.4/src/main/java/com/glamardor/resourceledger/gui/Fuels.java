package com.glamardor.resourceledger.gui;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CookingFuel;
import net.minecraft.world.level.storage.loot.providers.number.ints.ResolvableInt;

import java.util.Map;

/**
 * How long an item burns in an ordinary furnace, in ticks.
 *
 * <p>From 26.1 the burn time is the item's {@code cooking_fuel} component, usually a reference into
 * the server's {@code context_int_provider} registry, worked out against a loot context the client
 * does not have. The vanilla references are read from this table, the numbers of
 * {@code ContextIntProviders.bootstrap} for an ordinary furnace; a plain number is taken as it is,
 * and an unknown reference counts as one smelt.
 */
final class Fuels {
	private static final int UNKNOWN = 200;
	private static final Map<String, Integer> VANILLA = Map.ofEntries(
			Map.entry("cooking/time_bamboo", 50),
			Map.entry("cooking/time_wool_slabs", 50),
			Map.entry("cooking/time_wool_carpets", 67),
			Map.entry("cooking/time_dry_plants", 100),
			Map.entry("cooking/time_wood_items_extra_small", 100),
			Map.entry("cooking/time_wool", 100),
			Map.entry("cooking/time_wood_slabs", 150),
			Map.entry("cooking/time_wood_items_large", 200),
			Map.entry("cooking/time_roots", 300),
			Map.entry("cooking/time_wood_blocks", 300),
			Map.entry("cooking/time_wood_items_small", 300),
			Map.entry("cooking/time_hanging_signs", 800),
			Map.entry("cooking/time_boats", 1200),
			Map.entry("cooking/time_coal", 1600),
			Map.entry("cooking/time_blaze_rod", 2400),
			Map.entry("cooking/time_dried_kelp_block", 4001),
			Map.entry("cooking/time_coal_block", 16000),
			Map.entry("cooking/time_lava_bucket", 20000));

	private Fuels() {
	}

	static boolean isFuel(ItemStack stack) {
		return stack.has(DataComponents.COOKING_FUEL);
	}

	static int burnDuration(ItemStack stack) {
		CookingFuel fuel = stack.get(DataComponents.COOKING_FUEL);
		if (fuel == null) {
			return 0;
		}
		ResolvableInt time = fuel.burnTime();
		if (time instanceof ResolvableInt.Constant constant) {
			return constant.value();
		}
		if (time instanceof ResolvableInt.Reference reference) {
			return VANILLA.getOrDefault(reference.key().identifier().getPath(), UNKNOWN);
		}
		return UNKNOWN;
	}
}
