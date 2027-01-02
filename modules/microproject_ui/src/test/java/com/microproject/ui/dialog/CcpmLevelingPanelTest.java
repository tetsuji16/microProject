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
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
	void theComparisonShowsCurrentAndProposedDatesAndTheirTotals() throws Exception {
		var project = sharedResource();
		onEdt(() -> {
			var panel = panel(project);
			panel.preview();
			((AbstractButton) named(panel, "ccpm.leveling.changedOnly")).doClick();
			var table = table(panel);
			// 8 h days (8-12, 13-17), Mon-Fri, start Mon 2026-12-21. First (32 h, priority 900) keeps Mon-Thu.
			// Second (8 h, same resource) moves from Mon 21 to Fri 25; Third follows it from Tue 22 to Mon 28.
			String[][] dates = {
				{ "First", "2026-12-21T08", "2026-12-24T17", "2026-12-21T08", "2026-12-24T17" },
				{ "Second", "2026-12-21T08", "2026-12-21T17", "2026-12-25T08", "2026-12-25T17" },
				{ "Third", "2026-12-22T08", "2026-12-22T17", "2026-12-28T08", "2026-12-28T17" } };
			assertEquals(dates.length, table.getRowCount());
			for (int row = 0; row < dates.length; row++) {
				assertTrue(table.getValueAt(row, 0).toString().endsWith(dates[row][0]));
				for (int column = 1; column <= 4; column++)
					assertEquals(dateTime(dates[row][column]), table.getValueAt(row, column), dates[row][0] + " " + column);
			}
			// Both moved tasks finish four working days later: 22, 23, 24, 25 and 23, 24, 25, 28.
			assertEquals("", table.getValueAt(0, 5));
			assertEquals("+" + UsabilityStrings.ccpmDuration(32 * HOUR), table.getValueAt(1, 5));
			assertEquals("+" + UsabilityStrings.ccpmDuration(32 * HOUR), table.getValueAt(2, 5));
			// Two tasks change and only Second has to give way. The finish moves from Thu 24 to Mon 28
			// (25 and 28 = 16 h). The buffer is half of the 32 + 8 + 8 h chain, Third included.
			assertEquals(java.text.MessageFormat.format(CcpmLevelingPanel.text("summary"), 2L, 1, 0,
				"+" + UsabilityStrings.ccpmDuration(16 * HOUR), 0, UsabilityStrings.ccpmDuration(24 * HOUR)), summary(panel));
			button(panel, "apply").doClick();
			assertEquals(24 * HOUR, service.findBaseline(project).projectBufferMillis());
			assertTrue(result(panel).contains(java.text.MessageFormat.format(UsabilityStrings.text("ccpm.applied.buffer"),
				UsabilityStrings.ccpmDuration(24 * HOUR))), result(panel));
		});
	}

	@Test
	void aResourceThatBothDelaysAndStaysInConflictIsNamedOnce() throws Exception {
		var project = project();
		var resource = project.getResourcePool().newResourceInstance();
		resource.setName("Shared");
		resource.setBookingTypeKind(BookingType.Kind.COMMITTED);
		// Nobody is available from Tuesday on, so the later task is moved and still cannot be placed.
		((com.microproject.model.availability.Availability) resource.getAvailabilityTable()
			.newValueObject(Instant.parse("2026-12-22T00:00:00Z").toEpochMilli())).setMaximumUnits(0D);
		var first = task(project, "First", 8);
		first.setPriority(900);
		var second = task(project, "Second", 8);
		AssignmentService.getInstance().newAssignment(first, resource, 1.0, 0L, this);
		AssignmentService.getInstance().newAssignment(second, resource, 1.0, 0L, this);
		project.recalculate();
		onEdt(() -> {
			var panel = panel(project);
			panel.preview();
			var table = table(panel);
			assertEquals(1, table.getRowCount());
			assertTrue(table.getValueAt(0, 9).toString().contains(
				UsabilityStrings.conflictReason(com.microproject.model.resource.ResourceLevelingService.ConflictReason.NO_LATER_CAPACITY)));
			assertEquals("Shared", table.getValueAt(0, 7));
		});
	}

	@Test
	void cancellingTheComparisonKeepsTheEnteredValuesAndChangesNothing() throws Exception {
		var project = sharedResource();
		var second = (NormalTask) project.getTaskList().get(1);
		second.setDuration(16 * HOUR);
		second.setPriority(700);
		project.recalculate();
		undo(project).discardAllEdits();
		var dates = dates(project);
		long revision = project.getMutationState().revision();
		boolean dirty = project.needsSaving();
		onEdt(() -> {
			var panel = panel(project);
			panel.preview();
			button(panel, "cancel").doClick();
			assertFalse(panel.isVisible());
			assertEquals(0, table(panel).getRowCount());
			assertEquals(List.of(32 * HOUR, 16 * HOUR, 8 * HOUR), durations(project));
			assertEquals(700, second.getPriority());
			assertEquals(dates, dates(project));
			assertEquals(revision, project.getMutationState().revision());
			assertEquals(dirty, project.needsSaving());
			assertFalse(undo(project).canUndo());
			assertNull(service.findBaseline(project));
			button(panel, "apply").doClick();
			assertEquals(0, applied, "the cancelled proposal is gone");
			assertNull(service.findBaseline(project));
		});
	}

	@Test
	void changingAnAssignmentWhileTheComparisonIsOpenRefusesTheOldProposal() throws Exception {
		var project = sharedResource();
		var spare = project.getResourcePool().newResourceInstance();
		spare.setName("Spare");
		onEdt(() -> {
			var panel = panel(project);
			panel.preview();
			assertEquals(2, table(panel).getRowCount());
			var third = (NormalTask) project.getTaskList().get(2);
			AssignmentService.getInstance().newAssignment(third, spare, 1.0, 0L, this);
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
		});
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
	void shorteningPerTaskShowsTheReferenceCaseAppliesOnceAndUndoRedoKeepsIt() throws Exception {
		var project = chain(6, 9, 6, 15);
		var dates = dates(project);
		var durations = durations(project);
		long revision = project.getMutationState().revision();
		boolean dirty = project.needsSaving();
		List<String> questions = new ArrayList<>();
		CcpmLevelingPanel[] opened = new CcpmLevelingPanel[1];
		onEdt(() -> {
			var panel = opened[0] = panel(project);
			panel.preview();
			assertFalse(named(panel, "ccpm.leveling.shorten.mode").getParent().getParent().getParent().isVisible(),
				"the section starts closed");
			perTask(panel);
			var table = table(panel);
			assertEquals(4, table.getRowCount(), "every task that can be edited stays listed");
			assertFalse(button(panel, "apply").isEnabled(), "nothing is shortened yet");
			assertTrue(summary(panel).startsWith(CcpmLevelingPanel.text("shorten.nothing")), summary(panel));
			int index = 0;
			for (String typed : new String[] { "4d", "6d", "4d", "10d" }) table.setValueAt(typed, index++, 2);

			assertEquals(days(project, 6), table.getValueAt(0, 1));
			assertEquals(days(project, 4), table.getValueAt(0, 2));
			assertEquals(days(project, 2), table.getValueAt(0, 3));
			assertEquals(java.text.MessageFormat.format(CcpmLevelingPanel.text("shorten.summary"), 4L, days(project, 36),
				days(project, 24), days(project, 12), days(project, 6), days(project, 30), 0, 0), summary(panel));
			assertTrue(button(panel, "apply").isEnabled());
			assertEquals(revision, project.getMutationState().revision());
			assertEquals(dirty, project.needsSaving());
			assertFalse(undo(project).canUndo());
			assertEquals(dates, dates(project));

			panel.shorteningConfirmation = question -> { questions.add(question); return false; };
			button(panel, "apply").doClick();
			assertEquals(List.of(java.text.MessageFormat.format(CcpmLevelingPanel.text("shorten.confirm"), 4L,
				days(project, 12), days(project, 6))), questions);
			assertEquals(durations, durations(project));
			assertNull(service.findBaseline(project));
			assertFalse(undo(project).canUndo());

			panel.shorteningConfirmation = question -> true;
			button(panel, "apply").doClick();
			assertEquals(1, applied);
			assertTrue(result(panel).contains(days(project, 6)), result(panel));
			assertTrue(result(panel).contains(days(project, 12)), result(panel));
		});
		var baseline = service.findBaseline(project);
		assertEquals(6 * 8 * HOUR, baseline.projectBufferMillis());
		var shortened = durations(project);
		assertEquals(List.of(4 * 8 * HOUR, 6 * 8 * HOUR, 4 * 8 * HOUR, 10 * 8 * HOUR), shortened);
		var generation = com.microproject.schedule.ccpm.PlanGenerations.read(project);

		onEdt(() -> undo(project).undo());
		assertEquals(durations, durations(project));
		assertEquals(dates, dates(project));
		assertNull(service.findBaseline(project));
		assertFalse(undo(project).canUndo(), "one apply is one undo step");
		onEdt(() -> undo(project).redo());
		assertEquals(shortened, durations(project));
		assertEquals(baseline, service.findBaseline(project));
		assertEquals(generation, com.microproject.schedule.ccpm.PlanGenerations.read(project));

		onEdt(() -> {
			var panel = opened[0];
			panel.preview();
			assertFalse(((AbstractButton) named(panel, "ccpm.leveling.shorten")).isSelected(), "reopening keeps durations");
			assertEquals(0, table(panel).getRowCount());
			assertEquals(shortened, durations(project));
		});
	}

	@Test
	void invalidValuesDisableApplyAndExcludedOrIneligibleTasksSayWhy() throws Exception {
		var project = chain(6, 9);
		var milestone = task(project, "Gate", 0);
		var started = task(project, "Running", 16);
		project.recalculate();
		started.setPercentComplete(0.5);
		project.recalculate();
		undo(project).discardAllEdits();
		var durations = durations(project);
		onEdt(() -> {
			var panel = panel(project);
			panel.preview();
			perTask(panel);
			var table = table(panel);
			((AbstractButton) named(panel, "ccpm.leveling.changedOnly")).doClick();
			assertEquals(4, table.getRowCount());
			assertTrue(milestone.isMilestone());
			assertEquals(CcpmLevelingPanel.text("shorten.reason.MILESTONE"), table.getValueAt(2, 5));
			assertEquals(CcpmLevelingPanel.text("shorten.reason.STARTED"), table.getValueAt(3, 5));
			assertFalse(table.isCellEditable(2, 2));
			assertFalse(table.isCellEditable(3, 4));

			table.setValueAt("4d", 0, 2);
			assertTrue(button(panel, "apply").isEnabled());
			for (String invalid : new String[] { "10d", "0d", "-1d", "soon", "50%" }) {
				table.setValueAt(invalid, 1, 2);
				assertFalse(button(panel, "apply").isEnabled(), invalid);
				assertTrue(summary(panel).contains(invalid), summary(panel));
				assertEquals(invalid, table.getValueAt(1, 2));
			}
			table.setValueAt(Boolean.TRUE, 1, 4);
			assertTrue(button(panel, "apply").isEnabled(), "an excluded task's value no longer counts");
			assertEquals(CcpmLevelingPanel.text("shorten.reason.EXCLUDED"), table.getValueAt(1, 5));
			assertEquals(days(project, 2), table.getValueAt(0, 3), "6 days to 4");
			assertEquals("", table.getValueAt(1, 3), "nothing is taken out of an excluded task");
			assertEquals("", table.getValueAt(2, 3), "nor out of a milestone");
			assertEquals("", table.getValueAt(3, 3), "nor out of a started task");
			assertFalse(table.isCellEditable(1, 2));
			assertEquals(days(project, 9), table.getValueAt(1, 2));

			var share = (javax.swing.JTextField) named(panel, "ccpm.leveling.shorten.share");
			share.setText("101");
			assertFalse(button(panel, "apply").isEnabled(), "typed but not yet in the proposal");
			share.postActionEvent();
			assertEquals(CcpmLevelingPanel.text("shorten.invalidShare"), summary(panel));
			assertFalse(button(panel, "apply").isEnabled());
			share.setText("100");
			share.postActionEvent();
			assertTrue(button(panel, "apply").isEnabled());
			assertEquals(durations, durations(project));
			assertFalse(undo(project).canUndo());
		});
	}

	@Test
	void uniformShorteningRefusesStaleCancelledAndReadOnlyWithoutAPartialChange() throws Exception {
		var project = chain(6, 9);
		var dates = dates(project);
		onEdt(() -> {
			var panel = panel(project);
			panel.shorteningConfirmation = question -> true;
			panel.preview();
			((AbstractButton) named(panel, "ccpm.leveling.shorten")).doClick();
			mode(panel).setSelectedIndex(1);
			var uniform = (javax.swing.JTextField) named(panel, "ccpm.leveling.shorten.uniform");
			uniform.setText("100");
			uniform.postActionEvent();
			assertEquals(CcpmLevelingPanel.text("shorten.invalidUniform"), summary(panel));
			assertFalse(button(panel, "apply").isEnabled());
			uniform.setText("50");
			uniform.postActionEvent();
			assertTrue(button(panel, "apply").isEnabled());
			assertFalse(table(panel).isCellEditable(0, 2), "a uniform shortening is not typed per task");
			assertTrue(table(panel).isCellEditable(0, 4));

			// Cancelled after the confirmation, as an interrupted apply would be.
			panel.shorteningConfirmation = question -> { Thread.currentThread().interrupt(); return true; };
			button(panel, "apply").doClick();
			Thread.interrupted();
			assertEquals(CcpmLevelingPanel.text("stale"), summary(panel));
			assertEquals(dates, dates(project));
			assertNull(service.findBaseline(project));
			assertFalse(undo(project).canUndo());

			button(panel, "again").doClick();
			// The document changes while the confirmation is open.
			panel.shorteningConfirmation = question -> {
				project.getTaskList().getFirst().setName("Renamed");
				((NormalTask) project.getTaskList().getFirst()).setDuration(80 * HOUR);
				project.recalculate();
				undo(project).discardAllEdits();
				return true;
			};
			button(panel, "apply").doClick();
			assertEquals(CcpmLevelingPanel.text("stale"), summary(panel));
			assertEquals(List.of(80 * HOUR, 72 * HOUR), durations(project));
			assertNull(service.findBaseline(project));
			assertFalse(undo(project).canUndo());
			assertEquals(0, applied);

			button(panel, "again").doClick();
			project.setReadOnly(true);
			mode(panel).setSelectedIndex(2);
			assertFalse(button(panel, "apply").isEnabled());
			button(panel, "apply").doClick();
			assertEquals(List.of(80 * HOUR, 72 * HOUR), durations(project));
			project.setReadOnly(false);
		});
	}

	@Test
	void unsupportedPlansExplainThemselvesAndTheDueDateOfAnExistingBaselineIsCompared() throws Exception {
		var project = chain(6, 9);
		onEdt(() -> {
			var panel = panel(project);
			panel.preview();
			button(panel, "apply").doClick();
			var fixed = service.findBaseline(project);
			assertEquals(60 * HOUR, fixed.projectBufferMillis(), "7.5 days of buffer on the fixed 15");
			panel.preview();
			perTask(panel);
			table(panel).setValueAt("4d", 0, 2);
			// Promised: 15 days from Mon 2026-12-21 end Fri 01-08, then 7.5 buffer days end Wed 01-20 12:00.
			// Proposed: 13 days end Wed 01-06, plus 1 buffer day (half of the 2 taken out) Thu 01-07 17:00.
			// Between them: 8 (Fri 8) + 40 (11-15) + 16 (18, 19) + 4 (20) = 68 h = 8.5 days earlier.
			assertTrue(summary(panel).endsWith(java.text.MessageFormat.format(CcpmLevelingPanel.text("shorten.due"),
				dateTime("2027-01-20T12"), "−"
					+ CcpmShorteningTrial.format(project, 68 * HOUR, com.microproject.datatype.TimeUnit.DAYS))), summary(panel));

			var link = (com.microproject.model.dependency.Dependency)
				project.getTaskList().get(1).getPredecessorList().iterator().next();
			link.setLag(com.microproject.datatype.Duration.getInstance(0.5, com.microproject.datatype.TimeUnit.PERCENT));
			project.recalculate();
			button(panel, "again").doClick();
			assertEquals(CcpmLevelingPanel.text("shorten.unsupported"), summary(panel));
			assertFalse(button(panel, "apply").isEnabled());
		});
	}

	@Test
	void thePromisedDateIncludesTheFixedBufferAndAnUnchangedPlanHasNoDifference() throws Exception {
		var project = chain(6, 9);
		onEdt(() -> {
			var panel = panel(project);
			panel.shorteningConfirmation = question -> true;
			panel.preview();
			perTask(panel);
			table(panel).setValueAt("4d", 0, 2);
			button(panel, "apply").doClick();
			assertEquals(8 * HOUR, service.findBaseline(project).projectBufferMillis(), "half of the 2 days taken out");
			panel.preview();
			perTask(panel);
			// 4 + 9 = 13 days from Mon 2026-12-21 end Wed 01-06; the 1 buffer day ends Thu 01-07 17:00.
			assertTrue(summary(panel).endsWith(java.text.MessageFormat.format(CcpmLevelingPanel.text("shorten.due"),
				dateTime("2027-01-07T17"), CcpmLevelingPanel.text("none"))),
				summary(panel));
		});
	}

	@Test
	void englishJapaneseAndGermanHaveTheSameTexts() throws Exception {
		var base = bundle("");
		assertEquals(10, base.getProperty("headers").split("[|]").length);
		for (String suffix : new String[] { "_ja", "_de" }) {
			var translated = bundle(suffix);
			assertEquals(base.stringPropertyNames(), translated.stringPropertyNames(), suffix);
			assertEquals(10, translated.getProperty("headers").split("[|]").length, suffix);
			assertEquals(10, translated.getProperty("shorten.headers").split("[|]").length, suffix);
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

	/** A chain of finish-to-start tasks of the given lengths in days. */
	private Project chain(int... days) throws Exception {
		var project = project();
		NormalTask previous = null;
		for (int length : days) {
			var task = task(project, "Step " + length, length * 8L);
			if (previous != null)
				DependencyService.getInstance().newDependency(previous, task, DependencyType.FS, 0L, this);
			previous = task;
		}
		project.recalculate();
		undo(project).discardAllEdits();
		return project;
	}

	private static javax.swing.JComboBox<?> mode(Container panel) {
		return (javax.swing.JComboBox<?>) named(panel, "ccpm.leveling.shorten.mode");
	}

	private static void perTask(Container panel) {
		((AbstractButton) named(panel, "ccpm.leveling.shorten")).doClick();
		mode(panel).setSelectedIndex(2);
	}

	/** A schedule value, e.g. "2027-01-20T12", as the table shows it. */
	private static String dateTime(String hour) {
		return com.microproject.ui.util.ScheduleDateDisplay.tableDateTime(Instant.parse(hour + ":00:00Z").toEpochMilli());
	}

	private static String days(Project project, long days) {
		return CcpmShorteningTrial.format(project, days * 8 * HOUR, com.microproject.datatype.TimeUnit.DAYS);
	}

	private static List<Long> durations(Project project) {
		return project.getTaskList().stream()
			.map(task -> com.microproject.datatype.Duration.millis(((NormalTask) task).getDuration())).toList();
	}

	private CcpmLevelingPanel panel(Project project) {
		return new CcpmLevelingPanel(project, () -> true, () -> applied++, selected::add);
	}

	@Test
	void aShareOrShorteningWithTheOtherLocalesDecimalPointIsRefused() throws Exception {
		var previous = Locale.getDefault(Locale.Category.FORMAT);
		try {
			for (var entry : Map.of(Locale.GERMANY, "7.5", Locale.US, "7,5").entrySet()) {
				Locale.setDefault(Locale.Category.FORMAT, entry.getKey());
				onEdt(() -> {
					var section = new CcpmShorteningSection(() -> { }, () -> { });
					section.uniform.setText(entry.getValue());
					section.share.setText(entry.getValue());
					assertNull(section.uniformFraction(), entry.getKey() + " " + entry.getValue());
					assertNull(section.shareFraction(), entry.getKey() + " " + entry.getValue());
					String own = entry.getKey() == Locale.GERMANY ? "7,5" : "7.5";
					section.share.setText(own);
					assertEquals(0.075, section.shareFraction(), 1e-9, own);
				});
			}
		} finally {
			Locale.setDefault(Locale.Category.FORMAT, previous);
		}
	}

	@Test
	void durationsAreShownInEachTasksOwnUnit() throws Exception {
		var project = chain(6, 9);
		var first = (NormalTask) project.getTaskList().iterator().next();
		first.setDuration(com.microproject.datatype.Duration.setAsTimeUnit(6 * 8 * HOUR,
			com.microproject.datatype.TimeUnit.HOURS));
		onEdt(() -> {
			var panel = panel(project);
			panel.preview();
			perTask(panel);
			assertEquals(CcpmShorteningTrial.format(project, 6 * 8 * HOUR, com.microproject.datatype.TimeUnit.HOURS),
				table(panel).getValueAt(0, 1));
			assertEquals(days(project, 9), table(panel).getValueAt(1, 1));
		});
	}

	@Test
	void fixedWorkTasksSayWhyTheyAreNotShortened() throws Exception {
		var project = chain(6);
		var task = (NormalTask) project.getTaskList().iterator().next();
		AssignmentService.getInstance().newAssignment(task, project.getResourcePool().newResourceInstance(), 1.0, 0L, this);
		task.setSchedulingType(com.microproject.schedule.SchedulingType.Kind.FIXED_WORK);
		project.recalculate();
		onEdt(() -> {
			var panel = panel(project);
			panel.preview();
			perTask(panel);
			((AbstractButton) named(panel, "ccpm.leveling.changedOnly")).doClick();
			assertEquals(CcpmLevelingPanel.text("shorten.reason.FIXED_WORK"), table(panel).getValueAt(0, 5));
			assertFalse(table(panel).isCellEditable(0, 2));
		});
	}

	@Test
	void aClickThatCommitsAnEditedDurationShowsTheNewProposalInsteadOfApplyingIt() throws Exception {
		var project = chain(6, 9);
		var durations = durations(project);
		onEdt(() -> {
			var panel = panel(project);
			panel.preview();
			perTask(panel);
			var table = table(panel);
			table.setValueAt("4d", 0, 2);
			List<String> questions = new ArrayList<>();
			panel.shorteningConfirmation = question -> { questions.add(question); return true; };
			assertTrue(table.editCellAt(1, 2));
			((JTextComponent) table.getEditorComponent()).setText("6d");
			var apply = button(panel, "apply");
			apply.setSize(80, 24);
			mouse(apply, MouseEvent.MOUSE_PRESSED);
			// The press takes the focus from the editor, which commits it before the button is released.
			assertTrue(table.getCellEditor().stopCellEditing());
			mouse(apply, MouseEvent.MOUSE_RELEASED);
			assertEquals(List.of(), questions, "the proposal with 6d was never shown");
			assertEquals(0, applied);
			assertEquals(durations, durations(project));

			mouse(apply, MouseEvent.MOUSE_PRESSED);
			mouse(apply, MouseEvent.MOUSE_RELEASED);
			assertEquals(1, questions.size());
			assertEquals(1, applied);
		});
		assertEquals(List.of(4 * 8 * HOUR, 6 * 8 * HOUR), durations(project));
	}

	private static void mouse(AbstractButton button, int type) {
		button.dispatchEvent(new MouseEvent(button, type, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK,
			5, 5, 1, false, MouseEvent.BUTTON1));
	}

	@Test
	void anInvalidDurationMessageCarriesNoTaskNameThatLaterMaskingWouldMiss() throws Exception {
		var project = chain(6);
		onEdt(() -> {
			var panel = panel(project);
			panel.preview();
			perTask(panel);
			table(panel).setValueAt("abc", 0, 2);
			String name = project.getTaskList().iterator().next().getName();
			PrivacyDisplayMode.toggle(project);
			try {
				assertTrue(summary(panel).contains("abc"), summary(panel));
				assertFalse(summary(panel).contains(name), summary(panel));
			} finally {
				PrivacyDisplayMode.toggle(project);
			}
		});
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
