/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange.mpx.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Date;

import org.junit.jupiter.api.Test;

import com.microproject.core.time.TimeUtil;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.undo.DataFactoryUndoController;

import org.mpxj.ProjectFile;
import org.mpxj.ProjectProperties;
import org.mpxj.ScheduleFrom;
import org.mpxj.mspdi.MSPDIReader;
import org.mpxj.mspdi.MSPDIWriter;

class MpxProjectConverterTest {
	@Test
	void importsFinishScheduledProjectUsingFinishBoundary() {
		Project project = project();
		ProjectProperties properties = new ProjectFile().getProjectProperties();
		Date finish = new Date(1_800_000_000_000L);
		properties.setScheduleFrom(ScheduleFrom.FINISH);
		properties.setFinishDate(com.microproject.exchange.mpx.converter.MpxDates.toLocalDateTime(finish));

		new MpxProjectConverter().from(properties, project, state(project));

		assertFalse(project.isForward());
		assertEquals(project.getEffectiveWorkCalendar().adjustInsideCalendar(
			TimeUtil.addTimeZoneOffset(finish.getTime()), true), project.getFinishDate());
	}

	@Test
	void importsStartScheduledProjectUsingStartBoundary() {
		Project project = project();
		ProjectProperties properties = new ProjectFile().getProjectProperties();
		Date start = new Date(1_700_000_000_000L);
		properties.setScheduleFrom(ScheduleFrom.START);
		properties.setStartDate(com.microproject.exchange.mpx.converter.MpxDates.toLocalDateTime(start));

		new MpxProjectConverter().from(properties, project, state(project));

		assertTrue(project.isForward());
		assertEquals(project.getEffectiveWorkCalendar().adjustInsideCalendar(
			TimeUtil.addTimeZoneOffset(start.getTime()), false), project.getStartDate());
	}

	@Test
	void exportsScheduleDirectionForFinishScheduledProject() throws Exception {
		Project project = project();
		project.setForward(false);

		ProjectFile exported = new MSPDISerializer().serializeProject(project);

		assertEquals(ScheduleFrom.FINISH, exported.getProjectProperties().getScheduleFrom());
	}

	@Test
	void preservesFinishSchedulingAcrossMspdiFileRoundTrip() throws Exception {
		Project source = project();
		source.setForward(false);
		source.setFinishDate(1_800_000_000_000L);
		ProjectFile exported = new MSPDISerializer().serializeProject(source);
		ByteArrayOutputStream xml = new ByteArrayOutputStream();
		new MSPDIWriter().write(exported, xml);

		ProjectFile reloaded = new MSPDIReader().read(new ByteArrayInputStream(xml.toByteArray()));
		assertEquals(ScheduleFrom.FINISH, reloaded.getProjectProperties().getScheduleFrom());
		Project imported = project();
		new MpxProjectConverter().from(reloaded.getProjectProperties(), imported, state(imported));

		assertFalse(imported.isForward());
	}

	@Test
	void importsNaStatusDateAsUnset() {
		Project project = project();
		ProjectProperties properties = new ProjectFile().getProjectProperties();
		properties.setStatusDate(null);

		new MpxProjectConverter().from(properties, project, state(project));

		assertFalse(project.isStatusDateSet());
	}

	@Test
	void importsStatusDateExactly() {
		Project project = project();
		ProjectProperties properties = new ProjectFile().getProjectProperties();
		java.time.LocalDateTime statusDate = java.time.LocalDateTime.of(2026, 3, 14, 10, 30);
		properties.setStatusDate(statusDate);

		new MpxProjectConverter().from(properties, project, state(project));

		assertTrue(project.isStatusDateSet());
		assertEquals(statusDate, MpxDates.toLocalDateTime(
			new Date(TimeUtil.removeTimeZoneOffset(project.getStatusDate()))));
	}

	@Test
	void exportsNaStatusDateAsAbsent() throws Exception {
		Project project = project();
		project.clearStatusDate();

		ProjectFile exported = new MSPDISerializer().serializeProject(project);

		assertNull(exported.getProjectProperties().getStatusDate());
	}

	@Test
	void preservesStatusDateAcrossMspdiFileRoundTrip() throws Exception {
		Project source = project();
		ProjectProperties header = new ProjectFile().getProjectProperties();
		java.time.LocalDateTime statusDate = java.time.LocalDateTime.of(2026, 3, 14, 17, 0);
		header.setStatusDate(statusDate);
		new MpxProjectConverter().from(header, source, state(source));
		ProjectFile exported = new MSPDISerializer().serializeProject(source);
		ByteArrayOutputStream xml = new ByteArrayOutputStream();
		new MSPDIWriter().write(exported, xml);

		ProjectFile reloaded = new MSPDIReader().read(new ByteArrayInputStream(xml.toByteArray()));
		assertEquals(statusDate, reloaded.getProjectProperties().getStatusDate());
		Project imported = project();
		new MpxProjectConverter().from(reloaded.getProjectProperties(), imported, state(imported));

		assertEquals(source.getStatusDate(), imported.getStatusDate());
	}

	private static Project project() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("mspdi-project-header", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		return project;
	}

	private static MpxImportState state(Project project) {
		MpxImportState state = new MpxImportState();
		state.setProjectBaseCalendar(project.getWorkCalendar());
		return state;
	}
}
