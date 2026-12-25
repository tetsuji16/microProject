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

import com.formdev.flatlaf.util.UIScale;
import javax.swing.SwingUtilities;
import java.awt.event.ComponentListener;
import java.awt.event.ComponentEvent;
import java.awt.event.ComponentAdapter;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.Collection;
import java.util.List;

import javax.swing.JCheckBoxMenuItem;
import javax.swing.JScrollPane;


import com.microproject.ui.help.HelpUtil;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.model.format.ProjectSummaryVisibility;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.model.cache.ViewNodeModelCache;
import com.microproject.ui.view.model.transform.NodeCacheTransformer;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetPopupMenu;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheet;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheetModel;
import com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeEvent;
import com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeListener;
import com.microproject.ui.view.spreadsheet.time.FieldArrayEvent;
import com.microproject.ui.view.spreadsheet.time.FieldArrayListener;
import com.microproject.ui.view.spreadsheet.time.TimeSpreadSheet;
import com.microproject.ui.view.spreadsheet.time.TimeSpreadSheetModel;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.ui.view.timescale.ScaledScrollPane;
import com.microproject.ui.view.views.synchro.Synchronizer;
import com.microproject.configuration.Dictionary;
import com.microproject.configuration.FieldDictionary;
import com.microproject.field.FieldContext;
import com.microproject.field.Field;
import com.microproject.view.configuration.CellStyle;
import com.microproject.view.configuration.GraphicConfiguration;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.node.Node;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.node.transform.filtering.NodeFilter;
import com.microproject.node.transform.filtering.SelectionFilter;
import com.microproject.model.resource.Resource;
import com.microproject.model.task.Project;
import com.microproject.i18n.Messages;
import com.microproject.undo.UndoController;
import com.microproject.workspace.WorkspaceSetting;

/**
 * 
 */
public class UsageDetailView extends SplittedView implements BaseView, FieldArrayListener, SelectionNodeListener {
	private static final long serialVersionUID = 8603734334991284800L;
	protected SpreadSheet spreadSheet;
	protected TimeSpreadSheet timeSpreadSheet;
	protected ReferenceNodeModelCache refCache;
	protected NodeModelCache cache;
	protected CoordinatesConverter coord;
	private Project project;
	DocumentFrame documentFrame;
	protected boolean taskUsage;
	FieldContext fieldContext;
	protected ScaledScrollPane timeScrollPane;
	private Runnable columnHeaderHeightBinding;
	private static final int INITIAL_LEFT_MARGIN = 16;
	private transient ComponentListener initialPositionListener;
	protected CellStyle cellStyle;
	protected String viewName;
	protected boolean hasEmptyRows;
	private boolean subView;
	private boolean gridLinesVisible = true;

	/**
	 * @param project
	 * @param manager
	 * 
	 */
	public UsageDetailView(DocumentFrame documentFrame, MenuManager manager,Synchronizer synchronizer) {
		super(synchronizer);
		this.documentFrame = documentFrame;
		this.project = documentFrame.getProject();
		setNeedVoidBar(true);

		setDeltaDivider(GraphicConfiguration.getInstance().getRowHeaderWidth());
	}

	public void init(ReferenceNodeModelCache refCache, boolean taskUsage, CoordinatesConverter coord, boolean subView, String viewName,Consumer<Object> transformerClosure) {
		this.coord = coord;
		this.subView = subView;
		hasEmptyRows = !subView;
		this.viewName = viewName;
		this.cache = NodeModelCacheFactory.getInstance().createFilteredCache(refCache, viewName,transformerClosure);


		this.taskUsage = taskUsage;
		fieldContext = new FieldContext();
		fieldContext.setDurationDefaultsResolver(project::getDurationDefaults);
		fieldContext.setLeftAssociation(taskUsage);
		HelpUtil.addDocHelp(this,taskUsage ? (subView ? "Task_Usage" : "Task_Usage_Detail") : (subView ? "Resource_Usage" : "Resource_Usage_Detail"));
		super.init();
		if (ownsProjectSummaryFlag()) setProjectSummaryTaskVisible(
			ProjectSummaryVisibility.snapshot(project).getOrDefault(ProjectSummaryVisibility.View.TASK_USAGE, false));
	}
	public static String getUsageAssignmentSpreadsheetId(boolean taskUsage) {
		return taskUsage ? "Spreadsheet.Assignment.taskUsage" : "Spreadsheet.Assignment.resourceUsage";
	}
	public static String getUsageDistributionSpreadsheetId(boolean taskUsage) {
		return taskUsage ? "Spreadsheet.TaskUsage.default" : "Spreadsheet.ResourceUsage.default";
	}
	public void cleanUp() {
		super.cleanUp();
		if (columnHeaderHeightBinding != null) {
			columnHeaderHeightBinding.run();
			columnHeaderHeightBinding = null;
		}
		if (coord != null && timeScrollPane != null) {
			coord.removeTimeScaleListener(timeScrollPane);
		}
		if (timeSpreadSheet != null && timeSpreadSheet.getModel() instanceof TimeSpreadSheetModel timeSpreadSheetModel) {
			timeSpreadSheetModel.removeFieldArrayListener(this);
		}
		if (spreadSheet != null) {
			spreadSheet.cleanUp();
		}
		if (timeSpreadSheet != null) {
			timeSpreadSheet.cleanUp();
		}
		spreadSheet = null;
		timeSpreadSheet = null;
		refCache = null;
		cache = null;
		coord = null;
		project = null;
		documentFrame = null;
		fieldContext = null;
		timeScrollPane = null;
		cellStyle = null;
		viewName = null;
	}

	protected JScrollPane createLeftScrollPane() {
		spreadSheet = new SpreadSheet() {
			private static final long serialVersionUID = 1996911145637609217L;
			private JCheckBoxMenuItem gridlinesItem;

			@Override
			public boolean isNodeDeletable(Node node) {
				return !(node.getImpl() instanceof Resource); // only delete resource on res list
			}

			@Override
			public boolean hasRowPopup() {
				// Task Usage may otherwise have no configured row actions.
				return subView || super.hasRowPopup();
			}

			@Override
			public SpreadSheetPopupMenu getPopup() {
				SpreadSheetPopupMenu menu = super.getPopup();
				if (!subView || menu == null) return menu;
				if (gridlinesItem == null || gridlinesItem.getParent() != menu) {
					// The Format ribbon belongs to the top pane. The split usage
					// sheet should change its own grid without changing the top.
					gridlinesItem = new JCheckBoxMenuItem(MenuManager.getMenuString("RibbonSheetGridlines.text"));
					gridlinesItem.setName(MenuActionConstants.ACTION_SHEET_GRIDLINES);
					gridlinesItem.addActionListener(event -> setSpreadsheetGridVisible(gridlinesItem.isSelected()));
					if (menu.getComponentCount() > 0) menu.addSeparator();
					menu.add(gridlinesItem);
				}
				gridlinesItem.setSelected(isSpreadsheetGridVisible());
				return menu;
			}
		};
		spreadSheet.setSpreadSheetCategory((taskUsage)?taskAssignmentSpreadsheetCategory:resourceAssignmentSpreadsheetCategory); // for columns.  must do first
		SpreadSheetFieldArray fields = getFields();
		spreadSheet.setCache(cache, fields, fields.getCellStyle(),fields.getActionList());
		spreadSheet.onMeasuredRowHeights(heights -> {
			if (timeSpreadSheet != null) {
				forceUpdateOfTimeSpreadSheet();
				if (timeSpreadSheet.getRowHeader() != null) {
					timeSpreadSheet.getRowHeader().revalidate();
					timeSpreadSheet.getRowHeader().repaint();
				}
				timeSpreadSheet.repaint();
			}
		});
		((SpreadSheetModel) spreadSheet.getModel()).setFieldContext(fieldContext);
		if (!subView) {
			spreadSheet.bindCellWrap(project, taskUsage
					? com.microproject.model.format.SheetColumnWraps.View.TASK_USAGE
					: com.microproject.model.format.SheetColumnWraps.View.RESOURCE_USAGE);
			spreadSheet.setWrapCommandUpdate(() -> documentFrame.getGraphicManager().refreshColumnWrapRibbonState(spreadSheet));
		}

		cache.update(); //this is not required by certain views 

		if (project.isReadOnly())
			spreadSheet.setReadOnly(true);
		return SpreadSheetUtils.makeSpreadsheetScrollPane(spreadSheet);
	}

	protected JScrollPane createRightScrollPane() {
		timeSpreadSheet = new TimeSpreadSheet(project);
		timeSpreadSheet.setSpreadSheetCategory(timeSpreadsheetCategory);
		SpreadSheetFieldArray details = getDistributionFields();
		SpreadSheetFieldArray configured = SpreadSheetFieldArray.getConfiguredFromId(
			timeSpreadsheetCategory, getUsageDistributionSpreadsheetId(taskUsage));
		SpreadSheetFieldArray fields = initialDistributionOrder(details, configured);
		timeSpreadSheet.setCache(cache, fields, fields.getCellStyle(), fields.getActionList());
		timeSpreadSheet.setWrappedRowSource(spreadSheet);
		((TimeSpreadSheetModel) timeSpreadSheet.getModel()).addFieldArrayListener(this);

		timeScrollPane = new ScaledScrollPane(timeSpreadSheet, coord, documentFrame,timeSpreadSheet.getRowHeight());
		if (!subView) showProjectStartOnFirstLayout();
		// Wrapped column headers grow the sheet header; the timescale follows (#895).
		columnHeaderHeightBinding = timeScrollPane.followColumnHeaderHeight(spreadSheet);
		timeSpreadSheet.createDefaultColumnsFromModel();
		forceUpdateOfTimeSpreadSheet();
		if (project.isReadOnly())
			timeSpreadSheet.setEnabled(false);
		return timeScrollPane;
	}

	/**
	 * Puts the project start at the left edge once the chart has its width, so that a view opened
	 * for the first time shows values. Later positions, the user's or a saved one, are kept.
	 */
	private void showProjectStartOnFirstLayout() {
		initialPositionListener = new ComponentAdapter() {
			@Override public void componentResized(ComponentEvent event) {
				SwingUtilities.invokeLater(UsageDetailView.this::showProjectStart);
			}
		};
		timeScrollPane.getViewport().addComponentListener(initialPositionListener);
	}

	private void showProjectStart() {
		if (initialPositionListener == null || timeScrollPane == null
				|| timeScrollPane.getViewport().getExtentSize().width <= 0)
			return;
		keepCurrentPosition();
		int x = (int) coord.toX(project.getStart()) - UIScale.scale(INITIAL_LEFT_MARGIN);
		timeScrollPane.scrollToViewX(x);
	}

	private void keepCurrentPosition() {
		if (initialPositionListener == null) return;
		timeScrollPane.getViewport().removeComponentListener(initialPositionListener);
		initialPositionListener = null;
	}

	// spreadsheet fields
	private SpreadSheetFieldArray getFields() {
		String spreadsheetId = getUsageAssignmentSpreadsheetId(taskUsage);
		String category = taskUsage ? taskAssignmentSpreadsheetCategory : resourceAssignmentSpreadsheetCategory;
		SpreadSheetFieldArray fields = SpreadSheetFieldArray.getConfiguredFromId(category, spreadsheetId);
		if (fields != null && !fields.isEmpty())
			return fields;
		SpreadSheetFieldArray fallback = new SpreadSheetFieldArray();
		fallback.setId(spreadsheetId);
		fallback.setCategory(category);
		fallback.setCellStyleId("CellStyle.assignments");
		if (!taskUsage)
			fallback.setActionListId("ActionList.resource");
		for (String id : List.of("Field.id", "Field.name", "Field.work")) {
			Field field = FieldDictionary.getInstance().getFieldFromId(id);
			if (field != null)
				fallback.add(field);
		}
		return fallback;
	}

	private SpreadSheetFieldArray getDistributionFields() {
		// Retain the legacy Add Details catalog. The narrower XML preset chooses
		// the first row of a new view, not which options a user can show.
		SpreadSheetFieldArray fields = (SpreadSheetFieldArray) Dictionary.get(timeSpreadsheetCategory,
				getUsageDistributionSpreadsheetId(taskUsage));
		return resolveDistributionFields(fields, FieldDictionary.getInstance().getAssignmentFields());
	}

	/** Keep all Add Details choices; only the first visible row defaults to the configured detail. */
	static SpreadSheetFieldArray initialDistributionOrder(SpreadSheetFieldArray details,
			SpreadSheetFieldArray configured) {
		String preferredId = configured == null || configured.isEmpty()
			? "Field.work" : configured.getFirst().getId();
		for (int index = 0; index < details.size(); index++) {
			if (!preferredId.equals(details.get(index).getId()))
				continue;
			if (index == 0)
				return details;
			SpreadSheetFieldArray ordered = details.clone();
			ordered.add(0, ordered.remove(index));
			return ordered;
		}
		return details;
	}

	static SpreadSheetFieldArray resolveDistributionFields(SpreadSheetFieldArray configuredFields,
			Collection<? extends Field> assignmentFields) {
		if (configuredFields != null && !configuredFields.isEmpty())
			return configuredFields;
		SpreadSheetFieldArray fallback = new SpreadSheetFieldArray();
		if (assignmentFields != null)
			fallback.addAll(assignmentFields);
		return fallback;
	}

	/**
	 * @return Returns the spreadSheet.
	 */
	public SpreadSheet getSpreadSheet() {
		return spreadSheet;
	}

	public boolean isSpreadsheetGridVisible() {
		return gridLinesVisible;
	}

	public void setSpreadsheetGridVisible(boolean visible) {
		gridLinesVisible = visible;
		if (spreadSheet != null) {
			spreadSheet.setGridVisible(visible);
		}
	}

	/** Whether the distribution field of this id is shown as a detail row of the usage grid. */
	public boolean isDetailFieldVisible(String fieldId) {
		if (!isTimeSpreadSheetReady())
			return false;
		for (Object selected : timeSpreadSheet.getSelectedFieldArray())
			if (selected instanceof Field field && fieldId.equals(field.getId()))
				return true;
		return false;
	}

	/** Shows or hides one detail row; the usage grid always keeps at least one. Returns false when the field is not a usage detail. */
	public boolean toggleDetailField(String fieldId) {
		if (!isTimeSpreadSheetReady())
			return false;
		for (Field field : getDistributionFields())
			if (fieldId.equals(field.getId())) {
				timeSpreadSheet.selectFieldArray(field);
				return true;
			}
		return false;
	}

	/** Distribution fields that are not shown as detail rows yet (the Add Details choices). */
	public List<Field> getAvailableDetailFields() {
		List<Field> available = new ArrayList<>();
		if (!isTimeSpreadSheetReady())
			return available;
		for (Field field : getDistributionFields())
			if (!isDetailFieldVisible(field.getId()))
				available.add(field);
		return available;
	}

	public void addDetailFields(Collection<? extends Field> fields) {
		if (!isTimeSpreadSheetReady() || fields == null)
			return;
		for (Field field : fields)
			if (!isDetailFieldVisible(field.getId()))
				timeSpreadSheet.selectFieldArray(field);
	}

	public boolean supportsSummaryTasksToggle() {
		return taskUsage;
	}

	public boolean isSummaryTasksVisible() {
		return !(cache instanceof ViewNodeModelCache viewCache) || !viewCache.getViewTransformer().isHideSummaryTasks();
	}

	/** Hides or shows the summary task rows through the view transform (rows only; tasks are untouched). */
	public void setSummaryTasksVisible(boolean visible) {
		if (cache instanceof ViewNodeModelCache viewCache)
			viewCache.getViewTransformer().setHideSummaryTasks(!visible);
	}

	public boolean supportsProjectSummaryTaskToggle() {
		return taskUsage;
	}

	public boolean isProjectSummaryTaskVisible() {
		return cache instanceof ViewNodeModelCache viewCache
				&& viewCache.getVisibleNodes().getTransformer() instanceof NodeCacheTransformer transformer
				&& transformer.isShowProjectSummaryTask();
	}

	/** Shows or hides the project summary row; a display setting, so it is not an undoable edit. */
	public void setProjectSummaryTaskVisible(boolean visible) {
		if (cache instanceof ViewNodeModelCache viewCache
				&& viewCache.getVisibleNodes().getTransformer() instanceof NodeCacheTransformer transformer) {
			transformer.setShowProjectSummaryTask(visible);
			viewCache.update();
		}
	}

	private boolean ownsProjectSummaryFlag() {
		return taskUsage && MenuActionConstants.ACTION_TASK_USAGE.equals(viewName);
	}

	public void storeProjectSummaryTaskVisibility() {
		if (ownsProjectSummaryFlag())
			ProjectSummaryVisibility.edit(project, ProjectSummaryVisibility.View.TASK_USAGE, isProjectSummaryTaskVisible());
	}

	public TimeSpreadSheet getTimeSpreadSheet() {
		return timeSpreadSheet;
	}

	public void forceUpdateOfTimeSpreadSheet() {
		if (!isTimeSpreadSheetReady())
			return;
		// dynamic time spreadsheets don't update themselves for a stange reason fix here
		int height = timeSpreadSheet.hasMeasuredRowHeights() ? spreadSheet.getPreferredSize().height
				: spreadSheet.getRowCount() * ((TimeSpreadSheetModel)timeSpreadSheet.getModel()).getRowMultiple()
						* GraphicConfiguration.getInstance().getRowHeight();
		timeSpreadSheet.setPreferredSize(new Dimension((int)coord.toW(coord.getEnd() - coord.getOrigin()), height));
		timeSpreadSheet.setSize(timeSpreadSheet.getPreferredSize());
		timeSpreadSheet.revalidate();
	}
	
	public void fieldArrayChanged(FieldArrayEvent e) {
		if (!isTimeSpreadSheetReady())
			return;
		int num = e.getFieldArray().size();
		int rowHeight = GraphicConfiguration.getInstance().getRowHeight() * num;
		spreadSheet.setRowHeight(rowHeight);
		forceUpdateOfTimeSpreadSheet(); // because it doesn't update automatically
	}

	public void selectionChanged(SelectionNodeEvent e) {
		if (!isTimeSpreadSheetReady())
			return;
		if (e.getSource() == spreadSheet || !(e.getSource() instanceof CommonSpreadSheet))
			return;
		CommonSpreadSheet sp = (CommonSpreadSheet) e.getSource();
		boolean taskSelection;
		if (taskSpreadsheetCategory.equals(sp.getSpreadSheetCategory())||taskAssignmentSpreadsheetCategory.equals(sp.getSpreadSheetCategory()))
			taskSelection = true;
		else if (resourceSpreadsheetCategory.equals(sp.getSpreadSheetCategory())||resourceAssignmentSpreadsheetCategory.equals(sp.getSpreadSheetCategory()))
			taskSelection = false;
		else
			return;

		ViewTransformer transformer = ((NodeCacheTransformer) cache.getVisibleNodes().getTransformer()).getTransformer();
		NodeFilter filter = transformer.getHiddenFilter();
		if (filter instanceof SelectionFilter) {
			((SelectionFilter) filter).setSelectedNodesImpl(selectedNodesInTopSheet(), taskSelection);
			forceUpdateOfTimeSpreadSheet(); // because it doesn't update automatically
		}
	}

	private boolean isTimeSpreadSheetReady() {
		return spreadSheet != null
			&& spreadSheet.getModel() instanceof CommonSpreadSheetModel
			&& timeSpreadSheet != null
			&& timeSpreadSheet.getModel() instanceof TimeSpreadSheetModel
			&& timeScrollPane != null;
	}

	public UndoController getUndoController() {
		if (showsTasks())
			return project.getUndoController();
		else
			return project.getResourcePool().getUndoController();
	}

	public void zoomIn() {
		coord.zoomIn();
	}

	public void zoomOut() {
		coord.zoomOut();
	}

	/**
	 * Document-derived Microsoft Project behavior: ZoomTimescale with
	 * Selection=True fits the selected tasks in Task Usage and Resource Usage.
	 */
	public boolean canZoomToSelectedTasks() {
		return SelectedTasksTimescaleZoom.canZoom(selectedNodesInTopSheet());
	}

	public void zoomToSelectedTasks() {
		SelectedTasksTimescaleZoom.zoom(selectedNodesInTopSheet(), coord, timeScrollPane);
	}

	public boolean canZoomToProject() {
		return documentFrame != null && SelectedTasksTimescaleZoom.canZoomProject(documentFrame.getProject());
	}

	public void zoomToProject() {
		if (documentFrame != null)
			SelectedTasksTimescaleZoom.zoomProject(documentFrame.getProject(), coord, timeScrollPane);
	}

	public SelectedTasksTimescaleZoom.DateRange getVisibleDateRange() {
		return SelectedTasksTimescaleZoom.visibleRange(coord, timeScrollPane);
	}

	/** The selection in the table of the upper view; empty when that view has no table, for example the WBS chart. */
	private List<?> selectedNodesInTopSheet() {
		return documentFrame == null || documentFrame.getTopSpreadSheet() == null
				? List.of() : documentFrame.getTopSpreadSheet().getSelectedNodesImpl();
	}

	public boolean canZoomIn() {
		return coord.canZoomIn();
	}
	public boolean canZoomOut() {
		return coord.canZoomOut();
	}
	public int getScale() {
		return coord.getTimescaleManager().getCurrentScaleIndex();
	}

	public boolean hasNormalMinWidth() {
		return false;
	}

	public String getViewName() {
		return viewName;
	}

	public boolean showsTasks() {
		return taskUsage;
	}

	public boolean showsResources() {
		return !taskUsage;
	}
	@Override
	public boolean showsTimescale() {
		return true;
	}
	public void onActivate(boolean activate) {
	}
	public boolean isPrintable() {
		return false;
	}
	public void restoreWorkspace(WorkspaceSetting w, int context) {
		Workspace ws = (Workspace) w;
		if (ws.scrollPane != null && timeScrollPane != null) keepCurrentPosition();
		if (spreadSheet != null && ws.spreadSheet != null) {
			spreadSheet.restoreWorkspace(ws.spreadSheet, context);
		}
		if (timeSpreadSheet != null && ws.timeSpreadSheet != null) {
			timeSpreadSheet.restoreWorkspace(ws.timeSpreadSheet, context);
		}
		if (timeSpreadSheet != null && ws.selectedFieldArray != null) {
			timeSpreadSheet.setSelectedFieldArray((ArrayList<Field>) SpreadSheetFieldArray.fromIdArray(ws.selectedFieldArray));
		}
		if (timeScrollPane != null && ws.scrollPane != null) {
			timeScrollPane.restoreWorkspace(ws.scrollPane, context);
		}
		if (supportsSummaryTasksToggle())
			setSummaryTasksVisible(ws.summaryTasksVisible == null || ws.summaryTasksVisible.booleanValue());
		if (supportsProjectSummaryTaskToggle()) {
			boolean visible = Boolean.TRUE.equals(ws.projectSummaryTaskVisible);
			if (ownsProjectSummaryFlag()) visible = ProjectSummaryVisibility.snapshot(project)
				.getOrDefault(ProjectSummaryVisibility.View.TASK_USAGE, visible);
			setProjectSummaryTaskVisible(visible);
		}
		setSpreadsheetGridVisible(gridLinesVisibleFromWorkspace(ws));
		restoreDividerLocation(ws.dividerLocation);
	}
	public WorkspaceSetting createWorkspace(int context) {
		Workspace ws = new Workspace();
		if (spreadSheet != null) {
			ws.spreadSheet = spreadSheet.createWorkspace(context);
		}
		if (timeSpreadSheet != null) {
			ws.timeSpreadSheet = timeSpreadSheet.createWorkspace(context);
			ws.selectedFieldArray = SpreadSheetFieldArray.toIdArray(timeSpreadSheet.getSelectedFieldArray());
		}
		if (timeScrollPane != null) {
			ws.scrollPane = timeScrollPane.createWorkspace(context);
		}
		ws.dividerLocation = getDividerLocation();
		if (supportsSummaryTasksToggle())
			ws.summaryTasksVisible = Boolean.valueOf(isSummaryTasksVisible());
		if (supportsProjectSummaryTaskToggle())
			ws.projectSummaryTaskVisible = Boolean.valueOf(isProjectSummaryTaskVisible());
		ws.gridLinesVisible = gridLinesVisible;
		return ws;
	}

	public static class Workspace implements WorkspaceSetting { 
		private static final long serialVersionUID = 8588696931239304763L;
		WorkspaceSetting spreadSheet;
		WorkspaceSetting timeSpreadSheet;
		Collection<?> selectedFieldArray;
		WorkspaceSetting scrollPane;
		int dividerLocation;
		// Hide Summary Tasks switch of Task Usage; null in workspaces saved before it existed (summary tasks stay visible).
		Boolean summaryTasksVisible;
		// Project summary row switch; null in workspaces saved before it existed (row hidden).
		Boolean projectSummaryTaskVisible;
		// Sheet gridlines switch; null in workspaces saved before it existed (gridlines shown).
		Boolean gridLinesVisible;
		public Boolean getSummaryTasksVisible() {
			return summaryTasksVisible;
		}
		public void setSummaryTasksVisible(Boolean summaryTasksVisible) {
			this.summaryTasksVisible = summaryTasksVisible;
		}
		public Boolean getProjectSummaryTaskVisible() {
			return projectSummaryTaskVisible;
		}
		public void setProjectSummaryTaskVisible(Boolean projectSummaryTaskVisible) {
			this.projectSummaryTaskVisible = projectSummaryTaskVisible;
		}
		public Boolean getGridLinesVisible() {
			return gridLinesVisible;
		}
		public void setGridLinesVisible(Boolean gridLinesVisible) {
			this.gridLinesVisible = gridLinesVisible;
		}
		public WorkspaceSetting getSpreadSheet() {
			return spreadSheet;
		}
		public void setSpreadSheet(WorkspaceSetting spreadSheet) {
			this.spreadSheet = spreadSheet;
		}
		public Collection<?> getSelectedFieldArray() {
			return selectedFieldArray;
		}
		public void setSelectedFieldArray(Collection<?> selectedFieldArray) {
			this.selectedFieldArray = selectedFieldArray;
		}
		public WorkspaceSetting getTimeSpreadSheet() {
			return timeSpreadSheet;
		}
		public void setTimeSpreadSheet(WorkspaceSetting timeSpreadSheet) {
			this.timeSpreadSheet = timeSpreadSheet;
		}
		public WorkspaceSetting getScrollPane() {
			return scrollPane;
		}
		public void setScrollPane(WorkspaceSetting scrollPane) {
			this.scrollPane = scrollPane;
		}
		public int getDividerLocation() {
			return dividerLocation;
		}
		public void setDividerLocation(int dividerLocation) {
			this.dividerLocation = dividerLocation;
		}

	}

	static boolean gridLinesVisibleFromWorkspace(Workspace workspace) {
		// Older serialized workspaces have no field and deserialize it as null.
		return workspace == null || workspace.gridLinesVisible == null
				? true
				: workspace.gridLinesVisible.booleanValue();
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
