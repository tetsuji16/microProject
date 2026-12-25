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

import java.lang.reflect.InvocationTargetException;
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

/** Timephased work left by ordinary edits, with its rounding remainders, saves to MPO (#3248). */
class TimephasedSaveMatrixTest {
	private static final long HOUR = 3_600_000L;
	private int saved;

	@TempDir Path directory;
	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();

	private enum Edit { PROGRESS, FRACTIONAL_WORK, WORK_CELL, ACTUAL_CELL }

	/** The writer accepts every combination; whether each one reopens is covered below for the issue's operations. */
	@ParameterizedTest
	@EnumSource(Edit.class)
	void everyCombinationSaves(Edit edit) {
		List<String> refused = new ArrayList<>();
		for (var contour : ContourTypes.Kind.values()) {
			if (contour == ContourTypes.Kind.CONTOURED) continue;
			for (double units : new double[] { 1D, 1D / 3D, 2D / 3D })
				for (double percent : new double[] { 0D, 0.33D, 0.5D, 1D })
					for (boolean split : new boolean[] { false, true })
						for (long delay : new long[] { 0L, 7 * HOUR / 3 }) {
							try {
								save(edit(edit, contour, units, percent, split, delay));
							} catch (Exception e) {
								refused.add(contour + " u=" + units + " p=" + percent + " split=" + split + " d=" + delay + ": " + e);
							}
						}
		}
		assertEquals(List.of(), refused);
	}

	@ParameterizedTest
	@CsvSource({ "FRACTIONAL_WORK,PLATEAU,1,0.33", "FRACTIONAL_WORK,PLATEAU,1,0.5",
		"WORK_CELL,FRONT_LOADED,0.3333333333333333,0", "WORK_CELL,FRONT_LOADED,0.6666666666666666,0.5",
		"WORK_CELL,EARLY_PEAK,0.3333333333333333,0.33", "WORK_CELL,EARLY_PEAK,0.6666666666666666,0",
		"ACTUAL_CELL,FRONT_LOADED,0.6666666666666666,0", "ACTUAL_CELL,EARLY_PEAK,0.3333333333333333,0.5" })
	void theReportedOperationsReopenUnchanged(Edit edit, ContourTypes.Kind contour, double units, double percent)
			throws Exception {
		Project project = edit(edit, contour, units, percent, false, 0L);
		var expected = values(project);

		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(save(project).toString());
		reader.importFile();
		opened.open(reader.getProject());

		assertEquals(expected, values(reader.getProject()));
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

	private Project edit(Edit edit, ContourTypes.Kind contour, double units, double percent, boolean split, long delay)
			throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("matrix", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("matrix");
		task.setDuration(5 * 8 * HOUR);
		ResourceImpl resource = pool.newResourceInstance();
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
		return project;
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

	/** Dates are compared to the second, the precision of the MSPDI dates inside an MPO file. */
	private static List<Object> values(Project project) {
		var task = (NormalTask) project.getTasks().stream().filter(t -> "matrix".equals(t.getName()))
			.findFirst().orElseThrow();
		var a = (Assignment) task.getRealAssignments().getFirst();
		return List.of(task.getStart() / 1000, task.getEnd() / 1000, a.getStart() / 1000, a.getEnd() / 1000, a.getStop() / 1000,
			Duration.millis(a.getWork(null)), Duration.millis(a.getActualWork(null)), Duration.millis(a.getRemainingWork()),
			Math.round(a.getCost(null) * 100D), Math.round(a.getActualCost(null) * 100D));
	}
}
