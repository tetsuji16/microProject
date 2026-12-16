/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.session;

import com.microproject.exchange.BoundedInput;
import com.microproject.exchange.MicrosoftImporter;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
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
	@Test
	void ccpmMetadataRefusalPreservesXlsxAndDocument(@TempDir Path dir) throws Exception {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("CCPM XLSX", undo), undo);
		project.setMaster(true);
		project.setLocal(true);
		project.initialize(false, false);
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Protected task");
		var service = new CriticalChainService();
		var xlsx = new MicrosoftImporter();
		xlsx.setProject(project);
		var target = dir.resolve("project.xlsx");
		xlsx.setFileName(target.toString());
		assertNull(service.findSettings(project));
		xlsx.exportFile();
		assertNull(service.findSettings(project), "Checking export must not create CCPM settings");
		var settings = project.getOrCreateTransientDocumentState(CriticalChainService.Settings.class,
			CriticalChainService.Settings::new);
		xlsx.exportFile(); // Merely opening a CCPM view may have created default state.
		byte[] before = Files.readAllBytes(target);
		project.setDirty(true);
		var oldBinding = project.getFileName();
		settings.setBufferFraction(0.42);
		assertCcpmRefusal(xlsx);
		assertEquals(oldBinding, project.getFileName());
		assertTrue(project.isDirty());
		assertArrayEquals(before, Files.readAllBytes(target));
		try (var files = Files.list(dir)) {
			assertEquals(java.util.List.of(target), files.toList());
		}
		var absent = dir.resolve("new.xlsx");
		xlsx.setFileName(absent.toString());
		assertCcpmRefusal(xlsx);
		assertFalse(Files.exists(absent));
		var mpo = new MpoFileImporter();
		mpo.setProject(project);
		var nativeFile = dir.resolve("project.mpo");
		mpo.setFileName(nativeFile.toString());
		mpo.exportFile();
		try (var in = Files.newInputStream(nativeFile)) {
			assertEquals(0.42, service.findSettings(new MpoFileImporter().loadProject(in)).getBufferFraction());
		}
		settings.setBufferFraction(0.5);
		service.restoreBaseline(project, new CriticalChainService.Baseline(task.getEnd(), 3600000L, 0.5,
			java.util.List.of(task.getUniqueId()), java.util.Map.of(), java.util.Map.of()));
		assertCcpmRefusal(xlsx);
		service.restoreBaseline(project, null);
		var history = project.getOrCreateTransientDocumentState(CriticalChainBufferHistory.class,
			CriticalChainBufferHistory::new);
		history.add(new CriticalChainBufferHistory.Point(java.time.Instant.EPOCH, "test", "Test", 10, 20,
			"UTC", "baseline"));
		assertCcpmRefusal(xlsx);
		project.removeTransientDocumentState(CriticalChainBufferHistory.class);
		var retractionOnly = project.getOrCreateTransientDocumentState(CriticalChainBufferHistory.class,
			CriticalChainBufferHistory::new);
		retractionOnly.recordRetraction(new CriticalChainBufferHistory.Retraction(
			new java.util.UUID(0L, 1L), java.time.Instant.EPOCH, "test", "Test", "audit"));
		assertCcpmRefusal(xlsx);
		assertFalse(Files.exists(absent));
	}

	private static void assertCcpmRefusal(MicrosoftImporter exporter) {
		var failure = assertThrows(IOException.class, exporter::exportFile);
		assertEquals(Messages.getString("Message.xlsxExportCcpmState"),
			LocalSession.saveFailureMessage(new IOException("Save end job failed", failure)));
	}

}
