/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Cursor;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.lang.reflect.InvocationTargetException;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JRootPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.node.NodeFactory;
import com.microproject.ui.view.graph.GraphZone;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Split mode must end, and the chart cursor must return to the default at
 * once, on every way out that does not split a task (#1544).
 */
class GanttSplitModeExitTest {
	@Test
	void clickOnCalendarWhitespaceOfATaskRowEndsSplitMode() {
		withSplitMode((gantt, interactor) -> {
			interactor.mousePressed(mouse(gantt, MouseEvent.MOUSE_PRESSED, false, InputEvent.BUTTON1_DOWN_MASK, MouseEvent.BUTTON1));
			interactor.mouseReleased(mouse(gantt, MouseEvent.MOUSE_RELEASED, false, 0, MouseEvent.BUTTON1));
			assertFalse(interactor.isSplitMode(), "a click that misses every bar must not keep Split mode armed");
			assertDefaultCursor(gantt);
		});
	}

	@Test
	void splitDoesNotRegisterASecondDocumentEscapeOnTheChart() {
		withSplitMode((gantt, interactor) -> {
			assertNull(gantt.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0)),
				"the visible chart must leave window-scoped Escape to its stock document root");
			assertTrue(interactor.isSplitMode());
		});
	}

	@Test
	void contextMenuRestoresTheCursorOnTheTriggerWithoutWaitingForAnotherEvent() {
		withSplitMode((gantt, interactor) -> {
			interactor.mousePressed(mouse(gantt, MouseEvent.MOUSE_PRESSED, true, InputEvent.BUTTON3_DOWN_MASK, MouseEvent.BUTTON3));
			assertFalse(interactor.isSplitMode(), "a popup opened on press may consume the release");
			assertDefaultCursor(gantt);
		});
		withSplitMode((gantt, interactor) -> {
			interactor.mouseReleased(mouse(gantt, MouseEvent.MOUSE_RELEASED, true, 0, MouseEvent.BUTTON3));
			assertFalse(interactor.isSplitMode());
			assertDefaultCursor(gantt);
		});
	}

	@Test
	void anotherPermanentFocusOwnerEndsSplitModeButTheChartAndButtonsDoNot() {
		withSplitMode((gantt, interactor) -> {
			interactor.splitModeFocusOwnerChanged(null);
			assertTrue(interactor.isSplitMode(), "a popup or tooltip never becomes the permanent focus owner");

			interactor.splitModeFocusOwnerChanged(gantt);
			assertTrue(interactor.isSplitMode(), "the chart itself keeps Split mode");

			interactor.splitModeFocusOwnerChanged(new JButton());
			assertTrue(interactor.isSplitMode(), "the ribbon button that started Split mode takes focus back");

			JRootPane documentRoot = new JRootPane();
			documentRoot.getContentPane().add(gantt);
			interactor.splitModeFocusOwnerChanged(documentRoot);
			assertTrue(interactor.isSplitMode(), "closing a responsive popup returns focus via its document root");
			interactor.splitModeFocusOwnerChanged(new JRootPane());
			assertFalse(interactor.isSplitMode(), "the root of another window does not own this Split");
			assertTrue(interactor.setSplitMode());
			interactor.splitModeFocusOwnerChanged(new JTable());
			assertFalse(interactor.isSplitMode(), "moving to the table or another view must end Split mode");
			assertDefaultCursor(gantt);
		});
	}

	private static void assertDefaultCursor(Gantt gantt) {
		assertEquals(Cursor.DEFAULT_CURSOR, gantt.getCursor().getType(), "chart cursor must leave the split cursor");
	}

	private interface SplitCheck {
		void run(Gantt gantt, GanttInteractor interactor);
	}

	private static void withSplitMode(SplitCheck check) {
		onEdt(() -> {
			DataFactoryUndoController undoController = new DataFactoryUndoController();
			Project project = Project.createProject(
				ResourcePool.createRourcePool("split-exit-test", undoController), undoController);
			TestGantt gantt = new TestGantt(project);
			try {
				GanttInteractor interactor = gantt.installTestUI();
				assertTrue(interactor.setSplitMode());
				assertTrue(interactor.isSplitMode());
				assertNotEquals(Cursor.DEFAULT_CURSOR, gantt.getCursor().getType(), "setup: Split mode shows its cursor");
				check.run(gantt, interactor);
			} finally {
				gantt.cleanUp();
			}
		});
	}

	private static MouseEvent mouse(Gantt gantt, int id, boolean popupTrigger, int modifiers, int button) {
		return new MouseEvent(gantt, id, System.currentTimeMillis(), modifiers, 20, 20, 1, popupTrigger, button);
	}

	private static void onEdt(Runnable action) {
		if (SwingUtilities.isEventDispatchThread()) {
			action.run();
			return;
		}
		try {
			SwingUtilities.invokeAndWait(action);
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw new AssertionError(interrupted);
		} catch (InvocationTargetException failure) {
			throw new AssertionError(failure.getCause());
		}
	}

	/** Chart whose pointer is over a task row but not over its bar. */
	private static final class WhitespaceGanttUI extends GanttUI {
		private final GraphicNode row = new GraphicNode(NodeFactory.getInstance().createNode(new Object()), 1);
		private final GanttInteractor testInteractor;

		private WhitespaceGanttUI(Gantt gantt) {
			super(gantt);
			testInteractor = new GanttInteractor(this) {
				{
					// The real context menu needs the bar styles of a full view;
					// the release path under test runs the same without showing it.
					popup = null;
				}
			};
			interactor = testInteractor;
		}

		@Override
		public GraphZone getObjectAt(double x, double y) {
			return null;
		}

		@Override
		public GraphicNode getTaskRowAt(double y) {
			return row;
		}

		@Override
		public int getRowAt(double y) {
			return -1;
		}
	}

	private static final class TestGantt extends Gantt {
		private TestGantt(Project project) {
			super(project, "Gantt");
		}

		private GanttInteractor installTestUI() {
			WhitespaceGanttUI ui = new WhitespaceGanttUI(this);
			setUI(ui);
			return ui.testInteractor;
		}
	}
}
