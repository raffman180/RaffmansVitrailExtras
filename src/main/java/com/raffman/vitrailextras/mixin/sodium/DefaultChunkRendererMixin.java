package com.raffman.vitrailextras.mixin.sodium;

import com.raffman.vitrailextras.sodium.SodiumCompat;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.textures.GpuSampler;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.ByteBuffer;

/**
 * Sodium's chunk renderer, at the one method that is handed the same things on every Sodium from
 * 0.9.2 to 0.9.4: {@code render}. Both hooks ask for what they read by type, so neither spells
 * out an argument list Sodium may change again. {@link SodiumCompat} says what each is for.
 */
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer",
		remap = false)
public abstract class DefaultChunkRendererMixin {

	@Inject(method = "render", at = @At("HEAD"), require = 0)
	private void rve$sampler(CallbackInfo callback,
			@Local(argsOnly = true) GpuSampler terrainSampler) {
		SodiumCompat.sampler(terrainSampler);
	}

	@ModifyArg(method = "render", require = 0,
			at = @At(value = "INVOKE",
					target = "Lcom/mojang/renderpearl/api/commands/RenderPass;"
							+ "pushConstants(Ljava/nio/ByteBuffer;)V"))
	private ByteBuffer rve$cameraFraction(ByteBuffer constants,
			@Local(argsOnly = true) CameraTransform camera) {
		return SodiumCompat.cameraFraction(constants, camera.fracX, camera.fracY, camera.fracZ);
	}
}
