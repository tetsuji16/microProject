/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;


class ProjectWriterFactoryTest {
	@Test
	void mppSelectsTheBinaryWriter() {
		assertTrue(ProjectWriterFactory.supportedFileExtensions().contains("MPP"));
		assertInstanceOf(com.microproject.exchange.mpp.Mpp14Writer.class, ProjectWriterFactory.forFile("plan.MpP"));
	}

	@Test
	void internalWritersAreRoutedButOnlySupportedDesktopSaveFormatsAreExposed() {
		assertInstanceOf(org.mpxj.mpx.MPXWriter.class, ProjectWriterFactory.forFile("plan.mpx"));
		assertInstanceOf(org.mpxj.planner.PlannerWriter.class, ProjectWriterFactory.forFile("plan.planner"));
		assertInstanceOf(org.mpxj.primavera.PrimaveraPMFileWriter.class, ProjectWriterFactory.forFile("plan.pmxml"));
		assertInstanceOf(org.mpxj.json.JsonWriter.class, ProjectWriterFactory.forFile("plan.json"));
		assertInstanceOf(org.mpxj.sdef.SDEFWriter.class, ProjectWriterFactory.forFile("plan.sdef"));
		assertTrue(ProjectWriterFactory.supportedFileExtensions().containsAll(
			java.util.Set.of("MPX", "PLANNER", "PMXML", "JSON", "SDEF")));
	}

	@Test
	void dotInFolderNameIsNotTreatedAsExtension() {
		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
			() -> ProjectWriterFactory.forFile("C:\\work\\v1.2\\plan"));
		assertTrue(error.getMessage().startsWith("Filename has no extension"));
		assertInstanceOf(org.mpxj.mspdi.MSPDIWriter.class, ProjectWriterFactory.forFile("C:\\work\\v1.2\\plan.xml"));
	}
}
