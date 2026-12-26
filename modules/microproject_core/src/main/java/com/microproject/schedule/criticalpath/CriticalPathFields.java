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
package com.microproject.schedule.criticalpath;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;

import com.microproject.configuration.Configuration;
import com.microproject.field.Field;

/** The fields whose change makes the critical path calculation run again. */
final class CriticalPathFields {
	private static final Logger logger = Logger.getLogger(CriticalPathFields.class.getName());
	static final List<String> INPUT_FIELD_IDS = List.of(
		"Field.finish",
		"Field.start",
		"Field.stop",
		"Field.resume",
		"Field.duration",
		"Field.actualFinish",
		"Field.actualStart",
		"Field.actualDuration",
		"Field.constraintDate",
		"Field.levelingDelay",
		"Field.remainingDuration",
		"Field.baseCalendar",
		"Field.constraintType",
		"Field.taskCalendar",
		"Field.effortDriven",
		"Field.ignoreResourceCalendar",
		"Field.dependencyType",
		"Field.lag",
		"Field.predecessors",
		"Field.successors",
		"Field.uniqueIdSuccessors",
		"Field.uniqueIdPredecessors",
		"Field.work",
		"Field.assignmentEntryRate",
		"Field.resourceNames");
	private static Set<Field> inputFields;

	private CriticalPathFields() { }

	/** Resolved on first use, because the field dictionary is loaded after this class. */
	static synchronized Set<Field> inputFields() {
		if (inputFields == null) {
			Set<Field> fields = new HashSet<>();
			for (String id : INPUT_FIELD_IDS) {
				Field field = Configuration.getFieldFromId(id);
				if (field == null)
					logger.severe("could not add input field (probably not yet implemented)" + id);
				else
					fields.add(field);
			}
			inputFields = Set.copyOf(fields);
		}
		return inputFields;
	}
}
