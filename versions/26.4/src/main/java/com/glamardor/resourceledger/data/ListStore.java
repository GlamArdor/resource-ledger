package com.glamardor.resourceledger.data;

import com.glamardor.resourceledger.ResourceLedger;
import com.glamardor.resourceledger.config.LedgerConfig;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The saved lists, one text file each in {@code config/resourceledger/lists}.
 *
 * <p>Plain text on purpose, one {@code id amount} per line: a list can be looked at, fixed or
 * shared without the game. Names nothing in the game answered to are kept too, after a {@code ?},
 * so a list imported on the wrong resource pack loses nothing and can be fixed by hand.
 */
public final class ListStore {

	/** A loaded list: what it asks for, and the names that were not understood. */
	public record Loaded(String name, Map<String, Long> items, Map<String, Long> unknown) {
		public boolean isEmpty() {
			return items.isEmpty() && unknown.isEmpty();
		}
	}

	private static Loaded active = new Loaded("", Map.of(), Map.of());
	private static long revision;

	private ListStore() {
	}

	public static Path folder() {
		return ResourceLedger.folder().resolve("lists");
	}

	/** Every saved list, by name, alphabetically. */
	public static List<String> names() {
		List<String> out = new ArrayList<>();
		if (!Files.isDirectory(folder())) {
			return out;
		}
		try (Stream<Path> files = Files.list(folder())) {
			files.map(path -> path.getFileName().toString())
					.filter(name -> name.endsWith(".txt"))
					.map(name -> name.substring(0, name.length() - 4))
					.sorted(String.CASE_INSENSITIVE_ORDER)
					.forEach(out::add);
		} catch (Exception error) {
			ResourceLedger.LOGGER.warn("lists could not be listed", error);
		}
		return out;
	}

	public static Loaded active() {
		return active;
	}

	/** Goes up whenever the active list changes, so whoever caches a plan knows to redo it. */
	public static long revision() {
		return revision;
	}

	/** Opens the list the settings name, or the first one there is. */
	public static void loadActive() {
		LedgerConfig config = LedgerConfig.get();
		List<String> names = names();
		String name = config.activeList;
		if (!names.contains(name)) {
			name = names.isEmpty() ? "" : names.get(0);
		}
		select(name);
	}

	public static void select(String name) {
		active = name.isEmpty() ? new Loaded("", Map.of(), Map.of()) : read(name);
		revision++;
		LedgerConfig config = LedgerConfig.get();
		if (!name.equals(config.activeList)) {
			config.activeList = name;
			LedgerConfig.save();
		}
	}

	/** The next saved list after the active one, round and round. */
	public static void selectNext(int step) {
		List<String> names = names();
		if (names.isEmpty()) {
			select("");
			return;
		}
		int at = names.indexOf(active.name());
		int next = Math.floorMod(at + step, names.size());
		select(names.get(next));
	}

	/** Saves a list under a name not yet taken and makes it the active one. */
	public static String save(String wanted, Map<String, Long> items, Map<String, Long> unknown) {
		String base = clean(wanted);
		if (base.isEmpty()) {
			base = "list";
		}
		String name = base;
		List<String> taken = names();
		for (int n = 2; taken.contains(name); n++) {
			name = base + " (" + n + ")";
		}
		StringBuilder out = new StringBuilder();
		items.forEach((id, count) -> out.append(id).append(' ').append(count).append('\n'));
		unknown.forEach((label, count) -> out.append("? ").append(label).append(" = ").append(count).append('\n'));
		try {
			Files.createDirectories(folder());
			Files.writeString(folder().resolve(name + ".txt"), out.toString(), StandardCharsets.UTF_8);
		} catch (Exception error) {
			ResourceLedger.LOGGER.warn("list {} could not be saved", name, error);
		}
		select(name);
		return name;
	}

	public static void delete(String name) {
		try {
			Files.deleteIfExists(folder().resolve(name + ".txt"));
		} catch (Exception error) {
			ResourceLedger.LOGGER.warn("list {} could not be deleted", name, error);
		}
		if (name.equals(active.name())) {
			LedgerConfig.get().activeList = "";
			loadActive();
		}
	}

	private static Loaded read(String name) {
		Map<String, Long> items = new LinkedHashMap<>();
		Map<String, Long> unknown = new LinkedHashMap<>();
		try {
			for (String line : Files.readAllLines(folder().resolve(name + ".txt"), StandardCharsets.UTF_8)) {
				String trimmed = line.strip();
				if (trimmed.isEmpty() || trimmed.startsWith("//")) {
					continue;
				}
				try {
					if (trimmed.startsWith("?")) {
						int at = trimmed.lastIndexOf('=');
						unknown.merge(trimmed.substring(1, at).strip(), Long.parseLong(trimmed.substring(at + 1).strip()), Long::sum);
					} else {
						int at = trimmed.lastIndexOf(' ');
						items.merge(trimmed.substring(0, at).strip(), Long.parseLong(trimmed.substring(at + 1).strip()), Long::sum);
					}
				} catch (RuntimeException ignored) {
					// A line broken by hand is skipped rather than taking the list with it.
				}
			}
		} catch (Exception error) {
			ResourceLedger.LOGGER.warn("list {} could not be read", name, error);
		}
		return new Loaded(name, items, unknown);
	}

	/** A name that is also a file name on every system. */
	private static String clean(String name) {
		return name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").strip();
	}
}
