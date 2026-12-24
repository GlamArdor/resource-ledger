package com.glamardor.resourceledger.storage;

import com.glamardor.resourceledger.ResourceLedger;
import com.glamardor.resourceledger.Ledger;
import com.glamardor.resourceledger.config.LedgerConfig;
import com.glamardor.resourceledger.core.RecipeSet;
import com.glamardor.resourceledger.data.ItemNames;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.jetbrains.annotations.Nullable;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;

/**
 * What the chests in the marked areas hold, as far as the player has seen.
 *
 * <p>A server never tells a client what is in a chest until it is opened, so this can only remember
 * what it was shown: every time a chest, barrel or shulker box is opened, its contents are written
 * down, and they stay written down – per server and world, across restarts – until it is opened
 * again. The chests in an area that have never been opened are what the red frames are for.
 *
 * <p>Furnaces, blast furnaces and smokers are remembered too, wherever they stand, since what is put
 * in to smelt left the chests and the inventory and would otherwise be counted nowhere. What is in
 * the input slot is counted as what it turns into: it will be that by the time anyone looks.
 */
public final class Storage {

	/** One remembered container. {@code items} is item id to count, nested boxes already opened up. */
	public static final class Snapshot {
		public Map<String, Long> items = new HashMap<>();
		public long time;
		/** A furnace: counted wherever it is, not only inside the areas. */
		public boolean furnace;
	}

	/** A box of blocks in one dimension, both corners included. */
	public static final class Area {
		public String dimension = "";
		public int minX, minY, minZ, maxX, maxY, maxZ;

		Area() {
		}

		Area(String dimension, BlockPos a, BlockPos b) {
			this.dimension = dimension;
			minX = Math.min(a.getX(), b.getX());
			minY = Math.min(a.getY(), b.getY());
			minZ = Math.min(a.getZ(), b.getZ());
			maxX = Math.max(a.getX(), b.getX());
			maxY = Math.max(a.getY(), b.getY());
			maxZ = Math.max(a.getZ(), b.getZ());
		}

		public boolean contains(BlockPos pos) {
			return pos.getX() >= minX && pos.getX() <= maxX && pos.getY() >= minY && pos.getY() <= maxY
					&& pos.getZ() >= minZ && pos.getZ() <= maxZ;
		}

		public AABB box() {
			return new AABB(minX, minY, minZ, maxX + 1, maxY + 1, maxZ + 1);
		}
	}

	/** What is kept on disk for one server or world. */
	private static final class Saved {
		List<Area> areas = new ArrayList<>();
		Map<String, Snapshot> containers = new HashMap<>();
	}

	/** A container found in an area this second, for the frames and the counting. */
	public record Found(BlockPos pos, BlockPos key, boolean scanned) {
	}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final int OPEN_WINDOW_TICKS = 60;

	private static String worldKey = "";
	private static Saved saved = new Saved();
	private static boolean dirty;
	private static long dirtySince;
	private static long revision;

	@Nullable
	private static BlockPos lastUsed;
	private static long lastUsedTick;
	private static long ticks;
	@Nullable
	private static BlockPos pendingCorner;

	private static List<Found> found = List.of();

	private Storage() {
	}

	/** Which server or world this is, for anything else remembered per server. Empty outside a world. */
	public static String worldKey() {
		return worldKey;
	}

	/** Goes up whenever anything that changes the counts changes. */
	public static long revision() {
		return revision;
	}

	public static List<Found> found() {
		return found;
	}

	public static List<Area> areas() {
		String dimension = dimension();
		List<Area> out = new ArrayList<>();
		for (Area area : saved.areas) {
			if (area.dimension.equals(dimension)) {
				out.add(area);
			}
		}
		return out;
	}

	@Nullable
	public static BlockPos pendingCorner() {
		return pendingCorner;
	}

	// ---- being told what happens ---------------------------------------------------------------

	/** A block was right-clicked: if a container screen opens shortly, it belongs to this block. */
	public static void used(BlockPos pos) {
		lastUsed = pos.immutable();
		lastUsedTick = ticks;
	}

	public static void tick(Minecraft client) {
		ticks++;
		if (client.level == null || client.player == null) {
			if (!worldKey.isEmpty()) {
				flush();
				worldKey = "";
				saved = new Saved();
				found = List.of();
				pendingCorner = null;
				revision++;
			}
			return;
		}
		String key = currentWorldKey(client);
		if (!key.equals(worldKey)) {
			flush();
			worldKey = key;
			saved = load(key);
			pendingCorner = null;
			revision++;
		}
		if (client.gui.screen() instanceof AbstractContainerScreen<?> screen) {
			readOpenContainer(client, screen.getMenu());
		}
		if (ticks % 20 == 0) {
			rescan(client.level);
		}
		if (dirty && ticks - dirtySince > 100) {
			flush();
		}
	}

	/** Writes the contents of the open container down, every tick it is open, so taking and putting counts. */
	private static void readOpenContainer(Minecraft client, AbstractContainerMenu handler) {
		boolean furnace = handler instanceof AbstractFurnaceMenu;
		if (!(handler instanceof ChestMenu) && !(handler instanceof ShulkerBoxMenu)
				&& !furnace) {
			return;
		}
		ClientLevel world = client.level;
		if (handler != openedHandler) {
			// A new screen belongs to the block clicked just before it, if that was a container.
			// Anything else – an ender chest, a plugin's menu – is not a chest in the area.
			BlockEntity used = lastUsed == null ? null : world.getBlockEntity(lastUsed);
			if (lastUsed == null || ticks - lastUsedTick > OPEN_WINDOW_TICKS
					|| !(furnace ? used instanceof AbstractFurnaceBlockEntity : isContainer(used))) {
				return;
			}
			openedHandler = handler;
			openedPos = lastUsed;
			lastUsed = null;
		}
		BlockPos pos = openedPos;
		if (pos == null) {
			return;
		}
		Map<String, Long> items = new HashMap<>();
		if (furnace) {
			countFurnace(handler, items);
		} else {
			boolean nested = LedgerConfig.get().countNested;
			for (Slot slot : handler.slots) {
				if (slot.container instanceof Inventory) {
					continue;
				}
				count(slot.getItem(), items, nested);
			}
		}
		String key = key(dimension(), canonical(world, pos));
		Snapshot old = saved.containers.get(key);
		if (furnace && items.isEmpty()) {
			// An empty furnace is not worth remembering, and the file would fill up with every one ever used.
			if (old != null) {
				saved.containers.remove(key);
				markDirty();
			}
			return;
		}
		if (old == null || !old.items.equals(items) || old.furnace != furnace) {
			Snapshot snapshot = new Snapshot();
			snapshot.items = items;
			snapshot.time = System.currentTimeMillis();
			snapshot.furnace = furnace;
			saved.containers.put(key, snapshot);
			markDirty();
		}
	}

	/** The output as it is, the input as what it smelts into; the fuel is going to be burnt and does not count. */
	private static void countFurnace(AbstractContainerMenu handler, Map<String, Long> items) {
		ItemStack input = handler.getSlot(0).getItem();
		ItemStack output = handler.getSlot(2).getItem();
		if (!output.isEmpty()) {
			items.merge(ItemNames.idOf(output), (long) output.getCount(), Long::sum);
		}
		if (!input.isEmpty()) {
			String id = ItemNames.idOf(input);
			RecipeSet recipes = Ledger.recipes();
			String result = recipes == null ? null : recipes.smeltingResult(id);
			items.merge(result != null ? result : id, (long) input.getCount(), Long::sum);
		}
	}

	@Nullable
	private static AbstractContainerMenu openedHandler;
	@Nullable
	private static BlockPos openedPos;

	/** Adds a stack to the counts; a shulker box or bundle is opened up and its contents added too. */
	public static void count(ItemStack stack, Map<String, Long> into, boolean nested) {
		if (stack.isEmpty()) {
			return;
		}
		into.merge(ItemNames.idOf(stack), (long) stack.getCount(), Long::sum);
		if (!nested) {
			return;
		}
		ItemContainerContents container = stack.get(DataComponents.CONTAINER);
		if (container != null) {
			for (net.minecraft.world.item.ItemStackTemplate template : container.nonEmptyItems()) {
				ItemStack inner = template.create();
				for (int i = 0; i < stack.getCount(); i++) {
					count(inner, into, true);
				}
			}
		}
		BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
		if (bundle != null) {
			for (net.minecraft.world.item.ItemStackTemplate template : bundle.items()) {
				ItemStack inner = template.create();
				count(inner, into, true);
			}
		}
	}

	// ---- areas ---------------------------------------------------------------------------------

	/** First call remembers a corner, second makes the area from the two. */
	public static Component markCorner(BlockPos pos) {
		if (pendingCorner == null) {
			pendingCorner = pos.immutable();
			return Component.translatable("resourceledger.area.first", pos.getX(), pos.getY(), pos.getZ());
		}
		Area area = new Area(dimension(), pendingCorner, pos);
		pendingCorner = null;
		saved.areas.add(area);
		changed();
		return Component.translatable("resourceledger.area.added", area.maxX - area.minX + 1,
				area.maxY - area.minY + 1, area.maxZ - area.minZ + 1);
	}

	/** A cube around a point, {@code radius} blocks each way. */
	public static Component addAround(BlockPos center, int radius) {
		Area area = new Area(dimension(), center.offset(-radius, -radius, -radius), center.offset(radius, radius, radius));
		saved.areas.add(area);
		pendingCorner = null;
		changed();
		return Component.translatable("resourceledger.area.around", radius);
	}

	/** Forgets the areas of this dimension. What the chests held stays remembered for when they are marked again. */
	public static Component clearAreas() {
		String dimension = dimension();
		saved.areas.removeIf(area -> area.dimension.equals(dimension));
		pendingCorner = null;
		changed();
		return Component.translatable("resourceledger.area.cleared");
	}

	/** Forgets what every chest held, so each has to be opened again. */
	public static void forgetContents() {
		saved.containers.clear();
		changed();
	}

	private static void changed() {
		Minecraft client = Minecraft.getInstance();
		if (client.level != null) {
			rescan(client.level);
		}
		markDirty();
	}

	private static void markDirty() {
		if (!dirty) {
			dirtySince = ticks;
		}
		dirty = true;
		revision++;
	}

	// ---- looking around ------------------------------------------------------------------------

	/** Finds the containers in the areas, and drops what was remembered of ones that are gone. */
	private static void rescan(ClientLevel world) {
		String dimension = dimension();
		List<Found> out = new ArrayList<>();
		Set<String> seenKeys = new LinkedHashSet<>();
		for (Area area : saved.areas) {
			if (!area.dimension.equals(dimension)) {
				continue;
			}
			for (int cx = SectionPos.blockToSectionCoord(area.minX); cx <= SectionPos.blockToSectionCoord(area.maxX); cx++) {
				for (int cz = SectionPos.blockToSectionCoord(area.minZ); cz <= SectionPos.blockToSectionCoord(area.maxZ); cz++) {
					if (!world.getChunkSource().hasChunk(cx, cz)) {
						continue;
					}
					LevelChunk chunk = world.getChunk(cx, cz);
					for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
						BlockPos pos = entry.getKey();
						if (!area.contains(pos) || !isContainer(entry.getValue())) {
							continue;
						}
						BlockPos canonical = canonical(world, pos);
						String key = key(dimension, canonical);
						if (seenKeys.add(key + "@" + pos.asLong())) {
							out.add(new Found(pos.immutable(), canonical, saved.containers.containsKey(key)));
						}
					}
				}
			}
		}
		forgetGoneFurnaces(world, dimension);
		boolean before = !found.equals(out);
		found = List.copyOf(out);
		if (before) {
			revision++;
		}
	}

	/** A remembered furnace whose chunk is loaded but which is no longer there was broken. */
	private static void forgetGoneFurnaces(ClientLevel world, String dimension) {
		String prefix = dimension + "|";
		boolean removed = saved.containers.entrySet().removeIf(entry -> {
			if (!entry.getValue().furnace || !entry.getKey().startsWith(prefix)) {
				return false;
			}
			String[] xyz = entry.getKey().substring(prefix.length()).split(",");
			if (xyz.length != 3) {
				return true;
			}
			BlockPos pos;
			try {
				pos = new BlockPos(Integer.parseInt(xyz[0]), Integer.parseInt(xyz[1]), Integer.parseInt(xyz[2]));
			} catch (NumberFormatException error) {
				return true;
			}
			if (!world.getChunkSource().hasChunk(SectionPos.blockToSectionCoord(pos.getX()),
					SectionPos.blockToSectionCoord(pos.getZ()))) {
				return false;
			}
			return !(world.getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity);
		});
		if (removed) {
			markDirty();
		}
	}

	private static boolean isContainer(@Nullable BlockEntity entity) {
		return entity instanceof ChestBlockEntity || entity instanceof BarrelBlockEntity
				|| entity instanceof ShulkerBoxBlockEntity;
	}

	/** Both halves of a double chest are one container: it is kept under the lower-numbered half. */
	private static BlockPos canonical(ClientLevel world, BlockPos pos) {
		BlockState state = world.getBlockState(pos);
		if (state.getBlock() instanceof ChestBlock && state.hasProperty(ChestBlock.TYPE)
				&& state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
			BlockPos other = pos.relative(ChestBlock.getConnectedDirection(state));
			BlockState otherState = world.getBlockState(other);
			if (otherState.getBlock() == state.getBlock()) {
				return other.asLong() < pos.asLong() ? other.immutable() : pos.immutable();
			}
		}
		return pos.immutable();
	}

	// ---- counting ------------------------------------------------------------------------------

	/** Everything in the marked chests of this dimension, plus what is carried if that counts. */
	public static Map<String, Long> stock(Minecraft client) {
		Map<String, Long> out = new HashMap<>();
		Set<BlockPos> counted = new LinkedHashSet<>();
		String dimension = dimension();
		for (Found container : found) {
			if (!counted.add(container.key())) {
				continue;
			}
			Snapshot snapshot = saved.containers.get(key(dimension, container.key()));
			if (snapshot != null && !snapshot.furnace) {
				snapshot.items.forEach((id, count) -> out.merge(id, count, Long::sum));
			}
		}
		String prefix = dimension + "|";
		saved.containers.forEach((key, snapshot) -> {
			if (snapshot.furnace && key.startsWith(prefix)) {
				snapshot.items.forEach((id, count) -> out.merge(id, count, Long::sum));
			}
		});
		if (LedgerConfig.get().countInventory && client.player != null) {
			boolean nested = LedgerConfig.get().countNested;
			Inventory inventory = client.player.getInventory();
			for (int i = 0; i < inventory.getContainerSize(); i++) {
				count(inventory.getItem(i), out, nested);
			}
		}
		return out;
	}

	public static int containerCount() {
		Set<BlockPos> keys = new LinkedHashSet<>();
		for (Found container : found) {
			keys.add(container.key());
		}
		return keys.size();
	}

	public static int unscannedCount() {
		Set<BlockPos> keys = new LinkedHashSet<>();
		for (Found container : found) {
			if (!container.scanned()) {
				keys.add(container.key());
			}
		}
		return keys.size();
	}

	// ---- where the memory lives ----------------------------------------------------------------

	private static String dimension() {
		Minecraft client = Minecraft.getInstance();
		return client.level == null ? "" : client.level.dimension().identifier().toString();
	}

	private static String key(String dimension, BlockPos pos) {
		return dimension + "|" + pos.getX() + "," + pos.getY() + "," + pos.getZ();
	}

	/** The server address, or the name of the singleplayer world. */
	private static String currentWorldKey(Minecraft client) {
		ServerData server = client.getCurrentServer();
		if (server != null && !client.isLocalServer()) {
			return "server_" + server.ip;
		}
		if (client.getSingleplayerServer() != null) {
			return "world_" + client.getSingleplayerServer().getWorldData().getLevelName();
		}
		return "unknown";
	}

	private static Path file(String key) {
		String name = key.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
		return ResourceLedger.folder().resolve("worlds").resolve(name + ".json");
	}

	private static Saved load(String key) {
		Path path = file(key);
		if (Files.exists(path)) {
			try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
				Saved loaded = GSON.fromJson(reader, Saved.class);
				if (loaded != null) {
					if (loaded.areas == null) {
						loaded.areas = new ArrayList<>();
					}
					if (loaded.containers == null) {
						loaded.containers = new HashMap<>();
					}
					return loaded;
				}
			} catch (Exception error) {
				ResourceLedger.LOGGER.warn("remembered chests for {} could not be read", key, error);
			}
		}
		return new Saved();
	}

	/** Writes the memory of the current world now, if anything changed. */
	public static void flush() {
		if (!dirty || worldKey.isEmpty()) {
			dirty = false;
			return;
		}
		dirty = false;
		Path path = file(worldKey);
		try {
			Files.createDirectories(path.getParent());
			try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
				GSON.toJson(saved, writer);
			}
		} catch (Exception error) {
			ResourceLedger.LOGGER.warn("remembered chests could not be saved", error);
		}
	}
}
