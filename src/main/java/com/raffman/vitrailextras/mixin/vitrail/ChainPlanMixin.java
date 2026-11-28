package com.raffman.vitrailextras.mixin.vitrail;

import com.raffman.vitrailextras.dh.NamedPrograms;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/**
 * Adds {@code dh_generic} to the programs whose draw buffers Vitrail's plan answers for. Most
 * packs ship none and the walk then lands on the answer {@code dh_terrain} already put in; the
 * entry is for the pack that ships one, whose draw buffers would otherwise go unanswered past the
 * first. The list itself is final and of a private type, so it is read through instead.
 */
@Mixin(targets = "dev.vitrail.pack.target.ChainPlan", remap = false)
public abstract class ChainPlanMixin {

	/** The four argument {@code of} spelled out: by name alone Mixin takes the first, which only calls on. */
	@ModifyExpressionValue(require = 0,
			method = {"of(Ldev/vitrail/pack/target/TargetPlan;"
					+ "Ldev/vitrail/pack/program/ProgramResolver;Ljava/util/List;"
					+ "Ldev/vitrail/pack/target/ChainPlan$Families;)Ldev/vitrail/pack/target/ChainPlan;",
					"namedKeysOf"},
			at = @At(value = "FIELD",
					target = "Ldev/vitrail/pack/target/ChainPlan;NAMED_PROGRAMS:Ljava/util/List;",
					opcode = Opcodes.GETSTATIC))
	private static List<?> rve$named(List<?> named) {
		return NamedPrograms.with(named);
	}
}
