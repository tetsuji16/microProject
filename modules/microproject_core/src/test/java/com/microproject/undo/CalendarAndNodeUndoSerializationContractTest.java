/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.undo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.ObjectStreamClass;
import java.io.ObjectStreamField;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.node.model.NodeModelDataFactory;

/**
 * Pins the Java-serialization contract of the calendar and node undo types (#1510).
 *
 * <p>A saved project carries its undo history, so the class names, {@code serialVersionUID}
 * values, persisted field names and declared field types are part of the file contract.
 * {@link NodeUndoInfo} is a dispatch-time state holder and is not serialized; its accessor
 * contract is asserted directly instead.</p>
 */
class CalendarAndNodeUndoSerializationContractTest {

	@Test
	void calendarEditKeepsItsPersistedShape() throws Exception {
		assertShape(CalendarEdit.class, -7556160420520983503L,
			fields("oldValue", WorkingCalendar.class, "dest", WorkingCalendar.class,
				"newValue", WorkingCalendar.class));
		CalendarEdit edit = new CalendarEdit(WorkingCalendar.getInstance(), WorkingCalendar.getInstance());
		assertEquals("Calendar", edit.getPresentationName());
		assertInstanceOf(CalendarEdit.class, roundTrip(edit));
	}

	@Test
	void dataFactoryUndoControllerKeepsItsPersistedShape() throws Exception {
		assertShape(DataFactoryUndoController.class, -4473725178043391054L,
			fields("dataFactory", NodeModelDataFactory.class));
		DataFactoryUndoController controller = new DataFactoryUndoController();
		assertEquals("NodePaste", controller.getPresentationName());
		assertInstanceOf(DataFactoryUndoController.class, roundTrip(controller));
	}

	@Test
	void nodeImplChangeEditKeepsItsPersistedShape() throws Exception {
		assertShape(NodeImplChangeEdit.class, 3125821448424406183L,
			fields("model", NodeModel.class, "node", Node.class, "impl", Object.class,
				"source", Object.class));
		NodeImplChangeEdit edit = new NodeImplChangeEdit(null, null, "replacement", "command");
		NodeImplChangeEdit restored = assertInstanceOf(NodeImplChangeEdit.class, roundTrip(edit));
		assertEquals("NodeImplChange", restored.getPresentationName());
		assertEquals("replacement", restored.impl, "the pending implementation survives the round trip");
		assertEquals("command", restored.source, "the posting source survives the round trip");
	}

	@Test
	void nodeUndoInfoKeepsItsAccessorContract() {
		NodeUndoInfo undoOnly = new NodeUndoInfo(true);
		assertTrue(undoOnly.isUndo());
		assertNull(undoOnly.getNode());

		NodeUndoInfo redoOnly = new NodeUndoInfo(false);
		assertFalse(redoOnly.isUndo());

		NodeUndoInfo paired = new NodeUndoInfo((Node) null, true);
		assertNull(paired.getNode());
		paired.setUndo(false);
		assertFalse(paired.isUndo());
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
