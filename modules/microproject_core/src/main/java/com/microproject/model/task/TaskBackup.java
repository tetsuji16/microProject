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

import java.util.ArrayList;

public class TaskBackup {
	TaskSnapshotBackup snapshot;
	boolean estimated;
	boolean manuallyScheduled;
	int constraintType;
	long manualStart, manualFinish;
	ManualScheduleText manualScheduleText;
	int durationDisplayUnit, snapshotDurationDisplayUnit;
	Long importedUnassignedWork;
	Double importedPercentComplete, importedPercentWorkComplete;
	double percentWorkCompleteOverride;
	ArrayList<TaskSplitInterval> taskSplitIntervals;
	ArrayList<TaskSplitInterval> manualTaskSplitIntervals;
	ArrayList<TaskSplitInterval> levelingTaskSplitIntervals;
	ArrayList<TaskSplitInterval> importedTaskSplitIntervals;
	NormalTask.SplitRelocation splitRelocation;
	long windowEarlyStart,windowEarlyFinish,windowLateStart,windowLateFinish,actualStart;

	/** The live scheduler may mutate restored assignment details in place. */
	TaskBackup copyForProgressReplay() {
		TaskBackup copy = new TaskBackup();
		if (snapshot != null) {
			ArrayList<Object> details = new ArrayList<>();
			for (Object detail : snapshot.getAssignmentDetails())
				details.add(((com.microproject.model.assignment.AssignmentDetail) detail).backupDetail());
			copy.snapshot = new TaskSnapshotBackup(snapshot.getCurrentSchedule(), details);
		}
		copy.estimated = estimated;
		copy.manuallyScheduled = manuallyScheduled;
		copy.constraintType = constraintType;
		copy.manualStart = manualStart;
		copy.manualFinish = manualFinish;
		copy.manualScheduleText = manualScheduleText;
		copy.durationDisplayUnit = durationDisplayUnit;
		copy.snapshotDurationDisplayUnit = snapshotDurationDisplayUnit;
		copy.importedUnassignedWork = importedUnassignedWork;
		copy.importedPercentComplete = importedPercentComplete;
		copy.importedPercentWorkComplete = importedPercentWorkComplete;
		copy.percentWorkCompleteOverride = percentWorkCompleteOverride;
		copy.taskSplitIntervals = taskSplitIntervals;
		copy.manualTaskSplitIntervals = manualTaskSplitIntervals;
		copy.levelingTaskSplitIntervals = levelingTaskSplitIntervals;
		copy.importedTaskSplitIntervals = importedTaskSplitIntervals;
		copy.splitRelocation = splitRelocation;
		copy.windowEarlyStart = windowEarlyStart;
		copy.windowEarlyFinish = windowEarlyFinish;
		copy.windowLateStart = windowLateStart;
		copy.windowLateFinish = windowLateFinish;
		copy.actualStart = actualStart;
		return copy;
	}

	
}
