package com.glamardor.resourceledger.data;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;

/** The inside of the game jar, where the vanilla recipes and the English names live. */
public final class GameFiles {

	private GameFiles() {
	}

	/** The jar root holding {@code relative}, or null if no root of the game has it. */
	@Nullable
	public static Path rootWith(String relative) {
		ModContainer minecraft = FabricLoader.getInstance().getModContainer("minecraft").orElse(null);
		if (minecraft == null) {
			return null;
		}
		for (Path root : minecraft.getRootPaths()) {
			if (Files.exists(root.resolve(relative))) {
				return root;
			}
		}
		return null;
	}
}
