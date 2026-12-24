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
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.util.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;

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
	private EditBox search;
	private long shownRevision = -1;
	@Nullable
	private Planner.Plan shownPlan;

	public LedgerScreen(@Nullable Screen parent) {
		super(Component.translatable("resourceledger.screen.title"));
		this.parent = parent;
		ConfigScreenMarker.mark(this);
	}

	/** Leaves the world visible. */
	@Override
	public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
	}

	@Override
	protected void init() {
		int center = this.width / 2;
		int top = 22;

		// First row: which list.
		addRenderableWidget(Button.builder(Component.literal("<"), button -> {
			ListStore.selectNext(-1);
			Ledger.invalidate();
		}).bounds(center - 180, top, 20, 20).build());
		Button name = Button.builder(listName(), button -> {
		}).bounds(center - 158, top, 156, 20).build();
		name.active = false;
		addRenderableWidget(name);
		addRenderableWidget(Button.builder(Component.literal(">"), button -> {
			ListStore.selectNext(1);
			Ledger.invalidate();
		}).bounds(center, top, 20, 20).build());
		addRenderableWidget(Button.builder(Component.translatable("resourceledger.screen.import"),
				button -> this.minecraft.gui.setScreen(new ImportScreen(this)))
				.bounds(center + 24, top, 76, 20).build());
		Button delete = Button.builder(Component.translatable("resourceledger.screen.delete"), button -> {
			if (Minecraft.getInstance().hasShiftDown()) {
				ListStore.delete(ListStore.active().name());
				Ledger.invalidate();
				rebuildWidgets();
			}
		}).bounds(center + 102, top, 78, 20).build();
		delete.setTooltip(Tooltip.create(Component.translatable("resourceledger.screen.delete.tooltip")));
		delete.active = !ListStore.active().name().isEmpty();
		addRenderableWidget(delete);

		// Second row: how the list is looked at.
		int row2 = top + 24;
		Button mode = Button.builder(modeLabel(), button -> {
			config.recipeMode = config.recipeMode.next();
			LedgerConfig.save();
			Ledger.invalidate();
			button.setMessage(modeLabel());
		}).bounds(center - 180, row2, 118, 20).build();
		mode.setTooltip(Tooltip.create(Component.translatable("resourceledger.screen.mode.tooltip")));
		addRenderableWidget(mode);
		Button view = Button.builder(viewLabel(), button -> {
			config.gatherView = !config.gatherView;
			LedgerConfig.save();
			button.setMessage(viewLabel());
			rebuild();
		}).bounds(center - 58, row2, 118, 20).build();
		view.setTooltip(Tooltip.create(Component.translatable("resourceledger.screen.view.tooltip")));
		addRenderableWidget(view);
		Button missing = Button.builder(missingLabel(), button -> {
			config.onlyMissing = !config.onlyMissing;
			LedgerConfig.save();
			button.setMessage(missingLabel());
			rebuild();
		}).bounds(center + 64, row2, 116, 20).build();
		addRenderableWidget(missing);

		// Third row: the search and where the chests are.
		int row3 = row2 + 24;
		search = new EditBox(this.font, center - 180, row3 + 1, 176, 18,
				Component.translatable("resourceledger.screen.search"));
		search.setHint(Component.translatable("resourceledger.screen.search").copy().withStyle(ChatFormatting.DARK_GRAY));
		search.setValue(filter);
		search.setResponder(value -> {
			if (!value.equals(filter)) {
				filter = value;
				rebuild();
			}
		});
		addRenderableWidget(search);
		Button around = Button.builder(Component.translatable("resourceledger.screen.around", config.areaRadius),
				button -> {
					if (this.minecraft.player != null) {
						this.minecraft.player.sendOverlayMessage(Storage.addAround(this.minecraft.player.blockPosition(),
								config.areaRadius));
					}
				}).bounds(center, row3, 88, 20).build();
		around.setTooltip(Tooltip.create(Component.translatable("resourceledger.screen.around.tooltip")));
		addRenderableWidget(around);
		Button clear = Button.builder(Component.translatable("resourceledger.screen.clear_areas"), button -> {
			if (this.minecraft.player != null) {
				this.minecraft.player.sendOverlayMessage(Storage.clearAreas());
			}
		}).bounds(center + 92, row3, 88, 20).build();
		clear.setTooltip(Tooltip.create(Component.translatable("resourceledger.screen.clear_areas.tooltip")));
		addRenderableWidget(clear);

		list = new RowList(this.minecraft, this.width, this.height - (row3 + 36) - 34, row3 + 36, 18);
		fill();
		addRenderableWidget(list);

		int bottom = this.height - 26;
		addRenderableWidget(Button.builder(Component.translatable("resourceledger.screen.recipes"), button ->
				com.mojang.blaze3d.Blaze3D.openPath(Recipes.file(config.recipeMode == com.glamardor.resourceledger.config.RecipeMode.REIGN
						? Recipes.REIGN_FILE : Recipes.CUSTOM_FILE)))
				.tooltip(Tooltip.create(Component.translatable("resourceledger.screen.recipes.tooltip")))
				.bounds(center - 180, bottom, 88, 20).build());
		addRenderableWidget(Button.builder(Component.translatable("resourceledger.screen.settings"),
				button -> this.minecraft.gui.setScreen(ConfigScreenFactory.create(this)))
				.bounds(center - 89, bottom, 88, 20).build());
		Button hud = Button.builder(hudLabel(), button -> {
			config.hudEnabled = !config.hudEnabled;
			LedgerConfig.save();
			button.setMessage(hudLabel());
		}).bounds(center + 2, bottom, 88, 20).build();
		hud.setTooltip(Tooltip.create(Component.translatable("resourceledger.screen.hud.tooltip")));
		addRenderableWidget(hud);
		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
				.bounds(center + 92, bottom, 88, 20).build());
	}

	private Component hudLabel() {
		return Component.translatable("resourceledger.screen.hud", config.hudEnabled ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF);
	}

	private Component listName() {
		String name = ListStore.active().name();
		return name.isEmpty() ? Component.translatable("resourceledger.screen.no_list") : Component.literal(name);
	}

	private Component modeLabel() {
		return Component.translatable("resourceledger.screen.mode", Component.translatable(config.recipeMode.translationKey()));
	}

	private Component viewLabel() {
		return Component.translatable(config.gatherView ? "resourceledger.screen.view.gather" : "resourceledger.screen.view.list");
	}

	private Component missingLabel() {
		return Component.translatable("resourceledger.screen.only_missing",
				config.onlyMissing ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF);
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
		double scroll = list.scrollAmount();
		list.clear();
		fill();
		list.setScrollAmount(scroll);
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
				Component name = ItemNames.display(entry.getKey(), set);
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
					Component name = ItemNames.display(entry.getKey(), set);
					if (matches(needle, name)) {
						long have = Amounts.up(entry.getValue());
						list.add(new Row(entry.getKey(), name, 0, have, true, List.of()));
					}
				}
			}
			if (plan.smelts() > 0.5) {
				list.add(new Row("", Component.translatable("resourceledger.screen.smelts", Amounts.up(plan.smelts())),
						-1, 0, false, List.of()));
			}
		} else {
			for (Planner.Line line : plan.lines()) {
				if (config.onlyMissing && line.done()) {
					continue;
				}
				Component name = ItemNames.display(line.id(), set);
				if (!matches(needle, name)) {
					continue;
				}
				list.add(new Row(line.id(), name, line.needed(), line.have(), line.done(), recipeTooltip(line, set)));
			}
		}
		for (Map.Entry<String, Long> unknown : active.unknown().entrySet()) {
			Component name = Component.literal(unknown.getKey());
			if (matches(needle, name)) {
				list.add(new Row("?", name, unknown.getValue(), 0, false,
						List.of(Component.translatable("resourceledger.screen.unknown").withStyle(ChatFormatting.RED))));
			}
		}
	}

	private static boolean matches(String needle, Component name) {
		return needle.isEmpty() || ItemNames.normal(name.getString()).contains(needle);
	}

	/** What a line is made of, one step down, and where. */
	private static List<Component> recipeTooltip(Planner.Line line, @Nullable RecipeSet set) {
		List<Component> out = new ArrayList<>();
		out.add(Component.translatable("resourceledger.screen.tip.have", line.have(), line.needed()));
		if (line.missing() > 0) {
			out.add(Component.translatable("resourceledger.screen.tip.missing", Amounts.full(line.id(), line.missing()))
					.withStyle(ChatFormatting.GOLD));
		}
		Planner planner = Ledger.planner();
		Recipe recipe = planner == null ? null : planner.recipeFor(line.id());
		if (recipe == null) {
			out.add(Component.translatable("resourceledger.screen.tip.gathered").withStyle(ChatFormatting.GRAY));
			return out;
		}
		out.add(Component.translatable("resourceledger.screen.tip.recipe." + recipe.kind().name().toLowerCase(Locale.ROOT),
				trimCount(recipe.count())).withStyle(ChatFormatting.GRAY));
		for (Map.Entry<String, Double> input : recipe.inputs().entrySet()) {
			out.add(Component.literal("  " + trimCount(input.getValue()) + " × ")
					.append(ItemNames.display(input.getKey(), set)).withStyle(ChatFormatting.GRAY));
		}
		if (!recipe.station().isEmpty()) {
			String key = "resourceledger.station." + recipe.station();
			Component station = net.minecraft.locale.Language.getInstance().has(key)
					? Component.translatable(key) : Component.literal(recipe.station());
			out.add(Component.translatable("resourceledger.screen.tip.station", station).withStyle(ChatFormatting.DARK_GRAY));
		}
		return out;
	}

	/** How much to gather, and which lines of the list it goes into. */
	private static List<Component> gatherTooltip(String id, long have, long need, Map<String, Double> uses,
			@Nullable RecipeSet set) {
		List<Component> out = new ArrayList<>();
		out.add(Component.translatable("resourceledger.screen.tip.gather", Amounts.full(id, need)).withStyle(ChatFormatting.GOLD));
		if (have > 0) {
			out.add(Component.translatable("resourceledger.screen.tip.gather_have", have).withStyle(ChatFormatting.GRAY));
		}
		if (!uses.isEmpty()) {
			out.add(Component.translatable("resourceledger.screen.tip.used_in").withStyle(ChatFormatting.GRAY));
			int shown = 0;
			for (Map.Entry<String, Double> use : uses.entrySet()) {
				if (shown == USES_SHOWN) {
					out.add(Component.translatable("resourceledger.screen.tip.used_in_more", uses.size() - shown)
							.withStyle(ChatFormatting.DARK_GRAY));
					break;
				}
				out.add(Component.literal("  ").append(ItemNames.display(use.getKey(), set))
						.append(" – " + Amounts.up(use.getValue())).withStyle(ChatFormatting.GRAY));
				shown++;
			}
		}
		return out;
	}

	private static String trimCount(double value) {
		return value == Math.rint(value) ? Long.toString((long) value) : String.format(Locale.ROOT, "%.2f", value);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
		super.extractRenderState(context, mouseX, mouseY, delta);
		context.centeredText(this.font, this.title, this.width / 2, 8, 0xFFFFFFFF);
		Planner.Plan plan = Ledger.plan();
		int y = 22 + 24 + 24 + 24;
		Component summary;
		if (plan == null) {
			summary = Component.translatable(ListStore.active().isEmpty() ? "resourceledger.screen.empty"
					: "resourceledger.screen.working");
		} else {
			int done = 0;
			for (Planner.Line line : plan.lines()) {
				if (line.done()) {
					done++;
				}
			}
			int total = plan.lines().size();
			summary = Component.translatable("resourceledger.screen.summary", done, total,
					total == 0 ? 100 : done * 100 / total, Storage.containerCount(), Storage.unscannedCount());
		}
		context.centeredText(this.font, summary, this.width / 2, y, 0xFFE0C070);
		List<String> problems = Recipes.problems();
		if (!problems.isEmpty()) {
			context.centeredText(this.font,
					Component.translatable("resourceledger.screen.recipe_problems", problems.size(), problems.get(0)),
					this.width / 2, this.height - 38, 0xFFFF6A5A);
		}
		Row hovered = list.hoveredRow();
		if (hovered != null && !hovered.tooltip.isEmpty()) {
			context.setComponentTooltipForNextFrame(this.font, hovered.tooltip, mouseX, mouseY);
		}
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(parent);
	}

	// ── The rows ─────────────────────────────────────────────────────────────

	private static final class Row extends ContainerObjectSelectionList.Entry<Row> {
		final String id;
		final Component name;
		final long need;
		final long have;
		final boolean done;
		final List<Component> tooltip;
		final ItemStack icon;

		Row(String id, Component name, long need, long have, boolean done, List<Component> tooltip) {
			this.id = id;
			this.name = name;
			this.need = need;
			this.have = have;
			this.done = done;
			this.tooltip = tooltip;
			this.icon = id.isEmpty() || id.equals("?") ? ItemStack.EMPTY : ItemNames.icon(id, Ledger.recipes());
		}

		@Override
		public void extractContent(GuiGraphicsExtractor context, int mouseX, int mouseY, boolean hovered, float tickDelta) {
				int index = 0, y = getContentY(), x = getContentX(), entryWidth = getContentWidth(), entryHeight = getContentHeight();
			Minecraft client = Minecraft.getInstance();
			var font = client.font;
			if (hovered) {
				context.fill(x - 2, y - 1, x + entryWidth + 2, y + entryHeight - 1, 0x30FFFFFF);
			}
			if (!icon.isEmpty()) {
				context.item(icon, x, y);
			} else if (id.equals("?")) {
				context.text(font, "?", x + 5, y + 4, 0xFFFF5555);
			}
			MutableComponent label = name.copy();
			int color = 0xFFFFFFFF;
			if (done) {
				label = label.withStyle(ChatFormatting.STRIKETHROUGH);
				color = 0xFF6FE07A;
			} else if (id.equals("?")) {
				color = 0xFFFF7070;
			}
			Component amount;
			if (need < 0) {
				amount = Component.empty();
				color = 0xFFB0B0B0;
			} else if (LedgerConfig.get().gatherView) {
				amount = need == 0 ? Component.literal("✔ " + have) : Amounts.full(id, need);
			} else {
				Component stacks = Amounts.stacks(id, need);
				amount = Component.literal(have + " / " + need)
						.append(stacks.getString().isEmpty() ? Component.empty() : Component.literal("  (").append(stacks).append(")"));
			}
			int amountWidth = font.width(amount);
			String shown = font.substrByWidth(label, entryWidth - 24 - amountWidth - 8).getString();
			Component drawn = Component.literal(shown).setStyle(label.getStyle());
			context.text(font, drawn, x + 20, y + 4, color);
			context.text(font, amount, x + entryWidth - amountWidth, y + 4,
					done ? 0xFF6FE07A : 0xFFB8B8B8);
		}

		@Override
		public List<? extends GuiEventListener> children() {
			return List.of();
		}

		@Override
		public List<? extends NarratableEntry> narratables() {
			return List.of();
		}
	}

	private static final class RowList extends ContainerObjectSelectionList<Row> {
		RowList(Minecraft client, int width, int height, int y, int itemHeight) {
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
			return getHovered();
		}

		@Override
		public int getRowWidth() {
			return ROW_WIDTH;
		}
	}
}
