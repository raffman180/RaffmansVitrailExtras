package com.raffman.vitrailextras.mixin.vitrail;

import com.raffman.vitrailextras.dh.ObjectTranslation;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Hands the far terrain's translation the head of Distant Horizons' boxes while one of their
 * programs is being translated: which elements a stage reads, which it declares, and the GLSL
 * that makes a pack's names out of them. Outside that one call each hook is one comparison.
 */
@Mixin(targets = "dev.vitrail.glsl.DistantVertex", remap = false)
public abstract class DistantVertexMixin {

	@Inject(method = "reads", at = @At("HEAD"), cancellable = true, require = 0)
	private static void rve$reads(Set<String> used, Map<String, String> synthesized,
			CallbackInfoReturnable<Set<String>> callback) {
		if (ObjectTranslation.active()) {
			callback.setReturnValue(ObjectTranslation.reads(used, synthesized));
		}
	}

	@Inject(method = "carried", at = @At("HEAD"), cancellable = true, require = 0)
	private static void rve$carried(Set<String> reads,
			CallbackInfoReturnable<List<String>> callback) {
		if (ObjectTranslation.active()) {
			callback.setReturnValue(ObjectTranslation.carried(reads));
		}
	}

	@Inject(method = "prologue", at = @At("HEAD"), cancellable = true, require = 0)
	private static void rve$prologue(List<String> carried, Set<String> used,
			Map<String, String> synthesized, CallbackInfoReturnable<List<String>> callback) {
		if (ObjectTranslation.active()) {
			callback.setReturnValue(ObjectTranslation.prologue(carried, used, synthesized));
		}
	}
}
