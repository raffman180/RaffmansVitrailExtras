package com.raffman.vitrailextras.dh;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.vertex.VertexFormat;

import java.util.List;
import java.util.Map;

/**
 * The vertex format Distant Horizons fills a group of boxes with, declared here so that a program
 * of the pack can be bound over it. It is DH's layout, built the way Vitrail builds the far
 * terrain's: only the elements a stage declares, each told how far it is to the next one, so that
 * a hole keeps the offsets around it. The three bytes of padding DH writes behind the material are
 * paid for by the last element's stride.
 */
public final class ObjectMesh {

	/** Where DH writes each element, in bytes from the start of the vertex. */
	private static final Map<String, Integer> OFFSETS = Map.of(
			ObjectVertex.POSITION, 0,
			ObjectVertex.COLOUR, 12,
			ObjectVertex.MATERIAL, 16);

	private static final Map<String, GpuFormat> FORMATS = Map.of(
			ObjectVertex.POSITION, GpuFormat.RGB32_FLOAT,
			ObjectVertex.COLOUR, GpuFormat.RGBA8_UNORM,
			ObjectVertex.MATERIAL, GpuFormat.R8_UINT);

	/**
	 * Twenty bytes: three floats, four colour bytes, the material and three bytes of padding
	 * ({@code common/render/blaze/objects/BlazeGenericObjectVertexContainer.java:174-196}). It
	 * cannot be measured, DH allocating more than it writes, so it is checked as a floor:
	 * {@link DhObjects} closes its road on a group whose buffer is shorter than its boxes need.
	 */
	public static final int STRIDE = 20;

	/** How many vertices DH writes for one box, six faces of four. */
	public static final int BOX_VERTICES = 24;

	/** How many indices it draws one with, six faces of two triangles. */
	public static final int BOX_INDICES = 36;

	private ObjectMesh() {
	}

	/** The format to bind for a stage declaring those elements, in DH's own order. */
	static VertexFormat format(List<String> carried) {
		// Step rate nought, as DH builds its own: nothing is instanced on this backend.
		VertexFormat.Builder builder = VertexFormat.builder(0);
		for (int index = 0; index < carried.size(); index++) {
			String element = carried.get(index);
			int at = OFFSETS.get(element);
			int next = index + 1 < carried.size() ? OFFSETS.get(carried.get(index + 1)) : STRIDE;
			builder.addAttribute(element, next - at, FORMATS.get(element));
		}

		return builder.build();
	}
}
