/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import javax.swing.AbstractButton;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.BookingType;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.undo.DataFactoryUndoController;

@ResourceLock(Resources.TIME_ZONE)
class CcpmLevelingPanelTest {
	private static final long HOUR = 3_600_000L;
	private final CriticalChainService service = new CriticalChainService();
	private final List<Task> selected = new ArrayList<>();
	private int applied;

	@Test
	void zeroMovesStillOfferApplyWhichOnlyFixesTheBaselineAndUndoTakesItBack() throws Exception {
		var project = project();
		task(project, "Estimate only", 16);
		project.recalculate();
		undo(project).discardAllEdits();
		var dates = dates(project);
		onEdt(() -> {
			var panel = panel(project);
			panel.preview();
			assertTrue(panel.isVisible());
			assertTrue(button(panel, "apply").isEnabled());
			assertTrue(summary(panel).contains(CcpmLevelingPanel.text("noMove")), summary(panel));
			assertEquals(0, table(panel).getRowCount());
			assertNull(service.findBaseline(project));
			button(panel, "apply").doClick();
			assertEquals(1, applied);
			assertNotNull(service.findBaseline(project));
			assertEquals(dates, dates(project));
			assertTrue(result(panel).length() > 0);
			assertEquals(CcpmLevelingPanel.text("close"), button(panel, "cancel").getText());
			assertFalse(button(panel, "apply").isVisible());
		});
		onEdt(() -> undo(project).undo());
		assertNull(service.findBaseline(project));
	}

	@Test
	void rowsShowDirectAndFollowOnDelaysWithoutChangingTheDocumentAndApplyOnceWithUndo() throws Exception {
		var project = sharedResource();
		undo(project).discardAllEdits();
		var dates = dates(project);
		long revision = project.getMutationState().revision();
		boolean dirty = project.needsSaving();
		onEdt(() -> {
			var panel = panel(project);
			panel.preview();
			var table = table(panel);
			assertEquals(2, table.getRowCount(), "changed rows only by default");
			assertTrue(table.getValueAt(0, 0).toString().endsWith("Second"));
			assertEquals(CcpmLevelingPanel.text("direct"), table.getValueAt(0, 6));
			assertEquals("Shared", table.getValueAt(0, 7));
			assertTrue(table.getValueAt(0, 5).toString().startsWith("+"));
			assertEquals(CcpmLevelingPanel.text("follow"), table.getValueAt(1, 6));
			assertTrue(table.getValueAt(1, 8).toString().endsWith("Second"), table.getValueAt(1, 8).toString());
			table.setRowSelectionInterval(1, 1);
			assertEquals(1, selected.size());
			assertTrue(selected.getFirst() == project.getTaskList().get(2));
			((AbstractButton) named(panel, "ccpm.leveling.changedOnly")).doClick();
			assertEquals(3, table.getRowCount());

			assertEquals(revision, project.getMutationState().revision());
			assertEquals(dirty, project.needsSaving());
			assertFalse(undo(project).canUndo());
			assertEquals(dates, dates(project));

			button(panel, "cancel").doClick();
			assertFalse(panel.isVisible());
			assertEquals(dates, dates(project));
			assertNull(service.findBaseline(project));

			panel.preview();
			var apply = button(panel, "apply");
			apply.doClick();
			apply.setEnabled(true);
			apply.doClick();
			assertEquals(1, applied);
		});
		assertNotNull(service.findBaseline(project));
		assertFalse(dates.equals(dates(project)));
		onEdt(() -> undo(project).undo());
		assertEquals(dates, dates(project));
		assertNull(service.findBaseline(project));
		assertFalse(undo(project).canUndo(), "one apply is one undo step");
	}

	@Test
	void aDocumentChangeDisablesApplyAndNothingIsApplied() throws Exception {
		var project = sharedResource();
		onEdt(() -> {
			var panel = panel(project);
			panel.preview();
			project.getTaskList().getFirst().setName("Renamed");
			((NormalTask) project.getTaskList().getFirst()).setDuration(40 * HOUR);
			project.recalculate();
			undo(project).discardAllEdits();
			var dates = dates(project);
			button(panel, "apply").doClick();
			assertFalse(button(panel, "apply").isEnabled());
			assertEquals(CcpmLevelingPanel.text("stale"), summary(panel));
			assertEquals(0, table(panel).getRowCount());
			assertEquals(dates, dates(project));
			assertNull(service.findBaseline(project));
			assertFalse(undo(project).canUndo());
			assertEquals(0, applied);

			button(panel, "again").doClick();
			assertTrue(button(panel, "apply").isEnabled());
		});
	}

	@Test
	void unresolvedConflictsKeepTheConfirmation() throws Exception {
		var project = sharedResource();
		((ResourceImpl) project.getResourcePool().getResourceList().getFirst()).setMaximumUnits(0D);
		onEdt(() -> {
			var panel = panel(project);
			List<Integer> asked = new ArrayList<>();
			panel.partialConfirmation = conflicts -> { asked.add(conflicts); return false; };
			panel.preview();
			var table = table(panel);
			assertTrue(table.getValueAt(0, 9).toString().contains(
				UsabilityStrings.conflictReason(com.microproject.model.resource.ResourceLevelingService.ConflictReason.NO_LATER_CAPACITY)));
			button(panel, "apply").doClick();
			assertEquals(List.of(2), asked);
			assertTrue(button(panel, "apply").isEnabled(), "declining keeps the proposal");
			assertNull(service.findBaseline(project));
			panel.partialConfirmation = conflicts -> true;
			button(panel, "apply").doClick();
			assertNotNull(service.findBaseline(project));
			assertEquals(1, applied);
		});
	}

	@Test
	void chosenScopeReplacesTheProposalWithoutChangingTheDocument() throws Exception {
		var project = sharedResource();
		var spare = project.getResourcePool().newResourceInstance();
		spare.setName("Spare");
		long revision = project.getMutationState().revision();
		onEdt(() -> {
			var panel = panel(project);
			panel.preview();
			assertEquals(2, table(panel).getRowCount());
			var settings = new CriticalChainService.Settings();
			settings.setEnabled(true);
			panel.useSettings(List.of(spare), settings);
			assertEquals(0, table(panel).getRowCount());
			assertTrue(button(panel, "apply").isEnabled());
			assertEquals(revision, project.getMutationState().revision());
			assertNull(service.findSettings(project));
		});
	}

	@Test
	void readOnlyAndEmptyDocumentsOfferNoApply() throws Exception {
		var readOnly = sharedResource();
		readOnly.setReadOnly(true);
		var empty = project();
		onEdt(() -> {
			var panel = panel(readOnly);
			panel.preview();
			assertFalse(panel.isVisible());
			var other = panel(empty);
			other.preview();
			assertFalse(button(other, "apply").isEnabled());
			assertEquals(UsabilityStrings.text("ccpm.addTaskBeforeApply"), summary(other));
		});
	}

	@Test
	void privacyDisplayMasksTaskAndResourceNames() throws Exception {
		var project = sharedResource();
		PrivacyDisplayMode.toggle(project);
		try {
			onEdt(() -> {
				var panel = panel(project);
				panel.preview();
				var table = table(panel);
				for (int row = 0; row < table.getRowCount(); row++)
					for (int column : new int[] { 0, 7, 8 }) {
						String value = table.getValueAt(row, column).toString();
						assertFalse(value.contains("Second") || value.contains("Third") || value.contains("Shared"), value);
					}
			});
		} finally {
			PrivacyDisplayMode.toggle(project);
		}
	}

	@Test
	void englishJapaneseAndGermanHaveTheSameTexts() throws Exception {
		var base = bundle("");
		assertEquals(10, base.getProperty("headers").split("[|]").length);
		for (String suffix : new String[] { "_ja", "_de" }) {
			var translated = bundle(suffix);
			assertEquals(base.stringPropertyNames(), translated.stringPropertyNames(), suffix);
			assertEquals(10, translated.getProperty("headers").split("[|]").length, suffix);
			for (String key : base.stringPropertyNames()) assertFalse(translated.getProperty(key).isBlank(), key);
		}
	}

	private static Properties bundle(String suffix) throws Exception {
		var result = new Properties();
		try (var reader = new java.io.InputStreamReader(CcpmLevelingPanel.class.getResourceAsStream(
				"/com/microproject/ui/dialog/CcpmLeveling" + suffix + ".properties"), java.nio.charset.StandardCharsets.UTF_8)) {
			result.load(reader);
		}
		return result;
	}

	private CcpmLevelingPanel panel(Project project) {
		return new CcpmLevelingPanel(project, () -> true, () -> applied++, selected::add);
	}

	private static Project project() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("comparison", undo);
		pool.setLocal(true);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStartDate(Instant.parse("2026-12-21T08:00:00Z").toEpochMilli());
		return project;
	}

	private static NormalTask task(Project project, String name, long hours) {
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(hours * HOUR);
		return task;
	}

	/** First and Second compete for one resource; Third follows Second. */
	private Project sharedResource() {
		var project = project();
		var resource = project.getResourcePool().newResourceInstance();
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
		return project;
	}

	private static DataFactoryUndoController undo(Project project) {
		return (DataFactoryUndoController) project.getUndoController();
	}

	private static List<String> dates(Project project) {
		return project.getTaskList().stream().map(task -> task.getStart() + "/" + task.getEnd()).toList();
	}

	private static Component named(Container root, String name) {
		for (Component child : root.getComponents()) {
			if (name.equals(child.getName())) return child;
			if (child instanceof Container container) {
				var found = named(container, name);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static AbstractButton button(Container panel, String key) {
		return (AbstractButton) named(panel, "ccpm.leveling." + key);
	}

	private static JTable table(Container panel) {
		return (JTable) named(panel, "ccpm.leveling.rows");
	}

	private static String summary(Container panel) {
		return ((JTextComponent) named(panel, "ccpm.leveling.summary")).getText();
	}

	private static String result(Container panel) {
		return ((JTextComponent) named(panel, "ccpm.leveling.result")).getText();
	}

	private static void onEdt(Runnable action) throws Exception {
		Throwable[] failure = new Throwable[1];
		SwingUtilities.invokeAndWait(() -> {
			try {
				action.run();
			} catch (Throwable thrown) {
				failure[0] = thrown;
			}
		});
		if (failure[0] != null) throw new AssertionError(failure[0]);
	}
}
