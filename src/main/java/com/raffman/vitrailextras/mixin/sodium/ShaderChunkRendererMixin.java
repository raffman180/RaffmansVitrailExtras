package com.raffman.vitrailextras.mixin.sodium;

import org.spongepowered.asm.mixin.Mixin;

/**
 * Adds nothing to Sodium's class. It is here so that this add-on is told when that class is about
 * to be worked on by every mixin that targets it, which is where {@code SodiumAdapter} does its
 * work, called by {@code ExtrasMixinPlugin}.
 */
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer",
		remap = false)
public abstract class ShaderChunkRendererMixin {
}
