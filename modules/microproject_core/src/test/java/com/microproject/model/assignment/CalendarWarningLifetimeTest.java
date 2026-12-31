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
package com.microproject.model.assignment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.Calendar;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

/** The "already warned" mark of an invalid calendar intersection lives and dies with its task (#4043). */
class CalendarWarningLifetimeTest {
	private final AtomicInteger alerts = new AtomicInteger();

	@AfterEach
	void tearDown() {
		AssignmentCalendarSupport.resetNotifier();
		AssignmentCalendarNotifications.setHandler(null);
	}

	@Test
	void disposedProjectIsNotReachableFromTheWarningClasses() throws Exception {
		AssignmentCalendarNotifications.setHandler(ignored -> alerts.incrementAndGet());
		Warned warned = warnedDocument();
		assertEquals(1, alerts.get());

		warned.project().dispose();

		assertFalse(reachableFromStatics(warned.task(), AssignmentCalendarSupport.class,
				AssignmentCalendarNotifications.class));
		assertFalse(reachableFromStatics(warned.project(), AssignmentCalendarSupport.class,
				AssignmentCalendarNotifications.class));
	}

	@Test
	void eachTaskWarnsOnceAcrossRecomputesAndDocuments() {
		AssignmentCalendarSupport.notifier = ignored -> alerts.incrementAndGet();
		Warned first = warnedDocument();
		recompute(first.assignment());
		assertEquals(1, alerts.get());

		Warned second = warnedDocument();
		recompute(second.assignment());
		assertEquals(2, alerts.get());

		recompute(first.assignment());
		assertEquals(2, alerts.get());
	}

	@Test
	void copiedTaskStartsUnwarned() {
		AssignmentCalendarSupport.notifier = ignored -> alerts.incrementAndGet();
		NormalTask warned = warnedDocument().task();
		assertFalse(warned.claimInvalidCalendarWarning());

		assertTrue(((NormalTask) warned.clone()).claimInvalidCalendarWarning());
	}

	private record Warned(Project project, NormalTask task, Assignment assignment) { }

	private Warned warnedDocument() {
		WorkingCalendar taskCal = WorkingCalendar.getStandardBasedInstance();
		WorkingCalendar resourceCal = WorkingCalendar.getStandardBasedInstance();
		taskCal.setWeekDay(Calendar.THURSDAY - 1, new WorkDay());
		taskCal.setWeekDay(Calendar.FRIDAY - 1, new WorkDay());
		resourceCal.setWeekDay(Calendar.MONDAY - 1, new WorkDay());
		resourceCal.setWeekDay(Calendar.TUESDAY - 1, new WorkDay());
		resourceCal.setWeekDay(Calendar.WEDNESDAY - 1, new WorkDay());

		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("test", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.newNormalTaskInstance();
		task.setName("T");
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		task.setWorkCalendar(taskCal);
		resource.setWorkCalendar(resourceCal);
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0D, 0L, this);
		recompute(assignment);
		return new Warned(project, task, assignment);
	}

	private static void recompute(Assignment assignment) {
		for (int i = 0; i < 3; i++) {
			assignment.invalidateAssignmentCalendar();
			assignment.getEffectiveWorkCalendar();
		}
	}

	/** Follows static fields, and the arrays, collections, maps and atomic references they hold. */
	private static boolean reachableFromStatics(Object target, Class<?>... owners) throws IllegalAccessException {
		ArrayDeque<Object> pending = new ArrayDeque<>();
		for (Class<?> owner : owners)
			for (Field field : owner.getDeclaredFields()) {
				if (!Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) continue;
				field.setAccessible(true);
				addIfPresent(pending, field.get(null));
			}
		Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		while (!pending.isEmpty()) {
			Object value = pending.remove();
			if (value == target) return true;
			if (!seen.add(value)) continue;
			if (value instanceof Collection<?> items) items.forEach(item -> addIfPresent(pending, item));
			else if (value instanceof Map<?, ?> map) map.forEach((key, item) -> {
				addIfPresent(pending, key);
				addIfPresent(pending, item);
			});
			else if (value instanceof AtomicReference<?> reference) addIfPresent(pending, reference.get());
			else if (value.getClass().isArray() && !value.getClass().getComponentType().isPrimitive())
				for (int i = 0; i < Array.getLength(value); i++) addIfPresent(pending, Array.get(value, i));
		}
		return false;
	}

	private static void addIfPresent(ArrayDeque<Object> pending, Object value) {
		if (value != null) pending.add(value);
	}
}
