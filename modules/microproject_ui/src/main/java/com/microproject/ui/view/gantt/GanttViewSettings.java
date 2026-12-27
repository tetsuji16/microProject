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
package com.microproject.ui.view.gantt;

import java.awt.Color;
import java.util.Set;

import com.microproject.model.task.Task;
import com.microproject.model.task.TaskPathAnalyzer;
import com.microproject.preference.GlobalPreferences;
import com.microproject.view.configuration.GanttBarFormatOverrides;

/**
 * How one Gantt chart is formatted. The screen chart and every printed, PDF or image copy of it read
 * this same value, so a new setting added here reaches the paper without being copied by hand.
 * Selection, search and change highlights are screen state and do not belong here.
 *
 * <p>Null colours and a null default bar colour or milestone shape mean the palette default.
 */
public record GanttViewSettings(
		boolean gridLinesVisible, Color gridLineColor,
		boolean projectStartLineVisible, int projectLineStyle, Color projectLineColor,
		boolean statusDateLineVisible, int statusDateLineStyle, Color statusDateLineColor,
		boolean currentDateLineVisible, int currentDateLineStyle, Color currentDateLineColor,
		boolean timescaleMajorLineVisible, int timescaleMajorLineStyle, Color timescaleMajorLineColor,
		boolean timescaleMinorLineVisible, int timescaleMinorLineStyle, Color timescaleMinorLineColor,
		boolean nonWorkingBoundaryVisible, int nonWorkingBoundaryStyle, Color nonWorkingBoundaryColor,
		boolean baselineVisible, boolean criticalTasksVisible, boolean slackVisible, boolean slippageVisible,
		boolean ccpmBuffersVisible, boolean lateTasksVisible, TaskPathAnalyzer.Kind taskPathKind, Set<Task> taskPathTasks,
		boolean trackingBarStyle, GanttBarColorScheme barColorScheme, String formatViewName,
		boolean progressLineEnabled, String annotationFieldId, String annotationPosition,
		Integer defaultTaskBarColor, String defaultMilestoneShape) {

	/** The formatting of a chart nobody has formatted. */
	public static final GanttViewSettings DEFAULT = new GanttViewSettings(
			Gantt.DEFAULT_GRID_LINES_VISIBLE, null,
			true, 5, null,
			true, 7, null,
			true, 7, null,
			false, 0, null,
			false, 7, null,
			false, 7, null,
			true, true, false, false,
			false, false, null, Set.of(),
			false, GanttBarColorScheme.DEFAULT, GanttBarFormatOverrides.STANDARD_VIEW,
			false, null, GlobalPreferences.GANTT_BAR_TEXT_POSITION_AUTO,
			null, null);

	public boolean isAnnotationHidden() {
		return Gantt.ANNOTATION_FIELD_HIDDEN.equals(annotationFieldId);
	}

	GanttViewSettings withGridLinesVisible(boolean visible) {
		return new GanttViewSettings(visible, gridLineColor,
				projectStartLineVisible, projectLineStyle, projectLineColor,
				statusDateLineVisible, statusDateLineStyle, statusDateLineColor,
				currentDateLineVisible, currentDateLineStyle, currentDateLineColor,
				timescaleMajorLineVisible, timescaleMajorLineStyle, timescaleMajorLineColor,
				timescaleMinorLineVisible, timescaleMinorLineStyle, timescaleMinorLineColor,
				nonWorkingBoundaryVisible, nonWorkingBoundaryStyle, nonWorkingBoundaryColor,
				baselineVisible, criticalTasksVisible, slackVisible, slippageVisible,
				ccpmBuffersVisible, lateTasksVisible, taskPathKind, taskPathTasks,
				trackingBarStyle, barColorScheme, formatViewName,
				progressLineEnabled, annotationFieldId, annotationPosition,
				defaultTaskBarColor, defaultMilestoneShape);
	}

	GanttViewSettings withBaselineVisible(boolean visible) {
		return new GanttViewSettings(gridLinesVisible, gridLineColor,
				projectStartLineVisible, projectLineStyle, projectLineColor,
				statusDateLineVisible, statusDateLineStyle, statusDateLineColor,
				currentDateLineVisible, currentDateLineStyle, currentDateLineColor,
				timescaleMajorLineVisible, timescaleMajorLineStyle, timescaleMajorLineColor,
				timescaleMinorLineVisible, timescaleMinorLineStyle, timescaleMinorLineColor,
				nonWorkingBoundaryVisible, nonWorkingBoundaryStyle, nonWorkingBoundaryColor,
				visible, criticalTasksVisible, slackVisible, slippageVisible,
				ccpmBuffersVisible, lateTasksVisible, taskPathKind, taskPathTasks,
				trackingBarStyle, barColorScheme, formatViewName,
				progressLineEnabled, annotationFieldId, annotationPosition,
				defaultTaskBarColor, defaultMilestoneShape);
	}
}
