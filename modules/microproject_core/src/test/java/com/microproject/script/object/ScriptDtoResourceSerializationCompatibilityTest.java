/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.script.object;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.ObjectStreamClass;
import java.io.ObjectStreamField;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Pins the Java-serialization contract of the {@code script.object} DTOs (#1525).
 *
 * <p>The fixture {@code script-dto-resource-fixture.bin} was written by the code at the
 * baseline commit, before the documentation changes in this slice. Deserializing it here
 * proves that the persisted shape (class name, {@code serialVersionUID}, field names and
 * declared types) is unchanged, and that the values survive the round trip.
 */
class ScriptDtoResourceSerializationCompatibilityTest {
	private static final String FIXTURE = "/com/microproject/script/object/script-dto-resource-fixture.bin";

	@Test
	void fixtureKeepsTheRecordedValues() throws Exception {
		Object[] values = readFixture();
		assertEquals(6, values.length);

		LiteResource resource = (LiteResource) values[0];
		assertEquals(101L, resource.getId());
		assertEquals(7L, resource.getParentId());
		assertEquals("Resource \"Alpha\"", resource.getTxt());
		assertEquals(List.of("cost", Integer.valueOf(42)), resource.getField());

		LiteResourcePool pool = (LiteResourcePool) values[1];
		assertEquals(55L, pool.getId());
		assertEquals("Pool 1", pool.getName());
		assertEquals(1, pool.getResources().size());
		assertSame(resource.getClass(), pool.getResources().get(0).getClass());

		LiteUser user = (LiteUser) values[2];
		assertEquals(9L, user.getId());
		assertEquals(1767225600000L, user.getLastLogin());
		assertEquals("user one", user.getName());
		assertEquals("user@example.com", user.getEmail());
		assertEquals("license-a", user.getLicense());
		assertEquals("opt-b", user.getLicenseOpt());

		ReportData report = (ReportData) values[3];
		assertEquals(List.of(List.of("Task A", Double.valueOf(12.5D)), List.of("Task B", Double.valueOf(3.0D))),
			report.getField());

		TimeWindow window = (TimeWindow) values[4];
		assertEquals(3, window.getId());
		assertEquals(1000L, window.getS());
		assertEquals(2000L, window.getE());

		ValueBar bar = (ValueBar) values[5];
		assertEquals(10L, bar.getS());
		assertEquals(20L, bar.getE());
		assertEquals(0.75D, bar.getW());
		assertEquals(1234567890.5D, bar.getCt());
	}

	@Test
	void descriptorsKeepTheirClassNamesUidsAndFields() throws Exception {
		assertDescriptor(LiteResource.class, "com.microproject.script.object.LiteResource", 17283034467183L,
			Map.of("id", long.class, "parentId", long.class, "field", List.class, "txt", String.class));
		assertDescriptor(LiteResourcePool.class, "com.microproject.script.object.LiteResourcePool", 1728302211991283L,
			Map.of("id", long.class, "name", String.class, "resources", List.class));
		assertDescriptor(LiteUser.class, "com.microproject.script.object.LiteUser", 172830444211283L,
			Map.of("id", long.class, "lastLogin", long.class, "email", String.class, "license", String.class,
				"licenseOpt", String.class, "name", String.class));
		assertDescriptor(ReportData.class, "com.microproject.script.object.ReportData", 7661171774472765421L,
			Map.of("field", ArrayList.class));
		assertDescriptor(TimeWindow.class, "com.microproject.script.object.TimeWindow", 188292819192063L,
			Map.of("id", int.class, "s", long.class, "e", long.class));
		assertDescriptor(ValueBar.class, "com.microproject.script.object.ValueBar", 172830273911283L,
			Map.of("w", double.class, "ct", double.class));
		assertDescriptor(Bar.class, "com.microproject.script.object.Bar", 1728300029211283L,
			Map.of("s", long.class, "e", long.class));

		assertEquals(ArrayList.class, ReportData.class.getDeclaredField("field").getType());
		assertEquals("java.util.ArrayList<java.util.List<java.lang.Object>>",
			ReportData.class.getDeclaredField("field").getGenericType().getTypeName());
	}

	@Test
	void rowKeepsItsRawListContract() throws Exception {
		Field values = Row.class.getDeclaredField("values");
		assertEquals(List.class, values.getType(), "Row.values stays a raw List, unlike ReportData.field");
		assertEquals("java.util.List", values.getGenericType().getTypeName());

		Row row = new Row();
		List<Object> payload = List.of("text", Integer.valueOf(7));
		row.setValues(payload);
		row.setId(12L);

		assertSame(payload, row.getValues());
		assertEquals(12L, row.getId());
	}

	@Test
	void timeWindowCloneIsIndependentAndContainsKeepsItsBoundaries() {
		TimeWindow window = new TimeWindow();
		window.setId(4);
		window.setS(100L);
		window.setE(200L);

		TimeWindow copy = (TimeWindow) window.clone();
		assertNotSame(window, copy);
		assertEquals(4, copy.getId());
		assertEquals(100L, copy.getS());
		assertEquals(200L, copy.getE());

		copy.setS(150L);
		assertEquals(100L, window.getS(), "the clone must not share state with the original");
		assertEquals(150L, window.calculateCenter());

		assertEquals(0, window.contains(100L), "the start instant is inside the window");
		assertEquals(0, window.contains(200L), "the end instant is inside the window");
		assertEquals(-1, window.contains(99L));
		assertEquals(1, window.contains(201L));

		TimeWindow empty = new TimeWindow();
		assertEquals(-1, empty.contains(0L), "a window with no start yet contains nothing");
	}

	@Test
	void currentInstancesRoundTripThroughJavaSerialization() throws Exception {
		LiteResource resource = new LiteResource();
		resource.setId(1L);
		resource.setParentId(2L);
		resource.setTxt("txt");
		resource.setField(new ArrayList<>(List.of("f")));

		LiteResourcePool pool = new LiteResourcePool();
		pool.setId(3L);
		pool.setName("pool");
		pool.setResources(new ArrayList<>(List.of(resource)));

		LiteUser user = new LiteUser();
		user.setId(4L);
		user.setName("name");

		ReportData report = new ReportData();
		report.add(new ArrayList<>(List.of("row")));

		TimeWindow window = new TimeWindow();
		window.setId(5);
		window.setS(10L);
		window.setE(20L);

		ValueBar bar = new ValueBar(30L, 40L, 1.5D, 2.5D);

		Object[] values = roundTrip(resource, pool, user, report, window, bar);

		assertEquals("txt", ((LiteResource) values[0]).getTxt());
		assertEquals("pool", ((LiteResourcePool) values[1]).getName());
		assertEquals("name", ((LiteUser) values[2]).getName());
		assertEquals(List.of(List.of("row")), ((ReportData) values[3]).getField());
		assertEquals(10L, ((TimeWindow) values[4]).getS());
		assertEquals(1.5D, ((ValueBar) values[5]).getW());
		assertEquals(2.5D, ((ValueBar) values[5]).getCt());
	}

	private static Object[] readFixture() throws Exception {
		try (InputStream in = ScriptDtoResourceSerializationCompatibilityTest.class.getResourceAsStream(FIXTURE)) {
			assertNotNull(in, "fixture resource " + FIXTURE);
			try (ObjectInputStream objects = new ObjectInputStream(in)) {
				return new Object[] { objects.readObject(), objects.readObject(), objects.readObject(),
					objects.readObject(), objects.readObject(), objects.readObject() };
			}
		}
	}

	private static Object[] roundTrip(Object... values) throws IOException, ClassNotFoundException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
			for (Object value : values)
				out.writeObject(value);
		}
		try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
			Object[] result = new Object[values.length];
			for (int index = 0; index < values.length; index++)
				result[index] = in.readObject();
			return result;
		}
	}

	private static void assertDescriptor(Class<?> type, String expectedClassName, long expectedUid,
			Map<String, Class<?>> expectedFields) {
		ObjectStreamClass descriptor = ObjectStreamClass.lookup(type);
		assertNotNull(descriptor, type.getName() + " must stay serializable");
		assertEquals(expectedClassName, descriptor.getName(), type.getName() + " class name");
		assertEquals(expectedUid, descriptor.getSerialVersionUID(), type.getName() + " serialVersionUID");
		Map<String, Class<?>> actual = new LinkedHashMap<>();
		for (ObjectStreamField field : descriptor.getFields())
			actual.put(field.getName(), field.getType());
		assertEquals(expectedFields, actual, type.getName() + " serialized fields");
		assertTrue(actual.keySet().equals(expectedFields.keySet()), type.getName() + " field names");
		for (Map.Entry<String, Class<?>> expectedField : expectedFields.entrySet()) {
			try {
				assertEquals(expectedField.getValue(), type.getDeclaredField(expectedField.getKey()).getType(),
					type.getName() + "." + expectedField.getKey() + " declared type");
			}
			catch (NoSuchFieldException exception) {
				throw new AssertionError(type.getName() + " missing declared field " + expectedField.getKey(), exception);
			}
		}
	}
}
