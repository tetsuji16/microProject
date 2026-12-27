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

import java.util.Collection;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleUnaryOperator;

import javax.swing.SwingUtilities;

import com.microproject.model.assignment.Assignment;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.ui.view.timescale.ScaledScrollPane;
import com.microproject.model.resource.Resource;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;

/** Shared view-only range resolution and zoom behavior for selected tasks. */
public final class SelectedTasksTimescaleZoom {
	private static final long MINIMUM_RANGE_MILLIS = 86_400_000L;
	/** Shown from the project start while there is nothing to fit (issue #3136). */
	private static final long UNSCHEDULED_RANGE_MILLIS = 28 * MINIMUM_RANGE_MILLIS;
	/** Blank space kept before the project start and after the project end on a chart. */
	private static final int CHART_MARGIN = 16;

	/** What a chart draws beside its bars; the right edge is in the pixel coordinates given by {@code toX}. */
	@FunctionalInterface
	public interface BarContent {
		double rightEdge(int viewportWidth, DoubleUnaryOperator toX);

		/** The first time the chart draws something at, no later than the project start. */
		default long firstTime(long projectStart) {
			return projectStart;
		}
	}

	private SelectedTasksTimescaleZoom() {
	}

	static DateRange resolve(Collection<?> selected) {
		if (selected == null || selected.isEmpty())
			return null;
		long[] span = { Long.MAX_VALUE, Long.MIN_VALUE };
		for (Object value : selected)
			accumulate(value, span);
		return span[0] == Long.MAX_VALUE ? null : new DateRange(span[0], span[1]);
	}

	/** Document-derived: task rows use task dates, assignment rows their own dates, resource rows their assignments' span. */
	private static void accumulate(Object value, long[] span) {
		if (value instanceof Project project) {
			include(project.getStart(), project.getEnd(), span);
		} else if (value instanceof Task task) {
			include(task.getStart(), task.getEnd(), span);
		} else if (value instanceof Assignment assignment) {
			if (!include(assignment.getStart(), assignment.getEnd(), span) && assignment.getTask() != null)
				include(assignment.getTask().getStart(), assignment.getTask().getEnd(), span);
		} else if (value instanceof Resource resource && resource.getAssignments() != null) {
			for (Object assigned : resource.getAssignments())
				if (assigned instanceof Assignment assignment)
					accumulate(assignment, span);
		}
	}

	private static boolean include(long start, long end, long[] span) {
		if (start <= 0 || end < start)
			return false;
		span[0] = Math.min(span[0], start);
		span[1] = Math.max(span[1], end);
		return true;
	}

	/** Entire Project for a chart with bars: also keeps the text right of the bars and side margins in view. */
	static boolean zoomProject(Project project, CoordinatesConverter coord, ScaledScrollPane scrollPane,
			BarContent barContent, BooleanSupplier stillValid) {
		return project != null
				&& zoom(java.util.List.of(project), coord, scrollPane, barContent, stillValid);
	}

	/** True while the project and what the chart draws beside its bars are inside the visible chart. */
	static boolean isProjectVisible(Project project, CoordinatesConverter coord, ScaledScrollPane scrollPane,
			BarContent barContent) {
		DateRange range = resolve(java.util.List.of(project));
		if (range == null)
			return true;
		var viewport = scrollPane.getViewport();
		int left = viewport.getViewPosition().x;
		int width = viewport.getExtentSize().width;
		double right = Math.max(coord.toX(range.end()), barContent.rightEdge(width, time -> coord.toX(time)));
		return Math.floor(coord.toX(barContent.firstTime(range.start()))) >= left && Math.floor(right) <= left + width;
	}

	/** Zoom Entire Project: fits the whole project span (Microsoft ZoomTimescale Entire Project). */
	static boolean zoomProject(Project project, CoordinatesConverter coord, ScaledScrollPane scrollPane) {
		return project != null && zoom(java.util.List.of(project), coord, scrollPane);
	}

	static boolean zoomProject(Project project, CoordinatesConverter coord, ScaledScrollPane scrollPane,
			BooleanSupplier stillValid) {
		return project != null && zoom(java.util.List.of(project), coord, scrollPane, null, stillValid);
	}

	static boolean canZoomProject(Project project) {
		return project != null && canZoom(java.util.List.of(project));
	}

	static boolean canZoom(Collection<?> selected) {
		return resolve(selected) != null;
	}

	static boolean zoom(Collection<?> selected, CoordinatesConverter coord, ScaledScrollPane scrollPane) {
		return zoom(selected, coord, scrollPane, null, () -> true);
	}

	/** {@code barContent} is null for views that fit the bare date range. */
	private static boolean zoom(Collection<?> selected, CoordinatesConverter coord, ScaledScrollPane scrollPane,
			BarContent barContent, BooleanSupplier stillValid) {
		DateRange range = resolve(selected);
		if (range == null || coord == null || scrollPane == null)
			return false;
		int viewportWidth = scrollPane.getViewport().getExtentSize().width;
		if (viewportWidth <= 0)
			return false;
		var manager = coord.getTimescaleManager();
		int margin = barContent == null ? 0 : CHART_MARGIN;
		boolean unscheduled = barContent != null && range.end() <= range.start();
		long minimumEnd = range.start() + (unscheduled ? UNSCHEDULED_RANGE_MILLIS : MINIMUM_RANGE_MILLIS);
		long fitEnd = Math.max(range.end(), minimumEnd);
		long fitStart = barContent == null ? range.start() : barContent.firstTime(range.start());
		int targetScale = manager.getScaleCount() - 1;
		for (int scale = 0; scale < manager.getScaleCount(); scale++) {
			var candidate = manager.getScale(scale);
			double startX = candidate.toX(fitStart - coord.getOrigin());
			double endX = candidate.toX(fitEnd - coord.getOrigin());
			int left = (int) Math.floor(startX) - margin;
			double right = endX + margin;
			if (barContent != null)
				right = Math.max(right, barContent.rightEdge(viewportWidth,
						time -> candidate.toX(time - coord.getOrigin())));
			int firstLeftThatCoversEnd = (int) Math.ceil(right - viewportWidth);
			if (firstLeftThatCoversEnd <= left) {
				targetScale = scale;
				break;
			}
		}
		coord.zoomTo(targetScale);
		if (barContent != null) {
			// The chart must be wide enough to scroll to the margin and to draw the last label.
			coord.ensureRangeIncludes((long) coord.toTime(coord.toX(fitStart) - margin), 0);
			double right = Math.max(coord.toX(fitStart) - margin + viewportWidth,
					barContent.rightEdge(viewportWidth, time -> coord.toX(time)));
			coord.ensureRangeIncludes((long) coord.toTime(right), 0);
		}
		SwingUtilities.invokeLater(() -> {
			if (stillValid.getAsBoolean() && scrollPane.getViewport() != null) {
				if (barContent != null)
					scrollPane.validate();
				scrollPane.getHorizontalScrollBar().setValue(Math.max(0,
						(int) Math.floor(coord.toX(fitStart)) - margin));
			}
		});
		return true;
	}

	static DateRange visibleRange(CoordinatesConverter coord, ScaledScrollPane scrollPane) {
		if (coord == null || scrollPane == null)
			return null;
		var viewport = scrollPane.getViewport();
		int left = viewport.getViewPosition().x;
		return new DateRange((long) coord.toTime(left),
				(long) coord.toTime(left + viewport.getExtentSize().width));
	}

	public record DateRange(long start, long end) {
	}
}
