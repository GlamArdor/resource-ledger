package com.glamardor.resourceledger.gui;

import com.glamardor.resourceledger.Ledger;
import com.glamardor.resourceledger.config.ConfigScreenMarker;
import com.glamardor.resourceledger.config.LedgerConfig;
import com.glamardor.resourceledger.core.Planner;
import com.glamardor.resourceledger.core.Recipe;
import com.glamardor.resourceledger.core.RecipeSet;
import com.glamardor.resourceledger.data.ItemNames;
import com.glamardor.resourceledger.data.ListStore;
import com.glamardor.resourceledger.data.Recipes;
import com.glamardor.resourceledger.storage.Storage;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.Selectable;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ElementListWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenTexts;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Util;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The list, all of it: what is done, what is missing, and what has to be gathered for the rest.
 *
 * <p>Drawn over the world like the settings, with nothing behind it, so the chests stay in view
 * while it is open.
 */
public class LedgerScreen extends Screen {

	/** Lines of the list named in a gathered item's tooltip before the rest is just counted. */
	private static final int USES_SHOWN = 12;

	private static final int ROW_WIDTH = 360;

	@Nullable
	private final Screen parent;
	private final LedgerConfig config = LedgerConfig.get();
	private String filter = "";
	private RowList list;
	private TextFieldWidget search;
	private long shownRevision = -1;
	@Nullable
	private Planner.Plan shownPlan;

	public LedgerScreen(@Nullable Screen parent) {
		super(Text.translatable("resourceledger.screen.title"));
		this.parent = parent;
		ConfigScreenMarker.mark(this);
	}

	/** Leaves the world visible. */
	@Override
	public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
	}

	@Override
	protected void init() {
		int center = this.width / 2;
		int top = 22;

		// First row: which list.
		addDrawableChild(ButtonWidget.builder(Text.literal("<"), button -> {
			ListStore.selectNext(-1);
			Ledger.invalidate();
		}).dimensions(center - 180, top, 20, 20).build());
		ButtonWidget name = ButtonWidget.builder(listName(), button -> {
		}).dimensions(center - 158, top, 156, 20).build();
		name.active = false;
		addDrawableChild(name);
		addDrawableChild(ButtonWidget.builder(Text.literal(">"), button -> {
			ListStore.selectNext(1);
			Ledger.invalidate();
		}).dimensions(center, top, 20, 20).build());
		addDrawableChild(ButtonWidget.builder(Text.translatable("resourceledger.screen.import"),
				button -> this.client.setScreen(new ImportScreen(this)))
				.dimensions(center + 24, top, 76, 20).build());
		ButtonWidget delete = ButtonWidget.builder(Text.translatable("resourceledger.screen.delete"), button -> {
			if (Screen.hasShiftDown()) {
				ListStore.delete(ListStore.active().name());
				Ledger.invalidate();
				clearAndInit();
			}
		}).dimensions(center + 102, top, 78, 20).build();
		delete.setTooltip(Tooltip.of(Text.translatable("resourceledger.screen.delete.tooltip")));
		delete.active = !ListStore.active().name().isEmpty();
		addDrawableChild(delete);

		// Second row: how the list is looked at.
		int row2 = top + 24;
		ButtonWidget mode = ButtonWidget.builder(modeLabel(), button -> {
			config.recipeMode = config.recipeMode.next();
			LedgerConfig.save();
			Ledger.invalidate();
			button.setMessage(modeLabel());
		}).dimensions(center - 180, row2, 118, 20).build();
		mode.setTooltip(Tooltip.of(Text.translatable("resourceledger.screen.mode.tooltip")));
		addDrawableChild(mode);
		ButtonWidget view = ButtonWidget.builder(viewLabel(), button -> {
			config.gatherView = !config.gatherView;
			LedgerConfig.save();
			button.setMessage(viewLabel());
			rebuild();
		}).dimensions(center - 58, row2, 118, 20).build();
		view.setTooltip(Tooltip.of(Text.translatable("resourceledger.screen.view.tooltip")));
		addDrawableChild(view);
		ButtonWidget missing = ButtonWidget.builder(missingLabel(), button -> {
			config.onlyMissing = !config.onlyMissing;
			LedgerConfig.save();
			button.setMessage(missingLabel());
			rebuild();
		}).dimensions(center + 64, row2, 116, 20).build();
		addDrawableChild(missing);

		// Third row: the search and where the chests are.
		int row3 = row2 + 24;
		search = new TextFieldWidget(this.textRenderer, center - 180, row3 + 1, 176, 18,
				Text.translatable("resourceledger.screen.search"));
		search.setPlaceholder(Text.translatable("resourceledger.screen.search").copy().formatted(Formatting.DARK_GRAY));
		search.setText(filter);
		search.setChangedListener(value -> {
			if (!value.equals(filter)) {
				filter = value;
				rebuild();
			}
		});
		addDrawableChild(search);
		ButtonWidget around = ButtonWidget.builder(Text.translatable("resourceledger.screen.around", config.areaRadius),
				button -> {
					if (this.client.player != null) {
						this.client.player.sendMessage(Storage.addAround(this.client.player.getBlockPos(),
								config.areaRadius), true);
					}
				}).dimensions(center, row3, 88, 20).build();
		around.setTooltip(Tooltip.of(Text.translatable("resourceledger.screen.around.tooltip")));
		addDrawableChild(around);
		ButtonWidget clear = ButtonWidget.builder(Text.translatable("resourceledger.screen.clear_areas"), button -> {
			if (this.client.player != null) {
				this.client.player.sendMessage(Storage.clearAreas(), true);
			}
		}).dimensions(center + 92, row3, 88, 20).build();
		clear.setTooltip(Tooltip.of(Text.translatable("resourceledger.screen.clear_areas.tooltip")));
		addDrawableChild(clear);

		list = new RowList(this.client, this.width, this.height - (row3 + 36) - 34, row3 + 36, 18);
		fill();
		addDrawableChild(list);

		int bottom = this.height - 26;
		addDrawableChild(ButtonWidget.builder(Text.translatable("resourceledger.screen.recipes"), button ->
				Util.getOperatingSystem().open(Recipes.file(config.recipeMode == com.glamardor.resourceledger.config.RecipeMode.REIGN
						? Recipes.REIGN_FILE : Recipes.CUSTOM_FILE).toFile()))
				.tooltip(Tooltip.of(Text.translatable("resourceledger.screen.recipes.tooltip")))
				.dimensions(center - 180, bottom, 88, 20).build());
		addDrawableChild(ButtonWidget.builder(Text.translatable("resourceledger.screen.settings"),
				button -> this.client.setScreen(ConfigScreenFactory.create(this)))
				.dimensions(center - 89, bottom, 88, 20).build());
		ButtonWidget hud = ButtonWidget.builder(hudLabel(), button -> {
			config.hudEnabled = !config.hudEnabled;
			LedgerConfig.save();
			button.setMessage(hudLabel());
		}).dimensions(center + 2, bottom, 88, 20).build();
		hud.setTooltip(Tooltip.of(Text.translatable("resourceledger.screen.hud.tooltip")));
		addDrawableChild(hud);
		addDrawableChild(ButtonWidget.builder(ScreenTexts.DONE, button -> close())
				.dimensions(center + 92, bottom, 88, 20).build());
	}

	private Text hudLabel() {
		return Text.translatable("resourceledger.screen.hud", config.hudEnabled ? ScreenTexts.ON : ScreenTexts.OFF);
	}

	private Text listName() {
		String name = ListStore.active().name();
		return name.isEmpty() ? Text.translatable("resourceledger.screen.no_list") : Text.literal(name);
	}

	private Text modeLabel() {
		return Text.translatable("resourceledger.screen.mode", Text.translatable(config.recipeMode.translationKey()));
	}

	private Text viewLabel() {
		return Text.translatable(config.gatherView ? "resourceledger.screen.view.gather" : "resourceledger.screen.view.list");
	}

	private Text missingLabel() {
		return Text.translatable("resourceledger.screen.only_missing",
				config.onlyMissing ? ScreenTexts.ON : ScreenTexts.OFF);
	}

	@Override
	public void tick() {
		// The plan is redone in the background as chests are opened and the mode changes; the list
		// follows it without losing its scroll position.
		if (Ledger.plan() != shownPlan) {
			rebuild();
		}
	}

	private void rebuild() {
		if (list == null) {
			return;
		}
		double scroll = list.getScrollY();
		list.clear();
		fill();
		list.setScrollY(scroll);
	}

	private void fill() {
		shownPlan = Ledger.plan();
		Planner.Plan plan = shownPlan;
		RecipeSet set = Ledger.recipes();
		ListStore.Loaded active = ListStore.active();
		if (plan == null) {
			return;
		}
		String needle = ItemNames.normal(filter);
		if (config.gatherView) {
			List<Map.Entry<String, Double>> entries = new ArrayList<>(plan.gather().entrySet());
			entries.sort(Map.Entry.<String, Double>comparingByValue(Comparator.reverseOrder()));
			for (Map.Entry<String, Double> entry : entries) {
				Text name = ItemNames.display(entry.getKey(), set);
				if (!matches(needle, name)) {
					continue;
				}
				long need = Amounts.up(entry.getValue());
				long have = Amounts.up(plan.stocked().getOrDefault(entry.getKey(), 0.0));
				list.add(new Row(entry.getKey(), name, need, have, false, gatherTooltip(entry.getKey(), have, need,
						plan.uses().getOrDefault(entry.getKey(), Map.of()), set)));
			}
			if (!config.onlyMissing) {
				for (Map.Entry<String, Double> entry : plan.stocked().entrySet()) {
					if (plan.gather().containsKey(entry.getKey())) {
						continue;
					}
					Text name = ItemNames.display(entry.getKey(), set);
					if (matches(needle, name)) {
						long have = Amounts.up(entry.getValue());
						list.add(new Row(entry.getKey(), name, 0, have, true, List.of()));
					}
				}
			}
			if (plan.smelts() > 0.5) {
				list.add(new Row("", Text.translatable("resourceledger.screen.smelts", Amounts.up(plan.smelts())),
						-1, 0, false, List.of()));
			}
		} else {
			for (Planner.Line line : plan.lines()) {
				if (config.onlyMissing && line.done()) {
					continue;
				}
				Text name = ItemNames.display(line.id(), set);
				if (!matches(needle, name)) {
					continue;
				}
				list.add(new Row(line.id(), name, line.needed(), line.have(), line.done(), recipeTooltip(line, set)));
			}
		}
		for (Map.Entry<String, Long> unknown : active.unknown().entrySet()) {
			Text name = Text.literal(unknown.getKey());
			if (matches(needle, name)) {
				list.add(new Row("?", name, unknown.getValue(), 0, false,
						List.of(Text.translatable("resourceledger.screen.unknown").formatted(Formatting.RED))));
			}
		}
	}

	private static boolean matches(String needle, Text name) {
		return needle.isEmpty() || ItemNames.normal(name.getString()).contains(needle);
	}

	/** What a line is made of, one step down, and where. */
	private static List<Text> recipeTooltip(Planner.Line line, @Nullable RecipeSet set) {
		List<Text> out = new ArrayList<>();
		out.add(Text.translatable("resourceledger.screen.tip.have", line.have(), line.needed()));
		if (line.missing() > 0) {
			out.add(Text.translatable("resourceledger.screen.tip.missing", Amounts.full(line.id(), line.missing()))
					.formatted(Formatting.GOLD));
		}
		Planner planner = Ledger.planner();
		Recipe recipe = planner == null ? null : planner.recipeFor(line.id());
		if (recipe == null) {
			out.add(Text.translatable("resourceledger.screen.tip.gathered").formatted(Formatting.GRAY));
			return out;
		}
		out.add(Text.translatable("resourceledger.screen.tip.recipe." + recipe.kind().name().toLowerCase(Locale.ROOT),
				trimCount(recipe.count())).formatted(Formatting.GRAY));
		for (Map.Entry<String, Double> input : recipe.inputs().entrySet()) {
			out.add(Text.literal("  " + trimCount(input.getValue()) + " × ")
					.append(ItemNames.display(input.getKey(), set)).formatted(Formatting.GRAY));
		}
		if (!recipe.station().isEmpty()) {
			String key = "resourceledger.station." + recipe.station();
			Text station = net.minecraft.client.resource.language.I18n.hasTranslation(key)
					? Text.translatable(key) : Text.literal(recipe.station());
			out.add(Text.translatable("resourceledger.screen.tip.station", station).formatted(Formatting.DARK_GRAY));
		}
		return out;
	}

	/** How much to gather, and which lines of the list it goes into. */
	private static List<Text> gatherTooltip(String id, long have, long need, Map<String, Double> uses,
			@Nullable RecipeSet set) {
		List<Text> out = new ArrayList<>();
		out.add(Text.translatable("resourceledger.screen.tip.gather", Amounts.full(id, need)).formatted(Formatting.GOLD));
		if (have > 0) {
			out.add(Text.translatable("resourceledger.screen.tip.gather_have", have).formatted(Formatting.GRAY));
		}
		if (!uses.isEmpty()) {
			out.add(Text.translatable("resourceledger.screen.tip.used_in").formatted(Formatting.GRAY));
			int shown = 0;
			for (Map.Entry<String, Double> use : uses.entrySet()) {
				if (shown == USES_SHOWN) {
					out.add(Text.translatable("resourceledger.screen.tip.used_in_more", uses.size() - shown)
							.formatted(Formatting.DARK_GRAY));
					break;
				}
				out.add(Text.literal("  ").append(ItemNames.display(use.getKey(), set))
						.append(" – " + Amounts.up(use.getValue())).formatted(Formatting.GRAY));
				shown++;
			}
		}
		return out;
	}

	private static String trimCount(double value) {
		return value == Math.rint(value) ? Long.toString((long) value) : String.format(Locale.ROOT, "%.2f", value);
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		super.render(context, mouseX, mouseY, delta);
		context.drawCenteredTextWithShadow(this.textRenderer, this.title, this.width / 2, 8, 0xFFFFFFFF);
		Planner.Plan plan = Ledger.plan();
		int y = 22 + 24 + 24 + 24;
		Text summary;
		if (plan == null) {
			summary = Text.translatable(ListStore.active().isEmpty() ? "resourceledger.screen.empty"
					: "resourceledger.screen.working");
		} else {
			int done = 0;
			for (Planner.Line line : plan.lines()) {
				if (line.done()) {
					done++;
				}
			}
			int total = plan.lines().size();
			summary = Text.translatable("resourceledger.screen.summary", done, total,
					total == 0 ? 100 : done * 100 / total, Storage.containerCount(), Storage.unscannedCount());
		}
		context.drawCenteredTextWithShadow(this.textRenderer, summary, this.width / 2, y, 0xFFE0C070);
		List<String> problems = Recipes.problems();
		if (!problems.isEmpty()) {
			context.drawCenteredTextWithShadow(this.textRenderer,
					Text.translatable("resourceledger.screen.recipe_problems", problems.size(), problems.get(0)),
					this.width / 2, this.height - 38, 0xFFFF6A5A);
		}
		Row hovered = list.hoveredRow();
		if (hovered != null && !hovered.tooltip.isEmpty()) {
			context.drawTooltip(this.textRenderer, hovered.tooltip, mouseX, mouseY);
		}
	}

	@Override
	public void close() {
		this.client.setScreen(parent);
	}

	// ── The rows ─────────────────────────────────────────────────────────────

	private static final class Row extends ElementListWidget.Entry<Row> {
		final String id;
		final Text name;
		final long need;
		final long have;
		final boolean done;
		final List<Text> tooltip;
		final ItemStack icon;

		Row(String id, Text name, long need, long have, boolean done, List<Text> tooltip) {
			this.id = id;
			this.name = name;
			this.need = need;
			this.have = have;
			this.done = done;
			this.tooltip = tooltip;
			this.icon = id.isEmpty() || id.equals("?") ? ItemStack.EMPTY : ItemNames.icon(id, Ledger.recipes());
		}

		@Override
		public void render(DrawContext context, int index, int y, int x, int entryWidth, int entryHeight,
				int mouseX, int mouseY, boolean hovered, float tickDelta) {
			MinecraftClient client = MinecraftClient.getInstance();
			var font = client.textRenderer;
			if (hovered) {
				context.fill(x - 2, y - 1, x + entryWidth + 2, y + entryHeight - 1, 0x30FFFFFF);
			}
			if (!icon.isEmpty()) {
				context.drawItem(icon, x, y);
			} else if (id.equals("?")) {
				context.drawTextWithShadow(font, "?", x + 5, y + 4, 0xFFFF5555);
			}
			MutableText label = name.copy();
			int color = 0xFFFFFFFF;
			if (done) {
				label = label.formatted(Formatting.STRIKETHROUGH);
				color = 0xFF6FE07A;
			} else if (id.equals("?")) {
				color = 0xFFFF7070;
			}
			Text amount;
			if (need < 0) {
				amount = Text.empty();
				color = 0xFFB0B0B0;
			} else if (LedgerConfig.get().gatherView) {
				amount = need == 0 ? Text.literal("✔ " + have) : Amounts.full(id, need);
			} else {
				Text stacks = Amounts.stacks(id, need);
				amount = Text.literal(have + " / " + need)
						.append(stacks.getString().isEmpty() ? Text.empty() : Text.literal("  (").append(stacks).append(")"));
			}
			int amountWidth = font.getWidth(amount);
			String shown = font.trimToWidth(label, entryWidth - 24 - amountWidth - 8).getString();
			Text drawn = Text.literal(shown).setStyle(label.getStyle());
			context.drawTextWithShadow(font, drawn, x + 20, y + 4, color);
			context.drawTextWithShadow(font, amount, x + entryWidth - amountWidth, y + 4,
					done ? 0xFF6FE07A : 0xFFB8B8B8);
		}

		@Override
		public List<? extends Element> children() {
			return List.of();
		}

		@Override
		public List<? extends Selectable> selectableChildren() {
			return List.of();
		}
	}

	private static final class RowList extends ElementListWidget<Row> {
		RowList(MinecraftClient client, int width, int height, int y, int itemHeight) {
			super(client, width, height, y, itemHeight);
		}

		void add(Row row) {
			addEntry(row);
		}

		void clear() {
			clearEntries();
		}

		@Nullable
		Row hoveredRow() {
			return getHoveredEntry();
		}

		@Override
		public int getRowWidth() {
			return ROW_WIDTH;
		}
	}
}
