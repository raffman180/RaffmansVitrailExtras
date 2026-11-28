package com.raffman.vitrailextras.sodium;

import com.raffman.vitrailextras.ExtrasConfig;
import com.raffman.vitrailextras.VitrailExtras;

import dev.vitrail.render.TerrainDraw;

import com.mojang.renderpearl.api.textures.GpuSampler;
import org.lwjgl.system.MemoryUtil;

import java.lang.reflect.Method;
import java.nio.ByteBuffer;

/**
 * What a shader pack's terrain needs from Sodium 0.9.3 and 0.9.4 that those builds stopped
 * handing over, put back from the one method of the chunk renderer that still has it,
 * {@code render}. Adapted from the fix written for Vitrail itself.
 * <p>
 * <strong>The terrain sampler.</strong> Vitrail settles which sampler a pack's terrain reads the
 * block atlas through from {@code begin}, which lost that argument. Where {@link SodiumAdapter}
 * had to pass Vitrail's handler by, it is settled from the head of {@code render} instead, which
 * still lands before {@code begin} and the {@code compileProgram} inside it.
 * <p>
 * <strong>The camera's fraction of a block.</strong> Sodium 0.9.2 pushed each region the offset
 * from the camera whole: the region's origin less the camera's block, less the fraction of a
 * block the camera stands into it. 0.9.3 pushes the first two alone and hands the fraction to its
 * own shader in a uniform block. A pack's vertex stage is not that shader: it reads the offset out
 * of the push constants and takes it for the whole of it, so its terrain would stand up to a block
 * away from where the entities and the sky put it, and slide back every time the camera crosses
 * into the next block. So the fraction is subtracted here, in the same single precision
 * arithmetic 0.9.2 did it in, and only while a pack's program is the one bound: Sodium's own
 * shader goes on subtracting its own and must not have it taken twice.
 */
public final class SodiumCompat {

	private static final String RENDERER =
			"net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer";

	/** Whether the pipeline the chunk renderer last bound is one of a pack's programs. */
	private static boolean packBound;

	/** Whether Vitrail's {@code bind} has ever told this class anything. */
	private static boolean bindSeen;

	/** How many regions were pushed while it had not, up to the one time that is said. */
	private static int unseen;

	/**
	 * Whether the fraction is this add-on's to subtract: not on a Sodium that still pushes the
	 * offset whole, and not beside a Vitrail that has learnt to do it itself.
	 */
	private static final boolean SUBTRACTS = !fractionPushed() && !vitrailSubtracts();

	private SodiumCompat() {
	}

	/** {@code TerrainDraw.bind}: which shader the regions about to be drawn are read by. */
	public static void packBound(boolean bound) {
		packBound = bound;
		bindSeen = true;
	}

	/** The head of Sodium's {@code render}: the sampler the game hands the chunk renderer. */
	public static void sampler(GpuSampler terrainSampler) {
		if (SodiumAdapter.samplerOrphaned()) {
			TerrainDraw.sampler(terrainSampler);
		}
	}

	/**
	 * The push constants of one region, on their way into the pass. Written in place and handed
	 * back: they are the bytes the renderer has just filled for this one region, and the three
	 * floats at their head are the offset.
	 */
	public static ByteBuffer cameraFraction(ByteBuffer constants, float fracX, float fracY,
			float fracZ) {
		if (!SUBTRACTS || !ExtrasConfig.sodiumCompat()) {
			return constants;
		}

		if (!bindSeen) {
			// Without a word from Vitrail there is no telling whose shader reads these, and
			// subtracting for Sodium's own would be the fraction taken twice.
			if (unseen < 2000 && ++unseen == 2000) {
				VitrailExtras.LOG.warn("Sodium leaves the camera's fraction of a block out of the "
						+ "region offset and the hook that tells a shader pack's terrain from Sodium's "
						+ "own did not attach to this Vitrail; a pack's terrain may stand a fraction of "
						+ "a block out of place. Sodium 0.9.2 does not have this");
			}

			return constants;
		}

		if (!packBound || constants == null || constants.remaining() < 3 * Float.BYTES) {
			return constants;
		}

		long at = MemoryUtil.memAddress(constants);
		MemoryUtil.memPutFloat(at, MemoryUtil.memGetFloat(at) - fracX);
		MemoryUtil.memPutFloat(at + 4L, MemoryUtil.memGetFloat(at + 4L) - fracY);
		MemoryUtil.memPutFloat(at + 8L, MemoryUtil.memGetFloat(at + 8L) - fracZ);

		return constants;
	}

	/** Whether this add-on is the one putting the fraction back, for the compatibility check. */
	public static boolean subtracts() {
		return SUBTRACTS;
	}

	/**
	 * Asks the renderer itself rather than its version. What tells the two kinds apart is the
	 * helper the renderer computes one axis of the offset with: {@code getCameraTranslation} takes
	 * the fraction as a third argument on the Sodium that subtracts it there, 0.9.2, and the
	 * region's origin and the camera's block alone on the ones that do not. A renderer with no
	 * such helper is taken for the newer kind, since that is the direction Sodium moved in.
	 */
	private static boolean fractionPushed() {
		try {
			Class<?> renderer = Class.forName(RENDERER, false, SodiumCompat.class.getClassLoader());
			for (Method method : renderer.getDeclaredMethods()) {
				if (method.getName().equals("getCameraTranslation")) {
					return method.getParameterCount() == 3;
				}
			}
		} catch (ClassNotFoundException | LinkageError | SecurityException e) {
			VitrailExtras.LOG.warn("Could not ask Sodium's chunk renderer how it offsets a region; "
					+ "taking it for 0.9.3 or later: {}", e.toString());
		}

		return false;
	}

	/** The fix as Vitrail itself would carry it, recognised by the method it added for it. */
	private static boolean vitrailSubtracts() {
		try {
			Class.forName("dev.vitrail.sodium.SodiumApi", false, SodiumCompat.class.getClassLoader())
					.getMethod("cameraFractionPushed");

			return true;
		} catch (ReflectiveOperationException | LinkageError | SecurityException e) {
			return false;
		}
	}
}
