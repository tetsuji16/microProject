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
package com.microproject.ui.dialog.assignment;

import java.awt.Dimension;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;

import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JViewport;
import javax.swing.table.TableColumn;

import com.microproject.configuration.SpreadsheetCategoryIds;
import com.microproject.association.Association;
import com.microproject.field.Field;
import com.microproject.view.configuration.GraphicConfiguration;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModelDataFactory;
import com.microproject.options.TimesheetOption;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.timesheet.TimesheetAssignment;
import com.microproject.model.assignment.timesheet.TimesheetStatus;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetColumnModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.model.resource.Resource;
import com.microproject.model.snapshot.Snapshottable;
import com.microproject.model.task.Project;

public class TimesheetEntryPane extends JScrollPane {
	private static final long serialVersionUID = 1L;

	public static final String spreadsheetCategory = SpreadsheetCategoryIds.TIMESHEET;

	private static final int MAX_NAME_WIDTH = 220;
	private static final int NAME_PADDING = 12;

	private final CommonAssignmentDialog dialog;
	private final Project project;
	private final SpreadSheetFieldArray timesheetFieldArray;
	private final List<Resource> selectedResources = new ArrayList<>();
	private final List<TimesheetAssignment> timesheetAssignments = new ArrayList<>();
	private SpreadSheet spreadSheet;
	private final Collection<Field> editableTimesheetFields;

	private class TimesheetSpreadSheet extends DialogEntrySpreadSheet {
		private static final long serialVersionUID = 1L;

		private TimesheetSpreadSheet() {
			super(dialog);
		}

		private TimesheetAssignment getEntryInRow(int row) {
			Node node = ((SpreadSheetModel) getModel()).getNode(row).getNode();
			if (node != null && !node.isVirtual()) {
				return (TimesheetAssignment) node.getImpl();
			}
			return null;
		}

		public void setValueAt(Object aValue, int row, int column) {
			super.setValueAt(aValue, row, column);
			TimesheetAssignment entry = getEntryInRow(row);
			if (entry != null) {
				entry.getAssignment().setTimesheetStatus(TimesheetStatus.Kind.ENTERED);
				entry.setDirty(true);
			}
		}

	}

	public TimesheetEntryPane(CommonAssignmentDialog dialog, Project project) {
		super();
		this.dialog = dialog;
		this.project = project;
		this.timesheetFieldArray = TimesheetOption.getInstance().getTimesheetFieldArray();
		this.editableTimesheetFields = createEditableTimesheetFields(timesheetFieldArray);
	}

	public void setSelectedResources(List<? extends Resource> resources) {
		selectedResources.clear();
		if (resources != null) {
			selectedResources.addAll(resources);
		}
		init();
	}

	public SpreadSheet getSpreadSheet() {
		return spreadSheet;
	}

	private void init() {
		if (project == null) {
			return;
		}
		if (spreadSheet == null) {
			spreadSheet = new TimesheetSpreadSheet();
			spreadSheet.setSpreadSheetCategory(spreadsheetCategory);
			spreadSheet.setCanModifyColumns(false);
			spreadSheet.setCanSelectFieldArray(false);
			spreadSheet.setActions(new String[] {});
			setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
		}

		rebuildTimesheetAssignments();
		if (spreadSheet.getModel() == null || spreadSheet.getCache() == null) {
			SpreadSheetUtils.createCollectionSpreadSheet(
				spreadSheet,
				timesheetAssignments,
				"Text.Timesheet",
				timesheetFieldArray,
				false,
				(NodeModelDataFactory) project,
				0);
			fitColumnsToContent();
		} else {
			SpreadSheetUtils.updateCollectionSpreadSheet(
				spreadSheet,
				timesheetAssignments,
				(NodeModelDataFactory) project,
				0);
		}
		((SpreadSheetModel) spreadSheet.getModel()).getFieldContext()
			.setDurationDefaultsResolver(project::getDurationDefaults);

		JViewport viewport = createViewport();
		viewport.setView(spreadSheet);
		setViewport(viewport);

		Dimension preferred = spreadSheet.getPreferredSize();
		Dimension enclosing = new Dimension();
		GraphicConfiguration config = GraphicConfiguration.getInstance();
		int rowHeaderWidth = config.getRowHeaderWidth() + spreadSheet.getRowMargin() * 2;
		enclosing.setSize(preferred.getWidth() + rowHeaderWidth, preferred.getHeight());
		viewport.setPreferredSize(enclosing);
		spreadSheet.setEnabled(!timesheetAssignments.isEmpty());
		if (spreadSheet.getRowHeader() != null) {
			spreadSheet.getRowHeader().setEnabled(!timesheetAssignments.isEmpty());
		}
	}

	/** Shows every heading on one line and the whole resource name of each row; long names get at most {@link #MAX_NAME_WIDTH}. */
	private void fitColumnsToContent() {
		SpreadSheetColumnModel columns = (SpreadSheetColumnModel) spreadSheet.getColumnModel();
		columns.autoSizeColumnsToContent(spreadSheet);
		for (TableColumn column : Collections.list(columns.getColumns()))
			column.setPreferredWidth(Math.min(MAX_NAME_WIDTH, column.getPreferredWidth()));

		JTable names = spreadSheet.getRowHeader();
		TableColumn column = names.getColumnModel().getColumn(0);
		int width = column.getMinWidth();
		for (int row = 0; row < names.getRowCount(); row++)
			width = Math.max(width, names.prepareRenderer(column.getCellRenderer(), row, 0).getPreferredSize().width + NAME_PADDING);
		width = Math.min(MAX_NAME_WIDTH, width);
		column.setMaxWidth(width);
		column.setMinWidth(width);
		column.setPreferredWidth(width);
		names.setPreferredScrollableViewportSize(new Dimension(width, names.getPreferredSize().height));
	}

	private void rebuildTimesheetAssignments() {
		timesheetAssignments.clear();
		for (Assignment liveAssignment : resolveAssignments()) {
			Assignment timesheetSnapshot = prepareTimesheetSnapshot(liveAssignment);
			Resource resource = liveAssignment.getResource();
			TimesheetAssignment entry = new TimesheetAssignment(
				liveAssignment.getProjectName(),
				liveAssignment.getTask().getName(),
				liveAssignment.getOwningProject().getUniqueId(),
				liveAssignment.getTask().getUniqueId(),
				resource == null ? 0 : resource.getUniqueId(),
				timesheetSnapshot,
				null);
			timesheetAssignments.add(entry);
		}
		timesheetAssignments.sort((left, right) -> {
			int byResource = safe(left.getResourceName()).compareToIgnoreCase(safe(right.getResourceName()));
			if (byResource != 0) {
				return byResource;
			}
			int byTask = safe(left.getTaskName()).compareToIgnoreCase(safe(right.getTaskName()));
			if (byTask != 0) {
				return byTask;
			}
			return Long.compare(left.getCachedStart(), right.getCachedStart());
		});
	}

	private List<Assignment> resolveAssignments() {
		List<Resource> resources = resolveResources();
		int assignmentCount = 0;
		for (Resource resource : resources) {
			assignmentCount += resource.getAssignments().size();
		}
		List<Assignment> assignments = new ArrayList<>(assignmentCount);
		for (Resource resource : resources) {
			for (Association association : resource.getAssignments()) {
				if (association instanceof Assignment)
					assignments.add((Assignment) association);
			}
		}
		return assignments;
	}

	private static String safe(String value) {
		return value == null ? "" : value;
	}

	private Assignment prepareTimesheetSnapshot(Assignment liveAssignment) {
		Assignment timesheetSnapshot = liveAssignment.getBaselineAssignment(Snapshottable.TIMESHEET, true);
		timesheetSnapshot.setTimesheetAssignment(true);
		int statusCode = timesheetSnapshot.getTimesheetStatus();
		TimesheetStatus.Kind status = timesheetSnapshot.getTimesheetStatusKind();
		if (status == TimesheetStatus.Kind.NO_DATA || status == TimesheetStatus.Kind.INTEGRATED) {
			Field.copyData(editableTimesheetFields, timesheetSnapshot, liveAssignment);
			timesheetSnapshot.setTimesheetStatus(statusCode);
		}
		return timesheetSnapshot;
	}

	private Collection<Field> createEditableTimesheetFields(SpreadSheetFieldArray fieldArray) {
		List<Field> fields = new LinkedList<>();
		for (Field field : asFields(fieldArray)) {
			if (!field.isReadOnly()) {
				fields.add(field);
			}
		}
		return fields;
	}

	private List<Resource> resolveResources() {
		LinkedHashSet<Resource> uniqueResources = new LinkedHashSet<>();
		if (!selectedResources.isEmpty()) {
			uniqueResources.addAll(selectedResources);
		} else {
			if (project.getResourcePool() != null) {
				for (Resource resource : project.getResourcePool().getResourceList()) {
					uniqueResources.add(resource);
				}
			}
		}
		List<Resource> result = new ArrayList<>(uniqueResources.size());
		for (Resource resource : uniqueResources) {
			if (!resource.getAssignments().isEmpty()) {
				result.add(resource);
			}
		}
		return result;
	}

	@SuppressWarnings("unchecked")
	private List<Field> asFields(SpreadSheetFieldArray fieldArray) {
		return (List<Field>) (List<?>) fieldArray;
	}

	public boolean hasRows() {
		return !timesheetAssignments.isEmpty();
	}

	public boolean applyTimesheet() {
		if (spreadSheet != null && spreadSheet.isEditing() && spreadSheet.getCellEditor() != null) {
			spreadSheet.getCellEditor().stopCellEditing();
		}
		normalizeEnteredTimesheets();
		boolean changed = project.applyTimesheet(editableTimesheetFields, System.currentTimeMillis());
		if (changed) {
			rebuildTimesheetAssignments();
			SpreadSheetUtils.updateCollectionSpreadSheet(
				spreadSheet,
				timesheetAssignments,
				(NodeModelDataFactory) project,
				0);
		}
		return changed;
	}

	private void normalizeEnteredTimesheets() {
		for (TimesheetAssignment entry : timesheetAssignments) {
			Assignment snapshot = entry.getAssignment();
			if (snapshot.getTimesheetStatusKind() == TimesheetStatus.Kind.ENTERED) {
				snapshot.setTimesheetStatus(TimesheetStatus.Kind.VALIDATED);
			}
		}
	}
}
