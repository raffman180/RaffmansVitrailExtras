package com.raffman.vitrailextras.mixin.vitrail;

import com.raffman.vitrailextras.dh.VitrailHooks;

import dev.vitrail.pack.source.OpenedPack;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The far terrain's draw, at the five points the boxes Distant Horizons draws besides its terrain
 * need a word in: where the pack is read, where a frame ends, where the depth image is served and
 * emptied, and where the device goes.
 */
@Mixin(targets = "dev.vitrail.render.DistantDraw", remap = false)
public abstract class DistantDrawMixin {

	/**
	 * Before the first count of the halves the pack serves, which is the one point of {@code read}
	 * where the terrain's programs are all in the table and none of what follows has run: the
	 * boxes' program goes in beside them, and a far terrain Vitrail then hands back whole takes it
	 * out again with the rest. Still ahead of the flag that lets a frame look at the table.
	 */
	@Inject(method = "read", require = 0,
			at = @At(value = "INVOKE", target = "Ldev/vitrail/render/DistantDraw;served(Z)J",
					ordinal = 0))
	private void rve$readObjects(CallbackInfo callback,
			@Local(argsOnly = true) OpenedPack shared) {
		VitrailHooks.onRead(this, shared);
	}

	@Inject(method = "rotate", at = @At("HEAD"), require = 0)
	private void rve$rotate(CallbackInfo callback) {
		VitrailHooks.onRotate();
	}

	@ModifyReturnValue(method = "served()Lcom/mojang/renderpearl/api/textures/GpuTextureView;",
			at = @At("RETURN"), require = 0)
	private GpuTextureView rve$served(GpuTextureView served) {
		return VitrailHooks.served(this, served);
	}

	/**
	 * The second reading of the flag in {@code record}, which is the one that decides whether the
	 * pass about to be recorded empties the depth image first. The first reading is the water
	 * half asking whether an opaque half of the TERRAIN is this engine's, and stays as it is.
	 */
	@ModifyExpressionValue(method = "record", require = 0,
			at = @At(value = "FIELD", target = "Ldev/vitrail/render/DistantDraw;drew:Z",
					opcode = Opcodes.GETFIELD, ordinal = 1))
	private boolean rve$drew(boolean drew) {
		return VitrailHooks.drew(this, drew);
	}

	@Inject(method = "close", at = @At("HEAD"), require = 0)
	private static void rve$close(CallbackInfo callback) {
		VitrailHooks.onClose();
	}
}
