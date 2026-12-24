package com.glamardor.resourceledger.gui;

import com.glamardor.resourceledger.Ledger;
import com.glamardor.resourceledger.config.ConfigScreenMarker;
import com.glamardor.resourceledger.config.LedgerConfig;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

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
	private EditBox search;

	public FallbackConfigScreen(@Nullable Screen parent) {
		super(Component.translatable("resourceledger.config.title"));
		this.parent = parent;
		ConfigScreenMarker.mark(this);
	}

	/** Leaves the world visible. */
	@Override
	public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
	}

	@Override
	protected void init() {
		search = new EditBox(this.font, this.width / 2 - 100, 20, 200, 18,
				Component.translatable("resourceledger.config.search"));
		search.setHint(Component.translatable("resourceledger.config.search").copy().withStyle(ChatFormatting.DARK_GRAY));
		search.setValue(filter);
		search.setResponder(value -> {
			if (!value.equals(filter)) {
				filter = value;
				rebuildList();
			}
		});
		addRenderableWidget(search);

		list = new OptionList(this.minecraft, this.width, this.height - 96, 44, 25);
		buildOptions();
		addRenderableWidget(list);

		Button reset = Button.builder(Component.translatable("resourceledger.config.reset"), button -> {
			config.resetToDefaults();
			Ledger.invalidate();
			rebuildWidgets();
		}).bounds(this.width / 2 - 100, this.height - 54, 200, 20).build();
		reset.setTooltip(Tooltip.create(Component.translatable("resourceledger.config.reset.tooltip")));
		addRenderableWidget(reset);

		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
				.bounds(this.width / 2 - 100, this.height - 28, 200, 20)
				.build());
	}

	/** Rebuilds only the list, so typing in the search box does not steal the caret from itself. */
	private void rebuildList() {
		removeWidget(list);
		list = new OptionList(this.minecraft, this.width, this.height - 96, 44, 25);
		buildOptions();
		addRenderableWidget(list);
		setFocused(search);
	}

	private void buildOptions() {
		Section recipes = new Section("recipes");
		recipes.add(cycle("recipe_mode", () -> Component.translatable(config.recipeMode.translationKey()), () -> {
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
		hud.add(cycle("hud_corner", () -> Component.translatable(config.hudCorner.translationKey()),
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
	public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
		super.extractRenderState(context, mouseX, mouseY, delta);
		context.centeredText(this.font, this.title, this.width / 2, 8, 0xFFFFFFFF);
		if (!ConfigScreenFactory.isClothPresent()) {
			context.centeredText(this.font,
					Component.translatable("resourceledger.config.no_cloth"), this.width / 2,
					this.height - 66, 0xFF9A9A9A);
		}
	}

	@Override
	public void onClose() {
		LedgerConfig.save();
		Ledger.invalidate();
		Minecraft.getInstance().gui.setScreen(parent);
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
			list.addHeader(Component.translatable("resourceledger.category." + name));
			for (Option option : kept) {
				list.addWidget(option.widget());
			}
		}
	}

	/** A widget together with the key it was built from, which is what the search looks at. */
	private record Option(String key, AbstractWidget widget) {
	}

	private boolean matches(String key) {
		if (filter.isBlank()) {
			return true;
		}
		String needle = filter.toLowerCase(Locale.ROOT).trim();
		String label = Component.translatable("resourceledger.option." + key).getString().toLowerCase(Locale.ROOT);
		String tooltip = Component.translatable("resourceledger.option." + key + ".tooltip")
				.getString().toLowerCase(Locale.ROOT);
		return label.contains(needle) || tooltip.contains(needle) || key.contains(needle);
	}

	private Option toggle(String key, Supplier<Boolean> getter, Consumer<Boolean> setter) {
		return cycle(key, () -> getter.get() ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF,
				() -> setter.accept(!getter.get()));
	}

	private Option cycle(String key, Supplier<Component> value, Runnable onClick) {
		Button button = Button.builder(label(key, value.get()), widget -> {
			onClick.run();
			widget.setMessage(label(key, value.get()));
		}).bounds(0, 0, ROW_WIDTH, 20).build();
		button.setTooltip(Tooltip.create(Component.translatable("resourceledger.option." + key + ".tooltip")));
		return new Option(key, button);
	}

	private Option slider(String key, int current, int min, int max, Consumer<Integer> setter,
			Function<Integer, Component> display) {
		return new Option(key, new OptionSlider(key, current, min, max, setter, display));
	}

	private static Component label(String key, Component value) {
		return Component.translatable("resourceledger.option." + key).copy().append(": ").append(value);
	}

	/** Slider over a whole-number range that writes straight back into the config object. */
	private static class OptionSlider extends AbstractSliderButton {
		private final String key;
		private final int min;
		private final int max;
		private final Consumer<Integer> setter;
		private final Function<Integer, Component> display;

		OptionSlider(String key, int current, int min, int max, Consumer<Integer> setter,
				Function<Integer, Component> display) {
			super(0, 0, ROW_WIDTH, 20, Component.empty(),
					Mth.clamp((current - min) / (double) (max - min), 0.0, 1.0));
			this.key = key;
			this.min = min;
			this.max = max;
			this.setter = setter;
			this.display = display;
			setTooltip(Tooltip.create(Component.translatable("resourceledger.option." + key + ".tooltip")));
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

	private static class OptionList extends ContainerObjectSelectionList<OptionList.Entry> {
		OptionList(Minecraft client, int width, int height, int y, int itemHeight) {
			super(client, width, height, y, itemHeight);
		}

		void addWidget(AbstractWidget widget) {
			addEntry(new WidgetEntry(widget));
		}

		void addHeader(Component text) {
			addEntry(new HeaderEntry(text));
		}

		@Override
		public int getRowWidth() {
			return ROW_WIDTH;
		}

		abstract static class Entry extends ContainerObjectSelectionList.Entry<com.glamardor.resourceledger.gui.FallbackConfigScreen.OptionList.Entry> {
		}

		static class WidgetEntry extends com.glamardor.resourceledger.gui.FallbackConfigScreen.OptionList.Entry {
			private final AbstractWidget widget;

			WidgetEntry(AbstractWidget widget) {
				this.widget = widget;
			}

			@Override
			public void extractContent(GuiGraphicsExtractor context, int mouseX, int mouseY, boolean hovered, float tickDelta) {
				int index = 0, y = getContentY(), x = getContentX(), entryWidth = getContentWidth(), entryHeight = getContentHeight();
				widget.setX(x);
				widget.setY(y);
				widget.setWidth(entryWidth);
				widget.extractRenderState(context, mouseX, mouseY, tickDelta);
			}

			@Override
			public List<? extends GuiEventListener> children() {
				return List.of(widget);
			}

			@Override
			public List<? extends NarratableEntry> narratables() {
				return List.of(widget);
			}
		}

		static class HeaderEntry extends com.glamardor.resourceledger.gui.FallbackConfigScreen.OptionList.Entry {
			private final Component text;

			HeaderEntry(Component text) {
				this.text = text;
			}

			@Override
			public void extractContent(GuiGraphicsExtractor context, int mouseX, int mouseY, boolean hovered, float tickDelta) {
				int index = 0, y = getContentY(), x = getContentX(), entryWidth = getContentWidth(), entryHeight = getContentHeight();
				Minecraft client = Minecraft.getInstance();
				context.centeredText(client.font, text, x + entryWidth / 2, y + 8, 0xFFE0C070);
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
	}
}
