/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javax.swing.SwingUtilities;
import javax.swing.undo.AbstractUndoableEdit;

import com.microproject.model.assignment.HasAssignments;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.HasCalendar;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourcePoolFactory;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.port.SessionImporter;
import com.microproject.session.LoadOptions;

/** Document A: really open, and recorded in full, while another document is read, refused, merged or recovered. */
final class OpenDocumentProbe implements AutoCloseable {
	static final String RESOURCE = "Owner engineer";
	static final String CALENDAR = "Plant calendar";
	static final String FOREIGN_RESOURCE = "Foreign engineer";
	static final String FOREIGN_CALENDAR = "Foreign calendar";
	static final long CALENDAR_UID = 7L;

	final Project project;
	final ProjectFactory factory;
	private final Path file;
	private final byte[] bytes;
	private final ResourcePool pool;
	private final Resource resource;
	private final List<WorkingCalendar> bases;
	private final List<WorkingCalendar> derived;
	private final Map<WorkingCalendar, java.util.Set<HasCalendar>> users = new IdentityHashMap<>();
	private final List<ResourcePool> pools;
	private final List<Project> portfolio;
	private final WorkCalendar calendarByName;
	private final WorkCalendar calendarById;
	private final WorkCalendar foreignCalendar;
	private final Resource foreignResource;
	private final Object dirty;
	private final long revision;
	private final long poolRevision;
	private final String undo;
	private final long start;
	private final long finish;

	private OpenDocumentProbe(ProjectFactory factory, Path file, Project project) throws Exception {
		this.factory = factory;
		this.file = file;
		this.project = project;
		project.getUndoController().addEdit(new AbstractUndoableEdit() {
			@Override public String getPresentationName() { return "earlier edit of the open document"; }
		});
		bytes = Files.readAllBytes(file);
		pool = project.getResourcePool();
		resource = ResourcePool.findResourceByName(RESOURCE, pool);
		assertNotNull(resource);
		assertSame(resource, ResourcePool.findResource(RESOURCE), "the open document owns the resource lookup");
		var service = CalendarService.getInstance();
		bases = service.getBaseCalendars();
		derived = service.getDerivedCalendars();
		for (var calendar : bases) users.put(calendar, calendar.getObjectsUsing());
		calendarByName = CalendarService.findBaseCalendar(CALENDAR);
		calendarById = calendarWithUid(service, CALENDAR_UID);
		foreignCalendar = CalendarService.findBaseCalendar(FOREIGN_CALENDAR);
		foreignResource = ResourcePool.findResource(FOREIGN_RESOURCE);
		assertNotNull(calendarByName);
		assertNotNull(calendarById);
		pools = new ArrayList<>(ResourcePoolFactory.getInstance().getResourcePools());
		portfolio = openProjects();
		dirty = project.captureDirtyState();
		revision = project.getMutationState().revision();
		poolRevision = pool.getCoordinationRevision();
		undo = project.getUndoController().getUndoPresentationName();
		start = task(project).getStart();
		finish = task(project).getEnd();
	}

	/** Imports {@code file} and registers it in a portfolio of its own, as File > Open does. */
	static OpenDocumentProbe open(Path file, SessionImporter importer) throws Exception {
		var factory = ProjectFactory.createInstance();
		importer.setProjectFactory(factory);
		importer.setFileName(file.toString());
		importer.importFile();
		importer.getProject().setLocal(true);
		importer.getProject().setFileName(file.toString());
		assertTrue(factory.addProject(importer.getProject(), false, false));
		importer.getProject().markSaved();
		return new OpenDocumentProbe(factory, file, importer.getProject());
	}

	/** Runs the whole File > Open path. @return null when the file was refused or the open document stayed */
	Project openCommand(String importer, Path selected) throws Exception {
		var options = new LoadOptions();
		options.setLocal(true);
		options.setFileName(selected.toString());
		options.setImporter(importer);
		var result = new CompletableFuture<Project>();
		options.setEndSwingClosure(opened -> result.complete((Project) opened));
		SwingUtilities.invokeAndWait(() -> factory.openProject(options));
		return result.get(60, TimeUnit.SECONDS);
	}

	WorkCalendar calendar() {
		return task(project).getTaskCalendar();
	}

	static NormalTask task(Project project) {
		for (var task : project.getTaskList())
			if (task instanceof NormalTask normal && "Work".equals(normal.getName())) return normal;
		throw new AssertionError("no task");
	}

	static Resource foreignResource(Project project) {
		Resource resource = ResourcePool.findResourceByName(FOREIGN_RESOURCE, project.getResourcePool());
		assertNotNull(resource);
		return resource;
	}

	private List<Project> openProjects() {
		var open = new ArrayList<Project>();
		factory.getPortfolio().forProjects(open::add);
		return open;
	}

	private static WorkingCalendar calendarWithUid(CalendarService service, long uid) {
		return service.getBaseCalendars().stream().filter(calendar -> calendar.getUniqueId() == uid).findFirst().orElse(null);
	}

	/** Nothing that belongs to the open document, and no process-wide choice or lookup, may have moved. */
	void assertUntouched(Project... alsoOpen) throws Exception {
		assertSame(resource, ResourcePool.findResource(RESOURCE), "resource lookup owner");
		assertSame(foreignResource, ResourcePool.findResource(FOREIGN_RESOURCE), "the other document's resource is published");
		var service = CalendarService.getInstance();
		assertSame(calendarByName, CalendarService.findBaseCalendar(CALENDAR));
		assertSame(calendarById, calendarWithUid(service, CALENDAR_UID));
		assertSame(foreignCalendar, CalendarService.findBaseCalendar(FOREIGN_CALENDAR), "the other document's calendar is published");
		assertEquals(bases, service.getBaseCalendars());
		for (var calendar : service.getDerivedCalendars())
			assertTrue(derived.contains(calendar), () -> "published derived calendar " + calendar.getName());
		for (var calendar : bases)
			for (var user : calendar.getObjectsUsing())
				assertTrue(users.get(calendar).contains(user) || List.of(alsoOpen).contains(user.getCalendarOwnerDocument()), () -> calendar.getName() + " is still used by " + user);
		assertEquals(pools, ResourcePoolFactory.getInstance().getResourcePools());
		assertEquals(List.of(project), pool.getProjects());
		assertSame(pool, project.getResourcePool());
		assertEquals(1, ((HasAssignments) resource).getAssignments().size());
		assertEquals(portfolio, openProjects());
		assertUnchanged();
	}

	void assertUnchanged() throws Exception {
		assertEquals(dirty, project.captureDirtyState());
		assertFalse(project.needsSaving());
		assertEquals(revision, project.getMutationState().revision());
		assertEquals(poolRevision, pool.getCoordinationRevision());
		assertEquals(undo, project.getUndoController().getUndoPresentationName());
		assertTrue(project.getUndoController().canUndo());
		assertEquals(start, task(project).getStart());
		assertEquals(finish, task(project).getEnd());
		assertArrayEquals(bytes, Files.readAllBytes(file));
	}

	@Override
	public void close() {
		for (var open : openProjects()) {
			var owned = open.getResourcePool();
			owned.removeProject(open);
			ResourcePoolFactory.getInstance().retireClosedPool(owned);
		}
		ResourcePoolFactory.getInstance().retireClosedPool(pool);
	}

	static String ownerXml() {
		return xml("Owner", RESOURCE, "", "<WorkContour>0</WorkContour>");
	}

	/** Same calendar UID and name as document A, one calendar and one resource of its own. */
	static String foreignXml(String contour) {
		return xml("Foreign", FOREIGN_RESOURCE, """
			<Calendar><UID>8</UID><Name>%s</Name><IsBaseCalendar>1</IsBaseCalendar><BaseCalendarUID>-1</BaseCalendarUID></Calendar>
			<Calendar><UID>9</UID><Name>%s</Name><IsBaseCalendar>0</IsBaseCalendar><BaseCalendarUID>8</BaseCalendarUID></Calendar>
			""".formatted(FOREIGN_CALENDAR, FOREIGN_RESOURCE), "<WorkContour>" + contour + "</WorkContour>");
	}

	private static String xml(String name, String resource, String calendars, String contour) {
		return """
			<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
			<Project xmlns="http://schemas.microsoft.com/project">
			<SaveVersion>14</SaveVersion><Name>%s</Name><ScheduleFromStart>1</ScheduleFromStart>
			<StartDate>2026-03-02T08:00:00</StartDate><CalendarUID>1</CalendarUID><MinutesPerDay>480</MinutesPerDay>
			<Calendars><Calendar><UID>1</UID><Name>Standard</Name><IsBaseCalendar>1</IsBaseCalendar><BaseCalendarUID>-1</BaseCalendarUID></Calendar>
			<Calendar><UID>7</UID><Name>%s</Name><IsBaseCalendar>1</IsBaseCalendar><BaseCalendarUID>-1</BaseCalendarUID></Calendar>
			%s</Calendars>
			<Tasks><Task><UID>1</UID><ID>1</ID><Name>Work</Name><OutlineLevel>1</OutlineLevel>
			<Start>2026-03-02T08:00:00</Start><Finish>2026-03-02T17:00:00</Finish><Duration>PT8H0M0S</Duration>
			<DurationFormat>7</DurationFormat><Work>PT8H0M0S</Work><CalendarUID>7</CalendarUID></Task></Tasks>
			<Resources><Resource><UID>1</UID><ID>1</ID><Name>%s</Name><Type>1</Type><MaxUnits>1</MaxUnits>%s</Resource></Resources>
			<Assignments><Assignment><UID>1</UID><TaskUID>1</TaskUID><ResourceUID>1</ResourceUID>
			<Start>2026-03-02T08:00:00</Start><Finish>2026-03-02T17:00:00</Finish><Units>1</Units>
			<Work>PT8H0M0S</Work>%s</Assignment></Assignments></Project>
			""".formatted(name, CALENDAR, calendars, resource, calendars.isEmpty() ? "" : "<CalendarUID>9</CalendarUID>", contour);
	}
}
