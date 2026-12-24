package com.glamardor.resourceledger.gui;

import com.glamardor.resourceledger.Ledger;
import com.glamardor.resourceledger.ResourceLedger;
import com.glamardor.resourceledger.config.ConfigScreenMarker;
import com.glamardor.resourceledger.config.LedgerConfig;
import com.glamardor.resourceledger.core.ListText;
import com.glamardor.resourceledger.data.ItemNames;
import com.glamardor.resourceledger.data.ListStore;
import com.glamardor.resourceledger.data.Litematica;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.system.MemoryUtil;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * Getting a list in: pasted, typed, from a file, or straight out of Litematica.
 *
 * <p>Everything goes through the text box, so whatever came in can be looked at and corrected
 * before it is saved – except Litematica's own list, which already knows its items and needs no
 * names matched.
 */
public class ImportScreen extends Screen {

	private final Screen parent;
	private MultiLineEditBox box;
	private EditBox nameField;
	private String text = "";
	private String name = "";
	private Component status = Component.empty();
	private int statusColor = 0xFFB0B0B0;

	public ImportScreen(Screen parent) {
		super(Component.translatable("resourceledger.import.title"));
		this.parent = parent;
		ConfigScreenMarker.mark(this);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
	}

	@Override
	protected void init() {
		int center = this.width / 2;
		int left = center - 180;

		nameField = new EditBox(this.font, left + 90, 22, 180, 18, Component.translatable("resourceledger.import.name"));
		nameField.setMaxLength(80);
		nameField.setValue(name.isEmpty() ? defaultName() : name);
		nameField.setResponder(value -> name = value);
		addRenderableWidget(nameField);

		Button countBy = Button.builder(countByLabel(), button -> {
			LedgerConfig config = LedgerConfig.get();
			config.importMissing = !config.importMissing;
			LedgerConfig.save();
			button.setMessage(countByLabel());
			preview();
		}).bounds(left + 273, 21, 87, 20).build();
		countBy.setTooltip(Tooltip.create(Component.translatable("resourceledger.import.count_by.tooltip")));
		addRenderableWidget(countBy);

		box = MultiLineEditBox.builder()
				.setX(left).setY(46)
				.setPlaceholder(Component.translatable("resourceledger.import.placeholder").withStyle(ChatFormatting.DARK_GRAY))
				.build(this.font, 360, Math.max(60, this.height - 46 - 84), Component.translatable("resourceledger.import.title"));
		box.setCharacterLimit(1_000_000);
		box.setValue(text);
		box.setValueListener(value -> {
			text = value;
			preview();
		});
		addRenderableWidget(box);

		int row = this.height - 54;
		addRenderableWidget(Button.builder(Component.translatable("resourceledger.import.clipboard"), button -> {
			box.setValue(this.minecraft.keyboardHandler.getClipboard());
			preview();
		}).bounds(left, row, 88, 20).build());
		addRenderableWidget(Button.builder(Component.translatable("resourceledger.import.file"), button -> chooseFile())
				.bounds(left + 91, row, 88, 20).build());
		Button latest = Button.builder(Component.translatable("resourceledger.import.latest"), button -> {
			Path path = Litematica.latestExport();
			if (path != null) {
				readFile(path);
			}
		}).bounds(left + 182, row, 88, 20).build();
		Path export = Litematica.latestExport();
		latest.active = export != null;
		latest.setTooltip(Tooltip.create(export != null
				? Component.translatable("resourceledger.import.latest.tooltip", export.getFileName().toString())
				: Component.translatable("resourceledger.import.latest.none")));
		addRenderableWidget(latest);
		Button litematica = Button.builder(Component.translatable("resourceledger.import.litematica"),
				button -> fromLitematica()).bounds(left + 273, row, 87, 20).build();
		litematica.active = Litematica.present();
		litematica.setTooltip(Tooltip.create(Component.translatable(Litematica.present()
				? "resourceledger.import.litematica.tooltip" : "resourceledger.import.litematica.missing")));
		addRenderableWidget(litematica);

		int bottom = this.height - 28;
		addRenderableWidget(Button.builder(Component.translatable("resourceledger.import.save"), button -> save())
				.bounds(left, bottom, 178, 20).build());
		addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> onClose())
				.bounds(left + 182, bottom, 178, 20).build());
		preview();
	}

	private static Component countByLabel() {
		return Component.translatable(LedgerConfig.get().importMissing
				? "resourceledger.import.count_by.missing" : "resourceledger.import.count_by.total");
	}

	private static String defaultName() {
		return "list " + LocalDate.now();
	}

	/** Shows how many lines were understood, before anything is saved. */
	private void preview() {
		List<ListText.Entry> entries = ListText.parse(text, LedgerConfig.get().importMissing);
		if (entries.isEmpty()) {
			status = Component.translatable("resourceledger.import.nothing");
			statusColor = 0xFFB0B0B0;
			return;
		}
		int known = 0;
		String firstUnknown = null;
		for (ListText.Entry entry : entries) {
			if (ItemNames.resolve(entry.name()) != null) {
				known++;
			} else if (firstUnknown == null) {
				firstUnknown = entry.name();
			}
		}
		int unknown = entries.size() - known;
		status = unknown == 0
				? Component.translatable("resourceledger.import.found", known)
				: Component.translatable("resourceledger.import.found_unknown", known, unknown, firstUnknown);
		statusColor = unknown == 0 ? 0xFF6FE07A : 0xFFFFC060;
	}

	private void save() {
		List<ListText.Entry> entries = ListText.parse(text, LedgerConfig.get().importMissing);
		if (entries.isEmpty()) {
			return;
		}
		Map<String, Long> items = new LinkedHashMap<>();
		Map<String, Long> unknown = new LinkedHashMap<>();
		for (ListText.Entry entry : entries) {
			String id = ItemNames.resolve(entry.name());
			if (id != null) {
				items.merge(id, entry.count(), Long::sum);
			} else {
				unknown.merge(entry.name(), entry.count(), Long::sum);
			}
		}
		ListStore.save(nameField.getValue(), items, unknown);
		Ledger.invalidate();
		onClose();
	}

	private void fromLitematica() {
		Litematica.Result result = Litematica.read(LedgerConfig.get().importMissing);
		if (result.problem() != null) {
			status = result.problem();
			statusColor = 0xFFFF6A5A;
			return;
		}
		String listName = result.name() == null || result.name().isBlank() ? nameField.getValue() : result.name();
		ListStore.save(listName, result.list(), Map.of());
		Ledger.invalidate();
		onClose();
	}

	/** The callback the picker answers through; held so it is not collected before the answer comes. */
	@org.jetbrains.annotations.Nullable
	private static SDL_DialogFileCallback pickerCallback;

	/**
	 * The system's own file picker. From 26.1 the game runs on SDL, which has one: it opens
	 * without blocking and answers through the callback, possibly from another thread.
	 */
	private void chooseFile() {
		Minecraft client = this.minecraft;
		Path start = Litematica.latestExport();
		String from = start != null ? start.getParent().toString() + java.io.File.separator
				: net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().toString() + java.io.File.separator;
		if (pickerCallback != null) {
			return;
		}
		try {
			pickerCallback = SDL_DialogFileCallback.create((userdata, filelist, filter) -> {
				String picked = null;
				if (filelist != 0L) {
					long first = MemoryUtil.memGetAddress(filelist);
					if (first != 0L) {
						picked = MemoryUtil.memUTF8(first);
					}
				}
				SDL_DialogFileCallback done = pickerCallback;
				pickerCallback = null;
				String chosen = picked;
				client.execute(() -> {
					if (done != null) {
						done.free();
					}
					if (chosen != null) {
						readFile(Path.of(chosen));
					}
				});
			});
			SDLDialog.SDL_ShowOpenFileDialog(pickerCallback, 0L, client.getWindow().handle(), null, from, false);
		} catch (Throwable error) {
			pickerCallback = null;
			ResourceLedger.LOGGER.warn("the file picker could not be opened", error);
		}
	}

	private void readFile(Path path) {
		try {
			String content = Files.readString(path, StandardCharsets.UTF_8);
			if (!content.isEmpty() && content.charAt(0) == 0xFEFF) {
				content = content.substring(1);
			}
			box.setValue(content);
			text = content;
			String file = path.getFileName().toString();
			int dot = file.lastIndexOf('.');
			nameField.setValue(dot > 0 ? file.substring(0, dot) : file);
			preview();
		} catch (Exception error) {
			status = Component.translatable("resourceledger.import.unreadable", path.getFileName().toString());
			statusColor = 0xFFFF6A5A;
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
		super.extractRenderState(context, mouseX, mouseY, delta);
		context.centeredText(this.font, this.title, this.width / 2, 8, 0xFFFFFFFF);
		context.text(this.font, Component.translatable("resourceledger.import.name"),
				this.width / 2 - 180, 27, 0xFFE0E0E0);
		context.centeredText(this.font, status, this.width / 2, this.height - 68, statusColor);
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(parent);
	}

	@Nullable
	public String text() {
		return text;
	}
}
