package com.raffman.vitrailextras.compat;

import com.raffman.vitrailextras.ExtrasConfig;
import com.raffman.vitrailextras.VitrailExtras;
import com.raffman.vitrailextras.dh.DhFeature;
import com.raffman.vitrailextras.dh.VitrailHooks;
import com.raffman.vitrailextras.sodium.SodiumAdapter;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.device.GpuDevice;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;

import java.util.ArrayList;
import java.util.List;

/**
 * Says, once on joining a world, what keeps Vitrail or this add-on from doing its work: a graphics
 * API other than Vulkan, versions it was not tested with, a feature that switched itself off. And
 * once on the title screen, the one thing that cannot wait for a world: a Sodium that Vitrail
 * stops the game on, with this add-on's remedy switched off.
 * <p>
 * Everything is in the log whether or not the check is switched on; the switch is for the chat.
 */
public final class CompatCheck {

	/** What the hooks were verified against, and the newest Sodium they were. */
	private static final String TESTED_VITRAIL = "0.13.0-beta";
	private static final String OLDEST_DH = DhFeature.OLDEST_DH;
	private static final String NEWEST_SODIUM = "0.9.4-beta.2";

	private static final String BACKEND = "Vulkan";

	/** A second and a half into the world, so that the lines are not lost under the join messages. */
	private static final int DELAY_TICKS = 30;

	private static final SystemToast.SystemToastId TOAST = new SystemToast.SystemToastId(10000L);

	private static int countdown = -1;
	private static boolean worldChecked;
	private static String saidProblem;
	private static boolean titleChecked;

	private CompatCheck() {
	}

	public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
		countdown = DELAY_TICKS;
	}

	public static void onTick(ClientTickEvent.Post event) {
		// The far objects' own watchdog rides on the same tick.
		VitrailHooks.tick();

		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.player == null) {
			return;
		}

		if (countdown > 0 && --countdown == 0) {
			countdown = -1;
			if (!worldChecked) {
				worldChecked = true;
				say(minecraft, world());
			}

			// Said again in every world it still holds in, since it names what is missing there.
			saidProblem = null;
		}

		// A feature may switch itself off long after the join, where a pack is loaded or drawn.
		String problem = DhFeature.problem();
		if (countdown < 0 && problem != null && !problem.equals(saidProblem)) {
			saidProblem = problem;
			say(minecraft, List.of(Component.translatable(
					VitrailExtras.MODID + ".check.dh_objects." + problem)));
		}
	}

	public static void onScreen(ScreenEvent.Init.Post event) {
		if (titleChecked || !(event.getScreen() instanceof TitleScreen)) {
			return;
		}

		titleChecked = true;
		try {
			Boolean needed = SodiumAdapter.needed();
			String sodium = version("sodium");
			if (Boolean.TRUE.equals(needed) && ExtrasConfig.sodiumCompat()) {
				VitrailExtras.LOG.info("Sodium {} does not fit the hooks of Vitrail {}; the Sodium "
						+ "compatibility of Raffman's Vitrail Extras stands in for them", sodium,
						version("vitrail"));
			} else if (Boolean.TRUE.equals(needed)) {
				VitrailExtras.LOG.warn("Sodium {} does not fit the hooks of Vitrail {} and the Sodium "
						+ "compatibility of Raffman's Vitrail Extras is switched off: the game will stop "
						+ "where a world loads. Switch it on or use Sodium 0.9.2", sodium,
						version("vitrail"));
				SystemToast.addOrUpdate(Minecraft.getInstance().gui.toastManager(), TOAST,
						Component.translatable(VitrailExtras.MODID + ".toast.title"),
						Component.translatable(VitrailExtras.MODID + ".check.sodium_off", sodium));
			}
		} catch (RuntimeException | LinkageError e) {
			VitrailExtras.LOG.debug("The Sodium check could not be made", e);
		}
	}

	/** What there is to say about the session as a whole. */
	private static List<Component> world() {
		List<Component> lines = new ArrayList<>();
		try {
			GpuDevice device = RenderSystem.tryGetDevice();
			String backend = device == null ? null : device.getDeviceInfo().backendName();
			if (backend != null && !BACKEND.equalsIgnoreCase(backend)) {
				lines.add(line("not_vulkan", backend));
			}

			String vitrail = version("vitrail");
			if (vitrail != null && !TESTED_VITRAIL.equals(vitrail)) {
				lines.add(line("vitrail_untested", vitrail, TESTED_VITRAIL));
			}

			String dh = version("distanthorizons");
			if (dh != null && older(dh, OLDEST_DH)) {
				lines.add(line("dh_too_old", dh, OLDEST_DH));
			}

			String sodium = version("sodium");
			if (sodium != null && older(NEWEST_SODIUM, sodium)) {
				lines.add(line("sodium_untested", sodium, NEWEST_SODIUM));
			}

			if ("failed".equals(SodiumAdapter.outcome())) {
				lines.add(line("sodium_failed"));
			}

			if (HookGuard.sodiumTakenOver()) {
				lines.add(line("sodium_taken_over"));
			}
		} catch (RuntimeException | LinkageError e) {
			VitrailExtras.LOG.debug("The compatibility check could not be made", e);
		}

		return lines;
	}

	private static Component line(String key, Object... args) {
		return Component.translatable(VitrailExtras.MODID + ".check." + key, args);
	}

	private static void say(Minecraft minecraft, List<Component> lines) {
		for (Component line : lines) {
			VitrailExtras.LOG.warn("Compatibility: {}", line.getString());
			if (ExtrasConfig.compatCheck() && minecraft.player != null) {
				MutableComponent text = Component.translatable(VitrailExtras.MODID + ".check.prefix")
						.withStyle(ChatFormatting.GOLD)
						.append(line.copy().withStyle(ChatFormatting.WHITE));
				minecraft.player.sendSystemMessage(text);
			}
		}
	}

	/** A mod's version without what follows a plus, or null where it is not installed. */
	private static String version(String modId) {
		return ModList.get().getModContainerById(modId)
				.map(mod -> mod.getModInfo().getVersion().toString())
				.map(version -> version.indexOf('+') < 0
						? version
						: version.substring(0, version.indexOf('+')))
				.orElse(null);
	}

	private static boolean older(String version, String than) {
		return new DefaultArtifactVersion(version).compareTo(new DefaultArtifactVersion(than)) < 0;
	}
}
