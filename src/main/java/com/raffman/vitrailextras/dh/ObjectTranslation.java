package com.raffman.vitrailextras.dh;

import dev.vitrail.glsl.DistantVertex;

import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.vertex.VertexFormat;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The switch that turns Vitrail's far terrain translation into the one for Distant Horizons'
 * boxes, for the length of one call and on one thread.
 * <p>
 * Vitrail's patch gave the boxes a family of their own, a new constant of its {@code VertexInputs}
 * enum, which an add-on cannot add. What that constant decided is narrow, though: which head a
 * vertex stage is given, which elements it declares, which format the pipeline binds and whether
 * it blends. Each of those is one static call inside Vitrail, and every other answer of the far
 * terrain family is the boxes' answer unchanged. So a {@code dh_generic} program is translated as
 * a far terrain program with this switch thrown, and five hooks at those calls hand back the
 * boxes' answer while it is.
 * <p>
 * Vitrail reads and translates a family on the thread that asks, so the switch is the asking
 * thread itself; a lock keeps two loads apart. Vitrail's caches are keyed by the program's name
 * and the elements it declares, neither of which the far terrain ever shares with the boxes.
 */
public final class ObjectTranslation {

	private static final ReentrantLock LOCK = new ReentrantLock();

	private static volatile Thread translating;

	/** Whether each hook has ever answered, which is the only proof that it is attached. */
	private static volatile boolean readsFired;
	private static volatile boolean carriedFired;
	private static volatile boolean prologueFired;
	private static volatile boolean formatFired;
	private static volatile boolean blendFired;

	private ObjectTranslation() {
	}

	/** Whether the calling thread is translating or building a program for DH's boxes. */
	public static boolean active() {
		return translating == Thread.currentThread();
	}

	static void begin() {
		LOCK.lock();
		translating = Thread.currentThread();
	}

	static void end() {
		translating = null;
		LOCK.unlock();
	}

	/**
	 * Calls each of the three hooked methods of Vitrail's {@code DistantVertex} and its mesh once
	 * with the switch thrown, and says whether all four hooks answered. One that did not is a
	 * Vitrail this add-on does not fit, and a program translated through the rest would be bound
	 * to a mesh it does not describe.
	 */
	static boolean probe() {
		begin();
		try {
			DistantVertex.reads(Set.of(), Map.of());
			DistantVertex.carried(Set.of(ObjectVertex.POSITION));
			DistantVertex.prologue(List.of(ObjectVertex.POSITION), Set.of(), Map.of());
			VitrailBridge.format(List.of(ObjectVertex.POSITION));
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			// An unhooked method was handed arguments made for the hook; the flags below say which.
		} finally {
			end();
		}

		return readsFired && carriedFired && prologueFired && formatFired;
	}

	/** Which of the translation hooks never answered, for the log. */
	static String missing() {
		StringBuilder names = new StringBuilder();
		add(names, readsFired, "DistantVertex.reads");
		add(names, carriedFired, "DistantVertex.carried");
		add(names, prologueFired, "DistantVertex.prologue");
		add(names, formatFired, "DistantMesh.format");

		return names.toString();
	}

	private static void add(StringBuilder names, boolean fired, String name) {
		if (!fired) {
			names.append(names.isEmpty() ? "" : ", ").append(name);
		}
	}

	static void forgetBlend() {
		blendFired = false;
	}

	static boolean blendFired() {
		return blendFired;
	}

	// What the hooks hand back while the switch is thrown. Called by the mixins and nobody else.

	public static Set<String> reads(Set<String> used, Map<String, String> synthesized) {
		readsFired = true;

		return ObjectVertex.reads(used, synthesized);
	}

	public static List<String> carried(Set<String> reads) {
		carriedFired = true;

		return ObjectVertex.carried(reads);
	}

	public static List<String> prologue(List<String> carried, Set<String> used,
			Map<String, String> synthesized) {
		prologueFired = true;

		return ObjectVertex.prologue(carried, used, synthesized);
	}

	public static VertexFormat format(List<String> carried) {
		formatFired = true;

		return ObjectMesh.format(carried);
	}

	/**
	 * The boxes blend, which is DH's own answer for them on both of its backends and the state a
	 * {@code dh_generic} is drawn under with Iris: a cloud and a beacon beam are registered with an
	 * alpha and DH's Blaze pipeline is built with TRANSLUCENT
	 * ({@code common/render/blaze/BlazeDhGenericObjectRenderer.java:161}).
	 */
	public static Optional<BlendFunction> blend() {
		blendFired = true;

		return Optional.of(BlendFunction.TRANSLUCENT);
	}
}
