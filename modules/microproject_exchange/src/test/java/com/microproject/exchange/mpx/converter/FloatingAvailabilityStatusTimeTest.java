/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange.mpx.converter;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mpxj.ProjectFile;
import org.mpxj.mspdi.MSPDIReader;
import org.mpxj.mspdi.MSPDIWriter;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.exchange.mpx.MspImporter;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.availability.Availability;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** Floating dates describe the project schedule, not the JVM host's civil clock. */
class FloatingAvailabilityStatusTimeTest {
	private static final String RESOURCE = "Float calendar resource";
	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();

	@ParameterizedTest
	@ValueSource(strings = { "2026-03-09T02:15:00", "2026-03-08T02:15:00", "2026-11-01T01:15:00" })
	void formattedXmlImportPreservesStatusAndAvailabilityAcrossNativeSave(String date) throws Exception {
		LocalDateTime start = LocalDateTime.parse(date);
		LocalDateTime end = start.plusMinutes(10);
		ProjectFile external = new MSPDISerializer().serializeProject(fixture());
		external.getProjectProperties().setStatusDate(start);
		org.mpxj.Resource source = externalResource(external);
		source.getAvailability().clear();
		source.getAvailability().add(new org.mpxj.Availability(start, end, 50.0D));
		byte[] xml = writeXml(external);
		ProjectFile written = new MSPDIReader().read(new ByteArrayInputStream(xml));
		assertEquals(start, written.getProjectProperties().getStatusDate());
		assertExternalPeriod(written, start, end);
		Project nativeProject = opened.open(new MspImporter().importProject(
			new ByteArrayInputStream(xml), "xml", (progress, label) -> {}));
		assertNative(nativeProject, start, end);
		ProjectFile output = new MSPDIReader().read(new ByteArrayInputStream(
			writeXml(new MSPDISerializer().serializeProject(nativeProject))));
		assertEquals(start, output.getProjectProperties().getStatusDate());
		assertExternalPeriod(output, start, end);
		var mpo = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(nativeProject, mpo));
		Project reopened = opened.open(new MpoFileImporter().loadProject(new ByteArrayInputStream(mpo.toByteArray())));
		assertNative(reopened, start, end);
	}

	@ParameterizedTest
	@ValueSource(strings = { "2026-03-09T02:15:00", "2026-03-08T02:15:00", "2026-11-01T01:15:00" })
	void nativeWallTimeExportsWithoutHostOffsetProjection(String date) throws Exception {
		LocalDateTime start = LocalDateTime.parse(date);
		LocalDateTime end = start.plusMinutes(10);
		Project project = fixture();
		project.restoreStatusDate(modelTime(start));
		Resource resource = resource(project);
		var table = resource.getAvailabilityTable();
		table.setMaximumUnits(0D);
		((Availability) table.newValueObject(modelTime(start))).setMaximumUnits(0.5D);
		((Availability) table.newValueObject(modelTime(end) + 1000L)).setMaximumUnits(0D);
		assertNative(project, start, end);
		ProjectFile exported = new MSPDIReader().read(new ByteArrayInputStream(
			writeXml(new MSPDISerializer().serializeProject(project))));
		assertAll("XML export",
			() -> assertEquals(start, exported.getProjectProperties().getStatusDate()),
			() -> assertExternalPeriod(exported, start, end));
		assertNative(project, start, end);
	}

	private Project fixture() {
		var undo = new DataFactoryUndoController();
		Project project = opened.open(Project.createProject(ResourcePool.createRourcePool("floating time", undo), undo));
		project.initialize(false, false);
		Resource resource = project.getResourcePool().createScriptedResource();
		resource.setName(RESOURCE);
		var task = project.createScriptedTask();
		task.setName("Float calendar task");
		Assignment assignment = (Assignment) task.getAssignments().iterator().next();
		assignment.setTaskAndResource(task, resource);
		return project;
	}

	private static long modelTime(LocalDateTime value) {
		return value.toInstant(ZoneOffset.UTC).toEpochMilli();
	}
	private static byte[] writeXml(ProjectFile project) throws Exception {
		var out = new ByteArrayOutputStream();
		new MSPDIWriter().write(project, out);
		return out.toByteArray();
	}
	private static org.mpxj.Resource externalResource(ProjectFile project) {
		return project.getResources().stream().filter(r -> RESOURCE.equals(r.getName())).findFirst().orElseThrow();
	}
	private static Resource resource(Project project) {
		Resource resource = ResourcePool.findResourceByName(RESOURCE, project.getResourcePool());
		assertNotNull(resource);
		return resource;
	}
	private static void assertExternalPeriod(ProjectFile project, LocalDateTime start, LocalDateTime end) {
		var rows = externalResource(project).getAvailability().stream()
			.filter(row -> row.getUnits() != null && row.getUnits().doubleValue() == 50D).toList();
		assertEquals(1, rows.size());
		assertEquals(start, rows.getFirst().getRange().getStart());
		assertEquals(end, rows.getFirst().getRange().getEnd());
	}
	private static void assertNative(Project project, LocalDateTime start, LocalDateTime end) {
		Resource resource = resource(project);
		long begin = modelTime(start);
		long last = modelTime(end);
		assertAll("native floating status and availability",
			() -> assertTrue(project.isStatusDateSet()),
			() -> assertEquals(begin, project.getStatusDate(), "status date encoded as the original floating time"),
			() -> assertUnits(resource, begin - 1000L, 0D),
			() -> assertUnits(resource, begin, 0.5D),
			() -> assertUnits(resource, last, 0.5D),
			() -> assertUnits(resource, last + 1000L, 0D));
	}
	private static void assertUnits(Resource resource, long time, double expected) {
		Availability value = (Availability) resource.getAvailabilityTable().findActive(time);
		assertNotNull(value);
		assertEquals(expected, value.getMaximumUnits(), "availability at " + time);
	}
}
