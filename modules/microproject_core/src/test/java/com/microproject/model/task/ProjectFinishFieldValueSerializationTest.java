package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import org.junit.jupiter.api.Test;

class ProjectFinishFieldValueSerializationTest {
	@Test
	void transientEditReceiptUsesOrdinaryDateWireRepresentation() throws Exception {
		var day = LocalDate.of(2026, 12, 18);
		var zone = ZoneId.of("Asia/Tokyo");
		long anchor = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
		var civil = new Project.CivilFinishDay(day, zone, anchor);
		var value = new Project.FinishFieldValue(anchor, civil);
		assertSame(civil, value.civilDay(), "normal in-process edits retain the marker");

		byte[] actual = serialize(value);
		assertArrayEquals(serialize(new Date(anchor)), actual,
			"the edit receipt must not introduce a new class or civil marker to the Java stream");
		try (var in = new ObjectInputStream(new ByteArrayInputStream(actual))) {
			Object restored = in.readObject();
			assertSame(Date.class, restored.getClass());
			assertEquals(anchor, ((Date) restored).getTime());
		}
	}

	private byte[] serialize(Object value) throws Exception {
		var bytes = new ByteArrayOutputStream();
		try (var out = new ObjectOutputStream(bytes)) {
			out.writeObject(value);
		}
		return bytes.toByteArray();
	}
}
