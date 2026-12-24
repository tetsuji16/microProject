/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.mpxj.mpp.MPPReader;

import com.microproject.exchange.mpp.Mpp14Export;
import com.microproject.exchange.mpx.MspImporter;
import com.microproject.model.task.ProjectFactory;

class MpoMppFieldsTest {
	@Test
	void preservesMppPropertiesAndResourceCodesThroughMpo() throws Exception {
		for (String name : new String[] { "project-properties", "resource-misc" }) {
			var file = Path.of("testdata/mpxj/project2019/" + name + "-project2019-mpp14.mpp");
			var original = new MPPReader().read(file.toFile());
			var project = new MspImporter().importProject(file.toAbsolutePath().toString(), (v, l) -> {});
			var bytes = new ByteArrayOutputStream();
			new MpoFileImporter().saveProject(project, bytes);
			var reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			var reopened = reader.loadProject(new ByteArrayInputStream(bytes.toByteArray()));
			var snapshot = Mpp14Export.snapshot(reopened);
			bytes.reset();
			new com.microproject.exchange.mpp.Mpp14Writer().write(snapshot, bytes);
			var saved = new MPPReader().read(new ByteArrayInputStream(bytes.toByteArray()));
			var expected = original.getProjectProperties();
			var actual = saved.getProjectProperties();
			assertEquals(expected.getAuthor(), actual.getAuthor());
			assertEquals(expected.getCompany(), actual.getCompany());
			assertEquals(expected.getCurrencyCode(), actual.getCurrencyCode());
			assertEquals(expected.getCurrencySymbol(), actual.getCurrencySymbol());
			assertEquals(expected.getGUID(), actual.getGUID());
			for (var resource : original.getResources()) {
				if (resource.getUniqueID() <= 0) continue;
				var copy = saved.getResourceByUniqueID(resource.getUniqueID());
				assertEquals(resource.getCode(), copy.getCode());
				assertEquals(resource.getType(), copy.getType());
				assertEquals(resource.getMaterialLabel(), copy.getMaterialLabel());
			}
		}
	}

	@Test
	void rejectsTruncatedAndUnknownSidecars() {
		assertThrows(IOException.class, () -> MpoMppDocumentFields.restore(null, new byte[] { 0, 0, 0, 2 }));
		assertThrows(IOException.class, () -> MpoMppResourceFields.restore(null, new byte[] { 0, 0 }));
	}
}
