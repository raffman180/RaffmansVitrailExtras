package com.raffman.vitrailextras.dh;

import com.raffman.vitrailextras.VitrailExtras;

import dev.vitrail.glsl.PackProgram;
import dev.vitrail.glsl.VertexInputs;
import dev.vitrail.pack.model.AlphaTest;
import dev.vitrail.pack.option.OptionValue;
import dev.vitrail.pack.source.OpenedPack;
import dev.vitrail.render.DistantDraw;
import dev.vitrail.render.GeometryHold;
import dev.vitrail.render.GraphicsApi;
import dev.vitrail.render.PackValues;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.device.GpuDeviceLossException;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * The fifth draw of Vitrail's far terrain family, which is no half of the terrain: the boxes DH
 * draws besides it, drawn with the pack's own {@code dh_generic}. Adapted from what Vitrail's
 * patch added to its {@code DistantDraw}, and kept beside that class instead of inside it.
 * <p>
 * <strong>Into the far terrain's own targets and its own depth image</strong>, which is where
 * Iris draws them ({@code compat/dh/DHCompatInternal.java:72} beside {@code :92}). So a cloud of
 * DH's is in {@code dhDepthTex} like a hill of DH's, and the pack's own Distant Horizons branches
 * fog and light it from there.
 * <p>
 * <strong>The program lives in Vitrail's own table</strong>, under a key of its own beside the
 * four halves of the terrain. Vitrail then rotates it, releases it with the pack and compiles it
 * ahead with the rest, exactly as the patched Vitrail did, and nothing here has to follow a pack's
 * life. What is kept here is only what one frame knows.
 */
final class ObjectsDraw {

	/** The key the boxes' program stands under in the far terrain's table, and its debug name. */
	static final String KEY = "distant_generic";

	/**
	 * The name is Iris's and so is what it falls back on, {@code dh_terrain}: most packs ship no
	 * {@code dh_generic} and draw DH's clouds with the program that draws its hills. Neither a
	 * water half nor a shadow half: DH draws them once, from the camera, after its opaque terrain.
	 */
	private static final String PROGRAM = "dh_generic";

	/** The opaque half's key, which is what decides whether the pack draws the far terrain at all. */
	private static final String OPAQUE = "distant";

	/** What Vitrail files a refusal of the opaque half's program under, for as long as a pack is loaded. */
	private static final String OPAQUE_REFUSED = "prepare:distant";

	/** A vec3 and a vec2 under std140: the vec3 in the first sixteen bytes, the vec2 on the next. */
	private static final int BLOCK_BYTES = 32;

	private static final Places PLACES = new Places();

	/** The far terrain draw the boxes were drawn into this frame, or null where none were. */
	private static Object drewOn;

	/** The program that refused or failed, latched until the pack that built it is gone. */
	private static Object brokenProgram;

	private ObjectsDraw() {
	}

	/**
	 * Reads the pack for the boxes, once the terrain's own programs are settled and before Vitrail
	 * decides whether the far terrain is drawn at all.
	 * <p>
	 * <strong>Only where the pack draws the terrain</strong>, which is Iris's shape
	 * ({@code compat/dh/DHCompatInternal.java:55-72}): one landscape lit by two engines does not
	 * compose, and a cloud lit by the pack over hills lit by DH is that. A failure here costs the
	 * boxes and nothing else.
	 *
	 * @param shared the opening of the pack Vitrail is reading through, or null where it has none
	 */
	static void read(Object draw, Object shared) {
		Map<String, Object> programs = VitrailBridge.programs(draw);
		if (!programs.containsKey(OPAQUE) || programs.containsKey(KEY)) {
			return;
		}

		Object fileName = VitrailBridge.packPath(draw).getFileName();
		try {
			String place = VitrailBridge.place(draw);
			DistantDraw.Element element = new DistantDraw.Element(KEY, PROGRAM, false, false);
			// No sampled alpha for a threshold to cut, and no coverage mask, as for the terrain.
			List<PackProgram.GeometryElement> names = List.of(new PackProgram.GeometryElement(KEY,
					PROGRAM, AlphaTest.OFF, VertexInputs.DISTANT, false));

			PackProgram.Distant objects;
			ObjectTranslation.begin();
			try {
				objects = shared instanceof OpenedPack opened
						? PackProgram.loadDistant(opened, place, names)
						: PackProgram.loadDistant(VitrailBridge.packPath(draw), place, names,
								chosen(draw), VitrailBridge.profile(draw));
			} finally {
				ObjectTranslation.end();
			}

			PackProgram.Loaded one = objects.programs().get(KEY);
			if (one == null) {
				VitrailExtras.LOG.info("{} serves nothing in {} for Distant Horizons' generic objects, "
						+ "so that mod keeps drawing its clouds and beacon beams itself", fileName,
						place.isEmpty() ? "its root" : place);

				return;
			}

			List<?> writes = VitrailBridge.writes(draw, element, one);
			if (writes == null) {
				return;
			}

			Object program;
			ObjectTranslation.forgetBlend();
			ObjectTranslation.begin();
			try {
				program = VitrailBridge.of(one, element, objects.carried(),
						VitrailBridge.values(draw), VitrailBridge.load(draw), writes,
						VitrailBridge.chainTargets(draw), VitrailBridge.targets(draw),
						VitrailBridge.chainRuns(draw));
			} finally {
				ObjectTranslation.end();
			}

			// The program was built by Vitrail's own factory with two answers swapped on the way,
			// the format and the blending. One that was not swapped is a pipeline bound to the
			// terrain's mesh or writing opaque clouds, and neither may reach a frame.
			if (!ObjectTranslation.blendFired()) {
				VitrailBridge.release(program);
				DhFeature.fail("vitrail_mismatch", "the hook that makes the generic object program "
						+ "blend did not attach to this Vitrail", null);

				return;
			}

			programs.put(KEY, program);
			VitrailExtras.LOG.info("{} draws Distant Horizons' generic objects with {}", fileName,
					one.path());
		} catch (IOException | ReflectiveOperationException | RuntimeException | LinkageError e) {
			VitrailExtras.LOG.error("Could not prepare the generic object program of " + fileName
					+ ", so Distant Horizons keeps drawing its clouds and beacon beams itself", e);
		}
	}

	@SuppressWarnings("unchecked")
	private static Map<String, OptionValue> chosen(Object draw) {
		return (Map<String, OptionValue>) VitrailBridge.chosen(draw);
	}

	/**
	 * Whether the pack being drawn has a program for DH's boxes that still draws. False until the
	 * pack has been read, and false again once that program has refused or failed.
	 * <p>
	 * <strong>And false wherever the far terrain itself is DH's</strong>, for good or for now. For
	 * good is a far terrain that stopped after an error or whose opaque program refused to
	 * prepare: boxes drawn here would stand alone in a depth image holding nothing else, lit by
	 * one engine over hills lit by the other. For now is a chain that runs and is not yet
	 * drawable, which is every frame of a warm-up: a switch held through it is a sky with nobody
	 * drawing DH's clouds in it until the compiles are in.
	 */
	static boolean servesObjects(Object draw) {
		if (!VitrailBridge.read(draw) || VitrailBridge.broken(draw)) {
			return false;
		}

		Object program = VitrailBridge.programs(draw).get(KEY);
		if (program == null) {
			brokenProgram = null;

			return false;
		}

		return program != brokenProgram
				&& !VitrailBridge.refused(draw).contains(OPAQUE_REFUSED)
				&& (!VitrailBridge.chainRuns(draw)
						|| VitrailBridge.drawable(VitrailBridge.owner(draw)));
	}

	/**
	 * The same question asked from inside DH's own pass, where there may be no pack being drawn
	 * any more to ask it of.
	 */
	static boolean drawsObjects() {
		Object draw = VitrailBridge.distant();

		return draw != null && servesObjects(draw);
	}

	/** Whether the boxes were drawn into this draw's depth image on the frame in hand. */
	static boolean objectsDrew(Object draw) {
		return drewOn == draw;
	}

	/** The depth image for a frame that held boxes and no terrain; null where it held neither. */
	static GpuTextureView servedDepth(Object draw) {
		return drewOn == draw ? VitrailBridge.depthView(draw) : null;
	}

	static void rotate() {
		drewOn = null;
		PLACES.rotate();
	}

	static void close() {
		drewOn = null;
		brokenProgram = null;
		PLACES.close();
	}

	/**
	 * Draws the boxes with the pack's own {@code dh_generic}. The answer decides what DH does
	 * next: on a no the caller lets go of DH's switch for the frame, and DH draws them itself a
	 * few lines further down its own pass.
	 *
	 * @param groups every group DH would have drawn, in the order it listed them. Read here and
	 *               not kept
	 * @return whether the pack really drew them
	 */
	static boolean objects(List<DhObjects.Group> groups) {
		Object draw = VitrailBridge.distant();
		GpuDevice device = RenderSystem.tryGetDevice();
		Minecraft minecraft = Minecraft.getInstance();
		if (draw == null || device == null || minecraft == null || groups.isEmpty()) {
			return false;
		}

		Object program = VitrailBridge.programs(draw).get(KEY);
		if (program == null || program == brokenProgram) {
			return false;
		}

		try {
			return record(draw, program, device, minecraft, groups);
		} catch (GpuDeviceLossException e) {
			throw e;
		} catch (RuntimeException e) {
			// Latched on its own, and the far terrain keeps going: what stops here is the pack's
			// drawing of DH's boxes, which servesObjects hands back to DH on the next frame.
			brokenProgram = program;
			VitrailExtras.LOG.error("Stopped drawing Distant Horizons' clouds, beacon beams and "
					+ "other generic objects with the shader pack after an error, so that mod draws "
					+ "them itself for the rest of this pack", e);
			DhFeature.note("draw_error");

			return false;
		}
	}

	/** Records the one pass a frame's boxes are drawn in. */
	private static boolean record(Object draw, Object program, GpuDevice device,
			Minecraft minecraft, List<DhObjects.Group> groups) {
		if (!VitrailBridge.read(draw)) {
			return false;
		}

		// Once a frame and never twice: the block the groups are placed by is written from its
		// first slot, and a second writing would move the groups a recorded pass still draws from.
		// Answered yes all the same, the frame's boxes being the pack's already.
		if (drewOn == draw) {
			return true;
		}

		RenderTarget main = minecraft.gameRenderer.mainRenderTarget();
		if (main == null || main.getColorTextureView() == null) {
			return false;
		}

		Object chain = VitrailBridge.owner(draw);
		VitrailBridge.beginFrame(chain);
		if (!VitrailBridge.openTargets(chain, device)
				|| (VitrailBridge.chainRuns(draw) && !VitrailBridge.drawable(chain))) {
			return false;
		}

		if (!VitrailBridge.ensureDepth(draw, device, main)) {
			return false;
		}

		PackValues values = (PackValues) VitrailBridge.values(draw);
		RenderPipeline pipeline =
				VitrailBridge.prepare(program, device, values.world().drawnDistantProjection());
		if (pipeline == null) {
			// Settled for as long as this pack is loaded, as the same refusal is for a half of the
			// terrain, and latched so that DH takes its boxes back rather than nobody drawing them.
			brokenProgram = program;
			VitrailExtras.LOG.warn("The {} program refused to prepare, which Vitrail says on its own "
					+ "line above, so Distant Horizons draws its clouds, beacon beams and other generic "
					+ "objects itself for the rest of this pack", KEY);
			DhFeature.note("program_refused");

			return false;
		}

		GpuTextureView depthView = VitrailBridge.depthView(draw);
		RenderPassDescriptor descriptor =
				VitrailBridge.descriptor(program, main.getColorTextureView(), depthView);
		if (descriptor == null && !VitrailBridge.plain(program)) {
			if (VitrailBridge.refused(draw).add("unallocated:" + KEY)) {
				VitrailExtras.LOG.warn("Distant Horizons' generic objects are left out of such frames "
						+ "because one of the pack's colour targets had no image yet, so the pass they "
						+ "wanted could not be built then. That comes and goes with the frame");
			}

			return false;
		}

		CommandEncoder encoder = device.createCommandEncoder();

		// The image is emptied by whoever reaches it first in a frame, and on a frame with no far
		// terrain in view that is here.
		if (!VitrailBridge.drew(draw)) {
			encoder.clearDepthTexture(VitrailBridge.depth(draw), 0.0);
		}

		// The game's own camera, as the far terrain's sections are placed by.
		PLACES.write(device, groups, minecraft.gameRenderer.mainCamera().position());

		try (RenderPass pass = descriptor == null
				? encoder.createRenderPass(() -> "Vitrail " + KEY, main.getColorTextureView(),
						Optional.empty(), depthView, OptionalDouble.empty())
				: GeometryHold.open(encoder, descriptor)) {
			GraphicsApi.setPipeline(pass, pipeline);
			VitrailBridge.bind(program, pass);

			for (int index = 0; index < groups.size(); index++) {
				DhObjects.Group group = groups.get(index);
				pass.setUniform(ObjectVertex.BLOCK, PLACES.slot(index));
				pass.setIndexBuffer(group.indices, IndexType.INT);
				pass.setVertexBuffer(0, group.vertices.slice());
				pass.drawIndexed(group.indexCount, 1, 0, 0, 0);
			}
		}

		drewOn = draw;

		return true;
	}

	/**
	 * One ring of the places DH's groups of boxes stand at, one aligned slot a group. Every frame
	 * writes from the first slot, and {@link #record} is what keeps it to once a frame. It outlives
	 * the pack, as Vitrail's own rings of section corners do.
	 */
	private static final class Places {

		private MappableRingBuffer buffer;
		private int slots;

		/** How far apart two slots stand on this device, asked once a frame. */
		private int stride;

		/** The buffer of the ring this frame wrote into, and its slots as a pass binds them. */
		private GpuBuffer current;
		private GpuBufferSlice[] currentSlots;

		/**
		 * The slots of every buffer of the ring, made once each: a slot is the same slice on
		 * every frame its buffer comes round again, and a sky of clouds is several hundred of
		 * them. Dropped with the ring.
		 */
		private final IdentityHashMap<GpuBuffer, GpuBufferSlice[]> slices = new IdentityHashMap<>();

		/**
		 * Writes every group's origin, relative to the camera, and its light beside it. The
		 * subtraction is done in doubles and narrowed afterwards: far from the world's origin the
		 * two terms are large and their difference is not.
		 */
		void write(GpuDevice device, List<DhObjects.Group> groups, Vec3 camera) {
			int stride = Mth.roundToward(BLOCK_BYTES,
					device.getDeviceInfo().limits().minUniformOffsetAlignment());
			if (this.buffer == null || this.slots < groups.size() || this.stride != stride) {
				if (this.buffer != null) {
					this.buffer.close();
				}

				this.slices.clear();
				this.stride = stride;

				// In steps rather than to the exact count, so that a sky filling with clouds does
				// not reallocate on every frame.
				this.slots = Math.max(16, Mth.smallestEncompassingPowerOfTwo(groups.size()));
				this.buffer = new MappableRingBuffer(() -> "Vitrail Extras far objects",
						GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, this.slots * stride);
			}

			this.current = this.buffer.currentBuffer();
			this.currentSlots = this.slices.get(this.current);
			if (this.currentSlots == null) {
				this.currentSlots = new GpuBufferSlice[this.slots];
				this.slices.put(this.current, this.currentSlots);
			}

			try (GpuBufferSlice.MappedView view = this.current.map(false, true)) {
				ByteBuffer data = view.data();
				if (data.capacity() < (long) groups.size() * stride) {
					throw new IllegalStateException("the block of the groups' places is "
							+ data.capacity() + " bytes for " + groups.size() + " groups");
				}

				// Written straight into the mapping, in the layout std140 gives a vec3 followed by
				// a vec2: the vec3 at nought, the vec2 on the next boundary of eight, at sixteen.
				long at = MemoryUtil.memAddress(data, 0);
				for (int index = 0; index < groups.size(); index++) {
					DhObjects.Group group = groups.get(index);
					MemoryUtil.memPutFloat(at, (float) (group.x - camera.x));
					MemoryUtil.memPutFloat(at + 4L, (float) (group.y - camera.y));
					MemoryUtil.memPutFloat(at + 8L, (float) (group.z - camera.z));
					MemoryUtil.memPutFloat(at + 16L, (group.blockLight + 0.5F) / 16.0F);
					MemoryUtil.memPutFloat(at + 20L, (group.skyLight + 0.5F) / 16.0F);
					at += stride;
				}
			}
		}

		/** The slot one group was written into this frame, as the pass binds it. */
		GpuBufferSlice slot(int index) {
			GpuBufferSlice slot = this.currentSlots[index];
			if (slot == null) {
				slot = this.current.slice((long) index * this.stride, BLOCK_BYTES);
				this.currentSlots[index] = slot;
			}

			return slot;
		}

		void rotate() {
			if (this.buffer != null) {
				this.buffer.rotate();
			}
		}

		void close() {
			if (this.buffer != null) {
				this.buffer.close();
				this.buffer = null;
			}

			this.slices.clear();
			this.current = null;
			this.currentSlots = null;
		}
	}
}
