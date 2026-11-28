package com.raffman.vitrailextras.mixin.vitrail;

import com.raffman.vitrailextras.sodium.SodiumCompat;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps track of whether the pipeline Sodium's chunk renderer last bound is one of a pack's
 * programs rather than Sodium's own shader. Every chunk pass reaches {@code bind} before it draws
 * a region, so the answer stands for the regions of the pass being drawn.
 */
@Mixin(targets = "dev.vitrail.render.TerrainDraw", remap = false)
public abstract class TerrainDrawMixin {

	@Inject(method = "bind", at = @At("HEAD"), require = 0)
	private static void rve$unbound(CallbackInfo callback) {
		SodiumCompat.packBound(false);
	}

	@Inject(method = "bind", require = 0,
			at = @At(value = "INVOKE",
					target = "Ldev/vitrail/render/TerrainProgram;"
							+ "bind(Lcom/mojang/renderpearl/api/commands/RenderPass;)V"))
	private static void rve$bound(CallbackInfo callback) {
		SodiumCompat.packBound(true);
	}
}
