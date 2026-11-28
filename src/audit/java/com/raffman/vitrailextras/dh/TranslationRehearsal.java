package com.raffman.vitrailextras.dh;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Translates a far terrain program as a {@code dh_generic} one through the official Vitrail jar,
 * outside the game, and looks at what comes out. Part of the build's audit.
 * <p>
 * No mixin runs outside the game, so the three hooks of {@code DistantVertexMixin} are woven into
 * Vitrail's class here by hand, each the same few instructions Mixin would write: ask
 * {@link ObjectTranslation#active}, and hand back the boxes' answer where it says yes. Everything
 * behind those hooks is Vitrail's own translator, unchanged, reading a program the shape a pack
 * writes its {@code dh_terrain} in. What is held to is that the stage it writes declares the
 * elements of the boxes' own buffer and none of the terrain's, only the ones the body reads, that
 * the wrapper calls the head, and that the same program still comes out as far terrain when the
 * switch is not thrown.
 */
public final class TranslationRehearsal {

	private static final String VERTEX_CLASS = "dev.vitrail.glsl.DistantVertex";
	private static final String HOOKS = "com/raffman/vitrailextras/dh/ObjectTranslation";

	private static final String FRAGMENT = """
			#version 120
			varying vec4 color;
			varying vec3 normal;
			varying vec2 lmCoord;
			void main() {
				/* DRAWBUFFERS:0 */
				gl_FragData[0] = color * vec4(normal * 0.5 + 0.5, 1.0) * lmCoord.y;
			}
			""";

	private final List<String> problems = new ArrayList<>();
	private final List<String> notes = new ArrayList<>();
	private String vertexStage = "";

	private TranslationRehearsal() {
	}

	public record Outcome(List<String> problems, List<String> notes, String vertexStage) {
	}

	private static String vertex(String colour, String material) {
		return """
				#version 120
				uniform mat4 dhProjection;
				uniform mat4 gbufferModelViewInverse;
				varying vec4 color;
				varying vec3 normal;
				varying vec2 lmCoord;
				void main() {
					color = %s;
					normal = normalize(gl_NormalMatrix * gl_Normal);
					lmCoord = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
					%s
					vec4 position = gbufferModelViewInverse * gl_ModelViewMatrix * gl_Vertex;
					gl_Position = dhProjection * gl_ModelViewMatrix * position;
				}
				""".formatted(colour, material);
	}

	public static Outcome run() {
		TranslationRehearsal rehearsal = new TranslationRehearsal();
		try {
			rehearsal.rehearse();
		} catch (ReflectiveOperationException | RuntimeException | LinkageError | IOException e) {
			Throwable cause = e.getCause() == null ? e : e.getCause();
			rehearsal.problems.add("the rehearsal did not run through: " + cause);
		}

		return new Outcome(rehearsal.problems, rehearsal.notes, rehearsal.vertexStage);
	}

	private void rehearse() throws ReflectiveOperationException, IOException {
		ClassLoader loader = new Weaving(TranslationRehearsal.class.getClassLoader());
		Vitrail vitrail = new Vitrail(loader);

		// A stage that reads everything a box can answer.
		String full = vertex("gl_Color", "if (dhMaterialId == 1) color.rgb *= 0.5;");
		String text = translate(vitrail, full, true);
		this.vertexStage = text;
		require(text, "in vec3 " + ObjectVertex.POSITION + ";", true);
		require(text, "in vec4 " + ObjectVertex.COLOUR + ";", true);
		require(text, "in uint " + ObjectVertex.MATERIAL + ";", true);
		require(text, "uniform " + ObjectVertex.BLOCK + " {", true);
		require(text, "vec3 " + ObjectVertex.OBJECT_OFFSET + ";", true);
		require(text, "ofDistantVertex();", true);
		require(text, "gl_VertexIndex % 24", true);
		// Nothing of the terrain's own mesh, and both texture matrices answering the identity.
		require(text, "of_SectionOffset", false);
		require(text, "ofDistantNudge", false);
		require(text, "TextureMatrix", false);
		if (Pattern.compile("\\bmeta\\b").matcher(text).find()) {
			this.problems.add("the boxes' stage still reads the terrain's meta element");
		}

		// A stage that reads neither the colour nor the material declares neither.
		String bare = vertex("vec4(1.0)", "");
		ObjectTranslation.begin();
		Object reads;
		try {
			reads = vitrail.reads(bare);
		} finally {
			ObjectTranslation.end();
		}

		if (!Set.of(ObjectVertex.POSITION).equals(reads)) {
			this.problems.add("a stage reading only the position is said to read " + reads);
		}

		String lean = translate(vitrail, bare, true);
		require(lean, "in vec4 " + ObjectVertex.COLOUR + ";", false);
		require(lean, "in uint " + ObjectVertex.MATERIAL + ";", false);
		require(lean, "in vec3 " + ObjectVertex.POSITION + ";", true);

		// And with the switch not thrown the very same program is far terrain, untouched.
		String terrain = translate(vitrail, full, false);
		require(terrain, "in uvec3 vPosition;", true);
		require(terrain, "of_SectionOffset", true);
		require(terrain, ObjectVertex.POSITION, false);

		try {
			Object format = ObjectMesh.format(List.of(ObjectVertex.POSITION, ObjectVertex.COLOUR,
					ObjectVertex.MATERIAL));
			this.notes.add("the boxes' vertex format builds: " + format);
		} catch (RuntimeException | LinkageError e) {
			this.notes.add("the boxes' vertex format could not be built outside the game: " + e);
		}
	}

	private String translate(Vitrail vitrail, String vertex, boolean boxes)
			throws ReflectiveOperationException {
		if (boxes) {
			ObjectTranslation.begin();
		}

		try {
			return vitrail.translate(vertex, FRAGMENT);
		} finally {
			if (boxes) {
				ObjectTranslation.end();
			}
		}
	}

	private void require(String text, String piece, boolean present) {
		if (text.contains(piece) != present) {
			this.problems.add("the translated stage " + (present ? "lacks" : "still has") + " \""
					+ piece + "\"");
		}
	}

	/** Vitrail's translator, reached through the weaving loader and so by name. */
	private static final class Vitrail {

		private final Class<?> unitType;
		private final Object noStats;
		private final Class<?> stageType;
		private final Object distant;
		private final Object alphaOff;
		private final Method reads;
		private final Method translate;

		Vitrail(ClassLoader loader) throws ReflectiveOperationException {
			this.unitType = loader.loadClass("dev.vitrail.pack.source.IncludeExpander$ExpandedUnit");
			Class<?> stats = loader.loadClass("dev.vitrail.pack.source.ExpansionStats");
			this.noStats = stats.getField("NONE").get(null);
			this.stageType = loader.loadClass("dev.vitrail.pack.model.ProgramStage");
			Class<?> inputs = loader.loadClass("dev.vitrail.glsl.VertexInputs");
			this.distant = inputs.getField("DISTANT").get(null);
			Class<?> alpha = loader.loadClass("dev.vitrail.pack.model.AlphaTest");
			this.alphaOff = alpha.getField("OFF").get(null);
			Class<?> translator = loader.loadClass("dev.vitrail.glsl.ProgramTranslator");
			this.reads = translator.getMethod("reads", this.unitType, inputs, alpha, boolean.class,
					String.class, Map.class);
			this.translate = translator.getMethod("translate", Map.class, inputs, List.class, alpha,
					boolean.class, String.class, Map.class);
		}

		private Object unit(String entry, String text) throws ReflectiveOperationException {
			List<String> lines = text.lines().toList();
			BitSet live = new BitSet();
			live.set(0, lines.size());

			return this.unitType.getConstructors()[0].newInstance(entry, lines, "120", this.noStats,
					live, Map.of());
		}

		Object reads(String vertex) throws ReflectiveOperationException {
			return this.reads.invoke(null, unit("dh_generic.vsh", vertex), this.distant, this.alphaOff,
					false, "dh_generic", Map.of());
		}

		@SuppressWarnings({"unchecked", "rawtypes"})
		String translate(String vertex, String fragment) throws ReflectiveOperationException {
			Object vertexStage = Enum.valueOf((Class) this.stageType, "VERTEX");
			Object fragmentStage = Enum.valueOf((Class) this.stageType, "FRAGMENT");
			Map units = new EnumMap(this.stageType);
			units.put(vertexStage, unit("dh_generic.vsh", vertex));
			units.put(fragmentStage, unit("dh_generic.fsh", fragment));

			Set<String> reads = (Set<String>) this.reads.invoke(null, units.get(vertexStage),
					this.distant, this.alphaOff, false, "dh_generic", Map.of());
			// Vitrail's own road from what a stage reads to what it declares, hooked like the rest.
			Class<?> vertexHead = this.reads.getDeclaringClass().getClassLoader().loadClass(VERTEX_CLASS);
			List<String> carried =
					(List<String>) vertexHead.getMethod("carried", Set.class).invoke(null, reads);
			Object program = this.translate.invoke(null, units, this.distant, carried, this.alphaOff,
					false, "dh_generic", Map.of());
			Map<?, ?> stages = (Map<?, ?>) program.getClass().getMethod("stages").invoke(program);
			Object stage = stages.get(vertexStage);

			return (String) stage.getClass().getMethod("text").invoke(stage);
		}
	}

	/**
	 * Loads Vitrail's classes itself, off the jar the build compiles against, with the three hooks
	 * woven into {@code DistantVertex}. Everything else comes from the loader above it.
	 */
	private static final class Weaving extends ClassLoader {

		Weaving(ClassLoader parent) {
			super(parent);
		}

		@Override
		protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
			if (!name.startsWith("dev.vitrail.")) {
				return super.loadClass(name, resolve);
			}

			synchronized (getClassLoadingLock(name)) {
				Class<?> loaded = findLoadedClass(name);
				if (loaded != null) {
					return loaded;
				}

				byte[] bytes;
				try (InputStream in = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
					if (in == null) {
						throw new ClassNotFoundException(name);
					}

					bytes = in.readAllBytes();
				} catch (IOException e) {
					throw new ClassNotFoundException(name, e);
				}

				if (name.equals(VERTEX_CLASS)) {
					bytes = weave(bytes);
				}

				return defineClass(name, bytes, 0, bytes.length);
			}
		}

		private static byte[] weave(byte[] bytes) {
			ClassNode node = new ClassNode();
			new ClassReader(bytes).accept(node, ClassReader.SKIP_FRAMES);
			for (MethodNode method : node.methods) {
				if (!Set.of("reads", "carried", "prologue").contains(method.name)
						|| (method.access & Opcodes.ACC_STATIC) == 0) {
					continue;
				}

				InsnList head = new InsnList();
				LabelNode on = new LabelNode();
				head.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, "active", "()Z", false));
				head.add(new JumpInsnNode(Opcodes.IFEQ, on));
				int slot = 0;
				for (Type argument : Type.getArgumentTypes(method.desc)) {
					head.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), slot));
					slot += argument.getSize();
				}

				head.add(new MethodInsnNode(Opcodes.INVOKESTATIC, HOOKS, method.name, method.desc,
						false));
				head.add(new InsnNode(Opcodes.ARETURN));
				head.add(on);
				method.instructions.insert(head);
			}

			ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
			node.accept(writer);

			return writer.toByteArray();
		}
	}
}
