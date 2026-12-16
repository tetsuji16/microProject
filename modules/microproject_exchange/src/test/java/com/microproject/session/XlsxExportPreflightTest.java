/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.session;

import com.microproject.exchange.BoundedInput;
import com.microproject.exchange.MicrosoftImporter;
import com.microproject.i18n.Messages;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import com.microproject.collaboration.ProjectMergeService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class XlsxExportPreflightTest {
	@Test
	@ResourceLock(Resources.SYSTEM_PROPERTIES)
	void rejectedStagedExportKeepsThePriorWorkbookAndCleansUp(@TempDir Path dir) throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("xlsx-export", undo), undo);
		project.setMaster(true);
		project.setLocal(true);
		project.initialize(false, false);
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("First saved version");
		var target = dir.resolve("project.xlsx");
		var exporter = new MicrosoftImporter();
		exporter.setFileName(target.toString());
		exporter.setProject(project);
		exporter.exportFile();
		byte[] before = Files.readAllBytes(target);
		task.setName("Edited version");
		String key = BoundedInput.XLSX_MAX_IMPORT_BYTES_PROPERTY;
		String saved = System.getProperty(key);
		System.setProperty(key, "1");
		try {
			var failure = assertThrows(IOException.class, exporter::exportFile);
			var feedback = LocalSession.saveFailureMessage(new IOException("Save end job failed", failure));
			assertEquals(Messages.getString("Message.xlsxExportReopenCheckFailed"), feedback);
			assertNotEquals(Messages.getString("Message.saveError"), feedback);
			assertTrue(feedback.contains("MPO"), () -> feedback);
			String unchanged = java.util.Locale.getDefault().getLanguage().equals("ja")
				? "保存先は変更されていません" : "destination was not changed";
			assertTrue(feedback.contains(unchanged), () -> feedback);
			assertFalse(feedback.contains("configured limit"), () -> feedback);
			assertTrue(failure.getCause().getMessage().contains("configured limit of 1 bytes"));
			assertArrayEquals(before, Files.readAllBytes(target));
			try (var files = Files.list(dir)) {
				assertEquals(1L, files.count());
			}
		} finally {
			if (saved == null) System.clearProperty(key); else System.setProperty(key, saved);
		}
		var reopened = new ProjectMergeService().loadExternalProjectResult(target.toString());
		assertNotNull(reopened.getProject(), () -> String.valueOf(reopened.getCause()));
		assertEquals("First saved version", reopened.getProject().getTaskList().getFirst().getName());
	}
}
