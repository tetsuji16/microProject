/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ViewNodeModelCache;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.BarStyles;

class GanttAnnotationVisibilityTest {
	@Test
	void hiddenAnnotationStateSuppressesOnlyTheSelectedLabelMode() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("annotation-visibility-test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		Gantt gantt = new Gantt(project, "Gantt");
		try {
			gantt.setAnnotationFieldId(Gantt.ANNOTATION_FIELD_HIDDEN);
			assertTrue(gantt.isAnnotationHidden());

			gantt.setAnnotationFieldId("Field.name");
			assertFalse(gantt.isAnnotationHidden());
		} finally {
			gantt.cleanUp();
		}
	}

	@Test
	void popupRequestsTheOwningViewsChoiceInsteadOfChangingTheChartAlone() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			var pool = ResourcePool.createRourcePool("annotation-popup-test", undo);
			var gantt = new Gantt(Project.createProject(pool, undo), "Gantt");
			try {
				gantt.setBarStyles(new BarStyles());
				var choices = new ArrayList<String>();
				gantt.setAnnotationFieldId(GlobalPreferences.GANTT_BAR_TEXT_RESOURCE_NAMES);
				gantt.setAnnotationFieldChoiceListener(choices::add);
				var popup = new GanttPopupMenu(gantt.getInteractor());
				popup.init();
				JMenu annotations = (JMenu) menuItem(popup.getComponents(), "Gantt.Popup.annotationStylesMenu");
				JMenu labels = (JMenu) menuItem(annotations.getMenuComponents(), "Gantt.Popup.annotationTextMenu");

				menuItem(labels.getMenuComponents(), "Gantt.Popup.annotationTaskNames").doClick(0);
				menuItem(labels.getMenuComponents(), "Gantt.Popup.annotationHidden").doClick(0);

				assertEquals(List.of(GlobalPreferences.GANTT_BAR_TEXT_TASK_NAME, Gantt.ANNOTATION_FIELD_HIDDEN), choices);
				assertEquals(GlobalPreferences.GANTT_BAR_TEXT_RESOURCE_NAMES, gantt.getAnnotationFieldId(),
					"a click sends a choice; the owning view, not the popup, updates the renderer");
			} finally {
				gantt.cleanUp();
			}
		});
	}

	@Test
	void theAssignmentsItemWorksOnItsOwnChart() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var undo = new DataFactoryUndoController();
			var project = Project.createProject(ResourcePool.createRourcePool("assignment-rows-test", undo), undo);
			var reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			var chart = (ViewNodeModelCache) NodeModelCacheFactory.getInstance().createFilteredCache(reference, "Gantt", null);
			var other = (ViewNodeModelCache) NodeModelCacheFactory.getInstance().createFilteredCache(reference, "Gantt", null);
			var gantt = new Gantt(project, "Gantt");
			try {
				gantt.setBarStyles(new BarStyles());
				gantt.setCache(chart);
				var popup = new GanttPopupMenu(gantt.getInteractor());
				for (boolean shown : new boolean[] { true, false }) {
					popup.init();
					JMenuItem item = menuItem(popup.getComponents(), "Gantt.Popup.showAssignments");
					assertEquals(!shown, item.isSelected());
					item.doClick(0);
					assertEquals(shown, chart.getViewTransformer().hasAssignmentRows());
					assertFalse(other.getViewTransformer().hasAssignmentRows(), "another chart keeps its rows");
				}
			} finally {
				gantt.cleanUp();
				reference.close();
			}
		});
	}

	private static JMenuItem menuItem(java.awt.Component[] items, String messageKey) {
		for (var component : items)
			if (component instanceof JMenuItem item && Messages.getString(messageKey).equals(item.getText())) return item;
		throw new AssertionError("No popup item for " + messageKey);
	}

}
