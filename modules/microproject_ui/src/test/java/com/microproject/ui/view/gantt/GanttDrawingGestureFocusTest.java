/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Rectangle;
import java.awt.event.FocusEvent;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class GanttDrawingGestureFocusTest {
	@Test
	void aFocusLossBeforeTheChartEverHeldTheFocusKeepsTheToolArmed() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Gantt gantt = newGantt();
			List<Rectangle> drawn = new ArrayList<>();
			gantt.armDrawingGesture(drawn::add);
			// Focus was still returning to the dialog's previous owner when the tool was armed.
			gantt.processFocusEvent(new FocusEvent(gantt, FocusEvent.FOCUS_LOST));
			drag(gantt, 20, 20, 80, 60);
			assertEquals(List.of(new Rectangle(20, 20, 60, 40)), drawn);
		});
	}

	@Test
	void aFocusLossAfterTheChartHeldTheFocusCancelsTheTool() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Gantt gantt = newGantt();
			List<Rectangle> drawn = new ArrayList<>();
			gantt.armDrawingGesture(drawn::add);
			gantt.processFocusEvent(new FocusEvent(gantt, FocusEvent.FOCUS_GAINED));
			gantt.processFocusEvent(new FocusEvent(gantt, FocusEvent.FOCUS_LOST));
			drag(gantt, 20, 20, 80, 60);
			assertEquals(List.of(), drawn);
		});
	}

	@Test
	void aLineMayBeExactlyHorizontalOrVerticalButARectangleMayNot() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Gantt gantt = newGantt();
			List<Rectangle> drawn = new ArrayList<>();
			gantt.armDrawingGesture(true, drawn::add);
			drag(gantt, 20, 20, 80, 20);
			gantt.armDrawingGesture(true, drawn::add);
			drag(gantt, 30, 20, 30, 90);
			gantt.armDrawingGesture(true, drawn::add);
			drag(gantt, 40, 40, 41, 41);
			assertEquals(List.of(new Rectangle(20, 20, 60, 0), new Rectangle(30, 20, 0, 70)), drawn);
			drawn.clear();
			gantt.armDrawingGesture(false, drawn::add);
			drag(gantt, 20, 20, 80, 20);
			assertEquals(List.of(), drawn);
		});
	}

	private static void drag(Gantt gantt, int x1, int y1, int x2, int y2) {
		long now = System.currentTimeMillis();
		gantt.processMouseEvent(new MouseEvent(gantt, MouseEvent.MOUSE_PRESSED, now, InputEvent.BUTTON1_DOWN_MASK,
			x1, y1, 1, false, MouseEvent.BUTTON1));
		gantt.processMouseEvent(new MouseEvent(gantt, MouseEvent.MOUSE_RELEASED, now + 1, 0,
			x2, y2, 1, false, MouseEvent.BUTTON1));
	}

	private static Gantt newGantt() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("drawing-focus-test", undoController), undoController);
		long projectStart = Instant.parse("2025-01-06T08:00:00Z").toEpochMilli();
		project.setStart(projectStart);
		project.setEnd(projectStart + 30L * 24 * 60 * 60 * 1000);
		Gantt gantt = new Gantt(project, "Gantt");
		gantt.setSize(800, 400);
		return gantt;
	}
}
