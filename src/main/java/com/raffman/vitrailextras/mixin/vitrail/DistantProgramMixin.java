package com.raffman.vitrailextras.mixin.vitrail;

import com.raffman.vitrailextras.dh.VitrailHooks;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Optional;

/**
 * Makes the program built for Distant Horizons' boxes blend. Vitrail's factory hands the opaque
 * half of the far terrain no blend function, with the one {@code Optional.empty()} of that method;
 * the boxes are built as an opaque half in every other respect and blend all the same.
 */
@Mixin(targets = "dev.vitrail.render.DistantProgram", remap = false)
public abstract class DistantProgramMixin {

	@Redirect(method = "of", require = 0,
			at = @At(value = "INVOKE", target = "Ljava/util/Optional;empty()Ljava/util/Optional;"))
	private static Optional<?> rve$blend() {
		return VitrailHooks.blend();
	}
}
