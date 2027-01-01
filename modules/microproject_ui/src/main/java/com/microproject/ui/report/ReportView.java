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
package com.microproject.ui.report;

import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.function.Consumer;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JButton;
import javax.swing.SwingUtilities;

import com.microproject.ui.dialog.CustomReportProjection;
import com.microproject.ui.dialog.CustomReportProjection.NamedTable;
import com.microproject.ui.dialog.CustomReportProjection.NamedChart;
import com.microproject.ui.dialog.CustomReportProjection.NamedObject;
import com.microproject.document.ObjectEvent;
import com.microproject.schedule.ScheduleEventListener;

import com.microproject.ui.help.HelpUtil;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.view.model.cache.GeneralFilteredIterator;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.model.event.CacheListener;
import com.microproject.ui.view.model.event.CompositeCacheEvent;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.ui.view.views.BaseView;
import com.microproject.configuration.Dictionary;
import com.microproject.configuration.ReportDefinition;
import com.microproject.field.Field;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.node.model.NodeModel;
import com.microproject.node.transform.filtering.PredicatedNodeFilterIterator;
import com.microproject.model.task.Project;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.reports.adapter.DataSourceProvider;
import com.microproject.reports.adapter.ReportViewer;
import com.microproject.reports.model.ReportModel;
import com.microproject.reports.model.ReportModelFactory;
import com.microproject.application.ReportWorkflow;
import com.microproject.reports.model.ReportCsvWriter;
import com.microproject.reports.render.ReportPrintable;
import com.microproject.i18n.Messages;
import com.microproject.undo.UndoController;
import com.microproject.util.UiServices;
import com.microproject.workspace.WorkspaceSetting;

/**
 *
 */
public class ReportView extends JPanel implements BaseView, CacheListener {
	private static final long serialVersionUID = 5457040745964404658L;
	protected JPanel report;
	protected Project project;
	private ReportPreview viewer = null;
	private ReportPrintable printable;
	private final ReportWorkflow<ReportModel> reports = new ReportWorkflow<>(ReportCsvWriter::write);
	private final ReportWorkflow<ReportModel> namedReports = new ReportWorkflow<>(ReportCsvWriter::writeCustom);
	private NamedObject namedObject;
	private boolean objectSelected;
	private boolean chartLegendVisible;
	private Project.CustomReportPresetVersion renderedVersion;
	private boolean rebuildingChoices;
	private final JLabel reportStatus = new JLabel();
	private JButton csvButton;
	private final java.util.concurrent.atomic.AtomicBoolean refreshPending = new java.util.concurrent.atomic.AtomicBoolean();
	private final ObjectEvent.Listener namedObjectChanges = event -> queueNamedRefresh();
	private final ScheduleEventListener namedScheduleChanges = event -> queueNamedRefresh();
	private DocumentFrame documentFrame;
	private ReportDefinition reportDefinition = null;
	JLabel reportLabel;
	JComboBox<Object> reportChoice;
	JLabel columnsLabel;
	JComboBox<Object> columnsChoice;
	CoordinatesConverter coord;
	SpreadSheetFieldArray fieldArray = null;
	BorderLayout layout = new java.awt.BorderLayout();
	NodeModelCache cache;
	private boolean initializing;
	boolean dirty = true;
	NodeModelCache taskCache = null;
	NodeModelCache resourceCache = null;
	private String viewName = DataSourceProvider.TASK_REPORT_VIEW;// initial report is task based
	private Consumer<Object> transformerClosure;
	private Float pendingZoomRatio;
	/**
	 * 
	 */
	public ReportView(DocumentFrame documentFrame) {
		super();
		this.documentFrame = documentFrame;
		this.project = documentFrame.getProject();
		HelpUtil.addDocHelp(this,"Report_View");
		transformerClosure=documentFrame.addTransformerInitializationClosure();
	}

	public void cleanUp() {
		setTableSelected(false);
		if (project != null) {
			project.removeObjectListener(namedObjectChanges);
			project.removeScheduleListener(namedScheduleChanges);
		}
	    if (cache != null)
	    	cache.removeNodeModelListener(this);
		report = null;
		project = null;
		viewer = null;
		documentFrame = null;
		reportDefinition = null;
		reportLabel = null;
		reportChoice = null;
		columnsLabel = null;
		columnsChoice = null;
		coord = null;
		fieldArray = null;
		layout = null;
		cache = null;
		namedObject = null;
		taskCache = null;
		resourceCache = null;
		viewName = null;
	}
	private NodeModelCache newFilteredCache(ReferenceNodeModelCache cache, String viewName) {
		NodeModelCache c = NodeModelCacheFactory.getInstance().createFilteredCache(cache,viewName,transformerClosure);
		c.update();
		return c;
	}
	

	private NodeModel updateCacheForView(String viewName) {
		if (viewName.equals(DataSourceProvider.TASK_REPORT_VIEW)) {
			if (taskCache == null)
				taskCache = newFilteredCache(documentFrame.getTaskNodeModelCache(),viewName);
			cache = taskCache;
		} else if (viewName.equals(DataSourceProvider.RESOURCE_REPORT_VIEW)) {
			if (resourceCache == null)
				resourceCache = newFilteredCache(documentFrame.getResourceNodeModelCache(),viewName);
			cache = resourceCache;
		} else if (viewName.equals(DataSourceProvider.PROJECT_REPORT_VIEW)) {
			cache = null;
			return GraphicManager.getInstance(this).getProjectFactory().getPortfolio().getNodeModel();
		}
	    return cache.getModel();

	}
	
	private void showReport() {
		documentFrame.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
		try { makeViewer(); } finally { documentFrame.setCursor(Cursor.getDefaultCursor()); }
		
	}
	private void makeViewer(){
		if (!dirty)
			return;
		
		boolean publishWaitCursor = namedObject == null || documentFrame.getGraphicManager().getCurrentFrame() == documentFrame;
		if (publishWaitCursor) documentFrame.showWaitCursor(true);
		Float zoomToApply = pendingZoomRatio;
		if (zoomToApply == null && viewer != null) {
			zoomToApply = Float.valueOf(viewer.getZoomRatio());
		}

		if (cache != null) { // remove old listener
		    cache.removeNodeModelListener(this);
		}
				   
		if (namedObject != null) {
			cache = null;
			viewName = DataSourceProvider.REPORT_VIEW;
			try {
				var expected = project.customReportPresetVersion(namedObject.name());
				var named = namedReports.generate(() -> CustomReportProjection.workspaceProjection(project, namedObject,
					PrivacyDisplayMode.projectName(project), expected), value -> value == null ? null : value.model());
				var live = project.customReportPresetVersion(namedObject.name());
				if (renderedVersion != null && (live == null || live.identity() != renderedVersion.identity())) setTableSelected(false);
				renderedVersion = named == null ? null : expected;
				chartLegendVisible = named != null && named.chart() != null && named.legend();
				installReport(named == null ? null : named.model(), zoomToApply, named != null && named.bandedRows(),
					named == null ? null : named.figure());
				dirty = false;
				if (publishWaitCursor) documentFrame.bindTransformControls();
			} finally { if (publishWaitCursor) documentFrame.showWaitCursor(false); }
			return;
		}
        SpreadSheetFieldArray fa = null;
        if (fieldArray != null) {
        	fa =fieldArray.clone();
            fa.removeIf(Field::isGraphical); // get rid of fields that can't be shown
        }
		int collectionType = reportDefinition.getCollectionType();
        viewName = DataSourceProvider.getViewName(collectionType);

        NodeModel model = null;
        PredicatedNodeFilterIterator iterator;
        if (viewName == DataSourceProvider.REPORT_VIEW) { // special case to just use project
        	cache = null;
			ArrayList<Project> list = new ArrayList<>(1);
			list.add(project);
        	iterator = GeneralFilteredIterator.instance(list.iterator());
        } else {
        	model = updateCacheForView(viewName);
            if (cache == null){
            	iterator = GeneralFilteredIterator.instance(model.iterator());
            }else{ 
            	iterator = GeneralFilteredIterator.instance(cache.getIterator());
            }
        }
		var columns = fa;
		var sourceModel = model;
		var report = reports.generate(() -> ReportModelFactory.standard(reportDefinition, columns,
				project, iterator, sourceModel, PrivacyDisplayMode.projectName(project)));
		renderedVersion = null;
		installReport(report, zoomToApply, false, null);
		documentFrame.bindTransformControls();
		// add new listener
		if (cache != null) {
		    cache.addNodeModelListener(this);
		}
		dirty = false;
		
		documentFrame.showWaitCursor(false);

	}
	private void installReport(ReportModel model, Float zoomToApply, boolean bandedRows, ReportPrintable.Figure figure) {
		printable = model == null ? null : new ReportPrintable(model, bandedRows, figure);
		if (model == null || namedObject == null) setTableSelected(false);
		reportStatus.setText(model == null ? Messages.getString("ReportView.NamedUnavailable") : "");
		reportStatus.setVisible(model == null);
		if (csvButton != null) csvButton.setEnabled(model != null);
		if (model == null) {
			if (viewer != null) {
				pendingZoomRatio = viewer.getZoomRatio();
				remove(viewer);
				viewer = null;
			}
		} else {
			if (viewer == null) {
				viewer = new ReportPreview(printable);
				add(viewer, BorderLayout.CENTER);
			} else viewer.setReport(printable);
			viewer.setTableSelectionHandler(namedObject == null ? null : this::setTableSelected, objectSelected);
			if (zoomToApply != null) {
				viewer.setZoomRatio(ReportViewer.clampZoomRatio(zoomToApply.floatValue()));
				pendingZoomRatio = null;
			}
		}
		revalidate(); repaint();
	}

	private Float getCurrentZoomRatio() {
		return (viewer != null) ? Float.valueOf(viewer.getZoomRatio()) : pendingZoomRatio;
	}
	
	private JPanel header() {
		JPanel panel = new JPanel();
		javax.swing.JButton gantt = new javax.swing.JButton(Messages.getString("ReportView.ShowGantt"));
		gantt.setName("reportShowGantt");
		gantt.addActionListener(event -> {
			if (documentFrame == null || documentFrame.getGraphicManager().getCurrentFrame() != documentFrame
					|| documentFrame.getActiveTopView() != this) return;
			var action = documentFrame.getGraphicManager().getAction(com.microproject.ui.menu.MenuActionConstants.ACTION_GANTT);
			if (action == null || !action.isEnabled()) return;
			DocumentFrame owner = documentFrame;
			action.actionPerformed(event);
			// This report button disappears during the view switch. Give the
			// task table keyboard focus once its Gantt workspace is installed.
			javax.swing.SwingUtilities.invokeLater(() -> {
				if (documentFrame == owner && owner.getGraphicManager().getCurrentFrame() == owner
						&& owner.isStandardGanttViewActive()) {
					var taskTable = owner.getTopSpreadSheet();
					if (taskTable != null && taskTable.isShowing()) taskTable.requestFocusInWindow();
				}
			});
		});
		panel.add(gantt);
		panel.add(reportLabel);
		panel.add(reportChoice);
		panel.add(columnsLabel);
		panel.add(columnsChoice);
		csvButton = new JButton(Messages.getString("ReportView.ExportCsv"));
		csvButton.addActionListener(event -> exportCsv());
		panel.add(csvButton);
		reportStatus.setVisible(false);
		panel.add(reportStatus);
		return panel;
	}

	private void exportCsv() {
		// Match the custom builder: capture its actual report before the chooser's nested event loop.
		boolean custom = namedObject != null;
		ReportModel snapshot = custom && printable != null ? printable.model() : null;
		if (custom && snapshot == null) return;
		String selectedFile = UiServices.getFileChooserProvider().chooseFileName(
			new UiServices.FileChooserOptions(true, "report.csv", Messages.getString("ReportView.ExportCsv"),
				"CSV (*.csv)", "csv"), this);
		if (selectedFile == null) return;
		try {
			if (custom) namedReports.exportSnapshot(selectedFile, snapshot);
			else reports.exportCurrent(selectedFile);
		} catch (Exception error) {
			javax.swing.JOptionPane.showMessageDialog(this, error.getMessage(),
				Messages.getString("ReportView.ExportCsv"), javax.swing.JOptionPane.ERROR_MESSAGE);
		}
	}
	
	private void initColumns() {
		String ssFields = namedObject == null ? reportDefinition.getMainSpreadsheetCategory() : null;
		if (ssFields == null || ssFields.equals("assignmentSpreadsheet")) { //$NON-NLS-1$
			columnsChoice.setVisible(false);
			columnsLabel.setVisible(false);
			return;
		}
		columnsChoice.setVisible(true);
		columnsLabel.setVisible(true);
		DefaultComboBoxModel<Object> model = new DefaultComboBoxModel<>(Dictionary.getAll(ssFields));
		columnsChoice.setModel(model);
		columnsChoice.setSelectedItem(fieldArray);
	}
	public void init(CoordinatesConverter coord)  {
		initializing = true;
		this.coord = coord;
		setLayout(layout);
		reportLabel = new JLabel(Messages.getString("ReportView.Report")); //$NON-NLS-1$
		reportChoice = new JComboBox<>(reportChoices());
		reportChoice.setName("reportChoice");
		reportChoice.setSelectedIndex(0);
		reportDefinition = (ReportDefinition) reportChoice.getSelectedItem();
		fieldArray = reportDefinition.getMainFieldArray();
		reportChoice.addActionListener(new ActionListener() {

			public void actionPerformed(ActionEvent arg0) {
				if (rebuildingChoices) return;
				Object selected = reportChoice.getSelectedItem();
				if (selected instanceof NamedObject table) {
					if (!table.equals(namedObject)) setTableSelected(false);
					namedObject = table;
				} else if (selected instanceof ReportDefinition definition) {
					setTableSelected(false);
					namedObject = null;
					reportDefinition = definition;
					fieldArray = definition.getMainFieldArray();
				} else return;
				dirty = true;
				showReport();
				initColumns();
				documentFrame.refreshUndoButtons();
			}});
		
		columnsLabel= new JLabel(Messages.getString("ReportView.Columns")); //$NON-NLS-1$
		columnsChoice = new JComboBox<>();
		initColumns();
		columnsChoice.addActionListener(new ActionListener() {

			public void actionPerformed(ActionEvent arg0) {
				if (namedObject != null || rebuildingChoices) return;
				fieldArray = (SpreadSheetFieldArray) ((JComboBox)arg0.getSource()).getSelectedItem();
				dirty = true;
				showReport();
			}});
		add(header(), BorderLayout.PAGE_START);
		project.addObjectListener(namedObjectChanges);
		project.addScheduleListener(namedScheduleChanges);
		showReport();
		initializing = false;
	}

	private Object[] reportChoices() {
		var choices = new ArrayList<Object>(java.util.Arrays.asList(DataSourceProvider.getReportDefinitions()));
		choices.addAll(CustomReportProjection.namedObjects(project));
		// Retain the current identity even if its preset was removed or became unavailable;
		// display an explicit unavailable state rather than silently showing another report.
		if (namedObject != null && !choices.contains(namedObject)) choices.add(namedObject);
		return choices.toArray();
	}

	/** Builder changes must refresh this document's chooser, even while its Report view is open. */
	public void refreshNamedReports() {
		if (project == null || reportChoice == null) return;
		Object selected = reportChoice.getSelectedItem();
		rebuildingChoices = true;
		try {
			reportChoice.setModel(new DefaultComboBoxModel<>(reportChoices()));
			reportChoice.setSelectedItem(selected);
		} finally { rebuildingChoices = false; }
		if (namedObject != null) {
			dirty = true;
			if (isShowing()) showReport();
		}
	}

	/** The privacy toggle changes presentation only; publish fresh named output without editing the preset. */
	public void refreshNamedReportDisplay() {
		if (project == null || namedObject == null) return;
		dirty = true;
		if (isShowing()) showReport();
	}

	private void queueNamedRefresh() {
		if (refreshPending.compareAndSet(false, true)) SwingUtilities.invokeLater(() -> {
			refreshPending.set(false);
			if (project == null || namedObject == null) return;
			dirty = true;
			if (isShowing()) showReport();
		});
	}

	public void graphicNodesCompositeEvent(CompositeCacheEvent compositeEvent){
		if (initializing)
			return;
		dirty = true;
		if (!isShowing())
			return;
		if (!isVisible()) { // set it as dirty and recalculate when shown because it's expensive to recalc report if not shown
			return;
		}
		showReport();
	}
	

	public UndoController getUndoController() {
		return namedObject != null && printable != null && project != null && !project.isReadOnly() ? project.getUndoController() : null;
	}

	public void zoomIn() {
		if (viewer != null)
			viewer.zoomIn();
	}

	public void zoomOut() {
		if (viewer != null)
			viewer.zoomOut();
	}
	public boolean canZoomIn() {
		return namedObject == null || viewer != null;
	}
	public boolean canZoomOut() {
		return namedObject == null || viewer != null;
	}
	public int getScale() {
		return -1;
	}
	public SpreadSheet getSpreadSheet() {
		return null;
	}
	public boolean hasNormalMinWidth() {
		return true;
	}
	public String getViewName() {
		return viewName;
	}
	public boolean showsTasks() {
		return false;
	}
	public boolean showsResources() {
		return false;
	}
	/**
	 * Because it can be expensive to recalc a report, if the report is not visible, it is only recalced when made visible
	 */
	public void onActivate(boolean activate) {
		if (activate) {
			refreshNamedReports();
			showReport();
		} else setTableSelected(false);
	}
	/** The selected table belongs to this view and this currently rendered preset, never to a previous document. */
	private boolean hasSelectedObject() {
		return objectSelected && namedObject != null && printable != null && isShowing()
			&& documentFrame != null && documentFrame.getActiveTopView() == this;
	}
	public boolean hasSelectedNamedTable() { return namedObject instanceof NamedTable && hasSelectedObject(); }
	public boolean hasSelectedNamedChart() { return namedObject instanceof NamedChart && hasSelectedObject(); }
	public boolean selectedTableBandedRows() { return hasSelectedNamedTable() && printable.bandedRows(); }
	public boolean selectedChartLegend() { return hasSelectedNamedChart() && chartLegendVisible; }
	public boolean canFormatSelectedTable() { return hasSelectedNamedTable() && isCurrentWritable(); }
	public boolean canFormatSelectedChart() { return hasSelectedNamedChart() && isCurrentWritable(); }
	private boolean isCurrentWritable() {
		if (project == null || project.isReadOnly() || project.getUndoController() == null
			|| documentFrame.getGraphicManager().getCurrentFrame() != documentFrame || renderedVersion == null) return false;
		var live = project.customReportPresetVersion(namedObject.name());
		return live != null && live.identity() == renderedVersion.identity() && live.encoded().equals(renderedVersion.encoded());
	}

	public void setTableSelected(boolean selected) {
		boolean valid = selected && namedObject != null && printable != null && documentFrame != null
			&& documentFrame.getActiveTopView() == this && isShowing();
		if (objectSelected == valid) return;
		objectSelected = valid;
		if (viewer != null) viewer.setTableSelected(valid);
		if (documentFrame != null) documentFrame.reportTableSelectionChanged(valid);
	}

	public boolean toggleSelectedTableBandedRows() {
		return toggleStyle(false);
	}
	public boolean toggleSelectedChartLegend() { return toggleStyle(true); }

	private boolean toggleStyle(boolean chart) {
		if (chart ? !canFormatSelectedChart() : !canFormatSelectedTable()) return false;
		Project owner = project;
		String name = namedObject.name();
		var previous = owner.customReportPresetVersion(name);
		if (previous == null || renderedVersion == null || previous.identity() != renderedVersion.identity()
			|| !previous.encoded().equals(renderedVersion.encoded())) return false;
		boolean before = chart ? chartLegendVisible : printable.bandedRows();
		String updated = chart ? CustomReportProjection.withChartLegend(previous.encoded(), !before)
			: CustomReportProjection.withBandedRows(previous.encoded(), !before);
		if (updated == null || updated.equals(previous.encoded())) return false;
		if (!owner.replaceCustomReportPreset(name, previous, updated)) return false;
		owner.getUndoController().getEditSupport().postEdit(new ReportTableStyleEdit(owner, name,
			previous, updated, before, chart, () -> {
				refreshNamedReportDisplay();
				if (documentFrame != null) documentFrame.reportTableStyleChanged();
			}));
		refreshNamedReportDisplay();
		documentFrame.reportTableStyleChanged();
		return true;
	}
	public boolean isPrintable() {
		return printable != null;
	}
	@Override
	public com.microproject.ui.print.GraphPageable createPrintDocument(boolean printOnly, boolean pdfAsDefault) {
		return createPrintDocument(printOnly, pdfAsDefault,
				com.microproject.ui.print.PrintDocument.lookupRealPrintServices(),
				com.microproject.ui.print.PrintDocument.lookupDefaultRealPrintService());
	}
	@Override
	public com.microproject.ui.print.GraphPageable createPrintDocument(boolean printOnly, boolean pdfAsDefault,
			javax.print.PrintService[] resolvedServices, javax.print.PrintService resolvedDefaultService) {
		return printable == null ? null
				: new com.microproject.ui.print.ReportPageable(printable, printOnly, resolvedServices, resolvedDefaultService);
	}

	public ReportPrintable getPrintable() { return printable; }

	public void restoreWorkspace(WorkspaceSetting w, int context) {
		Workspace ws = (Workspace)w;
		pendingZoomRatio = ws.zoomRatio;
		if (ws.reportName != null) {
			ReportDefinition def = DataSourceProvider.getFromName(ws.reportName);
			if (def != null)
				reportChoice.setSelectedItem(def);
		}
		if (ws.fieldArrayName != null) {
			SpreadSheetFieldArray s = (SpreadSheetFieldArray) Dictionary.get(reportDefinition.getMainSpreadsheetCategory(),ws.fieldArrayName);
			if (s != null)
				columnsChoice.setSelectedItem(s);
		}
	}
	public WorkspaceSetting createWorkspace(int context) {
		Workspace ws = new Workspace();
		if (reportDefinition != null)
			ws.reportName = reportDefinition.getName();
		if (fieldArray != null)
			ws.fieldArrayName = fieldArray.toString();
		ws.zoomRatio = getCurrentZoomRatio();
		return ws;
	}

	public static class Workspace implements WorkspaceSetting  {
		private static final long serialVersionUID = -7768176701769503845L;
		String fieldArrayName = null;
		String reportName = null;
		Float zoomRatio = null;
		public String getFieldArrayName() {
			return fieldArrayName;
		}
		public void setFieldArrayName(String fieldArrayName) {
			this.fieldArrayName = fieldArrayName;
		}
		public String getReportName() {
			return reportName;
		}
		public void setReportName(String reportName) {
			this.reportName = reportName;
		}
		public Float getZoomRatio() {
			return zoomRatio;
		}
		public void setZoomRatio(Float zoomRatio) {
			this.zoomRatio = zoomRatio;
		}
	}

	public boolean canScrollToTask() {
		return false;
	}

	public void scrollToTask() {
	}
	
	public NodeModelCache getCache(){
		return cache;
	}
	
	
}
