package com.glamardor.resourceledger.gui;

import com.glamardor.resourceledger.data.ItemNames;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;

/** How amounts are written: plain below a stack, "1943 (30 ст. + 23 шт.)" above. */
public final class Amounts {

	private Amounts() {
	}

	/** A fractional amount from the planner, rounded up the way one counts what to gather. */
	public static long up(double amount) {
		return (long) Math.ceil(amount - 1e-6);
	}

	public static Text stacks(String id, long count) {
		int size = ItemNames.stackSize(id);
		if (size <= 1 || count < size) {
			return Text.empty();
		}
		long full = count / size;
		long rest = count % size;
		MutableText inside = rest == 0
				? Text.translatable("resourceledger.amount.stacks", full)
				: Text.translatable("resourceledger.amount.stacks_and", full, rest);
		if (size != 64) {
			inside = Text.translatable("resourceledger.amount.of_size", inside, size);
		}
		return inside;
	}

	/** "1943 (30 ст. + 23 шт.)" or just "30". */
	public static Text full(String id, long count) {
		Text stacks = stacks(id, count);
		MutableText out = Text.literal(Long.toString(count));
		if (!stacks.getString().isEmpty()) {
			out.append(" (").append(stacks).append(")");
		}
		return out;
	}
}
