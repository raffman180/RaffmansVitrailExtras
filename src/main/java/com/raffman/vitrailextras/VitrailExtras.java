package com.raffman.vitrailextras;

import com.raffman.vitrailextras.compat.CompatCheck;

import com.mojang.logging.LogUtils;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

/**
 * Raffman's Vitrail Extras: an add-on for an unmodified Vitrail Shaders.
 * <p>
 * Client only, and said so to the loader: on a dedicated server this class is never constructed,
 * the mixin config lists client mixins alone, and nothing else of this jar is ever loaded.
 */
@Mod(value = VitrailExtras.MODID, dist = Dist.CLIENT)
public final class VitrailExtras {

	public static final String MODID = "raffmansvitrail";

	/** The name Distant Horizons is told when one of its settings is overridden through its API. */
	public static final String NAME = "Raffman's Vitrail Extras";

	public static final Logger LOG = LogUtils.getLogger();

	public VitrailExtras(IEventBus modBus, ModContainer container) {
		container.registerConfig(ModConfig.Type.CLIENT, ExtrasConfig.SPEC, MODID + "-client.toml");
		// NeoForge's own screen for a mod's config files, reached from the mod list.
		container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);

		modBus.addListener(ExtrasConfig::onLoad);
		modBus.addListener(ExtrasConfig::onReload);

		NeoForge.EVENT_BUS.addListener(CompatCheck::onLogin);
		NeoForge.EVENT_BUS.addListener(CompatCheck::onTick);
		NeoForge.EVENT_BUS.addListener(CompatCheck::onScreen);
	}
}
