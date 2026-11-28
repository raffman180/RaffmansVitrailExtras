package com.raffman.vitrailextras.dh;

import com.raffman.vitrailextras.VitrailExtras;
import com.raffman.vitrailextras.compat.HookGuard;

import net.neoforged.fml.ModList;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;

/**
 * Whether the pack may draw Distant Horizons' generic objects in this session at all, settled once
 * and then only ever taken away.
 * <p>
 * The feature stands on hooks into a Vitrail it was not shipped with, so it proves each of them
 * before it relies on one: the reflective roads are opened together, the translation hooks are
 * called once to see that they answer, and the hooks a frame passes through have to have been
 * seen before anything is taken from DH. Whatever does not fit switches the feature off for the
 * session, says so once in the log, and leaves DH drawing its clouds itself, which is what an
 * unmodified Vitrail does.
 */
public final class DhFeature {

	private enum State {
		UNTRIED, READY, OFF
	}

	/** The oldest Distant Horizons whose generic object renderer was read and found to fit. */
	public static final String OLDEST_DH = "3.3.2";

	private static volatile State state = State.UNTRIED;

	/** Whether the hooks were kept out of this Vitrail with DH installed; null until asked. */
	private static volatile Boolean keptOut;

	/** Why the feature is off or limping, as the tail of a translation key; null while all is well. */
	private static volatile String problem;

	private DhFeature() {
	}

	/** Whether the feature is up, bringing it up on the first call. Not for a frame's own path. */
	static boolean ready() {
		State now = state;
		if (now == State.UNTRIED) {
			now = prepare();
		}

		return now == State.READY;
	}

	/** Whether the feature is up, without trying to bring it up. One volatile read. */
	static boolean live() {
		return state == State.READY;
	}

	private static synchronized State prepare() {
		if (state != State.UNTRIED) {
			return state;
		}

		try {
			if (!ModList.get().isLoaded("distanthorizons")) {
				// Nothing to draw and nothing to say: the add-on's other features stand without it.
				return state = State.OFF;
			}

			String refused = HookGuard.farObjectsRefused();
			if (refused != null) {
				return off("vitrail_mismatch", "its hooks were kept out of this Vitrail: " + refused,
						null);
			}

			String version = ModList.get().getModContainerById("distanthorizons")
					.map(mod -> mod.getModInfo().getVersion().toString()).orElse("");
			if (new DefaultArtifactVersion(version)
					.compareTo(new DefaultArtifactVersion(OLDEST_DH)) < 0) {
				// The compatibility check names the version; nothing of this DH is touched.
				VitrailExtras.LOG.warn("Distant Horizons {} is older than {}, so its clouds and beacon "
						+ "beams stay with that mod, drawn without the shader pack", version, OLDEST_DH);

				return state = State.OFF;
			}

			ClassLoader loader = DhFeature.class.getClassLoader();
			if (HookGuard.farObjectsTakenOver() || nativeSupport(loader)) {
				problem = "taken_over";
				VitrailExtras.LOG.info("This Vitrail draws Distant Horizons' generic objects itself, "
						+ "so Raffman's Vitrail Extras leaves them to it");

				return state = State.OFF;
			}

			VitrailBridge.resolve(loader);
			if (!ObjectTranslation.probe()) {
				return off("vitrail_mismatch", "these hooks did not attach to this Vitrail: "
						+ ObjectTranslation.missing(), null);
			}

			VitrailExtras.LOG.info("Distant Horizons' clouds and beacon beams can be drawn by the "
					+ "shader pack: every hook into Vitrail answered");

			return state = State.READY;
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			return off("vitrail_mismatch", "this Vitrail is not built the way this add-on reaches "
					+ "into it (" + e + ")", null);
		}
	}

	/** Whether Vitrail itself carries the class this feature was first written as. */
	private static boolean nativeSupport(ClassLoader loader) {
		try {
			Class.forName("dev.vitrail.dh.DhObjects", false, loader);

			return true;
		} catch (ClassNotFoundException | LinkageError e) {
			return false;
		}
	}

	/**
	 * Switches the feature off for the session. DH's switch is let go of by the next frame, on the
	 * thread that may touch it, and not from here: this is reached from wherever a pack is read.
	 */
	static void fail(String key, String why, Throwable cause) {
		if (state != State.OFF) {
			off(key, why, cause);
		}
	}

	private static State off(String key, String why, Throwable cause) {
		state = State.OFF;
		problem = key;
		VitrailExtras.LOG.warn("Distant Horizons' clouds and beacon beams stay with that mod for "
				+ "this session, drawn without the shader pack: " + why, cause);

		return State.OFF;
	}

	/** Remembers something that limits the feature without closing it, for the compatibility check. */
	static void note(String key) {
		if (problem == null) {
			problem = key;
		}
	}

	/** What the compatibility check has to say about this feature, or null while all is well. */
	public static String problem() {
		String known = problem;
		if (known != null) {
			return known;
		}

		// Hooks that were never applied never call in here, so nothing above has heard of it.
		Boolean out = keptOut;
		if (out == null) {
			try {
				out = (HookGuard.farObjectsRefused() != null || HookGuard.farObjectsTakenOver())
						&& ModList.get().isLoaded("distanthorizons");
			} catch (RuntimeException | LinkageError e) {
				out = false;
			}

			keptOut = out;
		}

		if (!out) {
			return null;
		}

		return HookGuard.farObjectsTakenOver() ? "taken_over" : "vitrail_mismatch";
	}
}
