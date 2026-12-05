/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.serialize;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;

import com.microproject.persistence.data.CalendarData;
import com.microproject.persistence.data.SerializedDataObject;

/** {@link SerializeUtil#deserialize} must reject a zipped payload that has no entry with a clear error. */
class SerializeUtilDeserializeTest {
	@Test
	void emptyZipPayloadFailsWithExplicitError() throws IOException {
		ByteArrayOutputStream bout = new ByteArrayOutputStream();
		try (ZipOutputStream zout = new ZipOutputStream(bout)) {
			// no entries
		}
		SerializedDataObject sdata = new CalendarData();
		sdata.setSerialized(bout.toByteArray());

		IOException error = assertThrows(IOException.class, () -> SerializeUtil.deserialize(sdata, null));
		assertEquals(IOException.class, error.getClass(), "unexpected exception type: " + error);
		assertTrue(error.getMessage() != null && error.getMessage().contains("no ZIP entry"),
			"unexpected message: " + error.getMessage());
	}
}
