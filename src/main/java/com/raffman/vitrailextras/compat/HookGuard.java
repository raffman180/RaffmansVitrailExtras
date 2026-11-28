package com.raffman.vitrailextras.compat;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.service.MixinService;

import java.util.List;

/**
 * Decides, before Mixin has prepared a single one of this add-on's mixins, whether the Vitrail and
 * the Sodium that are installed are the ones those mixins were written against.
 * <p>
 * {@code require = 0} covers a method that is gone: the injector finds nothing and says nothing.
 * It does not cover a method that is still there under its name with other arguments, where Mixin
 * throws, and what it throws while working on a class is not this add-on's alone to lose: the
 * class is one Vitrail's own mixins are woven into as well. So nothing is left to that. Every
 * method and field a hook holds on to is read off the class file first, by name, descriptor and
 * whether it is static, and the first method of a name is the one compared, because that is the
 * one Mixin takes.
 * <p>
 * <strong>The hooks stand or fall in groups.</strong> The ones that hand Distant Horizons' boxes
 * to the pack are one group: a translation hooked in three places out of four would bind a
 * program to a mesh it does not describe, so one of them not fitting keeps all of them out, and
 * the feature is off for the session. The two hooks of the Sodium compatibility are each on
 * their own, since each only ever makes one thing better.
 * <p>
 * Runs inside Mixin's own preparation: it loads nothing of the game or of either mod, and what it
 * cannot read counts as not fitting.
 */
public final class HookGuard {

	/** Reads one class file without defining the class; null or an exception where it cannot. */
	public interface Reader {

		ClassNode read(String internalName) throws Exception;
	}

	/**
	 * One member a hook holds on to.
	 *
	 * @param descriptor a method's or a field's, exactly
	 * @param first      whether it has to be the first method of its name, which is what an
	 *                   injector naming it by name alone is given
	 */
	public record Need(String owner, String name, String descriptor, boolean isStatic,
			boolean first) {

		boolean field() {
			return !this.descriptor.startsWith("(");
		}
	}

	private static final String RENDER = "dev/vitrail/render/";
	private static final String VIEW = "Lcom/mojang/renderpearl/api/textures/GpuTextureView;";

	/** Everything the hooks for Distant Horizons' boxes hold on to in Vitrail. */
	public static final List<Need> FAR_OBJECTS = List.of(
			new Need("dev/vitrail/glsl/DistantVertex", "reads",
					"(Ljava/util/Set;Ljava/util/Map;)Ljava/util/Set;", true, true),
			new Need("dev/vitrail/glsl/DistantVertex", "carried",
					"(Ljava/util/Set;)Ljava/util/List;", true, true),
			new Need("dev/vitrail/glsl/DistantVertex", "prologue",
					"(Ljava/util/List;Ljava/util/Set;Ljava/util/Map;)Ljava/util/List;", true, true),
			new Need(RENDER + "DistantMesh", "format",
					"(Ljava/util/List;)Lcom/mojang/renderpearl/api/vertex/VertexFormat;", true, true),
			new Need(RENDER + "DistantProgram", "of",
					"(Ldev/vitrail/glsl/PackProgram$Loaded;Ldev/vitrail/render/DistantDraw$Element;"
							+ "Ljava/util/List;Ldev/vitrail/render/PackValues;ILjava/util/List;"
							+ "Ldev/vitrail/pack/target/TargetPlan;Ldev/vitrail/render/ColorTargets;Z)"
							+ "Ldev/vitrail/render/DistantProgram;", true, true),
			new Need(RENDER + "DistantDraw", "read", "(Ldev/vitrail/pack/source/OpenedPack;)V",
					false, true),
			new Need(RENDER + "DistantDraw", "rotate", "()V", false, true),
			new Need(RENDER + "DistantDraw", "served", "()" + VIEW, false, false),
			new Need(RENDER + "DistantDraw", "served", "(Z)J", false, false),
			new Need(RENDER + "DistantDraw", "record",
					"(Lcom/mojang/renderpearl/api/device/GpuDevice;Lnet/minecraft/client/Minecraft;"
							+ "Ldev/vitrail/render/DistantDraw$Element;Ljava/util/List;)Z", false, true),
			new Need(RENDER + "DistantDraw", "close", "()V", true, true),
			new Need(RENDER + "DistantDraw", "drew", "Z", false, false),
			new Need(RENDER + "PackChain", "takeDistantDepth", "()V", true, true),
			new Need("dev/vitrail/dh/DhLods", "clouds", "(Z)V", true, true),
			new Need("dev/vitrail/dh/DhLods", "handBack", "()V", true, true),
			new Need("dev/vitrail/dh/DhLods", "restore", "()V", true, true),
			new Need("dev/vitrail/dh/DhLods$Handler", "invoke",
					"(Ljava/lang/Object;Ljava/lang/reflect/Method;[Ljava/lang/Object;)"
							+ "Ljava/lang/Object;", false, true),
			new Need("dev/vitrail/pack/target/ChainPlan", "of",
					"(Ldev/vitrail/pack/target/TargetPlan;Ldev/vitrail/pack/program/ProgramResolver;"
							+ "Ljava/util/List;Ldev/vitrail/pack/target/ChainPlan$Families;)"
							+ "Ldev/vitrail/pack/target/ChainPlan;", true, false),
			new Need("dev/vitrail/pack/target/ChainPlan", "namedKeysOf",
					"(Ldev/vitrail/pack/target/TargetPlan;Ldev/vitrail/pack/program/ProgramResolver;"
							+ "Ljava/util/List;Ljava/util/Map;)Ljava/util/Map;", true, true),
			new Need("dev/vitrail/pack/target/ChainPlan", "NAMED_PROGRAMS", "Ljava/util/List;",
					true, false));

	/** What tells a pack's terrain from Sodium's own while a region is pushed its offset. */
	public static final List<Need> TERRAIN_BIND = List.of(
			new Need(RENDER + "TerrainDraw", "bind",
					"(Lcom/mojang/renderpearl/api/commands/RenderPass;"
							+ "Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;)V", true, true));

	/** Sodium's chunk renderer, whose {@code render} is asked for two of its arguments by type. */
	public static final String CHUNK_RENDERER =
			"net/caffeinemc/mods/sodium/client/render/chunk/DefaultChunkRenderer";
	private static final List<String> RENDER_ARGUMENTS = List.of(
			"com/mojang/renderpearl/api/textures/GpuSampler",
			"net/caffeinemc/mods/sodium/client/render/viewport/CameraTransform");

	private static final Logger LOG = LogManager.getLogger("RaffmansVitrailExtras/Hooks");

	private static final Reader CLASS_FILES =
			name -> MixinService.getService().getBytecodeProvider().getClassNode(name);

	private static boolean settled;
	private static boolean farObjectsNative;
	private static boolean sodiumNative;
	private static String farObjects;
	private static String terrainBind;
	private static String chunkRender;

	private HookGuard() {
	}

	/** Whether one of this add-on's mixins may be applied at all. Asked by the mixin plugin. */
	public static synchronized boolean allows(String mixinClassName) {
		settle();
		if (mixinClassName.endsWith(".sodium.ShaderChunkRendererMixin")) {
			// Injects nothing; it is only there for the plugin to be called.
			return true;
		}

		if (mixinClassName.endsWith(".sodium.DefaultChunkRendererMixin")) {
			return chunkRender == null;
		}

		if (mixinClassName.endsWith(".vitrail.TerrainDrawMixin")) {
			return terrainBind == null;
		}

		return farObjects == null && !farObjectsNative;
	}

	/**
	 * Whether this Vitrail draws Distant Horizons' generic objects itself, in which case none of
	 * this add-on's hooks for them is applied and nothing is drawn twice.
	 */
	public static synchronized boolean farObjectsTakenOver() {
		return settled && farObjectsNative;
	}

	/** Whether this Vitrail puts the camera's fraction back for Sodium 0.9.3 and later itself. */
	public static synchronized boolean sodiumTakenOver() {
		return settled && sodiumNative;
	}

	/**
	 * Why the hooks for Distant Horizons' boxes were kept out of this Vitrail, or null where they
	 * were not or nothing has asked yet.
	 */
	public static synchronized String farObjectsRefused() {
		return settled ? farObjects : null;
	}

	private static void settle() {
		if (settled) {
			return;
		}

		settled = true;
		farObjectsNative = drawsFarObjects(CLASS_FILES);
		sodiumNative = fitsNewSodium(CLASS_FILES);
		if (farObjectsNative) {
			LOG.info("This Vitrail draws Distant Horizons' clouds and beacon beams with the shader "
					+ "pack itself, so Raffman's Vitrail Extras leaves them to it");
		}

		if (sodiumNative) {
			LOG.info("This Vitrail carries its own fix for Sodium 0.9.3 and later, so Raffman's "
					+ "Vitrail Extras leaves the region offset to it");
		}

		farObjects = farObjectsNative ? null : misfit(FAR_OBJECTS, CLASS_FILES);
		terrainBind = misfit(TERRAIN_BIND, CLASS_FILES);
		chunkRender = renderMisfit(CLASS_FILES);
		if (farObjects != null) {
			LOG.warn("This Vitrail is not built the way Raffman's Vitrail Extras hooks it ({}), so "
					+ "none of the hooks for Distant Horizons' clouds and beacon beams is applied and "
					+ "that mod keeps drawing them itself", farObjects);
		}

		if (terrainBind != null) {
			LOG.warn("This Vitrail is not built the way Raffman's Vitrail Extras hooks it ({}), so "
					+ "the camera's fraction of a block is not put back for a shader pack's terrain "
					+ "under Sodium 0.9.3 and later", terrainBind);
		}

		if (chunkRender != null) {
			LOG.warn("This Sodium is not built the way Raffman's Vitrail Extras hooks it ({}), so "
					+ "its chunk renderer is left alone", chunkRender);
		}
	}

	/**
	 * Whether a Vitrail draws DH's generic objects itself, told by any of the three things the
	 * work this add-on grew out of added to it: the class that reads them out of DH, the head of
	 * their vertex stage, or a family of their own among its vertex inputs.
	 */
	public static boolean drawsFarObjects(Reader reader) {
		if (there(reader, "dev/vitrail/dh/DhObjects")
				|| there(reader, "dev/vitrail/glsl/DistantObjectVertex")) {
			return true;
		}

		try {
			ClassNode inputs = reader.read("dev/vitrail/glsl/VertexInputs");
			if (inputs != null) {
				for (FieldNode field : inputs.fields) {
					if (field.name.equals("DISTANT_OBJECT") || field.name.equals("DISTANT_GENERIC")) {
						return true;
					}
				}
			}
		} catch (Exception | LinkageError e) {
			// Unreadable is settled by the list of needs, which then does not fit either.
		}

		return false;
	}

	/**
	 * Whether a Vitrail subtracts the camera's fraction of a block itself on a Sodium that no
	 * longer pushes it, told by the method that fix asks Sodium through.
	 */
	public static boolean fitsNewSodium(Reader reader) {
		try {
			ClassNode api = reader.read("dev/vitrail/sodium/SodiumApi");
			if (api != null) {
				for (MethodNode method : api.methods) {
					if (method.name.equals("cameraFractionPushed")) {
						return true;
					}
				}
			}
		} catch (Exception | LinkageError e) {
			// No such class is no such fix.
		}

		return false;
	}

	private static boolean there(Reader reader, String name) {
		try {
			return reader.read(name) != null;
		} catch (Exception | LinkageError e) {
			return false;
		}
	}

	/** The first member of a list that is not where it is expected, in words; null where all are. */
	public static String misfit(List<Need> needs, Reader reader) {
		for (Need need : needs) {
			ClassNode node;
			try {
				node = reader.read(need.owner());
			} catch (Exception | LinkageError e) {
				return need.owner() + " cannot be read: " + e;
			}

			if (node == null) {
				return need.owner() + " is not there";
			}

			String problem = need.field() ? field(node, need) : method(node, need);
			if (problem != null) {
				return problem;
			}
		}

		return null;
	}

	private static String field(ClassNode node, Need need) {
		for (FieldNode field : node.fields) {
			if (field.name.equals(need.name())) {
				return field.desc.equals(need.descriptor())
						&& ((field.access & Opcodes.ACC_STATIC) != 0) == need.isStatic()
								? null
								: node.name + "." + need.name() + " is a " + field.desc;
			}
		}

		return node.name + " has no field " + need.name();
	}

	private static String method(ClassNode node, Need need) {
		boolean named = false;
		for (MethodNode method : node.methods) {
			if (!method.name.equals(need.name())) {
				continue;
			}

			named = true;
			if (method.desc.equals(need.descriptor())) {
				return ((method.access & Opcodes.ACC_STATIC) != 0) == need.isStatic()
						? null
						: node.name + "." + need.name() + " is " + (need.isStatic() ? "no longer" : "now")
								+ " static";
			}

			if (need.first()) {
				return node.name + "." + need.name() + " is now " + method.desc;
			}
		}

		return node.name + (named ? " has no " + need.name() + need.descriptor()
				: " has no method " + need.name());
	}

	/** Whether Sodium's {@code render} still carries exactly one of each argument asked for by type. */
	public static String renderMisfit(Reader reader) {
		ClassNode node;
		try {
			node = reader.read(CHUNK_RENDERER);
		} catch (Exception | LinkageError e) {
			return CHUNK_RENDERER + " cannot be read: " + e;
		}

		if (node == null) {
			return CHUNK_RENDERER + " is not there";
		}

		for (MethodNode method : node.methods) {
			if (!method.name.equals("render")) {
				continue;
			}

			if ((method.access & Opcodes.ACC_STATIC) != 0) {
				return "render is static";
			}

			for (String wanted : RENDER_ARGUMENTS) {
				int count = 0;
				for (Type argument : Type.getArgumentTypes(method.desc)) {
					if (argument.getSort() == Type.OBJECT && argument.getInternalName().equals(wanted)) {
						count++;
					}
				}

				if (count != 1) {
					return "render has " + count + " arguments of type " + wanted;
				}
			}

			return null;
		}

		return CHUNK_RENDERER + " has no method render";
	}
}
