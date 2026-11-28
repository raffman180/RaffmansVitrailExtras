package com.raffman.vitrailextras.dh;

import com.raffman.vitrailextras.VitrailExtras;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.device.GpuDeviceLossException;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The boxes Distant Horizons draws besides its terrain, taken where that mod keeps them: its
 * clouds, its beacon beams and whatever another mod registered through its API. DH calls them
 * generic objects, and a pack draws them with {@code dh_generic}. Adapted from the class of the
 * same name written for Vitrail itself.
 * <p>
 * <strong>Why the published road is not taken.</strong> The interface a mod is meant to
 * substitute a shader through, {@code IDhApiGenericObjectShaderProgram}, speaks in OpenGL names
 * and is asked by DH's OpenGL renderer alone. Its Blaze renderer, the one that runs on Vulkan,
 * builds one pipeline of its own and asks nobody
 * ({@code common/render/blaze/BlazeDhGenericObjectRenderer.java:147-185}).
 * <p>
 * <strong>What is taken instead</strong> is two things DH publishes or hands over anyway. Its own
 * drawing of the boxes is held off through the switch its API has for exactly that,
 * {@code genericRendering().renderingEnabled()}, the one test in front of both of its calls
 * ({@code core/render/renderer/LodRenderer.java:240} and {@code :254}), set as an API override and
 * never written to the player's file. And the boxes are read off the renderer the frame's
 * parameters carry, which Vitrail's stand-in for DH's terrain renderer is handed with the opaque
 * half of the terrain, the call DH makes straight before it would have drawn them.
 * <p>
 * <strong>The walk is DH's own, line for line</strong>
 * ({@code BlazeDhGenericObjectRenderer.java:379-491}): a group is told the frame is coming whether
 * or not it is active, since that call is how DH's clouds move; an inactive group is skipped;
 * whoever listens to DH's {@code DhApiBeforeGenericObjectRenderEvent} is asked and may cancel the
 * group; the group is given its turn to swap in a buffer it finished building; and it is drawn
 * only once it has one uploaded.
 * <p>
 * Everything is by name and nothing here throws into a frame. Every failure resolves once, says so
 * once, and hands the boxes back to DH for the rest of the session.
 */
public final class DhObjects {

	private static final String DELAYED = "com.seibel.distanthorizons.api.DhApi$Delayed";
	private static final String RENDER_PARAMS = "com.seibel.distanthorizons.core.render.RenderParams";
	private static final String API_PARAMS = "com.seibel.distanthorizons.api.methods.events."
			+ "sharedParameterObjects.DhApiRenderParam";

	/**
	 * The Blaze renderer, named because which renderer a level holds is the backend's answer: one
	 * holding anything else reads as nothing this add-on can draw.
	 */
	private static final String RENDERER =
			"com.seibel.distanthorizons.common.render.blaze.BlazeDhGenericObjectRenderer";
	private static final String GROUP =
			"com.seibel.distanthorizons.core.render.renderer.RenderableBoxGroup";
	private static final String API_GROUP =
			"com.seibel.distanthorizons.api.interfaces.render.IDhApiRenderableBoxGroup";
	private static final String CONTAINER = "com.seibel.distanthorizons.common.render.blaze."
			+ "objects.BlazeGenericObjectVertexContainer";
	private static final String EVENT = "com.seibel.distanthorizons.api.methods.events."
			+ "abstractEvents.DhApiBeforeGenericObjectRenderEvent";
	private static final String EVENT_INJECTOR =
			"com.seibel.distanthorizons.coreapi.DependencyInjection.ApiEventInjector";

	/** The one state of a group's buffer that means there is something uploaded to draw. */
	private static final String UPLOADED = "RENDER";

	/** Whether DH's own drawing of them is held off, which is what makes them the pack's. */
	private static boolean held;

	/** False once the road to that switch has been walked and failed, or DH is not there. */
	private static boolean holdable = true;

	private static Object renderingSwitch;
	private static MethodHandle playersOwnValue;

	/** The three members of DH's config value this class sets it through, found once. */
	private static Method clearValue;
	private static Method setValueNamed;
	private static Method setValuePlain;

	/** How often in a row a held switch could not be handed back, and when to stop trying. */
	private static int handBackFailures;
	private static final int HAND_BACK_PATIENCE = 200;

	/**
	 * How many frames in a row the pack did not draw the boxes it had taken, and how long they
	 * are then left with DH. A target with no image yet may last, and throwing DH's switch one
	 * way and back on every frame of that is work for nothing.
	 */
	private static int lentInARow;
	private static int restFrames;
	private static final int LENDS_BEFORE_REST = 3;
	private static final int REST_FRAMES = 120;

	/** Said once a session: the switch is thrown again after every frame it was lent back for. */
	private static boolean saidHeld;

	private static boolean resolved;

	/** False once the boxes turned out not to be readable, which closes this class for the session. */
	private static boolean readable = true;

	private static Field rendererField;
	private static Class<?> rendererType;
	private static Field groupsField;

	private static Class<?> groupType;
	private static MethodHandle beforeRender;
	private static MethodHandle afterRender;
	private static Field activeField;
	private static MethodHandle update;
	private static Field containerField;
	private static MethodHandle origin;
	private static Field originX;
	private static Field originY;
	private static Field originZ;
	private static MethodHandle skyLight;
	private static MethodHandle blockLight;

	private static Class<?> containerType;
	private static MethodHandle stateMethod;
	private static Field verticesField;
	private static Field indicesField;
	private static Field boxCountField;

	/** DH's own event for one group. All five null where it could not be reached. */
	private static Object eventInjector;
	private static MethodHandle fireEvent;
	private static Class<?> eventType;
	private static Object eventParam;
	private static MethodHandle eventUpdate;

	/** Refilled every frame and handed over within it; nothing downstream keeps the list. */
	private static final List<Group> GROUPS = new ArrayList<>();

	/**
	 * Every {@link Group} this class has made, which is where the list above takes its entries
	 * from: DH keeps its clouds in several hundred groups, and one object a group a frame is
	 * several hundred a frame for nothing.
	 */
	private static final List<Group> POOL = new ArrayList<>();

	/** The groups behind that list, in step with it, for the call each is owed once it is drawn. */
	private static final List<Object> DRAWN = new ArrayList<>();

	private static boolean reported;

	private DhObjects() {
	}

	/**
	 * One group of boxes: where its origin stands, in blocks of the world, the light all of it is
	 * under, and the buffers it is drawn from. The origin is a double on purpose: what the vertex
	 * stage is handed is the origin minus the camera, and the subtraction has to be done before
	 * the narrowing. Pooled, written again every frame and read within the call it is handed in.
	 */
	static final class Group {

		double x;
		double y;
		double z;
		int blockLight;
		int skyLight;
		GpuBuffer vertices;
		GpuBuffer indices;
		int indexCount;

		private Group() {
		}
	}

	/** Whether DH's own drawing is held off right now. */
	static boolean held() {
		return held;
	}

	/**
	 * Takes DH's boxes for the pack while it can serve them, and hands them back once it cannot.
	 * Called every frame a pack is drawn, with its answer, which costs nothing while it stands.
	 * <p>
	 * <strong>Taking them is holding DH's own drawing off, and nothing else</strong>: the boxes are
	 * drawn from {@link #draw} only while this has taken, so the two can never both draw a frame's
	 * clouds. A switch DH refuses to have set closes the road, and DH keeps drawing them itself.
	 *
	 * @param served whether the pack being drawn has a program for them that still draws, the
	 *               player wants it used, and every hook this depends on is attached
	 */
	static void take(boolean served) {
		if (!holdable) {
			// The road is closed; all that may be left to do on it is to let go.
			release();

			return;
		}

		boolean take = served && readable && VitrailBridge.standing();
		if (take && !held && restFrames > 0) {
			restFrames--;

			return;
		}

		if (take == held) {
			return;
		}

		try {
			Boolean took = hold(take ? Boolean.FALSE : null);
			if (took == null) {
				// DH has not published its config yet; asked again on the next frame.
				return;
			}

			if (take && !took) {
				holdable = false;
				VitrailExtras.LOG.info("Distant Horizons does not let its own drawing of its clouds "
						+ "and beacon beams be held off through its API, so it keeps drawing them "
						+ "itself, lit by nothing of the pack's");

				return;
			}

			// A switch DH would not hand back is still held, and saying otherwise would leave
			// nobody drawing what it holds off: asked again on the next frame instead.
			if (!take && !took) {
				return;
			}

			held = take;
			if (take && !saidHeld) {
				saidHeld = true;
				VitrailExtras.LOG.info("Distant Horizons holds off its own drawing of its clouds, "
						+ "beacon beams and other generic objects, which the pack's dh_generic "
						+ "program draws instead");
			}
		} catch (ClassNotFoundException e) {
			// The ordinary case: DH is simply not installed.
			holdable = false;
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			// Handed back before the road is closed. Whether DH's switch was thrown before this
			// failed is not known, so it counts as held until DH has confirmed letting go of it:
			// a switch written off here and still set would be a sky with nobody drawing DH's
			// clouds in it. release() goes on trying, from every frame and from the watchdog.
			boolean back = false;
			try {
				back = Boolean.TRUE.equals(hold(null));
			} catch (ReflectiveOperationException | RuntimeException | LinkageError swallowed) {
				e.addSuppressed(swallowed);
			}

			held = !back && (take || held) && renderingSwitch != null;
			holdable = false;
			VitrailExtras.LOG.info("Distant Horizons keeps drawing its own clouds and beacon beams, "
					+ "the switch for them not being one this add-on can reach: {}", e.toString());
		}
	}

	/**
	 * Lets go of DH's switch whatever else is true, for the moments nothing may be asked of Vitrail
	 * any more: a hook that turned out not to be attached, a pack that stopped being drawn.
	 */
	static void release() {
		if (!held) {
			return;
		}

		try {
			if (Boolean.TRUE.equals(hold(null))) {
				held = false;
				handBackFailures = 0;

				return;
			}
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			VitrailExtras.LOG.debug("Distant Horizons' generic object switch cannot be handed back", e);
		}

		// Tried again on the next call, but not for ever: a DH that will not answer is not asked
		// two hundred times a second for the rest of the session.
		if (++handBackFailures >= HAND_BACK_PATIENCE) {
			held = false;
			VitrailExtras.LOG.warn("Distant Horizons would not take back the switch for its clouds "
					+ "and beacon beams after {} tries. If they are missing, switch its generic object "
					+ "rendering off and on again in its own settings", HAND_BACK_PATIENCE);
		}
	}

	/**
	 * Sets DH's switch for all of its generic objects to one value, or hands it back to the player
	 * when it is null.
	 *
	 * @return whether it took, or null while DH has published no config yet
	 */
	private static Boolean hold(Boolean value) throws ReflectiveOperationException {
		if (renderingSwitch == null) {
			Field field = Class.forName(DELAYED).getField("configs");
			Object configs = field.get(null);
			if (configs == null) {
				return null;
			}

			// Every step is asked of the type DECLARED at the step above it, an interface of DH's
			// published API, rather than of the object in hand.
			Method graphics = field.getType().getMethod("graphics");
			Method genericRendering = graphics.getReturnType().getMethod("genericRendering");
			Method rendering = genericRendering.getReturnType().getMethod("renderingEnabled");

			Class<?> switchType = rendering.getReturnType();
			playersOwnValue = MethodHandles.publicLookup()
					.unreflect(switchType.getMethod("getTrueValue"))
					.asType(MethodType.methodType(Object.class, Object.class));
			clearValue = switchType.getMethod("clearValue");
			// DH has two spellings of the setter, one naming who set it, and a DH that only has
			// the older one is still served through it.
			try {
				setValueNamed = switchType.getMethod("setValue", Object.class, String.class);
			} catch (NoSuchMethodException e) {
				setValuePlain = switchType.getMethod("setValue", Object.class);
			}

			renderingSwitch = rendering.invoke(genericRendering.invoke(graphics.invoke(configs)));
		}

		return set(renderingSwitch, value);
	}

	/** Sets DH's API override of the switch, or clears it when the value is null. */
	private static boolean set(Object one, Boolean value) throws ReflectiveOperationException {
		if (value == null) {
			return Boolean.TRUE.equals(clearValue.invoke(one));
		}

		return Boolean.TRUE.equals(setValueNamed != null
				? setValueNamed.invoke(one, value, VitrailExtras.NAME)
				: setValuePlain.invoke(one, value));
	}

	/**
	 * Draws this frame's boxes with the pack's own program, at the point of DH's pass where DH
	 * would have drawn them: straight after the opaque half of its terrain. Quiet unless
	 * {@link #take} has taken them.
	 *
	 * @param params the frame's parameters as DH handed them to its terrain renderer
	 */
	static void draw(Object params) {
		if (!held || params == null) {
			return;
		}

		// Asked before anything of DH's is touched, because this pass is entered whether or not a
		// pack is still being drawn. Handed back here, DH draws them on this very frame: its own
		// test of the switch stands after the call this is reached from.
		if (!readable || !ObjectsDraw.drawsObjects()) {
			take(false);

			return;
		}

		// Whether this frame's boxes are already in a recorded pass, which decides what a failure
		// from here on may do with the switch.
		boolean recorded = false;
		try {
			if (!resolved) {
				resolve();
			}

			// The player's own answer and not the one set over it: a player who turned DH's
			// generic objects off wants none, and DH would have drawn none.
			if (!Boolean.TRUE.equals(playersOwn())) {
				return;
			}

			Object renderer = rendererField.get(params);
			if (!rendererType.isInstance(renderer)) {
				throw new IllegalStateException("the level's renderer of them is "
						+ (renderer == null ? "missing" : renderer.getClass().getName()));
			}

			collect(params, (Map<?, ?>) groupsField.get(renderer));
			if (!GROUPS.isEmpty()) {
				report();
				recorded = ObjectsDraw.objects(GROUPS);
			}

			finish(params);

			// Lent back for the one frame the pack did not draw them on, whatever the reason: a
			// target with no image yet, a chain between two states. DH reads its switch after the
			// call this is reached from, so it draws them itself this very frame, and the next
			// frame's take throws the switch again.
			if (!recorded && !GROUPS.isEmpty()) {
				lend();
			} else if (recorded) {
				lentInARow = 0;
			}
		} catch (GpuDeviceLossException e) {
			throw e;
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			readable = false;
			// Handed back for good, and at once where nothing of this frame's boxes is recorded.
			// Where they ARE recorded the switch is kept for this one frame, DH otherwise drawing
			// a second set over the pack's; the head of this method hands it back on the next.
			if (!recorded) {
				take(false);
			}

			VitrailExtras.LOG.warn("Distant Horizons' clouds, beacon beams and other generic objects "
					+ "cannot be read out of that mod, so it keeps drawing them itself for the rest of "
					+ "this session, lit by nothing of the pack's", e);
			DhFeature.note("unreadable");
		} finally {
			// The buffers let go of with the list, a pooled group otherwise holding DH's own.
			for (Group group : GROUPS) {
				group.vertices = null;
				group.indices = null;
			}

			GROUPS.clear();
			DRAWN.clear();
		}
	}

	private static Object playersOwn() throws ReflectiveOperationException {
		try {
			return playersOwnValue.invokeExact(renderingSwitch);
		} catch (RuntimeException | Error e) {
			throw e;
		} catch (Throwable e) {
			throw new InvocationTargetException(e);
		}
	}

	/** Lets go of DH's switch for the frame in hand, so that DH draws what the pack did not. */
	private static void lend() {
		try {
			if (Boolean.TRUE.equals(hold(null))) {
				held = false;
				// Lent a few frames running, the pack is not about to draw them: left with DH for
				// a while before the switch is thrown again.
				if (++lentInARow >= LENDS_BEFORE_REST) {
					lentInARow = 0;
					restFrames = REST_FRAMES;
				}
			}
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			VitrailExtras.LOG.debug("Distant Horizons' generic object switch cannot be lent back", e);
		}
	}

	private static void collect(Object params, Map<?, ?> groups)
			throws ReflectiveOperationException {
		try {
			for (Object group : groups.values()) {
				if (groupType.isInstance(group)) {
					collect(params, group);
				}
			}
		} catch (ReflectiveOperationException | RuntimeException | Error e) {
			throw e;
		} catch (Throwable e) {
			throw new InvocationTargetException(e);
		}
	}

	/**
	 * Gives every group that was listed the call it is owed once the frame's boxes are down, drawn
	 * or not: it is where a group undoes what it prepared.
	 */
	private static void finish(Object params) throws ReflectiveOperationException {
		try {
			for (Object group : DRAWN) {
				afterRender.invokeExact(group, params);
			}
		} catch (RuntimeException | Error e) {
			throw e;
		} catch (Throwable e) {
			throw new InvocationTargetException(e);
		}
	}

	/** One group of that walk, which leaves early wherever DH's own walk would have. */
	private static void collect(Object params, Object group) throws Throwable {
		beforeRender.invokeExact(group, params);
		if (!activeField.getBoolean(group) || cancelled(params, group)) {
			return;
		}

		update.invokeExact(group);

		Object container = containerField.get(group);
		if (!containerType.isInstance(container)) {
			return;
		}

		Object state = stateMethod.invokeExact(container);
		if (!UPLOADED.equals(String.valueOf(state))) {
			return;
		}

		int boxes = boxCountField.getInt(container);
		Object vertices = verticesField.get(container);
		Object indices = indicesField.get(container);
		if (boxes <= 0 || !(vertices instanceof GpuBuffer vertexBuffer)
				|| !(indices instanceof GpuBuffer indexBuffer)
				|| vertexBuffer.isClosed() || indexBuffer.isClosed()) {
			return;
		}

		// A buffer shorter than its boxes need at the width this add-on declares is one DH no
		// longer writes the way it is read here, and drawing it would read past its end.
		if (vertexBuffer.size() < (long) boxes * ObjectMesh.BOX_VERTICES * ObjectMesh.STRIDE
				|| indexBuffer.size() < (long) boxes * ObjectMesh.BOX_INDICES * Integer.BYTES) {
			throw new IllegalStateException("a group of " + boxes + " boxes carries "
					+ vertexBuffer.size() + " bytes of vertices and " + indexBuffer.size()
					+ " of indices, which is less than the layout this add-on reads them by");
		}

		if (POOL.size() == GROUPS.size()) {
			POOL.add(new Group());
		}

		Object at = origin.invokeExact(group);
		Group listed = POOL.get(GROUPS.size());
		listed.x = originX.getDouble(at);
		listed.y = originY.getDouble(at);
		listed.z = originZ.getDouble(at);
		listed.blockLight = (int) blockLight.invokeExact(group);
		listed.skyLight = (int) skyLight.invokeExact(group);
		listed.vertices = vertexBuffer;
		listed.indices = indexBuffer;
		listed.indexCount = boxes * ObjectMesh.BOX_INDICES;
		GROUPS.add(listed);
		DRAWN.add(group);
	}

	/** Asks whoever listens to DH's own event whether this group is to be left out. */
	private static boolean cancelled(Object params, Object group) throws Throwable {
		if (fireEvent == null) {
			return false;
		}

		eventUpdate.invokeExact(eventParam, params, group);

		return (boolean) fireEvent.invokeExact(eventInjector, (Object) eventType, eventParam);
	}

	/** Says once what DH's groups really hold, which is what tells a reader they are reachable. */
	private static void report() {
		if (reported) {
			return;
		}

		reported = true;
		int boxes = 0;
		for (Group group : GROUPS) {
			boxes += group.indexCount / ObjectMesh.BOX_INDICES;
		}

		VitrailExtras.LOG.info("Distant Horizons' generic objects are reachable on this backend: {} "
				+ "groups, {} boxes", GROUPS.size(), boxes);
	}

	/** Opens the road into DH. Public for the build's audit, which walks it against DH's jar. */
	public static void resolve() throws ReflectiveOperationException {
		resolve(DhObjects.class.getClassLoader());
	}

	public static void resolve(ClassLoader loader) throws ReflectiveOperationException {
		resolved = true;

		Class<?> apiParams = Class.forName(API_PARAMS, false, loader);
		rendererField = Class.forName(RENDER_PARAMS, false, loader).getField("genericRenderer");

		rendererType = Class.forName(RENDERER, false, loader);
		// The one member of this road DH keeps to itself: its renderer publishes how to add a
		// group and how to remove one, and not which groups it holds.
		groupsField = rendererType.getDeclaredField("boxGroupById");
		groupsField.setAccessible(true);

		MethodHandles.Lookup lookup = MethodHandles.publicLookup();
		MethodType toldOfAFrame = MethodType.methodType(void.class, Object.class, Object.class);
		MethodType level = MethodType.methodType(int.class, Object.class);

		groupType = Class.forName(GROUP, false, loader);
		beforeRender = lookup.unreflect(groupType.getMethod("preRender", apiParams))
				.asType(toldOfAFrame);
		afterRender = lookup.unreflect(groupType.getMethod("postRender", apiParams))
				.asType(toldOfAFrame);
		activeField = groupType.getField("active");
		update = lookup.unreflect(groupType.getMethod("tryUpdateInstancedDataAsync"))
				.asType(MethodType.methodType(void.class, Object.class));
		containerField = groupType.getField("vertexBufferContainer");

		Method place = groupType.getMethod("getOriginBlockPos");
		origin = lookup.unreflect(place).asType(MethodType.methodType(Object.class, Object.class));
		originX = place.getReturnType().getField("x");
		originY = place.getReturnType().getField("y");
		originZ = place.getReturnType().getField("z");
		skyLight = lookup.unreflect(groupType.getMethod("getSkyLight")).asType(level);
		blockLight = lookup.unreflect(groupType.getMethod("getBlockLight")).asType(level);

		containerType = Class.forName(CONTAINER, false, loader);
		stateMethod = lookup.unreflect(containerType.getMethod("getState"))
				.asType(MethodType.methodType(Object.class, Object.class));
		verticesField = containerType.getField("vboGpuBuffer");
		indicesField = containerType.getField("indexGpuBuffer");
		boxCountField = containerType.getField("uploadedBoxCount");
		if (!GpuBuffer.class.isAssignableFrom(verticesField.getType())
				|| !GpuBuffer.class.isAssignableFrom(indicesField.getType())
				|| boxCountField.getType() != int.class || activeField.getType() != boolean.class
				|| originX.getType() != double.class) {
			throw new NoSuchFieldException("Distant Horizons keeps a group's buffers in other types "
					+ "than this add-on reads them as");
		}

		resolveEvent(lookup, apiParams, loader);
	}

	/**
	 * Opens the road to DH's own event for one group, and leaves it shut rather than failing where
	 * it cannot be opened: what is lost without it is another mod's word about a group.
	 */
	private static void resolveEvent(MethodHandles.Lookup lookup, Class<?> apiParams,
			ClassLoader loader) {
		try {
			Class<?> event = Class.forName(EVENT, false, loader);
			Class<?> param = Class.forName(EVENT + "$EventParam", false, loader);
			Constructor<?> made = param.getConstructor();
			MethodHandle updated = lookup
					.unreflect(param.getMethod("update", apiParams,
							Class.forName(API_GROUP, false, loader)))
					.asType(MethodType.methodType(void.class, Object.class, Object.class,
							Object.class));

			Class<?> injector = Class.forName(EVENT_INJECTOR, false, loader);
			Field instanceField = injector.getField("INSTANCE");
			// Generic in DH's source and erased here: an event class, and what it is fired with.
			MethodHandle fire = lookup
					.unreflect(injector.getMethod("fireAllEvents", Class.class, Object.class))
					.asType(MethodType.methodType(boolean.class, Object.class, Object.class,
							Object.class));

			eventParam = made.newInstance();
			eventUpdate = updated;
			eventInjector = instanceField.get(null);
			eventType = event;
			fireEvent = fire;
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			fireEvent = null;
			VitrailExtras.LOG.info("Distant Horizons' event for one generic object cannot be reached, "
					+ "so a mod that cancels one of them through it is not heard while a pack draws "
					+ "them: {}", e.toString());
		}
	}

	/** Whether the road to DH's event is open, for the build's audit. */
	public static boolean eventReachable() {
		return fireEvent != null;
	}
}
