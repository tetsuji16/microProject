/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.time.LocalTime;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.Test;

import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;

/**
 * The checked-in CCPM walkthrough samples must use a daytime working calendar.
 * A working day that crosses midnight (for example 17:00-02:00) made typed
 * dates land on the neighbouring day. All values are GMT-read milliseconds (ADR-0003).
 */
class CcpmSampleWorkingTimeTest {

	@Test
	void historySampleUsesADaytimeWorkingCalendar() throws Exception {
		Project project = load("CCPM 標準システム導入 20タスク（履歴付き）.mpo");
		assertEquals(LocalTime.of(8, 0), project.getDefaultStartTime(), "default start time");
		assertEquals(LocalTime.of(17, 0), project.getDefaultFinishTime(), "default finish time");
	}

	@Test
	void zipContentMatchesStandaloneMpo() throws Exception {
		File zipFile = findSample("CCPM-history-sample.zip");
		assertNotNull(zipFile, "Missing sample: CCPM-history-sample.zip");
		
		// Extract MPO from ZIP
		File tempMpo = Files.createTempFile("zip-mpo-", ".mpo").toFile();
		tempMpo.deleteOnExit();
		try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipFile))) {
			ZipEntry entry;
			while ((entry = zis.getNextEntry()) != null) {
				if (!entry.isDirectory() && entry.getName().endsWith(".mpo")) {
					Files.copy(zis, tempMpo.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
					break;
				}
			}
		}
		
		// Load ZIP MPO and standalone MPO
		MpoFileImporter zipReader = new MpoFileImporter();
		zipReader.setFileName(tempMpo.getAbsolutePath());
		zipReader.setProjectFactory(ProjectFactory.getInstance());
		zipReader.importFile();
		Project zipProject = zipReader.getProject();
		
		MpoFileImporter standaloneReader = new MpoFileImporter();
		standaloneReader.setFileName(findSample("CCPM 標準システム導入 20タスク（履歴付き）.mpo").getAbsolutePath());
		standaloneReader.setProjectFactory(ProjectFactory.getInstance());
		standaloneReader.importFile();
		Project standaloneProject = standaloneReader.getProject();
		
		// Compare working times
		assertEquals(standaloneProject.getDefaultStartTime(), zipProject.getDefaultStartTime(), "ZIP start time");
		assertEquals(standaloneProject.getDefaultFinishTime(), zipProject.getDefaultFinishTime(), "ZIP finish time");
		
		// Compare byte content (re-export both to normalize)
		File tempZipExport = Files.createTempFile("zip-export-", ".mpo").toFile();
		tempZipExport.deleteOnExit();
		MpoFileImporter zipWriter = new MpoFileImporter();
		zipWriter.setFileName(tempZipExport.getAbsolutePath());
		zipWriter.setProject(zipProject);
		zipWriter.exportFile();
		
		File tempStandaloneExport = Files.createTempFile("standalone-export-", ".mpo").toFile();
		tempStandaloneExport.deleteOnExit();
		MpoFileImporter standaloneWriter = new MpoFileImporter();
		standaloneWriter.setFileName(tempStandaloneExport.getAbsolutePath());
		standaloneWriter.setProject(standaloneProject);
		standaloneWriter.exportFile();
		
		assertTrue(Files.mismatch(tempZipExport.toPath(), tempStandaloneExport.toPath()) == -1,
			"ZIP MPO content must match standalone MPO byte-for-byte");
	}

	private static Project load(String name) throws Exception {
		MpoFileImporter reader = new MpoFileImporter();
		reader.setFileName(findSample(name).getAbsolutePath());
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.importFile();
		Project project = reader.getProject();
		return project;
	}

	private static File findSample(String name) {
		for (String prefix : new String[] { "samples/", "../samples/", "../../samples/" }) {
			File sample = new File(prefix + name);
			if (sample.isFile()) return sample;
		}
		throw new AssertionError("Missing sample: " + name);
	}
}
