package com.glamardor.resourceledger.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Where the inventory picture of a screen sits, to put the crafting list next to it. */
@Mixin(AbstractContainerScreen.class)
public interface HandledScreenAccessor {
	@Accessor("leftPos")
	int resourceledger$x();

	@Accessor("topPos")
	int resourceledger$y();

	@Accessor("imageWidth")
	int resourceledger$backgroundWidth();
}
