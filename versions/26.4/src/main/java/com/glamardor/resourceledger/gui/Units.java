package com.glamardor.resourceledger.gui;

import net.minecraft.network.chat.Component;

/** Captions for slider values, shared by both settings screens. */
final class Units {

	private Units() {
	}

	static Component lines(int value) {
		return Component.translatable("resourceledger.unit.lines", value);
	}

	static Component blocks(int value) {
		return Component.translatable("resourceledger.unit.blocks", value);
	}

	static Component percent(int value) {
		return Component.translatable("resourceledger.unit.percent", value);
	}
}
