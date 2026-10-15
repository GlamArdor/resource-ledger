package com.glamardor.resourceledger.gui;

import com.glamardor.resourceledger.Ledger;
import com.glamardor.resourceledger.config.ConfigScreenMarker;
import com.glamardor.resourceledger.config.LedgerConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.Selectable;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.ElementListWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.screen.ScreenTexts;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.MathHelper;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The settings screen used when Cloth Config is not installed.
 *
 * <p>Same shape as the Cloth one on purpose: one long list with the section names in it, a search
 * box that looks through all of them at once, nothing hidden behind tabs, and no save button –
 * every widget writes straight into the live config as it is changed, so the list on the screen
 * follows along.
 *
 * <p>Nothing is drawn behind it either: the world stays in view.
 */
public class FallbackConfigScreen extends Screen {

	private static final int ROW_WIDTH = 310;

	@Nullable
	private final Screen parent;
	private final LedgerConfig config = LedgerConfig.get();
	private String filter = "";
	private OptionList list;
	private TextFieldWidget search;

	public FallbackConfigScreen(@Nullable Screen parent) {
		super(Text.translatable("resourceledger.config.title"));
		this.parent = parent;
		ConfigScreenMarker.mark(this);
	}

	/** Leaves the world visible. */
	@Override
	public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
	}

	@Override
	protected void init() {
		search = new TextFieldWidget(this.textRenderer, this.width / 2 - 100, 20, 200, 18,
				Text.translatable("resourceledger.config.search"));
		search.setPlaceholder(Text.translatable("resourceledger.config.search").copy().formatted(Formatting.DARK_GRAY));
		search.setText(filter);
		search.setChangedListener(value -> {
			if (!value.equals(filter)) {
				filter = value;
				rebuildList();
			}
		});
		addDrawableChild(search);

		list = new OptionList(this.client, this.width, this.height - 96, 44, 25);
		buildOptions();
		addDrawableChild(list);

		ButtonWidget reset = ButtonWidget.builder(Text.translatable("resourceledger.config.reset"), button -> {
			config.resetToDefaults();
			Ledger.invalidate();
			clearAndInit();
		}).dimensions(this.width / 2 - 100, this.height - 54, 200, 20).build();
		reset.setTooltip(Tooltip.of(Text.translatable("resourceledger.config.reset.tooltip")));
		addDrawableChild(reset);

		addDrawableChild(ButtonWidget.builder(ScreenTexts.DONE, button -> close())
				.dimensions(this.width / 2 - 100, this.height - 28, 200, 20)
				.build());
	}

	/** Rebuilds only the list, so typing in the search box does not steal the caret from itself. */
	private void rebuildList() {
		remove(list);
		list = new OptionList(this.client, this.width, this.height - 96, 44, 25);
		buildOptions();
		addDrawableChild(list);
		setFocused(search);
	}

	private void buildOptions() {
		Section recipes = new Section("recipes");
		recipes.add(cycle("recipe_mode", () -> Text.translatable(config.recipeMode.translationKey()), () -> {
			config.recipeMode = config.recipeMode.next();
			Ledger.invalidate();
		}));
		recipes.flush();

		Section counting = new Section("counting");
		counting.add(toggle("count_inventory", () -> config.countInventory, value -> config.countInventory = value));
		counting.add(toggle("count_nested", () -> config.countNested, value -> config.countNested = value));
		counting.add(slider("area_radius", config.areaRadius, LedgerConfig.MIN_RADIUS, LedgerConfig.MAX_RADIUS,
				value -> config.areaRadius = value, Units::blocks));
		counting.flush();

		Section hud = new Section("hud");
		hud.add(toggle("hud_enabled", () -> config.hudEnabled, value -> config.hudEnabled = value));
		hud.add(cycle("hud_corner", () -> Text.translatable(config.hudCorner.translationKey()),
				() -> config.hudCorner = config.hudCorner.next()));
		hud.add(toggle("hud_gather_view", () -> config.hudGatherView, value -> config.hudGatherView = value));
		hud.add(slider("hud_lines", config.hudLines, LedgerConfig.MIN_LINES, LedgerConfig.MAX_LINES,
				value -> config.hudLines = value, Units::lines));
		hud.add(slider("hud_scale", config.hudScale, LedgerConfig.MIN_SCALE, LedgerConfig.MAX_SCALE,
				value -> config.hudScale = value, Units::percent));
		hud.add(slider("hud_background", config.hudBackground, 0, 100,
				value -> config.hudBackground = value, Units::percent));
		hud.flush();

		Section world = new Section("world");
		world.add(toggle("outlines", () -> config.outlines, value -> config.outlines = value));
		world.add(toggle("outline_scanned", () -> config.outlineScanned, value -> config.outlineScanned = value));
		world.add(toggle("outline_areas", () -> config.outlineAreas, value -> config.outlineAreas = value));
		world.flush();

		Section crafting = new Section("crafting");
		crafting.add(toggle("crafting_helper", () -> config.craftingHelper, value -> config.craftingHelper = value));
		crafting.add(toggle("furnace_helper", () -> config.furnaceHelper, value -> config.furnaceHelper = value));
		crafting.add(toggle("furnace_fuel", () -> config.furnaceFuel, value -> config.furnaceFuel = value));
		crafting.add(toggle("furnace_collect", () -> config.furnaceCollect, value -> config.furnaceCollect = value));
		crafting.add(toggle("stonecutter_helper", () -> config.stonecutterHelper, value -> config.stonecutterHelper = value));
		crafting.flush();
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		super.render(context, mouseX, mouseY, delta);
		context.drawCenteredTextWithShadow(this.textRenderer, this.title, this.width / 2, 8, 0xFFFFFFFF);
		if (!ConfigScreenFactory.isClothPresent()) {
			context.drawCenteredTextWithShadow(this.textRenderer,
					Text.translatable("resourceledger.config.no_cloth"), this.width / 2,
					this.height - 66, 0xFF9A9A9A);
		}
	}

	@Override
	public void close() {
		LedgerConfig.save();
		Ledger.invalidate();
		MinecraftClient.getInstance().setScreen(parent);
	}

	// ── Building blocks ──────────────────────────────────────────────────────

	/**
	 * One section of the list, held back until it is known whether the search left anything in it –
	 * a heading over nothing is worse than no heading.
	 */
	private final class Section {
		private final String name;
		private final List<Option> kept = new ArrayList<>();

		private Section(String name) {
			this.name = name;
		}

		void add(Option option) {
			if (matches(option.key())) {
				kept.add(option);
			}
		}

		void flush() {
			if (kept.isEmpty()) {
				return;
			}
			list.addHeader(Text.translatable("resourceledger.category." + name));
			for (Option option : kept) {
				list.addWidget(option.widget());
			}
		}
	}

	/** A widget together with the key it was built from, which is what the search looks at. */
	private record Option(String key, ClickableWidget widget) {
	}

	private boolean matches(String key) {
		if (filter.isBlank()) {
			return true;
		}
		String needle = filter.toLowerCase(Locale.ROOT).trim();
		String label = Text.translatable("resourceledger.option." + key).getString().toLowerCase(Locale.ROOT);
		String tooltip = Text.translatable("resourceledger.option." + key + ".tooltip")
				.getString().toLowerCase(Locale.ROOT);
		return label.contains(needle) || tooltip.contains(needle) || key.contains(needle);
	}

	private Option toggle(String key, Supplier<Boolean> getter, Consumer<Boolean> setter) {
		return cycle(key, () -> getter.get() ? ScreenTexts.ON : ScreenTexts.OFF,
				() -> setter.accept(!getter.get()));
	}

	private Option cycle(String key, Supplier<Text> value, Runnable onClick) {
		ButtonWidget button = ButtonWidget.builder(label(key, value.get()), widget -> {
			onClick.run();
			widget.setMessage(label(key, value.get()));
		}).dimensions(0, 0, ROW_WIDTH, 20).build();
		button.setTooltip(Tooltip.of(Text.translatable("resourceledger.option." + key + ".tooltip")));
		return new Option(key, button);
	}

	private Option slider(String key, int current, int min, int max, Consumer<Integer> setter,
			Function<Integer, Text> display) {
		return new Option(key, new OptionSlider(key, current, min, max, setter, display));
	}

	private static Text label(String key, Text value) {
		return Text.translatable("resourceledger.option." + key).copy().append(": ").append(value);
	}

	/** Slider over a whole-number range that writes straight back into the config object. */
	private static class OptionSlider extends SliderWidget {
		private final String key;
		private final int min;
		private final int max;
		private final Consumer<Integer> setter;
		private final Function<Integer, Text> display;

		OptionSlider(String key, int current, int min, int max, Consumer<Integer> setter,
				Function<Integer, Text> display) {
			super(0, 0, ROW_WIDTH, 20, Text.empty(),
					MathHelper.clamp((current - min) / (double) (max - min), 0.0, 1.0));
			this.key = key;
			this.min = min;
			this.max = max;
			this.setter = setter;
			this.display = display;
			setTooltip(Tooltip.of(Text.translatable("resourceledger.option." + key + ".tooltip")));
			updateMessage();
		}

		private int currentValue() {
			return (int) Math.round(min + (max - min) * this.value);
		}

		@Override
		protected void updateMessage() {
			setMessage(label(key, display.apply(currentValue())));
		}

		@Override
		protected void applyValue() {
			setter.accept(currentValue());
		}
	}

	private static class OptionList extends ElementListWidget<OptionList.Entry> {
		OptionList(MinecraftClient client, int width, int height, int y, int itemHeight) {
			super(client, width, height, y, itemHeight);
		}

		void addWidget(ClickableWidget widget) {
			addEntry(new WidgetEntry(widget));
		}

		void addHeader(Text text) {
			addEntry(new HeaderEntry(text));
		}

		@Override
		public int getRowWidth() {
			return ROW_WIDTH;
		}

		abstract static class Entry extends ElementListWidget.Entry<Entry> {
		}

		static class WidgetEntry extends Entry {
			private final ClickableWidget widget;

			WidgetEntry(ClickableWidget widget) {
				this.widget = widget;
			}

			@Override
			public void render(DrawContext context, int index, int y, int x, int entryWidth, int entryHeight,
					int mouseX, int mouseY, boolean hovered, float tickDelta) {
				widget.setX(x);
				widget.setY(y);
				widget.setWidth(entryWidth);
				widget.render(context, mouseX, mouseY, tickDelta);
			}

			@Override
			public List<? extends Element> children() {
				return List.of(widget);
			}

			@Override
			public List<? extends Selectable> selectableChildren() {
				return List.of(widget);
			}
		}

		static class HeaderEntry extends Entry {
			private final Text text;

			HeaderEntry(Text text) {
				this.text = text;
			}

			@Override
			public void render(DrawContext context, int index, int y, int x, int entryWidth, int entryHeight,
					int mouseX, int mouseY, boolean hovered, float tickDelta) {
				MinecraftClient client = MinecraftClient.getInstance();
				context.drawCenteredTextWithShadow(client.textRenderer, text, x + entryWidth / 2, y + 8, 0xFFE0C070);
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
	}
}
