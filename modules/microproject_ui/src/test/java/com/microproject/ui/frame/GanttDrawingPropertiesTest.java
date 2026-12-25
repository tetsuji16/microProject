/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.microproject.model.gantt.GanttDrawing;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import org.junit.jupiter.api.Test;

/** Drawing Properties changes the colors of one drawing as one Undo step (#1416). */
class GanttDrawingPropertiesTest {
	@Test
	void applyColorsIsOneUndoStepAndAnUnchangedChoiceWritesNothing() {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("props", undo), undo);
		project.initialize(false, false);
		var task = project.createScriptedTask();
		project.recalculate();
		var drawing = project.getGanttDrawings().add(project, GanttDrawing.Kind.RECTANGLE, task.getUniqueId(),
				GanttDrawing.AnchorSide.START, 10, 8, 30, 12, 0xff000000, 0xff00ff00, "");
		project.getUndoController().clear();
		project.setDirty(false);
		long revision = project.getMutationState().revision();
		assertFalse(GanttDrawingCommand.applyColors(project, drawing.id(), 0xff000000, 0xff00ff00), "same colors change nothing");
		assertEquals(revision, project.getMutationState().revision());
		assertTrue(GanttDrawingCommand.applyColors(project, drawing.id(), 0xffff0000, 0));
		var changed = project.getGanttDrawings().find(drawing.id());
		assertEquals(0xffff0000, changed.lineColor());
		assertEquals(0, changed.fillColor());
		assertEquals(10, changed.x());
		project.getUndoController().undo();
		assertEquals(0xff000000, project.getGanttDrawings().find(drawing.id()).lineColor());
		assertEquals(0xff00ff00, project.getGanttDrawings().find(drawing.id()).fillColor());
		assertFalse(project.getUndoController().canUndo(), "one OK is one Undo step");
		project.getUndoController().redo();
		assertEquals(0xffff0000, project.getGanttDrawings().find(drawing.id()).lineColor());
		assertFalse(GanttDrawingCommand.applyColors(project, 9999, 1, 2), "a missing drawing is not an error");
	}

	@Test
	void aCollaborativeProjectKeepsItsColors(@org.junit.jupiter.api.io.TempDir java.nio.file.Path folder) {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("props-shared", undo), undo);
		project.initialize(false, false);
		var task = project.createScriptedTask();
		project.recalculate();
		var drawing = project.getGanttDrawings().add(project, GanttDrawing.Kind.RECTANGLE, task.getUniqueId(),
				GanttDrawing.AnchorSide.START, 10, 8, 30, 12, 0xff000000, 0xff00ff00, "");
		var session = new com.microproject.collaboration.CollaborationSession(project,
				folder.resolve("shared.mpo").toString(), "alice");
		project.setCollaborationSession(session);
		try {
			assertFalse(GanttDrawingCommand.applyColors(project, drawing.id(), 0xffff0000, 0));
			assertEquals(drawing, project.getGanttDrawings().find(drawing.id()));
		} finally {
			project.setCollaborationSession(null);
			session.stop();
		}
	}
}
