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
package com.microproject.ui.frame;

import java.util.List;

import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.undo.EditSupport;

import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheet;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ConstraintType;
import com.microproject.model.task.RecurringTaskGenerator;
import com.microproject.model.task.RecurringTaskSpec;

final class RecurringTaskInsertionService {
	void insertRecurringTasks(DocumentFrame frame, RecurringTaskSpec spec) {
		SelectionAnchor anchor = resolveAnchor(frame);
		insertRecurringTasks(
			frame.getProject(),
			frame.getTaskModel(),
			anchor.getNode(),
			frame.getUndoController() == null ? null : frame.getUndoController().getEditSupport(),
			spec);
	}

	Node insertRecurringTasks(Project project, NodeModel nodeModel, Node anchor, EditSupport editSupport, RecurringTaskSpec spec) {
		SelectionAnchor selectionAnchor = SelectionAnchor.from(anchor);
		// #2687: resolve the chosen calendar by its id before any edit, so a calendar removed meanwhile changes nothing.
		WorkCalendar seriesCalendar = resolveSeriesCalendar(spec);
		if (editSupport != null)
			editSupport.beginUpdate();
		try {
			Node summaryNode = createSummaryNode(project, spec);
			List<RecurringTaskGenerator.Occurrence> occurrences =
				RecurringTaskGenerator.generateOccurrences(spec,
						seriesCalendar == null ? project.getEffectiveWorkCalendar() : seriesCalendar);
			for (RecurringTaskGenerator.Occurrence occurrence : occurrences)
				summaryNode.add(createOccurrenceNode(project, spec, occurrence, seriesCalendar));
			// #2446: insert the summary and its occurrences as one tree through the model's paste path, which
			// registers every task with the document and the scheduler and records one undoable edit.
			Node parent = selectionAnchor.hasParent() ? selectionAnchor.getParent() : null;
			int position = selectionAnchor.hasParent() ? selectionAnchor.getPosition() : -1;
			nodeModel.paste(parent, List.of(summaryNode), position, NodeModel.NORMAL);
			project.recalculate();
			return summaryNode;
		} finally {
			if (editSupport != null)
				editSupport.endUpdate();
		}
	}

	private WorkCalendar resolveSeriesCalendar(RecurringTaskSpec spec) {
		Long calendarId = spec.getCalendarId();
		if (calendarId == null)
			return null;
		WorkCalendar calendar = CalendarService.getInstance().findBaseCalendar(calendarId.longValue());
		if (calendar == null)
			throw new IllegalArgumentException("Calendar " + calendarId + " is not available in this document");
		return calendar;
	}

	private Node createSummaryNode(Project project, RecurringTaskSpec spec) {
		return createTaskNode(project, spec.getName());
	}

	private Node createOccurrenceNode(Project project, RecurringTaskSpec spec, RecurringTaskGenerator.Occurrence occurrence,
			WorkCalendar seriesCalendar) {
		Node childNode = createTaskNode(project, spec.getName());
		NormalTask childTask = (NormalTask) childNode.getImpl();
		if (seriesCalendar != null)
			childTask.setTaskCalendar(seriesCalendar);
		configureOccurrence(project, childTask, spec, occurrence);
		return childNode;
	}

	private Node createTaskNode(Project project, String name) {
		NormalTask task = project.newStandaloneNormalTaskInstance();
		task.setName(name);
		return NodeFactory.getInstance().createNode(task);
	}

	/**
	 * Each occurrence keeps its date as a scheduling input that every recalculation and a reload honour, instead of
	 * a computed start the next pass replaces (#2446). The kind follows the rule for a typed Start (Microsoft
	 * Project, "Start fields"): Start No Earlier Than in a forward project, Start No Later Than in a backward one.
	 * https://support.microsoft.com/en-us/project/start-fields
	 */
	private void configureOccurrence(Project project, NormalTask childTask, RecurringTaskSpec spec,
			RecurringTaskGenerator.Occurrence occurrence) {
		childTask.setScheduleConstraint(project.isForward() ? ConstraintType.Kind.SNET : ConstraintType.Kind.SNLT,
			occurrence.getStart());
		childTask.getCurrentSchedule().setStart(occurrence.getStart());
		childTask.setDuration(spec.getDuration());
	}

	private SelectionAnchor resolveAnchor(DocumentFrame frame) {
		CommonSpreadSheet spreadSheet = frame.getTopSpreadSheet();
		if (spreadSheet != null) {
			Node current = spreadSheet.getCurrentRowNode();
			if (current != null)
				return SelectionAnchor.from(current);
		}
		List<Node> nodes = frame.getSelectedNodes(true);
		if (nodes == null || nodes.isEmpty())
			return SelectionAnchor.root();
		return SelectionAnchor.from(nodes.get(0));
	}

	private static final class SelectionAnchor {
		private final Node node;
		private final Node parent;
		private final int position;

		private SelectionAnchor(Node node, Node parent, int position) {
			this.node = node;
			this.parent = parent;
			this.position = position;
		}

		static SelectionAnchor from(Node anchor) {
			if (anchor == null || anchor.getParent() == null)
				return root();
			Node parent = (Node) anchor.getParent();
			return new SelectionAnchor(anchor, parent, parent.getIndex(anchor) + 1);
		}

		static SelectionAnchor root() {
			return new SelectionAnchor(null, null, -1);
		}

		Node getNode() {
			return node;
		}

		Node getParent() {
			return parent;
		}

		int getPosition() {
			return position;
		}

		boolean hasParent() {
			return parent != null;
		}
	}
}
