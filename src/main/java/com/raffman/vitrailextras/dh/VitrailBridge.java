package com.raffman.vitrailextras.dh;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import org.joml.Matrix4fc;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Every member of Vitrail this add-on reaches that Vitrail does not publish, in one place, by
 * name, and resolved once.
 * <p>
 * Drawing DH's boxes into the far terrain's own pass needs what the far terrain's own drawing
 * needs: its chain, its depth image, its programs. Vitrail keeps those to its {@code render}
 * package, and a class of another mod cannot be put into that package, so they are reached the way
 * Vitrail itself reaches Distant Horizons: reflectively, with one failure closing the road for the
 * session rather than throwing into a frame.
 * <p>
 * Handles rather than {@link Method}s wherever a frame asks, for the reason Vitrail's own
 * {@code DhLods} gives: {@code Method.invoke} builds an array for its arguments and boxes what it
 * hands back, once a call a frame. Each handle is widened to the types the caller really holds, so
 * that {@code invokeExact} matches without a cast either side of it.
 * <p>
 * {@link #resolve(ClassLoader)} touches no class of the game's that has a static initialiser to
 * run, so the build's audit can walk the same road against the jar alone.
 */
public final class VitrailBridge {

	private static final String RENDER = "dev.vitrail.render.";

	private static boolean resolved;

	// dev.vitrail.render.PackChain
	private static MethodHandle distant;
	private static MethodHandle beginFrame;
	private static MethodHandle openTargets;
	private static MethodHandle drawable;

	// dev.vitrail.render.DistantDraw
	private static MethodHandle read;
	private static MethodHandle programs;
	private static MethodHandle refused;
	private static MethodHandle owner;
	private static MethodHandle values;
	private static MethodHandle depth;
	private static MethodHandle depthView;
	private static MethodHandle drew;
	private static MethodHandle broken;
	private static MethodHandle chainRuns;
	private static MethodHandle place;
	private static MethodHandle packPath;
	private static MethodHandle chosen;
	private static MethodHandle profile;
	private static MethodHandle load;
	private static MethodHandle chainTargets;
	private static MethodHandle targets;
	private static MethodHandle ensureDepth;
	private static Method writes;

	// dev.vitrail.render.DistantProgram and its parent
	private static Method of;
	private static MethodHandle prepare;
	private static MethodHandle plain;
	private static MethodHandle descriptor;
	private static MethodHandle bind;
	private static MethodHandle release;

	// dev.vitrail.render.DistantMesh
	private static Method format;

	// dev.vitrail.dh.DhLods
	private static MethodHandle usable;
	private static MethodHandle substitute;
	private static MethodHandle lodRenderer;
	private static MethodHandle rendererField;

	private VitrailBridge() {
	}

	/** Opens every road at once. Throws on the first member that is not where it is expected. */
	public static synchronized void resolve(ClassLoader loader) throws ReflectiveOperationException {
		if (resolved) {
			return;
		}

		MethodHandles.Lookup lookup = MethodHandles.lookup();
		Class<?> chain = Class.forName(RENDER + "PackChain", false, loader);
		Class<?> draw = Class.forName(RENDER + "DistantDraw", false, loader);
		Class<?> element = Class.forName(RENDER + "DistantDraw$Element", false, loader);
		Class<?> program = Class.forName(RENDER + "DistantProgram", false, loader);
		Class<?> family = Class.forName(RENDER + "FamilyProgram", false, loader);
		Class<?> mesh = Class.forName(RENDER + "DistantMesh", false, loader);
		Class<?> packValues = Class.forName(RENDER + "PackValues", false, loader);
		Class<?> colorTargets = Class.forName(RENDER + "ColorTargets", false, loader);
		Class<?> loaded = Class.forName("dev.vitrail.glsl.PackProgram$Loaded", false, loader);
		Class<?> targetPlan = Class.forName("dev.vitrail.pack.target.TargetPlan", false, loader);
		Class<?> lods = Class.forName("dev.vitrail.dh.DhLods", false, loader);

		distant = method(lookup, chain, "distant", draw)
				.asType(MethodType.methodType(Object.class));
		beginFrame = method(lookup, chain, "beginFrame", void.class)
				.asType(MethodType.methodType(void.class, Object.class));
		openTargets = method(lookup, chain, "openTargets", boolean.class, GpuDevice.class)
				.asType(MethodType.methodType(boolean.class, Object.class, GpuDevice.class));
		drawable = method(lookup, chain, "drawable", boolean.class)
				.asType(MethodType.methodType(boolean.class, Object.class));

		read = getter(lookup, draw, "read", boolean.class, boolean.class);
		programs = getter(lookup, draw, "programs", Map.class, Map.class);
		refused = getter(lookup, draw, "refused", Set.class, Set.class);
		owner = getter(lookup, draw, "owner", chain, Object.class);
		values = getter(lookup, draw, "values", packValues, Object.class);
		depth = getter(lookup, draw, "depth", GpuTexture.class, GpuTexture.class);
		depthView = getter(lookup, draw, "depthView", GpuTextureView.class, GpuTextureView.class);
		drew = getter(lookup, draw, "drew", boolean.class, boolean.class);
		broken = getter(lookup, draw, "broken", boolean.class, boolean.class);
		chainRuns = getter(lookup, draw, "chainRuns", boolean.class, boolean.class);
		place = getter(lookup, draw, "place", String.class, String.class);
		packPath = getter(lookup, draw, "packPath", Path.class, Path.class);
		chosen = getter(lookup, draw, "chosen", Map.class, Map.class);
		profile = getter(lookup, draw, "profile", String.class, String.class);
		load = getter(lookup, draw, "load", int.class, int.class);
		chainTargets = getter(lookup, draw, "chainTargets", targetPlan, Object.class);
		targets = getter(lookup, draw, "targets", colorTargets, Object.class);
		ensureDepth = method(lookup, draw, "ensureDepth", boolean.class, GpuDevice.class,
				RenderTarget.class).asType(MethodType.methodType(boolean.class, Object.class,
						GpuDevice.class, RenderTarget.class));
		writes = declared(draw, "writes", List.class, element, loaded);

		of = declared(program, "of", program, loaded, element, List.class, packValues, int.class,
				List.class, targetPlan, colorTargets, boolean.class);
		prepare = method(lookup, program, "prepare", RenderPipeline.class, GpuDevice.class,
				Matrix4fc.class).asType(MethodType.methodType(RenderPipeline.class, Object.class,
						GpuDevice.class, Matrix4fc.class));
		plain = method(lookup, program, "plain", boolean.class)
				.asType(MethodType.methodType(boolean.class, Object.class));
		descriptor = method(lookup, family, "descriptor", RenderPassDescriptor.class,
				GpuTextureView.class, GpuTextureView.class)
				.asType(MethodType.methodType(RenderPassDescriptor.class, Object.class,
						GpuTextureView.class, GpuTextureView.class));
		bind = method(lookup, family, "bind", void.class, RenderPass.class)
				.asType(MethodType.methodType(void.class, Object.class, RenderPass.class));
		release = method(lookup, family, "release", void.class)
				.asType(MethodType.methodType(void.class, Object.class));

		format = declared(mesh, "format", VertexFormat.class, List.class);

		usable = method(lookup, lods, "usable", boolean.class);
		substitute = getter(lookup, lods, "substitute", Object.class, Object.class);
		lodRenderer = getter(lookup, lods, "lodRenderer", Object.class, Object.class);
		rendererField = getter(lookup, lods, "rendererField", Field.class, Field.class);

		resolved = true;
	}

	private static Method declared(Class<?> type, String name, Class<?> returns, Class<?>... takes)
			throws ReflectiveOperationException {
		Method method = type.getDeclaredMethod(name, takes);
		if (method.getReturnType() != returns) {
			throw new NoSuchMethodException(type.getName() + "." + name + " hands back "
					+ method.getReturnType().getName() + " and not " + returns.getName());
		}

		method.setAccessible(true);

		return method;
	}

	private static MethodHandle method(MethodHandles.Lookup lookup, Class<?> type, String name,
			Class<?> returns, Class<?>... takes) throws ReflectiveOperationException {
		return lookup.unreflect(declared(type, name, returns, takes));
	}

	/** A getter for one field, static or not, handed back as {@code as} from an {@code Object}. */
	private static MethodHandle getter(MethodHandles.Lookup lookup, Class<?> type, String name,
			Class<?> declaredAs, Class<?> as) throws ReflectiveOperationException {
		Field field = type.getDeclaredField(name);
		if (field.getType() != declaredAs) {
			throw new NoSuchFieldException(type.getName() + "." + name + " is a "
					+ field.getType().getName() + " and not a " + declaredAs.getName());
		}

		field.setAccessible(true);
		MethodHandle handle = lookup.unreflectGetter(field);

		return java.lang.reflect.Modifier.isStatic(field.getModifiers())
				? handle.asType(MethodType.methodType(as))
				: handle.asType(MethodType.methodType(as, Object.class));
	}

	/** A handle hands back whatever its target threw; everything here declares nothing checked. */
	private static RuntimeException thrown(Throwable e) {
		if (e instanceof RuntimeException runtime) {
			throw runtime;
		}

		if (e instanceof Error error) {
			throw error;
		}

		return new IllegalStateException(e);
	}

	// PackChain

	/** The far terrain's draw of the chain being drawn, or null while no pack is. */
	static Object distant() {
		try {
			return (Object) distant.invokeExact();
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static void beginFrame(Object chain) {
		try {
			beginFrame.invokeExact(chain);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static boolean openTargets(Object chain, GpuDevice device) {
		try {
			return (boolean) openTargets.invokeExact(chain, device);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static boolean drawable(Object chain) {
		try {
			return (boolean) drawable.invokeExact(chain);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	// DistantDraw

	static boolean read(Object draw) {
		try {
			return (boolean) read.invokeExact(draw);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	@SuppressWarnings("unchecked")
	static Map<String, Object> programs(Object draw) {
		try {
			return (Map<String, Object>) (Map<?, ?>) (Map) programs.invokeExact(draw);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	@SuppressWarnings("unchecked")
	static Set<String> refused(Object draw) {
		try {
			return (Set<String>) (Set) refused.invokeExact(draw);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static Object owner(Object draw) {
		try {
			return (Object) owner.invokeExact(draw);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static Object values(Object draw) {
		try {
			return (Object) values.invokeExact(draw);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static GpuTexture depth(Object draw) {
		try {
			return (GpuTexture) depth.invokeExact(draw);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static GpuTextureView depthView(Object draw) {
		try {
			return (GpuTextureView) depthView.invokeExact(draw);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static boolean drew(Object draw) {
		try {
			return (boolean) drew.invokeExact(draw);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static boolean broken(Object draw) {
		try {
			return (boolean) broken.invokeExact(draw);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static boolean chainRuns(Object draw) {
		try {
			return (boolean) chainRuns.invokeExact(draw);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static String place(Object draw) {
		try {
			return (String) place.invokeExact(draw);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static Path packPath(Object draw) {
		try {
			return (Path) packPath.invokeExact(draw);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static Map<?, ?> chosen(Object draw) {
		try {
			return (Map) chosen.invokeExact(draw);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static String profile(Object draw) {
		try {
			return (String) profile.invokeExact(draw);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static int load(Object draw) {
		try {
			return (int) load.invokeExact(draw);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static Object chainTargets(Object draw) {
		try {
			return (Object) chainTargets.invokeExact(draw);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static Object targets(Object draw) {
		try {
			return (Object) targets.invokeExact(draw);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static boolean ensureDepth(Object draw, GpuDevice device, RenderTarget main) {
		try {
			return (boolean) ensureDepth.invokeExact(draw, device, main);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	/** Where a program's outputs belong, or null where the pack asked for targets it cannot share. */
	static List<?> writes(Object draw, Object element, Object loaded)
			throws ReflectiveOperationException {
		return (List<?>) invoke(writes, draw, element, loaded);
	}

	// DistantProgram

	static Object of(Object loaded, Object element, List<String> carried, Object values, int load,
			List<?> writes, Object chainTargets, Object targets, boolean chainRuns)
			throws ReflectiveOperationException {
		return invoke(of, null, loaded, element, carried, values, load, writes, chainTargets, targets,
				chainRuns);
	}

	static RenderPipeline prepare(Object program, GpuDevice device, Matrix4fc projection) {
		try {
			return (RenderPipeline) prepare.invokeExact(program, device, projection);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static boolean plain(Object program) {
		try {
			return (boolean) plain.invokeExact(program);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static RenderPassDescriptor descriptor(Object program, GpuTextureView colour,
			GpuTextureView depth) {
		try {
			return (RenderPassDescriptor) descriptor.invokeExact(program, colour, depth);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static void bind(Object program, RenderPass pass) {
		try {
			bind.invokeExact(program, pass);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static void release(Object program) {
		try {
			release.invokeExact(program);
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	// DistantMesh

	static VertexFormat format(List<String> carried) throws ReflectiveOperationException {
		return (VertexFormat) invoke(format, null, carried);
	}

	// DhLods

	/**
	 * Whether Vitrail really stands in DH's terrain pass on the frame being drawn, which its own
	 * {@code usable} does not say: the road can be open for many frames before DH has bound a
	 * renderer to stand in front of. The boxes are drawn from inside the call that substitute
	 * receives, so boxes held off without it are boxes missing from the sky.
	 */
	static boolean standing() {
		try {
			if (!(boolean) usable.invokeExact()) {
				return false;
			}

			Object stand = (Object) substitute.invokeExact();
			Object renderer = (Object) lodRenderer.invokeExact();
			Field field = (Field) rendererField.invokeExact();

			return stand != null && renderer != null && field != null
					&& field.get(renderer) == stand;
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	static boolean usable() {
		try {
			return (boolean) usable.invokeExact();
		} catch (Throwable e) {
			throw thrown(e);
		}
	}

	/** {@code Method.invoke} with the target's own failure handed on rather than wrapped. */
	private static Object invoke(Method method, Object on, Object... args)
			throws ReflectiveOperationException {
		try {
			return method.invoke(on, args);
		} catch (InvocationTargetException e) {
			if (e.getCause() instanceof RuntimeException runtime) {
				throw runtime;
			}

			if (e.getCause() instanceof Error error) {
				throw error;
			}

			throw e;
		}
	}
}
