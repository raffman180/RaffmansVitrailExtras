package com.raffman.vitrailextras.audit;

import com.raffman.vitrailextras.compat.HookGuard;
import com.raffman.vitrailextras.dh.TranslationRehearsal;
import com.raffman.vitrailextras.dh.VitrailBridge;
import com.raffman.vitrailextras.sodium.SodiumAdapter;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.util.CheckClassAdapter;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The build's check that every hook of this add-on still has something to hold on to, read off
 * the official jars and nothing else. It starts no game and loads no mixin: it reads class files.
 * <p>
 * Five things are checked, and any but the fourth failing fails the build.
 * <ol>
 * <li>Every mixin of this add-on, against every jar that carries its target: the class, each
 * method an injector names, the shape its handler has to have, and the instruction its
 * {@code @At} points at, counted up to its ordinal.</li>
 * <li>The reflective roads into Vitrail, by walking {@code VitrailBridge.resolve} itself.</li>
 * <li>The reflective roads into Distant Horizons, by walking {@code DhObjects.resolve} against
 * each build of that mod handed over.</li>
 * <li>What Vitrail's own mixin into Sodium's chunk renderer meets in each Sodium handed over,
 * before and after {@code SodiumAdapter} has been at the class. That one is reported and not
 * failed on where nothing needs doing: a Sodium that Vitrail fits is left as it comes.</li>
 * <li>A program the shape of a pack's {@code dh_terrain}, translated as {@code dh_generic} by
 * Vitrail's own translator with this add-on's head in the place of the far terrain's
 * ({@code TranslationRehearsal}).</li>
 * </ol>
 */
public final class HookAudit {

	private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
	private static final String INJECTION = "Lorg/spongepowered/asm/mixin/injection/";
	private static final String EXTRAS = "Lcom/llamalad7/mixinextras/";
	private static final String INJECT = INJECTION + "Inject;";
	private static final String SUGAR = EXTRAS + "sugar/";
	private static final String LOCAL = SUGAR + "Local;";
	private static final String CALLBACK =
			"org/spongepowered/asm/mixin/injection/callback/CallbackInfo";
	private static final String VITRAIL_SODIUM_MIXIN =
			"dev/vitrail/mixin/sodium/MixinShaderChunkRenderer";
	private static final String SHADER_CHUNK_RENDERER =
			"net/caffeinemc/mods/sodium/client/render/chunk/ShaderChunkRenderer";

	private final List<String> lines = new ArrayList<>();
	private int failures;
	private int passes;

	/** One jar handed to the audit, with the classes read out of it as they are asked for. */
	private static final class Jar implements AutoCloseable {

		final Path path;
		final String label;
		private final ZipFile zip;
		private final Map<String, ClassNode> read = new LinkedHashMap<>();

		Jar(Path path) throws IOException {
			this.path = path;
			this.zip = new ZipFile(path.toFile());
			this.label = label(path, this.zip);
		}

		private static String label(Path path, ZipFile zip) throws IOException {
			ZipEntry toml = zip.getEntry("META-INF/neoforge.mods.toml");
			if (toml != null) {
				try (InputStream in = zip.getInputStream(toml)) {
					String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
					Matcher id = Pattern.compile("(?m)^\\s*modId\\s*=\\s*\"([^\"]+)\"").matcher(text);
					Matcher version =
							Pattern.compile("(?m)^\\s*version\\s*=\\s*\"([^\"]+)\"").matcher(text);
					if (id.find() && version.find()) {
						return id.group(1) + " " + version.group(1);
					}
				}
			}

			return path.getFileName().toString();
		}

		ClassNode node(String internalName) throws IOException {
			if (this.read.containsKey(internalName)) {
				return this.read.get(internalName);
			}

			ClassNode node = null;
			ZipEntry entry = this.zip.getEntry(internalName + ".class");
			if (entry != null) {
				try (InputStream in = this.zip.getInputStream(entry)) {
					node = new ClassNode();
					new ClassReader(in).accept(node, ClassReader.SKIP_DEBUG);
				}
			}

			this.read.put(internalName, node);

			return node;
		}

		@Override
		public void close() throws IOException {
			this.zip.close();
		}
	}

	public static void main(String[] args) throws Exception {
		Path classes = null;
		Path config = null;
		Path report = null;
		List<Path> mods = new ArrayList<>();
		List<Path> sodiums = new ArrayList<>();
		for (int index = 0; index + 1 < args.length; index += 2) {
			switch (args[index]) {
				case "--classes" -> classes = Path.of(args[index + 1]);
				case "--config" -> config = Path.of(args[index + 1]);
				case "--report" -> report = Path.of(args[index + 1]);
				case "--mod" -> mods.add(Path.of(args[index + 1]));
				case "--sodium" -> sodiums.add(Path.of(args[index + 1]));
				default -> throw new IllegalArgumentException(args[index]);
			}
		}

		HookAudit audit = new HookAudit();
		List<Jar> jars = new ArrayList<>();
		for (Path path : mods) {
			jars.add(new Jar(path));
		}

		List<Jar> sodiumJars = new ArrayList<>();
		for (Path path : sodiums) {
			Jar jar = new Jar(path);
			jars.add(jar);
			sodiumJars.add(jar);
		}

		audit.say("Hook audit of Raffman's Vitrail Extras");
		for (Jar jar : jars) {
			audit.say("  reads " + jar.label + "  (" + jar.path.getFileName() + ")");
		}

		audit.mixins(classes, config, jars);
		audit.guard(jars, sodiumJars);
		audit.bridge();
		audit.distantHorizons(jars);
		audit.sodium(jars, sodiumJars);
		audit.translation(report);

		audit.say("");
		audit.say(audit.passes + " checks passed, " + audit.failures + " failed");
		if (report != null) {
			Files.createDirectories(report.getParent());
			Files.write(report, audit.lines, StandardCharsets.UTF_8);
		}

		audit.lines.forEach(System.out::println);
		for (Jar jar : jars) {
			jar.close();
		}

		if (audit.failures > 0) {
			System.exit(1);
		}
	}

	private void say(String line) {
		this.lines.add(line);
	}

	private void pass(String what) {
		this.passes++;
		this.lines.add("  [ ok ] " + what);
	}

	private void fail(String what) {
		this.failures++;
		this.lines.add("  [FAIL] " + what);
	}

	private void note(String what) {
		this.lines.add("  [note] " + what);
	}

	// 1. This add-on's mixins.

	private void mixins(Path classes, Path config, List<Jar> jars) throws IOException {
		String json = Files.readString(config);
		Matcher pack = Pattern.compile("\"package\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
		if (!pack.find()) {
			fail("the mixin config names no package");

			return;
		}

		Matcher list = Pattern.compile("\"client\"\\s*:\\s*\\[([^\\]]*)\\]").matcher(json);
		if (!list.find()) {
			fail("the mixin config lists no client mixins");

			return;
		}

		Matcher names = Pattern.compile("\"([^\"]+)\"").matcher(list.group(1));
		while (names.find()) {
			String name = (pack.group(1) + "." + names.group(1)).replace('.', '/');
			Path file = classes.resolve(name + ".class");
			say("");
			say("Mixin " + names.group(1));
			if (!Files.isRegularFile(file)) {
				fail("listed in the config and not compiled: " + file);
				continue;
			}

			ClassNode mixin = new ClassNode();
			new ClassReader(Files.readAllBytes(file)).accept(mixin, ClassReader.SKIP_DEBUG);
			for (String target : targets(mixin)) {
				boolean found = false;
				for (Jar jar : jars) {
					ClassNode node = jar.node(target);
					if (node != null) {
						found = true;
						say(" against " + target.substring(target.lastIndexOf('/') + 1) + " of "
								+ jar.label);
						check(mixin, node, true);
					}
				}

				if (!found) {
					fail("target class " + target + " is in none of the jars");
				}
			}
		}
	}

	private static List<String> targets(ClassNode mixin) {
		List<String> targets = new ArrayList<>();
		for (AnnotationNode annotation : annotations(mixin.visibleAnnotations,
				mixin.invisibleAnnotations)) {
			if (!MIXIN.equals(annotation.desc)) {
				continue;
			}

			Object named = value(annotation, "targets");
			if (named instanceof List<?> all) {
				all.forEach(one -> targets.add(String.valueOf(one).replace('.', '/')));
			}

			Object typed = value(annotation, "value");
			if (typed instanceof List<?> all) {
				all.forEach(one -> targets.add(((Type) one).getInternalName()));
			}
		}

		return targets;
	}

	/**
	 * Holds every injector of one mixin against one target class.
	 *
	 * @param strict whether a miss is a failure of this audit, or only something to report
	 * @return whether every injector found what it needs
	 */
	private boolean check(ClassNode mixin, ClassNode target, boolean strict) {
		boolean all = true;
		for (MethodNode handler : mixin.methods) {
			for (AnnotationNode injector : annotations(handler.visibleAnnotations,
					handler.invisibleAnnotations)) {
				if (!injector.desc.startsWith(INJECTION) && !injector.desc.startsWith(EXTRAS)) {
					continue;
				}

				if (!(value(injector, "method") instanceof List<?> methods)) {
					continue;
				}

				String kind = injector.desc.substring(injector.desc.lastIndexOf('/') + 1,
						injector.desc.length() - 1);
				for (Object method : methods) {
					String problem = injector(handler, injector, String.valueOf(method), target);
					String what = "@" + kind + " " + handler.name + " -> " + method;
					if (problem == null) {
						pass(what);
					} else if (strict) {
						all = false;
						fail(what + ": " + problem);
					} else {
						all = false;
						note(what + ": " + problem);
					}
				}
			}
		}

		return all;
	}

	/** One injector against one method name; null where it lands. */
	private static String injector(MethodNode handler, AnnotationNode injector, String method,
			ClassNode target) {
		String name = method.contains("(") ? method.substring(0, method.indexOf('(')) : method;
		String descriptor = method.contains("(") ? method.substring(method.indexOf('(')) : null;
		List<MethodNode> named = new ArrayList<>();
		for (MethodNode candidate : target.methods) {
			if (candidate.name.equals(name)
					&& (descriptor == null || candidate.desc.equals(descriptor))) {
				named.add(candidate);
			}
		}

		if (named.isEmpty()) {
			return "no method " + method + " in " + target.name;
		}

		// A method named by name alone is the FIRST of that name in the class and no other
		// (MemberInfo.configure, TargetSelectors.findRootTargets); a quantifier takes them all.
		boolean every = method.endsWith("*") || method.endsWith("+");
		List<MethodNode> fitting = every ? named : List.of(named.get(0));
		for (MethodNode candidate : fitting) {
			String shape = shape(handler, injector, candidate);
			if (shape != null) {
				return shape;
			}
		}

		int landed = 0;
		String missed = null;
		for (MethodNode candidate : fitting) {
			String at = at(injector, candidate);
			if (at == null) {
				landed++;
			} else {
				missed = at;
			}
		}

		return landed > 0 ? null : missed;
	}

	/** Whether the handler has the shape this target asks of it; null where it has. */
	private static String shape(MethodNode handler, AnnotationNode injector, MethodNode target) {
		boolean handlerStatic = (handler.access & Opcodes.ACC_STATIC) != 0;
		boolean targetStatic = (target.access & Opcodes.ACC_STATIC) != 0;
		if (handlerStatic != targetStatic) {
			return "the handler is " + (handlerStatic ? "static" : "not static") + " and "
					+ target.name + target.desc + " is " + (targetStatic ? "static" : "not");
		}

		Type[] taken = Type.getArgumentTypes(handler.desc);
		List<Type> plain = new ArrayList<>();
		List<Type> byType = new ArrayList<>();
		for (int index = 0; index < taken.length; index++) {
			if (sugared(handler, index, taken.length)) {
				byType.add(taken[index]);
			} else {
				plain.add(taken[index]);
			}
		}

		Type[] has = Type.getArgumentTypes(target.desc);
		for (Type asked : byType) {
			long count = Arrays.stream(has).filter(asked::equals).count();
			if (count != 1) {
				return target.name + target.desc + " has " + count + " arguments of type "
						+ asked.getClassName() + " for @Local to pick";
			}
		}

		if (!INJECT.equals(injector.desc) || value(injector, "locals") != null) {
			return null;
		}

		boolean returns = Type.getReturnType(target.desc).getSort() != Type.VOID;
		String callback = CALLBACK + (returns ? "Returnable" : "");
		List<Type> whole = new ArrayList<>(Arrays.asList(has));
		whole.add(Type.getObjectType(callback));
		if (plain.equals(whole) || plain.equals(List.of(Type.getObjectType(callback)))) {
			return null;
		}

		return "the handler takes " + plain + " and " + target.name + " needs " + whole;
	}

	private static boolean sugared(MethodNode handler, int index, int count) {
		for (List<AnnotationNode>[] all : List.of(
				handler.visibleParameterAnnotations == null
						? new List[0] : handler.visibleParameterAnnotations,
				handler.invisibleParameterAnnotations == null
						? new List[0] : handler.invisibleParameterAnnotations)) {
			// javac leaves the array as long as the argument list for a method of a top level class.
			int at = index - (count - all.length);
			if (at < 0 || at >= all.length || all[at] == null) {
				continue;
			}

			for (AnnotationNode annotation : all[at]) {
				if (annotation.desc.startsWith(SUGAR)) {
					return true;
				}
			}
		}

		return false;
	}

	/** Whether the injector's {@code @At} points at something in this method; null where it does. */
	private static String at(AnnotationNode injector, MethodNode target) {
		Object at = value(injector, "at");
		List<?> points = at instanceof List<?> several ? several : at == null ? List.of() : List.of(at);
		for (Object point : points) {
			AnnotationNode node = (AnnotationNode) point;
			String kind = String.valueOf(value(node, "value"));
			String aimed = (String) value(node, "target");
			int ordinal = value(node, "ordinal") instanceof Integer number ? number : -1;
			int opcode = value(node, "opcode") instanceof Integer number ? number : -1;
			if (!kind.equals("INVOKE") && !kind.equals("FIELD")) {
				// HEAD, RETURN and TAIL are in every method.
				continue;
			}

			int found = 0;
			for (AbstractInsnNode instruction : target.instructions) {
				if (kind.equals("INVOKE") && instruction instanceof MethodInsnNode call
						&& aimed.equals("L" + call.owner + ";" + call.name + call.desc)) {
					found++;
				}

				if (kind.equals("FIELD") && instruction instanceof FieldInsnNode access
						&& aimed.equals("L" + access.owner + ";" + access.name + ":" + access.desc)
						&& (opcode < 0 || opcode == access.getOpcode())) {
					found++;
				}
			}

			if (found <= Math.max(ordinal, 0)) {
				return target.name + target.desc + " has " + found + " of " + kind + " " + aimed
						+ (ordinal >= 0 ? " and ordinal " + ordinal + " was asked for" : "");
			}
		}

		return null;
	}

	@SafeVarargs
	private static List<AnnotationNode> annotations(List<AnnotationNode>... lists) {
		List<AnnotationNode> all = new ArrayList<>();
		for (List<AnnotationNode> list : lists) {
			if (list != null) {
				all.addAll(list);
			}
		}

		return all;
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

	// The guard that decides in the game whether the hooks are applied at all.

	private void guard(List<Jar> jars, List<Jar> sodiumJars) throws IOException {
		for (Jar jar : jars) {
			if (jar.node("dev/vitrail/Vitrail") == null) {
				continue;
			}

			say("");
			say("HookGuard against " + jar.label);
			String far = HookGuard.misfit(HookGuard.FAR_OBJECTS, jar::node);
			String bind = HookGuard.misfit(HookGuard.TERRAIN_BIND, jar::node);
			if (far == null) {
				pass("everything the hooks for DH's boxes hold on to is there (" + HookGuard.FAR_OBJECTS.size() + " members)");
			} else {
				fail("the hooks for DH's boxes would be kept out: " + far);
			}

			if (bind == null) {
				pass("TerrainDraw.bind is as the Sodium compatibility hooks it");
			} else {
				fail("the hook into TerrainDraw.bind would be kept out: " + bind);
			}

			if (HookGuard.drawsFarObjects(jar::node) || HookGuard.fitsNewSodium(jar::node)) {
				note("this Vitrail does part of the add-on's work itself, and the add-on would stand down for it");
			} else {
				pass("this Vitrail does none of the add-on's work itself");
			}
		}

		for (Jar jar : sodiumJars) {
			String render = HookGuard.renderMisfit(jar::node);
			if (render == null) {
				pass("render of " + jar.label + " carries the two arguments asked for by type");
			} else {
				fail("the hooks into render of " + jar.label + " would be kept out: " + render);
			}
		}
	}

	// 2. The roads into Vitrail.

	private void bridge() {
		say("");
		say("Reflective roads into Vitrail (VitrailBridge.resolve)");
		try {
			VitrailBridge.resolve(HookAudit.class.getClassLoader());
			pass("every member is where it is expected");
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			fail(String.valueOf(e));
		}

		try {
			Class<?> vertex = Class.forName("dev.vitrail.glsl.DistantVertex", false,
					HookAudit.class.getClassLoader());
			Object prologue = vertex.getField("PROLOGUE").get(null);
			Object block = vertex.getField("SECTION_BLOCK").get(null);
			pass("the far terrain's head is called " + prologue + " and its block " + block);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			fail("Vitrail's names for the far terrain's head: " + e);
		}

		try {
			Class.forName("dev.vitrail.dh.DhObjects", false, HookAudit.class.getClassLoader());
			note("this Vitrail carries its own DhObjects, so the feature would stand down");
		} catch (ClassNotFoundException e) {
			pass("this Vitrail does not draw DH's generic objects itself");
		}
	}

	// 3. The roads into Distant Horizons, once for each build handed over.

	private void distantHorizons(List<Jar> jars) throws IOException {
		for (Jar jar : jars) {
			if (jar.node("com/seibel/distanthorizons/api/DhApi") == null) {
				continue;
			}

			say("");
			say("Reflective roads into " + jar.label + " (DhObjects.resolve)");
			List<URL> urls = new ArrayList<>();
			urls.add(jar.path.toUri().toURL());
			for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
				// Every other build of DH out of the way, so that this one is the one read.
				if (!entry.isEmpty() && !new File(entry).getName().startsWith("distanthorizons")) {
					urls.add(new File(entry).toURI().toURL());
				}
			}

			try (URLClassLoader loader = new URLClassLoader(urls.toArray(new URL[0]),
					ClassLoader.getPlatformClassLoader())) {
				Class<?> objects = Class.forName("com.raffman.vitrailextras.dh.DhObjects", true, loader);
				objects.getMethod("resolve", ClassLoader.class).invoke(null, loader);
				pass("every member of the generic object renderer is where it is expected");
				if (Boolean.TRUE.equals(objects.getMethod("eventReachable").invoke(null))) {
					pass("DH's event for one generic object is reachable");
				} else {
					note("DH's event for one generic object could not be opened outside the game");
				}

				Class<?> delayed = Class.forName("com.seibel.distanthorizons.api.DhApi$Delayed",
						false, loader);
				Class<?> rendering = delayed.getField("configs").getType().getMethod("graphics")
						.getReturnType().getMethod("genericRendering").getReturnType();
				Class<?> value = rendering.getMethod("renderingEnabled").getReturnType();
				value.getMethod("getTrueValue");
				value.getMethod("clearValue");
				pass("the switch for DH's own drawing of them is where it is expected");
			} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
				Throwable cause = e.getCause() == null ? e : e.getCause();
				fail(String.valueOf(cause));
			}
		}
	}

	// 5. A dh_generic program through Vitrail's own translator.

	private void translation(Path report) throws IOException {
		say("");
		say("A far terrain program translated as dh_generic by Vitrail's own translator");
		TranslationRehearsal.Outcome outcome = TranslationRehearsal.run();
		outcome.notes().forEach(this::note);
		if (outcome.problems().isEmpty()) {
			pass("the stage declares the boxes' elements and none of the terrain's, only the ones "
					+ "read, and is far terrain again with the switch not thrown");
		} else {
			outcome.problems().forEach(this::fail);
		}

		if (report != null && !outcome.vertexStage().isEmpty()) {
			Path stage = report.resolveSibling("hook-audit-dh_generic.vsh");
			Files.createDirectories(stage.getParent());
			Files.writeString(stage, outcome.vertexStage());
			note("the translated vertex stage is in " + stage.getFileName());
		}
	}

	// 4. Vitrail's own mixin into Sodium's chunk renderer.

	private void sodium(List<Jar> jars, List<Jar> sodiumJars) throws IOException {
		ClassNode vitrail = null;
		for (Jar jar : jars) {
			if (jar.node(VITRAIL_SODIUM_MIXIN) != null) {
				vitrail = jar.node(VITRAIL_SODIUM_MIXIN);
			}
		}

		if (vitrail == null) {
			say("");
			note("no Vitrail jar with MixinShaderChunkRenderer was handed over");

			return;
		}

		for (Jar jar : sodiumJars) {
			ClassNode renderer = jar.node(SHADER_CHUNK_RENDERER);
			if (renderer == null) {
				continue;
			}

			say("");
			say("Vitrail's MixinShaderChunkRenderer against " + jar.label);
			say(" as the two come");
			boolean fits = check(vitrail, renderer, false);

			// A fresh reading, the rehearsal changing the class it is handed.
			ClassNode adapted = new ClassNode();
			try (ZipFile zip = new ZipFile(jar.path.toFile());
					InputStream in = zip.getInputStream(
							zip.getEntry(SHADER_CHUNK_RENDERER + ".class"))) {
				new ClassReader(in).accept(adapted, ClassReader.EXPAND_FRAMES);
			}

			SodiumAdapter.Plan plan = SodiumAdapter.rehearse(adapted, vitrail);
			if (plan.nothing()) {
				if (fits) {
					pass("nothing to adapt, and nothing is");
				} else {
					fail("Vitrail's mixin does not fit and the adapter sees nothing to do");
				}

				continue;
			}

			if (!plan.unfit().isEmpty()) {
				plan.unfit().forEach(this::note);
				fail("Vitrail's mixin does not fit in a way the adapter can mend");
				continue;
			}

			say(" with SodiumAdapter's " + plan.changes().size() + " change(s)");
			for (SodiumAdapter.Change one : plan.changes()) {
				say("   " + one.name() + one.asked() + "  " + one.kind()
						+ (one.sampler() && one.kind() == SodiumAdapter.Kind.PASSED_BY
								? " (the sampler comes from render instead)" : ""));
			}

			// Held against the class as Mixin's injectors meet it.
			if (check(vitrail, adapted, false)) {
				pass("every injector of Vitrail's mixin now lands");
			} else {
				fail("Vitrail's mixin still does not fit after the adapter");
			}

			verify(adapted, jar);
		}
	}

	/** Writes the adapted class and has ASM walk every method of it for a broken stack. */
	private void verify(ClassNode adapted, Jar jar) throws IOException {
		ClassWriter writer = new ClassWriter(0);
		adapted.accept(writer);
		List<URL> urls = new ArrayList<>();
		urls.add(jar.path.toUri().toURL());
		for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
			if (!entry.isEmpty()) {
				urls.add(new File(entry).toURI().toURL());
			}
		}

		StringWriter problems = new StringWriter();
		try (URLClassLoader loader = new URLClassLoader(urls.toArray(new URL[0]),
				ClassLoader.getPlatformClassLoader())) {
			CheckClassAdapter.verify(new ClassReader(writer.toByteArray()), loader, false,
					new PrintWriter(problems));
		} catch (RuntimeException | LinkageError e) {
			problems.append(String.valueOf(e));
		}

		if (problems.toString().isBlank()) {
			pass("the adapted class passes ASM's verifier");
		} else {
			fail("the adapted class does not verify: "
					+ problems.toString().lines().findFirst().orElse(""));
		}
	}
}
