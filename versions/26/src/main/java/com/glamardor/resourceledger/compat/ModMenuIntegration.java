package com.glamardor.resourceledger.compat;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/** Puts the settings button on our entry in the Mod Menu list. */
public class ModMenuIntegration implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return parent -> com.glamardor.resourceledger.gui.ConfigScreenFactory.create(parent);
	}
}
