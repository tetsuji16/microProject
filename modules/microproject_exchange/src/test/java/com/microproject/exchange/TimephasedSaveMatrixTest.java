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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import javax.xml.parsers.DocumentBuilderFactory;

import com.microproject.configuration.Configuration;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.datatype.Duration;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.assignment.contour.ContourTypes;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.timescale.TimeInterval;
import com.microproject.undo.DataFactoryUndoController;

/** Timephased work left by ordinary edits, with its rounding remainders, saves to MPO and reopens (#3248, #3278). */
class TimephasedSaveMatrixTest {
	private static final long HOUR = 3_600_000L;
	private int saved;

	@TempDir Path directory;
	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();

	private enum Edit { PROGRESS, FRACTIONAL_WORK, WORK_CELL, ACTUAL_CELL }

	/** One file per edit holds a task for every combination. */
	@ParameterizedTest
	@EnumSource(Edit.class)
	void everyCombinationReopensUnchanged(Edit edit) throws Exception {
		Fixture fixture = fixture();
		List<String> names = new ArrayList<>();
		for (var contour : ContourTypes.Kind.values()) {
			if (contour == ContourTypes.Kind.CONTOURED) continue;
			for (double units : new double[] { 1D, 1D / 3D, 2D / 3D })
				for (double percent : new double[] { 0D, 0.33D, 0.5D, 1D })
					for (boolean split : new boolean[] { false, true })
						for (long delay : new long[] { 0L, 7 * HOUR / 3 }) {
							String name = contour + " u=" + units + " p=" + percent + " split=" + split + " d=" + delay;
							names.add(name);
							add(fixture, name, edit, contour, units, percent, split, delay);
						}
		}
		Project reopened = reopen(save(fixture.project()));

		List<String> changed = new ArrayList<>();
		for (String name : names) {
			List<Long> expected = values(fixture.project(), name);
			List<Long> actual = values(reopened, name);
			// The model truncates RemainingWork to a millisecond apart from Work and ActualWork, so only
			// this value may come back 1 ms away.
			if (Math.abs(expected.get(REMAINING) - actual.get(REMAINING)) <= 1L) actual.set(REMAINING, expected.get(REMAINING));
			if (!expected.equals(actual)) changed.add(name + ": " + expected + " -> " + actual);
		}
		assertEquals(List.of(), changed);
	}

	@ParameterizedTest
	@CsvSource({ "Value,PT9H0M0S", "Start,1970-01-05T08:00:00" })
	void aRowThatDisagreesWithItsAssignmentIsStillRefused(String element, String corrupted) throws Exception {
		Fixture fixture = fixture();
		add(fixture, "corrupt", Edit.WORK_CELL, ContourTypes.Kind.FRONT_LOADED, 1D / 3D, 0.5D, false, 0L);
		Path file = save(fixture.project());
		String xml = new String(MpoArchives.entries(file).get(MpoFileImporter.PROJECT_ENTRY), StandardCharsets.UTF_8);
		int row = xml.indexOf("<TimephasedData>", xml.indexOf("<Assignment>"));
		int from = xml.indexOf("<" + element + ">", row) + element.length() + 2;
		int to = xml.indexOf("</" + element + ">", from);
		Path corrupt = directory.resolve("corrupt.mpo");
		MpoArchives.rewrite(file, corrupt, MpoFileImporter.PROJECT_ENTRY,
			(xml.substring(0, from) + corrupted + xml.substring(to)).getBytes(StandardCharsets.UTF_8));

		Throwable refusal = assertThrows(Exception.class, () -> reopen(corrupt));
		while (refusal.getCause() != null) refusal = refusal.getCause();
		assertTrue(refusal.getMessage().startsWith("Custom MSPDI "), refusal.toString());
	}

	@ParameterizedTest
	@CsvSource({ "2030-03-04T17:00:00,true", "2030-03-04T17:00:01,false" })
	void aWrittenRowMatchesItsSourceToTheSecondOnly(String writtenFinish, boolean accepted) throws Exception {
		var document = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
		var assignment = document.createElement("Assignment");
		var row = document.createElement("TimephasedData");
		assignment.appendChild(row);
		for (String[] child : new String[][] { { "Type", "1" }, { "Start", "2030-03-04T08:00:00" },
				{ "Finish", writtenFinish }, { "Unit", "2" }, { "Value", "PT8H0M0S" } }) {
			var element = document.createElement(child[0]);
			element.setTextContent(child[1]);
			row.appendChild(element);
		}
		var rowType = Class.forName(MSPDISerializer.class.getName() + "$ExactWorkRow");
		var constructor = rowType.getDeclaredConstructor(long.class, long.class, long.class);
		constructor.setAccessible(true);
		Object source = constructor.newInstance(wallTime("2030-03-04T08:00:00"), wallTime("2030-03-04T17:00:00") + 667L,
			8 * HOUR);
		var normalize = MSPDISerializer.class.getDeclaredMethod("normalizeTimedAssignmentWorkRows",
			org.w3c.dom.Element.class, List.class, List.class);
		normalize.setAccessible(true);
		Executable call = () -> normalize.invoke(new MSPDISerializer(), assignment, List.of(), List.of(source));

		if (accepted)
			assertDoesNotThrow(call);
		else
			assertThrows(InvocationTargetException.class, call);
	}

	private static long wallTime(String value) {
		return LocalDateTime.parse(value).toInstant(ZoneOffset.UTC).toEpochMilli();
	}

	private record Fixture(Project project, ResourcePool pool) {
	}

	private Fixture fixture() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("matrix", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		return new Fixture(project, pool);
	}

	private void add(Fixture fixture, String name, Edit edit, ContourTypes.Kind contour, double units,
			double percent, boolean split, long delay) throws Exception {
		Project project = fixture.project();
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.setDuration(5 * 8 * HOUR);
		ResourceImpl resource = fixture.pool().newResourceInstance();
		resource.setName("worker");
		Configuration.getFieldFromId("Field.standardRate").setText(resource, "10/h", null);
		Assignment assignment = AssignmentService.getInstance().newAssignment(task, resource, units, delay, this);
		project.recalculate();
		assignment.setWorkContourTypeKind(contour);
		project.recalculate();
		if (split) {
			long from = assignment.getEffectiveWorkCalendar().add(task.getStart(), 2 * 8 * HOUR, false);
			long to = assignment.getEffectiveWorkCalendar().add(from, 8 * HOUR, false);
			task.split(this, from, to);
			project.recalculate();
		}
		if (percent > 0D) {
			task.setPercentComplete(percent);
			project.recalculate();
		}
		if (edit == Edit.FRACTIONAL_WORK) {
			assignment.setWork(Duration.millis(assignment.getWork(null)) + 1_234_567L, null);
			project.recalculate();
		} else if (edit == Edit.WORK_CELL || edit == Edit.ACTUAL_CELL) {
			var calendar = assignment.getEffectiveWorkCalendar();
			long from = calendar.adjustInsideCalendar(assignment.getStart(), false);
			long to = calendar.add(from, 8 * HOUR, true);
			var context = new FieldContext();
			context.setInterval(new TimeInterval(from, to, "", from, to, ""));
			Configuration.getFieldFromId(edit == Edit.WORK_CELL ? "Field.work" : "Field.actualWork")
				.setText(assignment, "3h", context);
			project.recalculate();
		}
	}

	private Path save(Project project) throws Exception {
		Path file = directory.resolve("matrix" + saved++ + ".mpo");
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
		assertNotNull(writer.getCommittedNativeArchive());
		return file;
	}

	private Project reopen(Path file) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(file.toString());
		reader.importFile();
		opened.open(reader.getProject());
		return reader.getProject();
	}

	private static final int REMAINING = 7;

	/** Dates are compared to the second, the precision of the MSPDI dates inside an MPO file. */
	private static List<Long> values(Project project, String name) {
		var task = (NormalTask) project.getTasks().stream().filter(t -> name.equals(t.getName()))
			.findFirst().orElseThrow();
		var a = (Assignment) task.getRealAssignments().getFirst();
		return new ArrayList<>(List.of(task.getStart() / 1000, task.getEnd() / 1000, a.getStart() / 1000, a.getEnd() / 1000,
			a.getStop() / 1000, Duration.millis(a.getWork(null)), Duration.millis(a.getActualWork(null)),
			Duration.millis(a.getRemainingWork()), Math.round(a.getCost(null) * 100D),
			Math.round(a.getActualCost(null) * 100D)));
	}
}
