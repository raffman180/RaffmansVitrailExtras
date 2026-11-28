package com.raffman.vitrailextras.mixin;

import com.raffman.vitrailextras.compat.HookGuard;
import com.raffman.vitrailextras.sodium.SodiumAdapter;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Tells {@link SodiumAdapter} when Sodium's chunk renderer is about to be worked on by the mixins
 * that target it, which Mixin says to every mixin of that class before any of their injectors
 * looks for its target. Everything else about this add-on's mixins is as their config file says.
 */
public final class ExtrasMixinPlugin implements IMixinConfigPlugin {

	@Override
	public void onLoad(String mixinPackage) {
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		// Only onto the Vitrail and the Sodium the hooks were written against, read off their class
		// files first: a hook that would not fit is never handed to Mixin to find that out.
		return HookGuard.allows(mixinClassName);
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName,
			IMixinInfo mixinInfo) {
		if (targetClassName != null
				&& SodiumAdapter.TARGET.equals(targetClassName.replace('/', '.'))) {
			SodiumAdapter.before(targetClass);
		}
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName,
			IMixinInfo mixinInfo) {
	}
}
