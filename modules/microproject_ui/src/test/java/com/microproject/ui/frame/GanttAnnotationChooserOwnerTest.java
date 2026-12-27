/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import javax.swing.Action;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JOptionPane;
import javax.swing.JPanel;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.views.GanttView;
import com.microproject.undo.DataFactoryUndoController;

class GanttAnnotationChooserOwnerTest {
	@Test
	void repeatingLabelCommandHidesOnlyTheCurrentChoice() throws Exception {
		try (var fixture = new HeadlessDocumentFixture("Gantt label toggle")) {
			try {
				HeadlessDocumentFixture.onEdt(() -> {
					var menu = fixture.manager.getMenuManager();
					var view = fixture.frame.getGanttView();
					var resource = menu.getActionFromId(MenuActionConstants.ACTION_LABEL_RESOURCE_NAMES);
					var task = menu.getActionFromId(MenuActionConstants.ACTION_LABEL_TASK_NAME);
					view.setCurrentAnnotationFieldId(Gantt.ANNOTATION_FIELD_HIDDEN);
					resource.actionPerformed(new java.awt.event.ActionEvent(view, 0, "resource"));
					assertChoice(view, GanttView.ANNOTATION_FIELD_RESOURCE_NAMES);
					task.actionPerformed(new java.awt.event.ActionEvent(view, 0, "task"));
					assertChoice(view, GanttView.ANNOTATION_FIELD_TASK_NAME);
					assertEquals(Boolean.FALSE, resource.getValue(Action.SELECTED_KEY));
					assertEquals(Boolean.TRUE, task.getValue(Action.SELECTED_KEY));
					task.actionPerformed(new java.awt.event.ActionEvent(view, 0, "task"));
					assertChoice(view, Gantt.ANNOTATION_FIELD_HIDDEN);
					assertEquals(Boolean.FALSE, task.getValue(Action.SELECTED_KEY));
					resource.actionPerformed(new java.awt.event.ActionEvent(view, 0, "resource"));
					assertChoice(view, GanttView.ANNOTATION_FIELD_RESOURCE_NAMES);
					resource.actionPerformed(new java.awt.event.ActionEvent(view, 0, "resource"));
					assertChoice(view, Gantt.ANNOTATION_FIELD_HIDDEN);
					assertEquals(Boolean.FALSE, resource.getValue(Action.SELECTED_KEY));
					assertEquals(Project.GanttAnnotation.HIDDEN, fixture.project.getGanttAnnotationState().current());
				});
			} finally {
				HeadlessDocumentFixture.onEdt(fixture.manager::cleanUpForWorkspaceRebuild);
			}
		}
	}

	@Test
	void explicitChoiceEnablesSaveOnlyOnItsWritableMpoOwner() throws Exception {
		try (var fixture = new HeadlessDocumentFixture("Gantt annotation task")) {
			try {
				HeadlessDocumentFixture.onEdt(() -> {
					var manager = fixture.manager;
					var owner = fixture.frame;
					var project = fixture.project;
					project.setFileName("annotation-owner.mpo");
					project.markSaved();
					manager.refreshSaveStatus(false);
					var save = manager.getMenuManager().getActionFromId(MenuActionConstants.ACTION_SAVE_PROJECT);
					assertFalse(save.isEnabled());
					var view = owner.getGanttView();
					var oldWorkspace = (GanttView.Workspace) view.createWorkspace(
						com.microproject.workspace.SavableToWorkspace.VIEW);
					String defaultBefore = manager.getPreferences().getDefaultGanttBarText();
					try {
						manager.getPreferences().setDefaultGanttBarText(GanttView.ANNOTATION_FIELD_TASK_NAME);
						oldWorkspace.setAnnotationFieldId(null);
						view.restoreWorkspace(oldWorkspace, com.microproject.workspace.SavableToWorkspace.VIEW);
						assertChoice(view, GanttView.ANNOTATION_FIELD_TASK_NAME);
						assertNull(project.getGanttAnnotationState().current());
					} finally {
						manager.getPreferences().setDefaultGanttBarText(defaultBefore);
					}
					Runnable cancel = new ChartStyleCommands(manager).bindGanttTextStyleChooser(owner, combo -> {
						combo.setSelectedIndex(2);
						return JOptionPane.CANCEL_OPTION;
					});
					cancel.run();
					assertFalse(save.isEnabled());
					assertNull(project.getGanttAnnotationState().current());

					Runnable apply = new ChartStyleCommands(manager).bindGanttTextStyleChooser(owner, combo -> {
						combo.setSelectedIndex(2);
						return JOptionPane.OK_OPTION;
					});
					apply.run();
					assertTrue(save.isEnabled());
					assertFalse(project.needsSaving());
					assertTrue(project.getGanttAnnotationState().pending());
					view.restoreWorkspace(oldWorkspace, com.microproject.workspace.SavableToWorkspace.VIEW);
					assertChoice(view, Gantt.ANNOTATION_FIELD_HIDDEN);
					owner.activateTrackingGanttView();
					assertSame(view, owner.getGanttView());
					assertChoice(view, Gantt.ANNOTATION_FIELD_HIDDEN);

					Project otherProject = newProject();
					otherProject.markSaved();
					var other = manager.addProjectFrame(otherProject);
					assertSame(other, manager.getCurrentFrame());
					assertFalse(save.isEnabled(), "another document cannot inherit annotation-pending Save");
					manager.activateDocumentWindow(owner);
					assertTrue(save.isEnabled(), "the original pending choice remains saveable");
					project.restoreGanttAnnotation(Project.GanttAnnotation.RESOURCE_NAMES);
					owner.refreshGanttAnnotationFromProject();
					assertFalse(save.isEnabled());
					assertChoice(view, GanttView.ANNOTATION_FIELD_RESOURCE_NAMES);
				});
			} finally {
				HeadlessDocumentFixture.onEdt(fixture.manager::cleanUpForWorkspaceRebuild);
			}
		}
	}

	@Test
	void deferredTextStylesKeepsTheOriginalChartAndRejectsAClosedOwner() throws Exception {
		try (var fixture = new HeadlessDocumentFixture("First task")) {
			try {
				HeadlessDocumentFixture.onEdt(() -> {
					var manager = fixture.manager;
					var first = fixture.frame;
					var firstView = first.getGanttView();
					var second = manager.addProjectFrame(newProject());
					second.activateGanttView();
					var secondView = second.getGanttView();
					firstView.setCurrentAnnotationFieldId(GanttView.ANNOTATION_FIELD_RESOURCE_NAMES);
					secondView.setCurrentAnnotationFieldId(GanttView.ANNOTATION_FIELD_TASK_NAME);
					manager.activateDocumentWindow(first);
					fixture.project.setReadOnly(true); // the chart label is a local view setting even here
					var dirty = fixture.project.captureDirtyState();
					var undo = fixture.project.getUndoController().getUndoNames(10);

					Runnable fromFirst = new ChartStyleCommands(manager).bindGanttTextStyleChooser(first, combo -> {
						assertEquals(0, combo.getSelectedIndex(), "initial choice must belong to the captured owner");
						combo.setSelectedIndex(2);
						return JOptionPane.OK_OPTION;
					});
					assertNotNull(fromFirst);
					manager.activateDocumentWindow(second);
					assertSame(second, manager.getCurrentFrame());
					fromFirst.run();
					assertChoice(firstView, Gantt.ANNOTATION_FIELD_HIDDEN);
					assertChoice(secondView, GanttView.ANNOTATION_FIELD_TASK_NAME);
					assertEquals(Boolean.TRUE, manager.getMenuManager().getActionFromId(MenuActionConstants.ACTION_LABEL_TASK_NAME)
						.getValue(Action.SELECTED_KEY), "the active document's ribbon is unchanged");
					assertEquals(dirty, fixture.project.captureDirtyState());
					assertEquals(undo, fixture.project.getUndoController().getUndoNames(10));

					manager.activateDocumentWindow(first);
					first.activateTaskSheetView();
					assertNull(new ChartStyleCommands(manager).bindGanttTextStyleChooser(first, combo -> JOptionPane.OK_OPTION),
						"a Task Sheet must not capture its hidden Gantt");
					first.activateGanttView();

					Runnable stale = new ChartStyleCommands(manager).bindGanttTextStyleChooser(first, combo -> {
						throw new AssertionError("closed owner must not open a chooser");
					});
					Runnable duringClose = new ChartStyleCommands(manager).bindGanttTextStyleChooser(first, combo -> {
						combo.setSelectedIndex(1);
						manager.getFrameManager().removeFrame(first);
						assertSame(second, manager.getCurrentFrame());
						return JOptionPane.OK_OPTION;
					});
					assertNotNull(stale);
					assertNotNull(duringClose);
					duringClose.run();
					stale.run();
					assertEquals(Gantt.ANNOTATION_FIELD_HIDDEN, firstView.getCurrentAnnotationFieldId(),
						"an acceptance after closure must not mutate the captured view");
					assertChoice(secondView, GanttView.ANNOTATION_FIELD_TASK_NAME);
				});
			} finally {
				HeadlessDocumentFixture.onEdt(fixture.manager::cleanUpForWorkspaceRebuild);
			}
		}
	}

	@Test
	void layoutReopensOnAppliedRendererProfileWithoutChangingTheActualView() throws Exception {
		try (var fixture = new HeadlessDocumentFixture("Layout style")) {
			try {
				HeadlessDocumentFixture.onEdt(() -> {
					var manager = fixture.manager;
					var frame = fixture.frame;
					var view = frame.getGanttView();
					new ChartStyleCommands(manager).showLayoutChooser(frame, panel -> {
						((JComboBox<?>) panel.getComponent(3)).setSelectedItem("Tracking");
						return JOptionPane.OK_OPTION;
					});
					assertFalse(view.isTracking());
					assertTrue(view.getGantt().isTrackingBarStyle());
					assertEquals("Gantt", view.getGantt().getFormatViewName());
					new ChartStyleCommands(manager).showLayoutChooser(frame, panel -> {
						var styles = (JComboBox<?>) panel.getComponent(3);
						assertEquals("Tracking", styles.getSelectedItem());
						styles.setSelectedItem("standard");
						return JOptionPane.CANCEL_OPTION;
					});
					assertTrue(view.getGantt().isTrackingBarStyle());
					assertEquals("Gantt", view.getGantt().getFormatViewName());
					frame.activateTrackingGanttView();
					assertEquals("TrackingGantt", view.getGantt().getFormatViewName());
					view.setBarStyles("standard");
					assertFalse(view.getGantt().isTrackingBarStyle());
					assertEquals("TrackingGantt", view.getGantt().getFormatViewName());
					frame.activateGanttView();
					assertEquals("Tracking", view.getCurrentBarStyleName());
				});
			} finally { HeadlessDocumentFixture.onEdt(fixture.manager::cleanUpForWorkspaceRebuild); }
		}
	}

	@Test
	void layoutCommitsForItsLiveOwnerButDoesNotApplyAfterThatOwnerCloses() throws Exception {
		try (var fixture = new HeadlessDocumentFixture("Layout task")) {
			try {
				HeadlessDocumentFixture.onEdt(() -> {
					var manager = fixture.manager;
					var first = fixture.frame;
					var firstView = first.getGanttView();
					var second = manager.addProjectFrame(newProject());
					second.activateGanttView();
					var secondView = second.getGanttView();
					firstView.setCurrentAnnotationFieldId(Gantt.ANNOTATION_FIELD_HIDDEN);
					secondView.setCurrentAnnotationFieldId(GanttView.ANNOTATION_FIELD_TASK_NAME);
					firstView.setSpreadsheetGridVisible(true);
					secondView.setSpreadsheetGridVisible(true);
					manager.activateDocumentWindow(first);
					int scale = firstView.getScale();
					String style = firstView.getCurrentBarStyleName();

					new ChartStyleCommands(manager).showLayoutChooser(first, panel -> {
						gridlines(panel).setSelected(false);
						manager.activateDocumentWindow(second);
						return JOptionPane.OK_OPTION;
					});
					assertFalse(firstView.isSpreadsheetGridVisible());
					assertTrue(secondView.isSpreadsheetGridVisible());
					assertEquals(scale, firstView.getScale());
					assertEquals(style, firstView.getCurrentBarStyleName());
					assertChoice(firstView, Gantt.ANNOTATION_FIELD_HIDDEN);

					manager.activateDocumentWindow(first);
					new ChartStyleCommands(manager).showLayoutChooser(first, panel -> {
						gridlines(panel).setSelected(true);
						manager.getFrameManager().removeFrame(first);
						return JOptionPane.OK_OPTION;
					});
					assertSame(second, manager.getCurrentFrame());
					assertFalse(firstView.isSpreadsheetGridVisible(), "do not apply to the detached view");
					assertTrue(secondView.isSpreadsheetGridVisible());
					assertChoice(secondView, GanttView.ANNOTATION_FIELD_TASK_NAME);
					new ChartStyleCommands(manager).showLayoutChooser(first, panel -> {
						throw new AssertionError("a closed owner must not display Layout");
					});
				});
			} finally {
				HeadlessDocumentFixture.onEdt(fixture.manager::cleanUpForWorkspaceRebuild);
			}
		}
	}

	private static JCheckBox gridlines(JPanel layoutPanel) {
		return Arrays.stream(layoutPanel.getComponents()).filter(JCheckBox.class::isInstance)
			.map(JCheckBox.class::cast).findFirst().orElseThrow();
	}

	private static void assertChoice(GanttView view, String fieldId) {
		assertEquals(fieldId, view.getCurrentAnnotationFieldId());
		assertEquals(fieldId, view.getGantt().getAnnotationFieldId());
	}

	private static Project newProject() {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("annotation-peer", undo), undo);
		project.initialize(false, false);
		project.createScriptedTask().setName("Second task");
		project.recalculate();
		return project;
	}
}
