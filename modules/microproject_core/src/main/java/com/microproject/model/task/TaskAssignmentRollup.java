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
package com.microproject.model.task;

import java.util.function.ToLongFunction;

import com.microproject.association.Association;
import com.microproject.model.assignment.Assignment;

final class TaskAssignmentRollup {
	private TaskAssignmentRollup() {
	}

	static double mostLoadedLaborUnits(Iterable<Association> assignments) {
		double result = 0.0D;
		for (Association association : assignments)
			result = Math.max(result, ((Assignment) association).getLaborUnits());
		return result;
	}

	static long earliestResume(Iterable<Association> assignments) {
		return earliestDate(assignments, Assignment::getResume);
	}

	static long earliestStop(Iterable<Association> assignments) {
		return earliestDate(assignments, Assignment::getEarliestStop);
	}

	private static long earliestDate(Iterable<Association> assignments, ToLongFunction<Assignment> dateValue) {
		long earliest = Long.MAX_VALUE;
		for (Association association : assignments)
			earliest = Math.min(earliest, dateValue.applyAsLong((Assignment) association));
		return earliest;
	}
}
