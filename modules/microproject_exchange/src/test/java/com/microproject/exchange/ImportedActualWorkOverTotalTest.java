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

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.datatype.Duration;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.NormalTask;
import com.microproject.testsupport.OpenedProjectContext;

/** An imported assignment with more actual work than work keeps its progress (#3299). */
class ImportedActualWorkOverTotalTest {
	private static final long HOUR = 3_600_000L;

	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();

	@ParameterizedTest
	@CsvSource({ "4,12,4,16", "40,0,40,40", "40,8,40,48" })
	void theWorkHoldsTheStatedActualWork(int actual, int remaining, int expectedActual, int expectedWork)
			throws Exception {
		String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Project xmlns=\"http://schemas.microsoft.com/project\">"
			+ "<Name>p</Name><StartDate>2030-03-04T08:00:00</StartDate>"
			+ "<Tasks><Task><UID>1</UID><ID>1</ID><Name>t</Name><Start>2030-03-04T08:00:00</Start>"
			+ "<Finish>2030-03-05T17:00:00</Finish><Duration>PT16H0M0S</Duration></Task></Tasks>"
			+ "<Resources><Resource><UID>1</UID><ID>1</ID><Name>r</Name><Type>1</Type><MaxUnits>1</MaxUnits></Resource>"
			+ "</Resources><Assignments><Assignment><UID>1</UID><TaskUID>1</TaskUID><ResourceUID>1</ResourceUID>"
			+ "<Units>1</Units><Start>2030-03-04T08:00:00</Start><Finish>2030-03-05T17:00:00</Finish>"
			+ "<Work>PT16H0M0S</Work><ActualWork>PT" + actual + "H0M0S</ActualWork><RemainingWork>PT" + remaining
			+ "H0M0S</RemainingWork></Assignment></Assignments></Project>";

		var project = new MicrosoftImporter().loadProject(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
		opened.open(project);
		var assignment = (Assignment) ((NormalTask) project.getTasks().getFirst()).getAssignments().getFirst();

		assertEquals(expectedActual * HOUR, Duration.millis(assignment.getActualWork(null)), "actual work");
		assertEquals(expectedWork * HOUR, Duration.millis(assignment.getWork(null)), "work");
	}
}
