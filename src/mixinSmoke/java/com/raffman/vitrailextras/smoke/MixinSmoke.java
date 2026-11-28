package com.raffman.vitrailextras.smoke;

import com.raffman.vitrailextras.compat.HookGuard;
import com.raffman.vitrailextras.dh.VitrailBridge;
import com.raffman.vitrailextras.sodium.SodiumAdapter;

import net.neoforged.fml.common.Mod;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Applies this add-on's mixins with the real Mixin, without a graphics card: development only
 * ({@code gradlew runMixinSmoke}, see {@code smoke-mixins.ps1}), never in the mod jar.
 * <p>
 * A client cannot be started on a machine without a GPU, and the classes these mixins target are
 * only ever loaded by a client. But Mixin works on a class where it is defined, whoever asks for
 * it, so a dedicated server is made to define them: Vitrail, Sodium and Distant Horizons stand
 * in the mods folder as plain libraries, this test mod lists the add-on's mixins again as common
 * ones, and Vitrail's own mixin into Sodium's chunk renderer beside them, as required as Vitrail
 * lists it. Then every target class is asked for by name, defined and never initialised, and
 * Mixin exports what it made of each ({@code -Dmixin.debug.export=true}) for the script to read.
 * <p>
 * With {@code -PsmokeSodiumCompat=false} the Sodium compatibility is switched off first, which
 * is how the stop it mends is shown to be real.
 */
@Mod("raffmansvitrail_mixinsmoke")
public final class MixinSmoke {

	private static final String[] TARGETS = {
			"dev.vitrail.glsl.DistantVertex",
			"dev.vitrail.render.DistantMesh",
			"dev.vitrail.render.DistantProgram",
			"dev.vitrail.render.DistantDraw",
			"dev.vitrail.render.PackChain",
			"dev.vitrail.render.TerrainDraw",
			"dev.vitrail.pack.target.ChainPlan",
			"dev.vitrail.dh.DhLods",
			"dev.vitrail.dh.DhLods$Handler",
			"net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer",
			"net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer",
	};

	public MixinSmoke() {
		List<String> lines = new ArrayList<>();
		ClassLoader loader = MixinSmoke.class.getClassLoader();
		boolean compat = !"false".equals(System.getProperty("raffmansvitrail.smoke.sodiumCompat"));
		SodiumAdapter.setEnabled(compat);
		lines.add("SODIUM-COMPAT " + compat);
		lines.add("SODIUM-NEEDED " + SodiumAdapter.needed());

		for (String target : TARGETS) {
			try {
				Class.forName(target, false, loader);
				lines.add("DEFINED " + target);
			} catch (Throwable e) {
				lines.add("FAILED " + target + " :: " + chain(e));
			}
		}

		lines.add("GUARD farObjectsRefused=" + HookGuard.farObjectsRefused() + " takenOver="
				+ HookGuard.farObjectsTakenOver() + " sodiumTakenOver=" + HookGuard.sodiumTakenOver());
		lines.add("SODIUM-OUTCOME " + SodiumAdapter.outcome() + " samplerOrphaned="
				+ SodiumAdapter.samplerOrphaned());

		try {
			VitrailBridge.resolve(loader);
			lines.add("BRIDGE ok");
		} catch (Throwable e) {
			lines.add("BRIDGE failed :: " + chain(e));
		}

		// The translation hooks, called for real through the classes Mixin has just transformed.
		try {
			Class<?> translation = Class.forName("com.raffman.vitrailextras.dh.ObjectTranslation",
					true, loader);
			Method probe = translation.getDeclaredMethod("probe");
			probe.setAccessible(true);
			Method missing = translation.getDeclaredMethod("missing");
			missing.setAccessible(true);
			lines.add("PROBE " + probe.invoke(null) + " missing=[" + missing.invoke(null) + "]");
		} catch (Throwable e) {
			lines.add("PROBE failed :: " + chain(e));
		}

		try {
			Files.write(Path.of("mixinsmoke-result.txt"), lines);
		} catch (IOException e) {
			e.printStackTrace();
		}

		lines.forEach(line -> System.out.println("[MixinSmoke] " + line));
		System.out.flush();
		// A test JVM with nothing worth saving: the server is not wanted, only its class loader was.
		Runtime.getRuntime().halt(0);
	}

	private static String chain(Throwable e) {
		StringBuilder text = new StringBuilder();
		for (Throwable at = e; at != null && text.length() < 1500; at = at.getCause()) {
			text.append(text.isEmpty() ? "" : " <- ").append(at);
		}

		return text.toString().replace('\n', ' ').replace('\r', ' ');
	}
}
