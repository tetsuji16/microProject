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
package com.microproject.model.assignment;

import java.util.HashMap;
import java.util.Map;

/**
 * The transient profile values an assignment read from MSPDI or MPO and keeps until the user edits it
 * (#2597, part of #1872): the assignment-only baseline scalars per baseline slot, and whether a running
 * schedule edit must keep the imported timephased work instead of dropping it. The class owns the rule
 * for when these values are kept and when they are dropped; {@link Assignment} only delegates.
 * Nothing here is serialized, so the POD wire shape does not change.
 */
final class AssignmentImportedProfile {
	private Map<Integer, Assignment.BaselineValues> baselineValues;
	private boolean preservingTimephasedWork;

	AssignmentImportedProfile copy() {
		AssignmentImportedProfile copy = new AssignmentImportedProfile();
		copy.baselineValues = baselineValues == null ? null : new HashMap<>(baselineValues);
		copy.preservingTimephasedWork = preservingTimephasedWork;
		return copy;
	}

	/** Keeps the baseline scalars read from a file for {@code slot}, replacing any earlier ones. */
	void putBaselineValues(int slot, Long start, Long finish, Long work) {
		if (baselineValues == null)
			baselineValues = new HashMap<>();
		baselineValues.put(Integer.valueOf(slot), new Assignment.BaselineValues(start, finish, work));
	}

	/** The baseline scalars read from a file for {@code slot}, or null when none are kept. */
	Assignment.BaselineValues baselineValues(int slot) {
		return baselineValues == null ? null : baselineValues.get(Integer.valueOf(slot));
	}

	/** Drops the baseline scalars of {@code slot}, as when a task snapshot replaces that baseline. */
	void dropBaselineValues(int slot) {
		if (baselineValues == null)
			return;
		baselineValues.remove(Integer.valueOf(slot));
		if (baselineValues.isEmpty())
			baselineValues = null;
	}

	/** True while no edit asked to keep them: a schedule edit then drops the imported timephased work. */
	boolean dropsTimephasedWorkOnEdit() {
		return !preservingTimephasedWork;
	}

	/** Runs {@code mutation} so that the schedule edits inside it keep the imported timephased work. */
	void preserveTimephasedWorkDuring(Runnable mutation) {
		boolean previous = preservingTimephasedWork;
		preservingTimephasedWork = true;
		try {
			mutation.run();
		} finally {
			preservingTimephasedWork = previous;
		}
	}
}
