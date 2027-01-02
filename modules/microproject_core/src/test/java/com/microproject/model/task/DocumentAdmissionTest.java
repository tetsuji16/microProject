/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourcePoolFactory;
import com.microproject.undo.DataFactoryUndoController;

class DocumentAdmissionTest {
	private final CalendarService calendars = CalendarService.getInstance();
	private final List<ResourcePool> offered = ResourcePoolFactory.getInstance().getResourcePools();
	private final String name = "admission " + UUID.randomUUID();
	private List<ResourcePool> previouslyOffered;
	private WorkingCalendar base;
	private WorkingCalendar derived;

	@BeforeEach void remember() {
		previouslyOffered = new ArrayList<>(offered);
	}

	@AfterEach void restore() {
		offered.clear();
		offered.addAll(previouslyOffered);
	}

	/** Builds what every reader builds: a pool, a resource, a base calendar and a calendar derived from it. */
	private Project read() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePoolFactory.getInstance().createResourcePool(name, undo);
		pool.newResourceInstance().setName(name);
		base = WorkingCalendar.getStandardBasedInstance();
		base.setName(name);
		calendars.add(base);
		derived = WorkingCalendar.getInstanceBasedOn(base);
		var project = Project.createProject(pool, undo);
		project.setName(name);
		project.setWorkCalendar(derived);
		return project;
	}

	private void assertPublished(Project project, boolean published) {
		assertSame(published ? base : null, CalendarService.findBaseCalendar(name));
		assertEquals(published, calendars.getDerivedCalendars().contains(derived));
		assertEquals(published, ResourcePool.findResource(name) != null);
		assertEquals(published, offered.contains(project.getResourcePool()));
	}

	@Test void registrationsAreVisibleToTheReaderOnlyAndPublishedByOpening() throws Exception {
		Project project;
		try (var admission = DocumentAdmission.begin()) {
			project = read();
			assertSame(base, CalendarService.findBaseCalendar(name), "the reader finds its own calendar");
			assertTrue(calendars.getDerivedCalendars().contains(derived));
			base.invalidate();
			assertTrue(derived.isInvalid(), "an edit while reading still reaches the derived calendar");
			assertNull(java.util.concurrent.CompletableFuture.supplyAsync(() -> CalendarService.findBaseCalendar(name)).get());
			assertSame(project, admission.accept(project));
		}
		assertPublished(project, false);
		derived.getConcreteInstance();
		base.invalidate();
		assertTrue(derived.isInvalid(), "an edit also reaches a document that is not open yet");
		assertTrue(ProjectFactory.createInstance().addProject(project, false, false));
		assertPublished(project, true);
		derived.getConcreteInstance();
		base.invalidate();
		assertTrue(derived.isInvalid());
		DocumentAdmission.discard(project);
		assertPublished(project, true);
	}

	@Test void unacceptedAndDiscardedDocumentsLeaveNothing() {
		var builtIn = calendars.getDefaultInstance();
		var users = builtIn.getObjectsUsing();
		Project refused;
		try (var _ = DocumentAdmission.begin()) {
			refused = read();
			refused.setWorkCalendar(builtIn);
			assertTrue(builtIn.getObjectsUsing().contains(refused));
		}
		assertPublished(refused, false);
		derived.getConcreteInstance();
		base.invalidate();
		assertFalse(derived.isInvalid(), "a refused document no longer takes part in edits");
		assertEquals(users, builtIn.getObjectsUsing());

		Project unwanted;
		try (var admission = DocumentAdmission.begin()) {
			unwanted = admission.accept(read());
			unwanted.setWorkCalendar(builtIn);
		}
		DocumentAdmission.discard(unwanted);
		assertPublished(unwanted, false);
		assertEquals(users, builtIn.getObjectsUsing());
	}

	@Test void innerAdmissionFollowsTheOuterOne() {
		Project copy;
		try (var _ = DocumentAdmission.begin()) {
			try (var inner = DocumentAdmission.begin()) {
				copy = inner.accept(read());
			}
			assertSame(base, CalendarService.findBaseCalendar(name));
		}
		assertTrue(ProjectFactory.createInstance().addProject(copy, false, false));
		assertNull(CalendarService.findBaseCalendar(name), "an internal copy has nothing to publish");

		Project opened;
		WorkingCalendar fallback;
		try (var outer = DocumentAdmission.begin()) {
			try (var _ = DocumentAdmission.begin()) { read(); }
			assertNull(CalendarService.findBaseCalendar(name), "the failed attempt is gone");
			opened = read();
			fallback = base;
			outer.accept(opened);
			assertThrows(IllegalStateException.class, () -> {
				try (var _ = DocumentAdmission.begin()) { outer.accept(opened); }
			});
		}
		DocumentAdmission.publish(opened);
		assertSame(fallback, CalendarService.findBaseCalendar(name));
	}

	@Test void rollbackIsExactAndAllowsAnotherAttempt() {
		var other = ResourcePool.createRourcePool("other", new DataFactoryUndoController());
		var resource = other.newResourceInstance();
		resource.setName(name + " other");
		Project project;
		try (var admission = DocumentAdmission.begin()) { project = admission.accept(read()); }
		var bases = calendars.getBaseCalendars();
		var derivedBefore = calendars.getDerivedCalendars();
		var publication = DocumentAdmission.publish(project);
		assertPublished(project, true);
		publication.rollback();
		assertPublished(project, false);
		assertSame(resource, ResourcePool.findResource(name + " other"));
		assertEquals(bases, calendars.getBaseCalendars());
		assertEquals(derivedBefore, calendars.getDerivedCalendars());
		assertEquals(previouslyOffered, offered);
		DocumentAdmission.publish(project);
		assertPublished(project, true);
	}

	@Test void failedReplacementTakesTheReplacementBack() {
		var factory = ProjectFactory.createInstance();
		var undo = new DataFactoryUndoController();
		var previous = Project.createProject(ResourcePoolFactory.getInstance().createResourcePool("previous", undo), undo);
		previous.setName("previous");
		assertTrue(factory.addProject(previous, false, false));
		Project replacement;
		try (var admission = DocumentAdmission.begin()) { replacement = admission.accept(read()); }
		var portfolio = factory.getPortfolio();
		portfolio.setAfterSharedResourcePoolResolution(() -> { throw new IllegalStateException("injected"); });
		assertThrows(IllegalStateException.class, () -> portfolio.replaceProject(previous, replacement));
		assertPublished(replacement, false);
		assertTrue(offered.contains(previous.getResourcePool()));
		portfolio.setAfterSharedResourcePoolResolution(null);
		assertTrue(portfolio.replaceProject(previous, replacement));
		assertPublished(replacement, true);
	}

	@Test void newProjectThatIsNotAddedLeavesThePoolListAlone() {
		var factory = ProjectFactory.createInstance();
		var options = new com.microproject.session.CreateOptions();
		options.setName(name);
		options.setLocal(true);
		options.setVerify(false);
		options.setSync(false);
		Project first;
		try (var admission = DocumentAdmission.begin()) { first = admission.accept(read()); }
		assertTrue(factory.addProject(first, false, false));
		var resource = ResourcePool.findResource(name);
		assertNotNull(resource);
		options.setVerify(true);
		assertNull(factory.createProject(options), "the open project of that name stays");
		assertSame(resource, ResourcePool.findResource(name));
		assertEquals(previouslyOffered.size() + 1, offered.size());
		assertFalse(offered.stream().anyMatch(pool -> pool != first.getResourcePool() && !previouslyOffered.contains(pool)));
	}
}
