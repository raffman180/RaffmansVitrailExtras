package com.raffman.vitrailextras;

import com.raffman.vitrailextras.sodium.SodiumAdapter;

import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * The three switches of {@code raffmansvitrail-client.toml}, one per feature, all on by default.
 * <p>
 * The values are copied into plain fields whenever the file is loaded or changed, because two of
 * the three are asked from places that must not touch a config object: once a frame from inside
 * the far terrain's pass, and from inside the class transformer while a Sodium class is loading.
 * Before the file has been read every switch answers its default.
 */
public final class ExtrasConfig {

	public static final ModConfigSpec SPEC;

	private static final ModConfigSpec.BooleanValue DH_OBJECTS;
	private static final ModConfigSpec.BooleanValue SODIUM_COMPAT;
	private static final ModConfigSpec.BooleanValue COMPAT_CHECK;

	private static volatile boolean dhObjects = true;
	private static volatile boolean sodiumCompat = true;
	private static volatile boolean compatCheck = true;

	static {
		ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

		DH_OBJECTS = builder
				.comment("Draw Distant Horizons' clouds, beacon beams and other generic objects with the",
						"shader pack's dh_generic program (falling back on dh_terrain), lit and fogged like",
						"the pack's far terrain. Off leaves them to Distant Horizons. Applies at once.")
				.translation(VitrailExtras.MODID + ".configuration.dhGenericObjects")
				.define("dhGenericObjects", true);

		SODIUM_COMPAT = builder
				.comment("Let Vitrail load with Sodium 0.9.3 / 0.9.4, whose chunk renderer changed under",
						"Vitrail's hooks (without this the game stops where a world loads), and put back the",
						"camera's fraction of a block those Sodium builds no longer hand a shader pack.",
						"Needs a game restart.")
				.translation(VitrailExtras.MODID + ".configuration.sodiumCompat")
				.gameRestart()
				.define("sodiumCompat", true);

		COMPAT_CHECK = builder
				.comment("Say in chat on joining a world what keeps Vitrail or this add-on from working:",
						"a graphics API other than Vulkan, untested versions, a feature that switched itself off.")
				.translation(VitrailExtras.MODID + ".configuration.compatibilityCheck")
				.define("compatibilityCheck", true);

		SPEC = builder.build();
	}

	private ExtrasConfig() {
	}

	/** Whether the pack is to draw Distant Horizons' generic objects. Asked once a frame. */
	public static boolean dhObjects() {
		return dhObjects;
	}

	public static boolean sodiumCompat() {
		return sodiumCompat;
	}

	public static boolean compatCheck() {
		return compatCheck;
	}

	static void onLoad(ModConfigEvent.Loading event) {
		refresh(event);
	}

	static void onReload(ModConfigEvent.Reloading event) {
		refresh(event);
	}

	private static void refresh(ModConfigEvent event) {
		if (event.getConfig().getSpec() != SPEC) {
			return;
		}

		dhObjects = DH_OBJECTS.get();
		sodiumCompat = SODIUM_COMPAT.get();
		compatCheck = COMPAT_CHECK.get();
		// The transformer reads its own copy, so that it never has to load this class.
		SodiumAdapter.setEnabled(sodiumCompat);
	}
}
