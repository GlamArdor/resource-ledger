package com.glamardor.resourceledger.storage;

import com.glamardor.resourceledger.ResourceLedger;
import com.glamardor.resourceledger.Ledger;
import com.glamardor.resourceledger.config.LedgerConfig;
import com.glamardor.resourceledger.core.RecipeSet;
import com.glamardor.resourceledger.data.ItemNames;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.block.BlockState;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.block.entity.BarrelBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.block.enums.ChestType;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.BundleContentsComponent;
import net.minecraft.component.type.ContainerComponent;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.AbstractFurnaceScreenHandler;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ShulkerBoxScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.world.chunk.WorldChunk;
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

		public Box box() {
			return new Box(minX, minY, minZ, maxX + 1, maxY + 1, maxZ + 1);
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
		lastUsed = pos.toImmutable();
		lastUsedTick = ticks;
	}

	public static void tick(MinecraftClient client) {
		ticks++;
		if (client.world == null || client.player == null) {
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
		if (client.currentScreen instanceof HandledScreen<?> screen) {
			readOpenContainer(client, screen.getScreenHandler());
		}
		if (ticks % 20 == 0) {
			rescan(client.world);
		}
		if (dirty && ticks - dirtySince > 100) {
			flush();
		}
	}

	/** Writes the contents of the open container down, every tick it is open, so taking and putting counts. */
	private static void readOpenContainer(MinecraftClient client, ScreenHandler handler) {
		boolean furnace = handler instanceof AbstractFurnaceScreenHandler;
		if (!(handler instanceof GenericContainerScreenHandler) && !(handler instanceof ShulkerBoxScreenHandler)
				&& !furnace) {
			return;
		}
		ClientWorld world = client.world;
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
				if (slot.inventory instanceof PlayerInventory) {
					continue;
				}
				count(slot.getStack(), items, nested);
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
	private static void countFurnace(ScreenHandler handler, Map<String, Long> items) {
		ItemStack input = handler.getSlot(0).getStack();
		ItemStack output = handler.getSlot(2).getStack();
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
	private static ScreenHandler openedHandler;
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
		ContainerComponent container = stack.get(DataComponentTypes.CONTAINER);
		if (container != null) {
			for (ItemStack inner : container.iterateNonEmpty()) {
				for (int i = 0; i < stack.getCount(); i++) {
					count(inner, into, true);
				}
			}
		}
		BundleContentsComponent bundle = stack.get(DataComponentTypes.BUNDLE_CONTENTS);
		if (bundle != null) {
			for (ItemStack inner : bundle.iterate()) {
				count(inner, into, true);
			}
		}
	}

	// ---- areas ---------------------------------------------------------------------------------

	/** First call remembers a corner, second makes the area from the two. */
	public static Text markCorner(BlockPos pos) {
		if (pendingCorner == null) {
			pendingCorner = pos.toImmutable();
			return Text.translatable("resourceledger.area.first", pos.getX(), pos.getY(), pos.getZ());
		}
		Area area = new Area(dimension(), pendingCorner, pos);
		pendingCorner = null;
		saved.areas.add(area);
		changed();
		return Text.translatable("resourceledger.area.added", area.maxX - area.minX + 1,
				area.maxY - area.minY + 1, area.maxZ - area.minZ + 1);
	}

	/** A cube around a point, {@code radius} blocks each way. */
	public static Text addAround(BlockPos center, int radius) {
		Area area = new Area(dimension(), center.add(-radius, -radius, -radius), center.add(radius, radius, radius));
		saved.areas.add(area);
		pendingCorner = null;
		changed();
		return Text.translatable("resourceledger.area.around", radius);
	}

	/** Forgets the areas of this dimension. What the chests held stays remembered for when they are marked again. */
	public static Text clearAreas() {
		String dimension = dimension();
		saved.areas.removeIf(area -> area.dimension.equals(dimension));
		pendingCorner = null;
		changed();
		return Text.translatable("resourceledger.area.cleared");
	}

	/** Forgets what every chest held, so each has to be opened again. */
	public static void forgetContents() {
		saved.containers.clear();
		changed();
	}

	private static void changed() {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.world != null) {
			rescan(client.world);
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
	private static void rescan(ClientWorld world) {
		String dimension = dimension();
		List<Found> out = new ArrayList<>();
		Set<String> seenKeys = new LinkedHashSet<>();
		for (Area area : saved.areas) {
			if (!area.dimension.equals(dimension)) {
				continue;
			}
			for (int cx = ChunkSectionPos.getSectionCoord(area.minX); cx <= ChunkSectionPos.getSectionCoord(area.maxX); cx++) {
				for (int cz = ChunkSectionPos.getSectionCoord(area.minZ); cz <= ChunkSectionPos.getSectionCoord(area.maxZ); cz++) {
					if (!world.getChunkManager().isChunkLoaded(cx, cz)) {
						continue;
					}
					WorldChunk chunk = world.getChunk(cx, cz);
					for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
						BlockPos pos = entry.getKey();
						if (!area.contains(pos) || !isContainer(entry.getValue())) {
							continue;
						}
						BlockPos canonical = canonical(world, pos);
						String key = key(dimension, canonical);
						if (seenKeys.add(key + "@" + pos.asLong())) {
							out.add(new Found(pos.toImmutable(), canonical, saved.containers.containsKey(key)));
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
	private static void forgetGoneFurnaces(ClientWorld world, String dimension) {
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
			if (!world.getChunkManager().isChunkLoaded(ChunkSectionPos.getSectionCoord(pos.getX()),
					ChunkSectionPos.getSectionCoord(pos.getZ()))) {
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
	private static BlockPos canonical(ClientWorld world, BlockPos pos) {
		BlockState state = world.getBlockState(pos);
		if (state.getBlock() instanceof ChestBlock && state.contains(ChestBlock.CHEST_TYPE)
				&& state.get(ChestBlock.CHEST_TYPE) != ChestType.SINGLE) {
			BlockPos other = pos.offset(ChestBlock.getFacing(state));
			BlockState otherState = world.getBlockState(other);
			if (otherState.getBlock() == state.getBlock()) {
				return other.asLong() < pos.asLong() ? other.toImmutable() : pos.toImmutable();
			}
		}
		return pos.toImmutable();
	}

	// ---- counting ------------------------------------------------------------------------------

	/** Everything in the marked chests of this dimension, plus what is carried if that counts. */
	public static Map<String, Long> stock(MinecraftClient client) {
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
			PlayerInventory inventory = client.player.getInventory();
			for (int i = 0; i < inventory.size(); i++) {
				count(inventory.getStack(i), out, nested);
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
		MinecraftClient client = MinecraftClient.getInstance();
		return client.world == null ? "" : client.world.getRegistryKey().getValue().toString();
	}

	private static String key(String dimension, BlockPos pos) {
		return dimension + "|" + pos.getX() + "," + pos.getY() + "," + pos.getZ();
	}

	/** The server address, or the name of the singleplayer world. */
	private static String currentWorldKey(MinecraftClient client) {
		ServerInfo server = client.getCurrentServerEntry();
		if (server != null && !client.isInSingleplayer()) {
			return "server_" + server.address;
		}
		if (client.getServer() != null) {
			return "world_" + client.getServer().getSaveProperties().getLevelName();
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
