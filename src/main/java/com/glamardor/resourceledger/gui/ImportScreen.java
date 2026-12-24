package com.glamardor.resourceledger.gui;

import com.glamardor.resourceledger.Ledger;
import com.glamardor.resourceledger.ResourceLedger;
import com.glamardor.resourceledger.config.ConfigScreenMarker;
import com.glamardor.resourceledger.config.LedgerConfig;
import com.glamardor.resourceledger.core.ListText;
import com.glamardor.resourceledger.data.ItemNames;
import com.glamardor.resourceledger.data.ListStore;
import com.glamardor.resourceledger.data.Litematica;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.EditBoxWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.screen.ScreenTexts;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Getting a list in: pasted, typed, from a file, or straight out of Litematica.
 *
 * <p>Everything goes through the text box, so whatever came in can be looked at and corrected
 * before it is saved – except Litematica's own list, which already knows its items and needs no
 * names matched.
 */
public class ImportScreen extends Screen {

	private final Screen parent;
	private EditBoxWidget box;
	private TextFieldWidget nameField;
	private String text = "";
	private String name = "";
	private Text status = Text.empty();
	private int statusColor = 0xFFB0B0B0;

	public ImportScreen(Screen parent) {
		super(Text.translatable("resourceledger.import.title"));
		this.parent = parent;
		ConfigScreenMarker.mark(this);
	}

	@Override
	public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
	}

	@Override
	protected void init() {
		int center = this.width / 2;
		int left = center - 180;

		nameField = new TextFieldWidget(this.textRenderer, left + 90, 22, 180, 18, Text.translatable("resourceledger.import.name"));
		nameField.setMaxLength(80);
		nameField.setText(name.isEmpty() ? defaultName() : name);
		nameField.setChangedListener(value -> name = value);
		addDrawableChild(nameField);

		ButtonWidget countBy = ButtonWidget.builder(countByLabel(), button -> {
			LedgerConfig config = LedgerConfig.get();
			config.importMissing = !config.importMissing;
			LedgerConfig.save();
			button.setMessage(countByLabel());
			preview();
		}).dimensions(left + 273, 21, 87, 20).build();
		countBy.setTooltip(Tooltip.of(Text.translatable("resourceledger.import.count_by.tooltip")));
		addDrawableChild(countBy);

		box = EditBoxWidget.builder()
				.x(left).y(46)
				.placeholder(Text.translatable("resourceledger.import.placeholder").formatted(Formatting.DARK_GRAY))
				.build(this.textRenderer, 360, Math.max(60, this.height - 46 - 84), Text.translatable("resourceledger.import.title"));
		box.setMaxLength(1_000_000);
		box.setText(text);
		box.setChangeListener(value -> {
			text = value;
			preview();
		});
		addDrawableChild(box);

		int row = this.height - 54;
		addDrawableChild(ButtonWidget.builder(Text.translatable("resourceledger.import.clipboard"), button -> {
			box.setText(this.client.keyboard.getClipboard());
			preview();
		}).dimensions(left, row, 88, 20).build());
		addDrawableChild(ButtonWidget.builder(Text.translatable("resourceledger.import.file"), button -> chooseFile())
				.dimensions(left + 91, row, 88, 20).build());
		ButtonWidget latest = ButtonWidget.builder(Text.translatable("resourceledger.import.latest"), button -> {
			Path path = Litematica.latestExport();
			if (path != null) {
				readFile(path);
			}
		}).dimensions(left + 182, row, 88, 20).build();
		Path export = Litematica.latestExport();
		latest.active = export != null;
		latest.setTooltip(Tooltip.of(export != null
				? Text.translatable("resourceledger.import.latest.tooltip", export.getFileName().toString())
				: Text.translatable("resourceledger.import.latest.none")));
		addDrawableChild(latest);
		ButtonWidget litematica = ButtonWidget.builder(Text.translatable("resourceledger.import.litematica"),
				button -> fromLitematica()).dimensions(left + 273, row, 87, 20).build();
		litematica.active = Litematica.present();
		litematica.setTooltip(Tooltip.of(Text.translatable(Litematica.present()
				? "resourceledger.import.litematica.tooltip" : "resourceledger.import.litematica.missing")));
		addDrawableChild(litematica);

		int bottom = this.height - 28;
		addDrawableChild(ButtonWidget.builder(Text.translatable("resourceledger.import.save"), button -> save())
				.dimensions(left, bottom, 178, 20).build());
		addDrawableChild(ButtonWidget.builder(ScreenTexts.CANCEL, button -> close())
				.dimensions(left + 182, bottom, 178, 20).build());
		preview();
	}

	private static Text countByLabel() {
		return Text.translatable(LedgerConfig.get().importMissing
				? "resourceledger.import.count_by.missing" : "resourceledger.import.count_by.total");
	}

	private static String defaultName() {
		return "list " + LocalDate.now();
	}

	/** Shows how many lines were understood, before anything is saved. */
	private void preview() {
		List<ListText.Entry> entries = ListText.parse(text, LedgerConfig.get().importMissing);
		if (entries.isEmpty()) {
			status = Text.translatable("resourceledger.import.nothing");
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
				? Text.translatable("resourceledger.import.found", known)
				: Text.translatable("resourceledger.import.found_unknown", known, unknown, firstUnknown);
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
		ListStore.save(nameField.getText(), items, unknown);
		Ledger.invalidate();
		close();
	}

	private void fromLitematica() {
		Litematica.Result result = Litematica.read(LedgerConfig.get().importMissing);
		if (result.problem() != null) {
			status = result.problem();
			statusColor = 0xFFFF6A5A;
			return;
		}
		String listName = result.name() == null || result.name().isBlank() ? nameField.getText() : result.name();
		ListStore.save(listName, result.list(), Map.of());
		Ledger.invalidate();
		close();
	}

	/** The system's own file picker, off the render thread so the game keeps drawing behind it. */
	private void chooseFile() {
		MinecraftClient client = this.client;
		Path start = Litematica.latestExport();
		String from = start != null ? start.getParent().toString() + java.io.File.separator
				: net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().toString() + java.io.File.separator;
		Thread thread = new Thread(() -> {
			String picked = null;
			try {
				picked = TinyFileDialogs.tinyfd_openFileDialog(
						Text.translatable("resourceledger.import.file").getString(), from, null, null, false);
			} catch (Throwable error) {
				ResourceLedger.LOGGER.warn("the file picker could not be opened", error);
			}
			if (picked != null) {
				Path path = Path.of(picked);
				client.execute(() -> readFile(path));
			}
		}, "Resource Ledger file picker");
		thread.setDaemon(true);
		thread.start();
	}

	private void readFile(Path path) {
		try {
			String content = Files.readString(path, StandardCharsets.UTF_8);
			if (!content.isEmpty() && content.charAt(0) == 0xFEFF) {
				content = content.substring(1);
			}
			box.setText(content);
			text = content;
			String file = path.getFileName().toString();
			int dot = file.lastIndexOf('.');
			nameField.setText(dot > 0 ? file.substring(0, dot) : file);
			preview();
		} catch (Exception error) {
			status = Text.translatable("resourceledger.import.unreadable", path.getFileName().toString());
			statusColor = 0xFFFF6A5A;
		}
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		super.render(context, mouseX, mouseY, delta);
		context.drawCenteredTextWithShadow(this.textRenderer, this.title, this.width / 2, 8, 0xFFFFFFFF);
		context.drawTextWithShadow(this.textRenderer, Text.translatable("resourceledger.import.name"),
				this.width / 2 - 180, 27, 0xFFE0E0E0);
		context.drawCenteredTextWithShadow(this.textRenderer, status, this.width / 2, this.height - 68, statusColor);
	}

	@Override
	public void close() {
		this.client.setScreen(parent);
	}

	@Nullable
	public String text() {
		return text;
	}
}
