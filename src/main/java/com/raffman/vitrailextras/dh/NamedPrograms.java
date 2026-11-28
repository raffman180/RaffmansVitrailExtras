package com.raffman.vitrailextras.dh;

import com.raffman.vitrailextras.VitrailExtras;

import net.neoforged.fml.ModList;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Vitrail's list of the geometry programs whose draw buffers its plan answers for, with
 * {@code dh_generic} added to it.
 * <p>
 * The boxes are drawn straight after the opaque half of DH's terrain and so on the near side of
 * the deferred stage, and they are counted nowhere, as the far terrain's own two entries are not:
 * they are drawn where that mod is installed and running, which is no place in particular. So the
 * new entry is the one for {@code dh_terrain} with another name.
 * <p>
 * Built once from the list Vitrail made, and handed out again for that same list. Whatever does
 * not fit hands Vitrail's own list back untouched: a pack shipping its own {@code dh_generic} then
 * has it write its first draw buffer alone, and every other pack notices nothing.
 */
public final class NamedPrograms {

	private static final String NAME = "dh_generic";
	private static final String LIKE = "dh_terrain";

	private static List<?> seen;
	private static List<?> extended;

	private NamedPrograms() {
	}

	public static synchronized List<?> with(List<?> named) {
		if (named == seen) {
			return extended;
		}

		seen = named;
		extended = named;
		try {
			// Settled once for the list and never per call: the two places Vitrail reads it from
			// have to be handed the same entries. Without DH nothing is ever drawn with it.
			if (ModList.get().isLoaded("distanthorizons")) {
				extended = extend(named);
			}
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			VitrailExtras.LOG.info("Vitrail's plan could not be told about dh_generic, so a pack that "
					+ "ships one has it write its first draw buffer only: {}", e.toString());
		}

		return extended;
	}

	private static List<?> extend(List<?> named) throws ReflectiveOperationException {
		Object like = null;
		Field program = null;
		for (Object one : named) {
			if (program == null) {
				program = one.getClass().getDeclaredField("program");
				program.setAccessible(true);
			}

			Object name = program.get(one);
			if (NAME.equals(name)) {
				// A Vitrail that already answers for it.
				return named;
			}

			if (LIKE.equals(name)) {
				like = one;
			}
		}

		if (like == null) {
			return named;
		}

		Class<?> type = like.getClass();
		RecordComponent[] components = type.getRecordComponents();
		if (components == null || components.length != 3
				|| components[0].getType() != String.class
				|| components[1].getType() != boolean.class
				|| components[2].getType() != Predicate.class) {
			throw new NoSuchMethodException(type.getName() + " is not the record this add-on knows");
		}

		Object[] values = new Object[components.length];
		for (int index = 0; index < components.length; index++) {
			Field field = type.getDeclaredField(components[index].getName());
			field.setAccessible(true);
			values[index] = field.get(like);
		}

		values[0] = NAME;
		Constructor<?> made = type.getDeclaredConstructor(String.class, boolean.class, Predicate.class);
		made.setAccessible(true);

		List<Object> all = new ArrayList<>(named);
		all.add(made.newInstance(values));

		return List.copyOf(all);
	}
}
