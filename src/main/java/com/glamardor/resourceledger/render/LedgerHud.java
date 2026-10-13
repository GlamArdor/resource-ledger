package com.glamardor.resourceledger.render;

import com.glamardor.resourceledger.Ledger;
import com.glamardor.resourceledger.config.HudCorner;
import com.glamardor.resourceledger.config.LedgerConfig;
import com.glamardor.resourceledger.core.Planner;
import com.glamardor.resourceledger.core.RecipeSet;
import com.glamardor.resourceledger.data.ItemNames;
import com.glamardor.resourceledger.data.ListStore;
import com.glamardor.resourceledger.gui.Amounts;
import com.glamardor.resourceledger.storage.Storage;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * The list on the screen while playing: what is still missing, with how much of it there is.
 *
 * <p>Short on purpose – the full list lives on its own screen. This is what to keep in view while
 * walking to the next chest or the next quarry.
 */
public final class LedgerHud {

	private static final int ROW = 17;
	private static final int PAD = 3;

	private LedgerHud() {
	}

	private record Row(ItemStack icon, Text name, Text amount, int color) {
	}

	public static void render(DrawContext context, RenderTickCounter tickCounter) {
		MinecraftClient client = MinecraftClient.getInstance();
		LedgerConfig config = LedgerConfig.get();
		Planner.Plan plan = Ledger.plan();
		if (!config.hudEnabled || plan == null || client.options.hudHidden || client.player == null
				|| client.getDebugHud().shouldShowDebugHud()) {
			return;
		}
		RecipeSet set = Ledger.recipes();
		TextRenderer font = client.textRenderer;

		List<Row> rows = new ArrayList<>();
		int total = plan.lines().size();
		int done = 0;
		for (Planner.Line line : plan.lines()) {
			if (line.done()) {
				done++;
			}
		}
		if (config.hudGatherView) {
			plan.gather().entrySet().stream()
					.sorted(Map.Entry.<String, Double>comparingByValue(Comparator.reverseOrder()))
					.limit(config.hudLines)
					.forEach(entry -> rows.add(new Row(ItemNames.icon(entry.getKey(), set),
							ItemNames.display(entry.getKey(), set),
							Text.literal(Long.toString(Amounts.up(entry.getValue()))), 0xFFFFD27A)));
		} else {
			for (Planner.Line line : plan.lines()) {
				if (line.done()) {
					continue;
				}
				if (rows.size() >= config.hudLines) {
					break;
				}
				rows.add(new Row(ItemNames.icon(line.id(), set), ItemNames.display(line.id(), set),
						Text.literal(line.have() + "/" + line.needed()), 0xFFFFFFFF));
			}
		}

		Text title = Text.translatable(config.hudGatherView ? "resourceledger.hud.title_gather" : "resourceledger.hud.title",
				ListStore.active().name(), done, total);
		int unscanned = Storage.unscannedCount();
		Text hint = unscanned > 0 ? Text.translatable("resourceledger.hud.unscanned", unscanned) : null;
		if (rows.isEmpty() && !config.hudGatherView) {
			rows.add(new Row(ItemStack.EMPTY, Text.translatable("resourceledger.hud.all_done"), Text.empty(), 0xFF6FE07A));
		}

		int nameWidth = 0;
		int amountWidth = 0;
		for (Row row : rows) {
			nameWidth = Math.max(nameWidth, Math.min(150, font.getWidth(row.name())));
			amountWidth = Math.max(amountWidth, font.getWidth(row.amount()));
		}
		int width = Math.max(font.getWidth(title), 18 + nameWidth + 6 + amountWidth) + PAD * 2;
		if (hint != null) {
			width = Math.max(width, font.getWidth(hint) + PAD * 2);
		}
		int height = PAD * 2 + 11 + rows.size() * ROW + (hint != null ? 11 : 0);

		float scale = config.hudScale / 100f;
		int screenWidth = context.getScaledWindowWidth();
		int screenHeight = context.getScaledWindowHeight();
		HudCorner corner = config.hudCorner;
		float x = corner.right() ? screenWidth - width * scale - 4 : 4;
		float y = corner.middle() ? (screenHeight - height * scale) / 2f : 4;

		context.getMatrices().pushMatrix();
		context.getMatrices().translate(x, y);
		context.getMatrices().scale(scale, scale);
		int alpha = Math.round(config.hudBackground * 2.55f);
		if (alpha > 0) {
			context.fill(0, 0, width, height, alpha << 24);
		}
		int cy = PAD;
		context.drawTextWithShadow(font, title, PAD, cy, 0xFFE0C070);
		cy += 11;
		for (Row row : rows) {
			if (!row.icon().isEmpty()) {
				context.drawItem(row.icon(), PAD, cy);
			}
			String name = font.trimToWidth(row.name(), nameWidth).getString();
			context.drawTextWithShadow(font, name, PAD + 18, cy + 4, row.color());
			context.drawTextWithShadow(font, row.amount(), width - PAD - font.getWidth(row.amount()), cy + 4, 0xFFB0B0B0);
			cy += ROW;
		}
		if (hint != null) {
			context.drawTextWithShadow(font, hint, PAD, cy + 1, 0xFFFF6A5A);
		}
		context.getMatrices().popMatrix();
	}
}
