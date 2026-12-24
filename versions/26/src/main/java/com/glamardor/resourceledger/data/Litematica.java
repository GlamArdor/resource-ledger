package com.glamardor.resourceledger.data;

import com.glamardor.resourceledger.ResourceLedger;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Takes a material list straight out of Litematica, when it is installed.
 *
 * <p>Through reflection, by name: Litematica keeps its own class and method names in the released
 * jar, so this needs no dependency, works with whatever version the player has, and is simply
 * unavailable when Litematica is not there.
 */
public final class Litematica {

	public record Result(@Nullable String name, Map<String, Long> list, @Nullable Component problem) {
	}

	private Litematica() {
	}

	public static boolean present() {
		return FabricLoader.getInstance().isModLoaded("litematica");
	}

	/**
	 * The material list Litematica has open, or failing that the one of the selected placement.
	 * Litematica works a placement's list out in the background the first time it is asked, so
	 * that case can come back empty with a request to try again in a moment.
	 *
	 * <p>{@code missing} takes what is not yet placed instead of the whole build.
	 */
	public static Result read(boolean missing) {
		if (!present()) {
			return failure("resourceledger.import.litematica.missing");
		}
		try {
			Class<?> dataManager = Class.forName("fi.dy.masa.litematica.data.DataManager");
			Object list = dataManager.getMethod("getMaterialList").invoke(null);
			if (list == null) {
				Object manager = dataManager.getMethod("getSchematicPlacementManager").invoke(null);
				Object placement = manager == null ? null
						: manager.getClass().getMethod("getSelectedSchematicPlacement").invoke(manager);
				if (placement == null) {
					return failure("resourceledger.import.litematica.nothing");
				}
				list = placement.getClass().getMethod("getMaterialList").invoke(placement);
			}
			if (list == null) {
				return failure("resourceledger.import.litematica.nothing");
			}
			List<?> entries = (List<?>) call(list, "getMaterialsAll");
			if (entries == null || entries.isEmpty()) {
				Method recreate = find(list.getClass(), "reCreateMaterialList");
				if (recreate != null) {
					recreate.invoke(list);
				}
				return failure("resourceledger.import.litematica.counting");
			}
			Map<String, Long> out = new LinkedHashMap<>();
			for (Object entry : entries) {
				ItemStack stack = (ItemStack) call(entry, "getStack");
				Object count = call(entry, missing ? "getCountMissing" : "getCountTotal");
				if (stack == null || stack.isEmpty() || !(count instanceof Number number) || number.longValue() <= 0) {
					continue;
				}
				out.merge(ItemNames.idOf(stack), number.longValue(), Long::sum);
			}
			if (out.isEmpty() && missing) {
				return failure("resourceledger.import.litematica.complete");
			}
			Object name = call(list, "getName");
			return new Result(name == null ? null : name.toString(), out, null);
		} catch (Throwable error) {
			ResourceLedger.LOGGER.warn("Litematica's material list could not be read", error);
			return failure("resourceledger.import.litematica.failed");
		}
	}

	/** The newest list Litematica exported to a file, if there is one. */
	@Nullable
	public static Path latestExport() {
		Path folder = FabricLoader.getInstance().getConfigDir().resolve("litematica");
		if (!Files.isDirectory(folder)) {
			return null;
		}
		try (Stream<Path> files = Files.list(folder)) {
			return files.filter(path -> {
						String name = path.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
						return name.startsWith("material_list") && (name.endsWith(".txt") || name.endsWith(".csv"));
					})
					.max(Comparator.comparingLong(path -> {
						try {
							return Files.getLastModifiedTime(path).toMillis();
						} catch (Exception error) {
							return 0L;
						}
					}))
					.orElse(null);
		} catch (Exception error) {
			return null;
		}
	}

	private static Result failure(String key) {
		return new Result(null, Map.of(), Component.translatable(key));
	}

	@Nullable
	private static Object call(Object target, String name) throws ReflectiveOperationException {
		Method method = find(target.getClass(), name);
		return method == null ? null : method.invoke(target);
	}

	@Nullable
	private static Method find(Class<?> type, String name) {
		for (Class<?> at = type; at != null; at = at.getSuperclass()) {
			try {
				Method method = at.getDeclaredMethod(name);
				method.setAccessible(true);
				return method;
			} catch (NoSuchMethodException ignored) {
			}
		}
		try {
			return type.getMethod(name);
		} catch (NoSuchMethodException error) {
			return null;
		}
	}
}
