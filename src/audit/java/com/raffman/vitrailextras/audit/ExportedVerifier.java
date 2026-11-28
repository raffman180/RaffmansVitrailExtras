package com.raffman.vitrailextras.audit;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Reads what the real Mixin made of the classes this add-on hooks, as {@code runMixinSmoke}
 * exported them, and holds two things to it: that every hook this add-on asks for is in the
 * class it was asked into, and that the Java virtual machine's own verifier takes the class.
 * <p>
 * The second is asked of the machine itself and not of a library: each exported class is defined
 * by a loader that finds it before the jar it came from, and then initialised. The verifier runs
 * before the first line of a static initialiser does, so a class that is refused never gets that
 * far and says {@code VerifyError}; a class that gets as far as its own initialiser and stops
 * there, wanting a game that is not running, has passed.
 */
public final class ExportedVerifier {

	/** Each target class, and the calls into this add-on Mixin has to have woven into it. */
	private static final Map<String, List<String>> EXPECTED = new TreeMap<>(Map.ofEntries(
			Map.entry("dev/vitrail/glsl/DistantVertex", List.of(
					"reads>ObjectTranslation.reads", "carried>ObjectTranslation.carried",
					"prologue>ObjectTranslation.prologue")),
			Map.entry("dev/vitrail/render/DistantMesh", List.of("format>ObjectTranslation.format")),
			Map.entry("dev/vitrail/render/DistantProgram", List.of("of>VitrailHooks.blend")),
			Map.entry("dev/vitrail/render/DistantDraw", List.of("read>VitrailHooks.onRead",
					"rotate>VitrailHooks.onRotate", "served>VitrailHooks.served",
					"record>VitrailHooks.drew", "close>VitrailHooks.onClose")),
			Map.entry("dev/vitrail/render/PackChain",
					List.of("takeDistantDepth>VitrailHooks.afterClouds")),
			Map.entry("dev/vitrail/render/TerrainDraw", List.of("bind>SodiumCompat.packBound")),
			Map.entry("dev/vitrail/pack/target/ChainPlan",
					List.of("of>NamedPrograms.with", "namedKeysOf>NamedPrograms.with")),
			Map.entry("dev/vitrail/dh/DhLods",
					List.of("handBack>VitrailHooks.handBack", "restore>VitrailHooks.handBack")),
			Map.entry("dev/vitrail/dh/DhLods$Handler", List.of("invoke>VitrailHooks.afterPass")),
			Map.entry("net/caffeinemc/mods/sodium/client/render/chunk/DefaultChunkRenderer",
					List.of("render>SodiumCompat.sampler", "render>SodiumCompat.cameraFraction")),
			Map.entry("net/caffeinemc/mods/sodium/client/render/chunk/ShaderChunkRenderer",
					List.of("compileProgram>TerrainDraw.pipeline", "begin>TerrainDraw.sampler"))));

	private ExportedVerifier() {
	}

	public static void main(String[] args) throws Exception {
		Path exported = Path.of(args[0]);
		int failures = 0;
		List<String> lines = new ArrayList<>();

		List<URL> urls = new ArrayList<>();
		urls.add(exported.toUri().toURL());
		for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
			if (!entry.isEmpty()) {
				urls.add(new File(entry).toURI().toURL());
			}
		}

		for (Map.Entry<String, List<String>> expected : EXPECTED.entrySet()) {
			Path file = exported.resolve(expected.getKey() + ".class");
			String simple = expected.getKey().substring(expected.getKey().lastIndexOf('/') + 1);
			if (!Files.isRegularFile(file)) {
				failures++;
				lines.add("[FAIL] " + simple + " was not transformed by Mixin at all");
				continue;
			}

			ClassNode node = new ClassNode();
			new ClassReader(Files.readAllBytes(file)).accept(node, ClassReader.SKIP_DEBUG);
			for (String hook : expected.getValue()) {
				String method = hook.substring(0, hook.indexOf('>'));
				String call = hook.substring(hook.indexOf('>') + 1);
				if (reaches(node, method, call)) {
					lines.add("[ ok ] " + simple + "." + method + " reaches " + call);
				} else {
					failures++;
					lines.add("[FAIL] " + simple + "." + method + " does not reach " + call);
				}
			}
		}

		// A loader of its own for each class, so that one class's failure is not another's.
		try (Stream<Path> files = Files.walk(exported)) {
			for (Path file : files.filter(path -> path.toString().endsWith(".class")).sorted().toList()) {
				String name = exported.relativize(file).toString().replace(File.separatorChar, '.');
				name = name.substring(0, name.length() - ".class".length());
				if (!EXPECTED.containsKey(name.replace('.', '/'))) {
					continue;
				}

				try (URLClassLoader loader = new URLClassLoader(urls.toArray(new URL[0]),
						ClassLoader.getPlatformClassLoader())) {
					String verdict = link(name, loader);
					if (verdict.startsWith("refused")) {
						failures++;
						lines.add("[FAIL] the JVM " + verdict + ": " + name);
					} else {
						lines.add("[ ok ] the JVM verifies " + name + " (" + verdict + ")");
					}
				}
			}
		}

		// And the translation hooks run for real, through the classes Mixin wove them into: the
		// same probe the add-on makes in the game before it relies on any of them.
		try (URLClassLoader loader = new URLClassLoader(urls.toArray(new URL[0]),
				ClassLoader.getPlatformClassLoader())) {
			Class<?> translation =
					Class.forName("com.raffman.vitrailextras.dh.ObjectTranslation", true, loader);
			Class.forName("com.raffman.vitrailextras.dh.VitrailBridge", true, loader)
					.getMethod("resolve", ClassLoader.class).invoke(null, loader);
			java.lang.reflect.Method probe = translation.getDeclaredMethod("probe");
			probe.setAccessible(true);
			java.lang.reflect.Method missing = translation.getDeclaredMethod("missing");
			missing.setAccessible(true);
			// Every handle of the bridge called once with nothing in its hands. What comes back
			// is a null pointer wherever the call site and the handle agree about their types,
			// and a WrongMethodTypeException wherever they do not, which nothing else would find
			// before a frame did.
			for (java.lang.reflect.Method road : Class
					.forName("com.raffman.vitrailextras.dh.VitrailBridge", true, loader)
					.getDeclaredMethods()) {
				if (!java.lang.reflect.Modifier.isStatic(road.getModifiers())
						|| java.lang.reflect.Modifier.isPrivate(road.getModifiers())
						|| road.getName().equals("resolve")) {
					continue;
				}

				Object[] nothing = new Object[road.getParameterCount()];
				for (int index = 0; index < nothing.length; index++) {
					Class<?> type = road.getParameterTypes()[index];
					nothing[index] = type == int.class ? (Object) 0 : type == boolean.class ? false : null;
				}

				road.setAccessible(true);
				try {
					road.invoke(null, nothing);
				} catch (ReflectiveOperationException | RuntimeException e) {
					// With nothing in its hands every road ends in some failure; only one kind counts.
					Throwable cause = e;
					while (cause != null
							&& !(cause instanceof java.lang.invoke.WrongMethodTypeException)) {
						cause = cause.getCause();
					}

					if (cause != null) {
						failures++;
						lines.add("[FAIL] VitrailBridge." + road.getName() + " is called with other types "
								+ "than its handle takes: " + cause.getMessage());
					}
				}
			}

			lines.add("[ ok ] every handle of VitrailBridge was called with the types it takes");
			if (Boolean.TRUE.equals(probe.invoke(null))) {
				lines.add("[ ok ] all four translation hooks answer when called through the woven classes");
			} else {
				failures++;
				lines.add("[FAIL] these translation hooks did not answer: " + missing.invoke(null));
			}
		} catch (Throwable e) {
			failures++;
			lines.add("[FAIL] the translation hooks could not be called: "
					+ (e.getCause() == null ? e : e.getCause()));
		}

		lines.add(failures == 0 ? "ALL HOOKS IN PLACE AND VERIFIED" : failures + " FAILED");
		lines.forEach(System.out::println);
		if (args.length > 1) {
			Files.write(Path.of(args[1]), lines);
		}

		// Whatever of the game a static initialiser started is not waited for.
		Runtime.getRuntime().halt(failures == 0 ? 0 : 1);
	}

	private static String link(String name, ClassLoader loader) throws IOException {
		try {
			Class.forName(name, true, loader);

			return "initialised";
		} catch (VerifyError | ClassFormatError e) {
			return "refused it, " + e;
		} catch (Throwable e) {
			Throwable cause = e;
			while (cause.getCause() != null && !(cause instanceof VerifyError)) {
				cause = cause.getCause();
			}

			if (cause instanceof VerifyError) {
				return "refused a class it needs, " + cause;
			}

			return "its initialiser then stopped on " + e.getClass().getSimpleName();
		}
	}

	/**
	 * Whether a method of that name calls the named method of this add-on (or of Vitrail), straight
	 * or through the handler Mixin merged in beside it.
	 */
	private static boolean reaches(ClassNode node, String method, String call) {
		String owner = call.substring(0, call.indexOf('.'));
		String name = call.substring(call.indexOf('.') + 1);
		for (MethodNode candidate : node.methods) {
			if (!candidate.name.equals(method)) {
				continue;
			}

			for (AbstractInsnNode instruction : candidate.instructions) {
				if (!(instruction instanceof MethodInsnNode invoked)) {
					continue;
				}

				if (calls(invoked, owner, name)) {
					return true;
				}

				if (invoked.owner.equals(node.name)) {
					for (MethodNode merged : node.methods) {
						if (merged.name.equals(invoked.name) && merged.desc.equals(invoked.desc)
								&& merged.name.contains("$")) {
							for (AbstractInsnNode inner : merged.instructions) {
								if (inner instanceof MethodInsnNode innerCall
										&& calls(innerCall, owner, name)) {
									return true;
								}
							}
						}
					}
				}
			}
		}

		return false;
	}

	private static boolean calls(MethodInsnNode invoked, String owner, String name) {
		return invoked.name.equals(name) && invoked.owner.endsWith("/" + owner);
	}
}
