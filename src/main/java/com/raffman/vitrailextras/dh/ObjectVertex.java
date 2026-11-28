package com.raffman.vitrailextras.dh;

import dev.vitrail.glsl.DistantVertex;
import dev.vitrail.glsl.VertexPrologue;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the boxes Distant Horizons calls generic objects carry, and how the names a
 * {@code dh_generic} program reads are made out of them. Adapted from Vitrail's own
 * {@code DistantVertex}, whose place it takes while one of those programs is being translated
 * ({@link ObjectTranslation}).
 * <p>
 * DH's clouds, its beacon beams and whatever another mod registers through its API are all one
 * thing to that mod, a group of boxes, and on the Blaze backend a group is one vertex buffer of
 * twenty bytes a vertex in three elements: the position as three floats, the colour as four
 * normalised bytes, and a material byte with three bytes of padding behind it
 * ({@code common/render/blaze/BlazeDhGenericObjectRenderer.java:173-181}, written by
 * {@code common/render/blaze/objects/BlazeGenericObjectVertexContainer.java:174-196}).
 * <p>
 * The boxes arrive already scaled and placed inside their group, twenty four vertices each. What
 * is left to add is where the GROUP stands, which arrives in a uniform block with the subtraction
 * of the camera done on the CPU in doubles before it is narrowed. So {@code gl_Vertex} is the box
 * corner plus the group's origin minus the camera, the camera relative world space every other
 * family of Vitrail hands a pack.
 * <p>
 * <strong>The normal is the face, and the face is the vertex's own number.</strong> The builder
 * writes the six faces of a box in one fixed order, four vertices each, so the face is the vertex
 * index modulo twenty four, divided by four. Iris reads the same table off {@code gl_VertexID}
 * ({@code DHGenericTransformer.java:132} and {@code :144}).
 * <p>
 * <strong>The light is the group's and not the vertex's</strong>, one block level and one sky
 * level for every box in it, normalised as the far terrain's pair is, level {@code i} as
 * {@code (i + 0.5) / 16}, block light first.
 * <p>
 * <strong>Only the elements the pack really reads are declared</strong>, for the reason Vitrail's
 * {@code DistantVertex} gives: an element declared and never read may be dropped from the compiled
 * module and take the location of every element after it down one.
 * <p>
 * The element and block member names carry a layout tag. Vitrail keeps translated programs on
 * disk, keyed among other things by the elements a stage declares, so a later version of this
 * add-on that writes another head has to change the tag, or it would be served the old text.
 */
public final class ObjectVertex {

	/** Three floats, a corner of a box inside its group. */
	public static final String POSITION = "rvx1Position";

	/** Four normalised bytes, the colour the box was registered with. */
	public static final String COLOUR = "rvx1Color";

	/** One byte, the block category a pack branches on as {@code dhMaterialId}. */
	public static final String MATERIAL = "rvx1Material";

	/** Where this group's origin stands, in blocks, relative to the camera. */
	static final String OBJECT_OFFSET = "rvx1ObjectOffset";

	/** The group's light as a pack reads a light map coordinate: block light, then sky light. */
	static final String OBJECT_LIGHT = "rvx1ObjectLight";

	/** The elements a group's buffer carries, in its own order. The padding is nobody's to read. */
	static final List<String> ATTRIBUTES = List.of(POSITION, COLOUR, MATERIAL);

	/** How many vertices one box is written as, six faces of four. */
	private static final int BOX_VERTICES = 24;

	/**
	 * The function Vitrail's wrapper calls before the pack's own body, and the uniform block its far
	 * terrain pass binds once a draw. Both are Vitrail's names and have to be met exactly, so they
	 * are read off the running Vitrail rather than compiled in.
	 */
	private static final String PROLOGUE = constant("PROLOGUE", "ofDistantVertex");
	static final String BLOCK = constant("SECTION_BLOCK", "OfDistantSection");

	private ObjectVertex() {
	}

	private static String constant(String field, String fallback) {
		try {
			return (String) DistantVertex.class.getField(field).get(null);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			return fallback;
		}
	}

	/** Which elements one vertex stage really reads, out of the two that may be left off. */
	static Set<String> reads(Set<String> used, Map<String, String> synthesized) {
		Set<String> reads = new LinkedHashSet<>();
		reads.add(POSITION);
		if (used.contains("of_Color")) {
			reads.add(COLOUR);
		}

		if (VertexPrologue.globals(used, synthesized, Map.of()).containsKey("dhMaterialId")) {
			reads.add(MATERIAL);
		}

		return reads;
	}

	/** The whole format for a pack reading those elements: DH's order, and only what was asked for. */
	static List<String> carried(Set<String> reads) {
		return ATTRIBUTES.stream().filter(reads::contains).toList();
	}

	/**
	 * The head of a {@code dh_generic} vertex stage: the elements the mesh carries, the group's own
	 * origin and light, the names made out of them, and constants for everything a box has not got.
	 */
	static List<String> prologue(List<String> carried, Set<String> used,
			Map<String, String> synthesized) {
		List<String> lines = new ArrayList<>();

		for (String attribute : carried) {
			lines.add("in " + type(attribute) + " " + attribute + ";");
		}

		lines.add("layout(std140) uniform " + BLOCK + " {");
		lines.add("\tvec3 " + OBJECT_OFFSET + ";");
		lines.add("\tvec2 " + OBJECT_LIGHT + ";");
		lines.add("};");

		lines.add("vec4 of_Vertex;");
		lines.add("vec4 of_Color;");
		lines.add("vec3 of_Normal;");

		// The six faces of a box in the order DH's builder writes them: least Z, greatest Z, least X,
		// greatest X, least Y, greatest Y
		// (common/render/blaze/objects/BlazeGenericObjectVertexContainer.java:134-172).
		lines.add("const vec3 rvx1ObjectFaces[6] = vec3[6](vec3(0.0, 0.0, -1.0), "
				+ "vec3(0.0, 0.0, 1.0), vec3(-1.0, 0.0, 0.0), vec3(1.0, 0.0, 0.0), "
				+ "vec3(0.0, -1.0, 0.0), vec3(0.0, 1.0, 0.0));");

		// Nothing of the atlas and nothing above the light map, which is what a box has not got.
		lines.add("#define of_MultiTexCoord0 vec4(0.0, 0.0, 0.0, 1.0)");
		lines.add("#define of_MultiTexCoord1 vec4(" + OBJECT_LIGHT + ", 0.0, 1.0)");
		lines.add("#define of_MultiTexCoord2 vec4(" + OBJECT_LIGHT + ", 0.0, 1.0)");
		lines.addAll(VertexPrologue.blankTexCoords());

		boolean material = carried.contains(MATERIAL);
		Map<String, String> globals = VertexPrologue.globals(used, synthesized, Map.of());
		globals.forEach((name, type) -> lines.add("dhMaterialId".equals(name) && material
				? type + " " + name + ";"
				: VertexPrologue.declaration(name, type)));

		lines.add("void " + PROLOGUE + "() {");
		lines.add("\tof_Vertex = vec4(" + POSITION + " + " + OBJECT_OFFSET + ", 1.0);");
		// The colour the box was registered with and nothing multiplied into it: a pack lights its
		// own fragment out of lmCoord and its own normal. Iris hands the element alone as well.
		lines.add("\tof_Color = " + (carried.contains(COLOUR) ? COLOUR : "vec4(1.0)") + ";");
		// The index and not the identifier: the two differ by the draw's base vertex, which is
		// nought on every draw of this family, and the index is the name the backend's compiler has.
		lines.add("\tof_Normal = rvx1ObjectFaces[(gl_VertexIndex % " + BOX_VERTICES + ") / 4];");
		if (globals.containsKey("dhMaterialId") && material) {
			lines.add("\tdhMaterialId = " + material(globals.get("dhMaterialId")) + ";");
		}

		lines.add("}");

		return List.copyOf(lines);
	}

	/** The material byte in the shape the pack declared the name under. */
	private static String material(String type) {
		return switch (type) {
			case "int" -> "int(" + MATERIAL + ")";
			case "uint" -> MATERIAL;
			case "float" -> "float(" + MATERIAL + ")";
			default -> type + "(" + MATERIAL + ")";
		};
	}

	/** The GLSL type of one element, which is the one its format gives it. */
	private static String type(String attribute) {
		return switch (attribute) {
			case POSITION -> "vec3";
			case COLOUR -> "vec4";
			// MATERIAL: one unsigned byte.
			default -> "uint";
		};
	}
}
