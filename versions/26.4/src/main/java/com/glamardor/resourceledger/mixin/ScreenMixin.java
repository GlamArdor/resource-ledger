package com.glamardor.resourceledger.mixin;

import com.glamardor.resourceledger.config.ConfigScreenMarker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Leaves the world visible behind this mod's screens – the list, the import and the settings.
 *
 * <p>Strictly for our screens: every other menu in the game, this mod's or anyone else's, keeps the
 * background it always had. Our own screens simply draw no background, but the Cloth Config one is
 * not ours to override, and this is the only way at it.
 *
 * <p>Both injections are optional. This is decoration; on a version where either method is
 * reshaped, the right outcome is "the background is blurred again", not a game that will not start.
 */
@Mixin(Screen.class)
public abstract class ScreenMixin {

	@Inject(method = "extractBlurredBackground",
			at = @At("HEAD"), cancellable = true, require = 0)
	private void resourceledger$noBlur(GuiGraphicsExtractor context, CallbackInfo ci) {
		if (ConfigScreenMarker.isOurs((Screen) (Object) this)) {
			ci.cancel();
		}
	}

	@Inject(method = "extractTransparentBackground",
			at = @At("HEAD"), cancellable = true, require = 0)
	private void resourceledger$noDarkening(GuiGraphicsExtractor context, CallbackInfo ci) {
		if (ConfigScreenMarker.isOurs((Screen) (Object) this)) {
			ci.cancel();
		}
	}
}
