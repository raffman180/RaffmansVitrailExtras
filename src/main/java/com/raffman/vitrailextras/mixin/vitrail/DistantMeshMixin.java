package com.raffman.vitrailextras.mixin.vitrail;

import com.raffman.vitrailextras.dh.ObjectTranslation;

import com.mojang.renderpearl.api.vertex.VertexFormat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** Binds the format of Distant Horizons' boxes where a program for them is being built. */
@Mixin(targets = "dev.vitrail.render.DistantMesh", remap = false)
public abstract class DistantMeshMixin {

	@Inject(method = "format", at = @At("HEAD"), cancellable = true, require = 0)
	private static void rve$format(List<String> carried,
			CallbackInfoReturnable<VertexFormat> callback) {
		if (ObjectTranslation.active()) {
			callback.setReturnValue(ObjectTranslation.format(carried));
		}
	}
}
