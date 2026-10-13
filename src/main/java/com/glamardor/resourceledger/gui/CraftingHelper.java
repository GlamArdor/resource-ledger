package com.glamardor.resourceledger.gui;

import com.glamardor.resourceledger.Ledger;
import com.glamardor.resourceledger.config.LedgerConfig;
import com.glamardor.resourceledger.core.Planner;
import com.glamardor.resourceledger.core.RecipeSet;
import com.glamardor.resourceledger.data.ItemNames;
import com.glamardor.resourceledger.mixin.HandledScreenAccessor;
import com.glamardor.resourceledger.ResourceLedgerClient;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.CraftingScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.gui.screen.recipebook.RecipeResultCollection;
import net.minecraft.item.ItemStack;
import net.minecraft.recipe.RecipeDisplayEntry;
import net.minecraft.recipe.RecipeFinder;
import net.minecraft.recipe.display.RecipeDisplay;
import net.minecraft.recipe.display.ShapedCraftingRecipeDisplay;
import net.minecraft.recipe.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.recipe.display.SlotDisplayContexts;
import net.minecraft.screen.AbstractCraftingScreenHandler;
import net.minecraft.text.Text;
import net.minecraft.util.context.ContextParameterMap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Next to the crafting table and the inventory: what on the list, or on the way to it, can be
 * made from what is in the inventory right now. A click lays the ingredients out on the grid.
 *
 * <p>The laying out is the recipe book's own "place recipe" request, so the server does the moving
 * exactly as when the recipe is picked in the book – nothing is clicked slot by slot, and nothing
 * happens that the server would not do for a vanilla player. The flip side is the same as the
 * book's: only recipes the book has unlocked can be placed, and only those are offered.
 */
public final class CraftingHelper {

	private static final int WIDTH = 210;
	/** A grid slot holds a stack, so one click can never lay out more crafts than this. */
	private static final int MAX_CRAFTS = 64;

	/**
	 * Crafts still to be added one at a time. The game's request knows only "one craft" and "as
	 * many as fit", so an exact amount is "one craft" asked for that many times – exactly what
	 * clicking a recipe in the book again and again does. One a tick, so the server gets them in a
	 * steady trickle rather than a burst.
	 */
	private static int pendingSync = -1;
	private static net.minecraft.recipe.NetworkRecipeId pendingRecipe;
	private static int pendingLeft;
	private static final int ROW = 18;

	private CraftingHelper() {
	}

	public static void install() {
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(CraftingHelper::tick);
		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (!(screen instanceof CraftingScreen) && !(screen instanceof InventoryScreen)) {
				return;
			}
			Panel panel = new Panel((HandledScreen<?>) screen);
			ScreenEvents.afterRender(screen).register((s, context, mouseX, mouseY, delta) ->
					panel.render(context, mouseX, mouseY));
			ScreenMouseEvents.allowMouseClick(screen).register((s, mouseX, mouseY, button) ->
					!panel.click(mouseX, mouseY, button));
			ScreenMouseEvents.allowMouseScroll(screen).register((s, mouseX, mouseY, horizontal, vertical) ->
					!panel.scroll(mouseX, mouseY, vertical));
			// The game hands keys to an open screen rather than to the key bindings, so the list key
			// would do nothing exactly where the panel is in the way. Neither screen uses it.
			ScreenKeyboardEvents.allowKeyPress(screen).register((s, key, scancode, modifiers) -> {
				if (ResourceLedgerClient.hudKey() != null && ResourceLedgerClient.hudKey().matchesKey(key, scancode)
						&& !typing(s)) {
					ResourceLedgerClient.toggleHud(client);
					return false;
				}
				return true;
			});
		});
	}

	private static void tick(MinecraftClient client) {
		if (pendingLeft <= 0) {
			return;
		}
		if (!(client.currentScreen instanceof HandledScreen<?> open) || client.interactionManager == null
				|| open.getScreenHandler().syncId != pendingSync) {
			pendingLeft = 0;
			return;
		}
		client.interactionManager.clickRecipe(pendingSync, pendingRecipe, false);
		pendingLeft--;
	}

	/**
	 * Whether a text box has the caret: the recipe book's search, or a search field another mod puts
	 * on the inventory. The key is a letter there and has to reach the box.
	 */
	private static boolean typing(Screen screen) {
		net.minecraft.client.gui.Element focused = screen.getFocused();
		for (int depth = 0; focused != null && depth < 8; depth++) {
			if (focused instanceof net.minecraft.client.gui.widget.TextFieldWidget field) {
				return field.isFocused();
			}
			// The book keeps its search box to itself; focused, it is the box that has the keys.
			if (focused instanceof net.minecraft.client.gui.screen.recipebook.RecipeBookWidget<?> book) {
				return book.isFocused();
			}
			if (!(focused instanceof net.minecraft.client.gui.ParentElement parent)) {
				break;
			}
			focused = parent.getFocused();
		}
		for (net.minecraft.client.gui.Element child : screen.children()) {
			if (child instanceof net.minecraft.client.gui.widget.TextFieldWidget field && field.isFocused()) {
				return true;
			}
		}
		return false;
	}

	/** "×592 (9 ст. + 16 шт.)", or just "×3" below a stack. */
	private static Text needText(Candidate candidate) {
		Text stacks = Amounts.stacks(candidate.id(), candidate.need());
		net.minecraft.text.MutableText out = Text.literal("×" + candidate.need());
		if (!stacks.getString().isEmpty()) {
			out.append(" (").append(stacks).append(")");
		}
		return out;
	}

	private static int perCraft(Candidate candidate) {
		return Math.max(1, candidate.result().getCount());
	}

	/** How many crafts cover what is missing, as far as one grid holds. */
	private static int crafts(Candidate candidate) {
		long needed = (candidate.need() + perCraft(candidate) - 1) / perCraft(candidate);
		return (int) Math.max(1, Math.min(MAX_CRAFTS, needed));
	}

	private record Candidate(RecipeDisplayEntry entry, ItemStack result, String id, Text name, long need,
			boolean onList) {
	}

	private static final class Panel {
		private final HandledScreen<?> screen;
		private List<Candidate> candidates = List.of();
		private int frames;
		private int scroll;
		private int x;
		private int y;
		private int visible;

		Panel(HandledScreen<?> screen) {
			this.screen = screen;
		}

		private boolean active() {
			// Hidden together with the list on the screen: one key puts all of it out of the way.
			LedgerConfig config = LedgerConfig.get();
			return config.craftingHelper && config.hudEnabled && Ledger.plan() != null
					&& screen.getScreenHandler() instanceof AbstractCraftingScreenHandler;
		}

		void render(DrawContext context, int mouseX, int mouseY) {
			if (!active()) {
				return;
			}
			if (frames++ % 10 == 0) {
				candidates = find();
			}
			layout();
			MinecraftClient client = MinecraftClient.getInstance();
			TextRenderer font = client.textRenderer;
			int height = 14 + Math.max(1, Math.min(visible, candidates.size())) * ROW + 4;
			context.fill(x, y, x + WIDTH, y + height, 0xB0101010);
			context.drawBorder(x, y, WIDTH, height, 0xFF5A4A30);
			context.drawTextWithShadow(font, Text.translatable("resourceledger.craft.title"), x + 4, y + 3, 0xFFE0C070);
			if (candidates.isEmpty()) {
				context.drawTextWithShadow(font, Text.translatable("resourceledger.craft.nothing"), x + 4, y + 18, 0xFF909090);
				return;
			}
			int hoveredIndex = -1;
			for (int i = 0; i < visible && i + scroll < candidates.size(); i++) {
				Candidate candidate = candidates.get(i + scroll);
				int rowY = y + 14 + i * ROW;
				boolean hovered = mouseX >= x && mouseX < x + WIDTH && mouseY >= rowY && mouseY < rowY + ROW;
				if (hovered) {
					context.fill(x + 1, rowY, x + WIDTH - 1, rowY + ROW, 0x40FFFFFF);
					hoveredIndex = i + scroll;
				}
				context.drawItem(candidate.result(), x + 3, rowY + 1);
				Text need = needText(candidate);
				int needWidth = font.getWidth(need);
				String name = font.trimToWidth(candidate.name(), WIDTH - 26 - needWidth - 4).getString();
				context.drawTextWithShadow(font, name, x + 22, rowY + 5, candidate.onList() ? 0xFFFFFFFF : 0xFFB8C8FF);
				context.drawTextWithShadow(font, need, x + WIDTH - 4 - needWidth, rowY + 5, 0xFFB0B0B0);
			}
			if (candidates.size() > visible) {
				String more = (scroll + 1) + "-" + Math.min(candidates.size(), scroll + visible) + "/" + candidates.size();
				context.drawTextWithShadow(font, more, x + WIDTH - 4 - font.getWidth(more), y + 3, 0xFF808080);
			}
			if (hoveredIndex >= 0) {
				Candidate candidate = candidates.get(hoveredIndex);
				int crafts = crafts(candidate);
				context.drawTooltip(font, List.of(candidate.name(),
						Text.translatable(candidate.onList() ? "resourceledger.craft.on_list" : "resourceledger.craft.on_the_way",
								Amounts.full(candidate.id(), candidate.need())),
						Text.translatable("resourceledger.craft.click", crafts, crafts * perCraft(candidate)),
						Text.translatable("resourceledger.craft.shift_click")), mouseX, mouseY);
			}
		}

		private void layout() {
			HandledScreenAccessor accessor = (HandledScreenAccessor) screen;
			int right = accessor.resourceledger$x() + accessor.resourceledger$backgroundWidth() + 4;
			x = right + WIDTH <= screen.width - 2 ? right : accessor.resourceledger$x() - WIDTH - 4;
			if (x < 2) {
				x = 2;
			}
			y = accessor.resourceledger$y();
			visible = Math.max(1, (screen.height - y - 22) / ROW);
			scroll = Math.max(0, Math.min(scroll, candidates.size() - visible));
		}

		boolean click(double mouseX, double mouseY, int button) {
			if (!active() || candidates.isEmpty() || button != 0) {
				return false;
			}
			if (mouseX < x || mouseX >= x + WIDTH || mouseY < y + 14) {
				return false;
			}
			int index = (int) ((mouseY - y - 14) / ROW) + scroll;
			if (index < scroll || index >= Math.min(candidates.size(), scroll + visible)) {
				return false;
			}
			MinecraftClient client = MinecraftClient.getInstance();
			if (client.interactionManager == null) {
				return false;
			}
			Candidate candidate = candidates.get(index);
			int sync = screen.getScreenHandler().syncId;
			if (Screen.hasShiftDown()) {
				pendingLeft = 0;
				client.interactionManager.clickRecipe(sync, candidate.entry().id(), true);
			} else {
				client.interactionManager.clickRecipe(sync, candidate.entry().id(), false);
				pendingSync = sync;
				pendingRecipe = candidate.entry().id();
				pendingLeft = crafts(candidate) - 1;
			}
			frames = 0;
			return true;
		}

		boolean scroll(double mouseX, double mouseY, double amount) {
			if (!active() || mouseX < x || mouseX >= x + WIDTH || mouseY < y) {
				return false;
			}
			scroll = Math.max(0, Math.min(scroll - (int) Math.signum(amount), candidates.size() - visible));
			return true;
		}

		/** What can be made now: wanted by the plan, unlocked in the book, fits the grid, ingredients at hand. */
		private List<Candidate> find() {
			MinecraftClient client = MinecraftClient.getInstance();
			Planner.Plan plan = Ledger.plan();
			if (plan == null || client.player == null || client.world == null
					|| !(screen.getScreenHandler() instanceof AbstractCraftingScreenHandler handler)) {
				return List.of();
			}
			Map<String, Double> needs = plan.craft();
			Set<String> onList = new HashSet<>();
			for (Planner.Line line : plan.lines()) {
				if (!line.done()) {
					onList.add(line.id());
				}
			}
			RecipeFinder finder = new RecipeFinder();
			client.player.getInventory().populateRecipeFinder(finder);
			handler.populateRecipeFinder(finder);
			ContextParameterMap context = SlotDisplayContexts.createParameters(client.world);
			int width = handler.getWidth();
			int height = handler.getHeight();
			RecipeSet set = Ledger.recipes();

			List<Candidate> out = new ArrayList<>();
			Set<String> taken = new HashSet<>();
			for (RecipeResultCollection collection : client.player.getRecipeBook().getOrderedResults()) {
				for (RecipeDisplayEntry entry : collection.getAllRecipes()) {
					RecipeDisplay display = entry.display();
					if (!fits(display, width, height)) {
						continue;
					}
					List<ItemStack> results = display.result().getStacks(context);
					if (results.isEmpty()) {
						continue;
					}
					ItemStack result = results.get(0);
					String id = ItemNames.idOf(result);
					Double need = needs.get(id);
					if (need == null || need <= 1e-6 || taken.contains(id) || !entry.isCraftable(finder)) {
						continue;
					}
					taken.add(id);
					out.add(new Candidate(entry, result, id, ItemNames.display(id, set), Amounts.up(need),
							onList.contains(id)));
				}
			}
			out.sort(Comparator.comparing((Candidate candidate) -> !candidate.onList())
					.thenComparing(Comparator.comparingLong(Candidate::need).reversed()));
			return out;
		}

		private static boolean fits(RecipeDisplay display, int width, int height) {
			if (display instanceof ShapedCraftingRecipeDisplay shaped) {
				return shaped.width() <= width && shaped.height() <= height;
			}
			if (display instanceof ShapelessCraftingRecipeDisplay shapeless) {
				return shapeless.ingredients().size() <= width * height;
			}
			return false;
		}
	}
}
