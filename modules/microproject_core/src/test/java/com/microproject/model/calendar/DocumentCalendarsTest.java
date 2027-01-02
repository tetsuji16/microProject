/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.model.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

/** What a document offers as calendars and what a calendar name means in it (#4111, #4114). */
class DocumentCalendarsTest {
	private final String name = "Plant " + UUID.randomUUID();
	private final CalendarService service = CalendarService.getInstance();

	@Test
	void everyDocumentSeesItsOwnCalendarBehindAnEqualNameAndUid() {
		Project first = project(pool()), second = project(pool()), third = project(pool());
		WorkingCalendar firstOwn = declared(first, name, 1), secondOwn = declared(second, name, 1);

		assertEquals(List.of(firstOwn), DocumentCalendars.named(first, name));
		assertEquals(List.of(secondOwn), DocumentCalendars.named(second, name));
		assertEquals(List.of(secondOwn), DocumentCalendars.named(task(second), name));
		assertTrue(DocumentCalendars.offers(second, secondOwn));
		assertFalse(DocumentCalendars.offers(second, firstOwn), "the namesake of another document is not offered");
		assertEquals(1, DocumentCalendars.choices(second).stream().filter(c -> name.equals(c.getName())).count());

		// A document without that name still gets what all documents share, as before.
		assertEquals(List.of(firstOwn), DocumentCalendars.named(third, name));
		assertEquals(List.of(firstOwn), DocumentCalendars.named(null, name));
		assertEquals(service.getBaseCalendars(), DocumentCalendars.choices(third));
		assertEquals(List.of(), DocumentCalendars.named(second, name + "?"));
		assertEquals(List.of(), DocumentCalendars.named(second, null));

		first.dispose();
		assertEquals(List.of(secondOwn), DocumentCalendars.named(second, name));
	}

	@Test
	void ownCalendarTakesThePlaceOfTheSharedOneInTheList() {
		Project project = project(pool());
		String standard = service.getDefaultInstance().getName();
		List<WorkingCalendar> before = DocumentCalendars.choices(project);
		WorkingCalendar own = declared(project, standard, 1);

		List<WorkingCalendar> after = DocumentCalendars.choices(project);
		assertEquals(before.size(), after.size());
		assertSame(own, after.get(before.indexOf(service.getDefaultInstance())));
		assertEquals(List.of(own), DocumentCalendars.named(task(project), standard));
	}

	@Test
	void sharedPoolKeepsTheCalendarsOfItsDocumentsApart() {
		ResourcePool shared = pool();
		Project first = project(shared), second = project(shared);
		WorkingCalendar firstOwn = declared(first, name, 1), secondOwn = declared(second, name, 1);

		assertEquals(List.of(firstOwn), DocumentCalendars.named(first, name));
		assertEquals(List.of(secondOwn), DocumentCalendars.named(second, name));
		assertEquals(service.getBaseCalendars(), DocumentCalendars.choices(new Object()));
	}

	/** #4271: a resource belongs to all documents of its pool; its calendar names belong to the one that holds the pool. */
	@Test
	void resourceOfASharedPoolUsesTheCalendarsOfTheDocumentThatHoldsThePool() {
		DataFactoryUndoController history = new DataFactoryUndoController();
		ResourcePool shared = ResourcePool.createRourcePool("document-calendars", history);
		Project sharer = project(shared), maker = Project.createProject(shared, history);
		maker.initialize(false, false);
		WorkingCalendar ofSharer = declared(sharer, name, 1), ofMaker = declared(maker, name, 1);
		shared.addProject(sharer);
		shared.addProject(maker);
		Resource resource = shared.createScriptedResource();

		for (Object target : List.of(resource, shared)) {
			assertEquals(List.of(ofMaker), DocumentCalendars.named(target, name), "made in memory for this document");
			assertTrue(DocumentCalendars.offers(target, ofMaker));
			assertFalse(DocumentCalendars.offers(target, ofSharer));
		}
		maker.setSharedResourcePoolFile("/pools/pool.mpo");
		sharer.setFileName("/pools/pool.mpo");
		assertEquals(List.of(ofSharer), DocumentCalendars.named(resource, name), "the saved pool that the other one names");
		maker.setSharedResourcePoolFile(null);
		shared.removeProject(maker);
		assertEquals(List.of(ofSharer), DocumentCalendars.named(resource, name), "the document that is left");
		shared.removeProject(sharer);
	}

	@Test
	void ambiguousNameOfAResourceKeepsTheBaseThatItHas() throws Exception {
		DataFactoryUndoController history = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("document-calendars", history), history);
		project.initialize(false, false);
		WorkingCalendar one = declared(project, name, 1), two = declared(project, name, 2);
		Resource resource = project.getResourcePool().createScriptedResource();
		assertEquals(List.of(one, two), DocumentCalendars.named(resource, name));
		resource.setBaseCalendar(two);
		assertEquals(List.of(two), DocumentCalendars.named(resource, name));
	}

	@Test
	void twoCalendarsOfOneDocumentWithOneNameAreAmbiguousUnlessTheTargetUsesOne() {
		Project project = project(pool());
		WorkingCalendar one = declared(project, name, 1), two = declared(project, name, 2);
		NormalTask task = task(project);

		assertEquals(List.of(one, two), DocumentCalendars.named(task, name));
		assertTrue(DocumentCalendars.choices(task).containsAll(List.of(one, two)));
		task.setTaskCalendar(two);
		assertEquals(List.of(two), DocumentCalendars.named(task, name));
	}

	@Test
	void privateCopiesAndUnnamedOrDerivedCalendarsAreOwnedButNotOffered() {
		Project project = project(pool()), donor = project(pool());
		WorkingCalendar unnamed = declared(project, " ", 1);
		WorkingCalendar own = declared(project, name, 2);
		WorkingCalendar derived = WorkingCalendar.getInstanceBasedOn(own);
		derived.setName(name);
		DocumentCalendars.declare(project, derived);
		WorkingCalendar source = declared(donor, name, 2);
		WorkingCalendar copy = WorkingCalendar.copyTaskCalendarDefinitions(List.of(source), project).get(source);

		assertEquals(List.of(own), DocumentCalendars.named(project, name));
		for (WorkingCalendar calendar : List.of(unnamed, derived, copy)) {
			assertTrue(DocumentCalendars.owns(project, calendar));
			assertFalse(DocumentCalendars.offers(project, calendar));
		}
		assertFalse(DocumentCalendars.owns(project, source));
		assertFalse(DocumentCalendars.owns(null, own));
		NormalTask task = task(project);
		task.setTaskCalendar(copy);
		assertEquals(List.of(copy), DocumentCalendars.named(task, name), "its own name does not move a task to a namesake");
		task.setTaskCalendar(source);
		assertEquals(List.of(own), DocumentCalendars.named(task, name), "a calendar of another document is not kept");
	}

	@Test
	void restoredCalendarRepresentsTheOneItWasSavedFrom() {
		Project project = project(pool());
		WorkingCalendar flat = declared(project, name, 7), other = declared(project, name + " 2", 8);
		WorkingCalendar exact = calendar(name, 7);
		DocumentCalendars.restore(project, flat, exact);
		DocumentCalendars.restore(project, flat, exact); // once for every task that uses it
		assertEquals(List.of(exact), DocumentCalendars.named(project, name));
		assertFalse(DocumentCalendars.offers(project, flat));
		assertTrue(DocumentCalendars.owns(project, flat));
		assertTrue(DocumentCalendars.owns(project, exact));
		assertTrue(DocumentCalendars.offers(project, other));

		// Among several of one name the calendar that the user of the exact one held decides, not its UID.
		WorkingCalendar second = declared(project, name, 9), third = declared(project, name, 10);
		WorkingCalendar exactSecond = calendar(name, 10), base = calendar(name, 9), stranger = calendar(name, 11);
		DocumentCalendars.restore(project, second, exactSecond);
		assertEquals(List.of(exact, exactSecond, third), DocumentCalendars.named(project, name));
		// A base has no such user: it takes the only place left, and none when there is no or more than one place.
		for (WorkingCalendar restored : List.of(exact, exactSecond, base, stranger))
			DocumentCalendars.restoreBase(project, restored);
		assertEquals(List.of(exact, exactSecond, base), DocumentCalendars.named(project, name));
		assertFalse(DocumentCalendars.offers(project, second));
		assertTrue(DocumentCalendars.owns(project, stranger));
	}

	@Test
	void projectCalendarCountsAsOwnWithoutADeclaration() {
		WorkingCalendar elsewhere = declared(project(pool()), name, 1);
		Project project = project(pool());
		WorkingCalendar own = calendar(name, 1);
		project.setWorkCalendar(own);

		assertEquals(List.of(own), DocumentCalendars.named(task(project), name));
		assertFalse(DocumentCalendars.offers(project, elsewhere));
	}

	/** As an importer does: the document keeps its calendar, the shared list only the first of a name. */
	private WorkingCalendar declared(Project project, String name, long uid) {
		WorkingCalendar calendar = calendar(name, uid);
		DocumentCalendars.declare(project, calendar);
		service.add(calendar);
		return calendar;
	}

	private static WorkingCalendar calendar(String name, long uid) {
		WorkingCalendar calendar = WorkingCalendar.getStandardBasedInstance();
		calendar.setName(name);
		calendar.setId(uid);
		return calendar;
	}

	private static ResourcePool pool() {
		return ResourcePool.createRourcePool("document-calendars", new DataFactoryUndoController());
	}

	private static Project project(ResourcePool pool) {
		Project project = Project.createProject(pool, new DataFactoryUndoController());
		project.initialize(false, false);
		return project;
	}

	private static NormalTask task(Project project) {
		return project.createScriptedTask();
	}
}
