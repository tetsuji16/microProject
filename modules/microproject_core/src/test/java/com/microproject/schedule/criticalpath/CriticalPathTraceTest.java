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
package com.microproject.schedule.criticalpath;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.transaction.ModelMemento;

class CriticalPathTraceTest {
	private static Field lastInstanceField() throws ReflectiveOperationException {
		Field field = CriticalPath.class.getDeclaredField("lastInstance");
		field.setAccessible(true);
		return field;
	}

	private static Project project(String name, boolean withTask) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool(name, undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setName(name);
		if (withTask) {
			project.createScriptedTask().setName(name + " task");
			project.getSchedulingAlgorithm().calculate(false);
		}
		return project;
	}

	@Test
	void reportsUnavailableTraceBeforeSchedulingIsInitialized() throws ReflectiveOperationException {
		Field lastInstance = lastInstanceField();
		Object previous = lastInstance.get(null);
		try {
			lastInstance.set(null, new WeakReference<CriticalPath>(null));
			Constructor<Project> constructor = Project.class.getDeclaredConstructor(boolean.class);
			constructor.setAccessible(true);
			Project uninitializedProject = constructor.newInstance(true);
			assertNull(uninitializedProject.getSchedulingAlgorithm());
			assertEquals("CriticalPath trace unavailable: no scheduling calculation has run.", CriticalPath.getTrace());
		} finally {
			lastInstance.set(null, previous);
		}
	}

	@Test
	void reportsNoTaskWhenAnInitializedEngineHasNoTaskToTrace() throws ReflectiveOperationException {
		Field lastInstance = lastInstanceField();
		Object previous = lastInstance.get(null);
		Project project = project("critical-path-trace-test", false);
		try {
			lastInstance.set(null, new WeakReference<>(project.getSchedulingAlgorithm()));
			assertTrue(CriticalPath.getTrace().contains("(no task is being traced)"));
		} finally {
			project.disconnect();
			lastInstance.set(null, previous);
		}
	}

	@Test
	void latestRealCalculationUsesNonOwningDiagnosticReferencesAndRetiresAfterDisconnect() throws ReflectiveOperationException {
		Field lastInstance = lastInstanceField();
		Field taskField = CriticalPath.class.getDeclaredField("traceTask");
		taskField.setAccessible(true);
		Object previous = lastInstance.get(null);
		Project first = null;
		Project latest = null;
		try {
			first = project("first trace owner", true);
			latest = project("latest trace owner", true);
			CriticalPath algorithm = (CriticalPath) latest.getSchedulingAlgorithm();
			// The global diagnostic pointer is not an owning GC root, and the task is per-engine.
			WeakReference<?> diagnostic = assertInstanceOf(WeakReference.class, lastInstance.get(null));
			assertSame(algorithm, diagnostic.get());
			assertFalse(Modifier.isStatic(taskField.getModifiers()));
			assertInstanceOf(WeakReference.class, taskField.get(algorithm));
			String trace = CriticalPath.getTrace();
			assertTrue(trace.contains("latest trace owner"), trace);
			assertFalse(trace.contains("(no task is being traced)"), trace);
			first.disconnect();
			first = null;
			assertSame(diagnostic, lastInstance.get(null));
			assertSame(algorithm, diagnostic.get());
			assertTrue(CriticalPath.getTrace().contains("latest trace owner"));
			latest.disconnect();
			latest = null;
			// Even if another real owner still keeps the engine in memory, retired context is not reported.
			assertSame(algorithm, diagnostic.get());
			assertEquals("CriticalPath trace unavailable: calculation context is no longer active.", CriticalPath.getTrace());
		} finally {
			if (first != null) first.disconnect();
			if (latest != null) latest.disconnect();
			lastInstance.set(null, previous);
		}
	}

	@Test
	void deferredLatePassSwitchesDiagnosticToTheEngineActuallyCalculating() throws ReflectiveOperationException {
		Field lastInstance = lastInstanceField();
		Field dirty = CriticalPath.class.getDeclaredField("lateDatesDirty");
		dirty.setAccessible(true);
		Object previous = lastInstance.get(null);
		Project a = null;
		Project b = null;
		try {
			a = project("deferred trace A", true);
			CriticalPath engineA = (CriticalPath) a.getSchedulingAlgorithm();
			assertTrue(dirty.getBoolean(engineA), "fixture must have a genuinely deferred late pass");
			b = project("deferred trace B", true);
			CriticalPath engineB = (CriticalPath) b.getSchedulingAlgorithm();
			assertSame(engineB, ((WeakReference<?>) lastInstance.get(null)).get());
			engineA.ensureLateDatesCurrent();
			assertFalse(dirty.getBoolean(engineA), "A must really run the late pass");
			assertSame(engineA, ((WeakReference<?>) lastInstance.get(null)).get());
			assertTrue(CriticalPath.getTrace().contains("deferred trace A"));
			b.disconnect();
			b = null;
			assertSame(engineA, ((WeakReference<?>) lastInstance.get(null)).get());
		} finally {
			if (a != null) a.disconnect();
			if (b != null) b.disconnect();
			lastInstance.set(null, previous);
		}
	}

	@Test
	void restoredSchedulePassSwitchesDiagnosticWithoutChangingCurrentTaskDates() throws ReflectiveOperationException {
		Field lastInstance = lastInstanceField();
		Object previous = lastInstance.get(null);
		Project a = null;
		Project b = null;
		Project empty = null;
		try {
			a = project("restored trace A", true);
			CriticalPath engineA = (CriticalPath) a.getSchedulingAlgorithm();
			var task = a.getTaskList().getFirst();
			long start = task.getStart(), end = task.getEnd();
			b = project("restored trace B", true);
			CriticalPath engineB = (CriticalPath) b.getSchedulingAlgorithm();
			assertSame(engineB, ((WeakReference<?>) lastInstance.get(null)).get());
			engineA.recomputeProjectEndFromRestoredSchedules();
			assertSame(engineA, ((WeakReference<?>) lastInstance.get(null)).get());
			assertTrue(CriticalPath.getTrace().contains("restored trace A"));
			assertEquals(start, task.getStart());
			assertEquals(end, task.getEnd());
			empty = project("empty no calculation", false);
			((CriticalPath) empty.getSchedulingAlgorithm()).recomputeProjectEndFromRestoredSchedules();
			assertSame(engineA, ((WeakReference<?>) lastInstance.get(null)).get(), "No actual pass must not change the diagnostic owner");
		} finally {
			if (a != null) a.disconnect();
			if (b != null) b.disconnect();
			if (empty != null) empty.disconnect();
			lastInstance.set(null, previous);
		}
	}

	@Test
	void diagnosticCursorIsNotRewoundByModelMemento() throws ReflectiveOperationException {
		Field lastInstance = lastInstanceField();
		Field traceTask = CriticalPath.class.getDeclaredField("traceTask");
		traceTask.setAccessible(true);
		Object previous = lastInstance.get(null);
		Project project = project("rollback trace", true);
		try {
			CriticalPath engine = (CriticalPath) project.getSchedulingAlgorithm();
			Object oldCursor = traceTask.get(engine);
			ModelMemento checkpoint = ModelMemento.capture(List.of(project), 1024);
			engine.calculate(false);
			Object newCursor = traceTask.get(engine);
			assertNotSame(oldCursor, newCursor, "actual pass must advance the diagnostic cursor");
			checkpoint.restore();
			assertSame(newCursor, traceTask.get(engine), "diagnostic state is not document/undo state");
		} finally {
			project.disconnect();
			lastInstance.set(null, previous);
		}
	}

}
