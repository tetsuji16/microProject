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
package com.microproject.ui.view.views;

import java.util.Iterator;
import java.util.SortedSet;
import java.util.TreeSet;

import com.microproject.configuration.Settings;
import com.microproject.view.configuration.GraphicConfiguration;
import com.microproject.model.snapshot.DataSnapshot;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;

/**
 * Gantt row sizing shared by the screen, print and SVG output. Only shown baselines take space, and
 * they are packed in baseline-number order; the first one fits below the task bar (#2984).
 */
public final class GanttRowHeight {
	private GanttRowHeight() {
	}

	/** Distinct numbers of the baselines saved by any task of the project. */
	public static SortedSet<Integer> savedBaselines(Project project) {
		SortedSet<Integer> baselines = new TreeSet<>();
		for (Iterator<Task> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			Task task = tasks.next();
			int current = Snapshottable.CURRENT.intValue();
			for (int baseline = 0; baseline < Settings.numGanttBaselines(); baseline++) {
				if (baseline == current) {
					continue;
				}
				DataSnapshot snapshot = task.getSnapshot(Integer.valueOf(baseline));
				if (snapshot != null) {
					baselines.add(Integer.valueOf(baseline));
				}
			}
		}
		return baselines;
	}

	/** Position of a baseline bar, counted from the top, among the saved baselines. */
	public static int slotOf(SortedSet<Integer> savedBaselines, int baselineNumber) {
		return savedBaselines.headSet(Integer.valueOf(baselineNumber)).size();
	}

	public static int calculate(Project project, boolean baselinesShown) {
		GraphicConfiguration configuration = GraphicConfiguration.getInstance();
		return heightFor(baselinesShown ? savedBaselines(project).size() : 0, configuration.getRowHeight(),
				configuration.getGanttBarYOffset(), configuration.getGanttBarHeight(), configuration.getBaselineHeight());
	}

	static int heightFor(int shownBaselines, int rowHeight, int barYOffset, int barHeight, int baselineHeight) {
		return rowHeight + Math.max(0, barYOffset + barHeight + shownBaselines * baselineHeight - rowHeight);
	}
}
