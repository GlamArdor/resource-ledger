package com.glamardor.resourceledger.mixin;

import net.minecraft.client.gui.screen.ingame.HandledScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Where the inventory picture of a screen sits, to put the crafting list next to it. */
@Mixin(HandledScreen.class)
public interface HandledScreenAccessor {
	@Accessor("x")
	int resourceledger$x();

	@Accessor("y")
	int resourceledger$y();

	@Accessor("backgroundWidth")
	int resourceledger$backgroundWidth();
}
