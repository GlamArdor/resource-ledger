package com.glamardor.resourceledger;

import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

/** Names, the log and the folder, in one place. */
public final class ResourceLedger {
	public static final String MOD_ID = "resourceledger";
	public static final Logger LOGGER = LoggerFactory.getLogger("Resource Ledger");

	private ResourceLedger() {
	}

	/** {@code config/resourceledger}: the lists, the recipe files and what the chests held. */
	public static Path folder() {
		return FabricLoader.getInstance().getConfigDir().resolve(MOD_ID);
	}
}
