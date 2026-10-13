package com.glamardor.resourceledger.data;

import com.glamardor.resourceledger.ResourceLedger;
import com.glamardor.resourceledger.core.RecipeSet;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.resource.language.I18n;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.jetbrains.annotations.Nullable;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Between the names people and Litematica write and the ids the planner works with.
 *
 * <p>A material list names things the way the game showed them when it was written: in the game's
 * language, through whatever resource pack was loaded. So the names are looked up in the current
 * language – resource pack renames included, which is how a server's «Прутья» is found – and in
 * English as well, for lists exported before the language was switched.
 */
public final class ItemNames {

	private static final Map<String, String> BY_NAME = new HashMap<>();
	private static String builtFor = "";
	@Nullable
	private static Map<String, String> english;

	private ItemNames() {
	}

	/** The id an entry names, or null if nothing in the game is called that. */
	@Nullable
	public static String resolve(String name) {
		String trimmed = name.strip();
		if (trimmed.isEmpty()) {
			return null;
		}
		Identifier id = Identifier.tryParse(trimmed.toLowerCase(Locale.ROOT));
		if (id != null && trimmed.indexOf(' ') < 0 && Registries.ITEM.containsId(id)) {
			return id.toString();
		}
		ensureIndex();
		return BY_NAME.get(normal(trimmed));
	}

	private static void ensureIndex() {
		String language = MinecraftClient.getInstance().getLanguageManager().getLanguage();
		// The names of the current language change with a resource pack as well as with the
		// language, so a sample name is part of the key.
		String key = language + "|" + Items.STONE.getName().getString() + "|" + Items.OAK_PLANKS.getName().getString();
		if (key.equals(builtFor) && !BY_NAME.isEmpty()) {
			return;
		}
		builtFor = key;
		BY_NAME.clear();
		Map<String, String> en = english();
		for (Item item : Registries.ITEM) {
			String id = Registries.ITEM.getId(item).toString();
			String path = Registries.ITEM.getId(item).getPath();
			// Current names win over English ones and over plain ids, so an English word that happens
			// to be a Russian item's name somewhere does not hijack it.
			BY_NAME.putIfAbsent(normal(item.getName().getString()), id);
			BY_NAME.putIfAbsent(normal(new ItemStack(item).getName().getString()), id);
			String englishName = en.get(item.getTranslationKey());
			if (englishName != null) {
				BY_NAME.putIfAbsent(normal(englishName), id);
			}
			BY_NAME.putIfAbsent(normal(path.replace('_', ' ')), id);
		}
	}

	private static Map<String, String> english() {
		if (english != null) {
			return english;
		}
		Map<String, String> out = new HashMap<>();
		String relative = "assets/minecraft/lang/en_us.json";
		Path root = GameFiles.rootWith(relative);
		if (root != null) {
			try (Reader reader = Files.newBufferedReader(root.resolve(relative), StandardCharsets.UTF_8)) {
				JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
				for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
					if (entry.getValue().isJsonPrimitive()) {
						out.put(entry.getKey(), entry.getValue().getAsString());
					}
				}
			} catch (Exception error) {
				ResourceLedger.LOGGER.warn("English item names could not be read", error);
			}
		}
		english = out;
		return out;
	}

	public static String normal(String name) {
		return name.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("\\s+", " ").strip();
	}

	// ---- showing things -------------------------------------------------------------------------

	/** What to call something on screen: an item, a group of them, or something only a recipe file knows. */
	public static Text display(String id, @Nullable RecipeSet set) {
		if (set != null && set.nameOf(id) != null) {
			return Text.literal(set.nameOf(id));
		}
		if (RecipeSet.isGroup(id)) {
			String key = "resourceledger.group." + id.substring(1).replace(':', '.').replace('/', '.');
			if (I18n.hasTranslation(key)) {
				return Text.translatable(key);
			}
			String first = firstMember(id, set);
			Text name = first == null ? Text.literal(id) : display(first, set);
			return id.startsWith("#ledger:made_from/")
					? Text.translatable("resourceledger.group.made_from", name)
					: Text.translatable("resourceledger.group.any", name);
		}
		Identifier identifier = Identifier.tryParse(id);
		if (identifier != null && Registries.ITEM.containsId(identifier)) {
			return Registries.ITEM.get(identifier).getName();
		}
		return Text.literal(id);
	}

	/** The picture next to a name. */
	public static ItemStack icon(String id, @Nullable RecipeSet set) {
		if (set != null && set.iconOf(id) != null) {
			return icon(set.iconOf(id), null);
		}
		if (RecipeSet.isGroup(id)) {
			String first = firstMember(id, set);
			return first == null ? new ItemStack(Items.CHEST) : icon(first, set);
		}
		Identifier identifier = Identifier.tryParse(id);
		if (identifier != null && Registries.ITEM.containsId(identifier)) {
			return new ItemStack(Registries.ITEM.get(identifier));
		}
		return new ItemStack(Items.PAPER);
	}

	/** How many fit in a stack, for "n stacks + m". Groups and unknown things count as 64. */
	public static int stackSize(String id) {
		Identifier identifier = Identifier.tryParse(id);
		if (identifier != null && !RecipeSet.isGroup(id) && Registries.ITEM.containsId(identifier)) {
			return Math.max(1, Registries.ITEM.get(identifier).getMaxCount());
		}
		return 64;
	}

	@Nullable
	private static String firstMember(String group, @Nullable RecipeSet set) {
		if (set == null) {
			return null;
		}
		List<String> members = set.members(group);
		return members.isEmpty() ? null : members.get(0);
	}

	/** The id of an item, for counting what lies in a chest. */
	public static String idOf(ItemStack stack) {
		return Objects.toString(Registries.ITEM.getId(stack.getItem()));
	}
}
