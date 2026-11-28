package com.raffman.vitrailextras.sodium;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.spongepowered.asm.service.MixinService;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Lets Vitrail's own mixin into Sodium's chunk renderer apply on a Sodium whose methods have
 * changed their argument lists under it, which is what stops the game where a world loads with
 * Vitrail 0.13.0-beta and Sodium 0.9.3 or 0.9.4.
 * <p>
 * <strong>What breaks.</strong> Vitrail's {@code MixinShaderChunkRenderer} injects into
 * {@code begin} and {@code compileProgram} with handlers that spell out those methods' arguments
 * as Sodium 0.9.2 had them. Sodium 0.9.3 took the fog and the sampler out of {@code begin} and
 * gave {@code compileProgram} a third argument. Mixin finds a method of each name with another
 * argument list and refuses the whole mixin, which Vitrail marks as required.
 * <p>
 * <strong>What an add-on can do about another mod's mixin</strong> without a library for it is
 * narrow: it cannot take it out and it cannot change it. But a mixin of its own on the same class
 * is told when that class is about to be worked on ({@code IMixinConfigPlugin.preApply}), with
 * the class in hand, and Mixin calls that for every mixin before any injector looks for its
 * target ({@code MixinApplicatorStandard.apply}). And an injector that names a method by name
 * alone, as Vitrail's do, takes the FIRST method of that name in the class and no other
 * ({@code MemberInfo.configure} makes such a selector match one, and
 * {@code TargetSelectors.findRootTargets} stops at it).
 * <p>
 * <strong>So the class is given back the methods Vitrail's handlers were written for</strong>,
 * before anything is injected, in one of two ways.
 * <ul>
 * <li>Where the old arguments are the first of the new ones, the real method is <em>narrowed</em>
 * to the old list and a new method with the new list is put behind it, which is what Sodium now
 * calls. That one sets the arguments the old list has not got aside in a field and calls the
 * narrowed one, which takes them back out before its own first instruction. Every injector of
 * Vitrail's then lands in Sodium's real code, exactly where it did on 0.9.2. This is
 * {@code compileProgram}, where Vitrail hands Sodium the pack's pipeline and filters its memo.</li>
 * <li>Where they are not, an empty method with the old list is put in front of the real one, and
 * Vitrail's injector lands in that and is never run. That is only right for a handler nothing
 * else depends on, and it is checked that nothing of Vitrail's aims into the body it would then
 * miss. This is {@code begin}, whose handler passed the terrain sampler on and nothing more;
 * {@link SodiumCompat} passes it on from {@code render} instead, which is handed it on every
 * Sodium.</li>
 * </ul>
 * Nothing here is written against a version. What is compared is what Vitrail's mixin asks for
 * and what Sodium's class has, so a Sodium that still fits, or a Vitrail that has fixed its own
 * mixin, is left exactly as it comes.
 * <p>
 * <strong>What it costs.</strong> Any other mod that injects into these two methods of this one
 * class by name alone, written for the newer Sodium, would now meet the old argument list. None
 * is known to on this backend; the log line below names what was changed.
 * <p>
 * This class runs inside the class transformer. It loads nothing of the game, of NeoForge or of
 * either mod, and it lets nothing out: a failure here leaves the class as it found it.
 */
public final class SodiumAdapter {

	/** Sodium's class, as the mixin plugin is told about it. */
	public static final String TARGET =
			"net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer";

	private static final String VITRAIL_MIXIN = "dev.vitrail.mixin.sodium.MixinShaderChunkRenderer";

	private static final String INJECTION = "Lorg/spongepowered/asm/mixin/injection/";
	private static final String EXTRAS = "Lcom/llamalad7/mixinextras/";
	private static final String INJECT = INJECTION + "Inject;";
	private static final String CALLBACK =
			"org/spongepowered/asm/mixin/injection/callback/CallbackInfo";
	private static final String CALLBACK_RETURNABLE =
			"org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";
	private static final String SAMPLER = "com/mojang/renderpearl/api/textures/GpuSampler";

	/** The fields an argument waits in between the method Sodium calls and the narrowed one. */
	private static final String CARRIED = "rve$carried$";

	private static final Logger LOG = LogManager.getLogger("RaffmansVitrailExtras/Sodium");

	private static volatile boolean enabled = true;

	/** Whether a handler that was handed the terrain sampler has been left without a caller. */
	private static volatile boolean samplerOrphaned;

	/** What became of the class: null before it loads, then one of the words below. */
	private static volatile String outcome;

	private SodiumAdapter() {
	}

	/** The two ways a method is given back the argument list a handler was written for. */
	public enum Kind {
		/** The real method takes the old list again; a new one with the new list calls it. */
		NARROWED,
		/** An empty method with the old list stands in front of the real one. */
		PASSED_BY
	}

	/**
	 * One method Vitrail's mixin asks for and Sodium's class has not got.
	 *
	 * @param name    the method's name, which is all Vitrail's injector goes by
	 * @param asked   the argument list the handler spells out, with the real method's return
	 * @param real    the method Sodium has under that name, the first of them
	 * @param sampler whether the handler was handed the terrain sampler
	 */
	public record Change(Kind kind, String name, String asked, MethodNode real, boolean sampler) {
	}

	/**
	 * What there is to do, and what cannot be done.
	 *
	 * @param unfit the handlers that fit nothing and that neither way can serve, in words
	 */
	public record Plan(List<Change> changes, List<String> unfit) {

		public boolean nothing() {
			return this.changes.isEmpty() && this.unfit.isEmpty();
		}
	}

	public static void setEnabled(boolean on) {
		enabled = on;
	}

	/** Whether {@code begin}'s handler lost its caller, so that the sampler has to come another way. */
	public static boolean samplerOrphaned() {
		return samplerOrphaned;
	}

	/** {@code "untouched"}, {@code "adapted"}, {@code "off"} or {@code "failed"}; null before the class loads. */
	public static String outcome() {
		return outcome;
	}

	/**
	 * Whether this Vitrail and this Sodium need adapting at all, asked of their class files
	 * without defining either class.
	 *
	 * @return null where one of the two could not be read
	 */
	public static Boolean needed() {
		try {
			ClassNode target = MixinService.getService().getBytecodeProvider().getClassNode(TARGET);
			ClassNode mixin = MixinService.getService().getBytecodeProvider()
					.getClassNode(VITRAIL_MIXIN);

			return !plan(target, mixin).nothing();
		} catch (Exception | LinkageError e) {
			return null;
		}
	}

	/** Before any mixin's injector has looked at the class. */
	public static void before(ClassNode target) {
		try {
			ClassNode mixin;
			try {
				mixin = MixinService.getService().getBytecodeProvider().getClassNode(VITRAIL_MIXIN);
			} catch (ClassNotFoundException e) {
				// A Vitrail without that mixin, or no Vitrail: nothing to adapt to.
				outcome = "untouched";

				return;
			}

			Plan plan = plan(target, mixin);
			if (plan.nothing()) {
				outcome = "untouched";

				return;
			}

			if (!enabled) {
				outcome = "off";
				LOG.warn("Vitrail's hooks do not fit this Sodium's chunk renderer and the Sodium "
						+ "compatibility of Raffman's Vitrail Extras is switched off, so the game is "
						+ "about to stop on Vitrail's MixinShaderChunkRenderer. Switch it on in "
						+ "raffmansvitrail-client.toml or use Sodium 0.9.2");

				return;
			}

			if (!plan.unfit().isEmpty()) {
				outcome = "failed";
				LOG.error("Vitrail's hooks do not fit this Sodium's chunk renderer in a way Raffman's "
						+ "Vitrail Extras can mend ({}); the game is about to stop on Vitrail's "
						+ "MixinShaderChunkRenderer. Use Sodium 0.9.2", String.join("; ", plan.unfit()));

				return;
			}

			apply(target, plan);
			outcome = "adapted";
			LOG.info("Sodium's chunk renderer has moved under Vitrail's hooks; gave it back the "
					+ "methods they were written for ({})", describe(plan));
		} catch (Exception | LinkageError e) {
			outcome = "failed";
			LOG.error("Could not prepare Sodium's chunk renderer for Vitrail's hooks; if the game "
					+ "stops on Vitrail's MixinShaderChunkRenderer next, use Sodium 0.9.2", e);
		}
	}

	/**
	 * Does to a class read off a jar what {@link #before} does to the one being loaded, for the
	 * build's audit, which then holds Vitrail's mixin against the result.
	 */
	public static Plan rehearse(ClassNode target, ClassNode mixin) {
		Plan plan = plan(target, mixin);
		if (plan.unfit().isEmpty()) {
			boolean orphaned = samplerOrphaned;
			apply(target, plan);
			samplerOrphaned = orphaned;
		}

		return plan;
	}

	/**
	 * Works out which methods Vitrail's mixin asks for that the class has not got. Reads both and
	 * changes neither.
	 */
	public static Plan plan(ClassNode target, ClassNode mixin) {
		List<Change> changes = new ArrayList<>();
		List<String> unfit = new ArrayList<>();
		for (MethodNode handler : mixin.methods) {
			Type[] taken = Type.getArgumentTypes(handler.desc);
			// A handler in the plain form: the target's arguments, then the callback, and nothing
			// after it. One that asks for its arguments by type instead fits whatever it is given.
			if (taken.length == 0 || !callback(taken[taken.length - 1])
					|| Arrays.stream(taken, 0, taken.length - 1).anyMatch(SodiumAdapter::callback)) {
				continue;
			}

			boolean returns =
					taken[taken.length - 1].getInternalName().equals(CALLBACK_RETURNABLE);
			Type[] asked = Arrays.copyOf(taken, taken.length - 1);
			for (String name : named(handler, INJECT)) {
				if (changes.stream().anyMatch(change -> change.name().equals(name))) {
					continue;
				}

				change(target, mixin, name, asked, returns, changes, unfit);
			}
		}

		return new Plan(changes, unfit);
	}

	private static boolean callback(Type type) {
		return type.getSort() == Type.OBJECT && (type.getInternalName().equals(CALLBACK)
				|| type.getInternalName().equals(CALLBACK_RETURNABLE));
	}

	/**
	 * The methods one handler's injector goes by, where it names them by name alone. With a
	 * descriptor or a quantifier it means what it says and Mixin answers for it.
	 *
	 * @param kind the one injector annotation to read, or null for any of them
	 */
	private static List<String> named(MethodNode handler, String kind) {
		List<String> names = new ArrayList<>();
		if (handler.visibleAnnotations == null) {
			return names;
		}

		for (AnnotationNode annotation : handler.visibleAnnotations) {
			if (kind == null
					? !annotation.desc.startsWith(INJECTION) && !annotation.desc.startsWith(EXTRAS)
					: !kind.equals(annotation.desc)) {
				continue;
			}

			if (value(annotation, "method") instanceof List<?> methods) {
				for (Object method : methods) {
					String name = String.valueOf(method);
					if (kind == null) {
						names.add(name.contains("(") ? name.substring(0, name.indexOf('(')) : name);
					} else if (!name.contains("(") && !name.contains("*") && !name.contains("+")
							&& !name.contains("{") && !name.contains(";") && !name.contains(".")) {
						names.add(name);
					}
				}
			}
		}

		return names;
	}

	private static Object value(AnnotationNode annotation, String name) {
		if (annotation.values == null) {
			return null;
		}

		for (int index = 0; index + 1 < annotation.values.size(); index += 2) {
			if (name.equals(annotation.values.get(index))) {
				return annotation.values.get(index + 1);
			}
		}

		return null;
	}

	private static void change(ClassNode target, ClassNode mixin, String name, Type[] asked,
			boolean returns, List<Change> changes, List<String> unfit) {
		// The first of that name and no other: it is the one Mixin takes.
		MethodNode real = null;
		for (MethodNode method : target.methods) {
			if (method.name.equals(name)) {
				real = method;
				break;
			}
		}

		if (real == null) {
			// Mixin says so itself, and there is nothing here to give it instead.
			return;
		}

		Type[] has = Type.getArgumentTypes(real.desc);
		if (Arrays.equals(has, asked)) {
			return;
		}

		Type result = Type.getReturnType(real.desc);
		String shape = name + real.desc;
		if ((real.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0
				|| returns != (result.getSort() != Type.VOID)) {
			unfit.add(shape + " is not a method a stand-in can be made for");

			return;
		}

		boolean sampler = Arrays.stream(asked).anyMatch(type -> type.getSort() == Type.OBJECT
				&& type.getInternalName().equals(SAMPLER));
		String descriptor = Type.getMethodDescriptor(result, asked);
		if (asked.length < has.length && Arrays.equals(Arrays.copyOf(has, asked.length), asked)) {
			changes.add(new Change(Kind.NARROWED, name, descriptor, real, sampler));
		} else if (!returns && onlyAtItsEnds(mixin, name)) {
			changes.add(new Change(Kind.PASSED_BY, name, descriptor, real, sampler));
		} else {
			unfit.add(shape + " has neither the old arguments first nor a handler that can be "
					+ "passed by");
		}
	}

	/**
	 * Whether everything the mixin injects into one method is an {@code @Inject} at its head or at
	 * its returns, which is all an empty method has to offer.
	 */
	private static boolean onlyAtItsEnds(ClassNode mixin, String name) {
		for (MethodNode handler : mixin.methods) {
			if (!named(handler, null).contains(name)) {
				continue;
			}

			for (AnnotationNode annotation : handler.visibleAnnotations) {
				if (!annotation.desc.startsWith(INJECTION) && !annotation.desc.startsWith(EXTRAS)) {
					continue;
				}

				if (!INJECT.equals(annotation.desc)) {
					return false;
				}

				Object at = value(annotation, "at");
				List<?> points = at instanceof List<?> several ? several : List.of(at);
				for (Object point : points) {
					Object where = value((AnnotationNode) point, "value");
					if (!"HEAD".equals(where) && !"RETURN".equals(where) && !"TAIL".equals(where)) {
						return false;
					}
				}
			}
		}

		return true;
	}

	private static void apply(ClassNode target, Plan plan) {
		for (Change change : plan.changes()) {
			if (change.kind() == Kind.NARROWED) {
				narrow(target, change);
			} else {
				passBy(target, change);
				if (change.sampler()) {
					samplerOrphaned = true;
				}
			}
		}
	}

	/** An empty method of the asked for shape, put in front of the real one. */
	private static void passBy(ClassNode target, Change change) {
		int access = change.real().access
				& (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED | Opcodes.ACC_PRIVATE);
		MethodNode method = new MethodNode(access, change.name(), change.asked(), null, null);
		method.instructions.add(new InsnNode(Opcodes.RETURN));
		method.maxLocals = 1 + slots(Type.getArgumentTypes(change.asked()));
		method.maxStack = 0;
		target.methods.add(target.methods.indexOf(change.real()), method);
	}

	/**
	 * Gives the real method the old argument list back. The arguments the old list has not got
	 * keep their slots and become locals, filled from a field each before anything else runs; the
	 * method Sodium calls, new and with the new list, fills those fields and calls this one.
	 * <p>
	 * A field and not a third way of passing them, because the narrowed method has to be called
	 * with the old list alone, that being the point of it. The chunk renderer draws on one
	 * thread, and nothing between the two instructions that write and read a field can call back
	 * in here.
	 */
	private static void narrow(ClassNode target, Change change) {
		MethodNode real = change.real();
		Type[] has = Type.getArgumentTypes(real.desc);
		Type[] asked = Type.getArgumentTypes(change.asked());
		Type result = Type.getReturnType(real.desc);

		MethodNode front = new MethodNode(real.access, real.name, real.desc, real.signature,
				real.exceptions == null ? null : real.exceptions.toArray(new String[0]));
		InsnList call = front.instructions;
		InsnList take = new InsnList();
		int slot = 1 + slots(asked);
		for (int index = asked.length; index < has.length; index++) {
			Type argument = has[index];
			String field = CARRIED + real.name + "$" + index;
			target.fields.add(new FieldNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC, field,
					argument.getDescriptor(), null, null));

			call.add(new VarInsnNode(Opcodes.ALOAD, 0));
			call.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), slot));
			call.add(new FieldInsnNode(Opcodes.PUTFIELD, target.name, field,
					argument.getDescriptor()));

			take.add(new VarInsnNode(Opcodes.ALOAD, 0));
			take.add(new FieldInsnNode(Opcodes.GETFIELD, target.name, field,
					argument.getDescriptor()));
			take.add(new VarInsnNode(argument.getOpcode(Opcodes.ISTORE), slot));
			if (argument.getSort() == Type.OBJECT || argument.getSort() == Type.ARRAY) {
				// Nothing is kept alive by having been an argument once.
				take.add(new VarInsnNode(Opcodes.ALOAD, 0));
				take.add(new InsnNode(Opcodes.ACONST_NULL));
				take.add(new FieldInsnNode(Opcodes.PUTFIELD, target.name, field,
						argument.getDescriptor()));
			}

			slot += argument.getSize();
		}

		call.add(new VarInsnNode(Opcodes.ALOAD, 0));
		load(call, asked);
		call.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, target.name, real.name, change.asked(),
				false));
		call.add(new InsnNode(result.getOpcode(Opcodes.IRETURN)));
		front.maxLocals = 1 + slots(has);
		front.maxStack = Math.max(3, 1 + slots(asked));

		real.desc = change.asked();
		real.signature = null;
		// What was said about arguments that are arguments no longer.
		real.parameters = null;
		real.visibleParameterAnnotations = null;
		real.invisibleParameterAnnotations = null;
		real.visibleAnnotableParameterCount = 0;
		real.invisibleAnnotableParameterCount = 0;
		real.instructions.insert(take);
		real.maxStack = Math.max(real.maxStack, 2);

		// Behind the narrowed one, which has to stay the first of its name.
		target.methods.add(front);
	}

	private static void load(InsnList code, Type[] arguments) {
		int slot = 1;
		for (Type argument : arguments) {
			code.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), slot));
			slot += argument.getSize();
		}
	}

	private static int slots(Type[] arguments) {
		int slots = 0;
		for (Type argument : arguments) {
			slots += argument.getSize();
		}

		return slots;
	}

	private static String describe(Plan plan) {
		StringBuilder text = new StringBuilder();
		for (Change change : plan.changes()) {
			text.append(text.isEmpty() ? "" : ", ").append(change.name())
					.append(change.kind() == Kind.NARROWED
							? " takes its old arguments again behind a new method of its name"
							: " has an empty method of its old shape in front of it");
		}

		return text.toString();
	}
}
