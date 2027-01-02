/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.TimeZone;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceLevelingService;
import com.microproject.model.resource.BookingType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.undo.DataFactoryUndoController;

@ResourceLock(Resources.TIME_ZONE)
class ResourceLevelingDialogBoxTest {
	@ParameterizedTest
	@ValueSource(strings = { "GMT", "Asia/Tokyo" })
	void previewKeepsBothStartColumnsOnTheProjectClock(String zone) throws Exception {
		var previous = TimeZone.getDefault();
		try {
			TimeZone.setDefault(TimeZone.getTimeZone(zone));
			var project = sharedResourceProject(4L * 8L * 3_600_000L);
			var model = new ResourceLevelingDialogBox.ChangeTableModel(project);
			var service = new CriticalChainService();
			var settings = new CriticalChainService.Settings();
			settings.setEnabled(true);
			for (boolean assignments : new boolean[] { true, false }) {
				settings.setLevelAssignments(assignments);
				var plan = service.preview(project, null, settings).levelingPlan();
				// Issue #2352: the only assignment's delay is stored on its task in both modes.
				assertEquals(1, plan.changes().size());
				assertEquals(0, plan.assignmentChanges().size());
				model.setPlan(plan);
				assertEquals(1, model.getRowCount());
				assertEquals(sheetTime("2026-12-21T08:00:00Z"), model.getValueAt(0, 1));
				assertEquals(sheetTime("2026-12-25T08:00:00Z"), model.getValueAt(0, 2));
				plan.assertCurrent();
				model.setPlan(null);
				assertEquals(0, model.getRowCount());
			}
			long late = Instant.parse("2026-12-21T17:00:00Z").toEpochMilli();
			assertEquals(sheetTime("2026-12-21T17:00:00Z"), ResourceLevelingDialogBox.ChangeTableModel.startText(late));
			var empty = service.preview(project, java.util.List.of(), settings).levelingPlan();
			assertFalse(empty.hasChanges());
			model.setPlan(empty);
			assertEquals(0, model.getRowCount());
		} finally {
			TimeZone.setDefault(previous);
		}
	}

	private static String sheetTime(String instant) {
		return com.microproject.ui.util.ScheduleDateDisplay.tableDateTime(Instant.parse(instant).toEpochMilli());
	}

	@ParameterizedTest
	@CsvSource({ "en-US,30min", "ja-JP,30分", "ar-SA,٣٠د" })
	@ResourceLock(Resources.LOCALE)
	void previewShowsADelayShorterThanAnHourAsWorkingTime(String tag, String expected) throws Exception {
		try (var ignored = LocaleOracleFixture.use(tag)) {
			var project = sharedResourceProject(30L * 60_000L);
			var model = new ResourceLevelingDialogBox.ChangeTableModel(project);
			var settings = new CriticalChainService.Settings();
			settings.setEnabled(true);
			// Day-by-day detection would push the second task to the next day instead.
			settings.setSensitivity(ResourceLevelingService.Sensitivity.MINUTE);
			model.setPlan(new CriticalChainService().preview(project, null, settings).levelingPlan());

			assertEquals(1, model.getRowCount());
			assertEquals("Second", model.getValueAt(0, 0));
			assertEquals(expected, model.getValueAt(0, 3));
		}
	}

	@ParameterizedTest
	@CsvSource({ "en-US,8h", "ja-JP,8時間", "ar-SA,٨س" })
	@ResourceLock(Resources.LOCALE)
	void previewListsATaskSplitAsOneRow(String tag, String expected) throws Exception {
		try (var ignored = LocaleOracleFixture.use(tag)) {
			var undo = new DataFactoryUndoController();
			var pool = ResourcePool.createRourcePool("split", undo);
			var project = Project.createProject(pool, undo);
			project.initialize(false, false);
			var resource = pool.newResourceInstance();
			resource.setName("Engineer");
			var longTask = scheduledTask(project, "Long task", 3L);
			var blocker = scheduledTask(project, "Priority work", 1L);
			blocker.setPriority(900);
			blocker.setStart(project.getEffectiveWorkCalendar().add(
				project.getStart(), CalendarOption.getInstance().getMillisPerDay(), false));
			AssignmentService.getInstance().newAssignment(longTask, resource, 1D, 0L, this);
			AssignmentService.getInstance().newAssignment(blocker, resource, 1D, 0L, this);
			var plan = new ResourceLevelingService().preview(project, java.util.List.of(resource),
				new ResourceLevelingService.Options(ResourceLevelingService.Order.PRIORITY_STANDARD, false, true,
					Long.MIN_VALUE, Long.MAX_VALUE, false, ResourceLevelingService.Sensitivity.DAY, false, false));
			assertEquals(1, plan.splits().size());

			var model = new ResourceLevelingDialogBox.ChangeTableModel(project);
			model.setPlan(plan);

			var rows = java.util.stream.IntStream.range(0, model.getRowCount())
				.filter(row -> "Long task".equals(model.getValueAt(row, 0))).boxed().toList();
			assertEquals(1, rows.size());
			int row = rows.getFirst();
			assertEquals(ResourceLevelingDialogBox.ChangeTableModel.startText(longTask.getStart()), model.getValueAt(row, 1));
			assertEquals(model.getValueAt(row, 1), model.getValueAt(row, 2));
			assertEquals(expected, model.getValueAt(row, 3));
			assertEquals("Engineer", model.getValueAt(row, 4));
			PrivacyDisplayMode.toggle(project);
			try {
				assertEquals(PrivacyDisplayMode.taskName(project, longTask), model.getValueAt(row, 0));
				assertEquals(PrivacyDisplayMode.resourceName(project, resource), model.getValueAt(row, 4));
			} finally {
				PrivacyDisplayMode.toggle(project);
			}
		}
	}

	@ParameterizedTest
	@CsvSource({ "en-US,2", "ja-JP,2", "ar-SA,٢", "ar-EG,٢" })
	@ResourceLock(Resources.LOCALE)
	void unresolvedPanelListsResourceTaskAndReasonAndHidesWhenEmpty(String formatLocale, String expectedNumeral) {
		// MessageFormat uses the FORMAT category. Keep the application's display/bundle locale unchanged.
		try (var ignored = LocaleOracleFixture.formatOnly(formatLocale)) {
			var project = sharedResourceProject(4L * 8L * 3_600_000L);
			for (var task : project.getTaskList()) task.setPriority(1000);
			var plan = new ResourceLevelingService().preview(project, null,
				new ResourceLevelingService.Options(ResourceLevelingService.Order.ID_ONLY, false, true,
					Long.MIN_VALUE, Long.MAX_VALUE, false, ResourceLevelingService.Sensitivity.DAY, false, false));
			// The two-task fixture produces the priority refusal and residual overallocation.
			assertEquals(2, plan.unresolved().size());
			var panel = new ResourceLevelingDialogBox.UnresolvedPanel(project);
			assertFalse(panel.isVisible());

			panel.setPlan(plan);

			assertTrue(panel.isVisible());
			assertEquals(plan.unresolved().size(), panel.model.getRowCount());
			var first = plan.unresolved().getFirst();
			assertEquals("Shared", panel.model.getValueAt(0, 0));
			assertEquals(first.task().getName(), panel.model.getValueAt(0, 1));
			PrivacyDisplayMode.toggle(project);
			try {
				assertEquals(PrivacyDisplayMode.resourceName(project, first.resource()), panel.model.getValueAt(0, 0));
				assertEquals(PrivacyDisplayMode.taskName(project, first.task()), panel.model.getValueAt(0, 1));
			} finally {
				PrivacyDisplayMode.toggle(project);
			}
			assertEquals(UsabilityStrings.conflictReason(first.reason()), panel.model.getValueAt(0, 2));
			// Check the single displayed numeric token, not ASCII containment (e.g. ٢ in Arabic).
			assertEquals(List.of(expectedNumeral), Pattern.compile("\\p{Nd}+")
				.matcher(panel.heading.getText()).results().map(MatchResult::group).toList());
			assertEquals(panel.heading.getText(), panel.table.getAccessibleContext().getAccessibleName());

			var complete = new ResourceLevelingService().preview(project, java.util.List.of(),
				new ResourceLevelingService.Options(ResourceLevelingService.Order.ID_ONLY, false,
					Long.MIN_VALUE, Long.MAX_VALUE));
			assertTrue(complete.unresolved().isEmpty());
			panel.setPlan(complete);
			assertFalse(panel.isVisible());
			panel.setPlan(plan);
			panel.setPlan(null);
			assertFalse(panel.isVisible());

			var model = new ResourceLevelingDialogBox.UnresolvedTableModel(project);
			model.setConflicts(java.util.List.of(new ResourceLevelingService.Conflict(null, null,
				ResourceLevelingService.ConflictReason.STILL_OVERALLOCATED)));
			assertEquals("\u2014", model.getValueAt(0, 0));
			assertEquals("\u2014", model.getValueAt(0, 1));
		}
	}

	@ParameterizedTest
	@CsvSource(delimiter = ';', quoteCharacter = '"', value = { "en-US;false;The task's constraint fixes its dates, so it is not moved.",
		"en-US;true;The task is manually scheduled, so it is not moved.",
		"ja-JP;false;制約で日付が固定されているため、タスクを動かしません。",
		"ja-JP;true;手動スケジュールのため、タスクを動かしません。" })
	@ResourceLock(Resources.LOCALE)
	void fixedTasksThatOverloadAResourceAreListedWithTheReason(String tag, boolean manual, String reason) throws Exception {
		try (var ignored = LocaleOracleFixture.use(tag)) {
			var project = sharedResourceProject(8L * 3_600_000L);
			for (var task : project.getTaskList()) {
				if (manual) task.setManuallyScheduled(true);
				else ((NormalTask) task).setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.MSO, project.getStart());
			}
			project.recalculate();
			var session = new ResourceLevelingDialogBox.ApplySession(project, new CriticalChainService());
			var plan = session.preview(null, settings(false)).levelingPlan();
			assertFalse(plan.hasChanges());
			var panel = new ResourceLevelingDialogBox.UnresolvedPanel(project);
			panel.setPlan(plan);
			assertTrue(panel.isVisible());
			assertEquals(2, panel.model.getRowCount());
			for (int row = 0; row < 2; row++) {
				assertEquals("Shared", panel.model.getValueAt(row, 0));
				assertEquals(row == 0 ? "First" : "Second", panel.model.getValueAt(row, 1));
				assertEquals(reason, panel.model.getValueAt(row, 2));
			}
		}
	}

	@ParameterizedTest
	@EnumSource(value = ResourceLevelingService.ConflictReason.class, names = { "FIXED_BY_CONSTRAINT", "MANUALLY_SCHEDULED" })
	void everyUsabilityBundleExplainsFixedTasks(ResourceLevelingService.ConflictReason reason) throws Exception {
		var folder = java.nio.file.Path.of(ResourceLevelingDialogBox.class.getResource("usability.properties").toURI()).getParent();
		try (var files = java.nio.file.Files.newDirectoryStream(folder, "usability*.properties")) {
			int bundles = 0;
			for (var file : files) {
				var bundle = new java.util.Properties();
				try (var reader = java.nio.file.Files.newBufferedReader(file)) {
					bundle.load(reader);
				}
				assertLabel(bundle, "leveling.conflict.", reason, file.getFileName().toString());
				bundles++;
			}
			assertTrue(bundles > 2);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "_ja" })
	void everyConflictReasonHasEnglishAndJapaneseText(String suffix) throws Exception {
		var bundle = new java.util.Properties();
		try (var reader = new java.io.InputStreamReader(ResourceLevelingDialogBox.class
				.getResourceAsStream("usability" + suffix + ".properties"), java.nio.charset.StandardCharsets.UTF_8)) {
			bundle.load(reader);
		}
		for (var reason : ResourceLevelingService.ConflictReason.values())
			assertLabel(bundle, "leveling.conflict.", reason, suffix);
		for (var value : ResourceLevelingService.Order.values()) assertLabel(bundle, "leveling.order.", value, suffix);
		for (var value : ResourceLevelingService.Sensitivity.values()) assertLabel(bundle, "leveling.sensitivity.", value, suffix);
	}

	private static void assertLabel(java.util.Properties bundle, String prefix, Enum<?> value, String suffix) {
		String key = prefix + value.name().toLowerCase(java.util.Locale.ROOT);
		assertTrue(bundle.containsKey(key), key + " in usability" + suffix);
		assertFalse(bundle.getProperty(key).isBlank(), key);
		assertFalse(bundle.getProperty(key).equals(value.name()), key);
	}

	@Test
	void comboItemsShowLabelsInsteadOfEnumNames() {
		assertNoEnumNames("leveling.order.", ResourceLevelingService.Order.values());
		assertNoEnumNames("leveling.sensitivity.", ResourceLevelingService.Sensitivity.values());
	}

	private static <E extends Enum<E>> void assertNoEnumNames(String prefix, E[] values) {
		var renderer = ResourceLevelingDialogBox.<E>enumRenderer(prefix);
		var list = new javax.swing.JList<>(values);
		for (E value : values) {
			var item = (javax.swing.JLabel) renderer.getListCellRendererComponent(list, value, 0, false, false);
			assertFalse(item.getText().equals(value.name()), item.getText());
			assertFalse(item.getText().startsWith(prefix), item.getText());
		}
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void applyResultReportsCountsAndSurvivesTheNextPreview(boolean criticalChain) {
		var project = sharedResourceProject(4L * 8L * 3_600_000L);
		var service = new CriticalChainService();
		var settings = settings(criticalChain);
		var session = new ResourceLevelingDialogBox.ApplySession(project, service);
		var plan = session.preview(null, settings).levelingPlan();
		assertFalse(session.result.isVisible());

		assertTrue(session.apply(plan, criticalChain, () -> true));
		service.preview(project, null, settings);

		assertTrue(session.result.isVisible());
		String text = session.result.getText();
		assertTrue(text.startsWith(java.text.MessageFormat.format(UsabilityStrings.text("leveling.applied"), 1, 0)), text);
		assertEquals(criticalChain, text.contains(UsabilityStrings.text("ccpm.applied.baseline")), text);
		if (criticalChain) {
			long buffer = service.findBaseline(project).projectBufferMillis();
			assertTrue(buffer > 0L);
			assertTrue(text.contains(UsabilityStrings.ccpmDuration(buffer)), text);
		}
		assertFalse(session.result.getAccessibleContext().getAccessibleName().isBlank());
		session.result.hideResult();
		assertFalse(session.result.isVisible());
	}

	@Test
	void aDisplayFailureAfterTheCommitIsReportedAsAppliedAndNotAsCancelled() {
		var project = sharedResourceProject(4L * 8L * 3_600_000L);
		var service = new CriticalChainService();
		var session = new ResourceLevelingDialogBox.ApplySession(project, service);
		var plan = session.preview(null, settings(true)).levelingPlan();
		project.addScheduleListener(event -> { throw new IllegalArgumentException("display"); });
		var logger = java.util.logging.Logger.getLogger(ResourceLevelingDialogBox.class.getName());
		var logged = new java.util.ArrayList<java.util.logging.LogRecord>();
		var handler = new java.util.logging.Handler() {
			@Override public void publish(java.util.logging.LogRecord entry) { logged.add(entry); }
			@Override public void flush() { }
			@Override public void close() { }
		};
		logger.addHandler(handler);
		try {
			assertTrue(session.apply(plan, true, () -> true));
		} finally {
			logger.removeHandler(handler);
		}
		assertTrue(session.result.isVisible());
		assertTrue(service.findBaseline(project) != null);
		assertEquals(1, logged.size());
	}

	@Test
	void applyResultNamesTheConflictsLeftAndOmitsAMissingBuffer() {
		var project = sharedResourceProject(4L * 8L * 3_600_000L);
		for (var task : project.getTaskList()) task.setPriority(1000);
		var plan = new CriticalChainService().preview(project, null, settings(false)).levelingPlan();
		assertFalse(plan.unresolved().isEmpty());

		String text = ResourceLevelingDialogBox.resultText(plan, 0L, true);

		assertTrue(text.contains(java.text.MessageFormat.format(UsabilityStrings.text("leveling.applied.unresolved"),
			plan.unresolved().size())), text);
		assertTrue(text.endsWith(UsabilityStrings.text("ccpm.applied.baseline")), text);
	}

	@Test
	void declinedOrFailedApplyShowsNoResult() {
		var project = sharedResourceProject(4L * 8L * 3_600_000L);
		var service = new CriticalChainService();
		var settings = settings(false);
		var session = new ResourceLevelingDialogBox.ApplySession(project, service);
		for (var task : project.getTaskList()) task.setPriority(1000);
		var incomplete = service.preview(project, null, settings).levelingPlan();
		assertFalse(incomplete.isComplete());
		session.result.showResult("earlier");
		assertFalse(session.apply(incomplete, false, () -> false));
		assertFalse(session.result.isVisible());

		org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
			() -> session.apply(incomplete, true, () -> true));
		assertFalse(session.result.isVisible());
	}

	@Test
	void previewMasksNamesForOnlyTheViewedDocumentEvenAfterRename() {
		var project = sharedResourceProject(4L * 8L * 3_600_000L);
		var other = sharedResourceProject(4L * 8L * 3_600_000L);
		var resource = project.getResourcePool().getResourceList().getFirst();
		var plan = new CriticalChainService().preview(project, null, settings(false)).levelingPlan();
		var changes = new ResourceLevelingDialogBox.ChangeTableModel(project);
		changes.setPlan(plan);
		var task = changes.taskAt(0);
		assertEquals("Shared", changes.getValueAt(0, 4));
		resource.setName("Renamed");
		var undo = project.getUndoController();
		undo.discardAllEdits();
		long revision = project.getMutationState().revision();
		boolean dirty = project.isDirty();
		long start = task.getStart();
		PrivacyDisplayMode.toggle(project);
		try {
			assertEquals(PrivacyDisplayMode.taskName(project, task), changes.getValueAt(0, 0));
			assertEquals(UsabilityStrings.text("common.resource"), changes.getValueAt(0, 4));
			var renderer = ResourceLevelingDialogBox.resourceRenderer(project);
			var label = (javax.swing.JLabel)renderer.getListCellRendererComponent(
				new javax.swing.JList<>(), resource, 0, true, true);
			assertEquals(PrivacyDisplayMode.resourceName(project, resource), label.getText());
			var unmasked = new ResourceLevelingDialogBox.ChangeTableModel(other);
			unmasked.setPlan(plan);
			assertEquals(task.getName(), unmasked.getValueAt(0, 0));
			assertEquals("Shared", unmasked.getValueAt(0, 4));
			assertEquals("Renamed", resource.getName());
		} finally {
			PrivacyDisplayMode.toggle(project);
		}
		assertEquals(task.getName(), changes.getValueAt(0, 0));
		assertEquals("Shared", changes.getValueAt(0, 4));
		assertEquals(revision, project.getMutationState().revision());
		assertEquals(dirty, project.isDirty());
		assertEquals(start, task.getStart());
		assertFalse(undo.canUndo());
	}

	@Test
	void staleOrdinaryLevelingPreservesBaselineUntilFreshAcceptance() {
		var project = sharedResourceProject(4L * 8L * 3_600_000L);
		var resource = (com.microproject.model.resource.ResourceImpl)project.getResourcePool().getResourceList().getFirst();
		var service = new CriticalChainService();
		var session = new ResourceLevelingDialogBox.ApplySession(project, service);
		resource.setMaximumUnits(2D);
		assertTrue(session.apply(session.preview(null, settings(true)).levelingPlan(), true, () -> true));
		var baseline = service.findBaseline(project);
		assertTrue(baseline != null);
		var saved = service.findSettings(project);
		resource.setMaximumUnits(1D);
		var shown = service.preview(project, null, settings(false)).levelingPlan();
		assertTrue(shown.hasChanges());
		resource.setMaximumUnits(0.25D);
		var undo = project.getUndoController();
		undo.discardAllEdits();
		var starts = project.getTaskList().stream().map(task -> task.getStart()).toList();
		long revision = project.getMutationState().revision();
		org.junit.jupiter.api.Assertions.assertThrows(ResourceLevelingService.StalePreviewException.class,
			() -> session.apply(shown, false, () -> true));
		assertSame(baseline, service.findBaseline(project));
		assertSame(saved, service.findSettings(project));
		assertFalse(undo.canUndo());
		assertFalse(session.result.isVisible());
		assertEquals(revision, project.getMutationState().revision());
		assertEquals(starts, project.getTaskList().stream().map(task -> task.getStart()).toList());

		resource.setMaximumUnits(1D);
		var fresh = service.preview(project, null, settings(false)).levelingPlan();
		var publishedWithBaseline = new java.util.concurrent.atomic.AtomicBoolean();
		var published = new java.util.concurrent.atomic.AtomicBoolean();
		project.addScheduleListener(event -> {
			published.set(true);
			if (service.findBaseline(project) != null) publishedWithBaseline.set(true);
		});
		assertTrue(session.apply(fresh, false, () -> true));
		assertTrue(published.get());
		assertFalse(publishedWithBaseline.get());
		assertNull(service.findBaseline(project));
		assertTrue(undo.canUndo());
		var change = fresh.changes().getFirst();
		assertEquals(change.projectedStart(), change.task().getStart());
		undo.undo();
		assertTrue(service.findBaseline(project) != null);
		assertEquals(starts, project.getTaskList().stream().map(task -> task.getStart()).toList());
		undo.redo();
		assertNull(service.findBaseline(project));
		assertEquals(change.projectedStart(), change.task().getStart());
	}

	@Test
	void ccpmApplyAfterADatedCapacityEditCannotSilentlyCalculateADifferentPlan() {
		var project = sharedResourceProject(4L * 8L * 3_600_000L);
		var service = new CriticalChainService();
		var settings = settings(true);
		var session = new ResourceLevelingDialogBox.ApplySession(project, service);
		var shown = session.preview(null, settings).levelingPlan();
		assertTrue(shown.hasChanges());
		// Simulates a shared-pool edit after preview (also possible inside partial-confirmation UI).
		var second = project.getTaskList().stream().filter(t -> "Second".equals(t.getName())).findFirst().orElseThrow();
		((com.microproject.model.assignment.Assignment)((NormalTask)second).getAssignments().iterator().next()).forceUnits(0.5D);
		org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, shown::assertCurrent);
		long rev = project.getMutationState().revision();
		long start = second.getStart();
		org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
			() -> session.apply(shown, true, () -> true));
		assertEquals(start, second.getStart());
		assertEquals(rev, project.getMutationState().revision());
		assertNull(service.findSettings(project));
		assertNull(service.findBaseline(project));
		assertFalse(session.result.isVisible());
	}

	@Test
	void proposalIsBoundToOneDocumentItsSettingsAndOneAcceptanceEvenWithoutLaborResources() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("empty", undo);
		pool.setLocal(true);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		var task = (NormalTask)project.createLocalTaskNode(null).getImpl();
		task.setName("Empty-pool task");
		var service = new CriticalChainService();
		var settings = settings(true);
		var shown = service.prepareProposal(project, java.util.List.of(), settings);
		var other = sharedResourceProject(4L * 8L * 3_600_000L);
		org.junit.jupiter.api.Assertions.assertThrows(CriticalChainService.StaleProposalException.class,
			() -> service.applyProposal(other, shown));
		assertNull(service.findBaseline(other));
		task.setPriority(700);
		org.junit.jupiter.api.Assertions.assertThrows(CriticalChainService.StaleProposalException.class,
			() -> service.applyProposal(project, shown));
		assertNull(service.findBaseline(project));
		var fresh = service.prepareProposal(project, null, settings);
		settings.setBufferFraction(0.12D);
		assertSame(fresh.analysis().levelingPlan(), service.applyProposal(project, fresh).levelingPlan());
		var baseline = service.findBaseline(project);
		assertTrue(baseline.allResources());
		assertEquals(0.5D, baseline.bufferFraction());
		org.junit.jupiter.api.Assertions.assertThrows(CriticalChainService.StaleProposalException.class,
			() -> service.applyProposal(project, fresh));
		assertSame(baseline, service.findBaseline(project));
	}

	@Test
	void changingAnAssignmentDuringPartialConfirmationDoesNotApplyOrCreateUndo() {
		var project = sharedResourceProject(4L * 8L * 3_600_000L);
		for (var task : project.getTaskList()) task.setPriority(1000);
		var service = new CriticalChainService();
		var session = new ResourceLevelingDialogBox.ApplySession(project, service);
		var plan = session.preview(null, settings(true)).levelingPlan();
		assertFalse(plan.isComplete());
		var undo = (DataFactoryUndoController)project.getUndoController();
		undo.discardAllEdits();
		org.junit.jupiter.api.Assertions.assertThrows(CriticalChainService.StaleProposalException.class,
			() -> session.apply(plan, true, () -> {
				var resource = project.getResourcePool().getResourceList().iterator().next();
				((com.microproject.model.resource.ResourceImpl) resource).setMaximumUnits(0.25D);
				return true;
			}));
		assertFalse(undo.canUndo());
		assertNull(service.findBaseline(project));
	}

	@ParameterizedTest
	@ValueSource(strings = { "disabled link", "inactive task", "manual task", "progress", "remaining duration" })
	void directEditsToUnassignedInputsInvalidateTheShownProposal(String change) throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("unassigned", undo);
		pool.setLocal(true);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		var a = (NormalTask)project.createLocalTaskNode(null).getImpl();
		var b = (NormalTask)project.createLocalTaskNode(null).getImpl();
		a.setName("A");
		b.setName("B");
		a.setDuration(8L * 3_600_000L);
		b.setDuration(8L * 3_600_000L);
		var link = com.microproject.model.dependency.DependencyService.getInstance().newDependency(a, b,
			com.microproject.model.dependency.DependencyType.FS, 0L, this);
		project.recalculate();
		var service = new CriticalChainService();
		var shown = service.prepareProposal(project, null, settings(true));
		long revision = project.getMutationState().revision();
		switch (change) {
			case "disabled link" -> {
				link.setDisabled(true);
				assertEquals(revision, project.getMutationState().revision(), "the raw link setter does not revise the document");
				shown.analysis().levelingPlan().assertCurrent(); // No assignments to watch in the leveling scope.
			}
			case "inactive task" -> a.setInactiveTask(true);
			case "manual task" -> a.setManuallyScheduled(true);
			case "progress" -> a.setPercentComplete(0.25D);
			case "remaining duration" -> a.setRemainingDuration(4L * 3_600_000L);
			default -> throw new AssertionError(change);
		}
		long editedRevision = project.getMutationState().revision();
		org.junit.jupiter.api.Assertions.assertThrows(CriticalChainService.StaleProposalException.class,
			() -> service.applyProposal(project, shown));
		assertEquals(editedRevision, project.getMutationState().revision());
		if (change.equals("disabled link")) {
			link.setDisabled(false);
			org.junit.jupiter.api.Assertions.assertThrows(CriticalChainService.StaleProposalException.class,
				() -> service.applyProposal(project, shown), "restoring input cannot resurrect a rejected proposal");
			org.junit.jupiter.api.Assertions.assertNotNull(service.applyProposal(project, service.prepareProposal(project, null, settings(true))));
		} else assertNull(service.findBaseline(project));
	}

	@Test
	void synchronouslyApplyingAndAcceptingAnUnchangedProposalHaveTheSameScheduleAndBuffer() {
		var direct = sharedResourceProject(4L * 8L * 3_600_000L);
		var shown = sharedResourceProject(4L * 8L * 3_600_000L);
		var service = new CriticalChainService();
		var options = settings(true);
		options.setBufferFraction(0.35D);
		var input = service.prepareProposal(shown, java.util.List.of(), options);
		var result = service.applyProposal(shown, input);
		var comparison = service.apply(direct, null, options);
		assertEquals(1, comparison.levelingPlan().affectedTasks().size());
		assertEquals(comparison.levelingPlan().affectedTasks().stream().map(com.microproject.model.task.Task::getName).toList(),
			result.levelingPlan().affectedTasks().stream().map(com.microproject.model.task.Task::getName).toList());
		assertEquals(comparison.projectBuffer(), result.projectBuffer());
		assertEquals(service.findBaseline(direct).projectFinishMillis(), service.findBaseline(shown).projectFinishMillis());
		assertEquals(service.findBaseline(direct).bufferFraction(), service.findBaseline(shown).bufferFraction());
		assertEquals(direct.getTaskList().stream().map(com.microproject.model.task.Task::getStart).toList(),
			shown.getTaskList().stream().map(com.microproject.model.task.Task::getStart).toList());
		assertEquals(direct.getTaskList().stream().map(com.microproject.model.task.Task::getEnd).toList(),
			shown.getTaskList().stream().map(com.microproject.model.task.Task::getEnd).toList());
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	void readOnlyPlanCanBePreviewedButCannotCreateOrClearTheBaseline(boolean hasConflict) {
		var project = sharedResourceProject(4L * 8L * 3_600_000L);
		var service = new CriticalChainService();
		if (!hasConflict)
			((com.microproject.model.resource.ResourceImpl)project.getResourcePool().getResourceList().getFirst()).setMaximumUnits(2D);
		var options = settings(true);
		var writableProposal = service.prepareProposal(project, null, options);
		assertEquals(hasConflict, writableProposal.analysis().levelingPlan().hasChanges());
		project.setReadOnly(true);
		var undo = (DataFactoryUndoController)project.getUndoController();
		undo.discardAllEdits();
		var proposal = service.prepareProposal(project, null, options);
		org.junit.jupiter.api.Assertions.assertThrows(CriticalChainService.ReadOnlyPlanException.class,
			() -> service.applyProposal(project, writableProposal));
		// Already-read-only projects yield no movable tasks; lack of moves must not permit baseline changes.
		assertFalse(proposal.analysis().levelingPlan().hasChanges());
		long rev = project.getMutationState().revision();
		var starts = project.getTaskList().stream().map(com.microproject.model.task.Task::getStart).toList();
		org.junit.jupiter.api.Assertions.assertThrows(CriticalChainService.ReadOnlyPlanException.class,
			() -> service.applyProposal(project, proposal));
		org.junit.jupiter.api.Assertions.assertThrows(CriticalChainService.ReadOnlyPlanException.class,
			() -> service.apply(project, null));
		assertNull(service.findSettings(project));
		assertNull(service.findBaseline(project));
		assertEquals(rev, project.getMutationState().revision()); assertFalse(undo.canUndo());
		assertEquals(starts, project.getTaskList().stream().map(com.microproject.model.task.Task::getStart).toList());
		project.setReadOnly(false);
		service.apply(project, null, options);
		var saved = service.findBaseline(project);
		undo.discardAllEdits();
		var session = new ResourceLevelingDialogBox.ApplySession(project, service);
		var confirm = ResourceLevelingDialogBox.clearConfirmation;
		try {
			ResourceLevelingDialogBox.clearConfirmation = parent -> { project.setReadOnly(true); return true; };
			assertFalse(session.clear(null), "read-only may change during confirmation");
			assertFalse(service.clearWithReport(project).cleared());
			assertSame(saved, service.findBaseline(project));
			assertFalse(undo.canUndo());
		} finally { ResourceLevelingDialogBox.clearConfirmation = confirm; }
	}

	@Test
	void summaryUidCollisionAfterAnEmptyPoolPreviewCannotCommitAPlan() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("duplicate", undo);
		pool.setLocal(true);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		var parent = project.createLocalTaskNode(null);
		var leaf = (NormalTask)project.createLocalTaskNode(parent).getImpl();
		var service = new CriticalChainService();
		var shown = service.prepareProposal(project, null, settings(true));
		undo.discardAllEdits();
		long revision = project.getMutationState().revision();
		((NormalTask)parent.getImpl()).setUniqueId(leaf.getUniqueId());
		assertEquals(revision, project.getMutationState().revision());
		org.junit.jupiter.api.Assertions.assertThrows(CriticalChainService.DuplicateTaskIdentityException.class,
			() -> service.prepareProposal(project, null, settings(true)));
		org.junit.jupiter.api.Assertions.assertThrows(CriticalChainService.DuplicateTaskIdentityException.class,
			() -> service.applyProposal(project, shown));
		assertNull(service.findBaseline(project));
		assertNull(service.findSettings(project));
		assertFalse(undo.canUndo());
		assertEquals(revision, project.getMutationState().revision());
	}

	@Test
	void modelOnlyFinishUsedByTheBaselineInvalidatesAnOutlinePreview() {
		var project = sharedResourceProject(4L * 8L * 3_600_000L);
		var hidden = new NormalTask(project);
		project.connectTask(hidden);
		hidden.setName("Model only");
		hidden.getCurrentSchedule().setStart(project.getStart());
		hidden.getCurrentSchedule().setEnd(project.getStart() + 10 * 86_400_000L);
		assertFalse(com.microproject.model.task.ProjectHierarchyQueries.outline(project).contains(hidden));
		var service = new CriticalChainService();
		var shown = service.prepareProposal(project, null, settings(true));
		long revision = project.getMutationState().revision();
		hidden.getCurrentSchedule().setEnd(hidden.getEnd() + 86_400_000L);
		assertEquals(revision, project.getMutationState().revision());
		org.junit.jupiter.api.Assertions.assertThrows(CriticalChainService.StaleProposalException.class,
			() -> service.applyProposal(project, shown));
		assertEquals(revision, project.getMutationState().revision());
		assertNull(service.findBaseline(project));
	}

	@Test
	void changedAggregateActualWorkCannotCommitDifferentResourceBufferThanWasShown() {
		var project = sharedResourceProject(4L * 8L * 3_600_000L);
		var resource = project.getResourcePool().getResourceList().getFirst();
		var assignment = (com.microproject.model.assignment.Assignment)resource.getAssignments().iterator().next();
		long total = com.microproject.datatype.Duration.millis(assignment.getWork(null));
		assignment.restoreImportedAggregateWork(new com.microproject.model.assignment.Assignment.ImportedAggregateWork(total,0L,total,0));
		var service = new CriticalChainService();
		var shown = service.prepareProposal(project, null, settings(true));
		long revision = project.getMutationState().revision();
		assertEquals(0L, shown.analysis().resourceBuffers().get(resource.getUniqueId()).consumedMillis());
		assignment.restoreImportedAggregateWork(new com.microproject.model.assignment.Assignment.ImportedAggregateWork(total,total/2,total-total/2,0));
		assertEquals(revision, project.getMutationState().revision());
		var current = service.prepareProposal(project, null, settings(true));
		assertTrue(current.analysis().resourceBuffers().get(resource.getUniqueId()).consumedMillis() > 0L);
		org.junit.jupiter.api.Assertions.assertThrows(CriticalChainService.StaleProposalException.class,
			() -> service.applyProposal(project, shown));
		assertNull(service.findSettings(project));
		assertNull(service.findBaseline(project));
	}

	@Test
	void aDisplayFailureAfterTheClearIsReportedAsCleared() {
		var project = sharedResourceProject(4L * 8L * 3_600_000L);
		var service = new CriticalChainService();
		var session = new ResourceLevelingDialogBox.ApplySession(project, service);
		assertTrue(session.apply(session.preview(null, settings(true)).levelingPlan(), true, () -> true));
		project.addScheduleListener(event -> { throw new IllegalArgumentException("display"); });
		var previous = ResourceLevelingDialogBox.clearConfirmation;
		try {
			ResourceLevelingDialogBox.clearConfirmation = parent -> true;
			assertTrue(session.clear(null));
		} finally {
			ResourceLevelingDialogBox.clearConfirmation = previous;
		}
		assertNull(service.findBaseline(project));
		assertFalse(session.result.isVisible());
	}

	@Test
	void clearingAsksFirstAndCancelKeepsTheBaselineAndDelays() {
		var project = sharedResourceProject(4L * 8L * 3_600_000L);
		var service = new CriticalChainService();
		var settings = settings(true);
		var session = new ResourceLevelingDialogBox.ApplySession(project, service);
		assertTrue(session.apply(session.preview(null, settings).levelingPlan(), true, () -> true));
		var starts = project.getTaskList().stream().map(com.microproject.model.task.Task::getStart).toList();
		var previous = ResourceLevelingDialogBox.clearConfirmation;
		try {
			ResourceLevelingDialogBox.clearConfirmation = parent -> false;
			assertFalse(session.clear(null));
			assertTrue(service.findBaseline(project) != null);
			assertEquals(starts, project.getTaskList().stream().map(com.microproject.model.task.Task::getStart).toList());
			assertTrue(session.result.isVisible());

			ResourceLevelingDialogBox.clearConfirmation = parent -> true;
			assertTrue(session.clear(null));
			assertNull(service.findBaseline(project));
			assertFalse(starts.equals(project.getTaskList().stream().map(com.microproject.model.task.Task::getStart).toList()));
			assertFalse(session.result.isVisible());
		} finally {
			ResourceLevelingDialogBox.clearConfirmation = previous;
		}
	}

	@Test
	void theResourceListStartsWithTheScopeSavedWithThePlan() {
		var project = sharedResourceProject(8L * 3_600_000L);
		var idle = project.getResourcePool().createScriptedResource();
		var pool = project.getResourcePool().getResourceList();
		var shared = pool.stream().filter(value -> "Shared".equals(value.getName())).findFirst().orElseThrow();

		var unsaved = ResourceLevelingDialogBox.ScopeSelection.of(pool, null);
		assertEquals(java.util.List.of(shared), unsaved.listed());
		assertEquals(1, unsaved.selected().length);
		assertEquals("", unsaved.note());

		// A saved resource without assignments stays listed and selected.
		var scoped = ResourceLevelingDialogBox.ScopeSelection.of(pool, baseline(false, idle.getUniqueId()));
		assertTrue(scoped.listed().contains(idle));
		assertEquals(1, scoped.selected().length);
		assertSame(idle, scoped.listed().get(scoped.selected()[0]));

		// A plan for every resource was applied with nothing selected.
		assertEquals(0, ResourceLevelingDialogBox.ScopeSelection.of(pool, baseline(true)).selected().length);

		var partly = ResourceLevelingDialogBox.ScopeSelection.of(pool, baseline(false, shared.getUniqueId(), -12345L));
		assertEquals(1, partly.selected().length);
		assertEquals(java.text.MessageFormat.format(UsabilityStrings.text("leveling.scopeDeleted"), 1), partly.note());
		var none = ResourceLevelingDialogBox.ScopeSelection.of(pool, baseline(false, -12345L));
		assertEquals(0, none.selected().length);
		assertEquals(UsabilityStrings.text("leveling.scopeAllDeleted"), none.note());
	}

	private static CriticalChainService.Baseline baseline(boolean allResources, Long... ids) {
		return new CriticalChainService.Baseline(0L, 0L, 0.5D, java.util.List.of(), java.util.Map.of(), java.util.Map.of(),
			allResources, java.util.List.of(ids));
	}

	@Test
	void zeroCapacityWarningsStayVisibleWithoutApplyingThePlan() {
		var p = sharedResourceProject(4L * 8L * 3_600_000L);
		var r = (com.microproject.model.resource.ResourceImpl)p.getResourcePool().getResourceList().getFirst();
		r.setMaximumUnits(0D);
		var service = new CriticalChainService();
		var starts=p.getTaskList().stream().map(t -> t.getStart()).toList();
		var plan = service.preview(p,null,settings(true)).levelingPlan();
		var panel = new ResourceLevelingDialogBox.UnresolvedPanel(p);
		panel.setPlan(plan);
		assertTrue(panel.isVisible()); assertEquals(2,panel.model.getRowCount());
		for (int i=0;i<2;i++) {
			assertSame(r,panel.model.conflictAt(i).resource());
			assertEquals(UsabilityStrings.conflictReason(ResourceLevelingService.ConflictReason.NO_LATER_CAPACITY),
				panel.model.getValueAt(i,2));
		}
		assertFalse(plan.isComplete());
		assertEquals(starts,p.getTaskList().stream().map(t -> t.getStart()).toList());
		assertNull(service.findBaseline(p));
	}

	private static CriticalChainService.Settings settings(boolean criticalChain) {
		var settings = new CriticalChainService.Settings();
		settings.setEnabled(criticalChain);
		return settings;
	}

	/** "First" (priority 900) and a one-day "Second" compete for one resource from the same start. */
	private Project sharedResourceProject(long firstDuration) {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("preview", undo);
		pool.setLocal(true);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		long start = Instant.parse("2026-12-21T08:00:00Z").toEpochMilli();
		project.setStartDate(start);
		var resource = pool.newResourceInstance();
		resource.setName("Shared");
		resource.setBookingTypeKind(BookingType.Kind.COMMITTED);
		for (String name : new String[] { "First", "Second" }) {
			var task = (NormalTask)project.createLocalTaskNode(null).getImpl();
			task.setName(name);
			task.getCurrentSchedule().setStart(start);
			task.setDuration("First".equals(name) ? firstDuration : 8L * 3_600_000L);
			if ("First".equals(name)) task.setPriority(900);
			AssignmentService.getInstance().newAssignment(task, resource, 1.0, 0L, this);
		}
		project.recalculate();
		return project;
	}

	private static NormalTask scheduledTask(Project project, String name, long days) {
		var task = new NormalTask(project);
		task.setName(name);
		task.setManuallyScheduled(false);
		project.connectTask(task);
		project.getSchedulingAlgorithm().addObject(task);
		task.getCurrentSchedule().setStart(project.getStart());
		task.setDuration(days * CalendarOption.getInstance().getMillisPerDay());
		return task;
	}

	@Test
	void inputSummaryReadsLocalTaskActualsWithoutCreatingCcpmState() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("actuals", undo);
		pool.setLocal(true);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		var done = (NormalTask) project.createLocalTaskNode(null).getImpl();
		project.createLocalTaskNode(null);
		long finish = Instant.parse("2026-12-21T17:00:00Z").toEpochMilli();
		// A new task starts at the current date; pin it so the fixed actual finish is never
		// before the start (the setter would clamp it to the start, making the test date-dependent).
		done.getCurrentSchedule().setStart(Instant.parse("2026-12-21T08:00:00Z").toEpochMilli());
		done.setActualFinish(finish);
		assertEquals(finish, done.getActualFinish());
		var service = new CriticalChainService();
		assertEquals(java.text.MessageFormat.format(UsabilityStrings.text("ccpm.planInputs"),
			1, 1, "2026-12-21", UsabilityStrings.text("ccpm.planNoDate")),
			ResourceLevelingDialogBox.projectInputsText(project, service.findBaseline(project)));
		assertNull(service.findSettings(project));
		assertNull(service.findBaseline(project));
	}

	@Test
	void emptyResourceSelectionUsesTheSameAllResourceScopeForPreviewAndApply() {
		// #2344: Preview and Apply both read the list through resourceScope, so an
		// empty selection can never mean "no resources" for Apply alone.
		assertNull(ResourceLevelingDialogBox.resourceScope(java.util.List.of()));
		assertNull(ResourceLevelingDialogBox.resourceScope(null));
		java.util.List<com.microproject.model.resource.Resource> explicit = java.util.List.of(
			ResourcePool.createRourcePool("scope", new DataFactoryUndoController()).newResourceInstance());
		assertSame(explicit, ResourceLevelingDialogBox.resourceScope(explicit));
	}
}
