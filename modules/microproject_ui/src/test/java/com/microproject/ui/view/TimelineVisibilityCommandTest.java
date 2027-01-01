/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view;

import static org.junit.jupiter.api.Assertions.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.undo.DataFactoryUndoController;

class TimelineVisibilityCommandTest {
	private static Project project(String name) {
		var history = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool(name, history), history);
		project.initialize(false, false);
		return project;
	}

	@Test void mixedVisibilityFromOneDocumentIsOneReversibleAndPersistedEdit() throws Exception {
		Project p = project("Timeline");
		Task a = p.createScriptedTask(), b = p.createScriptedTask(), unchanged = p.createScriptedTask();
		a.setName("A"); b.setName("B"); unchanged.setName("C");
		unchanged.setDisplayOnTimeline(true);
		var history = p.getUndoController(); history.discardAllEdits(); p.setGroupDirty(false);
		var paints = new AtomicInteger();
		long revision = p.getMutationState().revision();
		assertTrue(TimelineVisibilityCommand.apply(p, List.of(a, b, a, unchanged), true, paints::incrementAndGet));
		assertEquals(revision + 1, p.getMutationState().revision());
		assertEquals(List.of(true, true, true), flags(a,b,unchanged));
		assertEquals(1, paints.get()); assertEquals(1, history.getUndoNames(10).size());
		assertFalse(TimelineVisibilityCommand.apply(p, List.of(a,b), true, paints::incrementAndGet));
		assertEquals(revision + 1, p.getMutationState().revision());
		history.undo();
		assertEquals(List.of(false,false,true), flags(a,b,unchanged));
		assertEquals(2, paints.get()); assertFalse(history.canUndo());
		history.redo();
		assertEquals(List.of(true,true,true), flags(a,b,unchanged));
		assertEquals(3, paints.get());
		var out = new ByteArrayOutputStream();
		var mpo = new MpoFileImporter();
		assertTrue(mpo.saveProject(p, out));
		Project reopened = mpo.loadProject(new ByteArrayInputStream(out.toByteArray()));
		for (Task task : List.of(a,b,unchanged)) assertTrue(reopened.findByUniqueId(task.getUniqueId()).isDisplayOnTimeline());
	}

	@Test void readOnlyForeignAndNotInThisProjectAreNoOps() {
		Project p = project("A"), other = project("B");
		Task local = p.createScriptedTask(), foreign = other.createScriptedTask();
		// A stale task still naming the project but no longer in its task list must not be changed.
		Task detached = p.createScriptedTask(); p.getTaskList().remove(detached);
		var history = p.getUndoController(); history.discardAllEdits();
		p.setReadOnly(true); p.setGroupDirty(false);
		long revision = p.getMutationState().revision();
		Runnable rejectPaint = () -> fail("No-op must not publish a view change");
		assertFalse(TimelineVisibilityCommand.apply(p, List.of(local), true, rejectPaint));
		p.setReadOnly(false);
		assertFalse(TimelineVisibilityCommand.apply(p,List.of(detached, foreign),true,rejectPaint));
		assertEquals(revision,p.getMutationState().revision()); assertFalse(history.canUndo());
		assertFalse(p.isGroupDirty()); assertEquals(List.of(false,false,false), flags(local, foreign, detached));
	}

	@Test void historyRefusesReadOnlyOrPartlyDetachedTargetsBeforeMovingItsCursor() {
		Project p = project("History");
		Task a = p.createScriptedTask(), b = p.createScriptedTask();
		var h = p.getUndoController(); h.discardAllEdits();
		AtomicInteger paints = new AtomicInteger();
		assertTrue(TimelineVisibilityCommand.apply(p,List.of(a,b),true,paints::incrementAndGet));
		var steps = h.getUndoNames(10);
		p.setReadOnly(true); long revision = p.getMutationState().revision();
		h.undo();
		assertEquals(steps,h.getUndoNames(10)); assertEquals(revision,p.getMutationState().revision());
		assertEquals(List.of(true,true), flags(a,b));
		p.setReadOnly(false); h.undo();
		assertEquals(List.of(false,false), flags(a,b)); assertEquals(2,paints.get());
		p.getTaskList().remove(b); revision = p.getMutationState().revision();
		h.redo();
		assertEquals(List.of(false,false), flags(a,b));
		assertTrue(h.canRedo()); assertFalse(h.canUndo());
		assertEquals(2,paints.get()); assertEquals(revision,p.getMutationState().revision());
	}

	@Test void calloutWritesOnlyItsOwnFieldsAndRejectsPartialReplay() throws Exception {
		Project p = project("Callout"), other = project("Other");
		Task a = p.createScriptedTask(), b = p.createScriptedTask(), foreign = other.createScriptedTask();
		b.setDisplayOnTimeline(true);
		var style = new com.microproject.ui.dialog.TimelineViewSettings();
		var h = p.getUndoController(); h.discardAllEdits();
		var paints = new AtomicInteger();
		assertTrue(TimelineVisibilityCommand.applyCallout(p, List.of(a,b,foreign,a), true, style, paints::incrementAndGet));
		assertEquals(List.of(true,true,false), flags(a,b,foreign));
		assertTrue(style.isCallout(a.getUniqueId())); assertTrue(style.isCallout(b.getUniqueId()));
		assertEquals(1, h.getUndoNames(10).size());
		var workspace = new com.microproject.ui.dialog.TimelineViewSettings();
		workspace.restoreSettings(style.saveSettings());
		assertTrue(workspace.isCallout(a.getUniqueId())); assertTrue(workspace.isCallout(b.getUniqueId()));
		var out = new ByteArrayOutputStream(); var mpo = new MpoFileImporter();
		assertTrue(mpo.saveProject(p, out));
		var copy = mpo.loadProject(new ByteArrayInputStream(out.toByteArray()));
		assertTrue(copy.findByUniqueId(a.getUniqueId()).isDisplayOnTimeline());
		assertTrue(copy.findByUniqueId(b.getUniqueId()).isDisplayOnTimeline());
		p.setReadOnly(true); h.undo();
		assertTrue(h.canUndo()); assertFalse(h.canRedo()); assertEquals(1, paints.get());
		p.setReadOnly(false);
		// b was already visible: this command owns b's style but never its visibility.
		b.setDisplayOnTimeline(false); h.undo();
		assertEquals(List.of(false,false,false), flags(a,b,foreign));
		assertFalse(style.isCallout(a.getUniqueId())); assertFalse(style.isCallout(b.getUniqueId()));
		h.redo(); assertEquals(List.of(true,false,false), flags(a,b,foreign));
		assertTrue(style.isCallout(a.getUniqueId())); assertTrue(style.isCallout(b.getUniqueId()));
		p.getTaskList().remove(b); h.undo();
		assertTrue(h.canUndo()); assertFalse(h.canRedo()); assertEquals(3, paints.get());
		assertEquals(List.of(true,false,false), flags(a,b,foreign));
		assertTrue(style.isCallout(a.getUniqueId())); assertTrue(style.isCallout(b.getUniqueId()));
	}
	private static List<Boolean> flags(Task... tasks) { return java.util.Arrays.stream(tasks).map(Task::isDisplayOnTimeline).toList(); }
}
