/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.exchange;

import com.microproject.persistence.PodFormatIdentifiers;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.microproject.view.configuration.GanttBarFormatOverrides;
import com.microproject.view.configuration.GanttBarFormatOverrides.BarFormat;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.costing.ExpenseType;
import com.microproject.model.costing.EarnedValueMethodType;
import com.microproject.model.costing.EarnedValueCalculator;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectStatus;
import com.microproject.model.task.ProjectType;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Task;
import com.microproject.model.task.RollupSpan;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.resource.ResourcePool;
import com.microproject.view.network.PertManualPositions;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.persistence.data.ProjectData;
import com.microproject.exchange.serialize.Serializer;

public class PodRoundTripTest {
	@Test
	void manualPertDocumentStateDoesNotChangeSerializedPodBytes() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("pert-pod-wire-contract", undo), undo);
		project.initialize(false, false);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("POD wire contract task");
		serializePodDocument(project); // Serializer initializes derived distribution state on its first pass.
		byte[] baseline = serializePodDocument(project);
		PertManualPositions positions = project.getOrCreateTransientDocumentState(
			PertManualPositions.class, PertManualPositions::new);
		positions.putPosition(task.getUniqueId(), new PertManualPositions.Position(777, 333));
		assertArrayEquals(baseline, serializePodDocument(project),
			"transient PERT view state must not change the legacy POD object stream");
	}

	@Test
	void manualPertDocumentStateDoesNotChangeFullPodFileAfterFixtureMigration() throws Exception {
		Project project = load(findSample("June_1_sample.pod"));
		File output = File.createTempFile("pert-pod-file-stability", ".pod");
		output.deleteOnExit();
		savePodFile(project, output); // Migrate the fixed legacy fixture and initialize derived distributions.
		File migratedFixture = File.createTempFile("pert-pod-migrated-fixture", ".pod");
		migratedFixture.deleteOnExit();
		Project baselineProject = load(output);
		Project stateProject = load(output);
		savePodFile(baselineProject, migratedFixture);
		byte[] baseline = readAll(migratedFixture);
		Task task = firstTask(stateProject);
		PertManualPositions positions = stateProject.getOrCreateTransientDocumentState(
			PertManualPositions.class, PertManualPositions::new);
		positions.putPosition(task.getUniqueId(), new PertManualPositions.Position(777, 333));
		savePodFile(stateProject, output);
		byte[] withPertState = readAll(output);
		byte[] separator = com.microproject.persistence.PodFormatIdentifiers.EMBEDDED_XML_SEPARATOR
			.getBytes(java.nio.charset.StandardCharsets.UTF_8);
		int baselineSerializedEnd = indexOf(baseline, separator);
		int pertSerializedEnd = indexOf(withPertState, separator);
		assertTrue(baselineSerializedEnd >= 0 && pertSerializedEnd >= 0, "both files must contain the embedded MSPDI separator");
		assertArrayEquals(java.util.Arrays.copyOfRange(baseline, 0, baselineSerializedEnd),
			java.util.Arrays.copyOfRange(withPertState, 0, pertSerializedEnd),
			"adding transient PERT state must not change the POD Java object stream");
		assertArrayEquals(maskCurrentDate(java.util.Arrays.copyOfRange(baseline, baselineSerializedEnd, baseline.length)),
			maskCurrentDate(java.util.Arrays.copyOfRange(withPertState, pertSerializedEnd, withPertState.length)),
			"adding transient PERT state must not change the embedded MSPDI payload");
	}

	@Test
	void frozenPodMaterialRateWithLegacyOvertimeCanBeExplicitlyClearedAndMigrated() throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("legacy rates", undo);
		pool.setLocal(true);
		Project source = Project.createProject(pool, undo);
		source.initialize(false, false);
		source.setMaster(true);
		Resource resource = pool.createScriptedResource();
		resource.setName("Legacy material");
		resource.setResourceTypeKind(ResourceType.Kind.MATERIAL);
		resource.setStandardRate(new Rate(9.75D, TimeUnit.NON_TEMPORAL));
		var dated = (com.microproject.model.costing.CostRate) resource.getCostRateTable(4).getList().getFirst();
		dated.setStandardRate(new Rate(17.25D, TimeUnit.NON_TEMPORAL));
		// Deliberately construct raw values that the frozen POD format historically accepted.
		// No product write path is added; this fixture uses the existing test serializer.
		resource.getStandardRate().setValue(2D / 3_600_000D);
		resource.getStandardRate().setTimeUnit(TimeUnit.HOURS);
		resource.getOvertimeRate().setValue(5D);
		dated.getOvertimeRate().setValue(7D / 3_600_000D);
		dated.getOvertimeRate().setTimeUnit(TimeUnit.HOURS);
		File legacy = Files.createTempFile("legacy-material-rate-", ".pod").toFile();
		try {
			savePodFile(source, legacy);
			byte[] original = Files.readAllBytes(legacy.toPath());
			Project project = load(legacy);
			Resource restored = ResourcePool.findResourceByName("Legacy material", project.getResourcePool());
			assertNotNull(restored);
			var restoredRow = (com.microproject.model.costing.CostRate) restored.getCostRateTable(4).getList().getFirst();
			assertEquals(new Rate(2D / 3_600_000D, TimeUnit.HOURS), restored.getStandardRate());
			assertEquals(new Rate(5D, TimeUnit.NON_TEMPORAL), restored.getOvertimeRate());
			assertEquals(new Rate(7D / 3_600_000D, TimeUnit.HOURS), restoredRow.getOvertimeRate());
			assertThrows(IllegalArgumentException.class, () -> restored.setResourceTypeKind(ResourceType.Kind.WORK));
			assertEquals(ResourceType.Kind.MATERIAL, restored.getResourceTypeKind());
			assertEquals(new Rate(5D, TimeUnit.NON_TEMPORAL), restored.getOvertimeRate());
			var overtime = com.microproject.configuration.Configuration.getFieldFromId("Field.overtimeRate");
			var standard = com.microproject.configuration.Configuration.getFieldFromId("Field.standardRate");
			assertFalse(overtime.isHidden(restored, null));
			assertFalse(overtime.isReadOnly(restored, null));
			assertFalse(overtime.isHidden(restoredRow, null));
			assertFalse(overtime.isReadOnly(restoredRow, null));
			assertTrue(standard.getText(restored, null).contains("/"));
			assertThrows(com.microproject.field.FieldParseException.class, () -> overtime.setText(restored, "6", null));
			assertThrows(com.microproject.field.FieldParseException.class, () -> overtime.setText(restoredRow, "8", null));
			assertEquals(new Rate(5D, TimeUnit.NON_TEMPORAL), restored.getOvertimeRate());
			assertEquals(new Rate(7D / 3_600_000D, TimeUnit.HOURS), restoredRow.getOvertimeRate());
			// Exercise the actual resource outline + cost-table model (the latter has no
			// local Undo controller), not a direct setter that cannot post an edit.
			var ownerPool = project.getResourcePool();
			ownerPool.addProject(project);
			project.setFileName(legacy.getAbsolutePath());
			var sharerUndo = new DataFactoryUndoController();
			var sharer = Project.createProject(ResourcePool.createRourcePool("legacy sharer", sharerUndo), sharerUndo);
			sharer.initialize(false, false);
			com.microproject.model.resource.SharedResourcePoolService.getInstance().share(sharer, project,
				com.microproject.model.resource.SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
			var history = project.getUndoController();
			org.junit.jupiter.api.Assertions.assertSame(history, ownerPool.getUndoController());
			var resourceModel = ownerPool.getResourceOutline();
			resourceModel.setUndoController(history);
			var resourceNode = resourceModel.search(restored);
			assertNotNull(resourceNode);
			var rowModel = com.microproject.node.model.NodeModelFactory.getInstance().createNodeModelFromCollection(
				restored.getCostRateTable(4).getList(), restored.getCostRateTable(4));
			var rowNode = rowModel.search(restoredRow);
			assertNotNull(rowNode);
			assertTrue(rowModel.getUndoController() == null);
			project.markSaved(); sharer.markSaved(); history.clear();
			long revision = project.getMutationState().revision(), sharerRevision = sharer.getMutationState().revision();
			resourceModel.setFieldValue(overtime, resourceNode, this, new Rate(0D, TimeUnit.NON_TEMPORAL),
				null, NodeModel.NORMAL);
			assertTrue(overtime.isReadOnly(restored, null));
			assertTrue(overtime.isHidden(restored, null));
			assertTrue(history.canUndo());
			history.undo();
			assertEquals(new Rate(5D, TimeUnit.NON_TEMPORAL), restored.getOvertimeRate());
			assertFalse(overtime.isReadOnly(restored, null));
			assertTrue(history.canRedo());
			history.redo();
			assertEquals(new Rate(0D, TimeUnit.NON_TEMPORAL), restored.getOvertimeRate());
			assertTrue(project.isDirty() || project.isGroupDirty());
			assertTrue(sharer.isDirty() || sharer.isGroupDirty());
			assertTrue(project.getMutationState().revision() > revision);
			assertTrue(sharer.getMutationState().revision() > sharerRevision);
			// A hostile out-of-band raw mutation cannot move the history cursor.
			var step = history.nextEdit(true);
			long changedRevision = project.getMutationState().revision();
			restored.getOvertimeRate().setValue(1D);
			history.undo();
			assertEquals(1D, restored.getOvertimeRate().getValue());
			org.junit.jupiter.api.Assertions.assertSame(step, history.nextEdit(true));
			assertEquals(changedRevision, project.getMutationState().revision());
			restored.getOvertimeRate().setValue(0D);
			history.undo();
			assertEquals(new Rate(5D, TimeUnit.NON_TEMPORAL), restored.getOvertimeRate());
			assertFalse(overtime.isReadOnly(restored, null));
			assertFalse(overtime.isHidden(restored, null));
			assertTrue(history.canRedo());
			history.redo();
			assertEquals(new Rate(0D, TimeUnit.NON_TEMPORAL), restored.getOvertimeRate());
			assertTrue(overtime.isReadOnly(restored, null));

			rowModel.setFieldValue(overtime, rowNode, this, new Rate(0D, TimeUnit.NON_TEMPORAL),
				null, NodeModel.NORMAL);
			assertTrue(overtime.isReadOnly(restoredRow, null));
			assertTrue(overtime.isHidden(restoredRow, null));
			history.undo();
			assertEquals(new Rate(7D / 3_600_000D, TimeUnit.HOURS), restoredRow.getOvertimeRate());
			assertFalse(overtime.isReadOnly(restoredRow, null));
			assertFalse(overtime.isHidden(restoredRow, null));
			history.redo();
			assertEquals(new Rate(0D, TimeUnit.NON_TEMPORAL), restoredRow.getOvertimeRate());
			assertTrue(overtime.isReadOnly(restoredRow, null));

			resourceModel.setFieldValue(standard, resourceNode, this, new Rate(9.75D, TimeUnit.NON_TEMPORAL),
				null, NodeModel.NORMAL);
			assertEquals(new Rate(9.75D, TimeUnit.NON_TEMPORAL), restored.getStandardRate());
			history.undo();
			assertEquals(new Rate(2D / 3_600_000D, TimeUnit.HOURS), restored.getStandardRate());
			history.redo();
			assertEquals(new Rate(9.75D, TimeUnit.NON_TEMPORAL), restored.getStandardRate());
			assertEquals(new Rate(17.25D, TimeUnit.NON_TEMPORAL), restoredRow.getStandardRate());
			var mpo = new ByteArrayOutputStream();
			assertTrue(new MpoFileImporter().saveProject(project, mpo));
			var reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			Project migrated = reader.loadProject(new ByteArrayInputStream(mpo.toByteArray()));
			Resource fixed = ResourcePool.findResourceByName("Legacy material", migrated.getResourcePool());
			assertNotNull(fixed);
			assertEquals(restored.getStandardRate(), fixed.getStandardRate());
			assertEquals(new Rate(0D, TimeUnit.NON_TEMPORAL), fixed.getOvertimeRate());
			var fixedRow = (com.microproject.model.costing.CostRate) fixed.getCostRateTable(4).getList().getFirst();
			assertEquals(restoredRow.getStandardRate(), fixedRow.getStandardRate());
			assertEquals(new Rate(0D, TimeUnit.NON_TEMPORAL), fixedRow.getOvertimeRate());
			var target = Files.createTempFile("repaired-material-", ".mpo");
			try {
				Files.write(target, mpo.toByteArray());
				byte[] valid = Files.readAllBytes(target);
				history.undo();
				assertEquals(new Rate(2D / 3_600_000D, TimeUnit.HOURS), restored.getStandardRate());
				var writer = new MpoFileImporter(); writer.setProject(project); writer.setFileName(target.toString());
				assertThrows(Exception.class, writer::exportFile);
				assertArrayEquals(valid, Files.readAllBytes(target));
				history.redo();
				assertEquals(new Rate(9.75D, TimeUnit.NON_TEMPORAL), restored.getStandardRate());
			} finally { Files.deleteIfExists(target); }
			assertArrayEquals(original, Files.readAllBytes(legacy.toPath()), "the original frozen file is never rewritten");
		} finally {
			Files.deleteIfExists(legacy.toPath());
		}
	}

	private static void savePodFile(Project project, File target) throws Exception {
		LocalFileImporter exporter = new LocalFileImporter();
		exporter.setFileName(target.getAbsolutePath());
		exporter.setProject(project);
		exporter.exportFile();
	}

	@Test
	void currentDateMaskIgnoresOnlyTheSaveTimestamp() {
		byte[] first = "<A>1</A><CurrentDate>2026-11-26T22:46:27</CurrentDate><B>2</B>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
		byte[] laterSave = "<A>1</A><CurrentDate>2026-11-26T22:46:28</CurrentDate><B>2</B>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
		byte[] otherChange = "<A>1</A><CurrentDate>2026-11-26T22:46:27</CurrentDate><B>3</B>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
		assertArrayEquals(maskCurrentDate(first), maskCurrentDate(laterSave));
		assertTrue(!java.util.Arrays.equals(maskCurrentDate(first), maskCurrentDate(otherChange)),
			"a change outside <CurrentDate> must still be detected");
	}

	/**
	 * MSPDI writes {@code <CurrentDate>} from the save time, to the second. Two saves of the same
	 * project can therefore differ only in that value; every other byte is still compared.
	 */
	private static byte[] maskCurrentDate(byte[] mspdi) {
		String text = new String(mspdi, java.nio.charset.StandardCharsets.ISO_8859_1);
		java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("<CurrentDate>[^<]*</CurrentDate>").matcher(text);
		assertTrue(matcher.find(), "the MSPDI payload must contain one <CurrentDate> element");
		String masked = text.substring(0, matcher.start()) + "<CurrentDate>masked</CurrentDate>" + text.substring(matcher.end());
		assertTrue(!matcher.find(), "the MSPDI payload must contain only one <CurrentDate> element");
		return masked.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
	}

	private static int indexOf(byte[] bytes, byte[] target) {
		outer: for (int start = 0; start <= bytes.length - target.length; start++) {
			for (int offset = 0; offset < target.length; offset++)
				if (bytes[start + offset] != target[offset]) continue outer;
			return start;
		}
		return -1;
	}

	private static byte[] serializePodDocument(Project project) throws Exception {
		var documentData = new com.microproject.persistence.data.DataUtil().serializeDocument(project);
		documentData.setMaster(true);
		documentData.setLocal(true);
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
			output.writeObject(LocalFileImporter.VERSION);
			output.writeObject(documentData);
		}
		return bytes.toByteArray();
	}
	@Test
	public void earnedValueMetricsSurviveNativeMpoRoundTrip() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("earned-value-mpo", undo), undo);
		project.initialize(false, false);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Earned value MPO task");
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		task.setDuration(10L * day);
		Resource resource = project.getResourcePool().newResourceInstance();
		resource.setStandardRate(new Rate(60.0D, TimeUnit.HOURS));
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, 1.0D, 0L, this);
		assignment.setWork(10L * day, null);
		project.saveCurrentToSnapshot(Snapshottable.BASELINE, true, null);
		assignment.setWork(20L * day, null);
		assignment.setActualWork(5L * day, null);
		long earlyStatusDate = task.getStart() + 3L * day;
		project.setStatusDate(earlyStatusDate);
		earlyStatusDate = project.getStatusDate();
		double[] earlyMetrics = earnedValueMetrics(project);
		project.setStatusDate(task.getEnd());
		double[] taskEndMetrics = earnedValueMetrics(project);
		assertTrue(earlyMetrics[0] > 0.0D && earlyMetrics[0] < taskEndMetrics[0],
			"BCWS must accumulate as the status date advances: early=" + earlyMetrics[0]
			+ ", taskEnd=" + taskEndMetrics[0] + ", earlyDate=" + earlyStatusDate + ", taskStart="
			+ task.getStart() + ", taskEndDate=" + task.getEnd());
		assertTrue(earlyMetrics[1] > 0.0D && earlyMetrics[1] <= taskEndMetrics[1],
			"BCWP must not decrease as the status date advances");
		assertTrue(earlyMetrics[2] > 0.0D && earlyMetrics[2] <= taskEndMetrics[2],
			"ACWP must not decrease as the status date advances");
		project.setStatusDate(earlyStatusDate);
		long expectedStatusDate = project.getStatusDate();
		double[] expectedMetrics = earnedValueMetrics(project);
		assertTrue(expectedMetrics[0] > 0.0D);
		assertTrue(expectedMetrics[1] > 0.0D);
		assertTrue(expectedMetrics[2] > 0.0D);
		assertTrue(expectedMetrics[0] != expectedMetrics[1]);
		assertTrue(expectedMetrics[1] != expectedMetrics[2]);

		ByteArrayOutputStream archive = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, archive));
		Project reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(archive.toByteArray()));
		assertTrue(reopened.isStatusDateSet());
		assertEquals(expectedStatusDate, reopened.getStatusDate());
		double[] restoredMetrics = earnedValueMetrics(reopened);
		for (int index = 0; index < expectedMetrics.length; index++)
			assertEquals(expectedMetrics[index], restoredMetrics[index], 0.001D);
	}

	private static double[] earnedValueMetrics(Project project) {
		EarnedValueCalculator calculator = EarnedValueCalculator.getInstance();
		return new double[] { calculator.bcws(project), calculator.bcwp(project), calculator.acwp(project),
			calculator.cv(project), calculator.sv(project), calculator.cpi(project), calculator.spi(project) };
	}

	@Test
	public void typedProjectChoicesSurviveNativePodRoundTrip() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("typed-project-choices", undo), undo);
		project.initialize(false, false);
		project.setProjectTypeKind(ProjectType.Kind.IT);
		project.setProjectStatusKind(ProjectStatus.Kind.ON_HOLD);
		project.setExpenseKind(ExpenseType.Kind.DIRECT);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Typed earned value task");
		task.setEarnedValueMethodKind(EarnedValueMethodType.Kind.PHYSICAL_PERCENT_COMPLETE);

		File saved = Files.createTempFile("typed-project-choices-", ".pod").toFile();
		try {
			LocalFileImporter exporter = new LocalFileImporter();
			exporter.setFileName(saved.getAbsolutePath());
			exporter.setProject(project);
			exporter.exportFile();
			Project reopened = load(saved);
			assertEquals(ProjectType.Kind.IT, reopened.getProjectTypeKind());
			assertEquals(ProjectStatus.Kind.ON_HOLD, reopened.getProjectStatusKind());
			assertEquals(ExpenseType.Kind.DIRECT, reopened.getExpenseKind());
			assertEquals(EarnedValueMethodType.Kind.PHYSICAL_PERCENT_COMPLETE,
				((NormalTask) taskNamed(reopened, "Typed earned value task")).getEarnedValueMethodKind());
		} finally {
			Files.deleteIfExists(saved.toPath());
		}
	}

	@Test
	public void emptyProjectWithDatedWorkWeekRoundTripsAsNativePod() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("empty-work-week", undo), undo);
		project.initialize(false, false);
		com.microproject.model.calendar.WorkingCalendar calendar =
			com.microproject.model.calendar.WorkingCalendar.getStandardBasedInstance();
		calendar.setName("Empty project work week");
		long start = com.microproject.util.DateTime.calendarInstance(2026, java.util.Calendar.SEPTEMBER, 21)
			.getTimeInMillis();
		com.microproject.model.calendar.WorkWeek week = new com.microproject.model.calendar.WorkWeek();
		week.setWeekDay(java.util.Calendar.MONDAY - 1, com.microproject.model.calendar.WorkDay.getNonWorkingDay());
		calendar.addOrReplaceWorkWeekPeriod(new com.microproject.model.calendar.WorkWeekPeriod("Shutdown week", start,
			start + 6L * 24L * 60L * 60L * 1000L, week));
		project.setWorkCalendar(calendar);

		File saved = Files.createTempFile("empty-work-week-", ".pod").toFile();
		try {
			LocalFileImporter exporter = new LocalFileImporter();
			exporter.setFileName(saved.getAbsolutePath());
			exporter.setProject(project);
			exporter.exportFile();
			assertTrue(saved.length() > 0, "native POD payload must be written without MSPDI task-date bounds");
			Project reopened = load(saved);
			assertEquals("Shutdown week", ((com.microproject.model.calendar.WorkingCalendar) reopened.getWorkCalendar())
				.getWorkWeekPeriods().getFirst().getName());
		} finally {
			Files.deleteIfExists(saved.toPath());
		}
	}

	@Test
	public void recurringCalendarExceptionRuleSurvivesNativePodWithoutFlattening() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("recurring-calendar-exception", undo), undo);
		project.initialize(false, false);
		var calendar = com.microproject.model.calendar.WorkingCalendar.getStandardBasedInstance();
		calendar.setName("Recurring exception calendar");
		long start = com.microproject.util.DateTime.calendarInstance(2024, java.util.Calendar.JANUARY, 1)
			.getTimeInMillis();
		var nonworking = new com.microproject.model.calendar.WorkDay(start, start, "Annual shutdown");
		nonworking.setWorkingHours(new com.microproject.model.calendar.WorkingHours());
		var recurrence = com.microproject.model.calendar.CalendarRecurrence.yearly(start, 1, false,
			java.util.Calendar.JANUARY + 1, 1, 1, 1,
			com.microproject.model.calendar.CalendarRecurrence.EndMode.AFTER_OCCURRENCES, 0, 3);
		calendar.addOrReplaceRecurringException(
			new com.microproject.model.calendar.RecurringCalendarException(nonworking, recurrence));
		project.setWorkCalendar(calendar);

		File saved = Files.createTempFile("recurring-calendar-exception-", ".pod").toFile();
		try {
			LocalFileImporter exporter = new LocalFileImporter();
			exporter.setFileName(saved.getAbsolutePath());
			exporter.setProject(project);
			exporter.exportFile();
			Project reopened = load(saved);
			var restored = (com.microproject.model.calendar.WorkingCalendar) reopened.getWorkCalendar();
			assertEquals(1, restored.getRecurringExceptions().size());
			assertEquals("Annual shutdown", restored.getRecurringExceptions().getFirst().getTemplate().getDescription());
			assertEquals(List.of(start,
				com.microproject.util.DateTime.calendarInstance(2025, java.util.Calendar.JANUARY, 1).getTimeInMillis(),
				com.microproject.util.DateTime.calendarInstance(2026, java.util.Calendar.JANUARY, 1).getTimeInMillis()),
				restored.getRecurringExceptions().getFirst().getRecurrence().occurrenceDates());
			assertEquals(0, restored.getExceptionDays().length, "POD must not flatten occurrences to one-off dates");
		} finally {
			Files.deleteIfExists(saved.toPath());
		}
	}

	@Test
	public void resourceSpecificRecurringCalendarSurvivesNativePodRoundTrip() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("resource-calendar-pod", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setMaster(true);
		Resource resource = pool.createScriptedResource();
		resource.setName("Resource calendar POD fixture");
		resource.setResourceTypeKind(ResourceType.Kind.MATERIAL);
		var calendar = com.microproject.model.calendar.WorkingCalendar.getInstanceBasedOn(project.getWorkCalendar());
		calendar.setName("Resource-specific recurring calendar");
		long start = com.microproject.util.DateTime.calendarInstance(2026, java.util.Calendar.JANUARY, 5)
			.getTimeInMillis();
		var template = new com.microproject.model.calendar.WorkDay(start, start, "Resource shutdown");
		template.setWorkingHours(new com.microproject.model.calendar.WorkingHours());
		var recurrence = com.microproject.model.calendar.CalendarRecurrence.daily(start, 1, false,
			com.microproject.model.calendar.CalendarRecurrence.EndMode.AFTER_OCCURRENCES, 0L, 3);
		calendar.addOrReplaceRecurringException(
			new com.microproject.model.calendar.RecurringCalendarException(template, recurrence));
		resource.setWorkCalendar(calendar);

		File saved = Files.createTempFile("resource-calendar-pod-", ".pod").toFile();
		try {
			LocalFileImporter exporter = new LocalFileImporter();
			exporter.setFileName(saved.getAbsolutePath());
			exporter.setProject(project);
			exporter.exportFile();
			Project reopened = load(saved);
			Resource restoredResource = reopened.getResourcePool().getResourceList().stream()
				.filter(candidate -> "Resource calendar POD fixture".equals(candidate.getName()))
				.findFirst().orElseThrow();
			assertEquals(ResourceType.Kind.MATERIAL, restoredResource.getResourceTypeKind());
			var restoredCalendar = (com.microproject.model.calendar.WorkingCalendar) restoredResource.getWorkCalendar();
			assertEquals(1, restoredCalendar.getRecurringExceptions().size());
			assertEquals(recurrence.occurrenceDates(), restoredCalendar.getRecurringExceptions().getFirst()
				.getRecurrence().occurrenceDates());
			assertTrue(restoredCalendar.getExceptionDays().length == 0,
				"resource recurrence must remain a rule rather than flattened date exceptions");
		} finally {
			Files.deleteIfExists(saved.toPath());
		}
	}

	@Test
	public void podExportLeavesNoTemporarySiblingAfterSuccessfulReplace() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("temp-lifecycle-pod", undo), undo);
		project.initialize(false, false);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Exported task");
		File target = Files.createTempFile("microproject-temp-lifecycle-", ".pod").toFile();
		try {
			LocalFileImporter exporter = new LocalFileImporter();
			exporter.setFileName(target.getAbsolutePath());
			exporter.setProject(project);
			exporter.exportFile();
			assertTrue(target.isFile());
			try (var siblings = Files.list(target.toPath().getParent())) {
				assertTrue(siblings.noneMatch(path -> path.getFileName().toString().startsWith(target.getName() + ".")
						&& path.getFileName().toString().endsWith(".tmp")));
			}
		} finally {
			Files.deleteIfExists(target.toPath());
		}
	}

	@Test
	public void podRoundTripPreservesExternalPredecessorForCrossProjectLink() throws Exception {
		DataFactoryUndoController localUndo = new DataFactoryUndoController();
		Project local = Project.createProject(ResourcePool.createRourcePool("local", localUndo), localUndo);
		local.initialize(false, false);
		DataFactoryUndoController externalUndo = new DataFactoryUndoController();
		Project external = Project.createProject(ResourcePool.createRourcePool("external", externalUndo), externalUndo);
		external.initialize(false, false);
		NormalTask localTask = (NormalTask)local.createLocalTaskNode(null).getImpl();
		localTask.setName("Local successor");
		NormalTask externalTask = (NormalTask)external.createLocalTaskNode(null).getImpl();
		externalTask.setName("External predecessor");
		DependencyService.getInstance().newDependency(externalTask, localTask, DependencyType.Kind.SS.code(), 0L, this);
		NormalTask localPredecessor = (NormalTask)local.createLocalTaskNode(null).getImpl();
		localPredecessor.setName("Local predecessor");
		NormalTask externalSuccessor = (NormalTask)external.createLocalTaskNode(null).getImpl();
		externalSuccessor.setName("External successor");
		DependencyService.getInstance().newDependency(localPredecessor, externalSuccessor, DependencyType.Kind.FF.code(), 0L, this);

		File saved = File.createTempFile("microproject-cross-project", ".pod");
		saved.deleteOnExit();
		LocalFileImporter exporter = new LocalFileImporter();
		exporter.setFileName(saved.getAbsolutePath());
		exporter.setProject(local);
		exporter.exportFile();

		Project restoredProject = load(saved);
		Task restoredLocal = taskNamed(restoredProject, "Local successor");
		assertEquals(1, restoredLocal.getPredecessorList().size());
		Dependency restored = (Dependency)restoredLocal.getPredecessorList().iterator().next();
		Task restoredExternal = (Task)restored.getPredecessor();
		assertTrue(restoredExternal.isExternal());
		assertEquals("External predecessor", restoredExternal.getName());
		assertEquals(external.getUniqueId(), restoredExternal.getProjectId());
		assertEquals(DependencyType.Kind.SS.code(), restored.getDependencyType());
		Task restoredLocalPredecessor = taskNamed(restoredProject, "Local predecessor");
		assertEquals(1, restoredLocalPredecessor.getSuccessorList().size());
		Dependency restoredOutgoing = (Dependency)restoredLocalPredecessor.getSuccessorList().iterator().next();
		Task restoredExternalSuccessor = (Task)restoredOutgoing.getSuccessor();
		assertTrue(restoredExternalSuccessor.isExternal());
		assertEquals("External successor", restoredExternalSuccessor.getName());
		assertEquals(external.getUniqueId(), restoredExternalSuccessor.getProjectId());
		assertEquals(DependencyType.Kind.FF.code(), restoredOutgoing.getDependencyType());

		// The successor can be opened by itself: its unresolved external endpoints
		// survive persistence and scheduling.  When the referenced project later
		// becomes available, resolve both directions without recreating links.
		restoredProject.recalculate();
		restoredProject.handleExternalTasks(external, true, false);
		Dependency resolvedIncoming = (Dependency) restoredLocal.getPredecessorList().iterator().next();
		assertEquals(externalTask, resolvedIncoming.getPredecessor());
		Dependency resolvedOutgoing = (Dependency) restoredLocalPredecessor.getSuccessorList().iterator().next();
		assertEquals(externalSuccessor, resolvedOutgoing.getSuccessor());
		assertTrue(!((Task) resolvedIncoming.getPredecessor()).isExternal());
		assertTrue(!((Task) resolvedOutgoing.getSuccessor()).isExternal());
	}

	@Test
	public void podRoundTripPreservesProjectScopedCustomReportTemplates() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("custom-report-presets", undo), undo);
		project.initialize(false, false);
		Map<String, String> expectedPresets = new LinkedHashMap<>();
		expectedPresets.put("Work chart", "template=chart\ncolumns=Field.name,Field.work,Field.actualWork,Field.remainingWork");
		expectedPresets.put("Baseline comparison", "template=comparison\ncolumns=Field.name,Field.baselineStart,Field.baselineFinish");
		project.getCustomReportPresets().putAll(expectedPresets);

		File saved = File.createTempFile("microproject-custom-report-presets", ".pod");
		saved.deleteOnExit();
		LocalFileImporter exporter = new LocalFileImporter();
		exporter.setFileName(saved.getAbsolutePath());
		exporter.setProject(project);
		exporter.exportFile();

		assertEquals(expectedPresets, load(saved).getCustomReportPresets());
	}

	@Test
	public void podRoundTripPreservesStableProjectDocumentIdentity() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("document-identity", undo), undo);
		project.initialize(false, false);
		String expectedDocumentId = project.getDocumentId();
		File saved = File.createTempFile("microproject-document-identity", ".pod");
		saved.deleteOnExit();
		LocalFileImporter exporter = new LocalFileImporter();
		exporter.setFileName(saved.getAbsolutePath());
		exporter.setProject(project);
		exporter.exportFile();

		assertEquals(expectedDocumentId, load(saved).getDocumentId());
	}

	@Test
	public void podRoundTripPreservesReferringMasterProjectPlaceholder() throws Exception {
		DataFactoryUndoController masterUndo = new DataFactoryUndoController();
		Project master = Project.createProject(ResourcePool.createRourcePool("master", masterUndo), masterUndo);
		master.initialize(false, false);
		DataFactoryUndoController childUndo = new DataFactoryUndoController();
		Project child = Project.createProject(ResourcePool.createRourcePool("child", childUndo), childUndo);
		child.initialize(false, false);

		Node placeholderNode = master.createLocalTaskNode(null);
		Task placeholder = (Task)placeholderNode.getImpl();
		placeholder.setName("Child project reference");
		master.getSubprojectHandler().addSubproject(child, placeholderNode, true, false);
		long referringProjectId = placeholder.getProjectId();
		assertEquals(1, child.getReferringSubprojectTasks().size());
		Serializer serializer = new Serializer();
		ProjectData serialized = serializer.serializeProject(child);
		assertEquals(1, serialized.getReferringSubprojectTasks().size());
		assertEquals(1, serializer.deserializeProject(serialized, false, null, null).getReferringSubprojectTasks().size());

		File saved = File.createTempFile("microproject-subproject-reference", ".pod");
		saved.deleteOnExit();
		LocalFileImporter exporter = new LocalFileImporter();
		exporter.setFileName(saved.getAbsolutePath());
		exporter.setProject(child);
		exporter.exportFile();
		try (ObjectInputStream input = com.microproject.util.SafeObjectInput.create(new FileInputStream(saved))) {
			input.readObject();
			ProjectData persisted = (ProjectData)input.readObject();
			assertEquals(1, persisted.getReferringSubprojectTasks().size());
		}

		Project restored = load(saved);
		assertEquals(1, restored.getReferringSubprojectTasks().size());
		Task restoredPlaceholder = (Task)restored.getReferringSubprojectTasks().iterator().next();
		assertEquals("Child project reference", restoredPlaceholder.getName());
		assertEquals(referringProjectId, restoredPlaceholder.getProjectId());
	}

	@Test
	public void podRoundTripPreservesLinkedSubprojectFileAndReadOnlyMode() throws Exception {
		DataFactoryUndoController masterUndo = new DataFactoryUndoController();
		Project master = Project.createProject(ResourcePool.createRourcePool("master", masterUndo), masterUndo);
		master.initialize(false, false);
		DataFactoryUndoController childUndo = new DataFactoryUndoController();
		Project child = Project.createProject(ResourcePool.createRourcePool("child", childUndo), childUndo);
		child.initialize(false, false);
		child.setFileName("C:/plans/child.pod");
		child.setReadOnly(true);

		DefaultSubProj placeholder = new DefaultSubProj(master, child.getUniqueId());
		master.connectTask(placeholder);
		Node placeholderNode = com.microproject.node.NodeFactory.getInstance().createNode(placeholder);
		master.getTaskOutline().add(placeholderNode, NodeModel.EVENT);
		master.getSubprojectHandler().addSubproject(child, placeholderNode, true, false);

		File saved = File.createTempFile("microproject-subproject-mode", ".pod");
		saved.deleteOnExit();
		LocalFileImporter exporter = new LocalFileImporter();
		exporter.setFileName(saved.getAbsolutePath());
		exporter.setProject(master);
		exporter.exportFile();

		Task restored = firstTask(load(saved));
		assertTrue(restored.isSubproject());
		assertEquals("C:/plans/child.pod", restored.getSubprojectFile());
		assertTrue(restored.isSubprojectReadOnly());
	}

	@Test
	public void podRoundTripPreservesStableSubprojectReferenceIdentity() throws Exception {
		DataFactoryUndoController masterUndo = new DataFactoryUndoController();
		Project master = Project.createProject(ResourcePool.createRourcePool("master-reference-id", masterUndo), masterUndo);
		master.initialize(false, false);
		master.setFileName("C:/plans/master-reference-id.pod");
		DataFactoryUndoController childUndo = new DataFactoryUndoController();
		Project child = Project.createProject(ResourcePool.createRourcePool("child-reference-id", childUndo), childUndo);
		child.initialize(false, false);
		child.setFileName("C:/plans/child-reference-id.pod");

		DefaultSubProj placeholder = new DefaultSubProj(master, child.getUniqueId());
		String expectedReferenceId = "9adf2bb0-e0cf-4d2c-9bbe-93d6df3a87af";
		placeholder.setReferenceId(expectedReferenceId);
		master.connectTask(placeholder);
		Node placeholderNode = com.microproject.node.NodeFactory.getInstance().createNode(placeholder);
		master.getTaskOutline().add(placeholderNode, NodeModel.EVENT);
		master.getSubprojectHandler().addSubproject(child, placeholderNode, true, false);

		File saved = File.createTempFile("microproject-subproject-reference-id", ".pod");
		saved.deleteOnExit();
		LocalFileImporter exporter = new LocalFileImporter();
		exporter.setFileName(saved.getAbsolutePath());
		exporter.setProject(master);
		exporter.exportFile();

		Task restored = firstTask(load(saved));
		assertTrue(restored.isSubproject());
		assertEquals(expectedReferenceId, ((DefaultSubProj)restored).getReferenceId());
		DefaultSubProj restoredReference = (DefaultSubProj)restored;
		assertEquals("child-reference-id.pod", restoredReference.getStoredSubprojectPath().replace('\\', '/'));
		assertEquals("C:/plans/child-reference-id.pod", restoredReference.getCanonicalSubprojectPath().replace('\\', '/'));
		assertEquals(child.getDocumentId(), restoredReference.getLastKnownProjectId());
	}

	@Test
	public void podRoundTripPreservesTaskVisibilityAndTextStyle() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("roundtrip-flags", undo), undo);
		project.initialize(false, false);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl(); task.setName("Scenario");
		task.getCurrentSchedule().setStart(project.getStart()); task.setDuration(8L * 60L * 60L * 1000L);
		task.setManualDates(task.getStart(), task.getEnd()); task.setInactiveTask(true); task.setDisplayOnTimeline(true); task.setHiddenTask(true);
		task.setFontFamily("Serif"); task.setFontSize(15); task.setFontColor(Integer.valueOf(0x336699));
		task.setFontBold(true); task.setFontItalic(true); task.setFontStrikethrough(true);
		File saved = File.createTempFile("projectlibre-task-flags", ".pod"); saved.deleteOnExit();
		LocalFileImporter exporter = new LocalFileImporter(); exporter.setFileName(saved.getAbsolutePath()); exporter.setProject(project); exporter.exportFile();

		Task restored = firstTask(load(saved));
		assertTrue(restored.isManuallyScheduled()); assertTrue(restored.isInactiveTask()); assertTrue(restored.isDisplayOnTimeline()); assertTrue(restored.isHiddenTask());
		assertEquals("Serif", restored.getFontFamily()); assertEquals(15, restored.getFontSize()); assertEquals(Integer.valueOf(0x336699), restored.getFontColor());
		assertTrue(restored.isFontBold()); assertTrue(restored.isFontItalic()); assertTrue(restored.isFontStrikethrough());
	}

	@Test
	public void samplePodRoundTripPreservesTaskLayoutAndDependencies() throws Exception {
		assertRoundTrip("June_1_sample.pod");
		assertRoundTrip("Commercial construction project plan.pod");
		assertRoundTrip("Commercial construction project plan2.pod");
	}

	@Test
	public void fixedPodFixturesMatchLiteralRepresentativeSemanticManifests() throws Exception {
		Project june = load(findSample("June_1_sample.pod"));
		List<TaskState> juneStates = snapshot(june);
		assertEquals(8, juneStates.size());
		assertEquals("June 1 Sample Project", juneStates.getFirst().name);
		assertEquals("Kickoff[parent=June 1 Sample Project,1783411200000,1783443600000,0,0.0,500,[Scope check:1:1585267068834414592],[Unassigned:1.0:0:0:0]]",
			stateNamed(juneStates, "Kickoff").toString());
		assertEquals(List.of("未割り当て", "tetsu"), june.getResourcePool().getResourceList().stream().map(Resource::getName).toList());

		for (String sample : List.of("Commercial construction project plan.pod", "Commercial construction project plan2.pod")) {
			Project construction = load(findSample(sample));
			List<TaskState> states = snapshot(construction);
			assertEquals(145, states.size(), sample + " task count");
			assertEquals("Three-story Office Building (76,000 square feet)", states.getFirst().name, sample + " root task");
			assertEquals("Prepare and submit project schedule[parent=General Conditions,947491200000,947610000000,57600000,0.0,500,[Submit bond and insurance documents:1:1441151880758558720],[G.C. Project Management:0.25:14400000:0:14400000, G.C. Scheduler:1.0:57600000:0:57600000]]",
				stateNamed(states, "Prepare and submit project schedule").toString());
			assertTrue(construction.getResourcePool().getResourceList().stream()
				.anyMatch(resource -> "G.C. Scheduler".equals(resource.getName())), sample);
		}
	}

	@Test
	void frozenPodStartedZeroEffortWindowDoesNotInventAssignmentWork() throws Exception {
		File source = findSample("June_1_sample.pod");
		byte[] original = Files.readAllBytes(source.toPath());
		long start = 1783411200000L, finish = 1783443600000L;
		// Independent frozen object state before the historical loader recalculates.
		try (var admission = com.microproject.model.task.DocumentAdmission.begin()) {
			var data = readProjectData(source);
			var matches = data.getTasks().stream().filter(value -> value instanceof com.microproject.exchange.serialize.TaskData row
				&& "Kickoff".equals(row.getName())).toList();
			assertEquals(1, matches.size());
			var row = (com.microproject.exchange.serialize.TaskData) matches.getFirst();
			assertEquals(20L, row.getUniqueId());
			var raw = (NormalTask) Serializer.deserialize(row, null);
			assertEquals(start, raw.getCurrentSchedule().getStart());
			assertEquals(finish, raw.getCurrentSchedule().getFinish());
			assertEquals(0L, raw.getRawDuration());
			assertFalse(raw.isMarkTaskAsMilestone());
			assertEquals(start, raw.getActualStart());
			assertTrue(row.getAssignments() == null || row.getAssignments().isEmpty(), "POD fixture stores no assignment for this task");
		}
		Project project = load(source);
		assertFrozenKickoffWindow(project, start, finish);
		var saved = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, saved));
		var entries = new java.util.HashMap<String, byte[]>();
		try (var zip = new java.util.zip.ZipInputStream(new ByteArrayInputStream(saved.toByteArray()))) {
			for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) entries.put(entry.getName(), zip.readAllBytes());
		}
		var xml = MspdiProjectBoundary.parseSecureDocument(entries.get("content.xml"));
		String ns = xml.getDocumentElement().getNamespaceURI();
		var taskRows = xml.getElementsByTagNameNS(ns, "Task");
		org.w3c.dom.Element projectedTask = null;
		for (int i=0;i<taskRows.getLength();i++) {
			var row = (org.w3c.dom.Element) taskRows.item(i);
			if ("Kickoff".equals(MspdiProjectBoundary.childText(row, "Name", ns))) projectedTask = row;
		}
		assertNotNull(projectedTask);
		String uid = MspdiProjectBoundary.childText(projectedTask, "UID", ns);
		assertEquals("2026-07-07T08:00:00", MspdiProjectBoundary.childText(projectedTask, "Start", ns));
		assertEquals("2026-07-07T17:00:00", MspdiProjectBoundary.childText(projectedTask, "Finish", ns));
		assertEquals("2026-07-07T08:00:00", MspdiProjectBoundary.childText(projectedTask, "ActualStart", ns));
		assertEquals("PT0H0M0S", MspdiProjectBoundary.childText(projectedTask, "Duration", ns));
		assertEquals("0", MspdiProjectBoundary.childText(projectedTask, "Milestone", ns));
		for (String field : List.of("Work", "ActualWork", "RemainingWork", "ActualFinish"))
			assertEquals(null, MspdiProjectBoundary.childText(projectedTask, field, ns));
		var assignmentRows = xml.getElementsByTagNameNS(ns, "Assignment");
		int assignments = 0;
		for (int i=0;i<assignmentRows.getLength();i++) {
			var row = (org.w3c.dom.Element) assignmentRows.item(i);
			if (!uid.equals(MspdiProjectBoundary.childText(row, "TaskUID", ns))) continue;
			assignments++;
			assertEquals("-65535", MspdiProjectBoundary.childText(row, "ResourceUID", ns));
			assertEquals("2026-07-07T08:00:00", MspdiProjectBoundary.childText(row, "Start", ns));
			assertEquals("2026-07-07T17:00:00", MspdiProjectBoundary.childText(row, "Finish", ns));
			for (String field : List.of("Work", "ActualWork", "RemainingWork", "ActualStart", "ActualFinish"))
				assertEquals(null, MspdiProjectBoundary.childText(row, field, ns));
		}
		assertEquals(1, assignments);
		var schedules = MpoFileImporter.readTree(entries.get("microproject/task-schedules.json"));
		int receipts = 0;
		for (var row : schedules.path("tasks")) {
			if (!row.path("taskUid").asString().equals(uid)) continue;
			receipts++;
			assertEquals(start, row.path("start").longValue());
			assertEquals(finish, row.path("finish").longValue());
			assertEquals(start, row.path("actualStart").longValue());
			assertFalse(row.has("unassignedWork"), "no authored task work");
		}
		assertEquals(1, receipts);
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		Project reopened = reader.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		assertFrozenKickoffWindow(reopened, start, finish);
		assertArrayEquals(original, Files.readAllBytes(source.toPath()));
	}

	private static void assertFrozenKickoffWindow(Project project, long start, long finish) {
		var task = (NormalTask) project.getTaskList().stream().filter(t -> "Kickoff".equals(t.getName())).findFirst().orElseThrow();
		assertEquals(start, task.getStart());
		assertEquals(finish, task.getEnd());
		assertEquals(start, task.getActualStart());
		assertEquals(0L, task.getActualFinish());
		assertEquals(0L, task.getDurationMillis());
		assertFalse(task.isMarkTaskAsMilestone());
		assertEquals(0L, task.getWork(null));
		assertEquals(0L, task.getActualWork(null));
		assertEquals(1, task.getAssignments().size());
		var row = (Assignment) task.getAssignments().getFirst();
		assertTrue(row.isDefault());
		assertEquals(start, row.getStart());
		assertEquals(finish, row.getEnd());
		assertEquals(0L, row.getDurationMillis());
		assertEquals(0L, row.getWork(null));
		assertEquals(0L, row.getActualWork(null));
	}

	@Test
	void explicitZeroDurationEditDoesNotKeepLegacyPositiveWindow() throws Exception {
		var project = load(findSample("June_1_sample.pod"));
		var task = (NormalTask) project.getTaskList().stream().filter(t -> "Kickoff".equals(t.getName())).findFirst().orElseThrow();
		assertTrue(task.hasStartedZeroEffortWindow());
		task.setDuration(0L);
		project.recalculate();
		assertEquals(task.getStart(), task.getEnd());
		assertFalse(task.hasStartedZeroEffortWindow());
		assertEquals(0L, task.getWork(null));
	}

	@Test
	public void fixedPodFixturesPreserveLiteralSelectedSemanticsThroughCurrentMpoReload() throws Exception {
		// The frozen POD and saved native projection have zero/null work and no authored assignment.
		// The old native reader manufactured 32h of default work; this is not source data.
		assertMpoReloadManifest("June_1_sample.pod", 8, "June 1 Sample Project", "Kickoff",
			"Kickoff[parent=June 1 Sample Project,1783411200000,1783443600000,0,0.0,500,[Scope check:1:0],[Unassigned:1.0:0:0:0]]");
		String constructionTask = "Prepare and submit project schedule";
		// The fixed POD encodes this dependency's zero lag with the HOURS unit
		// bit (10 << 57); MSPDI/MPO normalizes it to zero milliseconds.
		String constructionManifest = "Prepare and submit project schedule[parent=General Conditions,947491200000,947610000000,57600000,0.0,500,[Submit bond and insurance documents:1:0],[G.C. Project Management:0.25:14400000:0:14400000, G.C. Scheduler:1.0:57600000:0:57600000]]";
		assertMpoReloadManifest("Commercial construction project plan.pod", 145,
			"Three-story Office Building (76,000 square feet)", constructionTask, constructionManifest);
		assertMpoReloadManifest("Commercial construction project plan2.pod", 145,
			"Three-story Office Building (76,000 square feet)", constructionTask, constructionManifest);
	}

	private static void assertMpoReloadManifest(String sample, int taskCount, String rootName, String taskName,
		String expectedTaskState) throws Exception {
		Project imported = load(findSample(sample));
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(imported, bytes), sample + " MPO save");
		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		Project reopened = reader.loadProject(new ByteArrayInputStream(bytes.toByteArray()));
		assertNotNull(reopened, sample + " MPO reload");
		List<TaskState> states = snapshot(reopened);
		assertEquals(taskCount, states.size(), sample + " task count");
		assertEquals(rootName, states.getFirst().name, sample + " root hierarchy");
		assertEquals(expectedTaskState, stateNamed(states, taskName).toString(),
			sample + " selected hierarchy/date/duration/progress/dependency/assignment manifest");
	}

	private static TaskState stateNamed(List<TaskState> states, String name) {
		return states.stream().filter(state -> name.equals(state.name)).findFirst()
			.orElseThrow(() -> new AssertionError("Missing task state: " + name));
	}

	@Test
	public void legacyPackagePodFixtureExercisesClassNameRemapping() throws Exception {
		File sample = findSample("June_1_sample.pod");
		try (java.util.zip.ZipFile pod = new java.util.zip.ZipFile(sample)) {
			java.util.zip.ZipEntry serializedEntry = pod.getEntry("Serialized");
			assertNotNull(serializedEntry, "legacy POD must contain its serialized project payload");
			try (var serialized = pod.getInputStream(serializedEntry)) {
				String classDescriptors = new String(serialized.readAllBytes(), java.nio.charset.StandardCharsets.ISO_8859_1);
				assertTrue(classDescriptors.contains("com.projectlibre1."),
					"fixture must retain old package names so SafeObjectInput's compatibility remap is exercised");
			}
		}

		Project loaded = load(sample);
		assertTrue(loaded.getTaskList().size() > 0, "legacy POD must deserialize tasks through LocalFileImporter");
		for (Task task : loaded.getTaskList()) {
			assertTrue(task.isLevelingCanSplit(),
				"POD tasks default to split-enabled because the frozen format has no split-option field");
			assertTrue(task.isLevelAssignments(),
				"POD tasks default to assignment-leveling enabled because the frozen format has no option field");
		}
	}

	@Test
	public void movedTaskOrderSurvivesPodRoundTrip() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("roundtrip-move", undo), undo);
		project.initialize(false, false);
		Node firstNode = project.createLocalTaskNode(null);
		Node secondNode = project.createLocalTaskNode(null);
		Node thirdNode = project.createLocalTaskNode(null);
		Task first = (Task)firstNode.getImpl(); first.setName("First");
		Task second = (Task)secondNode.getImpl(); second.setName("Second");
		Task third = (Task)thirdNode.getImpl(); third.setName("Third");

		assertTrue(project.getTaskModel().moveSelectedNodes(java.util.Collections.singletonList(secondNode), -1, NodeModel.NORMAL));

		File saved = File.createTempFile("projectlibre-task-move", ".pod");
		saved.deleteOnExit();
		LocalFileImporter exporter = new LocalFileImporter();
		exporter.setFileName(saved.getAbsolutePath());
		exporter.setProject(project);
		exporter.exportFile();

		Project restored = load(saved);
		List<Task> tasks = new ArrayList<Task>();
		for (Iterator<?> iterator = restored.getTaskOutlineIterator(); iterator.hasNext();)
			tasks.add((Task)iterator.next());
		assertEquals(3, tasks.size());
		assertEquals("Second", tasks.get(0).getName());
		assertEquals("First", tasks.get(1).getName());
		assertEquals("Third", tasks.get(2).getName());
		assertEquals(1L, tasks.get(0).getId());
		assertEquals(2L, tasks.get(1).getId());
		assertEquals(3L, tasks.get(2).getId());
	}

	/**
	 * Issue #267: a grouped (summary) task must follow the rollup of its children. When a
	 * child's finish moves earlier, the parent's scheduled start/finish (returned by
	 * Task.getStart()/getEnd(), which the spreadsheet renders) must update to the new
	 * min-child-start / max-child-finish. Before the fix, assignActualDatesFromChildren()
	 * only refreshed ACTUAL dates, so the grouped task stayed frozen.
	 */
	@Test
	public void groupedTaskFollowsChildDateUpdate() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("grouped", undo), undo);
		project.initialize(false, false);

		Node parentNode = project.createLocalTaskNode(null);
		NormalTask parent = (NormalTask) parentNode.getImpl();
		parent.setName("Parent");

		Node childANode = project.createLocalTaskNode(parentNode);
		NormalTask childA = (NormalTask) childANode.getImpl();
		childA.setName("ChildA");
		Node childBNode = project.createLocalTaskNode(parentNode);
		NormalTask childB = (NormalTask) childBNode.getImpl();
		childB.setName("ChildB");

		long day = 24L * 60L * 60L * 1000L;
		long base = project.getStart();
		// Child A: day 0..3, Child B: day 1..5  => parent span day 0..5
		childA.getCurrentSchedule().setStart(base);
		childA.getCurrentSchedule().setFinish(base + 3 * day);
		childB.getCurrentSchedule().setStart(base + 1 * day);
		childB.getCurrentSchedule().setFinish(base + 5 * day);

		// Trigger the rollup (this also normalizes each child's dates through the
		// working-time calendar, so read back the normalized values rather than
		// assuming raw day arithmetic).
		childA.setEnd(childA.getEnd());
		childB.setEnd(childB.getEnd());

		long aStart = childA.getStart(), aEnd = childA.getEnd();
		long bStart = childB.getStart(), bEnd = childB.getEnd();
		assertEquals(Math.min(aStart, bStart), parent.getStart(), "parent start must be earliest child start");
		assertEquals(Math.max(aEnd, bEnd), parent.getEnd(), "parent finish must be latest child finish");

		// Move Child B's finish one day earlier. Parent finish must shrink to follow it.
		childB.setEnd(bEnd - day);

		assertEquals(Math.min(aStart, childB.getStart()), parent.getStart(), "parent start unchanged");
		assertEquals(Math.max(aEnd, childB.getEnd()),
				parent.getEnd(), "parent finish must follow child B's earlier finish");
		// And the rollup computation must agree with the rendered values
		RollupSpan span = parent.calculateRollupSpan();
		assertEquals(span.getStart(), parent.getStart());
		assertEquals(span.getFinish(), parent.getEnd());
	}

	/**
	 * Issue #227: a POD save must not permanently inflate the file. Saving a freshly
	 * loaded project twice (load -> save -> load -> save) must not grow the file,
	 * otherwise every open/save round-trip permanently inflates the file (namespace drift).
	 */
	@Test
	public void podSaveDoesNotGrowOnRoundTrip() throws Exception {
		File source = findSample("June_1_sample.pod");
		Project first = load(source);

		File roundOne = File.createTempFile("pod-idempotent-1", ".pod");
		roundOne.deleteOnExit();
		LocalFileImporter exporterOne = new LocalFileImporter();
		exporterOne.setFileName(roundOne.getAbsolutePath());
		exporterOne.setProject(first);
		exporterOne.exportFile();

		Project reloaded = load(roundOne);

		File roundTwo = File.createTempFile("pod-idempotent-2", ".pod");
		roundTwo.deleteOnExit();
		LocalFileImporter exporterTwo = new LocalFileImporter();
		exporterTwo.setFileName(roundTwo.getAbsolutePath());
		exporterTwo.setProject(reloaded);
		exporterTwo.exportFile();

		File roundThree = File.createTempFile("pod-idempotent-3", ".pod");
		roundThree.deleteOnExit();
		LocalFileImporter exporterThree = new LocalFileImporter();
		exporterThree.setFileName(roundThree.getAbsolutePath());
		exporterThree.setProject(load(roundTwo));
		exporterThree.exportFile();

		byte[] bytesTwo = readAll(roundTwo);
		byte[] bytesThree = readAll(roundThree);
		// Legacy PODs acquire a document UUID on their first migration save. Once
		// materialized, further unmodified saves must not grow the archive.
		assertTrue(bytesThree.length <= bytesTwo.length,
				"POD grew after identity migration: round-2 size=" + bytesTwo.length
				+ ", round-3 size=" + bytesThree.length);
	}

	/**
	 * Issue #227 (deep fix): a POD save must be byte-for-byte stable across a
	 * load/save round-trip for an unmodified project. The project's uniqueId is
	 * part of its persistent identity and is re-persisted into
	 * fieldValues["Field.uniqueId"]; if deserialization minted a fresh id each
	 * time the file would permanently grow (drift). This guards against that
	 * regression by requiring the second save to match the first byte-for-byte.
	 */
	@Test
	public void podSaveIsByteStableOnRoundTrip() throws Exception {
		File source = findSample("June_1_sample.pod");
		Project first = load(source);

		File roundOne = File.createTempFile("pod-stable-1", ".pod");
		roundOne.deleteOnExit();
		LocalFileImporter exporterOne = new LocalFileImporter();
		exporterOne.setFileName(roundOne.getAbsolutePath());
		exporterOne.setProject(first);
		exporterOne.exportFile();

		Project reloaded = load(roundOne);
		File roundTwo = File.createTempFile("pod-stable-2", ".pod");
		roundTwo.deleteOnExit();
		LocalFileImporter exporterTwo = new LocalFileImporter();
		exporterTwo.setFileName(roundTwo.getAbsolutePath());
		exporterTwo.setProject(reloaded);
		exporterTwo.exportFile();

		File roundThree = File.createTempFile("pod-stable-3", ".pod");
		roundThree.deleteOnExit();
		LocalFileImporter exporterThree = new LocalFileImporter();
		exporterThree.setFileName(roundThree.getAbsolutePath());
		exporterThree.setProject(load(roundTwo));
		exporterThree.exportFile();

		byte[] bytesOne = readAll(roundOne);
		byte[] bytesTwo = readAll(roundTwo);
		byte[] bytesThree = readAll(roundThree);
		assertEquals(first.getDocumentId(), readProjectData(roundOne).getDocumentId(), "round-1 POD project data must carry documentId");
		assertEquals(first.getDocumentId(), readProjectData(roundTwo).getDocumentId(), "round-2 POD project data must carry documentId");
		assertEquals(first.getDocumentId(), reloaded.getDocumentId(), "project documentId must survive round-trip");
		// A legacy POD can gain the new stable document UUID in its first migration
		// cycle. The migrated representation itself must be byte-size stable; this
		// still detects the permanent namespace drift fixed by issue #227.
		// The embedded MSPDI stamps the save minute in <CurrentDate>; it is not
		// model content and changes when the two saves straddle a minute (#1926).
		bytesTwo = withoutSaveClock(bytesTwo);
		bytesThree = withoutSaveClock(bytesThree);
		assertEquals(bytesTwo.length, bytesThree.length,
				"POD size is not stable after identity migration");
		org.junit.jupiter.api.Assertions.assertArrayEquals(bytesTwo, bytesThree,
				"POD content is not stable after identity migration");

		// Issue #227 root cause assertions: the persistent identity of the project and
		// its tasks must survive the round-trip. If `created` regenerated with a new
		// Date() on load, or uniqueId re-minted, these would diverge.
		assertEquals(first.getCreated().getTime(),
				reloaded.getCreated().getTime(), "project created must survive round-trip");
		assertEquals(first.getUniqueId(),
				reloaded.getUniqueId(), "project uniqueId must survive round-trip");
		assertEquals(first.getDocumentId(),
				reloaded.getDocumentId(), "project documentId must survive round-trip");
		Task firstTask = firstTask(first);
		Task reloadedTask = firstTask(reloaded);
		assertEquals(firstTask.getCreated().getTime(),
				reloadedTask.getCreated().getTime(), "task created must survive round-trip");
		assertEquals(firstTask.getUniqueId(),
				reloadedTask.getUniqueId(), "task uniqueId must survive round-trip");
	}


	@Test
	public void saveClockMaskIgnoresOnlyTheCurrentDateElement() {
		byte[] earlier = pod("<CurrentDate>2026-12-05T06:12:00</CurrentDate><Title>A</Title>");
		byte[] later = pod("<CurrentDate>2026-12-05T06:13:00</CurrentDate><Title>A</Title>");
		byte[] otherChange = pod("<CurrentDate>2026-12-05T06:12:00</CurrentDate><Title>B</Title>");
		assertArrayEquals(withoutSaveClock(earlier), withoutSaveClock(later),
				"only the save minute differs");
		assertEquals(earlier.length, withoutSaveClock(earlier).length, "mask keeps the byte length");
		assertTrue(!java.util.Arrays.equals(withoutSaveClock(earlier), withoutSaveClock(otherChange)),
				"a difference outside <CurrentDate> is still detected");
		byte[] binary = pod("<Title>A</Title>");
		assertArrayEquals(binary, withoutSaveClock(binary), "bytes without <CurrentDate> are unchanged");
	}

	private static byte[] pod(String embeddedXml) {
		byte[] head = {(byte) 0xAC, (byte) 0xED, 0x00, 0x05, (byte) 0xFF, 0x3C, 0x00};
		byte[] xml = embeddedXml.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
		byte[] bytes = java.util.Arrays.copyOf(head, head.length + xml.length);
		System.arraycopy(xml, 0, bytes, head.length, xml.length);
		return bytes;
	}

	/**
	 * Replaces the text of each {@code <CurrentDate>} element with the same number of
	 * {@code 0} characters.  ISO-8859-1 maps every byte to one character, so all other
	 * bytes, including the serialized payload, are returned unchanged.
	 */
	private static byte[] withoutSaveClock(byte[] bytes) {
		String text = new String(bytes, java.nio.charset.StandardCharsets.ISO_8859_1);
		java.util.regex.Matcher matcher = java.util.regex.Pattern
				.compile("(<CurrentDate>)([^<]*)(</CurrentDate>)").matcher(text);
		StringBuilder masked = new StringBuilder(text.length());
		while (matcher.find()) {
			matcher.appendReplacement(masked, "$1" + "0".repeat(matcher.group(2).length()) + "$3");
		}
		matcher.appendTail(masked);
		return masked.toString().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
	}

	@Test
	public void createdAndUniqueIdStableAcrossTwoRoundTrips() throws Exception {
		// Double round-trip: load -> save -> load -> save -> load, asserting identities
		// are identical at every step (no progressive drift).
		File source = findSample("June_1_sample.pod");
		Project p0 = load(source);
		long p0Created = p0.getCreated().getTime();
		long p0Uid = p0.getUniqueId();

		File f1 = File.createTempFile("rt1", ".pod");
		f1.deleteOnExit();
		LocalFileImporter e1 = new LocalFileImporter();
		e1.setFileName(f1.getAbsolutePath());
		e1.setProject(p0);
		e1.exportFile();

		Project p1 = load(f1);
		assertEquals(p0Created, p1.getCreated().getTime(), "round-1 created");
		assertEquals(p0Uid, p1.getUniqueId(), "round-1 uid");

		File f2 = File.createTempFile("rt2", ".pod");
		f2.deleteOnExit();
		LocalFileImporter e2 = new LocalFileImporter();
		e2.setFileName(f2.getAbsolutePath());
		e2.setProject(p1);
		e2.exportFile();

		Project p2 = load(f2);
		assertEquals(workWeekSignature(p1),
				workWeekSignature(p2), "effective Work Week rules must survive consecutive native round-trips");
		assertEquals(p0Created, p2.getCreated().getTime(), "round-2 created");
		assertEquals(p0Uid, p2.getUniqueId(), "round-2 uid");
	}

	private static byte[] readAll(File file) throws Exception {
		try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(file, "r")) {
			byte[] buf = new byte[(int) raf.length()];
			raf.readFully(buf);
			return buf;
		}
	}

	private static void assertRoundTrip(String sampleName) throws Exception {
		File source = findSample(sampleName);
	Project before = load(source);
	// Loading legacy POD may leave a derived schedule cache stale.  Establish
	// the canonical scheduled state before taking the persistence baseline.
	before.recalculate();
	List<TaskState> expected = snapshot(before);
		Task formattedTask = firstTask(before);
		before.getGanttBarFormatOverrides().set(
				GanttBarFormatOverrides.STANDARD_VIEW,
				formattedTask.getUniqueId(),
				new BarFormat(null, 0x123456, null));

		File saved = File.createTempFile("projectlibre-roundtrip", ".pod");
		saved.deleteOnExit();
		LocalFileImporter exporter = new LocalFileImporter();
		exporter.setFileName(saved.getAbsolutePath());
		exporter.setProject(before);
		exporter.exportFile();

	Project after = load(saved);
	// Summary task dates are derived values in MSP: a stale serialized summary
	// (Microsoft Support, "Indent or outdent tasks in your project":
	// https://support.microsoft.com/project/indent-or-outdent-tasks-in-your-project-in-project-online)
	// date must not make a round-trip fail.  Leaf values and explicit manual
	// summary overrides remain persistence invariants; automatic summaries are
	// checked against their descendant scheduled span below.
	assertEquals(leafSnapshot(expected, before), leafSnapshot(snapshot(after), after), sampleName + " leaf state");
	assertSummaryRollupInvariants(before, after);
		assertEquals(Integer.valueOf(0x123456), after.getGanttBarFormatOverrides()
				.get(GanttBarFormatOverrides.STANDARD_VIEW, formattedTask.getUniqueId())
				.getMiddleRgb());
	}

	private static Task firstTask(Project project) {
		Iterator<?> iterator = project.getTaskOutlineIterator();
		if (!iterator.hasNext())
			throw new AssertionError("Sample project has no tasks");
		return (Task) iterator.next();
	}

	private static String workWeekSignature(Project project) {
		java.util.IdentityHashMap<com.microproject.model.calendar.WorkingCalendar, Boolean> calendars = new java.util.IdentityHashMap<>();
		addCalendar(calendars, project.getWorkCalendar());
		for (Task task : project.getTaskList())
			if (task instanceof NormalTask normalTask) addCalendar(calendars, normalTask.getWorkCalendar());
		for (com.microproject.model.resource.Resource resource : project.getResourcePool().getResourceList())
			addCalendar(calendars, resource.getWorkCalendar());
		return calendars.keySet().stream().map(calendar -> calendar.getName() + ":"
			+ ((com.microproject.model.calendar.WorkingCalendar) calendar).getEffectiveWorkWeekPeriods().stream()
				.map(period -> period.getName() + ":" + period.getStart() + ":" + period.getEnd())
				.toList())
			.sorted().toList().toString();
	}

	private static void addCalendar(
		java.util.IdentityHashMap<com.microproject.model.calendar.WorkingCalendar, Boolean> calendars,
		com.microproject.model.calendar.WorkCalendar calendar) {
		if (calendar instanceof com.microproject.model.calendar.WorkingCalendar workingCalendar)
			calendars.put(workingCalendar, Boolean.TRUE);
	}

	private static List<TaskState> leafSnapshot(List<TaskState> states, Project project) {
		List<TaskState> result = new ArrayList<>();
		for (TaskState state : states) {
			Task task = taskNamed(project, state.name);
			if (!task.isWbsParent()) result.add(state);
		}
		return result;
	}

	private static void assertSummaryRollupInvariants(Project before, Project after) {
		for (Task original : before.getTaskList()) {
			if (!original.isWbsParent()) continue;
			Task restored = taskNamed(after, original.getName());
			if (original.getSummaryEnvelope().hasAnyManualValue()) {
				assertEquals(original.getSummaryEnvelope().getManualStart(), restored.getSummaryEnvelope().getManualStart());
				assertEquals(original.getSummaryEnvelope().getManualFinish(), restored.getSummaryEnvelope().getManualFinish());
				assertEquals(original.getSummaryEnvelope().getManualDuration(), restored.getSummaryEnvelope().getManualDuration());
			} else {
				RollupSpan span = descendantScheduledSpan(restored);
				assertEquals(span.getStart(), restored.calculateRollupSpan().getStart(), "automatic summary start: " + restored.getName());
				assertEquals(span.getFinish(), restored.calculateRollupSpan().getFinish(), "automatic summary finish: " + restored.getName());
			}
		}
	}

	private static RollupSpan descendantScheduledSpan(Task task) {
		long start = Long.MAX_VALUE, finish = Long.MIN_VALUE;
		for (Object value : task.getWbsChildrenNodes()) {
			Task child = (Task) ((Node) value).getImpl();
			RollupSpan span = child.isWbsParent() ? descendantScheduledSpan(child)
					: new RollupSpan(child.getStart(), child.getEnd(), child.getDuration());
			if (span.getStart() != 0L) start = Math.min(start, span.getStart());
			if (span.getFinish() != 0L) finish = Math.max(finish, span.getFinish());
		}
		if (start == Long.MAX_VALUE || finish == Long.MIN_VALUE)
			return new RollupSpan(task.getStart(), task.getEnd(), task.getDuration());
		return new RollupSpan(start, finish, task.getEffectiveWorkCalendar().compare(finish, start, false));
	}

	private static Task taskNamed(Project project, String name) {
		for (Task task : project.getTaskList()) {
			if (name.equals(task.getName())) return task;
		}
		throw new AssertionError("Missing task: " + name);
	}

	private static File findSample(String name) {
		for (String prefix : new String[] { "samples/", "../samples/", "../../samples/" }) {
			File sample = new File(prefix + name);
			if (sample.isFile()) return sample;
		}
		throw new AssertionError("Missing POD sample: " + name);
	}

	private static Project load(File file) throws Exception {
		LocalFileImporter importer = new LocalFileImporter();
		importer.setFileName(file.getAbsolutePath());
		importer.setProjectFactory(ProjectFactory.getInstance());
		importer.importFile();
		assertNotNull(importer.getProject(), "Failed to load " + file);
		return importer.getProject();
	}

	private static ProjectData readProjectData(File file) throws Exception {
		try (ObjectInputStream input = com.microproject.util.SafeObjectInput.create(new FileInputStream(file))) {
			input.readObject();
			return (ProjectData)input.readObject();
		}
	}

	private static List<TaskState> snapshot(Project project) {
		List<TaskState> result = new ArrayList<TaskState>();
		for (Iterator<?> iterator = project.getTaskOutlineIterator(); iterator.hasNext();) {
			Task task = (Task) iterator.next();
			List<String> predecessors = new ArrayList<String>();
			for (Object value : task.getPredecessorList()) {
				Dependency dependency = (Dependency) value;
				Task predecessor = (Task) dependency.getPredecessor();
				predecessors.add(predecessor.getName() + ":" + dependency.getDependencyType() + ":" + dependency.getLag());
			}
			List<String> assignments = new ArrayList<String>();
			for (Object value : ((NormalTask) task).getAssignments()) {
				Assignment assignment = (Assignment) value;
				Resource resource = assignment.getResource();
				String resourceName = resource.getName();
				// The frozen manifest describes resource identity, not the locale's built-in label.
				// Real resource names stay literal; only the reserved sentinel is canonicalized.
				if (resource == ResourceImpl.getUnassignedInstance() || resource.getUniqueId() == -65535L) {
					org.junit.jupiter.api.Assertions.assertSame(ResourceImpl.getUnassignedInstance(), resource);
					assertEquals(-65535L, resource.getUniqueId());
					assertEquals(Messages.getString("Text.Unassigned"), resourceName);
					resourceName = "Unassigned";
				}
				assignments.add(resourceName + ":" + assignment.getUnits() + ":"
						+ assignment.getWork(null) + ":" + assignment.getActualWork(null) + ":"
						+ assignment.getRemainingWork());
			}
			Task parent = task.getWbsParentTask();
			result.add(new TaskState(task.getName(), parent == null ? null : parent.getName(), task.getStart(),
					task.getEnd(), task.getDuration(), task.getNotes(), task.getPercentComplete(), task.getPriority(),
					task.getConstraintType(), task.getConstraintDate(), task.getDeadline(), predecessors, assignments));
		}
		return result;
	}

	/**
	 * Issue #227/#268 regression: a .pod file's payload (the serialized
	 * {@link com.microproject.persistence.data.ProjectData}) must be deterministic across
	 * consecutive load/save round-trips. Previously the local id counter
	 * (LocalSession.localSeed) advanced on every load and its minted values leaked
	 * into the saved file, so the output drifted by a handful of bytes each
	 * round-trip and the file kept growing. After the fix the counter is reset to a
	 * fixed base at the start of each local document load, making every load produce
	 * identical internal ids.
	 *
	 * The test exercises serialize -> deserialize -> serialize idempotency on the
	 * *payload* (what actually round-trips through load), not the whole .pod file:
	 * the on-disk format also embeds a live-generated MSPDI XML trailer (produced by
	 * the external mpxj library) which legitimately carries a current timestamp and
	 * is therefore expected to differ between saves. Comparing the ProjectData
	 * payload isolates the real determinism guarantee. The serializer must also
	 * synchronize deferred late dates before capturing task state.
	 */
	@Test
	public void podSaveIsByteStableAcrossConsecutiveRoundTrips() throws Exception {
		File source = findSample("June_1_sample.pod");
		Project p0 = load(source);

		File f1 = File.createTempFile("cal-rt1", ".pod");
		f1.deleteOnExit();
		LocalFileImporter e1 = new LocalFileImporter();
		e1.setFileName(f1.getAbsolutePath());
		e1.setProject(p0);
		e1.exportFile();

		Project p1 = load(f1);
		File f2 = File.createTempFile("cal-rt2", ".pod");
		f2.deleteOnExit();
		LocalFileImporter e2 = new LocalFileImporter();
		e2.setFileName(f2.getAbsolutePath());
		e2.setProject(p1);
		e2.exportFile();

		Project p2 = load(f2);
		assertEquals(snapshot(p1), snapshot(p2), "task states must stabilize after one full save/reload cycle");
		assertEquals(workWeekSignature(p1),
				workWeekSignature(p2), "effective Work Week rules must stabilize after one full save/reload cycle");

		// The real round-trip determinism guarantee: serializing the two loaded
		// projects back to their ProjectData payloads must be bit-for-bit identical.
		// Do not read late dates here: serialization must synchronize deferred
		// backward calculation before capturing the payload.
		Serializer serializer = new Serializer();
		byte[] payload1 = serializeProjectData(serializer, p1);
		byte[] payload2 = serializeProjectData(serializer, p2);
		assertEquals(java.util.Arrays.toString(payload1),
				java.util.Arrays.toString(payload2), "consecutive .pod payloads must be byte-identical (issue #227/#268)");

		// created timestamp must survive the round-trip unchanged (issue #227)
		assertEquals(p0.getCreated().getTime(),
				p2.getCreated().getTime(), "created timestamp must survive round-trip (issue #227)");
		assertEquals(p0.getWorkCalendar().getUniqueId(),
				p2.getWorkCalendar().getUniqueId(), "work calendar uniqueId must survive round-trip (issue #268)");
	}

	private static byte[] serializeProjectData(Serializer serializer, Project project) throws Exception {
		ProjectData data = serializer.serializeProject(project);
		java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
		try (java.io.ObjectOutputStream oos = new java.io.ObjectOutputStream(baos)) {
			oos.writeObject(data);
		}
		return baos.toByteArray();
	}

	private static final class TaskState {
		private final String name;
		private final String parentName;
		private final long start;
		private final long end;
		private final long duration;
		private final String notes;
		private final double percentComplete;
		private final int priority;
		private final int constraintType;
		private final long constraintDate;
		private final long deadline;
		private final List<String> predecessors;
		private final List<String> assignments;

		private TaskState(String name, String parentName, long start, long end, long duration, String notes,
				double percentComplete, int priority, int constraintType, long constraintDate, long deadline,
				List<String> predecessors, List<String> assignments) {
			this.name = name;
			this.parentName = parentName;
			this.start = start;
			this.end = end;
			this.duration = duration;
			this.notes = notes;
			this.percentComplete = percentComplete;
			this.priority = priority;
			this.constraintType = constraintType;
			this.constraintDate = constraintDate;
			this.deadline = deadline;
			this.predecessors = predecessors;
			this.assignments = assignments;
		}

		@Override
		public boolean equals(Object value) {
			if (!(value instanceof TaskState)) return false;
			TaskState other = (TaskState) value;
			return name.equals(other.name) && java.util.Objects.equals(parentName, other.parentName)
					&& start == other.start && end == other.end && duration == other.duration
					&& java.util.Objects.equals(notes, other.notes)
					&& Double.compare(percentComplete, other.percentComplete) == 0 && priority == other.priority
					&& constraintType == other.constraintType && constraintDate == other.constraintDate
					&& deadline == other.deadline && predecessors.equals(other.predecessors)
					&& assignments.equals(other.assignments);
		}

		@Override
		public int hashCode() {
			return name.hashCode();
		}

		@Override
		public String toString() {
			return name + "[parent=" + parentName + "," + start + "," + end + "," + duration + ","
					+ percentComplete + "," + priority + "," + predecessors + "," + assignments + "]";
		}
		}
}
