/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.serialize;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.ObjectInput;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.model.task.Project;
import com.microproject.persistence.data.ProjectData;
import com.microproject.util.SafeObjectInput;

/**
 * A POD task whose data cannot be deserialized and whose subproject migration
 * fallback also fails must be reported to the user instead of ending in a
 * NullPointerException.
 */
class SerializerTaskRestoreWarningTest {
	private static final Path SAMPLE = Path.of("../../samples/Commercial construction project plan2.pod")
		.toAbsolutePath().normalize();

	private static ProjectData readSample() throws Exception {
		try (InputStream in = Files.newInputStream(SAMPLE)) {
			ObjectInput input = SafeObjectInput.create(in);
			Object value = input.readObject();
			if (value instanceof String)
				value = input.readObject();
			ProjectData data = (ProjectData) value;
			data.setMaster(true);
			data.setLocal(true);
			return data;
		}
	}

	@Test
	void taskThatFailsDeserializationAndFallbackIsReported() throws Exception {
		int taskCount = new Serializer().deserializeLocalDocument(readSample()).getTasks().size();
		ProjectData data = readSample();
		TaskData damaged = null;
		for (Object taskObject : data.getTasks()) {
			TaskData taskData = (TaskData) taskObject;
			if (damaged == null && taskData.getSerialized() != null && taskData.getUniqueId() > 0)
				damaged = taskData;
		}
		assertNotNull(damaged);
		String damagedName = damaged.getName();
		long damagedUniqueId = damaged.getUniqueId();
		damaged.setSubprojectId(424242L);
		damaged.setSerialized(new byte[] { 1, 2, 3, 4 });

		Project reloaded;
		try {
			Messages.setMetaBundle("com.microproject.exchange.serialize.unloadablesubprojectmeta");
			reloaded = new Serializer().deserializeLocalDocument(data);
		} finally {
			Messages.reset();
		}

		List<String> warnings = reloaded.takeLoadWarnings();
		assertEquals(1, warnings.size(), warnings.toString());
		assertTrue(warnings.get(0).startsWith(Messages.format("Message.tasksNotRestored", 1)), warnings.get(0));
		assertTrue(warnings.get(0).contains(String.valueOf(damagedName)), warnings.get(0));
		assertEquals(taskCount, reloaded.getTasks().size(), "the damaged task keeps its place");
		assertNotNull(reloaded.findByUniqueId(damagedUniqueId), "the placeholder keeps the stored unique ID");
	}
}
