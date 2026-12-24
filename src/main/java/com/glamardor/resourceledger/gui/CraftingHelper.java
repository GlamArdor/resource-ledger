package com.glamardor.resourceledger.gui;

import com.glamardor.resourceledger.Ledger;
import com.glamardor.resourceledger.config.LedgerConfig;
import com.glamardor.resourceledger.core.GridRecipes;
import com.glamardor.resourceledger.core.Planner;
import com.glamardor.resourceledger.core.Recipe;
import com.glamardor.resourceledger.core.RecipeSet;
import com.glamardor.resourceledger.data.ItemNames;
import com.glamardor.resourceledger.data.Recipes;
import com.glamardor.resourceledger.data.RejectedRecipes;
import com.glamardor.resourceledger.mixin.HandledScreenAccessor;
import com.glamardor.resourceledger.mixin.RecipeFinderAccessor;
import com.glamardor.resourceledger.ResourceLedgerClient;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.AbstractFurnaceScreen;
import net.minecraft.client.gui.screen.ingame.CraftingScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.gui.screen.ingame.StonecutterScreen;
import net.minecraft.client.gui.screen.recipebook.RecipeResultCollection;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.recipe.RecipeDisplayEntry;
import net.minecraft.recipe.RecipeFinder;
import net.minecraft.recipe.StonecuttingRecipe;
import net.minecraft.recipe.book.RecipeBookCategories;
import net.minecraft.recipe.book.RecipeBookCategory;
import net.minecraft.recipe.book.RecipeBookType;
import net.minecraft.recipe.display.CuttingRecipeDisplay;
import net.minecraft.recipe.display.FurnaceRecipeDisplay;
import net.minecraft.recipe.display.RecipeDisplay;
import net.minecraft.recipe.display.ShapedCraftingRecipeDisplay;
import net.minecraft.recipe.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.recipe.display.SlotDisplayContexts;
import net.minecraft.screen.AbstractCraftingScreenHandler;
import net.minecraft.screen.AbstractFurnaceScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.StonecutterScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.context.ContextParameterMap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Next to the crafting table, the inventory, the furnaces and the stonecutter: what on the list, or
 * on the way to it, can be made from what is in the inventory right now. A click puts it in.
 *
 * <p>At the crafting table and the furnaces the putting in is the recipe book's own "place recipe"
 * request, so the server does the moving exactly as when the recipe is picked in the book – nothing
 * happens that the server would not do for a vanilla player. The flip side is the same as the
 * book's: only recipes the book has unlocked can be placed, and only those are offered.
 *
 * <p>A vanilla crafting recipe the book has not unlocked is laid out cell by cell with ordinary slot
 * clicks instead. The mod knows those recipes from the game jar, not from the server, so the server
 * may not have them: after laying one out the result slot is watched, and if the server shows nothing
 * the ingredients go back and the recipe is never offered on that server again.
 *
 * <p>The stonecutter has no book, but it does not need one: the server sends every stonecutter recipe
 * to the client so the screen can list them. There the input is moved with ordinary slot clicks and
 * the recipe picked the way a click on its button picks it.
 */
public final class CraftingHelper {

	private static final int WIDTH = 210;
	/** An input slot holds a stack, so one click can never put in more than this. */
	private static final int MAX_CRAFTS = 64;
	private static final int ROW = 18;
	/** Ticks a furnace takes per item. A blast furnace or smoker is twice as fast but burns fuel twice as fast too. */
	private static final double TICKS_PER_SMELT = 200;

	/**
	 * Ticks between two "one craft" requests. Paper drops place-recipe packets beyond five a second
	 * (counted over four seconds) out of the box, so one a tick stopped at about twenty crafts.
	 */
	private static final int RECIPE_INTERVAL = 5;

	private static final int FURNACE_INPUT = 0;
	private static final int FURNACE_FUEL = 1;
	private static final int FURNACE_OUTPUT = 2;

	/**
	 * Crafts still to be added one at a time. The game's request knows only "one craft" and "as
	 * many as fit", so an exact amount is "one craft" asked for that many times – exactly what
	 * clicking a recipe in the book again and again does. One every {@link #RECIPE_INTERVAL} ticks,
	 * slow enough that a server limiting the requests does not throw any away.
	 */
	private static int pendingSync = -1;
	private static net.minecraft.recipe.NetworkRecipeId pendingRecipe;
	private static int pendingLeft;
	private static int pendingDelay;
	/**
	 * Ticks until the fuel is looked at, once the furnace input is in. The server fills the input, so
	 * how much went in is known only after it has answered.
	 */
	private static int pendingFuel = -1;
	/**
	 * A result slot to shift-click once something shows up in it, for Ctrl+click: the slot fills only
	 * after the server has laid the recipe out and said so.
	 */
	private static int pendingTake = -1;
	private static int pendingTakeDelay;
	private static int pendingTakeWait;
	private static int collectTicks;
	/** A recipe laid out by hand, waiting for the server to show its result, or null. */
	private static GridRecipes.Layout checking;
	private static int checkWait;
	private static boolean checkTake;
	/** Ticks the server gets to show the result of a hand-laid recipe before it counts as not there. */
	private static final int CHECK_TICKS = 40;

	private CraftingHelper() {
	}

	private enum Station {
		GRID("resourceledger.craft.title"),
		FURNACE("resourceledger.craft.title.furnace"),
		STONECUTTER("resourceledger.craft.title.stonecutter");

		final String title;

		Station(String title) {
			this.title = title;
		}

		static Station of(ScreenHandler handler) {
			if (handler instanceof AbstractCraftingScreenHandler) {
				return GRID;
			}
			if (handler instanceof AbstractFurnaceScreenHandler) {
				return FURNACE;
			}
			if (handler instanceof StonecutterScreenHandler) {
				return STONECUTTER;
			}
			return null;
		}

		boolean enabled(LedgerConfig config) {
			return switch (this) {
				case GRID -> config.craftingHelper;
				case FURNACE -> config.furnaceHelper;
				case STONECUTTER -> config.stonecutterHelper;
			};
		}
	}

	public static void install() {
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(CraftingHelper::tick);
		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (!(screen instanceof CraftingScreen) && !(screen instanceof InventoryScreen)
					&& !(screen instanceof AbstractFurnaceScreen<?>) && !(screen instanceof StonecutterScreen)) {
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
			// would do nothing exactly where the panel is in the way. None of these screens uses it.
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
		collectFromFurnace(client);
		if (pendingLeft <= 0 && pendingFuel < 0 && pendingTake < 0 && checking == null) {
			return;
		}
		if (!(client.currentScreen instanceof HandledScreen<?> open) || client.interactionManager == null
				|| open.getScreenHandler().syncId != pendingSync) {
			pendingLeft = 0;
			pendingFuel = -1;
			pendingTake = -1;
			checking = null;
			return;
		}
		if (checking != null) {
			check(client, open.getScreenHandler());
			return;
		}
		if (pendingLeft > 0) {
			if (--pendingDelay <= 0) {
				client.interactionManager.clickRecipe(pendingSync, pendingRecipe, false);
				pendingLeft--;
				pendingDelay = RECIPE_INTERVAL;
			}
			return;
		}
		if (pendingFuel > 0) {
			pendingFuel--;
			return;
		}
		if (pendingFuel == 0) {
			pendingFuel = -1;
			if (open.getScreenHandler() instanceof AbstractFurnaceScreenHandler furnace) {
				addFuel(client, furnace);
			}
		}
		if (pendingTake >= 0) {
			if (pendingTakeDelay > 0) {
				pendingTakeDelay--;
				return;
			}
			ScreenHandler handler = open.getScreenHandler();
			if (handler.getCursorStack().isEmpty() && pendingTake < handler.slots.size()
					&& handler.getSlot(pendingTake).hasStack()) {
				click(client, handler, pendingTake, 0, SlotActionType.QUICK_MOVE);
				pendingTake = -1;
			} else if (--pendingTakeWait <= 0) {
				pendingTake = -1;
			}
		}
	}

	/**
	 * Takes what a furnace has finished into the inventory, if the list wants it. Only that: a
	 * furnace shared with others keeps the rest of what is in it.
	 */
	private static void collectFromFurnace(MinecraftClient client) {
		if (++collectTicks % 10 != 0 || !LedgerConfig.get().furnaceCollect || client.interactionManager == null
				|| !(client.currentScreen instanceof HandledScreen<?> open)
				|| !(open.getScreenHandler() instanceof AbstractFurnaceScreenHandler handler)
				|| !handler.getCursorStack().isEmpty() || Ledger.plan() == null) {
			return;
		}
		ItemStack output = handler.getSlot(FURNACE_OUTPUT).getStack();
		if (!output.isEmpty() && wantedIds().contains(ItemNames.idOf(output))) {
			click(client, handler, FURNACE_OUTPUT, 0, SlotActionType.QUICK_MOVE);
		}
	}

	/**
	 * Watches the result slot after a hand-laid recipe. The client never works a crafting result out
	 * itself, so whatever shows up there came from the server.
	 */
	private static void check(MinecraftClient client, ScreenHandler handler) {
		GridRecipes.Layout layout = checking;
		ItemStack result = handler.getSlot(0).getStack();
		if (!result.isEmpty() && layout.output().equals(ItemNames.idOf(result))) {
			checking = null;
			if (checkTake && handler.getCursorStack().isEmpty()) {
				click(client, handler, 0, 0, SlotActionType.QUICK_MOVE);
			}
			return;
		}
		if (result.isEmpty() && --checkWait > 0) {
			return;
		}
		// Nothing, or something else: this server makes it differently or not at all.
		checking = null;
		RejectedRecipes.reject(layout.name());
		clearGrid(client, handler);
		if (client.player != null) {
			client.player.sendMessage(Text.translatable("resourceledger.craft.rejected",
					ItemNames.display(layout.output(), Ledger.recipes())), true);
		}
	}

	private static void takeLater(int sync, int slot, int delay) {
		pendingSync = sync;
		pendingTake = slot;
		pendingTakeDelay = delay;
		pendingTakeWait = 40;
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

	/** How many crafts cover what is missing, as far as one slot holds. */
	private static int crafts(Candidate candidate) {
		long needed = (candidate.need() + candidate.perCraft() - 1) / candidate.perCraft();
		int crafts = (int) Math.max(1, Math.min(MAX_CRAFTS, needed));
		return candidate.input().isEmpty() ? crafts : Math.min(crafts, Math.max(1, candidate.inputHave()));
	}

	/**
	 * How many crafts "as many as fit" would put in, as far as the client can tell: what the inventory
	 * and the grid make, at most a stack. The server may stop earlier on a smaller stack size, but then
	 * crafting one at a time stops there as well.
	 */
	private static int fillCrafts(MinecraftClient client, net.minecraft.screen.AbstractRecipeScreenHandler handler,
			RecipeDisplayEntry entry) {
		if (entry.craftingRequirements().isEmpty()) {
			return Integer.MAX_VALUE;
		}
		RecipeFinder finder = new RecipeFinder();
		client.player.getInventory().populateRecipeFinder(finder);
		handler.populateRecipeFinder(finder);
		int most = ((RecipeFinderAccessor) finder).resourceledger$matcher()
				.countCrafts(entry.craftingRequirements().get(), MAX_CRAFTS, null);
		return Math.min(MAX_CRAFTS, most);
	}

	/**
	 * @param entry     the recipe book entry, at the crafting table and the furnaces
	 * @param input     what goes into the stonecutter, empty elsewhere
	 * @param inputHave how much of {@code input} there is, inventory and input slot together
	 * @param layout    a vanilla recipe the book does not have, to lay out cell by cell; null otherwise
	 */
	private record Candidate(RecipeDisplayEntry entry, ItemStack result, String id, Text name, long need,
			boolean onList, int perCraft, ItemStack input, int inputHave, GridRecipes.Layout layout) {
	}

	private static void click(MinecraftClient client, ScreenHandler handler, int slot, int button, SlotActionType action) {
		client.interactionManager.clickSlot(handler.syncId, slot, button, action, client.player);
	}

	/**
	 * Moves {@code amount} of {@code item} from the player's slots onto {@code target}: whole stacks
	 * dropped in one click, the last part one item a right click, and whatever is left on the cursor
	 * put back where it came from. The same clicks a player would make.
	 */
	private static int move(MinecraftClient client, ScreenHandler handler, Predicate<ItemStack> item,
			int target, int amount) {
		int moved = 0;
		for (int index = 0; index < handler.slots.size() && moved < amount; index++) {
			ItemStack stack = handler.getSlot(index).getStack();
			if (!isCarried(handler.getSlot(index)) || stack.isEmpty() || !item.test(stack)) {
				continue;
			}
			int count = stack.getCount();
			click(client, handler, index, 0, SlotActionType.PICKUP);
			if (count <= amount - moved) {
				click(client, handler, target, 0, SlotActionType.PICKUP);
			} else {
				for (int i = moved; i < amount; i++) {
					click(client, handler, target, 1, SlotActionType.PICKUP);
				}
			}
			moved += count - handler.getCursorStack().getCount();
			if (!handler.getCursorStack().isEmpty()) {
				click(client, handler, index, 0, SlotActionType.PICKUP);
			}
			if (!handler.getCursorStack().isEmpty()) {
				break;
			}
		}
		return moved;
	}

	/** The player's own inventory and hotbar; not the armour, not the offhand. */
	private static boolean isCarried(Slot slot) {
		return slot.inventory instanceof PlayerInventory && slot.getIndex() < PlayerInventory.MAIN_SIZE;
	}

	private static Predicate<ItemStack> same(ItemStack item) {
		return stack -> ItemStack.areItemsAndComponentsEqual(stack, item);
	}

	// ---- laying out by hand ----------------------------------------------------------------------

	/** How much of each item is carried, by id; only plain stacks, so a renamed sword stays out of it. */
	private static Map<String, Integer> carried(ScreenHandler handler) {
		Map<String, Integer> out = new HashMap<>();
		for (Slot slot : handler.slots) {
			ItemStack stack = slot.getStack();
			if (isCarried(slot) && !stack.isEmpty() && isPlain(stack)) {
				out.merge(ItemNames.idOf(stack), stack.getCount(), Integer::sum);
			}
		}
		return out;
	}

	private static boolean isPlain(ItemStack stack) {
		return stack.getComponentChanges().isEmpty();
	}

	/**
	 * Which item goes into each cell for {@code crafts} crafts, or null if the inventory does not
	 * have it: each cell takes the most plentiful item it accepts that is still left.
	 */
	private static List<String> assign(GridRecipes.Layout layout, Map<String, Integer> carried, int crafts) {
		Map<String, Integer> left = new HashMap<>(carried);
		List<String> out = new ArrayList<>();
		for (List<String> cell : layout.cells()) {
			if (cell.isEmpty()) {
				out.add(null);
				continue;
			}
			String best = null;
			int bestCount = 0;
			for (String item : cell) {
				int count = left.getOrDefault(item, 0);
				if (count >= crafts && count > bestCount && ItemNames.stackSize(item) >= crafts) {
					best = item;
					bestCount = count;
				}
			}
			if (best == null) {
				return null;
			}
			left.put(best, bestCount - crafts);
			out.add(best);
		}
		return out;
	}

	/** Everything on the crafting grid back into the inventory. False if something would not fit. */
	private static boolean clearGrid(MinecraftClient client, ScreenHandler handler) {
		if (!(handler instanceof AbstractCraftingScreenHandler grid)) {
			return false;
		}
		int cells = grid.getWidth() * grid.getHeight();
		for (int slot = 1; slot <= cells; slot++) {
			if (handler.getSlot(slot).hasStack()) {
				click(client, handler, slot, 0, SlotActionType.QUICK_MOVE);
				if (handler.getSlot(slot).hasStack()) {
					return false;
				}
			}
		}
		return true;
	}

	/** Clears the grid, lays the recipe out for as many crafts as asked and can be, and starts watching. */
	private static void layOut(MinecraftClient client, AbstractCraftingScreenHandler handler, Candidate candidate,
			boolean all, boolean take) {
		GridRecipes.Layout layout = candidate.layout();
		if (!handler.getCursorStack().isEmpty() || !clearGrid(client, handler)) {
			return;
		}
		Map<String, Integer> carried = carried(handler);
		List<String> cells = null;
		int crafts = all ? MAX_CRAFTS : crafts(candidate);
		for (; crafts >= 1; crafts--) {
			cells = assign(layout, carried, crafts);
			if (cells != null) {
				break;
			}
		}
		if (cells == null) {
			return;
		}
		int width = handler.getWidth();
		for (int cell = 0; cell < cells.size(); cell++) {
			String item = cells.get(cell);
			if (item == null) {
				continue;
			}
			int slot = layout.shaped() ? 1 + (cell / layout.width()) * width + cell % layout.width() : 1 + cell;
			move(client, handler, stack -> isPlain(stack) && item.equals(ItemNames.idOf(stack)), slot, crafts);
		}
		checking = layout;
		checkWait = CHECK_TICKS;
		checkTake = take;
		pendingSync = handler.syncId;
	}

	// ---- the stonecutter -------------------------------------------------------------------------

	/** Puts the input in and picks the recipe; the result is then taken out as usual. */
	private static void cut(MinecraftClient client, StonecutterScreenHandler handler, Candidate candidate, boolean all) {
		if (!handler.getCursorStack().isEmpty() || client.world == null) {
			return;
		}
		Slot input = handler.getSlot(StonecutterScreenHandler.INPUT_ID);
		if (input.hasStack() && !ItemStack.areItemsAndComponentsEqual(input.getStack(), candidate.input())) {
			click(client, handler, StonecutterScreenHandler.INPUT_ID, 0, SlotActionType.QUICK_MOVE);
			if (input.hasStack()) {
				return;
			}
		}
		int limit = candidate.input().getMaxCount();
		int want = Math.min(limit, all ? limit : crafts(candidate));
		int have = input.getStack().getCount();
		if (want > have) {
			move(client, handler, same(candidate.input()), StonecutterScreenHandler.INPUT_ID,
					want - have);
		}
		if (!input.hasStack()) {
			return;
		}
		ContextParameterMap context = SlotDisplayContexts.createParameters(client.world);
		List<CuttingRecipeDisplay.GroupEntry<StonecuttingRecipe>> options = handler.getAvailableRecipes().entries();
		for (int i = 0; i < options.size(); i++) {
			List<ItemStack> results = options.get(i).recipe().optionDisplay().getStacks(context);
			if (!results.isEmpty() && candidate.id().equals(ItemNames.idOf(results.get(0)))) {
				if (handler.getSelectedRecipe() != i && handler.onButtonClick(client.player, i)) {
					client.interactionManager.clickButton(handler.syncId, i);
				}
				return;
			}
		}
	}

	// ---- furnace fuel ----------------------------------------------------------------------------

	/**
	 * Tops the fuel up to what the input slot needs. Only from fuel the plan has no use for – the
	 * planks and logs of the build are fuel as well – and the lava bucket is left alone.
	 */
	private static void addFuel(MinecraftClient client, AbstractFurnaceScreenHandler handler) {
		if (!LedgerConfig.get().furnaceFuel || client.world == null || client.player == null
				|| !handler.getCursorStack().isEmpty()) {
			return;
		}
		ItemStack input = handler.getSlot(FURNACE_INPUT).getStack();
		if (input.isEmpty()) {
			return;
		}
		net.minecraft.item.FuelRegistry fuels = client.world.getFuelRegistry();
		ItemStack fuelSlot = handler.getSlot(FURNACE_FUEL).getStack();
		double covered = fuelSlot.isEmpty() ? 0 : fuelSlot.getCount() * fuels.getFuelTicks(fuelSlot) / TICKS_PER_SMELT;
		double missing = input.getCount() - covered;
		if (missing <= 0) {
			return;
		}
		ItemStack fuel = fuelSlot.isEmpty() ? pickFuel(handler, fuels, input, missing) : fuelSlot;
		if (fuel == null) {
			return;
		}
		double each = fuels.getFuelTicks(fuel) / TICKS_PER_SMELT;
		int room = fuel.getMaxCount() - fuelSlot.getCount();
		int count = Math.min(room, (int) Math.ceil(missing / each - 1e-6));
		if (count > 0) {
			move(client, handler, same(fuel.copy()), FURNACE_FUEL, count);
		}
	}

	/**
	 * The biggest fuel that does not burn longer than needed, so a coal block is not spent on four
	 * sand; if every fuel at hand is bigger than that, the smallest of them.
	 */
	private static ItemStack pickFuel(AbstractFurnaceScreenHandler handler, net.minecraft.item.FuelRegistry fuels,
			ItemStack input, double missing) {
		Set<String> wanted = wantedIds();
		ItemStack fitting = null;
		ItemStack smallest = null;
		for (int index = 0; index < handler.slots.size(); index++) {
			ItemStack stack = handler.getSlot(index).getStack();
			if (!isCarried(handler.getSlot(index)) || stack.isEmpty() || stack.getMaxCount() <= 1 || !fuels.isFuel(stack)
					|| ItemStack.areItemsAndComponentsEqual(stack, input) || wanted.contains(ItemNames.idOf(stack))) {
				continue;
			}
			int ticks = fuels.getFuelTicks(stack);
			if (ticks / TICKS_PER_SMELT <= missing + 1e-6) {
				if (fitting == null || ticks > fuels.getFuelTicks(fitting)) {
					fitting = stack;
				}
			} else if (smallest == null || ticks < fuels.getFuelTicks(smallest)) {
				smallest = stack;
			}
		}
		return fitting != null ? fitting : smallest;
	}

	/** Everything the plan still uses, groups spelled out: none of it gets burnt. */
	private static Set<String> wantedIds() {
		Set<String> out = new HashSet<>();
		Planner.Plan plan = Ledger.plan();
		RecipeSet set = Ledger.recipes();
		if (plan == null) {
			return out;
		}
		List<String> ids = new ArrayList<>(plan.craft().keySet());
		ids.addAll(plan.gather().keySet());
		for (Planner.Line line : plan.lines()) {
			ids.add(line.id());
		}
		for (String id : ids) {
			if (RecipeSet.isGroup(id) && set != null) {
				out.addAll(set.members(id));
			} else {
				out.add(id);
			}
		}
		return out;
	}

	// ---- the panel -------------------------------------------------------------------------------

	private static final class Panel {
		private final HandledScreen<?> screen;
		private final Station station;
		private List<Candidate> candidates = List.of();
		private int frames;
		private int scroll;
		private int x;
		private int y;
		private int visible;

		Panel(HandledScreen<?> screen) {
			this.screen = screen;
			this.station = Station.of(screen.getScreenHandler());
		}

		private boolean active() {
			// Hidden together with the list on the screen: one key puts all of it out of the way.
			LedgerConfig config = LedgerConfig.get();
			return station != null && station.enabled(config) && config.hudEnabled && Ledger.plan() != null;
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
			context.drawTextWithShadow(font, Text.translatable(station.title), x + 4, y + 3, 0xFFE0C070);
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
				context.drawTooltip(font, tooltip(candidates.get(hoveredIndex)), mouseX, mouseY);
			}
		}

		private List<Text> tooltip(Candidate candidate) {
			int crafts = crafts(candidate);
			List<Text> lines = new ArrayList<>();
			lines.add(candidate.name());
			lines.add(Text.translatable(candidate.onList() ? "resourceledger.craft.on_list" : "resourceledger.craft.on_the_way",
					Amounts.full(candidate.id(), candidate.need())));
			switch (station) {
				case GRID -> {
					lines.add(Text.translatable("resourceledger.craft.click", crafts, crafts * candidate.perCraft()));
					lines.add(Text.translatable("resourceledger.craft.shift_click"));
					lines.add(Text.translatable("resourceledger.craft.ctrl_click"));
					if (candidate.layout() != null) {
						lines.add(Text.translatable("resourceledger.craft.by_hand").formatted(net.minecraft.util.Formatting.GRAY));
					}
				}
				case FURNACE -> {
					lines.add(Text.translatable("resourceledger.craft.click.furnace", crafts, crafts * candidate.perCraft()));
					lines.add(Text.translatable("resourceledger.craft.shift_click.furnace"));
					if (LedgerConfig.get().furnaceCollect) {
						lines.add(Text.translatable("resourceledger.craft.collect").formatted(net.minecraft.util.Formatting.GRAY));
					}
					if (LedgerConfig.get().furnaceFuel) {
						lines.add(Text.translatable("resourceledger.craft.fuel").formatted(net.minecraft.util.Formatting.GRAY));
					}
				}
				case STONECUTTER -> {
					String inputId = ItemNames.idOf(candidate.input());
					lines.add(Text.translatable("resourceledger.craft.from",
							ItemNames.display(inputId, Ledger.recipes()), candidate.inputHave()));
					lines.add(Text.translatable("resourceledger.craft.click.stonecutter", crafts, crafts * candidate.perCraft()));
					lines.add(Text.translatable("resourceledger.craft.shift_click.stonecutter"));
					lines.add(Text.translatable("resourceledger.craft.ctrl_click"));
				}
			}
			return lines;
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
			if (client.interactionManager == null || client.player == null) {
				return false;
			}
			Candidate candidate = candidates.get(index);
			ScreenHandler handler = screen.getScreenHandler();
			int sync = handler.syncId;
			boolean take = Screen.hasControlDown() && station != Station.FURNACE;
			// Crafting straight away cannot be undone, so it is only ever for what is missing: a
			// stray Shift must not turn it into a stack of things nobody asked for.
			boolean all = Screen.hasShiftDown() && !take;
			pendingTake = -1;
			checking = null;
			if (candidate.layout() != null && handler instanceof AbstractCraftingScreenHandler grid) {
				pendingLeft = 0;
				pendingFuel = -1;
				layOut(client, grid, candidate, all, take);
				frames = 0;
				return true;
			}
			if (handler instanceof StonecutterScreenHandler cutter) {
				pendingLeft = 0;
				pendingFuel = -1;
				cut(client, cutter, candidate, all);
				if (take) {
					takeLater(sync, StonecutterScreenHandler.OUTPUT_ID, 1);
				}
			} else if (all || (handler instanceof net.minecraft.screen.AbstractRecipeScreenHandler book
					&& crafts(candidate) >= fillCrafts(client, book, candidate.entry()))) {
				// Everything that fits is no more than what is missing: one request instead of dozens.
				pendingLeft = 0;
				client.interactionManager.clickRecipe(sync, candidate.entry().id(), true);
				pendingSync = sync;
				pendingFuel = station == Station.FURNACE ? 3 : -1;
			} else {
				client.interactionManager.clickRecipe(sync, candidate.entry().id(), false);
				pendingSync = sync;
				pendingRecipe = candidate.entry().id();
				pendingLeft = crafts(candidate) - 1;
				pendingDelay = RECIPE_INTERVAL;
				pendingFuel = station == Station.FURNACE ? 3 : -1;
			}
			if (take && station == Station.GRID) {
				// The crafting result is slot 0 at the table and in the inventory alike.
				takeLater(sync, 0, 3);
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

		private List<Candidate> find() {
			MinecraftClient client = MinecraftClient.getInstance();
			Planner.Plan plan = Ledger.plan();
			if (plan == null || client.player == null || client.world == null) {
				return List.of();
			}
			Set<String> onList = new HashSet<>();
			for (Planner.Line line : plan.lines()) {
				if (!line.done()) {
					onList.add(line.id());
				}
			}
			ContextParameterMap context = SlotDisplayContexts.createParameters(client.world);
			List<Candidate> out = switch (station) {
				case GRID, FURNACE -> fromBook(client, plan.craft(), onList, context);
				case STONECUTTER -> fromCutter(client, plan.craft(), onList, context);
			};
			out.sort(Comparator.comparing((Candidate candidate) -> !candidate.onList())
					.thenComparing(Comparator.comparingLong(Candidate::need).reversed()));
			return out;
		}

		/** Wanted by the plan, unlocked in the book, made right here, ingredients at hand. */
		private List<Candidate> fromBook(MinecraftClient client, Map<String, Double> needs, Set<String> onList,
				ContextParameterMap context) {
			if (!(screen.getScreenHandler() instanceof net.minecraft.screen.AbstractRecipeScreenHandler handler)) {
				return List.of();
			}
			RecipeFinder finder = new RecipeFinder();
			client.player.getInventory().populateRecipeFinder(finder);
			handler.populateRecipeFinder(finder);
			Set<RecipeBookCategory> furnaceCategories = furnaceCategories(handler.getCategory());
			RecipeSet set = Ledger.recipes();

			// What a furnace already has in hand needs no subtracting here: every furnace looked into
			// is part of the stock (see Storage), so the plan has already taken it off.
			Map<String, Candidate> found = new LinkedHashMap<>();
			Set<String> inBook = new HashSet<>();
			for (RecipeResultCollection collection : client.player.getRecipeBook().getOrderedResults()) {
				for (RecipeDisplayEntry entry : collection.getAllRecipes()) {
					RecipeDisplay display = entry.display();
					if (!fits(display, entry.category(), handler, furnaceCategories)) {
						continue;
					}
					List<ItemStack> results = display.result().getStacks(context);
					if (results.isEmpty()) {
						continue;
					}
					ItemStack result = results.get(0);
					String id = ItemNames.idOf(result);
					inBook.add(id);
					Double need = needs.get(id);
					if (need == null || need <= 1e-6 || found.containsKey(id) || !entry.isCraftable(finder)) {
						continue;
					}
					found.put(id, new Candidate(entry, result, id, ItemNames.display(id, set), Amounts.up(need),
							onList.contains(id), Math.max(1, result.getCount()), ItemStack.EMPTY, 0, null));
				}
			}
			if (handler instanceof AbstractCraftingScreenHandler grid) {
				addByHand(grid, needs, onList, set, found, inBook);
			}
			return new ArrayList<>(found.values());
		}

		/**
		 * What the book does not know at all but the game jar does, if the inventory has it. Something
		 * the book does know, even locked out for want of ingredients, is the server's own business.
		 */
		private void addByHand(AbstractCraftingScreenHandler handler, Map<String, Double> needs, Set<String> onList,
				RecipeSet set, Map<String, Candidate> found, Set<String> inBook) {
			Map<String, Integer> carried = carried(handler);
			if (carried.isEmpty()) {
				return;
			}
			GridRecipes recipes = Recipes.grid();
			for (Map.Entry<String, Double> need : needs.entrySet()) {
				String id = need.getKey();
				if (need.getValue() <= 1e-6 || RecipeSet.isGroup(id) || found.containsKey(id) || inBook.contains(id)) {
					continue;
				}
				for (GridRecipes.Layout layout : recipes.forOutput(id)) {
					if (!layout.fits(handler.getWidth(), handler.getHeight()) || RejectedRecipes.isRejected(layout.name())
							|| assign(layout, carried, 1) == null) {
						continue;
					}
					ItemStack result = ItemNames.icon(id, set).copyWithCount(Math.max(1, layout.count()));
					found.put(id, new Candidate(null, result, id, ItemNames.display(id, set), Amounts.up(need.getValue()),
							onList.contains(id), Math.max(1, layout.count()), ItemStack.EMPTY, 0, layout));
					break;
				}
			}
		}

		/**
		 * Every stonecutter recipe whose input is in the inventory or already in the cutter. Of
		 * several inputs for one thing, the one the planner counted on, failing that the most plentiful.
		 */
		private List<Candidate> fromCutter(MinecraftClient client, Map<String, Double> needs, Set<String> onList,
				ContextParameterMap context) {
			if (!(screen.getScreenHandler() instanceof StonecutterScreenHandler handler)) {
				return List.of();
			}
			CuttingRecipeDisplay.Grouping<StonecuttingRecipe> recipes = client.world.getRecipeManager().getStonecutterRecipes();
			List<ItemStack> inputs = new ArrayList<>();
			Map<ItemStack, Integer> counts = new LinkedHashMap<>();
			for (int index = 0; index < handler.slots.size(); index++) {
				if (index == StonecutterScreenHandler.OUTPUT_ID) {
					continue;
				}
				ItemStack stack = handler.getSlot(index).getStack();
				if (stack.isEmpty()) {
					continue;
				}
				ItemStack known = null;
				for (ItemStack seen : inputs) {
					if (ItemStack.areItemsAndComponentsEqual(seen, stack)) {
						known = seen;
						break;
					}
				}
				if (known == null) {
					known = stack.copyWithCount(1);
					inputs.add(known);
				}
				counts.merge(known, stack.getCount(), Integer::sum);
			}
			RecipeSet set = Ledger.recipes();
			Planner planner = Ledger.planner();
			Map<String, Candidate> found = new LinkedHashMap<>();
			for (ItemStack input : inputs) {
				int have = counts.get(input);
				for (CuttingRecipeDisplay.GroupEntry<StonecuttingRecipe> option : recipes.filter(input).entries()) {
					List<ItemStack> results = option.recipe().optionDisplay().getStacks(context);
					if (results.isEmpty()) {
						continue;
					}
					ItemStack result = results.get(0);
					String id = ItemNames.idOf(result);
					Double need = needs.get(id);
					if (need == null || need <= 1e-6) {
						continue;
					}
					Candidate candidate = new Candidate(null, result, id, ItemNames.display(id, set), Amounts.up(need),
							onList.contains(id), Math.max(1, result.getCount()), input, have, null);
					Candidate other = found.get(id);
					if (other == null || better(planner, set, candidate, other)) {
						found.put(id, candidate);
					}
				}
			}
			return new ArrayList<>(found.values());
		}

		private static boolean better(Planner planner, RecipeSet set, Candidate candidate, Candidate other) {
			boolean planned = plannedInput(planner, set, candidate);
			if (planned != plannedInput(planner, set, other)) {
				return planned;
			}
			return candidate.inputHave() > other.inputHave();
		}

		private static boolean plannedInput(Planner planner, RecipeSet set, Candidate candidate) {
			Recipe recipe = planner == null ? null : planner.recipeFor(candidate.id());
			if (recipe == null) {
				return false;
			}
			String inputId = ItemNames.idOf(candidate.input());
			for (String key : recipe.inputs().keySet()) {
				if (key.equals(inputId) || (RecipeSet.isGroup(key) && set != null && set.members(key).contains(inputId))) {
					return true;
				}
			}
			return false;
		}

		private static Set<RecipeBookCategory> furnaceCategories(RecipeBookType type) {
			return switch (type) {
				case FURNACE -> Set.of(RecipeBookCategories.FURNACE_FOOD, RecipeBookCategories.FURNACE_BLOCKS,
						RecipeBookCategories.FURNACE_MISC);
				case BLAST_FURNACE -> Set.of(RecipeBookCategories.BLAST_FURNACE_BLOCKS, RecipeBookCategories.BLAST_FURNACE_MISC);
				case SMOKER -> Set.of(RecipeBookCategories.SMOKER_FOOD);
				default -> Set.of();
			};
		}

		private static boolean fits(RecipeDisplay display, RecipeBookCategory category, ScreenHandler handler,
				Set<RecipeBookCategory> furnaceCategories) {
			if (handler instanceof AbstractCraftingScreenHandler grid) {
				if (display instanceof ShapedCraftingRecipeDisplay shaped) {
					return shaped.width() <= grid.getWidth() && shaped.height() <= grid.getHeight();
				}
				if (display instanceof ShapelessCraftingRecipeDisplay shapeless) {
					return shapeless.ingredients().size() <= grid.getWidth() * grid.getHeight();
				}
				return false;
			}
			return display instanceof FurnaceRecipeDisplay && furnaceCategories.contains(category);
		}
	}
}
