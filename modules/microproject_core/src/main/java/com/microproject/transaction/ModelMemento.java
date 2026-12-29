/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.transaction;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

import com.microproject.association.Association;

/**
 * The state of every mutable model object reachable from some roots, taken before a command writes
 * and put back when the command fails (#410).
 *
 * <p>Tasks, assignments, links, resources, calendars, outline nodes, schedules and number counters
 * are objects of the model packages, so one walk over their fields covers every edit family and
 * every cascade, and a field added later is covered without a change here. Restoring writes the old
 * values into the same objects: identities held by views, sessions and Undo steps stay valid.</p>
 *
 * <p>Views, listeners, Undo history, locks and the command bookkeeping are not model state. Their
 * packages are not entered, and a field marked {@link CommandState} is skipped. A concurrent map in the
 * model holds derived values, so a restore empties it. The caller holds the mutation barrier from capture
 * to restore.</p>
 */
public final class ModelMemento {
	/** Marks a field that describes a running command or a listener, not the model it changes. */
	@Retention(RetentionPolicy.RUNTIME)
	@Target(ElementType.FIELD)
	public @interface CommandState { }

	/** Marks a collection that is captured, but whose items are other owners, such as the users of a calendar. */
	@Retention(RetentionPolicy.RUNTIME)
	@Target(ElementType.FIELD)
	public @interface BackReferences { }

	/** An object that every open document refers to, such as the resource of unassigned work. */
	public interface SharedAcrossDocuments {
		/** Whether this one is shared: its links are captured, but do not lead into the linked documents. */
		boolean isSharedAcrossDocuments();
	}

	/** Content of a document that lives in a package which holds no model state otherwise. */
	public interface DocumentContent { }

	/** State that a model class inherits from the platform, where fields cannot be read. */
	public interface InheritedState {
		/** The mutable values; model objects among them are followed. */
		Object[] captureInheritedState();

		void restoreInheritedState(Object[] state);
	}

	private static final String ROOT_PACKAGE = "com.microproject.";
	private static final List<String> OUTSIDE = List.of("ui.", "undo.", "document.", "transaction.",
		"collaboration.", "configuration.", "util.", "session.", "persistence.", "exchange.", "command.", "script.",
		"port.", "job.", "user.", "view.", "workspace.", "preference.", "print.", "i18n.", "core.", "application.");
	private static final ClassValue<Shape> SHAPES = new ClassValue<>() {
		@Override protected Shape computeValue(Class<?> type) { return Shape.of(type); }
	};

	private enum Kind { IGNORED, FIELDS, COLLECTION, MAP, CACHE, REFERENCES, PRIMITIVES, BITS, NUMBER }

	/** How one class is captured. */
	private record Shape(Kind kind, Field[] fields, BitSet backReferences, boolean inherited, boolean immutable) {
		private static final Field[] NONE = { };
		private static final BitSet NO_REFERENCES = new BitSet();

		static Shape of(Class<?> type) {
			if (type.isArray())
				return new Shape(type.getComponentType().isPrimitive() ? Kind.PRIMITIVES : Kind.REFERENCES, NONE, NO_REFERENCES, false, false);
			if (type.isEnum() || type.isHidden()) return ignored();
			String name = type.getName();
			if (name.startsWith(ROOT_PACKAGE)) {
				String within = name.substring(ROOT_PACKAGE.length());
				if (!DocumentContent.class.isAssignableFrom(type) && OUTSIDE.stream().anyMatch(within::startsWith) || within.equals("field.Field")) return ignored();
				Field[] fields = fieldsOf(type);
				BitSet references = new BitSet();
				for (int i = 0; i < fields.length; i++)
					if (fields[i].isAnnotationPresent(BackReferences.class)) references.set(i);
				return new Shape(Kind.FIELDS, fields, references, InheritedState.class.isAssignableFrom(type), type.isRecord());
			}
			if (ConcurrentHashMap.class.isAssignableFrom(type)) return new Shape(Kind.CACHE, NONE, NO_REFERENCES, false, false);
			if (type == BitSet.class) return new Shape(Kind.BITS, NONE, NO_REFERENCES, false, false);
			if (type == AtomicInteger.class || type == AtomicLong.class) return new Shape(Kind.NUMBER, NONE, NO_REFERENCES, false, false);
			if (!name.startsWith("java.util.") || name.startsWith("java.util.concurrent.")) return ignored();
			boolean immutable = name.startsWith("java.util.ImmutableCollections") || name.contains("Unmodifiable")
				|| name.contains("$Empty") || name.contains("$Singleton");
			if (Collection.class.isAssignableFrom(type)) return new Shape(Kind.COLLECTION, NONE, NO_REFERENCES, false, immutable);
			return Map.class.isAssignableFrom(type) ? new Shape(Kind.MAP, NONE, NO_REFERENCES, false, immutable) : ignored();
		}

		private static Shape ignored() { return new Shape(Kind.IGNORED, NONE, NO_REFERENCES, false, true); }

		private static Field[] fieldsOf(Class<?> type) {
			List<Field> fields = new ArrayList<>();
			for (Class<?> owner = type; owner != null && owner.getName().startsWith(ROOT_PACKAGE); owner = owner.getSuperclass())
				for (Field field : owner.getDeclaredFields()) {
					if (Modifier.isStatic(field.getModifiers()) || field.isAnnotationPresent(CommandState.class)) continue;
					field.setAccessible(true);
					fields.add(field);
				}
			return fields.toArray(NONE);
		}
	}

	private record Saved(Object object, Shape shape, Object[] values, Object[] inherited) { }

	/** One entry per object; its values follow each other in {@link #values}, which keeps a large walk cheap. */
	private Object[] objects;
	private int[] ends;
	private Object[] values;
	private int count;
	private int valueCount;
	/** The entries whose items are not followed. */
	private final BitSet backReferences = new BitSet();
	/** The entries that belong to an object shared by all documents. */
	private final BitSet shared = new BitSet();
	private final Predicate<Object> enter;

	private ModelMemento(Predicate<Object> enter, int expected) {
		this.enter = enter;
		objects = new Object[expected];
		ends = new int[expected];
		values = new Object[expected * 8];
	}

	/** Captures everything reachable from the roots, with room for about the expected number of objects. */
	public static ModelMemento capture(Collection<?> roots, int expected) {
		ModelMemento memento = new ModelMemento(null, Math.max(1024, expected));
		memento.walk(roots);
		return memento;
	}

	/** Captures the roots and what they reach without entering an object the filter refuses. */
	public static ModelMemento capture(Collection<?> roots, Predicate<Object> enter) {
		ModelMemento memento = new ModelMemento(java.util.Objects.requireNonNull(enter, "enter"), 256);
		memento.walk(roots);
		return memento;
	}

	private void walk(Collection<?> roots) {
		Map<Object, Object> seen = new IdentityHashMap<>(objects.length * 3 / 2);
		for (Object root : roots)
			if (root != null && SHAPES.get(root.getClass()).kind() != Kind.IGNORED && seen.put(root, root) == null) add(root);
		// Every added object is an entry and, until its values are read, also the queue of the walk.
		for (int next = 0; next < count; next++) {
			Object object = objects[next];
			Shape shape = SHAPES.get(object.getClass());
			int from = valueCount;
			if (shape.kind() == Kind.FIELDS) readFields(object, shape);
			else append(read(object, shape));
			boolean leaf = shape.kind() == Kind.PRIMITIVES || shape.kind() == Kind.BITS || shape.kind() == Kind.CACHE;
			if (shape.inherited()) append(((InheritedState) object).captureInheritedState());
			ends[next] = valueCount;
			if (leaf || backReferences.get(next)) continue;
			for (int i = from; i < valueCount; i++) {
				Object value = values[i];
				if (value == null || SHAPES.get(value.getClass()).kind() == Kind.IGNORED) continue;
				if (enter != null && !enter.test(value)) continue;
				if (shared.get(next) && value instanceof Association) continue;
				if (seen.put(value, value) != null) continue;
				if (i - from < shape.fields().length && shape.backReferences().get(i - from)) backReferences.set(count);
				if (shared.get(next) || value instanceof SharedAcrossDocuments owner && owner.isSharedAcrossDocuments())
					shared.set(count);
				add(value);
			}
		}
	}

	private void add(Object object) {
		if (count == objects.length) {
			objects = Arrays.copyOf(objects, count * 2);
			ends = Arrays.copyOf(ends, count * 2);
		}
		objects[count++] = object;
	}

	private void append(Object[] more) {
		reserve(more.length);
		System.arraycopy(more, 0, values, valueCount, more.length);
		valueCount += more.length;
	}

	private void reserve(int more) {
		if (valueCount + more > values.length) values = Arrays.copyOf(values, Math.max(values.length * 2, valueCount + more));
	}

	private void readFields(Object object, Shape shape) {
		reserve(shape.fields().length);
		try {
			for (Field field : shape.fields()) values[valueCount++] = field.get(object);
		} catch (IllegalAccessException impossible) {
			throw new IllegalStateException(impossible);
		}
	}

	private Saved saved(int index) {
		Object object = objects[index];
		Shape shape = SHAPES.get(object.getClass());
		int from = index == 0 ? 0 : ends[index - 1], to = ends[index];
		int split = shape.inherited() ? from + shape.fields().length : to;
		return new Saved(object, shape, Arrays.copyOfRange(values, from, split),
			shape.inherited() ? Arrays.copyOfRange(values, split, to) : null);
	}

	private static Object[] read(Object object, Shape shape) {
		return switch (shape.kind()) {
			case FIELDS -> {
				Object[] values = new Object[shape.fields().length];
				try {
					for (int i = 0; i < values.length; i++) values[i] = shape.fields()[i].get(object);
				} catch (IllegalAccessException impossible) {
					throw new IllegalStateException(impossible);
				}
				yield values;
			}
			case COLLECTION -> ((Collection<?>) object).toArray();
			case MAP -> {
				Map<?, ?> map = (Map<?, ?>) object;
				List<Object> entries = new ArrayList<>(map.size() * 2);
				map.forEach((key, value) -> {
					entries.add(key);
					entries.add(value);
				});
				yield entries.toArray();
			}
			case REFERENCES -> ((Object[]) object).clone();
			case PRIMITIVES -> new Object[] { copyOf(object) };
			case BITS -> new Object[] { ((BitSet) object).clone() };
			case NUMBER -> new Object[] { Long.valueOf(((Number) object).longValue()) };
			case CACHE, IGNORED -> Shape.NONE;
		};
	}

	private static Object copyOf(Object array) {
		int length = java.lang.reflect.Array.getLength(array);
		Object copy = java.lang.reflect.Array.newInstance(array.getClass().getComponentType(), length);
		System.arraycopy(array, 0, copy, 0, length);
		return copy;
	}

	/** Puts every captured object back. A failure is reported after all other objects were restored. */
	public void restore() {
		// Sorted and hashed containers read their elements, so every object comes before any container.
		RuntimeException failure = restore(true, null);
		failure = restore(false, failure);
		if (failure != null) throw failure;
	}

	private RuntimeException restore(boolean plainObjects, RuntimeException failure) {
		for (int index = 0; index < count; index++) {
			Shape shape = SHAPES.get(objects[index].getClass());
			if (shape.immutable() || plainObjects != (shape.kind() == Kind.FIELDS)) continue;
			Saved state = saved(index);
			try {
				write(state);
			} catch (RuntimeException current) {
				if (failure == null) failure = current;
				else if (failure != current) failure.addSuppressed(current);
			}
		}
		return failure;
	}

	@SuppressWarnings("unchecked")
	private static void write(Saved state) {
		Object object = state.object();
		Object[] values = state.values();
		switch (state.shape().kind()) {
			case FIELDS -> {
				Object[] current = read(object, state.shape());
				Field[] fields = state.shape().fields();
				try {
					for (int i = 0; i < fields.length; i++)
						if (!same(fields[i], current[i], values[i])) fields[i].set(object, values[i]);
				} catch (IllegalAccessException refused) {
					throw new IllegalStateException(refused);
				}
			}
			case COLLECTION -> {
				Collection<Object> collection = (Collection<Object>) object;
				if (sameItems(collection.toArray(), values)) break;
				collection.clear();
				collection.addAll(Arrays.asList(values));
			}
			case MAP -> {
				if (sameItems(read(object, state.shape()), values)) break;
				Map<Object, Object> map = (Map<Object, Object>) object;
				map.clear();
				for (int i = 0; i < values.length; i += 2) map.put(values[i], values[i + 1]);
			}
			case REFERENCES -> System.arraycopy(values, 0, object, 0, values.length);
			case PRIMITIVES -> System.arraycopy(values[0], 0, object, 0, java.lang.reflect.Array.getLength(object));
			case BITS -> {
				((BitSet) object).clear();
				((BitSet) object).or((BitSet) values[0]);
			}
			case NUMBER -> {
				if (object instanceof AtomicInteger number) number.set(((Long) values[0]).intValue());
				else ((AtomicLong) object).set((Long) values[0]);
			}
			case CACHE -> ((Map<?, ?>) object).clear();
			case IGNORED -> { }
		}
		if (state.shape().inherited()) ((InheritedState) object).restoreInheritedState(state.inherited());
	}

	private static boolean same(Field field, Object left, Object right) {
		return field.getType().isPrimitive() ? left.equals(right) : left == right;
	}

	private static boolean sameItems(Object[] left, Object[] right) {
		if (left.length != right.length) return false;
		for (int i = 0; i < left.length; i++)
			if (left[i] != right[i] && !(left[i] instanceof Number && left[i].equals(right[i]))) return false;
		return true;
	}

	/** The captured values that differ now, as {@code class.field}; empty when nothing changed. */
	public List<String> differences() {
		List<String> differences = new ArrayList<>();
		for (int index = 0; index < count; index++) {
			Saved state = saved(index);
			if (state.shape().immutable()) continue;
			Object object = state.object();
			Object[] now = read(object, state.shape());
			String name = object.getClass().getSimpleName();
			switch (state.shape().kind()) {
				case FIELDS -> {
					Field[] fields = state.shape().fields();
					for (int i = 0; i < fields.length; i++)
						if (!same(fields[i], now[i], state.values()[i])
								&& !(now[i] != null && immutableValue(now[i]) && now[i].equals(state.values()[i])))
							differences.add(name + '.' + fields[i].getName() + ": " + describe(state.values()[i]) + " -> " + describe(now[i]));
				}
				case PRIMITIVES, BITS -> {
					if (!Arrays.deepEquals(state.values(), now)) differences.add(name + " contents");
				}
				case CACHE, IGNORED -> { }
				case MAP -> {
					if (!sameEntries((Map<?, ?>) object, state.values()))
						differences.add(name + " of " + state.values().length / 2 + " -> " + now.length / 2 + " entries");
				}
				default -> {
					if (!sameItems(now, state.values()))
						differences.add(name + " of " + state.values().length + " -> " + now.length + " items");
				}
			}
			if (state.shape().inherited()
					&& !sameItems(((InheritedState) object).captureInheritedState(), state.inherited()))
				differences.add(name + " inherited state");
		}
		return differences;
	}

	private static boolean sameEntries(Map<?, ?> map, Object[] entries) {
		if (map.size() * 2 != entries.length) return false;
		for (int i = 0; i < entries.length; i += 2) {
			Object value = map.get(entries[i]);
			if (value != entries[i + 1] && !(value != null && immutableValue(value) && value.equals(entries[i + 1]))) return false;
		}
		return true;
	}

	private static boolean immutableValue(Object value) {
		if (value instanceof List<?> list) return list.stream().allMatch(ModelMemento::immutableValue);
		return value == null || value.getClass().isRecord() || value instanceof String || value instanceof Number || value instanceof Boolean
			|| value instanceof java.util.Date;
	}

	private static String describe(Object value) {
		return value == null || immutableValue(value) ? String.valueOf(value) : value.getClass().getSimpleName();
	}

	/** The captured objects of one type. */
	public <T> List<T> captured(Class<T> type) {
		List<T> found = new ArrayList<>();
		for (int index = 0; index < count; index++)
			if (type.isInstance(objects[index])) found.add(type.cast(objects[index]));
		return found;
	}

	/** Number of captured objects, for measurements. */
	public int size() {
		return count;
	}
}
