/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.BookingType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.undo.DataFactoryUndoController;

/** "Estimate this plan" reports the chain and buffer that applying will fix. */
class CcpmManagementEstimateTest {
	private static final long HOUR = 3_600_000L;
	private final CriticalChainService service = new CriticalChainService();

	@Test
	void theEstimateMatchesTheFixedBaselineAndChangesNothing() throws Exception {
		var project = sharedResource();
		var dates = dates(project);
		long revision = project.getMutationState().revision();
		// All three tasks are on the chain once Second moves: half of 32 + 8 + 8 h is 24 h.
		String estimate = java.text.MessageFormat.format(CcpmManagementPanel.label("trial"), 3,
			UsabilityStrings.ccpmDuration(24 * HOUR));
		SwingUtilities.invokeAndWait(() -> {
			var panel = new CcpmManagementPanel(project, mode -> { }, () -> { }, () -> { }, () -> { }, () -> { },
				() -> { }, () -> { }, () -> { }, () -> { });
			find(panel, AbstractButton.class, button -> "ccpm.estimate".equals(button.getName())).doClick();
			String shown = find(panel, JLabel.class, label -> "ccpm.management".equals(label.getName())).getText();
			assertTrue(shown.startsWith(estimate), shown);
		});
		assertEquals(dates, dates(project));
		assertEquals(revision, project.getMutationState().revision());
		assertFalse(project.getUndoController().canUndo());
		var settings = new CriticalChainService.Settings();
		settings.setEnabled(true);
		SwingUtilities.invokeAndWait(() -> service.apply(project, null, settings));
		assertEquals(24 * HOUR, service.findBaseline(project).projectBufferMillis());
		assertEquals(3, service.findBaseline(project).criticalTaskIds().size());
	}

	/** First (32 h) and Second (8 h) share one resource; Third (8 h) follows Second. Starts Mon 2026-12-21. */
	private Project sharedResource() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("preview-buffer", undo);
		pool.setLocal(true);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStartDate(Instant.parse("2026-12-21T08:00:00Z").toEpochMilli());
		var resource = pool.newResourceInstance();
		resource.setName("Shared");
		resource.setBookingTypeKind(BookingType.Kind.COMMITTED);
		var first = task(project, "First", 32);
		first.setPriority(900);
		var second = task(project, "Second", 8);
		var third = task(project, "Third", 8);
		AssignmentService.getInstance().newAssignment(first, resource, 1.0, 0L, this);
		AssignmentService.getInstance().newAssignment(second, resource, 1.0, 0L, this);
		try {
			DependencyService.getInstance().newDependency(second, third, DependencyType.FS, 0L, this);
		} catch (com.microproject.association.InvalidAssociationException impossible) {
			throw new AssertionError(impossible);
		}
		project.recalculate();
		undo.discardAllEdits();
		return project;
	}

	private static NormalTask task(Project project, String name, long hours) {
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(hours * HOUR);
		return task;
	}

	private static List<Long> dates(Project project) {
		var result = new ArrayList<Long>();
		for (var task : project.getTaskList()) {
			result.add(task.getStart());
			result.add(task.getEnd());
		}
		return result;
	}

	private static <T extends Component> T find(Container root, Class<T> type, java.util.function.Predicate<T> wanted) {
		for (Component child : root.getComponents()) {
			if (type.isInstance(child) && wanted.test(type.cast(child))) return type.cast(child);
			if (child instanceof Container container) {
				T found = find(container, type, wanted);
				if (found != null) return found;
			}
		}
		return null;
	}
}
