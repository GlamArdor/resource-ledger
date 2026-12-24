package com.glamardor.resourceledger.config;

/** Where on the screen the list sits while playing. */
public enum HudCorner {
	TOP_LEFT,
	TOP_RIGHT,
	MIDDLE_LEFT,
	MIDDLE_RIGHT;

	public String translationKey() {
		return "resourceledger.corner." + name().toLowerCase(java.util.Locale.ROOT);
	}

	public boolean right() {
		return this == TOP_RIGHT || this == MIDDLE_RIGHT;
	}

	public boolean middle() {
		return this == MIDDLE_LEFT || this == MIDDLE_RIGHT;
	}

	public HudCorner next() {
		return values()[(ordinal() + 1) % values().length];
	}
}
