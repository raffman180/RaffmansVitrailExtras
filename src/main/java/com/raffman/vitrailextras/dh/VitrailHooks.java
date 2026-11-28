package com.raffman.vitrailextras.dh;

import com.raffman.vitrailextras.ExtrasConfig;
import com.raffman.vitrailextras.VitrailExtras;

import com.mojang.renderpearl.api.device.GpuDeviceLossException;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.textures.GpuTextureView;

import java.lang.reflect.Method;
import java.util.Optional;

/**
 * Where the mixins into Vitrail land. Each hook is one line there and one method here, and none
 * of them lets anything but a lost device out into the frame it was called from.
 * <p>
 * The hooks a frame passes through keep count of themselves, because a hook that did not attach
 * is silent: Vitrail calls {@code rotate} and {@code served} once a frame whatever happens, so a
 * frame that reached {@link #afterClouds} twice without both having answered is a Vitrail they
 * are not attached to. Nothing is taken from Distant Horizons before all of them have answered,
 * the one in DH's own pass included, since boxes held off with nobody called to draw them are
 * boxes missing from the sky.
 */
public final class VitrailHooks {

	/** How many frames the per frame hooks are given to answer before the feature gives up. */
	private static final int PATIENCE = 20;

	/** After this long without a frame of a pack, DH is handed its boxes back whatever happened. */
	private static final long STALE_NANOS = 2_000_000_000L;

	private static boolean rotateSeen;
	private static boolean servedSeen;
	private static boolean passSeen;
	private static int waited;
	private static long lastFrame;

	private VitrailHooks() {
	}

	// Translation, on whichever thread reads the pack.

	/** {@code DistantDraw.read}: the terrain's programs are settled, the boxes' is read beside them. */
	public static void onRead(Object draw, Object shared) {
		try {
			if (DhFeature.ready()) {
				ObjectsDraw.read(draw, shared);
			}
		} catch (RuntimeException | LinkageError e) {
			DhFeature.fail("error", "reading the pack for them failed", e);
		}
	}

	/** {@code DistantProgram.of}: what a far terrain program blends with, or the boxes' answer. */
	public static Optional<BlendFunction> blend() {
		return ObjectTranslation.active() ? ObjectTranslation.blend() : Optional.empty();
	}

	// The frame, on the render thread.

	/** {@code DistantDraw.rotate}: a frame is over. */
	public static void onRotate() {
		rotateSeen = true;
		ObjectsDraw.rotate();
	}

	/**
	 * {@code DistantDraw.served}: the far terrain's depth image, which a frame that drew boxes and
	 * no terrain has filled as well.
	 */
	public static GpuTextureView served(Object draw, GpuTextureView served) {
		servedSeen = true;

		return served != null || !DhFeature.live() ? served : servedDepth(draw);
	}

	private static GpuTextureView servedDepth(Object draw) {
		try {
			return ObjectsDraw.servedDepth(draw);
		} catch (RuntimeException | LinkageError e) {
			return null;
		}
	}

	/**
	 * {@code DistantDraw.record}: whether the depth image has been written this frame, which
	 * decides whether the terrain's pass empties it first.
	 */
	public static boolean drew(Object draw, boolean drew) {
		return drew || ObjectsDraw.objectsDrew(draw);
	}

	/**
	 * {@code PackChain.takeDistantDepth}, straight after Vitrail settled DH's clouds with the pack:
	 * the boxes change hands on whether the pack has a program for them that still draws.
	 */
	public static void afterClouds() {
		lastFrame = System.nanoTime();
		if (!DhFeature.live()) {
			DhObjects.release();

			return;
		}

		try {
			Object draw = VitrailBridge.distant();
			boolean serves = draw != null && ExtrasConfig.dhObjects()
					&& ObjectsDraw.servesObjects(draw);
			if (serves && !(rotateSeen && servedSeen)) {
				serves = false;
				if (++waited > PATIENCE) {
					DhFeature.fail("vitrail_mismatch", "the hooks into the far terrain's frame did "
							+ "not attach to this Vitrail (rotate " + rotateSeen + ", served "
							+ servedSeen + ")", null);
					DhObjects.release();

					return;
				}
			}

			// Not before DH has drawn through Vitrail's stand-in with this add-on listening: that
			// call is the only place the boxes are drawn from.
			DhObjects.take(serves && passSeen);
		} catch (GpuDeviceLossException e) {
			throw e;
		} catch (RuntimeException | LinkageError e) {
			DhFeature.fail("error", "asking Vitrail about the frame failed", e);
			DhObjects.release();
		}
	}

	/**
	 * {@code DhLods.Handler.invoke}, on its way out: DH's generic objects follow the opaque half
	 * of its terrain and no other call, whoever drew that half, so what the pack blends them over
	 * is the far terrain already down.
	 */
	public static void afterPass(Method method, Object[] args) {
		passSeen = true;
		if (!DhObjects.held() || args == null || args.length != 4
				|| !"render".equals(method.getName()) || !Boolean.TRUE.equals(args[1])) {
			return;
		}

		try {
			// Asked again here and not taken on trust: the half just drawn may be the one that
			// closed Vitrail's road, and its restore has then handed the boxes back as well.
			if (DhFeature.live() && VitrailBridge.usable()) {
				DhObjects.draw(args[0]);
			} else {
				DhObjects.release();
			}
		} catch (GpuDeviceLossException e) {
			throw e;
		} catch (RuntimeException | LinkageError e) {
			DhFeature.fail("error", "drawing them failed", e);
			DhObjects.release();
		}
	}

	/** {@code DhLods.handBack} and {@code DhLods.restore}: the far terrain goes back to DH. */
	public static void handBack() {
		try {
			DhObjects.release();
		} catch (RuntimeException | LinkageError e) {
			VitrailExtras.LOG.debug("Distant Horizons' generic objects could not be handed back", e);
		}
	}

	/** {@code DistantDraw.close}: the device is going. */
	public static void onClose() {
		ObjectsDraw.close();
	}

	/**
	 * Once a client tick, and the one thing here that is not a hook. A pack that stops being drawn
	 * stops calling {@link #afterClouds}, and Vitrail hands DH its terrain back through a method
	 * this add-on hooks; should that hook not be attached, DH's switch would stay held with nobody
	 * drawing its clouds. So a switch still held two seconds after the last frame of a pack is let
	 * go of from here.
	 */
	public static void tick() {
		if (DhObjects.held() && System.nanoTime() - lastFrame > STALE_NANOS) {
			handBack();
		}
	}
}
