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

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

import com.microproject.model.assignment.timesheet.AssignmentWorkflowState;
import com.microproject.model.assignment.timesheet.TimesheetStatus;

/**
 * The timesheet workflow state of one assignment (#2598): its timesheet status code, the time of the
 * last integrated timesheet update, the workflow mask and whether the assignment itself is the
 * timesheet copy. The state is transient; {@link Assignment} keeps it out of the serialized form.
 */
final class AssignmentTimesheetState {
	private int status;
	private long lastUpdate;
	private int workflowMask;
	private boolean timesheetAssignment;

	private AssignmentTimesheetState(int status, long lastUpdate, int workflowMask, boolean timesheetAssignment) {
		this.status = status;
		this.lastUpdate = lastUpdate;
		this.workflowMask = workflowMask;
		this.timesheetAssignment = timesheetAssignment;
	}

	/** The state of a newly created assignment: no timesheet data and the NEW workflow flag. */
	static AssignmentTimesheetState created() {
		return new AssignmentTimesheetState(TimesheetStatus.Kind.NO_DATA.code(), 0L,
			AssignmentWorkflowState.Kind.NEW.mask(), false);
	}

	/**
	 * The state of an assignment read back from a serialized project. The values were never written,
	 * so every field starts at Java's default, as the former transient fields did after deserialization.
	 */
	static AssignmentTimesheetState deserialized() {
		return new AssignmentTimesheetState(0, 0L, 0, false);
	}

	AssignmentTimesheetState copy() {
		return new AssignmentTimesheetState(status, lastUpdate, workflowMask, timesheetAssignment);
	}

	int status() {
		return status;
	}

	TimesheetStatus.Kind statusKind() {
		return TimesheetStatus.Kind.fromCodeOrNull(status);
	}

	void setStatus(int status) {
		this.status = status;
	}

	void setStatus(TimesheetStatus.Kind status) {
		this.status = Objects.requireNonNull(status, "timesheetStatus").code();
	}

	long lastUpdate() {
		return lastUpdate;
	}

	void setLastUpdate(long lastUpdate) {
		this.lastUpdate = lastUpdate;
	}

	int workflowMask() {
		return workflowMask;
	}

	EnumSet<AssignmentWorkflowState.Kind> workflowKinds() {
		return AssignmentWorkflowState.kindsFromMask(workflowMask);
	}

	void setWorkflowMask(int workflowMask) {
		this.workflowMask = workflowMask;
	}

	void setWorkflowKinds(Set<AssignmentWorkflowState.Kind> kinds) {
		this.workflowMask = AssignmentWorkflowState.maskFromKinds(kinds);
	}

	boolean isTimesheetAssignment() {
		return timesheetAssignment;
	}

	void setTimesheetAssignment(boolean timesheetAssignment) {
		this.timesheetAssignment = timesheetAssignment;
	}

	/** True unless the status is exactly {@code status}; an unknown code counts as different. */
	boolean statusIsNot(TimesheetStatus.Kind status) {
		return statusKind() != status;
	}

	/** Validated timesheet data waits to be integrated into the plan. */
	boolean isValidated() {
		return statusKind() == TimesheetStatus.Kind.VALIDATED;
	}

	/** Records that validated timesheet data was integrated at {@code updateTime}. */
	void markIntegrated(long updateTime) {
		setStatus(TimesheetStatus.Kind.INTEGRATED);
		lastUpdate = updateTime;
	}

	/** Any trace of a timesheet: this copy itself, an integrated update or a status other than no data. */
	boolean hasHistory() {
		return timesheetAssignment || lastUpdate != 0L || status != TimesheetStatus.Kind.NO_DATA.code();
	}
}
