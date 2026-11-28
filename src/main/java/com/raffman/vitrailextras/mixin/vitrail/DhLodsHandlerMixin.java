package com.raffman.vitrailextras.mixin.vitrail;

import com.raffman.vitrailextras.dh.VitrailHooks;

import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Method;

/**
 * Vitrail's stand-in for Distant Horizons' terrain renderer, on its way out of every call: the
 * opaque half of the terrain is the line of DH's own frame its generic objects are drawn on, and
 * the parameters that call carries are where they are read from.
 */
@Mixin(targets = "dev.vitrail.dh.DhLods$Handler", remap = false)
public abstract class DhLodsHandlerMixin {

	@Inject(method = "invoke", at = @At("RETURN"), require = 0)
	private void rve$objects(CallbackInfoReturnable<Object> callback,
			@Local(argsOnly = true) Method method, @Local(argsOnly = true) Object[] args) {
		VitrailHooks.afterPass(method, args);
	}
}
