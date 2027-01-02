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

import java.awt.Component;
import java.awt.Dimension;
import java.awt.Frame;
import java.awt.Window;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import java.util.ListIterator;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JOptionPane;
import javax.swing.JSplitPane;

import javax.swing.SwingUtilities;
import javax.swing.undo.UndoableEdit;

import com.microproject.ui.dialog.BaselineDialog;
import com.microproject.ui.dialog.DependencyDialog;
import com.microproject.ui.dialog.FindDialog;
import com.microproject.ui.dialog.ResourceLevelingDialogBox;
import com.microproject.ui.dialog.TeamPlannerDialogBox;
import com.microproject.ui.dialog.TimelineDialogBox;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.dialog.CalendarViewDialogBox;
import com.microproject.ui.dialog.CustomFieldsDialogBox;
import com.microproject.ui.dialog.CustomReportDialogBox;
import com.microproject.ui.report.ReportView;
import com.microproject.ui.dialog.MoveProjectDialog;
import com.microproject.ui.dialog.TaskInspectorPanel;
import com.microproject.ui.dialog.UpdateProjectDialogBox;
import com.microproject.ui.dialog.UpdateTaskDialog;
import com.microproject.ui.dialog.calendar.ChangeWorkingTimeDialogBox;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.menu.MenuActionsMap;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.theme.ThemeManager;
import com.microproject.ui.view.IconManager;
import com.microproject.ui.view.collaboration.CollaborationHelper;
import com.microproject.ui.frame.workspace.NamedFrame;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.transform.NodeCacheTransformer;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.command.TaskCommandGateway;
import com.microproject.ui.view.spreadsheet.command.TaskCommandResult;
import com.microproject.ui.view.spreadsheet.command.TaskDependencyIntent;
import com.microproject.ui.view.spreadsheet.command.TaskHierarchyEditIntent;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheet;
import com.microproject.ui.view.spreadsheet.common.SheetSelectionShape;
import com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeEvent;
import com.microproject.ui.view.spreadsheet.selection.event.SelectionNodeListener;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.ui.view.views.BaseView;
import com.microproject.ui.view.views.ChartView;
import com.microproject.ui.view.views.DockableProjectToolView;
import com.microproject.ui.view.views.GanttView;
import com.microproject.ui.view.views.MainView;
import com.microproject.ui.view.views.PertView;
import com.microproject.ui.view.views.ProjectView;
import com.microproject.ui.view.views.ResourceFormView;
import com.microproject.ui.view.views.ResourceView;
import com.microproject.ui.view.views.Searchable;
import com.microproject.ui.view.views.TreeView;
import com.microproject.ui.view.views.TaskFormView;
import com.microproject.ui.view.views.UsageDetailView;
import com.microproject.ui.toolbar.FilterToolBarManager;
import com.microproject.association.InvalidAssociationException;
import com.microproject.command.UpdateProjectCommand;
import com.microproject.configuration.Configuration;
import com.microproject.document.ObjectEvent;
import com.microproject.document.ObjectSelectionEvent;
import com.microproject.document.ObjectSelectionListener;
import com.microproject.field.Field;
import com.microproject.node.Node;
import com.microproject.node.ProjectSummaryRow;
import com.microproject.node.NodeList;
import com.microproject.node.model.WalkersNodeModel;
import com.microproject.node.model.NodeModel;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.node.transform.filtering.NodeFilter;
import com.microproject.node.transform.filtering.ResourceInTeamFilter;
import com.microproject.job.JobQueue;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.HasCalendar;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.HasDependencies;
import com.microproject.ui.view.undo.SwingUndoAdapter;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.schedule.ScheduleEventListener;
import com.microproject.model.task.Project;
import com.microproject.model.task.BaselineRollupOptions;
import com.microproject.model.task.ProjectEvent;
import com.microproject.model.task.ProjectListener;
import com.microproject.model.task.Task;
import com.microproject.model.task.UpdateProjectRequest;
import com.microproject.i18n.Messages;
import com.microproject.timescale.TimeScale;
import com.microproject.timescale.TimeScaleEvent;
import com.microproject.preference.GlobalPreferences;
import com.microproject.undo.UndoController;
import com.microproject.undo.EditListener;
import com.microproject.undo.ProjectStartDateEdit;
import com.microproject.util.Alert;
import com.microproject.util.ClassUtils;
import com.microproject.node.NodeSelections;
import com.microproject.util.Environment;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.workspace.SavableToWorkspace;
import com.microproject.workspace.WorkspaceSetting;
import com.microproject.ribbon.CommandId;
import com.microproject.ribbon.RibbonCommandResult;

/**
 *
 */
@SuppressWarnings("unchecked")
public class DocumentFrame extends NamedFrame implements
		SelectionNodeListener, EditListener, MenuActionConstants, ObjectEvent.Listener, ProjectListener, SavableToWorkspace, ObjectSelectionListener {
	private static final long serialVersionUID = 2075764134837908178L;
	private static final java.util.logging.Logger logger = java.util.logging.Logger.getLogger(DocumentFrame.class.getName());
	protected MainView mainView;
	private JSplitPane taskInspectorSplit;
	private InformationPane informationPane;

	void toggleInformationPane() {
		if (informationPane == null) informationPane = new InformationPane(this);
		if (informationPane.open()) {
			if (!finishInformationEdit()) return;
			informationPane.detach(taskInspectorSplit);
			if (getTopSpreadSheet() != null) getTopSpreadSheet().requestFocusInWindow();
		} else {
			informationPane.showIn(taskInspectorSplit);
		}
		taskInspectorSplit.revalidate();
		taskInspectorSplit.repaint();
	}

	boolean finishInformationEdit() {
		return informationPane == null || informationPane.finish();
	}

	void resumeInformationEdit() {
		if (informationPane != null) informationPane.resumeEdit();
	}

	/**
	 * Asks about input that is not in the project yet and would be lost with this document. When the document may
	 * close, {@link #dropDrafts()} has to follow; until then a refusal elsewhere still leaves the input as it was.
	 */
	boolean mayCloseWithDrafts() {
		return (informationPane == null || informationPane.mayClose()) && viewHost.mayCloseWithTaskFormDraft();
	}

	void dropDrafts() {
		if (informationPane != null) informationPane.dropDraft();
		viewHost.resetTaskFormDraft();
	}

	/** @return what a rebuilt screen has to show again, or null when that is nothing */
	FormDrafts.Entry captureDrafts() {
		TaskFormView form = viewHost.draftedTaskForm();
		boolean paneOpen = informationPane != null && informationPane.open();
		return form == null && !paneOpen ? null : new FormDrafts.Entry(project, paneOpen,
			paneOpen ? informationPane.captureDraft() : null, form == null ? null : form.getViewName(),
			form == null ? null : form.captureDraft());
	}

	void restoreDrafts(FormDrafts.Entry drafts) {
		if (drafts.form() != null) viewHost.restoreTaskFormDraft(drafts.formView(), drafts.form());
		if (!drafts.paneOpen()) return;
		if (informationPane == null || !informationPane.open()) {
			// The pane takes its width from the laid-out window.
			var window = SwingUtilities.getWindowAncestor(this);
			if (window != null) window.validate();
			toggleInformationPane();
		}
		if (drafts.pane() != null) informationPane.restoreDraft(drafts.pane());
	}

	/**
	 * Confirms what is being typed into a cell or a chart drawing, as leaving it does. These editors go with the
	 * view, and unlike the forms they have no draft of their own.
	 */
	void finishCellAndDrawingInput() {
		finishCellInput(this);
		finishDrawingText();
	}

	private static void finishCellInput(java.awt.Container container) {
		for (Component child : container.getComponents()) {
			if (child instanceof CommonSpreadSheet sheet) sheet.finishCurrentOperations();
			else if (child instanceof java.awt.Container nested) finishCellInput(nested);
		}
	}

	/** Whether a pane beside the sheets holds input that is not in the project yet. */
	boolean hasDraft() {
		return hasInformationDraft() || viewHost.draftedTaskForm() != null;
	}

	boolean hasInformationDraft() {
		return informationPane != null && informationPane.dirty();
	}

	void refreshInformationPane() {
		if (informationPane != null) informationPane.queueRefresh();
	}

	private TaskInspectorPanel taskInspectorPanel;
	protected final DocumentStatusBar statusBar = new DocumentStatusBar();
	private final List<Runnable> viewChangeListeners = new java.util.concurrent.CopyOnWriteArrayList<>();
	private ViewBar viewBar;
	private final javax.swing.event.TableModelListener taskGuideListener = event -> refreshTaskGuide();
	private javax.swing.table.TableModel taskGuideModel;

	/** Displays the active sheet’s keyboard selection mode without replacing document warnings. */
	public void setTaskCellExtensionVisible(boolean visible) {
		statusBar.setTaskCellExtensionVisible(visible);
	}
	protected GanttView ganttView;
	protected UsageDetailView taskUsageDetailView;
	protected UsageDetailView resourceUsageDetailView;
	protected PertView pertView;
	protected TreeView wbsView;
	protected TreeView rbsView;
	protected ChartView chartView;
	protected ChartView histogramView;
	protected ResourceView resourceView;
	protected ProjectView projectView;
	protected UsageDetailView taskUsageView;
	ResourceFormView resourceFormView;
	TaskFormView taskFormView;
	TaskFormView taskDetailsFormView;
	private final java.util.concurrent.atomic.AtomicBoolean taskFormRefreshPending = new java.util.concurrent.atomic.AtomicBoolean();
	private final ScheduleEventListener taskFormScheduleListener = event -> queueTaskFormRefresh();
	private final ObjectEvent.Listener taskFormResourceListener = event -> queueTaskFormRefresh();
	private ResourcePool taskFormResourcePool;
	private volatile boolean taskFormListenersRegistered;
	protected UsageDetailView resourceUsageView;
	protected DockableProjectToolView timelineView;
	protected DockableProjectToolView calendarView;
	protected DockableProjectToolView teamPlannerView;
	protected DockableProjectToolView criticalChainNetworkView;
	protected ReportView reportView;
	/** Creates the hosted views on first use and activates the panes; the fields above stay here (#1929). */
	private final transient DocumentViewHost viewHost = new DocumentViewHost(this);
	// Column selection belongs to this document frame.  Keeping it static leaks
	// one document's tracking layout into every other open document.
	FindDialog findDialog = null;
	protected CoordinatesConverter coord;
	protected Project project;
	private ReferenceNodeModelCache taskNodeModelCache;
	private ReferenceNodeModelCache resourceNodeModelCache;
	protected GraphicManager graphicManager;
	protected MenuManager menuManager;
	MenuActionsMap actionsMap = null;
	BaseView activeTopView = null;
	BaseView activeBottomView = null;
	/** Tracks the Resource Graph or Task Form that owns the logical lower-pane ribbon context. */
	final ResourceGraphPaneFocus lowerPaneFocus = new ResourceGraphPaneFocus(() -> this.mainView,
		() -> activeBottomView instanceof ChartView || activeBottomView instanceof TaskFormView
			? (Component) activeBottomView : null,
		() -> {
			GraphicManager manager = getGraphicManager();
			if (manager.getCurrentFrame() == this) {
				manager.updateRibbonContext(getRibbonContextViewId());
				manager.refreshNamedFilterRibbon();
			}
		},
		() -> {
			if (activeBottomView instanceof ChartView) getGraphicManager().syncGanttViewRibbonState();
		});
	private CalendarViewDialogBox calendarViewDialog;
	private CustomReportDialogBox customReportDialog;
	/** Result of the last typed task command route, consumed by menu/ribbon actions. */
	RibbonCommandResult lastTaskCommandResult;
	final ResourceLevelingCommands resourceLeveling = new ResourceLevelingCommands(this);
	private final TaskCommandRouter taskCommands = new TaskCommandRouter(this);

	/** Returns the semantic outcome most recently published by the task route. */
	public RibbonCommandResult getLastTaskCommandResult() {
		return lastTaskCommandResult;
	}

	// keep state of pushed buttons so i can reset them when a view is reactivated
	String lastTopButton = null;
	String lastBottomButton = ACTION_NO_SUB_WINDOW;
	String lastBottomViewName;
	private CommonSpreadSheet reportDetailSelectionSource;
	private static final String[] BOTTOM_VIEW_ACTIONS = {
		ACTION_HISTOGRAM,
		ACTION_CHARTS,
		ACTION_TASK_USAGE,
		ACTION_RESOURCE_USAGE,
		ACTION_RESOURCE_FORM,
		ACTION_TASK_FORM,
		ACTION_TASK_DETAILS_FORM,
		ACTION_REPORT_DETAIL_GANTT
	};
	Workspace workspace;
	FilterToolBarManager filterToolBarManager = null;
	JobQueue jobQueue = null;
	public GraphicManager getGraphicManager() {
		return graphicManager;
	}

	protected NodeModel getTaskModel() {
		return project.getTaskModel();
	}

	protected NodeModel getResourceModel() {
		return project.getResourceModel();
	}

	public JobQueue getJobQueue(){
		if (jobQueue==null){
			jobQueue=new JobQueue("GraphicManager",true);
		}
		return jobQueue;
	}

	public ReferenceNodeModelCache getTaskNodeModelCache() {
		if (taskNodeModelCache == null)
			taskNodeModelCache = NodeModelCacheFactory.createTaskNodeModelCache(project, getTaskModel());
		return taskNodeModelCache;
	}
	public ReferenceNodeModelCache getResourceNodeModelCache() {
		if (resourceNodeModelCache == null)
			resourceNodeModelCache = NodeModelCacheFactory.createResourceNodeModelCache(project.getResourcePool(), getResourceModel());
		return resourceNodeModelCache;
	}

	public ReferenceNodeModelCache getReferenceCache(boolean task) {
		ReferenceNodeModelCache cache = (task) ? getTaskNodeModelCache()
				: getResourceNodeModelCache();
		return cache;
	}

	public NodeModelCache createCache(boolean task, String viewName) {
		return NodeModelCacheFactory.getInstance().createFilteredCache(
				getReferenceCache(task), viewName,null);
	}

	public DocumentFrame(GraphicManager parentFrame, final Project project,String id) {
		super(id, IconManager.getHalfSizedIcon("view.gantt"));

		this.graphicManager = parentFrame;
		this.menuManager = graphicManager.getMenuManager();
		filterToolBarManager = Environment.isNewLook() ? FilterToolBarManager.create(menuManager) : null;

		this.project = project;
		coord = new CoordinatesConverter(project);
		coord.addTimeScaleListener(event -> {
			updateStatusBarZoom();
			// The scale also changes without a ribbon command, for example by following the selection.
			if (event.getType() == TimeScaleEvent.ChangeType.SCALE && graphicManager.getCurrentFrame() == this)
				graphicManager.setZoomButtons();
		});

		project.addObjectListener(this); // for project name changes
		getGraphicManager().getPreferences().addObjectListener(this);

		project.getObjectSelectionEventManager().addListener(this);
		setPreferredSize(new Dimension(800, 600));
		setMainView(true);

	}
	private void updateStatusBarZoom() {
		var timescales = coord.getTimescaleManager();
		int count = timescales.getScaleCount();
		int index = timescales.getCurrentScaleIndex();
		TimeScale scale = count > 0 && index >= 0 && index < count ? timescales.getScale() : null;
		statusBar.setZoom(index, count, scale);
	}

	/** Shows the timescale zoom only while an upper or lower view has a timescale. */
	void refreshStatusBarViews() {
		statusBar.showViews(activeTopView, activeBottomView);
	}

	/** Recounts after a top view switch, which emits no selection event of its own. */
	void refreshStatusBarSelection() {
		refreshInformationPane();
		SpreadSheet sheet = getTopSpreadSheet();
		statusBar.showSelection(sheet == null ? List.of() : sheet.getSelectedNodes(), activeTopView);
	}

	private void setMainView(boolean activate) {
		// The previous main view lives inside the previous inspector split. Remove that split:
		// BorderLayout keeps only the newest CENTER child in layout, so a stale split would stay
		// at its old bounds, paint first-index on top, and cover the document with gray (#1447).
		if (timelineSplit != null) {
			timelineFocus.detach();
			remove(timelineSplit);
			timelineSplit = null;
		}
		else if (taskInspectorSplit != null)
			remove(taskInspectorSplit);
		else if (mainView != null)
			remove(mainView);
		mainView = new MainView();
		mainView.setDividerDoubleClickHandler(this::deactivateBottomView);
		mainView.setBorder(null);
		setLayout(new BorderLayout()); // main view fills the center, status bar below
		taskInspectorPanel = new TaskInspectorPanel(this::navigateInspectorPredecessor,
			task -> getGraphicManager().setTaskModeAutomatic(task),
			task -> getGraphicManager().canSetTaskModeAutomatic(task),
			(task, ignore) -> setIgnoreWarnings(List.of(task), ignore),
			task -> project != null && !project.isReadOnly() && !task.isReadOnly());
		taskInspectorPanel.setVisible(false);
		taskInspectorSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, taskInspectorPanel, mainView);
		taskInspectorSplit.setBorder(null);
		taskInspectorSplit.setDividerSize(0);
		taskInspectorSplit.setResizeWeight(0.0);
		taskInspectorSplit.setDividerLocation(0);
		add(taskInspectorSplit, BorderLayout.CENTER);
		add(statusBar, BorderLayout.SOUTH);
		statusBar.showViewButtons(this, menuManager);
		if (viewBar == null)
			viewBar = new ViewBar(this, menuManager, ViewBarVisibility.shared());
		add(viewBar, BorderLayout.WEST);
		updateStatusBarZoom();
		refreshStatusBarViews();
		statusBar.showNewTaskMode(project);

		// wait until everything is initialized before activating the gantt view
		if (activate) {
			Project owner = project;
			MainView installedView = mainView;
			SwingUtilities.invokeLater(() -> {
				// Close and workspace reconstruction may retire this initial view before delivery.
				if (project == null || project != owner || mainView != installedView) return;
				if (GraphicManager.getLastWorkspace() == null) {
					if (isEditingResourcePool()) {
						activateResourceView();
					} else {
						activateGanttView();
					}
				}
				if (ownsSharedViewControls()) getGraphicManager().setButtonState(null,project); // disable buttons for this active document only
			});
		}

	}

	List<Node> getSelectedNodes(boolean excludeReadOnly) {
		CommonSpreadSheet spreadSheet = getTopSpreadSheet();
		List<Node> nodes = null;
		if (spreadSheet != null) {
			nodes = spreadSheet.getSelectedNodes();
			if (nodes != null && nodes.isEmpty()) {
				Node currentNode = spreadSheet.getCurrentRowNode();
				if (currentNode != null) {
					nodes = new ArrayList<>(1);
					nodes.add(currentNode);
				}
			}
		} else if (activeTopView instanceof TreeView) {
			nodes = ((TreeView) activeTopView).getSelectedNodes();
		}
		if (nodes == null || nodes.isEmpty())
			return null;
		if (excludeReadOnly) {
			nodes.removeIf(n -> ClassUtils.isObjectReadOnly(n.getImpl()));
		}

		return nodes;
	}

	Object getSelectedImpl() {
		CommonSpreadSheet spreadSheet = getTopSpreadSheet();
		if (spreadSheet != null)
			return spreadSheet.getCurrentRowImpl();
		if (activeTopView instanceof TreeView)
			return ((TreeView) activeTopView).getSelectedImpl();
		return null;
	}

	boolean doBaselineDialog(boolean save) {
		finishAnyOperations();
		List<Object> selectedTasks = getSelectedImpls(true);
		List<Node> selectedTaskNodes = new ArrayList<>(getSelectedTaskNodes(true, true));

		BaselineDialog baselineDialog = BaselineDialog.getInstance(getGraphicManager().getFrame(),
				null, save,hasAtLeastOneTaskSelected());
		if (save) {
			baselineDialog.setBeforeAccept(form -> {
				List<?> target = form.isEntireProject() ? null : selectedTasks;
			BaselineRollupOptions options = form.isEntireProject() ? BaselineRollupOptions.NONE
				: new BaselineRollupOptions(form.isRollupToSummaryTasks(), form.isRollupFromSubtasks());
				if (!getProject().hasBaselineData(form.getBaselineNumber(), form.isEntireProject(), target, options))
					return true;
				return PopupDialogSupport.showConfirmDialog(baselineDialog,
					UsabilityStrings.text("baseline.overwritePrompt"), UsabilityStrings.text("baseline.overwriteTitle"),
					JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION;
			});
		}
		if (!baselineDialog.doModal())
			return false;
		boolean entireProject = baselineDialog.getForm().isEntireProject();
		List<Object> selection = entireProject ? null : selectedTasks;
		boolean applied = applyBaseline(getProject(), save, baselineDialog.getForm(), selection);
		if (applied && !selectedTaskNodes.isEmpty()) {
			SpreadSheet sheet = getActiveSpreadSheet();
			if (sheet != null) sheet.restoreTaskRowSelection(selectedTaskNodes);
		}
		return applied;
	}

	/**
	 * Applies a confirmed baseline dialog choice.  Keeping this operation separate
	 * from the Swing dialog makes the command path testable all the way through
	 * the project snapshot write, rather than only as far as opening a dialog.
	 */
	static boolean applyBaseline(Project project, boolean save, BaselineDialog.Form form, List<?> selection) {
		if (project == null || form == null) {
			return false;
		}
		Integer baselineNumber = Integer.valueOf(form.getBaselineNumber());
		boolean entireProject = form.isEntireProject();
		BaselineRollupOptions rollupOptions = save && !entireProject
			? new BaselineRollupOptions(form.isRollupToSummaryTasks(), form.isRollupFromSubtasks())
			: BaselineRollupOptions.NONE;
		var change = save
			? project.saveCurrentToSnapshot(baselineNumber, entireProject, selection, rollupOptions)
			: project.clearSnapshot(baselineNumber, entireProject, selection);
		String presentationName = save
			? "SaveSnapshot: Project " + project.getName() + "(" + project.getUniqueId() + ")"
			: "ClearSnapshot";
		SwingUndoAdapter.post(project.getUndoController().getEditSupport(), change, presentationName);
		return true;
	}

	void doChangeWorkingTimeDialog(boolean restrict) {
		finishAnyOperations();
		Object rowObject = getSelectedImpl();
		WorkingCalendar wc = null;
		List<WorkingCalendar> documentCalendars = null;
		if (rowObject instanceof HasCalendar hasCalendar) {
			wc = (WorkingCalendar) hasCalendar.getWorkCalendar();
			if (rowObject instanceof ResourceImpl resource) {
				documentCalendars = resource.getResourcePool().extractCalendars();
			}
		}
		if (wc == null)
			wc = (WorkingCalendar) getProject().getWorkCalendar();
		CalendarService service = CalendarService.getInstance();

		ChangeWorkingTimeDialogBox dlg = ChangeWorkingTimeDialogBox
				.getInstance(getGraphicManager().getFrame(), project,wc, documentCalendars,restrict,this.getUndoController());
		dlg.doModal();
	}

	/** The window containing this document, not whichever document subsequently gains focus. */
	Frame dialogOwner() {
		Window window = SwingUtilities.getWindowAncestor(this);
		return window instanceof Frame owner ? owner : getGraphicManager().getFrame();
	}

	/** A new plan may move no task and so announce no change, while the chart draws its buffers. */
	public void planChanged() {
		getGraphicManager().setButtonState(getSelectedImpl(), project);
		repaint();
	}

	void doLevelResourcesDialog() {
		finishAnyOperations();
		if (java.awt.GraphicsEnvironment.isHeadless())
			return;
		ResourceLevelingDialogBox.getInstance(dialogOwner(), project, this::planChanged).setVisible(true);
		getGraphicManager().setButtonState(getSelectedImpl(), project);
	}

	void doCriticalChainDialog() {
		finishAnyOperations();
		if (java.awt.GraphicsEnvironment.isHeadless())
			return;
		ResourceLevelingDialogBox.getCriticalChainInstance(dialogOwner(), project, this::planChanged).setVisible(true);
		getGraphicManager().setButtonState(getSelectedImpl(), project);
	}

	void doDelegateTasksDialog() {
		finishAnyOperations();
		activateTopView(getTeamPlannerView(), ACTION_DELEGATE_TASKS);

	}

	boolean doUpdateTasksDialog() {
		finishAnyOperations();
		List<Node> nodes = getSelectedNodes(true); //nodes, not impls!
		if (nodes == null)
			return false;

		UpdateTaskDialog dlg = UpdateTaskDialog.getInstance(getGraphicManager().getFrame(),
				nodes);
		dlg.setLocationRelativeTo(getGraphicManager().getFrame());
		return dlg.doModal();

	}

	RibbonCommandResult doUpdateProjectDialog(String commandId) {
		finishAnyOperations();
		boolean hasSelectedTasks = hasAtLeastOneTaskSelected();
		UpdateProjectDialogBox.Form form = new UpdateProjectDialogBox.Form(project.context());
		java.util.Date effectiveStatusDate = new java.util.Date(project.getStatusDate());
		form.setUpdateDate(effectiveStatusDate);
		form.setRescheduleDate(effectiveStatusDate);
		form.setEntireProject(!hasSelectedTasks);
		UpdateProjectDialogBox dlg = UpdateProjectDialogBox.getInstance(
				getGraphicManager().getFrame(), form, hasSelectedTasks);
		if (dlg.doModal()) {
			UpdateProjectRequest request;
			try {
				request = new UpdateProjectRequest(
						com.microproject.util.DateTime.nextDay(dlg.getForm().getActiveDate().getTime()),
						dlg.getForm().getUpdate().booleanValue(), dlg.getForm().getProgress().booleanValue(),
						dlg.getForm().getEntireProject().booleanValue());
			} catch (IllegalArgumentException | NullPointerException invalidInput) {
				return RibbonCommandResult.rejected(commandId, "invalid-input").withActiveView("task");
			}
			UpdateProjectCommand cmd = new UpdateProjectCommand(project, request);
			List<Task> targets;
			if (request.entireProject()) {
				List<Task> projectTasks = project.getTaskList();
				targets = new ArrayList<>(projectTasks.size());
				targets.addAll(projectTasks);
			} else {
				List<?> selectedImpls = getSelectedImpls(true);
				targets = new ArrayList<>(selectedImpls.size());
				for (Object value : selectedImpls) if (value instanceof Task task) targets.add(task);
			}
			List<Long> changed = cmd.execute(targets, project.getUndoController().getEditSupport());
			return (changed.isEmpty() ? RibbonCommandResult.noChange(commandId)
				: RibbonCommandResult.changed(commandId, changed)).withActiveView("task");
		}
		return new RibbonCommandResult(commandId, RibbonCommandResult.Status.NO_CHANGE,
				"dialog-cancelled").withActiveView("task");
	}

	void doDefineCodeDialog() {
		finishAnyOperations();
		List<?> selectedImpls = getSelectedImpls(false);
		List<Task> selected = new ArrayList<>(selectedImpls.size());
		for (Object value : selectedImpls) if (value instanceof Task task) selected.add(task);
		new CustomFieldsDialogBox(getGraphicManager().getFrame(), project, selected).setVisible(true);
	}

	void doRecurringTaskDialog() {
		finishAnyOperations();
		new RecurringTaskCoordinator().openDialogAndInsert(this);
	}

	private JSplitPane timelineSplit;
	final ResourceGraphPaneFocus timelineFocus = new ResourceGraphPaneFocus(() -> this, () -> timelineView,
		() -> {
			if (getGraphicManager().getCurrentFrame() == this)
				getGraphicManager().updateRibbonContext(getRibbonContextViewId());
		}, null);

	public boolean isTimelineVisible() {
		return timelineSplit != null && timelineSplit.getTopComponent() != null;
	}

	void toggleTimelineView() {
		finishAnyOperations();
		setTimelineVisible(!isTimelineVisible());
	}

	/** Close the auxiliary pane, not the current project view or a different document. */
	void closeTimelinePane() {
		if (!isTimelineVisible() || getGraphicManager().getCurrentFrame() != this) return;
		var workingView = getActiveTopView();
		setTimelineVisible(false);
		SwingUtilities.invokeLater(() -> {
			if (getGraphicManager().getCurrentFrame() != this || isTimelineVisible() || getActiveTopView() != workingView) return;
			SpreadSheet sheet = getTopSpreadSheet();
			if (sheet != null && sheet.isShowing()) sheet.requestFocusInWindow();
			else if (workingView instanceof java.awt.Component component && component.isShowing()) component.requestFocusInWindow();
		});
	}

	void setTimelineVisible(boolean show) {
		if (show == isTimelineVisible()) return;
		if (show && activeTopView instanceof GanttView view && view.getGantt() != null
				&& view.getGantt().getInteractor() != null)
			view.getGantt().getInteractor().cancelSplitMode();
		if (show) {
			remove(taskInspectorSplit);
			ThemeManager.refreshReattachedView(getTimelineView());
			timelineSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, getTimelineView(), taskInspectorSplit);
			timelineSplit.setBorder(null);
			timelineSplit.setDividerLocation(Math.min(200, Math.max(50, getHeight() / 3)));
			add(timelineSplit, BorderLayout.CENTER);
		} else {
			remove(timelineSplit);
			timelineSplit.setTopComponent(null);
			timelineSplit.setBottomComponent(null);
			timelineSplit = null;
			add(taskInspectorSplit, BorderLayout.CENTER);
		}
		timelineFocus.track(show, false);
		if (getGraphicManager().getCurrentFrame() == this)
			menuManager.setActionSelected(ACTION_TIMELINE, show);
		revalidate();
		repaint();
	}

	void doCalendarViewDialog() {
		if (!SwingUtilities.isEventDispatchThread()) {
			SwingUtilities.invokeLater(this::doCalendarViewDialog);
			return;
		}
		finishAnyOperations();
		try {
			if (calendarViewDialog == null || !calendarViewDialog.isDisplayable())
				calendarViewDialog = new CalendarViewDialogBox(getGraphicManager().getFrame(), project);
			calendarViewDialog.setLocationRelativeTo(getGraphicManager().getFrame());
			calendarViewDialog.setVisible(true);
			calendarViewDialog.toFront();
			calendarViewDialog.requestFocus();
		} catch (RuntimeException exception) {
			logger.log(Level.WARNING, "Calendar view could not be displayed", exception);
			Alert.error(exception.getMessage(), this);
		}
	}

	void doCustomReportDialog() {
		finishAnyOperations();
		if (project == null) return;
		if (customReportDialog == null || !customReportDialog.isDisplayable()) {
			var dialog = new CustomReportDialogBox(getGraphicManager().getFrame(), project);
			customReportDialog = dialog;
			dialog.setPresetChangedListener(() -> {
				if (reportView != null) reportView.refreshNamedReports();
			});
			dialog.addWindowListener(new java.awt.event.WindowAdapter() {
				@Override public void windowClosed(java.awt.event.WindowEvent event) {
					if (customReportDialog == dialog) customReportDialog = null;
				}
			});
		}
		customReportDialog.setVisible(true);
		customReportDialog.toFront();
	}

	/**
	 * Routes a task command through the same typed pipeline used by all
	 * presentations.  The legacy do* methods remain virtual and callable by
	 * integrations; a subclass which overrides one of them is treated as a
	 * dispatched legacy adapter when it does not publish a semantic result.
	 */
	/** Single reason for every collaboration-lock rejection of a task command. */
	static final String LOCK_DENIED_REASON = "collaboration-lock-denied";

	public RibbonCommandResult routeTaskCommand(CommandId command) {
		return taskCommands.route(command);
	}

	/**
	 * Shared document/selection precondition: null when the command may proceed.
	 * {@code minimumCount <= 0} checks only the document (Level All / Clear All).
	 */
	RibbonCommandResult editableTaskRejection(CommandId command,
			ActiveTaskSelectionResolver.Selection selection, int minimumCount) {
		String reason = project == null ? "no-active-document"
			: project.isReadOnly() ? "document-read-only"
			: hasProjectSummaryRowSelected() ? "project-summary-row-selected"
			: minimumCount <= 0 || selection.isEligible(minimumCount) ? null
			: selection.rejectionReason().isEmpty() ? "selection-too-small" : selection.rejectionReason();
		return reason == null ? null : rejectedWithSelection(command, reason, selection.stableTaskIds());
	}

	/** True when the active task sheet selection includes the synthetic whole-project row. */
	public boolean hasProjectSummaryRowSelected() {
		SpreadSheet sheet = getActiveSpreadSheet();
		return sheet != null && sheet.getSelectedNodes().stream()
				.anyMatch(node -> node instanceof ProjectSummaryRow);
	}

	RibbonCommandResult rejectedWithSelection(CommandId command, String reason, List<Long> selectedIds) {
		return RibbonCommandResult.rejected(command.actionId(), reason)
			.withSelectedTaskIds(selectedIds).withActiveView(getTopViewId());
	}

	static List<Task> taskImpls(List<Node> nodes) {
		return nodes.stream().map(Node::getImpl).filter(Task.class::isInstance).map(Task.class::cast).toList();
	}

	/**
	 * Pressed state of the selected-task toggles (Manually Schedule, Auto Schedule, Inactivate)
	 * comes from the model of the selected tasks, never from the button's own toggling: a
	 * toggle is pressed only when every selected task is in that state, so mixed selections
	 * and empty selections are not pressed.
	 */
	void syncTaskStateToggles() {
		if (menuManager == null || !ownsSharedViewControls())
			return;
		List<Task> selected = activeTopView == null ? List.of() : taskImpls(resolveTaskSelection(false, true).nodes());
		boolean any = !selected.isEmpty();
		menuManager.setActionSelected(ACTION_TASK_MODE_MANUAL, any && selected.stream().allMatch(Task::isManuallyScheduled));
		menuManager.setActionSelected(ACTION_TASK_MODE_AUTOMATIC, any && selected.stream().noneMatch(Task::isManuallyScheduled));
		menuManager.setActionSelected(ACTION_INACTIVATE_TASK, any && selected.stream().allMatch(Task::isInactiveTask));
	}

	public boolean canNavigateToNextOverallocatedTask() {
		if (project == null || getActiveSpreadSheet() == null) return false;
		return switch (getTopViewId()) {
			case ACTION_GANTT, ACTION_TRACKING_GANTT, ACTION_TASK_SHEET, ACTION_CCPM_MANAGEMENT, ACTION_NETWORK, ACTION_WBS,
				ACTION_TASK_USAGE, ACTION_TASK_USAGE_DETAIL -> true;
			default -> false;
		};
	}

	/** Test seam: replaces the resource picker dialog; receives all resources and returns the chosen ones. */
	java.util.function.Function<List<com.microproject.model.resource.Resource>, List<com.microproject.model.resource.Resource>> levelResourcePicker;

	static List<Long> taskIds(List<Node> nodes) {
		return ActiveTaskSelectionResolver.resolve(nodes, false, false, true).stableTaskIds();
	}

	private void publishTaskCommandResult(CommandId command, RibbonCommandResult.Status status,
			String reason, List<Node> nodes) {
		List<Long> selectedTaskIds = ActiveTaskSelectionResolver.resolve(nodes, false, false, true)
			.stableTaskIds();
		List<Long> affectedTaskIds = status == RibbonCommandResult.Status.REJECTED
			|| status == RibbonCommandResult.Status.FAILED ? List.of() : selectedTaskIds;
		lastTaskCommandResult = new RibbonCommandResult(command.actionId(), status, reason,
			selectedTaskIds, affectedTaskIds, getTopViewId());
	}

	private void publishTaskCommandResultWithSelectedIds(CommandId command, RibbonCommandResult.Status status,
			String reason, List<Long> selectedTaskIds) {
		lastTaskCommandResult = new RibbonCommandResult(command.actionId(), status, reason,
			selectedTaskIds, List.of(), getTopViewId());
	}

	public void doLinkTasks() {
		// Capture the selection before finishing an editor.  Stopping a cell
		// editor can clear the JTable selection, which previously made the
		// ribbon command silently return even though it was enabled.
		ActiveTaskSelectionResolver.Selection selection = resolveTaskSelection(true, true);
		List<Node> taskNodes = new ArrayList<>(selection.nodes());
		SpreadSheet sheet = getActiveSpreadSheet();
		TaskHierarchyEditIntent.SelectionSnapshot snapshot = sheet == null ? null : sheet.captureTaskDependencySelection();
		String selectionReason = selection.rejectionReason().isEmpty()
			? "selection-too-small" : selection.rejectionReason();
		publishTaskCommandResultWithSelectedIds(CommandId.LINK, RibbonCommandResult.Status.REJECTED,
			selectionReason, selection.stableTaskIds());
		if (taskNodes.size() > 1)
			rememberUndoRedoSelection(taskNodes);
		GraphicManager.traceUi("link start selectedTasks=" + taskNodes.size()
				+ " undo=" + canUndoState() + " redo=" + canRedoState());
		finishAnyOperations();
		try {
			// Same read-only/selection resolution as the other task commands; Link keeps its own
			// min-count and locks inside TaskCommandGateway (no second lock here).
			RibbonCommandResult rejection = editableTaskRejection(CommandId.LINK, selection, 2);
			if (rejection != null) {
				lastTaskCommandResult = rejection;
				GraphicManager.traceUi("link rejected reason=" + rejection.reason() + " selectedTasks=" + taskNodes.size());
				return;
			}
			if (snapshot == null) {
				publishTaskCommandResult(CommandId.LINK, RibbonCommandResult.Status.REJECTED,
					"task-selection-not-stable", taskNodes);
				GraphicManager.traceUi("link rejected reason=task-selection-not-stable selectedTasks=" + taskNodes.size());
				return;
			}
			TaskCommandResult result = TaskCommandGateway.execute(sheet,
				new TaskDependencyIntent(TaskDependencyIntent.Operation.LINK, snapshot.tasks(),
					snapshot.projectionRevision(), null), this);
			publishDependencyCommandResult(CommandId.LINK, result, taskNodes);
			if (result.status() == TaskCommandResult.Status.CHANGED
					|| result.status() == TaskCommandResult.Status.NO_CHANGE)
				sheet.restoreTaskRowSelection(taskNodes);
			refreshUndoButtonsSafely();
			GraphicManager.traceUi("link complete selectedTasks=" + taskNodes.size()
				+ " result=" + result.status() + " undo=" + canUndoState() + " redo=" + canRedoState());
		} catch (InvalidAssociationException e) {
			publishTaskCommandResult(CommandId.LINK, RibbonCommandResult.Status.REJECTED,
				"invalid-association", taskNodes);
			GraphicManager.traceUi("link rejected reason=invalid-association message=" + e.getMessage());
			Alert.error(e.getMessage(),this);
		}
	}
	public void doUnlinkTasks() {
		ActiveTaskSelectionResolver.Selection selection = resolveTaskSelection(true, true);
		List<Node> taskNodes = new ArrayList<>(selection.nodes());
		SpreadSheet sheet = getActiveSpreadSheet();
		TaskHierarchyEditIntent.SelectionSnapshot snapshot = sheet == null ? null : sheet.captureTaskDependencySelection();
		String selectionReason = selection.rejectionReason().isEmpty()
			? "no-selection" : selection.rejectionReason();
		publishTaskCommandResultWithSelectedIds(CommandId.UNLINK, RibbonCommandResult.Status.REJECTED,
			selectionReason, selection.stableTaskIds());
		if (taskNodes.size() > 1)
			rememberUndoRedoSelection(taskNodes);
		GraphicManager.traceUi("unlink start selectedTasks=" + taskNodes.size()
				+ " undo=" + canUndoState() + " redo=" + canRedoState());
		finishAnyOperations();
		RibbonCommandResult rejection = editableTaskRejection(CommandId.UNLINK, selection, 1);
		if (rejection != null) {
			lastTaskCommandResult = rejection;
			GraphicManager.traceUi("unlink rejected reason=" + rejection.reason());
			return;
		}
		if (snapshot == null) {
			publishTaskCommandResult(CommandId.UNLINK, RibbonCommandResult.Status.REJECTED,
				"task-selection-not-stable", taskNodes);
			GraphicManager.traceUi("unlink rejected reason=task-selection-not-stable selectedTasks=" + taskNodes.size());
			return;
		}
		TaskDependencyIntent.DependencyTarget selectedDependencyTarget = null;
		if (taskNodes.size() == 1 && taskNodes.getFirst().getImpl() instanceof HasDependencies dependencies
				&& !java.awt.GraphicsEnvironment.isHeadless()) {
			List<Dependency> incident = DependencyService.getInstance()
				.getIncidentDependencies(dependencies);
			if (incident.size() > 1) {
				Dependency selected = DependencyDialog.chooseDependency(this, incident);
				if (selected == null) {
					publishTaskCommandResult(CommandId.UNLINK, RibbonCommandResult.Status.REJECTED,
						"dependency-not-selected", taskNodes);
					GraphicManager.traceUi("unlink cancelled reason=dependency-not-selected");
					return;
				}
				selectedDependencyTarget = TaskDependencyIntent.DependencyTarget.from(selected);
			}
		}
		TaskCommandResult result;
		try {
			result = TaskCommandGateway.execute(sheet,
				new TaskDependencyIntent(TaskDependencyIntent.Operation.UNLINK, snapshot.tasks(),
					snapshot.projectionRevision(), selectedDependencyTarget), this);
		} catch (InvalidAssociationException unexpectedValidationFailure) {
			publishTaskCommandResult(CommandId.UNLINK, RibbonCommandResult.Status.REJECTED,
				"invalid-association", taskNodes);
			Alert.error(unexpectedValidationFailure.getMessage(), this);
			return;
		}
		publishDependencyCommandResult(CommandId.UNLINK, result, taskNodes);
		if (result.status() == TaskCommandResult.Status.CHANGED
				|| result.status() == TaskCommandResult.Status.NO_CHANGE)
			sheet.restoreTaskRowSelection(taskNodes);
		refreshUndoButtonsSafely();
		GraphicManager.traceUi("unlink complete selectedTasks=" + taskNodes.size()
				+ " result=" + result.status() + " undo=" + canUndoState() + " redo=" + canRedoState());
	}

	private void publishDependencyCommandResult(CommandId command, TaskCommandResult result, List<Node> taskNodes) {
		String reason = switch (result.status()) {
		case LOCKED -> LOCK_DENIED_REASON;
		case STALE_PROJECTION -> "stale-projection";
		case MISSING_TASK -> result.reason();
		case INVALID_INTENT -> result.reason();
		case REJECTED -> result.reason();
		default -> "";
		};
		RibbonCommandResult.Status status = switch (result.status()) {
		case CHANGED -> RibbonCommandResult.Status.CHANGED;
		case NO_CHANGE -> RibbonCommandResult.Status.NO_CHANGE;
		default -> RibbonCommandResult.Status.REJECTED;
		};
		if (status == RibbonCommandResult.Status.NO_CHANGE)
			publishTaskCommandResultWithSelectedIds(command, status, reason, taskIds(taskNodes));
		else
			publishTaskCommandResult(command, status, reason, taskNodes);
	}

	public void doUndoRedo(boolean isUndo) {
		if (!isActive() || rejectRetiredHistory())
			return;
		GraphicManager.traceUi((isUndo ? "undo" : "redo") + " start canUndo=" + canUndoState() + " canRedo=" + canRedoState());
		SelectionSnapshot selectionSnapshot = SelectionSnapshot.capture(this, undoRedoSelectionForCurrentSheet());
		if (selectionSnapshot.selectedNodes.size() > 1
				&& (selectionSnapshot.selectionShape == null || selectionSnapshot.selectionShape.isRowHeader()))
			rememberUndoRedoSelection(selectionSnapshot.selectedNodes);
		finishAnyOperations();
		UndoController undoController=getUndoController();
		if (rejectRetiredHistory()) return;
		if (undoController!=null && !CollaborationHelper.tryLockHistoryStep(project, undoController, isUndo, this)) {
			GraphicManager.traceUi((isUndo ? "undo" : "redo") + " refused: task held by another editor");
			return;
		}
		if (undoController!=null){
			Project historyOwner = project;
			if (isUndo)
				undoController.undo();
			else
				undoController.redo();
			refreshUndoButtons();
			selectionSnapshot.restore();
			// Restoring the same row can leave Swing's selection model unchanged,
			// therefore no SelectionNodeEvent is emitted.  Recompute command
			// enablement explicitly so hierarchy actions reflect the post-undo model.
			refreshHistorySelectionButtons(historyOwner);
			// Node-cache projection may finish on the next EDT turn. Refresh once
			// more after that projection so ribbon state cannot lag the model.
			SwingUtilities.invokeLater(() -> refreshHistorySelectionButtons(historyOwner));
			GraphicManager.traceUi((isUndo ? "undo" : "redo") + " complete canUndo=" + canUndoState() + " canRedo=" + canRedoState()
					+ " selectedTasks=" + getSelectedTaskNodes(false, true).size());
		}
	}

	private void refreshHistorySelectionButtons(Project owner) {
		// The shared ribbon must follow the document currently owning it, not a queued prior Undo.
		if (owner != null && project == owner && ownsSharedViewControls())
			getGraphicManager().setButtonState(getSelectedImpl(), owner);
	}

	private boolean canUndoState() {
		UndoController controller = getUndoController();
		return controller != null && controller.canUndo();
	}

	private boolean canRedoState() {
		UndoController controller = getUndoController();
		return controller != null && controller.canRedo();
	}

	static final class SelectionSnapshot {
		private final DocumentFrame frame;
		private final Project project;
		private final String topViewId;
		private final long intentRevision;
		private final boolean wholeRowHighlight, rowHeaderSelection, columnHeaderSelection;
		private final SheetSelectionShape selectionShape;
		private long restoreRevision = -1;
		private final CommonSpreadSheet spreadSheet;
		final List<Node> selectedNodes;
		private final Node node;
		private final Object impl;
		private final int row;
		private final int column;
		/** The chart held the keyboard focus, so restoring the rows must not pull it into the table. */
		private final boolean focusInChart = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
			.getPermanentFocusOwner() instanceof com.microproject.ui.view.gantt.Gantt;

		private SelectionSnapshot(DocumentFrame frame, CommonSpreadSheet spreadSheet, Node node, Object impl,
				int row, int column, List<Node> selectedNodes, SheetSelectionShape selectionShape) {
			this.frame = frame;
			this.project = frame.getProject();
			this.topViewId = frame.getTopViewId();
			this.intentRevision = spreadSheet == null ? -1 : spreadSheet.selectionIntentRevision();
			this.wholeRowHighlight = spreadSheet != null && spreadSheet.isWholeRowAroundActiveCell();
			this.rowHeaderSelection = spreadSheet != null && spreadSheet.isRowHeaderSelectionActive();
			this.columnHeaderSelection = spreadSheet != null && spreadSheet.isHeaderColumnSelectionActive();
			this.spreadSheet = spreadSheet;
			this.node = node;
			this.impl = impl;
			this.row = row;
			this.column = column;
			this.selectedNodes = selectedNodes;
			this.selectionShape = selectionShape;
		}

		static SelectionSnapshot capture(DocumentFrame frame, List<Node> fallbackSelection) {
			CommonSpreadSheet spreadSheet = frame.getActiveSpreadSheet();
			if (spreadSheet == null)
				return new SelectionSnapshot(frame, null, null, null, -1, -1, Collections.emptyList(), null);
			SheetSelectionShape shape = SheetSelectionShape.capture(spreadSheet);
			// A column header selects all rows for presentation, not a list of task rows.
			if (spreadSheet.isHeaderColumnSelectionActive())
				return new SelectionSnapshot(frame, spreadSheet, null, null, -1, spreadSheet.getActiveHeaderColumn(), List.of(), shape);
			List<Node> selected = selectedOrFallback(spreadSheet.getSelectedNodes(), fallbackSelection);
			// Pending history projection may transiently be empty; keep the existing
			// owner/intent-validated multi-row fallback only in that case.
			if (shape != null && shape.isEmpty() && !selected.isEmpty()) shape = null;
			int row = spreadSheet.getCurrentRow();
			if (row < 0)
				return new SelectionSnapshot(frame, spreadSheet, null, null, -1, -1, selected, shape);
			int column = spreadSheet.getCurrentViewColumn();
			CommonSpreadSheet.PendingUndoSelection pendingUndoSelection = spreadSheet.consumePendingUndoSelection(row, column);
			if (pendingUndoSelection != null) {
				// The editor's original target is authoritative for this legacy path.
				return new SelectionSnapshot(frame, spreadSheet, pendingUndoSelection.node(), pendingUndoSelection.impl(),
						pendingUndoSelection.row(), pendingUndoSelection.column(), selected, null);
			}
			Node node = spreadSheet.getCurrentRowNode();
			Object impl = (node == null) ? null : node.getImpl();
			return new SelectionSnapshot(frame, spreadSheet, node, impl, row, column, selected, shape);
		}

		private static List<Node> selectedOrFallback(List<Node> selected, List<Node> fallback) {
			return selected == null || selected.isEmpty() ? new ArrayList<>(fallback) : selected;
		}

		private boolean stillOwnsSelection() {
			return spreadSheet != null && project != null && frame.getProject() == project
				&& frame.ownsSharedViewControls() && frame.getActiveSpreadSheet() == spreadSheet
				&& java.util.Objects.equals(topViewId, frame.getTopViewId())
				&& spreadSheet.selectionIntentRevision() == intentRevision
				&& (restoreRevision < 0 || spreadSheet.ownsDeferredSelectionRestore(restoreRevision));
		}

		void restore() {
			if (!stillOwnsSelection())
				return;
			// Only an admitted restore supersedes an older one. Capturing a
			// snapshot for a command that is subsequently refused does not.
			restoreRevision = spreadSheet.beginDeferredSelectionRestore();
			if (selectionShape != null) {
				// Restore already-visible identities now (rapid history), then settle
				// again after the pending projection; a newer gesture supersedes both.
				selectionShape.restore(spreadSheet, true);
				SwingUtilities.invokeLater(() -> restoreShapeWhenRowsAreReady(0));
				return;
			}
			if (spreadSheet instanceof SpreadSheet taskSheet && selectedNodes != null && selectedNodes.size() > 1) {
				restoreMultiSelectionWhenRowsAreReady(taskSheet, 0);
				return;
			}
			if (column < 0)
				return;
			SwingUtilities.invokeLater(() -> {
				if (!stillOwnsSelection()) return;
				if (columnHeaderSelection) {
					if (column < spreadSheet.getColumnCount()) spreadSheet.restoreColumnAndAllRows(column);
					return;
				}
				int targetRow = resolveRow();
				if (targetRow < 0 || targetRow >= spreadSheet.getRowCount() || column >= spreadSheet.getColumnCount())
					return;
				if (!focusInChart)
					spreadSheet.requestFocusInWindow();
				if (rowHeaderSelection) spreadSheet.restoreRowAndAllColumns(targetRow);
				else spreadSheet.restoreActiveCellSelection(targetRow, column, wholeRowHighlight);
				spreadSheet.scrollRectToVisible(spreadSheet.getCellRect(targetRow, column, true));
			});
		}

		private void restoreShapeWhenRowsAreReady(int attempt) {
			if (!stillOwnsSelection()) return;
			if (!selectionShape.restore(spreadSheet, attempt >= 40)) {
				if (attempt >= 40) return;
				javax.swing.Timer retry = new javax.swing.Timer(25, event -> restoreShapeWhenRowsAreReady(attempt + 1));
				retry.setRepeats(false);
				retry.start();
				return;
			}
			if (selectionShape.isColumnHeader() || spreadSheet.getSelectedRowCount() == 0) return;
			if (!focusInChart) spreadSheet.requestFocusInWindow();
			int activeRow = spreadSheet.getSelection().getActiveRow();
			int activeColumn = spreadSheet.getSelection().getActiveColumn();
			if (activeRow >= 0 && activeColumn >= 0)
				spreadSheet.scrollRectToVisible(spreadSheet.getCellRect(activeRow, activeColumn, true));
		}

		private void restoreMultiSelectionWhenRowsAreReady(SpreadSheet taskSheet, int attempt) {
			if (!stillOwnsSelection() || selectedNodes == null || selectedNodes.isEmpty())
				return;
			if (taskSheet.getModel() instanceof SpreadSheetModel model) {
				List<Integer> rows = new ArrayList<>(selectedNodes.size());
				for (Node selectedNode : selectedNodes) {
					int row = -1;
					for (int currentRow = 0; currentRow < taskSheet.getRowCount(); currentRow++) {
						GraphicNode rowNode = model.getNode(currentRow);
						if (rowNode != null && rowNode.getNode().getImpl() == selectedNode.getImpl()) {
							row = currentRow;
							break;
						}
					}
					if (row < 0) {
						retryMultiSelection(taskSheet, attempt);
						return;
					}
					rows.add(row);
				}
				if (!focusInChart)
					taskSheet.requestFocusInWindow();
				taskSheet.clearSelection();
				taskSheet.setRowHeaderSelectionActive(true);
				taskSheet.restoreSelectedRows(rows.stream().mapToInt(Integer::intValue).toArray());
				if (taskSheet.getColumnCount() > 0)
					taskSheet.getColumnModel().getSelectionModel().setSelectionInterval(0, taskSheet.getColumnCount() - 1);
				return;
			}
			retryMultiSelection(taskSheet, attempt);
		}

		private void retryMultiSelection(SpreadSheet taskSheet, int attempt) {
			// Undo/redo fires the model event synchronously, but the spreadsheet cache
			// is rebuilt by a later EDT event.  Restoring immediately can therefore
			// clear a valid multi-selection and leave the ribbon command disabled.
			if (attempt >= 40)
				return;
			javax.swing.Timer retry = new javax.swing.Timer(25,
				event -> restoreMultiSelectionWhenRowsAreReady(taskSheet, attempt + 1));
			retry.setRepeats(false);
			retry.start();
		}

		private int resolveRow() {
			if (!(spreadSheet.getModel() instanceof SpreadSheetModel))
				return row;
			SpreadSheetModel model = (SpreadSheetModel) spreadSheet.getModel();
			if (node != null) {
				for (int currentRow = 0; currentRow < spreadSheet.getRowCount(); currentRow++) {
					Node rowNode = model.getNode(currentRow).getNode();
					if (rowNode == node)
						return currentRow;
				}
			}
			if (impl != null) {
				for (int currentRow = 0; currentRow < spreadSheet.getRowCount(); currentRow++) {
					Node rowNode = model.getNode(currentRow).getNode();
					if (rowNode != null && rowNode.getImpl() == impl)
						return currentRow;
				}
			}
			return row;
		}
	}
	public void doZoomIn() {
		if (activeTopView != null)
			activeTopView.zoomIn();
	}
	public void doZoomOut() {
		if (activeTopView != null)
			activeTopView.zoomOut();
	}
	public void doScrollToTask() {
		SpreadSheet ss = getActiveSpreadSheet();
		if (ss != null) {
			if (!hasTaskSelection(true, 1, false))
				return;
			focusSingleTaskSelectionAnchor(ss);
		}
		if (activeTopView != null)
			activeTopView.scrollToTask();
	}

	public boolean canZoomIn() {
		return activeTopView==null?false:activeTopView.canZoomIn();
	}
	public boolean canZoomOut() {
		return activeTopView==null?false:activeTopView.canZoomOut();
	}
	public boolean canScrollToTask() {
		return activeTopView==null?false:activeTopView.canScrollToTask();
	}
	public int getScale() {
		return activeTopView==null?-1:activeTopView.getScale();
	}

	public void doOutdent() {
		doHierarchyIndent(MenuActionConstants.ACTION_OUTDENT, "outdent");
	}

	private void doHierarchyIndent(String actionId, String diagnosticId) {
		SpreadSheet ss = getActiveSpreadSheet();
		CommandId command = MenuActionConstants.ACTION_INDENT.equals(actionId) ? CommandId.INDENT : CommandId.OUTDENT;
		if (ss !=null) {
			finishAnyOperations();
			// Ending a reused cell editor can synchronously commit and restore the
			// row selection. Resolve the typed selection after that lifecycle step;
			// resolving before it leaves the second name-cell edit with the prior
			// task as the command target.
			// The table is the authoritative selection owner while an editor is
			// focused.  Resolve it directly after commit; the frame selection
			// provider may still expose the previous editor row for one event turn.
			ActiveTaskSelectionResolver.Selection selection = resolveTaskSelection(true, false);
			List<Node> taskNodes = new ArrayList<>(selection.nodes());
			// The editor commit above may rebuild the outline and invalidate the
			// pre-commit JTable row indexes.  Resolve rows from this same stable
			// node snapshot so mutation and selection restoration target one set.
			int[] selectedRows = ss.nodesToRows(taskNodes);
			GraphicManager.traceUi(diagnosticId + " start selectedTasks=" + taskNodes.size()
				+ " rows=" + selectedRows.length + " undo=" + canUndoState() + " redo=" + canRedoState());
			if (project == null || project.isReadOnly()) {
				publishTaskCommandResultWithSelectedIds(command, RibbonCommandResult.Status.REJECTED,
					"document-read-only", selection.stableTaskIds());
				GraphicManager.traceUi(diagnosticId + " rejected reason=document-read-only");
				return;
			}
			if (!selection.isEligible(1)) {
				publishTaskCommandResultWithSelectedIds(command, RibbonCommandResult.Status.REJECTED,
					selection.rejectionReason(), selection.stableTaskIds());
				GraphicManager.traceUi(diagnosticId + " rejected reason=" + selection.rejectionReason());
				return;
			}
			if (selectedRows.length != taskNodes.size()) {
				publishTaskCommandResult(command, RibbonCommandResult.Status.REJECTED,
					"selection-not-visible", taskNodes);
				GraphicManager.traceUi(diagnosticId + " rejected reason=selection-not-visible");
				return;
			}
			if (command == CommandId.OUTDENT && taskNodes.stream().noneMatch(DocumentFrame::canOutdent)) {
				publishTaskCommandResult(command, RibbonCommandResult.Status.REJECTED,
					"cannot-outdent", taskNodes);
				GraphicManager.traceUi(diagnosticId + " rejected reason=cannot-outdent");
				return;
			}
			if (!CollaborationHelper.tryLockNodes(getProject(), taskNodes, this, diagnosticId)) {
				publishTaskCommandResult(command, RibbonCommandResult.Status.REJECTED,
					LOCK_DENIED_REASON, taskNodes);
				GraphicManager.traceUi(diagnosticId + " rejected reason=" + LOCK_DENIED_REASON + " selectedTasks=" + taskNodes.size());
				return;
			}
			// The outline mutation itself is owned by the shared hierarchy command so
			// the shortcut, popup and ribbon routes cannot diverge in stale handling,
			// Undo grouping or the published result.
			TaskCommandResult outlineResult = ss.changeTaskOutlineLevel(
				command == CommandId.INDENT ? TaskHierarchyEditIntent.Operation.INDENT
					: TaskHierarchyEditIntent.Operation.OUTDENT,
				selectedRows, actionId, false);
			ss.restoreTaskRowSelection(taskNodes);
			publishTaskCommandResult(command, toRibbonStatus(outlineResult.status()), outlineResult.reason(),
				taskNodes);
			refreshUndoButtonsSafely();
			GraphicManager.traceUi(diagnosticId + " complete selectedTasks=" + taskNodes.size()
					+ " status=" + outlineResult.status()
					+ " undo=" + canUndoState() + " redo=" + canRedoState());
		}
	}

	/** Maps a task command outcome onto the ribbon vocabulary the frame publishes. */
	static RibbonCommandResult.Status toRibbonStatus(TaskCommandResult.Status status) {
		return switch (status) {
			case CHANGED -> RibbonCommandResult.Status.CHANGED;
			case NO_CHANGE -> RibbonCommandResult.Status.NO_CHANGE;
			default -> RibbonCommandResult.Status.REJECTED;
		};
	}

	void refreshUndoButtonsSafely() {
		if (menuManager != null)
			refreshUndoButtons();
	}
	public void doExpand() {
		SpreadSheet ss = getActiveSpreadSheet();
		if (ss !=null) {
			focusSingleTaskSelectionAnchor(ss);
			ss.executeAction(MenuActionConstants.ACTION_EXPAND);
		}
	}
	public void doCollapse() {
		SpreadSheet ss = getActiveSpreadSheet();
		if (ss !=null) {
			focusSingleTaskSelectionAnchor(ss);
			ss.executeAction(MenuActionConstants.ACTION_COLLAPSE);
		}
	}

	public void doIndent() {
		doHierarchyIndent(MenuActionConstants.ACTION_INDENT, "indent");
	}

	static boolean canOutdent(Node node) {
		// The outline level is a derived display value and can lag one EDT turn
		// behind a hierarchy mutation.  The parent link is the authoritative model
		// state for this command; using it keeps ribbon enablement and the canonical
		// command precondition in sync immediately after Indent/Redo.
		return node != null && !node.isRoot() && node.getImpl() instanceof Task task
				&& task.getWbsParentTask() != null;
	}
	public boolean canMoveSelectedTasks(int direction) {
		SpreadSheet spreadSheet=getActiveSpreadSheet();
		return spreadSheet != null && spreadSheet.canMoveSelectedTaskRows(direction,true);
	}

	void doMoveProjectDialog() {
		finishAnyOperations();
		if (project == null || project.isReadOnly() || !project.isForward())
			return;
		MoveProjectDialog dialog = MoveProjectDialog.getInstance(getGraphicManager().getFrame(), project);
		dialog.setLocationRelativeTo(getGraphicManager().getFrame());
		if (dialog.doModal() && dialog.getSelectedStartDate() != null)
			moveProject(dialog.getSelectedStartDate().getTime());
	}

	/**
	 * Canonical mutation path for every Move Project entry point. The Project
	 * setter adjusts the date to the working calendar and recalculates tasks;
	 * this method owns document dirtiness and the single undo unit.
	 */
	public boolean moveProject(long requestedStartDate) {
		if (project == null || project.isReadOnly() || !project.isForward())
			return false;
		long before = project.getStartDate();
		project.setStartDate(requestedStartDate);
		long after = project.getStartDate();
		if (before == after)
			return false;
		if (project.getUndoController() != null)
			project.getUndoController().getEditSupport().postEdit(new ProjectStartDateEdit(project, before, after));
		project.setDirty(true);
		repaint();
		refreshUndoButtons();
		return true;
	}
	public void doMoveSelectedTasks(int direction) {
		SpreadSheet spreadSheet=getActiveSpreadSheet();
		if (spreadSheet != null) spreadSheet.moveSelectedTaskRows(direction);
	}
	public void doDelete() {
		EditCommandPipeline.execute(this, MenuActionConstants.ACTION_DELETE);
	}
	public void doClearContents() {
		EditCommandPipeline.execute(this, MenuActionConstants.ACTION_CLEAR_CONTENTS);
	}

	/** Edit > Fill: copies the first (Down/Right) or last (Up/Left) selected cells across the selection. */
	public void doFill(String fillAction) {
		EditCommandPipeline.execute(this, fillAction);
	}

	public void doCut() {
		EditCommandPipeline.execute(this, MenuActionConstants.ACTION_CUT);
	}
	public void doCopy() {
		EditCommandPipeline.execute(this, MenuActionConstants.ACTION_COPY);
	}
	public void doPaste() {
		SpreadSheet spreadSheet = getActiveSpreadSheet();
		if (spreadSheet != null) {
			spreadSheet.clearLastTaskPasteOutcome();
			spreadSheet.setTaskPasteOutcomePublicationDeferred(true);
		}
		boolean changed;
		try {
			changed = EditCommandPipeline.execute(this, MenuActionConstants.ACTION_PASTE);
		} finally {
			if (spreadSheet != null) spreadSheet.setTaskPasteOutcomePublicationDeferred(false);
		}
		RibbonCommandResult outcome = spreadSheet == null ? null : spreadSheet.getLastTaskPasteOutcome();
		lastTaskCommandResult = outcome != null ? outcome : changed
			? RibbonCommandResult.changed(CommandId.PASTE.actionId())
			: RibbonCommandResult.rejected(CommandId.PASTE.actionId(), "paste-not-applied");
	}
	public void doPasteInsert() {
		SpreadSheet spreadSheet = getActiveSpreadSheet();
		if (spreadSheet != null) {
			spreadSheet.clearLastTaskPasteOutcome();
			spreadSheet.setTaskPasteOutcomePublicationDeferred(true);
		}
		boolean changed;
		try {
			changed = EditCommandPipeline.execute(this, MenuActionConstants.ACTION_PASTE_INSERT);
		} finally {
			if (spreadSheet != null) spreadSheet.setTaskPasteOutcomePublicationDeferred(false);
		}
		RibbonCommandResult outcome = spreadSheet == null ? null : spreadSheet.getLastTaskPasteOutcome();
		lastTaskCommandResult = outcome != null ? outcome : changed
			? RibbonCommandResult.changed(CommandId.PASTE_INSERT.actionId())
			: RibbonCommandResult.rejected(CommandId.PASTE_INSERT.actionId(), "paste-not-applied");
	}

	void refreshWrappedRowGeometry() {
		for (BaseView view : new BaseView[] { ganttView, taskUsageDetailView, resourceView, resourceUsageDetailView }) {
			if (view != null && view.getSpreadSheet() != null) view.getSpreadSheet().refreshWrappedRowGeometry();
		}
	}

	void refreshGanttAnnotationFromProject() {
		if (ganttView != null) ganttView.refreshAnnotationFromProject();
	}

	/** Returns the hosted Gantt view without creating or initializing it. */
	public GanttView getGanttViewIfInitialized() {
		return ganttView;
	}

	public GanttView getGanttView() {
		return viewHost.ganttView();
	}

	public UsageDetailView getTaskUsageDetailView() {
		return viewHost.taskUsageDetailView();
	}

	public UsageDetailView getResourceUsageDetailView() {
		return viewHost.resourceUsageDetailView();
	}

	public PertView getPertView() {
		return viewHost.pertView();
	}

	public TreeView getWBSView() {
		return viewHost.wbsView();
	}

	public TreeView getRBSView() {
		return viewHost.rbsView();
	}

	public BaseView getReportView() {
		return viewHost.reportView();
	}

	public ChartView getChartView() {
		return viewHost.chartView();
	}

	public ChartView getHistogramView() {
		return viewHost.histogramView();
	}

	public ResourceView getResourceView() {
		return viewHost.resourceView();
	}

	public ProjectView getProjectView() {
		return viewHost.projectView();
	}

	public DockableProjectToolView getTimelineView() {
		return viewHost.timelineView();
	}

	/** The embedded Timeline view's dialog when that view has been created (active or not), else null. */
	public TimelineDialogBox getEmbeddedTimelineDialog() {
		return DocumentViewHost.embedded(timelineView, TimelineDialogBox.DIALOG_PROPERTY, TimelineDialogBox.class);
	}

	/** The embedded Team Planner view's dialog when that view has been created (active or not), else null. */
	public TeamPlannerDialogBox getEmbeddedTeamPlannerDialog() {
		return DocumentViewHost.embedded(teamPlannerView, TeamPlannerDialogBox.DIALOG_PROPERTY, TeamPlannerDialogBox.class);
	}

	public DockableProjectToolView getCalendarView() {
		return viewHost.calendarView();
	}

	/** The embedded Calendar view's dialog when that view has been created (active or not), else null. */
	public CalendarViewDialogBox getEmbeddedCalendarDialog() {
		return DocumentViewHost.embedded(calendarView, CalendarViewDialogBox.DIALOG_PROPERTY, CalendarViewDialogBox.class);
	}

	public DockableProjectToolView getTeamPlannerView() {
		return viewHost.teamPlannerView();
	}

	/** Network view and analysis lifecycle for the active document's Critical Chain command. */
	public DockableProjectToolView getCriticalChainNetworkView() {
		return viewHost.criticalChainNetworkView();
	}

	public UsageDetailView getTaskUsageView() {
		return viewHost.taskUsageView();
	}

	public UsageDetailView getResourceUsageView() {
		return viewHost.resourceUsageView();
	}

	public void toggleMinWidth() {
		boolean normalMinWidth = (activeTopView == null || activeTopView.hasNormalMinWidth())
			&& (activeBottomView == null || activeBottomView.hasNormalMinWidth());
		coord.toggleMinWidth(normalMinWidth);
	}

	boolean supportsReportDetailGantt() {
		return reportView != null && activeTopView == reportView && ACTION_REPORT.equals(getTopViewId());
	}

	boolean supportsResourceForm() {
		return activeTopView instanceof ResourceView && getTopSpreadSheet() != null;
	}

	boolean supportsTaskForm() {
		return supportsTaskForm(activeTopView);
	}

	/** Whether a Task Form can stay open below {@code top}. */
	boolean supportsTaskForm(BaseView top) {
		CommonSpreadSheet sheet = top == null ? null : top.getSpreadSheet();
		return top != null && top.showsTasks() && sheet != null
			&& com.microproject.view.configuration.SpreadSheetCategories.taskSpreadsheetCategory
				.equals(sheet.getSpreadSheetCategory());
	}

	void registerTaskFormListeners() {
		if (!taskFormListenersRegistered) {
			taskFormListenersRegistered = true;
			project.addScheduleListener(taskFormScheduleListener);
			bindTaskFormResourcePool(project.getResourcePool());
		}
	}

	private void bindTaskFormResourcePool(ResourcePool pool) {
		if (taskFormResourcePool == pool)
			return;
		if (taskFormResourcePool != null)
			taskFormResourcePool.removeObjectListener(taskFormResourceListener);
		taskFormResourcePool = pool;
		if (taskFormResourcePool != null)
			taskFormResourcePool.addObjectListener(taskFormResourceListener);
	}

	/** Schedule/object notifications may arrive off the EDT or before the upper table has rebuilt. */
	private void queueTaskFormRefresh() {
		if (taskFormListenersRegistered && taskFormRefreshPending.compareAndSet(false, true))
			SwingUtilities.invokeLater(() -> {
				taskFormRefreshPending.set(false);
				if (taskFormListenersRegistered && project != null) {
					// Sharing can replace the pool while leaving this document and selection intact.
					bindTaskFormResourcePool(project.getResourcePool());
					refreshTaskFormSelection();
				}
			});
	}

	/** Never use lastSelectionEvent or a previous editing row for an inactive or empty sheet. */
	void refreshTaskFormSelection() {
		if (!(activeBottomView instanceof TaskFormView form))
			return;
		// The form is asked about its draft before the document closes. Another question over that one could drop the
		// draft although a later answer calls the close off.
		if (form.hasDraft() && GraphicManager.isAskingBeforeClose()) {
			form.updateButtonState();
			return;
		}
		SpreadSheet sheet = supportsTaskForm() ? getTopSpreadSheet() : null;
		Node row = null;
		if (sheet != null) {
			int lead = sheet.getSelectionModel().getLeadSelectionIndex();
			row = sheet.getNodeAtViewRow(lead >= 0 && sheet.isRowSelected(lead) ? lead : sheet.getSelectedRow());
		}
		form.showSelection(row);
	}

	public boolean activateView(String viewName) {
		return activateViewCommand(viewName) == DocumentViewHost.ViewActivation.TOP;
	}

	DocumentViewHost.ViewActivation activateViewCommand(String viewName) {
		return viewHost.activateView(viewName);
	}

	/** Remembers the top view and bottom pane; running the result brings both back. */
	public Runnable captureViews() {
		String topView = getTopViewId();
		BaseView bottomView = activeBottomView;
		String bottomViewName = lastBottomButton;
		return () -> {
			if (!topView.equals(getTopViewId())) activateView(topView);
			if (bottomView == null) {
				if (activeBottomView != null) deactivateBottomView();
			} else if (activeBottomView != bottomView) {
				activateBottomView(bottomView, bottomViewName);
			}
		};
	}
	private void activateTopView(BaseView view,String viewName) {
		viewHost.activateTopView(view, viewName);
	}

	void bindTaskGuide(javax.swing.table.TableModel model) {
		if (taskGuideModel != null) taskGuideModel.removeTableModelListener(taskGuideListener);
		taskGuideModel = model;
		if (model != null) model.addTableModelListener(taskGuideListener);
		refreshTaskGuide();
	}

	private void refreshTaskGuide() {
		if (!SwingUtilities.isEventDispatchThread()) {
			SwingUtilities.invokeLater(this::refreshTaskGuide);
			return;
		}
		// A filter may hide every task, and a blank sheet still has editable placeholder rows.
		statusBar.showTaskGuide(taskGuideModel != null && project != null
			&& !project.isReadOnly() && !isEditingResourcePool() && project.getTaskList().isEmpty());
	}

	void deactivateTopView() {
		if (activeTopView == null)
			return;
		if (ownsSharedViewControls() && lastTopButton != null)
			menuManager.setActionSelected(lastTopButton,false);
		// deactivate current ss listener
		CommonSpreadSheet ss = getTopSpreadSheet();
		if (ss != null)
			ss.removeSelectionNodeListener(this);

		bindTaskGuide(null);
		mainView.removeTop();
		activeTopView.onActivate(false);
		activeTopView = null;
		fireViewChanged();
		toggleMinWidth();
		refreshStatusBarViews();
		refreshStatusBarSelection();
		refreshUndoButtons();
		if (ownsSharedViewControls()) {
			refreshSharedViewType();
			getGraphicManager().setEnabledDocumentMenuActions(false);
		}
	}

	/**
	 * The views this window shows: the top view, and the Resource Graph while it is in the
	 * bottom pane. Empty while no view is active.
	 */
	public Set<String> activeViewIds() {
		if (activeTopView == null)
			return Set.of();
		return activeBottomView != null && ACTION_HISTOGRAM.equals(lastBottomButton)
				? Set.of(getTopViewId(), ACTION_HISTOGRAM) : Set.of(getTopViewId());
	}

	/** Called on the EDT after a view is shown or closed, whichever command did it. */
	public void addViewChangeListener(Runnable listener) {
		viewChangeListeners.add(listener);
	}

	public void removeViewChangeListener(Runnable listener) {
		viewChangeListeners.remove(listener);
	}

	void fireViewChanged() {
		viewChangeListeners.forEach(Runnable::run);
	}

	// Frame-local restoration may activate views in a document that does not own the shared ribbon.
	boolean ownsSharedViewControls() {
		return graphicManager.getCurrentFrame() == this;
	}

	void refreshSharedViewType() {
		BaseView top = activeTopView;
		if (top != null)
			bindTransformControls();
		graphicManager.setTaskInformation(top != null && top.showsTasks(), top != null && top.showsResources());
	}

	public void activateResourceView() {
		activateTopView(getResourceView(),ACTION_RESOURCES);
	}

	/** Gantt, Tracking Gantt and Task Sheet share a component but not an active view. */
	public boolean isStandardGanttViewActive() {
		return ganttView != null && activeTopView == ganttView && ACTION_GANTT.equals(getTopViewId());
	}

	public void activateGanttView() {
		activateTopView(getGanttView(),ACTION_GANTT);
	}
	public void activateTrackingGanttView() {
		activateTopView(getGanttView(),ACTION_TRACKING_GANTT);
	}
	/** The Task Sheet is the Gantt task table with the chart collapsed. */
	public void activateTaskSheetView() {
		activateTopView(getGanttView(),ACTION_TASK_SHEET);
	}

	public void activateBottomView(BaseView view,String viewName) {
		viewHost.activateBottomView(view, viewName);
	}

	boolean isActiveBottomView(String viewName) {
		return activeBottomView != null && activeBottomView == mainView.getBottomComponent()
			&& viewName.equals(lastBottomButton);
	}

	void attachReportDetailGanttSelection(CommonSpreadSheet source) {
		if (reportDetailSelectionSource == source)
			return;
		detachReportDetailGanttSelection();
		reportDetailSelectionSource = source;
		if (source != null)
			source.addSelectionNodeListener(this);
	}

	void detachReportDetailGanttSelection() {
		if (reportDetailSelectionSource != null) {
			reportDetailSelectionSource.removeSelectionNodeListener(this);
			reportDetailSelectionSource = null;
		}
	}

	/** @return false when the user keeps the unconfirmed draft of the open Task Form, which then stays open */
	public boolean deactivateBottomView() {
		return viewHost.deactivateBottomView();
	}

	/** The view whose contextual ribbon tab applies: the active Timeline or lower pane, else the top view. */
	String getRibbonContextViewId() {
		if (isTimelineVisible() && timelineFocus.isActive()) return ACTION_TIMELINE;
		if (lowerPaneFocus.isActive()) {
			if (histogramView != null && activeBottomView == histogramView) return ACTION_HISTOGRAM;
			if (activeBottomView instanceof TaskFormView form) return form.getViewName();
		}
		if (reportView != null && activeTopView == reportView && reportView.hasSelectedNamedTable())
			return ACTION_REPORT_TABLE_DESIGN;
		return getTopViewId();
	}

	private final ResourceGraphPaneFocus reportTableFocus = new ResourceGraphPaneFocus(() -> this,
		() -> reportView, () -> {
			if (!reportTableFocusActive() && reportView != null) reportView.setTableSelected(false);
		}, null);

	private boolean reportTableFocusActive() { return reportTableFocus.isActive(); }

	public void reportTableSelectionChanged(boolean selected) {
		reportTableFocus.track(selected, selected);
		if (getGraphicManager() != null && getGraphicManager().getCurrentFrame() == this)
			getGraphicManager().updateRibbonContext(getRibbonContextViewId());
	}

	public void reportTableStyleChanged() {
		if (getGraphicManager() != null && getGraphicManager().getCurrentFrame() == this) {
			refreshUndoButtons();
			getGraphicManager().syncGanttViewRibbonState();
		}
	}

	/** The document-local logical filter pane, retained while the ribbon owns focus. */
	ChartView getNamedFilterChart() {
		return activeBottomView instanceof ChartView chart && lowerPaneFocus.isActive() ? chart : null;
	}

	/** The Resource Graph view while it is the active pane, otherwise null. */
	public ChartView getActiveResourceGraphView() {
		return ACTION_HISTOGRAM.equals(getRibbonContextViewId()) ? histogramView : null;
	}

	String currentLowerViewRibbonItem() {
		for (String action : BOTTOM_VIEW_ACTIONS)
			if (isActiveBottomView(action))
				return "Ribbon" + action;
		return null;
	}

	void setBottomActionSelected(String selectedAction) {
		for (String action : BOTTOM_VIEW_ACTIONS)
			menuManager.setActionSelected(action, action.equals(selectedAction));
		menuManager.setActionSelected(ACTION_NO_SUB_WINDOW,
			ACTION_NO_SUB_WINDOW.equals(selectedAction));
		menuManager.setActionSelected(ACTION_DETAILS,
			selectedAction != null && !ACTION_NO_SUB_WINDOW.equals(selectedAction));
		menuManager.refreshRibbonDropDown(GraphicManager.RIBBON_LOWER_VIEW_PICKER_ID);
		graphicManager.refreshSearchActions(this);
	}

	/**
	 * @return Returns the mainView.
	 */
	public MainView getMainView() {
		return mainView;
	}

	/**
	 * @return Returns the project.
	 */
	public Project getProject() {
		return project;
	}

	/**
	 * @return Returns the topSpreadSheet.
	 */
	public SpreadSheet getTopSpreadSheet() {
		CommonSpreadSheet ss = null;
		if (activeTopView != null)
			ss = activeTopView.getSpreadSheet();
		return (SpreadSheet) ss;
	}

	public void showStatusMessage(String message) {
		statusBar.setMessage(message);
	}

	/**
	 * @return Returns the topSpreadSheet.
	 */
	public SpreadSheet getActiveSpreadSheet() {
		SpreadSheet ss = getTopSpreadSheet();
		if (ss == null) {
			if (activeBottomView != null)
				ss = activeBottomView.getSpreadSheet();

		}
		return ss;
	}

	protected SelectionNodeEvent lastSelectionEvent=null;
	final TaskTextFormatController taskTextFormat = new TaskTextFormatController(this);
	/**
	 * React to selection changed events and forward them on to any bottom
	 * window
	 */
	public void selectionChanged(SelectionNodeEvent e) {
		refreshInformationPane();
		if (!ccpmNavigationSelecting) taskTextFormat.applyFormatPainterToSelection(e);
		lastSelectionEvent=e;
		syncTaskStateToggles();
		statusBar.showSelection(e.getNodes(), activeTopView);
		Component bottom = mainView.getBottomComponent();
		if (bottom instanceof TaskFormView)
			refreshTaskFormSelection();
		else if (bottom instanceof SelectionNodeListener)
			((SelectionNodeListener) bottom).selectionChanged(e);
		if (ownsSharedViewControls())
			graphicManager.selectionChanged(e);
		if (taskInspectorPanel != null && taskInspectorPanel.isVisible())
			taskInspectorPanel.showTask(graphicManager.getTaskInspectorTarget(this));
	}

	public void showTaskInspector(boolean show) {
		if (taskInspectorPanel == null || taskInspectorSplit == null) return;
		taskInspectorPanel.setVisible(show);
		if (show) {
			taskInspectorPanel.showTask(graphicManager.getTaskInspectorTarget(this));
			taskInspectorSplit.setDividerSize(6);
			taskInspectorSplit.setDividerLocation(300);
		} else {
			taskInspectorSplit.setDividerSize(0);
			taskInspectorSplit.setDividerLocation(0);
		}
		taskInspectorSplit.revalidate();
		taskInspectorSplit.repaint();
	}

	public void toggleTaskInspector() {
		showTaskInspector(!taskInspectorVisible());
	}

	/** Inspect Task: shows the inspector for the current selection. */
	public void inspectTask() {
		showTaskInspector(true);
	}

	/** Fix in Task Inspector: selects the task and opens the inspector on it. */
	public void fixTaskInInspector(Task task) {
		Node node = findTaskNode(project, task);
		SpreadSheet sheet = getActiveSpreadSheet();
		if (node != null && sheet != null && sheet.taskNodeToViewRow(node) >= 0)
			sheet.restoreTaskRowSelection(List.of(node));
		showTaskInspector(true);
		if (taskInspectorPanel != null && task != null)
			taskInspectorPanel.showTask(task);
	}

	private boolean ccpmNavigationSelecting;
	private Runnable ccpmNavigationRestore;
	private String ccpmTaskView = ACTION_GANTT;
	void rememberCcpmTaskView() {
		if (activeTopView == ganttView && ganttView != null) ccpmTaskView = getTopViewId();
	}

	/** A navigation command never commits a draft, uses a foreign document, or changes task data. */
	public boolean canNavigateCcpm() {
		SpreadSheet top = getTopSpreadSheet();
		CommonSpreadSheet bottom = activeBottomView == null ? null : activeBottomView.getSpreadSheet();
		return ownsSharedViewControls() && project != null && !hasDraft()
			&& (top == null || !top.isEditing()) && (bottom == null || !bottom.isEditing());
	}

	public Task selectedCcpmTask() {
		if (!ownsSharedViewControls() || activeTopView != ganttView || ganttView == null) return null;
		Node node = getTopSpreadSheet().singleSelectedNode();
		return node != null && node.getImpl() instanceof Task task && task.getOwningProject() == project ? task : null;
	}

	/** Selects the task's row in the (possibly hidden) sheet without switching views or changing filters. */
	public boolean selectCcpmRow(Task task) {
		if (!canNavigateCcpm() || ganttView == null || task == null || task.getOwningProject() != project) return false;
		SpreadSheet sheet = ganttView.getSpreadSheet();
		Node node = findTaskNode(project, task);
		if (sheet == null || sheet.isEditing() || node == null || node.getImpl() != task) return false;
		int row = sheet.taskNodeToViewRow(node);
		if (row < 0) return false;
		boolean previous = ccpmNavigationSelecting;
		ccpmNavigationSelecting = true;
		try {
			sheet.restoreTaskRowSelection(List.of(node));
			sheet.scrollRectToVisible(sheet.getCellRect(row, 0, true));
		} finally {
			ccpmNavigationSelecting = previous;
		}
		return true;
	}

	public boolean revealCcpmTask(Task task) {
		if (!canNavigateCcpm() || task == null || task.getOwningProject() != project) return false;
		Node node = findTaskNode(project, task);
		if (node == null || node.getImpl() != task) return false;
		ccpmNavigationSelecting = true;
		try {
			if (ccpmNavigationRestore != null) endCcpmNavigation();
			if (activeTopView != ganttView || ganttView == null) {
				if (!activateView(ccpmTaskView)) return false;
			}
			SpreadSheet sheet = getTopSpreadSheet();
			if (sheet == null || sheet.isEditing()) return false;
			Runnable selection = sheet.rememberNavigationSelection();
			Runnable viewport = ganttView.rememberNavigationViewport();
			var path = new ArrayList<Node>();
			var seen = java.util.Collections.<Node>newSetFromMap(new java.util.IdentityHashMap<>());
			for (Node next = node; next != null && seen.add(next); next = getTaskModel().getParent(next))
				path.add(next);
			Runnable restore = () -> {
				sheet.setNavigationPath(List.of());
				ganttView.hideNavigationBanner();
				selection.run();
				viewport.run();
			};
			ccpmNavigationRestore = restore;
			sheet.setNavigationPath(path);
			if (sheet.taskNodeToViewRow(node) < 0) {
				endCcpmNavigation();
				return false;
			}
			sheet.restoreTaskRowSelection(List.of(node));
			ganttView.showNavigationBanner(() -> {
				if (canNavigateCcpm()) endCcpmNavigation();
				else showStatusMessage(UsabilityStrings.text("ccpm.navigation.stale"));
			});
			activeTopView.scrollToTask();
			return true;
		} finally {
			ccpmNavigationSelecting = false;
		}
	}

	public void endCcpmNavigation() {
		if (ccpmNavigationRestore == null) return;
		boolean previous = ccpmNavigationSelecting;
		ccpmNavigationSelecting = true;
		Runnable restore = ccpmNavigationRestore;
		ccpmNavigationRestore = null;
		try { restore.run(); }
		finally { ccpmNavigationSelecting = previous; }
	}

	/** Selects the task with this unique ID in the Gantt chart or task sheet. */
	public boolean showTaskInGantt(long taskId) {
		if (taskId == 0L || !canNavigateCcpm()) return false;
		Task task = com.microproject.ui.view.TaskNavigationIdentity.resolve(project, taskId);
		if (task == null) return false;
		boolean previous = ccpmNavigationSelecting;
		ccpmNavigationSelecting = true;
		try {
			Runnable restore = captureViews();
			String top = getTopViewId();
			if (!ACTION_GANTT.equals(top) && !ACTION_TRACKING_GANTT.equals(top) && !ACTION_TASK_SHEET.equals(top)) {
				if (activateViewCommand(ACTION_GANTT) == DocumentViewHost.ViewActivation.CANCELLED) return false;
			}
			Node node = findTaskNode(project, task);
			SpreadSheet sheet = getActiveSpreadSheet();
			if (node == null || node.getImpl() != task || sheet == null || sheet.taskNodeToViewRow(node) < 0) {
				restore.run();
				return false;
			}
			sheet.restoreTaskRowSelection(List.of(node));
			if (activeTopView != null) activeTopView.scrollToTask();
			return true;
		} finally {
			ccpmNavigationSelecting = previous;
		}
	}

	/** Unique IDs of the tasks selected in the active view. */
	public List<Long> selectedTaskUniqueIds() {
		List<Long> ids = new ArrayList<>();
		for (Node node : getSelectedTaskNodes(false, false))
			if (node.getImpl() instanceof Task task) ids.add(Long.valueOf(task.getUniqueId()));
		return ids;
	}

	/** Undoable Ignore Warnings change; false when nothing changed or the change was refused. */
	public boolean setIgnoreWarnings(List<Task> tasks, boolean ignore) {
		if (project == null || project.isReadOnly() || tasks == null || tasks.isEmpty()) return false;
		try {
			var result = new com.microproject.model.task.TaskWarningsService().setIgnoreWarnings(project, tasks, ignore);
			return finishWarningsChange(result.change());
		} catch (RuntimeException refused) {
			GraphicManager.traceUi("ignore-warnings refused " + refused);
			return false;
		}
	}

	/** Presentation-only state. Not stored with the project or workspace. */
	private boolean ignoredDiagnosticsVisible;

	public void showIgnoredDiagnostics() {
		if (ignoredDiagnosticsVisible) return;
		ignoredDiagnosticsVisible = true;
		repaint();
	}

	public static boolean showsIgnoredDiagnostics(java.awt.Component view) {
		return view != null && SwingUtilities.getAncestorOfClass(DocumentFrame.class, view)
			instanceof DocumentFrame frame && frame.ignoredDiagnosticsVisible;
	}

	/** Explicit legacy reset: clears Ignore Warnings on every task of the project. */
	public boolean showIgnoredProblems() {
		if (project == null || project.isReadOnly()) return false;
		try {
			return finishWarningsChange(new com.microproject.model.task.TaskWarningsService().showIgnoredProblems(project).change());
		} catch (RuntimeException refused) {
			GraphicManager.traceUi("show-ignored-problems refused " + refused);
			return false;
		}
	}

	private boolean finishWarningsChange(com.microproject.model.task.ReversibleModelChange change) {
		if (!change.hasChanged()) return false;
		SwingUndoAdapter.post(project.getUndoController().getEditSupport(), change);
		refreshTaskDiagnostics();
		return true;
	}

	/** Repaints the sheets and refreshes the inspector after warnings, suggestions or Ignore Warnings change. */
	void refreshTaskDiagnostics() {
		if (taskInspectorPanel != null && taskInspectorPanel.isVisible())
			taskInspectorPanel.showTask(graphicManager.getTaskInspectorTarget(this));
		repaint();
	}

	boolean taskInspectorVisible() { return taskInspectorPanel != null && taskInspectorPanel.isVisible(); }
	TaskInspectorPanel getTaskInspectorPanel() { return taskInspectorPanel; }
	JSplitPane getTaskInspectorSplit() { return taskInspectorSplit; }

	private void navigateInspectorPredecessor(Task task) {
		SpreadSheet sheet = getActiveSpreadSheet();
		Node node = findTaskNode(project, task);
		if (sheet == null || node == null) {
			taskInspectorPanel.showFeedback(Messages.getString("TaskInspector.PredecessorUnavailable"));
			return;
		}
		int viewRow = sheet.taskNodeToViewRow(node);
		if (viewRow < 0) {
			taskInspectorPanel.showFeedback(Messages.getString("TaskInspector.PredecessorHidden"));
			return;
		}
		sheet.restoreTaskRowSelection(List.of(node));
	}

	static Node findTaskNode(Project project, Task task) {
		return project == null || task == null ? null : project.getTaskModel().search(task);
	}

	// Task > Font group and Format Painter: see TaskTextFormatController.
	boolean canStartFormatPainter() {
		return taskTextFormat.canStartFormatPainter();
	}

	void startOrPromoteFormatPainter() {
		taskTextFormat.startOrPromoteFormatPainter();
	}

	boolean canFormatSelectedTaskText() {
		return taskTextFormat.canFormatSelectedTaskText();
	}

	boolean isSelectedTaskTextBold() {
		return taskTextFormat.isSelectedTaskTextBold();
	}

	boolean isSelectedTaskTextItalic() {
		return taskTextFormat.isSelectedTaskTextItalic();
	}

	void toggleSelectedTaskBold() {
		taskTextFormat.toggleSelectedTaskBold();
	}

	void toggleSelectedTaskItalic() {
		taskTextFormat.toggleSelectedTaskItalic();
	}

	void chooseSelectedTaskFontColor() {
		taskTextFormat.chooseSelectedTaskFontColor();
	}

	void applySelectedTaskFontColor(Integer rgb) {
		taskTextFormat.applySelectedTaskFontColor(rgb);
	}

	boolean isSelectedTaskTextUnderline() {
		return taskTextFormat.isSelectedTaskTextUnderline();
	}

	boolean isSelectedTaskOnTimeline() {
		return taskTextFormat.isSelectedTaskOnTimeline();
	}

	void toggleSelectedTaskUnderline() {
		taskTextFormat.toggleSelectedTaskUnderline();
	}

	void chooseSelectedTaskBackground() {
		taskTextFormat.chooseSelectedTaskBackground();
	}

	void applySelectedTaskBackground(Integer rgb) {
		taskTextFormat.applySelectedTaskBackground(rgb);
	}

	String selectedTaskFontFamily() {
		return taskTextFormat.selectedTaskFontFamily();
	}

	int selectedTaskFontSize() {
		return taskTextFormat.selectedTaskFontSize();
	}

	void setSelectedTaskFontFamily(String family) {
		taskTextFormat.setSelectedTaskFontFamily(family);
	}

	void setSelectedTaskFontSize(int size) {
		taskTextFormat.setSelectedTaskFontSize(size);
	}

	void cancelFormatPainter() {
		taskTextFormat.cancelFormatPainter();
	}

	/**
	 * @return Returns the menuManager.
	 */
	public MenuManager getMenuManager() {
		return menuManager;
	}

	private boolean hasAtLeastOneTaskSelected() {
		return NodeSelections.nodeListContainsImplOfType(getSelectedNodes(true), Task.class);
	}

	protected List<Node> getSelectedTaskNodes(boolean excludeReadOnly, boolean allowMixedSelection) {
		return resolveTaskSelection(excludeReadOnly, allowMixedSelection).nodes();
	}

	List<Long> getSelectedTaskIds() {
		return resolveTaskSelection(true, true).stableTaskIds();
	}

	ActiveTaskSelectionResolver.Selection resolveTaskSelection(boolean excludeReadOnly,
			boolean allowMixedSelection) {
		TaskSelectionOwner owner = activeTaskSelectionOwner(excludeReadOnly);
		// The active table owns the user's physical row selection whenever it has
		// one. The frame-level provider can lag during editor commit or projection
		// refresh, so consulting it first made command enablement disagree with the
		// rows the command would mutate. Keep this as the one resolver used by both
		// enablement and execution.
		return ActiveTaskSelectionResolver.resolve(owner.nodes(), owner.headerColumnSelectionActive(),
			excludeReadOnly, allowMixedSelection);
	}

	private TaskSelectionOwner activeTaskSelectionOwner(boolean excludeReadOnly) {
		SpreadSheet activeSheet = getActiveSpreadSheet();
		List<Node> nodes = ActiveTaskSelectionResolver.preferPhysicalRowSelection(
			activeSheet != null && activeSheet.getSelectedRows().length > 0,
			activeSheet == null ? null : activeSheet.getSelectedNodes(),
			getSelectedNodes(excludeReadOnly));
		return new TaskSelectionOwner(activeSheet, nodes,
			activeSheet != null && activeSheet.isHeaderColumnSelectionActive());
	}

	private record TaskSelectionOwner(SpreadSheet spreadSheet, List<Node> nodes,
			boolean headerColumnSelectionActive) {
	}

	/**
	 * Returns stable domain tasks for Hide Selected Tasks. Group rows are virtual
	 * nodes created by the view transformer, so their grouped members must be
	 * resolved before applying the persistent visibility state.
	 */
	protected List<Node> getSelectedVisibilityTaskNodes() {
		TaskSelectionOwner owner = activeTaskSelectionOwner(true);
		SpreadSheet spreadSheet = owner.spreadSheet();
		if (owner.headerColumnSelectionActive())
			return Collections.emptyList();
		// Visibility is also valid for a virtual grouping row.  Do not filter it
		// through getSelectedTaskNodes() first: that would discard the group before
		// TaskVisibilitySelectionResolver can expand its member tasks.
		// Match ordinary task commands: the active spreadsheet owns a physical
		// row selection even while the frame-level selection event is stale.
		List<Node> selected = owner.nodes();
		if (selected == null || selected.isEmpty()) return Collections.emptyList();
		if (spreadSheet == null || !(spreadSheet.getModel() instanceof SpreadSheetModel model))
			return TaskVisibilitySelectionResolver.resolve(selected, null);
		WalkersNodeModel viewModel = model.getCache().getWalkersModel();
		return TaskVisibilitySelectionResolver.resolve(selected, viewModel);
	}

	protected boolean hasTaskSelection(boolean excludeReadOnly, int minCount, boolean allowMixedSelection) {
		return resolveTaskSelection(excludeReadOnly, allowMixedSelection).isEligible(minCount);
	}

	protected boolean canPasteIntoCurrentSelection() {
		SpreadSheet spreadSheet = getActiveSpreadSheet();
		return spreadSheet != null && spreadSheet.getCurrentRow() >= 0;
	}

	private void focusSingleTaskSelectionAnchor(SpreadSheet spreadSheet) {
		if (spreadSheet == null)
			return;
		int row = spreadSheet.getCurrentRow();
		if (row < 0 || row >= spreadSheet.getRowCount())
			return;
		int column = spreadSheet.getCurrentViewColumn();
		if (column < 0)
			column = 0;
		if (column >= spreadSheet.getColumnCount())
			column = Math.max(0, spreadSheet.getColumnCount() - 1);
		spreadSheet.getSelectionModel().setSelectionInterval(row, row);
		if (spreadSheet.getColumnCount() > 0) {
			spreadSheet.getColumnModel().getSelectionModel().setSelectionInterval(column, column);
		}
	}
	public void editPosted(UndoableEdit edit) {
		UndoController undoController = workspaceUndoController();
		if (undoController == null || !undoController.getEditSupport().hasPendingHistory()) refreshUndoButtonsSafely();
	}

	@Override
	public void historySettled() {
		if (SwingUtilities.isEventDispatchThread()) refreshUndoButtonsSafely();
		else SwingUtilities.invokeLater(this::refreshUndoButtonsSafely);
	}

	protected UndoController currentUndoController=null;
	/** Stable task selection carried across the asynchronous undo/redo projection. */
	private record HistorySelection(Project project, CommonSpreadSheet sheet, String viewId,
			long intentRevision, List<Node> nodes) { }
	private HistorySelection undoRedoSelection;

	private void rememberUndoRedoSelection(List<Node> nodes) {
		CommonSpreadSheet sheet = getActiveSpreadSheet();
		undoRedoSelection = sheet == null ? null : new HistorySelection(project, sheet, getTopViewId(),
			sheet.selectionIntentRevision(), List.copyOf(nodes));
	}

	private List<Node> undoRedoSelectionForCurrentSheet() {
		HistorySelection remembered = undoRedoSelection;
		CommonSpreadSheet sheet = getActiveSpreadSheet();
		if (remembered != null && remembered.project() == project && remembered.sheet() == sheet
				&& java.util.Objects.equals(remembered.viewId(), getTopViewId())
				&& sheet.selectionIntentRevision() == remembered.intentRevision())
			return remembered.nodes();
		undoRedoSelection = null;
		return List.of();
	}
	public UndoController getUndoController(){
		return currentUndoController;
	}

	void refreshViewButtons(boolean enable) {
		menuManager.setActionSelected(ACTION_TIMELINE, enable && isTimelineVisible());
		if (enable)
			refreshUndoButtons();
		if (lastTopButton != null)
			menuManager.setActionSelected(lastTopButton,enable);
		setBottomActionSelected(enable ? lastBottomButton : null);
		if (enable)
			syncPrivacyMaskToggle();

	}

	/** Refresh only an existing named report; never instantiate an unopened workspace on privacy toggle. */
	void refreshCcpmPrivacyDisplay() {
		var dialog = DocumentViewHost.embedded(criticalChainNetworkView,
			com.microproject.ui.dialog.CriticalChainStatusDialogBox.EMBEDDED_DIALOG_PROPERTY,
			com.microproject.ui.dialog.CriticalChainStatusDialogBox.class);
		if (dialog != null) dialog.refreshPrivacyDisplay();
	}

	void refreshNamedReportDisplay() {
		if (reportView != null) reportView.refreshNamedReportDisplay();
	}

	/** Privacy Mask is pressed while this document's presentation is masked; the state is the document's, not the button's. */
	void syncPrivacyMaskToggle() {
		if (menuManager != null)
			menuManager.setActionSelected(ACTION_TOGGLE_PRIVACY_MASK,
				com.microproject.ui.privacy.PrivacyDisplayMode.isMasked(project));
	}
	private UndoController workspaceUndoController() {
		// Built-in reports have no history of their own. Named tables use document history. A real editable Gantt detail
		// may supply the same document history the primary Gantt normally uses.
		if (supportsReportDetailGantt() && activeBottomView == ganttView
				&& isActiveBottomView(ACTION_REPORT_DETAIL_GANTT))
			return activeBottomView.getUndoController();
		UndoController selected = activeTopView == null ? null : activeTopView.getUndoController();
		// A retired shared pool cannot own new user history. Resource views still display
		// that pool, but Undo is the current document's history, not the selected row's.
		// Do not transplant old edits or rebind the shared model/controller.
		if (project != null && hasRetiredHistory(selected) && project.getResourcePool() != null
				&& project.getResourcePool().getUndoController() == selected) {
			var local = project.getUndoController();
			// The accepted-close path retires the exact project controller. Checking
			// its identity/retirement here avoids acquiring the model lock during UI history listeners.
			if (local != null && local != selected && local.getDataFactory() == project && !local.isOwnerRetired())
				return local;
		}
		return selected;
	}

	static boolean hasRetiredHistory(UndoController controller) {
		return controller instanceof com.microproject.undo.DataFactoryUndoController data && data.isOwnerRetired();
	}

	boolean rejectRetiredHistory() {
		if (!hasRetiredHistory(getUndoController())) return false;
		refreshUndoButtons();
		return true;
	}

	public void refreshUndoButtons() {
		UndoController undoController = workspaceUndoController();

		if (undoController!=currentUndoController){
			if (currentUndoController!=null)
				currentUndoController.getEditSupport().removeEditListener(this);
			if (undoController!=null)
				undoController.getEditSupport().addEditListener(this);
			currentUndoController=undoController;
		}

		if (!ownsSharedViewControls())
			return;

		boolean canUndo = false;
		boolean canRedo = false;

		if (undoController != null){
			canUndo = undoController.canUndo();
			canRedo = undoController.canRedo();
		}
		menuManager.setActionEnabled(ACTION_UNDO,canUndo);
		menuManager.setActionEnabled(ACTION_REDO,canRedo);
		String retiredNotice = Messages.getString("Message.sharedHistoryOwnerClosed");
		if (hasRetiredHistory(undoController))
			statusBar.setMessage(retiredNotice);
		else statusBar.clearMessageIfEquals(retiredNotice);
		getGraphicManager().refreshStatusDateControl();
		syncTaskStateToggles();

	}

	public Node addNodeForImpl(Object impl) {
		return addNodeForImpl(impl,NodeModel.NORMAL);
	}
	public Node addNodeForImpl(Object impl,int eventType) {
		SpreadSheet spreadSheet = getTopSpreadSheet();
		if (impl == null) {
			spreadSheet.executeAction(MenuActionConstants.ACTION_NEW);
			return null;
		} else {
			return spreadSheet.addNodeForImpl(impl,eventType);
		}
	}

/**
 * sees if currently selected row belongs to main project. used to see if can insert a subproject. subprojects can
 * only be inserted into master project
 * @return
 */	public boolean isCurrentRowInMainProject() {
        CommonSpreadSheet spreadSheet=getTopSpreadSheet();
        if (spreadSheet == null)
        	return true;
	    int row = spreadSheet.getCurrentRow();
	    if (row == -1)
	    	return true;
		Node current = spreadSheet.getCurrentRowNode();
        SpreadSheetModel model=(SpreadSheetModel)spreadSheet.getModel();
		LinkedList<Node> previousNodes = model.getPreviousVisibleNodesFromRow(row);
		if (previousNodes == null)
			return true;
		previousNodes.add(current); // treat current node first since going backwards
		ListIterator<Node> i = previousNodes.listIterator(previousNodes.size());
		while (i.hasPrevious()) {
			Object o = i.previous().getImpl();
			if (o instanceof Task) {
				if (((Task)o).isInSubproject())
					return false;
				return project == ((Task)o).getOwningProject();
			}
		}

		return true;
	}

	public List<Object> getSelectedImpls(boolean excludeReadOnly) {
		return NodeList.nodeListToImplList(getSelectedNodes(excludeReadOnly));
	}

	public void finishAnyOperations() {
		if (!isActive())
			return;
		CommonSpreadSheet topSpreadSheet=getTopSpreadSheet();
		if (topSpreadSheet!=null)
			topSpreadSheet.finishCurrentOperations();
		finishDrawingText();
	}

	/**
	 * Commits the cell entries still open in this document's tables, so that what is shown is what gets saved.
	 *
	 * @return false when an entry cannot be committed; it then stays in its editor
	 */
	boolean commitOpenCellEntries() {
		return commitCellEntries(this);
	}

	private static boolean commitCellEntries(java.awt.Container parent) {
		for (java.awt.Component child : parent.getComponents()) {
			if (child instanceof CommonSpreadSheet sheet) {
				if (!sheet.commitPendingEntry()) return false;
			} else if (child instanceof javax.swing.JTable table) {
				if (table.isEditing() && !table.getCellEditor().stopCellEditing()) return false;
			} else if (child instanceof java.awt.Container container && !commitCellEntries(container)) {
				return false;
			}
		}
		return true;
	}

	/** Save follows the cell editors: it is what commits their entries into the document. */
	public void cellEntryChanged() {
		if (getGraphicManager() != null) getGraphicManager().refreshSaveAvailability();
	}

	boolean hasOpenCellEntry() {
		return hasOpenCellEntry(this);
	}

	private static boolean hasOpenCellEntry(java.awt.Container parent) {
		for (Component child : parent.getComponents()) {
			if (child instanceof javax.swing.JTable table && table.isEditing()) return true;
			if (child instanceof java.awt.Container nested && hasOpenCellEntry(nested)) return true;
		}
		return false;
	}

	/** Commits text still being typed into a chart drawing, also while this frame is not the active one. */
	void finishDrawingText() {
		if (activeTopView instanceof GanttView gantt && gantt.getGantt() != null)
			gantt.getGantt().finishDrawingText();
	}

	/** Actual projection for this top pane. Task Sheet and Tracking share its Gantt model. */
	com.microproject.node.transform.ViewConfiguration topTransformConfiguration() {
		return activeTopView == null || activeTopView.getCache() == null
			|| !(activeTopView.getCache().getVisibleNodes().getTransformer() instanceof NodeCacheTransformer transformer)
			? null : transformer.getViewConfiguration();
	}

	/** Shows the filter, sort and group of the top view in the shared controls. */
	public void bindTransformControls() {
		var configuration = topTransformConfiguration();
		if (!Environment.isPlugin() && filterToolBarManager != null && configuration != null)
			filterToolBarManager.bindDocumentView(configuration);
	}

	public void showWaitCursor(boolean show) {
		getGraphicManager().showWaitCursor(show);
	}

	private final java.util.concurrent.atomic.AtomicBoolean calendarRefreshPending = new java.util.concurrent.atomic.AtomicBoolean();

	public void objectChanged(ObjectEvent objectEvent) { // rename tab if project changes
		if (objectEvent.getObject() instanceof Task || objectEvent.getObject() instanceof Dependency
				|| objectEvent.getObject() instanceof Assignment)
			queueTaskFormRefresh();
		if ((objectEvent.getObject() instanceof Task || objectEvent.getObject() instanceof Dependency)
				&& (calendarViewDialog != null || calendarView != null)
				&& calendarRefreshPending.compareAndSet(false, true)) {
			SwingUtilities.invokeLater(() -> {
				calendarRefreshPending.set(false);
				if (calendarViewDialog != null) calendarViewDialog.refreshProjectView();
				CalendarViewDialogBox embedded = getEmbeddedCalendarDialog();
				if (embedded != null) embedded.refreshProjectView();
			});
		}
		if (objectEvent.getObject() == project)
			statusBar.showNewTaskMode(project);
		if (objectEvent.getObject() instanceof Project && objectEvent.isUpdate()) { //Only for projects
			if (objectEvent.getField() == Configuration.getFieldFromId("Field.name")) {
				getGraphicManager().setTabNameAndTitle(this,project);
			}

		}
		else if (objectEvent.getObject() instanceof GlobalPreferences && objectEvent.isUpdate()) {
				for (ResourceInTeamFilter filter : List.copyOf(resourcesInTeamFilters)) {
					filter.setFilterTeam(getGraphicManager().getPreferences().isShowProjectResourcesOnly());
				}
				ResourceInTeamFilter filter=getGraphicManager().getAssignmentDialogTransformerInitializationClosure();
				if (filter!=null){
					filter.setFilterTeam(getGraphicManager().getPreferences().isShowProjectResourcesOnly());
				}
				refreshTaskDiagnostics();
				// Row lines are only the initial state of a sheet; an open view keeps the state the user chose.
				if (ganttView != null)
					ganttView.getGantt().setDefaultMilestoneShape(getGraphicManager().getPreferences().getDefaultMilestoneShape());

		}

	}

	/** The filters of the open views; a view owns its filter, so a closed one does not stay here. */
	private final java.util.Set<ResourceInTeamFilter> resourcesInTeamFilters=java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

	public Consumer<Object> addTransformerInitializationClosure(){
		return new Consumer<Object>() { public void accept(Object arg) {
				ViewTransformer transformer=(ViewTransformer)arg;
		        NodeFilter hiddenFilter=transformer.getHiddenFilter();
		        if (hiddenFilter!=null&& hiddenFilter instanceof ResourceInTeamFilter){
		        	ResourceInTeamFilter rf=(ResourceInTeamFilter)hiddenFilter;
		        	rf.setFilterTeam(getGraphicManager().getPreferences().isShowProjectResourcesOnly());
		        	resourcesInTeamFilters.add(rf);
		        }
			}
		};
	}

	void onClose() {
		undoRedoSelection = null;
		project = null; // get rid of reference
	}

	boolean isPrintable() {
		return activeTopView != null && activeTopView.isPrintable();
	}

	final CoordinatesConverter getCoord() {
		return coord;
	}

	public void nameChanged(final ProjectEvent e) {
		setTabNameAndTitle(e.getProject());
	}
	public void groupDirtyChanged(final ProjectEvent e) {
		setTabNameAndTitle(e.getProject());
		getGraphicManager().refreshSaveStatus(false);
	}
	@Override public void resourcePoolChanged(ProjectEvent event) {
		Project owner = event.getProject();
		Runnable refresh = () -> {
			if (project == null || project != owner) return;
			if (resourceNodeModelCache != null)
				resourceNodeModelCache.rebindResourcePool(owner.getResourcePool(), owner.getResourceModel());
			if (project != owner) return;
			if (taskFormListenersRegistered) bindTaskFormResourcePool(owner.getResourcePool());
			refreshUndoButtons();
		};
		if (SwingUtilities.isEventDispatchThread()) refresh.run();
		else SwingUtilities.invokeLater(refresh);
	}

    void setTabNameAndTitle(Project project) {
    	boolean show = isShowTitleBar();

   		getGraphicManager().setTitle(false);
		setTabTitle(project.getName());
		setShowTitleBar(show);
    }
    String getTopViewId() {
    	if (lastTopButton == null)
    		return ACTION_GANTT;
    	return lastTopButton;
    }

	public void cleanUp() {
		logger.fine("Document Frame Cleanup");
		// Retire this frame before teardown can trigger another selection notification.
		if (project != null) project.getObjectSelectionEventManager().removeListener(this);
		detachReportDetailGanttSelection();
		bindTaskGuide(null);
		taskFormListenersRegistered = false;
		lowerPaneFocus.detach();
		timelineFocus.detach();
		reportTableFocus.detach();
		if (informationPane != null) informationPane.detach(taskInspectorSplit);
		statusBar.disposeViewButtons();
		if (viewBar != null) {
			viewBar.dispose();
			viewBar = null;
		}
		// Native artifacts survive a view-only rebuild of the same open document.
		getGraphicManager().closeProjectArtifactsFromFrameCleanup(project);
		if (calendarViewDialog != null) {
			calendarViewDialog.dispose();
			calendarViewDialog = null;
		}
		if (customReportDialog != null) {
			customReportDialog.dispose();
			customReportDialog = null;
		}
		if (project != null) {
			project.removeProjectListener(this);
			project.removeObjectListener(this);
			project.removeScheduleListener(coord);
			project.removeScheduleListener(taskFormScheduleListener);
		}
		bindTaskFormResourcePool(null);
		// Registered in the constructor; the preferences outlive every document.
		getGraphicManager().getPreferences().removeObjectListener(this);
		if (getUndoController() != null &&  getUndoController().getEditSupport() != null)
			getUndoController().getEditSupport().removeEditListener(this);
		if (coord != null)
			coord.removeTimeScaleListener(mainView);
		forAllViews(v -> {
			if (v instanceof BaseView view) {
				NodeModelCache viewCache = view.getCache();
				view.cleanUp();
				if (viewCache != null)
					viewCache.close();
			}
		});
		if (taskNodeModelCache != null) {
			taskNodeModelCache.close();
			taskNodeModelCache = null;
		}
		if (resourceNodeModelCache != null) {
			resourceNodeModelCache.close();
			resourceNodeModelCache = null;
		}
    	resetViews();
    	if (jobQueue != null)
    		jobQueue.cancel();
    	jobQueue =null;
		project = null;
		coord = null;
		// Second reset kept from the original close sequence: job threads stop
		// asynchronously after cancel(), and the lazy view getters recreate a view
		// when asked, so the views are dropped again after the queue is gone.
		resetViews();
	}

	void resetViews() {
		undoRedoSelection = null;
		for (HostedViewSlot slot : hostedViewSlots())
			slot.clear().run();
		activeTopView = null;
		activeBottomView = null;
		lastBottomButton = ACTION_NO_SUB_WINDOW;
		lastBottomViewName = null;
	}
	private void forAllViews(Consumer<Object> c) {
		for (Object view : hostedViews())
			c.accept(view);
	}

	/** Current value of every hosted view field, in close order; entries may be null. */
	List<Object> hostedViews() {
		List<Object> views = new ArrayList<>();
		for (HostedViewSlot slot : hostedViewSlots())
			views.add(slot.view().get());
		return views;
	}

	/** One hosted view field: how to read it and how to drop it. */
	private record HostedViewSlot(java.util.function.Supplier<Object> view, Runnable clear) {
	}

	/**
	 * The only list of hosted view fields (#1928). {@link #cleanUp()} closes them in
	 * this order and {@link #resetViews()} clears them, so a new view field added
	 * here is both cleaned up and dropped on close.
	 */
	private List<HostedViewSlot> hostedViewSlots() {
		return List.of(
			new HostedViewSlot(() -> ganttView, () -> ganttView = null),
			new HostedViewSlot(() -> taskUsageDetailView, () -> taskUsageDetailView = null),
			new HostedViewSlot(() -> resourceUsageDetailView, () -> resourceUsageDetailView = null),
			new HostedViewSlot(() -> pertView, () -> pertView = null),
			new HostedViewSlot(() -> wbsView, () -> wbsView = null),
			new HostedViewSlot(() -> rbsView, () -> rbsView = null),
			new HostedViewSlot(() -> chartView, () -> chartView = null),
			new HostedViewSlot(() -> histogramView, () -> histogramView = null),
			new HostedViewSlot(() -> resourceView, () -> resourceView = null),
			new HostedViewSlot(() -> projectView, () -> projectView = null),
			new HostedViewSlot(() -> taskUsageView, () -> taskUsageView = null),
			new HostedViewSlot(() -> resourceUsageView, () -> resourceUsageView = null),
			new HostedViewSlot(() -> resourceFormView, () -> resourceFormView = null),
			new HostedViewSlot(() -> taskFormView, () -> taskFormView = null),
			new HostedViewSlot(() -> taskDetailsFormView, () -> taskDetailsFormView = null),
			new HostedViewSlot(() -> reportView, () -> reportView = null),
			new HostedViewSlot(() -> timelineView, () -> timelineView = null),
			new HostedViewSlot(() -> calendarView, () -> calendarView = null),
			new HostedViewSlot(() -> teamPlannerView, () -> teamPlannerView = null),
			new HostedViewSlot(() -> criticalChainNetworkView, () -> criticalChainNetworkView = null));
	}

	public void restoreWorkspace(WorkspaceSetting w, int context) {
		// Detached views no longer own a document. Loading one here would restore into the wrong frame.
		if (project == null) return;
		Workspace ws = (Workspace)w;
		List<BaseView> existingViews = new ArrayList<>();
		forAllViews(view -> {
			if (view instanceof BaseView baseView)
				existingViews.add(baseView);
		});
		Map<ChartView, ChartView.SelectionState> chartSelections = new IdentityHashMap<>();
		for (BaseView view : existingViews) {
			if (view instanceof ChartView chartView)
				chartSelections.put(chartView, chartView.snapshotSelection());
		}
		if (!finishInformationEdit()) return;
		if (!Objects.equals(ws.bottomViewName, lastBottomButton) && !viewHost.mayHideBottomView()) return;
		boolean reopenInformation = informationPane != null && informationPane.open();
		if (reopenInformation) informationPane.detach(taskInspectorSplit);
		workspace = ws;
		setMainView(false);
		if (reopenInformation) informationPane.showIn(taskInspectorSplit);
		coord.restoreWorkspace(ws.getCoord(), context);

		boolean legacyTimeline = ACTION_TIMELINE.equals(ws.topViewName);
		activateView(legacyTimeline ? ACTION_GANTT : resolveRestoredTopViewName(ws.topViewName));
		activateView(ws.bottomViewName);
		if (activeTopView == null) {
			activateGanttView();
		}
		mainView.restoreWorkspace(ws.mainView, context);
		setTimelineVisible(legacyTimeline || ws.timelineVisible);
		// Lazy view construction restores its workspace in the getter. Reapply only to views
		// that existed before this restore, once each, so a same-session workspace reload also
		// updates cached views without restoring newly-created views twice.
		for (BaseView view : existingViews) {
			restoreWorkspaceFor(view);
			if (view instanceof ChartView chartView)
				chartView.restoreSelection(chartSelections.get(chartView));
		}

	}

	private String resolveRestoredTopViewName(String viewName) {
		if (viewName == null || viewName.length() == 0) {
			return ACTION_GANTT;
		}
		if (ACTION_REPORT.equals(viewName) && getReportView() == null) {
			return ACTION_GANTT;
		}
		return viewName;
	}

	WorkspaceSetting restoreWorkspaceFor(BaseView view) {
		WorkspaceSetting ws = getWorkspaceFor(view);
        if (view instanceof ReportView) {
            // The report selector chooses a task/resource/project projection and
            // can replace the cache. Restore that selector before its filter.
            if (ws != null) view.restoreWorkspace(ws, SavableToWorkspace.VIEW);
            if (view.getCache() instanceof com.microproject.ui.view.model.cache.ViewNodeModelCache cache) {
                Project owner = getProject();
                if (owner != null) cache.bindFilterWorkspaceFrame(owner.getUniqueId());
                if (ws != null && workspace.viewFilters != null) {
                    boolean ownerMatches = owner != null && workspace.projectId == owner.getUniqueId();
                    System.out.println("#4306 before Report filter restore ownerMatches=" + ownerMatches
                        + " outer=" + workspace.projectId + " current=" + (owner == null ? null : owner.getUniqueId())
                        + " view=" + view.getViewName()
                        + " stored=" + java.util.Arrays.toString(workspace.viewFilters.get(ACTION_REPORT))
                        + " live=" + java.util.Arrays.toString(cache.captureUserFilterState()));
                    cache.withWorkspaceFilterRestoreAllowed(ownerMatches, () -> {
                        boolean restored = cache.restoreUserFilterState(workspace.viewFilters.get(ACTION_REPORT));
                        System.out.println("#4306 after restore=" + restored + " live="
                            + java.util.Arrays.toString(cache.captureUserFilterState()));
                    });
                }
            }
            return ws;
        }
        if (view.getCache() instanceof com.microproject.ui.view.model.cache.ViewNodeModelCache cache) {
            Project owner = getProject();
            if (owner != null) cache.bindFilterWorkspaceFrame(owner.getUniqueId());
            if (ws != null) {
                // A foreign outer snapshot may still restore legacy layout. Its filter is never
                // adopted, including a sheet whose resource pool happens to be shared.
                boolean ownerMatches = owner != null && workspace.projectId == owner.getUniqueId();
                cache.withWorkspaceFilterRestoreAllowed(ownerMatches, () -> {
                    // Sheets restore their own filter before stable row/viewport identity.
                    // Non-sheet projections use the same cache contract before geometry.
                    if (view.getSpreadSheet() == null && workspace.viewFilters != null)
                        cache.restoreUserFilterState(workspace.viewFilters.get(view.getViewName()));
                    view.restoreWorkspace(ws, SavableToWorkspace.VIEW);
                });
            }
        } else if (ws != null) {
            view.restoreWorkspace(ws, SavableToWorkspace.VIEW);
        }
		return ws;
	}
	private WorkspaceSetting getWorkspaceFor(BaseView view) {
		if (workspace == null || workspace.views == null)
			return null;
		return workspace.views.get(view instanceof ReportView ? ACTION_REPORT : view.getViewName());
	}

	private void saveViewWorkspace(Workspace ws, String name, BaseView view) {
		if (view != null)
			ws.views.put(name, view.createWorkspace(SavableToWorkspace.VIEW));
	}
	/** Keep the last snapshot if this session never constructs the lazy view. */
	private void saveDeferredViewWorkspace(Workspace next, String id, BaseView view) {
		if (view != null) {
			next.saveViewWorkspace(id, view);
		} else if (workspace != null && workspace.views != null
				&& workspace.views.get(id) instanceof WorkspaceSetting prior) {
			next.views.put(id, prior);
            if (workspace.viewFilters != null && workspace.viewFilters.get(id) != null)
                next.viewFilters.put(id, workspace.viewFilters.get(id).clone());
		}
	}

	public WorkspaceSetting createWorkspace(int context) {
		Workspace ws = new Workspace();
		ws.projectId = getProject().getUniqueId();
		ws.topViewName = getTopViewId();
		ws.timelineVisible = isTimelineVisible();
		ws.bottomViewName = lastBottomButton;
		ws.coord = coord.createWorkspace(context);
		ws.mainView = mainView.createWorkspace(context);
		saveDeferredViewWorkspace(ws, ACTION_GANTT, ganttView);
		saveDeferredViewWorkspace(ws, ACTION_TASK_USAGE_DETAIL, taskUsageDetailView);
		saveDeferredViewWorkspace(ws, ACTION_RESOURCE_USAGE_DETAIL, resourceUsageDetailView);
		saveDeferredViewWorkspace(ws, ACTION_NETWORK, pertView);
		saveDeferredViewWorkspace(ws, ACTION_WBS, wbsView);
		saveDeferredViewWorkspace(ws, ACTION_RBS, rbsView);
		saveDeferredViewWorkspace(ws, ACTION_CHARTS, chartView);
		saveDeferredViewWorkspace(ws, ACTION_HISTOGRAM, histogramView);
		saveDeferredViewWorkspace(ws, ACTION_RESOURCES, resourceView);
		saveDeferredViewWorkspace(ws, ACTION_PROJECTS, projectView);
		saveDeferredViewWorkspace(ws, ACTION_TASK_USAGE, taskUsageView);
		saveDeferredViewWorkspace(ws, ACTION_RESOURCE_USAGE, resourceUsageView);
		saveDeferredViewWorkspace(ws, ACTION_REPORT, reportView);
		ws.saveViewWorkspace(ACTION_TIMELINE,timelineView);
		saveDeferredViewWorkspace(ws, ACTION_CALENDAR_VIEW, calendarView);
		saveDeferredViewWorkspace(ws, ACTION_DELEGATE_TASKS, teamPlannerView);
		saveDeferredViewWorkspace(ws, ACTION_CCPM_NETWORK, criticalChainNetworkView);
		return ws;
	}

	public static class Workspace implements WorkspaceSetting  {
		private static final long serialVersionUID = 8836549717587108911L;
		long projectId;
		String topViewName;
		String bottomViewName;
		boolean timelineVisible;
		public boolean isTimelineVisible() { return timelineVisible; }
		public void setTimelineVisible(boolean value) { timelineVisible = value; }
		WorkspaceSetting coord;
		WorkspaceSetting mainView;
		HashMap<String, WorkspaceSetting> views = new HashMap<>(20);
        HashMap<String, String[]> viewFilters = new HashMap<>();
		public void saveViewWorkspace(String name, BaseView view) {
			if (views  == null)
				views = new HashMap<>(20);
			if (view != null) {
                var cache = view.getCache() instanceof com.microproject.ui.view.model.cache.ViewNodeModelCache value ? value : null;
                if (cache != null) cache.bindFilterWorkspaceFrame(projectId);
				views.put(name, view.createWorkspace(SavableToWorkspace.VIEW));
                if (view.getSpreadSheet() == null && cache != null) {
                    if (viewFilters == null) viewFilters = new HashMap<>();
                    String[] filter = cache.captureUserFilterState();
                    if (filter != null) viewFilters.put(name, filter);
                    else viewFilters.remove(name);
                }
            }
		}
		public final String getBottomViewName() {
			return bottomViewName;
		}
		public final void setBottomViewName(String bottomViewName) {
			this.bottomViewName = bottomViewName;
		}
		public final String getTopViewName() {
			return topViewName;
		}
		public final void setTopViewName(String topViewName) {
			this.topViewName = topViewName;
		}
		public final long getProjectId() {
			return projectId;
		}
		public final void setProjectId(long projectId) {
			this.projectId = projectId;
		}
		public WorkspaceSetting getCoord() {
			return coord;
		}
		public void setCoord(WorkspaceSetting coord) {
			this.coord = coord;
		}
		public HashMap<String, WorkspaceSetting> getViews() {
			return views;
		}
		public void setViews(HashMap<String, WorkspaceSetting> views) {
			this.views = views;
		}
		public WorkspaceSetting getMainView() {
			return mainView;
		}
		public void setMainView(WorkspaceSetting mainView) {
			this.mainView = mainView;
		}
	}

	public FilterToolBarManager getFilterToolBarManager() {
		return filterToolBarManager;
	}

	public BaseView getActiveBottomView() {
		return activeBottomView;
	}

	CalendarViewDialogBox getCalendarViewDialog() {
		return calendarViewDialog;
	}

	public BaseView getActiveTopView() {
		return activeTopView;
	}

	public void setActive(boolean active) {
		super.setActive(active);
		if (active) refreshTaskGuide();
	}

	boolean isEditingResourcePool() {
		return project != null && (project.isResourcePoolProject()
				|| (project.isMaster() && !project.isLocal()));

	}
	public void doFind(Searchable searchable, Field field) {
		doFind(searchable, field, null);
	}
	public void doFind(Searchable searchable, Field field, String initialQuery) {
		doFind(searchable, field, initialQuery, false);
	}
	public void doFind(Searchable searchable, Field field, String initialQuery, boolean replaceMode) {
		if (!isActive())
			return;

    	if (findDialog == null) {
    		findDialog = FindDialog.getInstance(this,searchable,field);
    		findDialog.pack();
    		findDialog.setModal(false);
		}
		findDialog.setReplaceMode(replaceMode);
		findDialog.init(searchable, field, initialQuery);
    	findDialog.setLocationRelativeTo(this);//to center on screen
        findDialog.setVisible(true);

	}

	public void objectSelected(ObjectSelectionEvent e) {
		CommonSpreadSheet spreadSheet = getTopSpreadSheet();
		spreadSheet.selectObject(e.getObject());
		doScrollToTask();
	}
}
