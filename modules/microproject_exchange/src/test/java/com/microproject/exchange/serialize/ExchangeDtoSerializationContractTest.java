/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange.serialize;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.ObjectStreamClass;
import java.io.ObjectStreamField;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.microproject.exchange.Context;
import com.microproject.model.task.Project;

/**
 * Pins the persisted shape of the MPX/MSPDI context DTOs and the single project serializer
 * (#1523).
 *
 * <p>The enterprise data objects are written into the project stream by class name, so the
 * class names, {@code serialVersionUID} values, persisted field names and declared field
 * types are part of the file contract. {@link Context} is not serialized; it is asserted
 * through its default flag values, which the converters rely on.</p>
 */
class ExchangeDtoSerializationContractTest {

	@Test
	void byteArrayObjectKeepsItsPersistedShape() throws Exception {
		assertShape(ByteArrayObject.class, 829293000020222L, fields("bytes", byte[].class));
		ByteArrayObject restored = assertInstanceOf(ByteArrayObject.class,
			roundTrip(new ByteArrayObject(new byte[] { 1, 2, 3 })));
		assertArrayEquals(new byte[] { 1, 2, 3 }, restored.getBytes());
	}

	@Test
	void companyDataKeepsItsPersistedShapeAndType() throws Exception {
		assertShape(CompanyData.class, 26373748392111L, fields());
		CompanyData restored = assertInstanceOf(CompanyData.class, roundTrip(new CompanyData()));
		assertEquals(new CompanyData().getType(), restored.getType());
		assertNotNull(CompanyData.FACTORY.createSerializedDataObject());
	}

	@Test
	void groupDataKeepsItsPersistedShape() throws Exception {
		assertShape(GroupData.class, 182872728282066L, fields("id", long.class, "name", String.class));
		GroupData restored = assertInstanceOf(GroupData.class, roundTrip(new GroupData(7L, "Group A")));
		assertEquals(7L, restored.getId());
		assertEquals("Group A", restored.getName());
	}

	@Test
	void resourceDataKeepsItsPersistedShape() throws Exception {
		assertShape(ResourceData.class, 2637888382782L,
			fields("enterpriseResource", EnterpriseResourceData.class, "parentResource", ResourceData.class,
				"childPosition", long.class, "parentResourceId", long.class, "role", int.class));
		ResourceData resource = new ResourceData();
		resource.setChildPosition(3L);
		resource.setParentResourceId(9L);
		resource.setRole(2);
		ResourceData restored = assertInstanceOf(ResourceData.class, roundTrip(resource));
		assertEquals(3L, restored.getChildPosition());
		assertEquals(9L, restored.getParentResourceId());
		assertEquals(2, restored.getRole());
	}

	@Test
	void userDataKeepsItsPersistedShapeAndType() throws Exception {
		assertShape(UserData.class, 828282222288888L, fields());
		UserData restored = assertInstanceOf(UserData.class, roundTrip(new UserData()));
		assertEquals(new UserData().getType(), restored.getType());
	}

	@Test
	void contextStartsWithEveryOptionalFlagOff() {
		Context context = new Context();
		assertFalse(context.isXml());
		assertNull(context.getDefaultMPXCalendar());
		assertFalse(context.isDatesWithoutTimeZone());
		assertFalse(context.isSkipExtraFields());
		assertFalse(context.isNoAssignmentDelays());
		assertFalse(context.isMariner());
		assertFalse(context.isDatesPinned());
		assertFalse(context.isUseFixedDuration());
		assertFalse(context.isActualsProtected());
		assertFalse(context.isShowedActualWarning());
	}

	@Test
	void mspdiSerializerCarriesTheSingleSaveEntryPoint() throws Exception {
		Method save = MSPDISerializer.class.getMethod("saveProject", Project.class, String.class);
		assertEquals(boolean.class, save.getReturnType(),
			"the removed ProjectSerializer interface kept a boolean saveProject(Project, String) contract");
	}

	/**
	 * Reads a stream that was written before this change with the same DTO shapes.
	 *
	 * <p>The fixture {@code legacy-enterprise-dto.bin} holds an {@code Object[]} of
	 * {@code GroupData(7, "Group A")}, a {@code ResourceData} with UID 42, name
	 * {@code "Resource A"}, child position 3, parent resource id 9 and role 2, a
	 * {@code ByteArrayObject} of bytes 1/2/3, a {@code CompanyData} and a {@code UserData}.
	 * Reading it proves that the class names, the {@code serialVersionUID} values and the
	 * field names still match the persisted form, which a round trip of the new code alone
	 * cannot show.</p>
	 */
	@Test
	void readsTheRecordedLegacyStream() throws Exception {
		Object[] values;
		try (InputStream in = ExchangeDtoSerializationContractTest.class
				.getResourceAsStream("/com/microproject/exchange/serialize/legacy-enterprise-dto.bin")) {
			assertNotNull(in, "the legacy fixture must stay on the test classpath");
			try (ObjectInputStream input = new ObjectInputStream(in)) {
				values = (Object[]) input.readObject();
			}
		}
		assertEquals(5, values.length);

		GroupData group = assertInstanceOf(GroupData.class, values[0]);
		assertEquals(7L, group.getId());
		assertEquals("Group A", group.getName());

		ResourceData resource = assertInstanceOf(ResourceData.class, values[1]);
		assertEquals(42L, resource.getUniqueId());
		assertEquals("Resource A", resource.getName());
		assertEquals(3L, resource.getChildPosition());
		assertEquals(9L, resource.getParentResourceId());
		assertEquals(2, resource.getRole());

		ByteArrayObject bytes = assertInstanceOf(ByteArrayObject.class, values[2]);
		assertArrayEquals(new byte[] { 1, 2, 3 }, bytes.getBytes());

		assertInstanceOf(CompanyData.class, values[3]);
		assertInstanceOf(UserData.class, values[4]);
	}

	private static Map<String, Class<?>> fields(Object... namesAndTypes) {
		Map<String, Class<?>> fields = new LinkedHashMap<>();
		for (int index = 0; index < namesAndTypes.length; index += 2)
			fields.put((String) namesAndTypes[index], (Class<?>) namesAndTypes[index + 1]);
		return fields;
	}

	private static void assertShape(Class<?> dtoClass, long serialVersionUid, Map<String, Class<?>> expected) {
		ObjectStreamClass descriptor = ObjectStreamClass.lookup(dtoClass);
		assertNotNull(descriptor, dtoClass.getName() + " must stay serializable");
		assertEquals(serialVersionUid, descriptor.getSerialVersionUID(),
			dtoClass.getName() + " serialVersionUID is part of the persisted data-object stream");
		Map<String, Class<?>> actual = new LinkedHashMap<>();
		for (ObjectStreamField field : descriptor.getFields())
			actual.put(field.getName(), field.getType());
		assertEquals(expected, actual, dtoClass.getName() + " persisted fields must keep their names and types");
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
