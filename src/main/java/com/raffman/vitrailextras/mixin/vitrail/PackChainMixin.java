package com.raffman.vitrailextras.mixin.vitrail;

import com.raffman.vitrailextras.dh.VitrailHooks;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Once a frame of a pack, straight after Vitrail has settled Distant Horizons' clouds with it:
 * the rest of what DH draws besides its terrain changes hands at the same point.
 */
@Mixin(targets = "dev.vitrail.render.PackChain", remap = false)
public abstract class PackChainMixin {

	@Inject(method = "takeDistantDepth", require = 0,
			at = @At(value = "INVOKE", target = "Ldev/vitrail/dh/DhLods;clouds(Z)V",
					shift = At.Shift.AFTER))
	private static void rve$objects(CallbackInfo callback) {
		VitrailHooks.afterClouds();
	}
}
