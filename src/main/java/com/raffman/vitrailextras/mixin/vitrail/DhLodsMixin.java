package com.raffman.vitrailextras.mixin.vitrail;

import com.raffman.vitrailextras.dh.VitrailHooks;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hands Distant Horizons its generic objects back wherever Vitrail hands it its far terrain back:
 * they are drawn from inside the call Vitrail's stand-in receives, so a DH given its renderer back
 * with their switch still held would draw no clouds at all.
 */
@Mixin(targets = "dev.vitrail.dh.DhLods", remap = false)
public abstract class DhLodsMixin {

	@Inject(method = "handBack", at = @At("HEAD"), require = 0)
	private static void rve$handBack(CallbackInfo callback) {
		VitrailHooks.handBack();
	}

	@Inject(method = "restore", at = @At("HEAD"), require = 0)
	private static void rve$restore(CallbackInfo callback) {
		VitrailHooks.handBack();
	}
}
