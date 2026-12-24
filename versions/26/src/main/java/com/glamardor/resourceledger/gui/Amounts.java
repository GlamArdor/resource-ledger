package com.glamardor.resourceledger.gui;

import com.glamardor.resourceledger.data.ItemNames;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** How amounts are written: plain below a stack, "1943 (30 ст. + 23 шт.)" above. */
public final class Amounts {

	private Amounts() {
	}

	/** A fractional amount from the planner, rounded up the way one counts what to gather. */
	public static long up(double amount) {
		return (long) Math.ceil(amount - 1e-6);
	}

	public static Component stacks(String id, long count) {
		int size = ItemNames.stackSize(id);
		if (size <= 1 || count < size) {
			return Component.empty();
		}
		long full = count / size;
		long rest = count % size;
		MutableComponent inside = rest == 0
				? Component.translatable("resourceledger.amount.stacks", full)
				: Component.translatable("resourceledger.amount.stacks_and", full, rest);
		if (size != 64) {
			inside = Component.translatable("resourceledger.amount.of_size", inside, size);
		}
		return inside;
	}

	/** "1943 (30 ст. + 23 шт.)" or just "30". */
	public static Component full(String id, long count) {
		Component stacks = stacks(id, count);
		MutableComponent out = Component.literal(Long.toString(count));
		if (!stacks.getString().isEmpty()) {
			out.append(" (").append(stacks).append(")");
		}
		return out;
	}
}
