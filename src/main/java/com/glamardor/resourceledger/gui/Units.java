package com.glamardor.resourceledger.gui;

import net.minecraft.text.Text;

/** Captions for slider values, shared by both settings screens. */
final class Units {

	private Units() {
	}

	static Text lines(int value) {
		return Text.translatable("resourceledger.unit.lines", value);
	}

	static Text blocks(int value) {
		return Text.translatable("resourceledger.unit.blocks", value);
	}

	static Text percent(int value) {
		return Text.translatable("resourceledger.unit.percent", value);
	}
}
