/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.undo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.ObjectStreamClass;
import java.io.ObjectStreamField;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.dependency.Dependency;
import com.microproject.node.Node;

/**
 * Pins the Java-serialization contract of the assignment and dependency undo edits (#1509).
 *
 * <p>The undo history of a saved project contains these edits, so the class names,
 * {@code serialVersionUID} values, persisted field names and declared field types are part
 * of the file contract. The field types are compared through {@link ObjectStreamClass} and
 * the values are compared after a real round trip, so a rename or a retype fails here
 * before it can break a saved project.</p>
 */
class UndoEditSerializationContractTest {

	@Test
	void assignmentCreationEditKeepsItsPersistedShape() throws Exception {
		assertShape(AssignmentCreationEdit.class, -5932164426012042178L,
			fields("assignment", Node.class, "detachedAssignment", Assignment.class));
		AssignmentCreationEdit edit = new AssignmentCreationEdit((Assignment) null);
		assertEquals("AssignmentCreation", edit.getPresentationName());
		assertInstanceOf(AssignmentCreationEdit.class, roundTrip(edit));
	}

	@Test
	void assignmentDeletionEditKeepsItsPersistedShape() throws Exception {
		assertShape(AssignmentDeletionEdit.class, -6646192353757631202L,
			fields("node", Node.class, "assignment", Assignment.class));
		AssignmentDeletionEdit edit = new AssignmentDeletionEdit((Node) null);
		assertEquals("AssignmentDeletion", edit.getPresentationName());
		assertInstanceOf(AssignmentDeletionEdit.class, roundTrip(edit));
	}

	@Test
	void dependencyCreationEditKeepsItsPersistedShape() throws Exception {
		assertShape(DependencyCreationEdit.class, 3294442103271847378L,
			fields("dependency", Dependency.class, "source", Object.class));
		DependencyCreationEdit edit = new DependencyCreationEdit(null, "task-table");
		DependencyCreationEdit restored = assertInstanceOf(DependencyCreationEdit.class, roundTrip(edit));
		assertEquals("DependencyCreation", restored.getPresentationName());
		assertEquals("task-table", restored.source, "the posting source survives the round trip");
	}

	@Test
	void dependencyDeletionEditKeepsItsPersistedShape() throws Exception {
		assertShape(DependencyDeletionEdit.class, -3820463194994110823L,
			fields("dependency", Dependency.class, "source", Object.class));
		DependencyDeletionEdit edit = new DependencyDeletionEdit(null, "gantt-link");
		DependencyDeletionEdit restored = assertInstanceOf(DependencyDeletionEdit.class, roundTrip(edit));
		assertEquals("DependencyDeletion", restored.getPresentationName());
		assertEquals("gantt-link", restored.source, "the posting source survives the round trip");
	}

	private static Map<String, Class<?>> fields(Object... namesAndTypes) {
		Map<String, Class<?>> fields = new LinkedHashMap<>();
		for (int index = 0; index < namesAndTypes.length; index += 2)
			fields.put((String) namesAndTypes[index], (Class<?>) namesAndTypes[index + 1]);
		return fields;
	}

	private static void assertShape(Class<?> editClass, long serialVersionUid, Map<String, Class<?>> expected) {
		ObjectStreamClass descriptor = ObjectStreamClass.lookup(editClass);
		assertNotNull(descriptor, editClass.getName() + " must stay serializable");
		assertEquals(serialVersionUid, descriptor.getSerialVersionUID(),
			editClass.getName() + " serialVersionUID is part of the saved undo history");
		Map<String, Class<?>> actual = new LinkedHashMap<>();
		for (ObjectStreamField field : descriptor.getFields())
			actual.put(field.getName(), field.getType());
		assertEquals(expected, actual, editClass.getName() + " persisted fields must keep their names and types");
	}

	private static Object roundTrip(Object value) throws Exception {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
			output.writeObject(value);
		}
		try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
			return input.readObject();
		}
	}
}
