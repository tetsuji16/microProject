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

import java.awt.Component;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.AdjustmentEvent;
import java.awt.event.AdjustmentListener;
import java.util.function.BooleanSupplier;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Set;

import javax.swing.JScrollPane;
import javax.swing.JPanel;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JPopupMenu;
import java.awt.BorderLayout;
import javax.swing.SwingUtilities;
import javax.swing.JViewport;
import javax.swing.table.TableColumnModel;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.TableColumnModelEvent;
import javax.swing.event.TableColumnModelListener;

import com.microproject.util.DateTime;
import com.microproject.ui.help.HelpUtil;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.ViewNodeModelCache;
import com.microproject.ui.view.model.transform.NodeCacheTransformer;
import com.microproject.ui.view.gantt.GanttBarColorScheme;
import com.microproject.model.task.Task;
import com.microproject.model.task.TaskPathAnalyzer;
import com.microproject.node.transform.ViewConfiguration;
import com.microproject.ui.view.model.cache.ReferenceNodeModelCache;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetColumnModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.ui.view.timescale.ScaledScrollPane;
import com.microproject.timescale.TimeScale;
import com.microproject.timescale.TimeScaleEvent;
import com.microproject.timescale.TimeScaleListener;
import com.microproject.ui.view.views.synchro.ScrollPaneSynchronizer;
import com.microproject.ui.view.views.synchro.Synchronizer;
import com.microproject.configuration.Dictionary;
import com.microproject.configuration.FieldDictionary;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.view.configuration.BarStyles;
import com.microproject.view.configuration.GraphicConfiguration;
import com.microproject.view.configuration.SpreadSheetFieldArray;
import com.microproject.node.model.NodeModel;
import com.microproject.schedule.ScheduleEvent;
import com.microproject.schedule.ScheduleEventListener;
import com.microproject.model.task.Project;
import com.microproject.model.format.ProjectSummaryVisibility;
import com.microproject.preference.GlobalPreferences;
import com.microproject.model.time.HasStartAndEnd;
import com.microproject.undo.UndoController;
import com.microproject.workspace.WorkspaceSetting;
import com.microproject.schedule.ccpm.CriticalChainManagementSnapshot;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ccpm.CriticalChainManagementFields;
import com.microproject.ui.view.spreadsheet.CcpmTaskFilterMode;
import com.microproject.node.Node;

/**
 *
 */
public class GanttView extends SplittedView implements BaseView, ScheduleEventListener{
	/**
	 *
	 */
	private static final long serialVersionUID = 514828655690086836L;
	private static final String DEFAULT_GANTT_BAR_STYLE = "standard";
	public static final String ANNOTATION_FIELD_RESOURCE_NAMES = GlobalPreferences.GANTT_BAR_TEXT_RESOURCE_NAMES;
	public static final String ANNOTATION_FIELD_TASK_NAME = GlobalPreferences.GANTT_BAR_TEXT_TASK_NAME;
	private String currentBarStyleName = DEFAULT_GANTT_BAR_STYLE;
	protected SpreadSheet spreadSheet;
	protected Gantt gantt;

    protected ScaledScrollPane ganttScrollPane;
	protected NodeModel model;
	protected NodeModelCache cache;
	protected CoordinatesConverter coord;
	private Project project;
	DocumentFrame documentFrame;
	FieldContext fieldContext;
	private boolean readyForCommands;
	private boolean tracking = false;
	private boolean taskSheet = false;
	private int sheetSavedDividerSize = 0;
	private boolean standardProgressLineEnabled = false;
	private boolean trackingProgressLineEnabled = true;
	private boolean spreadsheetGridVisible = Gantt.DEFAULT_GRID_LINES_VISIBLE;
	private String currentAnnotationFieldId = ANNOTATION_FIELD_RESOURCE_NAMES;
	private ChangeListener spreadsheetViewportListener;
	private TaskSelectionController taskSelectionController;
	private final SelectionFollowTrigger selectionFollow = new SelectionFollowTrigger(
			GlobalPreferences::isSelectedTaskFollowed, this::followSelectedTask);
	/** The user's scale while following has made the chart coarser, otherwise -1. */
	private int scaleBeforeFollow = -1;
	private boolean followChangesScale;
	private final TimeScaleListener userScaleListener = event -> {
		if (!followChangesScale && event.getType() == TimeScaleEvent.ChangeType.SCALE)
			scaleBeforeFollow = -1;
	};
	private boolean synchronizingRowGeometry;
	private Runnable columnHeaderHeightBinding;
	private ComponentAdapter initialProjectFitListener;
	private ComponentAdapter workspaceRestoreLayoutListener;
	private boolean workspaceRestoreLayoutPending;
	private boolean ccpmManagement;
	private SpreadSheetFieldArray standardTaskLayout;
	private SpreadSheetFieldArray ccpmTaskLayout;
	private CcpmManagementPanel ccpmManagementPanel;
	private CcpmSelectionDetails ccpmSelectionDetails;
	private com.microproject.ui.dialog.CcpmLevelingPanel ccpmComparison;
	private JPanel navigationBanner;
	private JPanel navigationSpacer;

	/** Document-local navigation banner, independent of the CCPM management preset. */
	public void showNavigationBanner(Runnable restore) {
		if (navigationBanner != null) return;
		javax.swing.JButton close = new javax.swing.JButton(com.microproject.ui.dialog.UsabilityStrings.text("ccpm.navigation.restore"));
		close.setName("ccpm.navigation.restore");
		close.addActionListener(event -> restore.run());
		int divider = getDividerLocation();
		// The task sheet views hide the chart; wrapping it would give it its old room back.
		boolean chart = getRightComponent() != null && getRightComponent().isVisible();
		navigationBanner = under(close, getLeftComponent());
		setLeftComponent(navigationBanner);
		if (chart) {
			// An equally high strip keeps every chart row level with its sheet row.
			javax.swing.JComponent strip = new javax.swing.JPanel() {
				private static final long serialVersionUID = 1L;
				@Override public Dimension getPreferredSize() { return new Dimension(0, close.getPreferredSize().height); }
			};
			navigationSpacer = under(strip, getRightComponent());
			setRightComponent(navigationSpacer);
			setDividerLocation(divider);
		}
	}
	private static JPanel under(Component top, Component content) {
		JPanel wrapper = new JPanel(new BorderLayout());
		wrapper.setMinimumSize(new Dimension(0, 0));
		wrapper.add(top, BorderLayout.NORTH);
		wrapper.add(content, BorderLayout.CENTER);
		return wrapper;
	}
	public void hideNavigationBanner() {
		if (navigationBanner == null) return;
		int divider = getDividerLocation();
		if (getLeftComponent() == navigationBanner) setLeftComponent(navigationBanner.getComponent(1));
		if (navigationSpacer != null && getRightComponent() == navigationSpacer)
			setRightComponent(navigationSpacer.getComponent(1));
		if (navigationSpacer != null) setDividerLocation(divider);
		navigationBanner = null;
		navigationSpacer = null;
	}
	public Runnable rememberNavigationViewport() {
		var left = leftScrollPane.getViewport();
		var right = ganttScrollPane.getViewport();
		var leftPosition = left.getViewPosition();
		var rightPosition = right.getViewPosition();
		return () -> { left.setViewPosition(leftPosition); right.setViewPosition(rightPosition); };
	}
	private CriticalChainManagementSnapshot ccpmManagementSnapshot;
	private boolean ccpmHintDismissed;
	private boolean ccpmRefreshPending;
	private boolean suppressCcpmSnapshotRefresh;
	private long initialProjectFitGeneration;
	/** True from the initial fit until the user changes the scale or position. */
	private boolean followProjectRange;
	private int followedScaleIndex = -1;
	private boolean refitPending;
	private final MouseAdapter initialFitNavigationListener = new MouseAdapter() {
		@Override public void mousePressed(MouseEvent event) { cancelInitialProjectFit(); }
	};
	private final AdjustmentListener initialFitAdjustmentListener = event -> {
		if (event.getValueIsAdjusting() || event.getAdjustmentType() != AdjustmentEvent.TRACK)
			cancelInitialProjectFit();
	};
	private final TableColumnModelListener dividerColumnListener = new TableColumnModelListener() {
		@Override public void columnAdded(TableColumnModelEvent event) { requestDividerBoundsEnforcement(); }
		@Override public void columnRemoved(TableColumnModelEvent event) { requestDividerBoundsEnforcement(); }
		@Override public void columnMoved(TableColumnModelEvent event) { requestDividerBoundsEnforcement(); }
		@Override public void columnMarginChanged(ChangeEvent event) { requestDividerBoundsEnforcement(); }
		@Override public void columnSelectionChanged(ListSelectionEvent event) { }
	};
	public static final String spreadsheetCategory=taskSpreadsheetCategory;



	/**
	 * @param project
	 * @param manager
	 *
	 */
	public GanttView(DocumentFrame documentFrame, MenuManager manager, Synchronizer synchronizer) {
		super(synchronizer);
		this.documentFrame = documentFrame;
		this.project = documentFrame.getProject();
		this.currentAnnotationFieldId = annotationFieldId(project.getGanttAnnotationState().current(),
			documentFrame.getGraphicManager().getPreferences().getDefaultGanttBarText());
		setResizeWeight(0.0);
		HelpUtil.addDocHelp(this,"Gantt_Chart");
		GanttTimescaleKeys.install(this, this::cancelInitialProjectFit);
		setNeedVoidBar(true);
	}
	private ViewConfiguration viewConfiguration;

	/** Workbook-local projection shared by this document's table and Gantt, not by every open window. */
	public ViewConfiguration getViewConfiguration() {
		return viewConfiguration;
	}

	public void init(ReferenceNodeModelCache cache, NodeModel model,CoordinatesConverter coord){
		readyForCommands = false;
		this.coord = coord;
		coord.addTimeScaleListener(userScaleListener);
		viewConfiguration = ViewConfiguration.createLocalView(getViewName());
		this.cache = new ViewNodeModelCache(cache, getViewName(), null, viewConfiguration);

		fieldContext = new FieldContext();
		fieldContext.setDurationDefaultsResolver(project::getDurationDefaults);
		fieldContext.setLeftAssociation(true);
		fieldContext.setTaskSheetUpdate(true);
		super.init();
		setSpreadsheetGridVisible(spreadsheetGridVisible);
		var savedSummary = ProjectSummaryVisibility.snapshot(project);
		projectSummaryTaskVisible = savedSummary.getOrDefault(ProjectSummaryVisibility.View.GANTT, false);
		taskSheetProjectSummaryVisible = savedSummary.getOrDefault(ProjectSummaryVisibility.View.TASK_SHEET, false);
		showProjectSummaryForCurrentMode();
		updateHeight(project);
		updateSize();
		installColumnHeaderHeightSync();

		//sync the height of spreadsheet and gantt
		installSpreadsheetViewportListener();
		installTaskSelectionController();
		cache.update();
		requestResponsiveDividerLayout();

		// Publish the command target only after its coordinate converter and view are initialized.
		readyForCommands = true;
	}

	/** Used by the document's observational/ribbon command target; never creates or revives a view. */
	public boolean isReadyForCommands(DocumentFrame owner) {
		return readyForCommands && owner != null && owner == documentFrame && coord != null && gantt != null;
	}
	/**
	 * The task table owns the header row height (wrapped headings make it grow); the Gantt
	 * timescale header follows so both halves and their rows stay aligned.
	 */
	private void installColumnHeaderHeightSync() {
		if (spreadSheet == null || ganttScrollPane == null)
			return;
		if (columnHeaderHeightBinding != null)
			columnHeaderHeightBinding.run();
		columnHeaderHeightBinding = ganttScrollPane.followColumnHeaderHeight(spreadSheet);
	}
	public void cleanUp() {
		readyForCommands = false;
		selectionFollow.cancel();
		cancelInitialProjectFit();
		if (ganttScrollPane != null) {
			removeWorkspaceRestoreLayoutListener();
			ScrollPaneSynchronizer.setUserNavigationCallback(ganttScrollPane, null);
			ganttScrollPane.getHorizontalScrollBar().removeAdjustmentListener(initialFitAdjustmentListener);
			ganttScrollPane.getHorizontalScrollBar().removeMouseListener(initialFitNavigationListener);
			for (Component arrow : ganttScrollPane.getHorizontalScrollBar().getComponents())
				arrow.removeMouseListener(initialFitNavigationListener);
		}
		if (gantt != null) gantt.removeMouseListener(initialFitNavigationListener);
		if (columnHeaderHeightBinding != null) {
			columnHeaderHeightBinding.run();
			columnHeaderHeightBinding = null;
		}
		removeSpreadsheetViewportListener();
		removeDividerColumnListener();
		removeTaskSelectionController();
		if (gantt != null) {
			gantt.setBarSelectionListener(null);
		}
		if (coord != null && ganttScrollPane != null) {
			coord.removeTimeScaleListener(ganttScrollPane);
		}
		if (coord != null)
			coord.removeTimeScaleListener(userScaleListener);
		if (project != null) {
			project.removeScheduleListener(this);
		}
		// Stops its timer, which would otherwise keep the closed document alive.
		if (ccpmComparison != null) ccpmComparison.cancel();
		cleanupContentViews();
		super.cleanUp();
		spreadSheet=null;
		gantt=null;
	    ganttScrollPane=null;
		model=null;
		cache=null;
		coord=null;
		project=null;
		documentFrame=null;
		fieldContext=null;
		ccpmManagement = false;
		ccpmManagementPanel = null;
		ccpmSelectionDetails = null;
		ccpmComparison = null;
		ccpmManagementSnapshot = null;
		standardTaskLayout = null;
		ccpmTaskLayout = null;
	}

	public void setBarStyles(String styleName) {
		boolean selected = "Tracking".equals(styleName);
		if (selected == "Tracking".equals(currentBarStyleName)) return;
		if (!project.isReadOnly()) {
			project.getGanttBarFormatOverrides().setTrackingProfile(tracking, selected);
			project.setDirty(true);
		}
		applyBarStyle(selected);
	}

	private void applyBarStyle(boolean trackingStyle) {
		currentBarStyleName = trackingStyle ? "Tracking" : DEFAULT_GANTT_BAR_STYLE;
		// A layout preset changes presentation, never which actual view owns task overrides.
		if (gantt != null) gantt.setTrackingBarStyle(trackingStyle);
	}

	protected JScrollPane createLeftScrollPane() {
        spreadSheet = new SpreadSheet();
        spreadSheet.setName(project.getName());
		spreadSheet.setSpreadSheetCategory(spreadsheetCategory); // for columns.  Must do first
		var fields = SpreadsheetViewSupport.resolveTaskFields(project.getFieldArray());
		spreadSheet.setCache(cache, fields, fields.getCellStyle(), fields.getActionList());
		spreadSheet.bindCellWrap(project, null);
		spreadSheet.setWrapCommandUpdate(() -> documentFrame.getGraphicManager().refreshColumnWrapRibbonState(spreadSheet));
		if (project.getFieldArray() != null) {
			spreadSheet.setFieldArrayWithWidths(fields);
			((SpreadSheetColumnModel) spreadSheet.getColumnModel()).ensureMinimumReadableWidths();
		}
		spreadSheet.getColumnModel().addColumnModelListener(dividerColumnListener);
		((SpreadSheetModel) spreadSheet.getModel()).setFieldContext(fieldContext);
		project.removeScheduleListener(this); // in case was already attached and recreating (applet)
		project.addScheduleListener(this);
		if (project.isReadOnly()) {
			spreadSheet.setReadOnly(true);
		}
		applySpreadsheetGridStyle();
		com.microproject.ui.theme.ThemeManager.bindToComponent(this, () -> { if (spreadSheet != null) applySpreadsheetGridStyle(); });
		SwingUtilities.invokeLater(() -> {
			if (spreadSheet != null)
				((SpreadSheetColumnModel) spreadSheet.getColumnModel()).ensureMinimumReadableWidths();
		});
		JScrollPane sheetScrollPane = SpreadSheetUtils.makeSpreadsheetScrollPane(spreadSheet);
		ccpmManagementPanel = new CcpmManagementPanel(project, this::setCcpmFilterMode, this::showCcpmColumns,
			this::resetCcpmColumns, this::completeSelectedTaskToday, this::refreshCcpmManagementSnapshot,
			this::openCcpmPlanDialog, () -> documentFrame.activateView(MenuActionConstants.ACTION_CCPM_NETWORK),
			this::openCcpmHistory, this::dismissCcpmHint);
		ccpmManagementPanel.setVisible(false);
		spreadSheet.getModel().addTableModelListener(event -> queueCcpmManagementRefresh());
		return sheetScrollPane;
   }
   protected JScrollPane createRightScrollPane() {
		gantt = new Gantt(project, "Gantt");
		gantt.setCache(cache);
		spreadSheet.onMeasuredRowHeights(heights -> {
			if (gantt != null && gantt.getRowHeights().setAutomaticHeights(heights)) {
				gantt.updateSize();
				gantt.repaint();
			}
		});
		gantt.setAnnotationFieldId(currentAnnotationFieldId);
		gantt.setAnnotationFieldChoiceListener(this::setCurrentAnnotationFieldId);
		gantt.setAnnotationPosition(documentFrame.getGraphicManager().getPreferences().getDefaultGanttBarTextPosition());
		gantt.setDefaultTaskBarColor(documentFrame.getGraphicManager().getPreferences().getDefaultGanttBarColor());
		gantt.setDefaultMilestoneShape(documentFrame.getGraphicManager().getPreferences().getDefaultMilestoneShape());
		gantt.setTrackingView(tracking);
		applyBarStyle(project.getGanttBarFormatOverrides().usesTracking(tracking));
		gantt.setProgressLineEnabled(tracking ? trackingProgressLineEnabled : standardProgressLineEnabled);
		gantt.setBarStyles((BarStyles) Dictionary.get(BarStyles.category, DEFAULT_GANTT_BAR_STYLE));
		ganttScrollPane = new ScaledScrollPane(gantt, coord, documentFrame, spreadSheet.getRowHeight());
		ScrollPaneSynchronizer.setUserNavigationCallback(ganttScrollPane, this::cancelInitialProjectFit);
		ganttScrollPane.getHorizontalScrollBar().addAdjustmentListener(initialFitAdjustmentListener);
		// Arrow and track clicks do not report an adjusting value, so watch the presses too.
		ganttScrollPane.getHorizontalScrollBar().addMouseListener(initialFitNavigationListener);
		for (Component arrow : ganttScrollPane.getHorizontalScrollBar().getComponents())
			arrow.addMouseListener(initialFitNavigationListener);
		gantt.addMouseListener(initialFitNavigationListener);
		ganttScrollPane.preserveLeftDateOnWidthResize();
		ganttScrollPane.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
		applySpreadsheetGridStyle();
		return ganttScrollPane;
    }

	@Override
	protected int preferredLeftPaneWidth() {
		if (spreadSheet == null || leftScrollPane == null)
			return -1;
		int equalSplit = equalPaneDividerLocation(getWidth(), getInsets(), getDividerSize());
		if (equalSplit < 0)
			return -1;
		int viewportWidth = leftScrollPane.getViewport().getExtentSize().width;
		int paneChrome = Math.max(0, leftScrollPane.getWidth() - viewportWidth);
		int readableColumnsWidth = spreadSheet.getPreferredSize().width + paneChrome;
		// The task table must be able to show its default readable columns through
		// Finish (#432).  An even split is only a starting point: on narrower windows
		// it leaves the sheet viewport short of the Finish column and clips the value.
		// SplittedView still reserves the Gantt's font-scaled minimum below, so a wide
		// content-driven table never starves the timeline.
		return Math.max(equalSplit, readableColumnsWidth);
	}

	static int equalPaneDividerLocation(int width, Insets insets, int dividerSize) {
		int availableWidth = width - insets.left - insets.right - dividerSize;
		return availableWidth <= 0 ? -1 : availableWidth / 2;
	}

	/** Fits the initial Gantt range after the split pane has received its first layout. */
	public void fitProjectRangeOnInitialDisplay() {
		if (ganttScrollPane == null)
			return;
		cancelInitialProjectFit();
		followProjectRange = true;
		initialProjectFitListener = new ComponentAdapter() {
			@Override public void componentResized(ComponentEvent event) { requestSplitHierarchyValidation(); }
		};
		ganttScrollPane.addComponentListener(initialProjectFitListener);
		requestSplitHierarchyValidation();
	}

	@Override
	protected void onSplitHierarchyValidated() {
		completeWorkspaceRestoreLayoutIfReady();
		if (isResponsiveDividerLayoutApplied()) tryInitialProjectFit();
	}

	private void beginWorkspaceRestoreLayout() {
		if (ganttScrollPane == null)
			return;
		removeWorkspaceRestoreLayoutListener();
		workspaceRestoreLayoutPending = true;
		ganttScrollPane.deferLeftDatePreservationUntilLayoutComplete();
		workspaceRestoreLayoutListener = new ComponentAdapter() {
			@Override public void componentResized(ComponentEvent event) { requestSplitHierarchyValidation(); }
			@Override public void componentShown(ComponentEvent event) { requestSplitHierarchyValidation(); }
		};
		ganttScrollPane.getViewport().addComponentListener(workspaceRestoreLayoutListener);
	}

	private void completeWorkspaceRestoreLayoutIfReady() {
		if (!workspaceRestoreLayoutPending || ganttScrollPane == null
				|| ganttScrollPane.getViewport().getExtentSize().width <= 0)
			return;
		workspaceRestoreLayoutPending = false;
		removeWorkspaceRestoreLayoutListener();
		ganttScrollPane.completeInitialLayout();
		// Restoring the selected rows is not a choice that may move the restored chart.
		selectionFollow.cancel();
	}

	private void removeWorkspaceRestoreLayoutListener() {
		if (ganttScrollPane != null && workspaceRestoreLayoutListener != null)
			ganttScrollPane.getViewport().removeComponentListener(workspaceRestoreLayoutListener);
		workspaceRestoreLayoutListener = null;
		workspaceRestoreLayoutPending = false;
	}

	@Override
	protected void onDividerUserInteraction() {
		cancelInitialProjectFit();
	}

	private void tryInitialProjectFit() {
		long generation = initialProjectFitGeneration;
		if (initialProjectFitListener != null && fitWholeProject(() -> generation == initialProjectFitGeneration))
			removeInitialProjectFitListener();
	}

	private boolean fitWholeProject(BooleanSupplier stillValid) {
		if (ganttScrollPane == null || !SelectedTasksTimescaleZoom.zoomProject(project, coord, ganttScrollPane,
				chartContent(), stillValid))
			return false;
		followedScaleIndex = getScale();
		return true;
	}

	private SelectedTasksTimescaleZoom.BarContent chartContent() {
		return new SelectedTasksTimescaleZoom.BarContent() {
			@Override
			public double rightEdge(int viewportWidth, java.util.function.DoubleUnaryOperator toX) {
				return gantt.barLabelRightEdge(viewportWidth, toX);
			}

			@Override
			public long firstTime(long projectStart) {
				return gantt.firstBufferTime(projectStart);
			}
		};
	}

	/** Coalesces schedule changes into one check that runs after the chart has taken them in. */
	private void requestProjectRefit() {
		if (!followProjectRange || refitPending || initialProjectFitListener != null)
			return;
		refitPending = true;
		SwingUtilities.invokeLater(() -> {
			refitPending = false;
			if (!followProjectRange || ganttScrollPane == null || gantt == null)
				return;
			// The scale is shared with other views; a change made there is the user's choice too.
			if (getScale() != followedScaleIndex) {
				cancelInitialProjectFit();
				return;
			}
			if (SelectedTasksTimescaleZoom.isProjectVisible(project, coord, ganttScrollPane, chartContent()))
				return;
			long generation = initialProjectFitGeneration;
			fitWholeProject(() -> generation == initialProjectFitGeneration);
		});
	}

	private void cancelInitialProjectFit() {
		followProjectRange = false;
		initialProjectFitGeneration++;
		removeInitialProjectFitListener();
	}

	private void removeInitialProjectFitListener() {
		if (ganttScrollPane != null && initialProjectFitListener != null)
			ganttScrollPane.removeComponentListener(initialProjectFitListener);
		initialProjectFitListener = null;
	}

	@Override
	protected int minimumResponsiveRightPaneWidth() {
		if (gantt == null || gantt.getFont() == null)
			return 96;
		int minimumViewportWidth = gantt.getFontMetrics(gantt.getFont()).charWidth('M') * 16;
		int viewportWidth = ganttScrollPane == null ? 0 : ganttScrollPane.getViewport().getExtentSize().width;
		int paneChrome = ganttScrollPane == null ? 0 : Math.max(0, ganttScrollPane.getWidth() - viewportWidth);
		return minimumViewportWidth + paneChrome;
	}

	@Override
	protected int maximumLeftPaneWidth() {
		if (spreadSheet == null || leftScrollPane == null)
			return Integer.MAX_VALUE;
		TableColumnModel columns = spreadSheet.getColumnModel();
		JViewport viewport = leftScrollPane.getViewport();
		int tableEdge = viewport.getX() + columns.getTotalColumnWidth() - viewport.getViewPosition().x;
		return Math.max(0, tableEdge);
	}

	@Override
	protected boolean enforcesMaximumLeftPaneWidth() {
		return true;
	}

   public void activateEmptyRowHeader(boolean activate){
    ganttScrollPane.activateEmptyRowHeader(activate);
   }

	/**
	 *
	 * @param name
	 * @return old field array
	 */
	public ArrayList<Field> setColumns(String name){
		ArrayList<Field> old = spreadSheet.getFieldArray();
		setColumns(SpreadsheetViewSupport.getTaskFields(name));
		return old;
	}
	public void setColumns(ArrayList<Field> fields){
		spreadSheet.setFieldArray(fields);
		requestDividerBoundsEnforcement();
	}
	/**
	 * @return Returns the spreadSheet.
	 */
	public SpreadSheet getSpreadSheet() {
		return spreadSheet;
	}



	public void updateHeight(Project project){
		if (project == null) {
			return;
		}
		applyRowHeight(GanttRowHeight.calculate(project, isBaselineVisible()));
	}

	public void scheduleChanged(ScheduleEvent evt) {
		var eventType = evt.getType();
		if (eventType == ScheduleEvent.SCHEDULE || eventType == ScheduleEvent.ACTUAL) {
			if (eventType == ScheduleEvent.SCHEDULE) {
				if (gantt != null) gantt.durationFeedback().clear();
				refreshTaskPath();
				requestProjectRefit();
			}
			// Schedule replay can restore the bar geometry without changing the projected rows.
			// In that case the row cache does not request a paint, and the old bar remains
			// on screen until a pointer event. Invalidate the view on the schedule event.
			if (gantt != null)
				gantt.repaint();
			queueCcpmManagementRefresh();
			return;
		}
		if (eventType == ScheduleEvent.BASELINE) {
			updateHeight(project);
			queueCcpmManagementRefresh();
			//Warning: listeners order is important.
			//This one must be before GanttModel one which calls updateAll after the height is setted
		}
	}

	public void updateSize(){
		if (gantt != null) {
			gantt.updateSize();
		}
	}
	public UndoController getUndoController() {
		return project.getUndoController();
	}
	public void zoomIn() {
		cancelInitialProjectFit();
		if (gantt == null || !ScrollPaneSynchronizer.zoomIn(gantt, selectedTaskStart())) {
			coord.zoomIn();
		}
	}
	public void zoomOut() {
		cancelInitialProjectFit();
		if (gantt == null || !ScrollPaneSynchronizer.zoomOut(gantt, selectedTaskStart())) {
			coord.zoomOut();
		}
	}
	/**
	 * Start date of the first selected task, used as the zoom anchor (Microsoft Project zooms
	 * around the selection while it is visible); NaN when nothing usable is selected.
	 */
	private double selectedTaskStart() {
		if (spreadSheet == null)
			return Double.NaN;
		List<Object> impls = spreadSheet.getSelectedNodesImpl();
		if (impls == null || impls.isEmpty() || !(impls.get(0) instanceof HasStartAndEnd interval) || interval.getStart() <= 0L)
			return Double.NaN;
		return interval.getStart();
	}
	// Gantt Chart Format tab switches. The state lives in the Gantt (bar display) and the sheet
	// (outline numbers) of this view and travels with the view workspace.
	public boolean isCriticalTasksVisible() {
		return gantt == null || gantt.isCriticalTasksVisible();
	}
	public void setCriticalTasksVisible(boolean visible) {
		if (gantt != null)
			gantt.setCriticalTasksVisible(visible);
	}
	public boolean isSlackVisible() {
		return gantt != null && gantt.isSlackVisible();
	}
	public void setSlackVisible(boolean visible) {
		if (gantt != null)
			gantt.setSlackVisible(visible);
	}
	public boolean isLateTasksVisible() {
		return gantt != null && gantt.isLateTasksVisible();
	}
	public void setLateTasksVisible(boolean visible) {
		if (gantt != null)
			gantt.setLateTasksVisible(visible);
	}
	public boolean isBaselineVisible() {
		return gantt == null || gantt.isBaselineVisible();
	}
	public void setBaselineVisible(boolean visible) {
		if (gantt != null) {
			gantt.setBaselineVisible(visible);
			updateHeight(project);
		}
	}
	public boolean isSlippageVisible() {
		return gantt != null && gantt.isSlippageVisible();
	}
	public void setSlippageVisible(boolean visible) {
		if (gantt != null)
			gantt.setSlippageVisible(visible);
	}
	public boolean isCcpmBuffersVisible() {
		return gantt != null && gantt.isCcpmBuffersVisible();
	}
	public void setCcpmBuffersVisible(boolean visible) {
		if (gantt != null)
			gantt.setCcpmBuffersVisible(visible);
	}
	public GanttBarColorScheme getBarColorScheme() {
		return gantt == null ? GanttBarColorScheme.DEFAULT : gantt.getBarColorScheme();
	}
	public void setBarColorScheme(GanttBarColorScheme scheme) {
		if (gantt != null)
			gantt.setBarColorScheme(scheme);
	}
	public boolean isOutlineNumbersVisible() {
		return spreadSheet != null && spreadSheet.isOutlineNumbersVisible();
	}
	public void setOutlineNumbersVisible(boolean visible) {
		if (spreadSheet != null)
			spreadSheet.setOutlineNumbersVisible(visible);
	}
	private boolean summaryTasksVisible = true;
	public boolean supportsSummaryTasksToggle() {
		return true;
	}
	public boolean isSummaryTasksVisible() {
		// The transform is shared by views of the same name, so it is the source of truth when attached.
		if (cache instanceof ViewNodeModelCache viewCache)
			return !viewCache.getViewTransformer().isHideSummaryTasks();
		return summaryTasksVisible;
	}
	/** Hides or shows the summary task rows through the view transform (rows only; tasks are untouched). */
	public void setSummaryTasksVisible(boolean visible) {
		summaryTasksVisible = visible;
		if (cache instanceof ViewNodeModelCache viewCache)
			viewCache.getViewTransformer().setHideSummaryTasks(!visible);
	}
	private boolean projectSummaryTaskVisible;
	private boolean taskSheetProjectSummaryVisible;
	public boolean supportsProjectSummaryTaskToggle() {
		return true;
	}
	public boolean isProjectSummaryTaskVisible() {
		// The cache transform is the source of truth when this view is attached to its cache.
		if (cache instanceof ViewNodeModelCache viewCache
				&& viewCache.getVisibleNodes().getTransformer() instanceof NodeCacheTransformer transformer)
			return transformer.isShowProjectSummaryTask();
		return taskSheet ? taskSheetProjectSummaryVisible : projectSummaryTaskVisible;
	}
	/** Shows or hides the project summary row; a display setting, so it is not an undoable edit. */
	public void setProjectSummaryTaskVisible(boolean visible) {
		if (taskSheet) taskSheetProjectSummaryVisible = visible;
		else projectSummaryTaskVisible = visible;
		showProjectSummaryForCurrentMode();
	}

	public void storeProjectSummaryTaskVisibility() {
		ProjectSummaryVisibility.edit(project, taskSheet ? ProjectSummaryVisibility.View.TASK_SHEET
			: ProjectSummaryVisibility.View.GANTT, isProjectSummaryTaskVisible());
	}

	private void showProjectSummaryForCurrentMode() {
		if (cache instanceof ViewNodeModelCache viewCache
				&& viewCache.getVisibleNodes().getTransformer() instanceof NodeCacheTransformer transformer) {
			transformer.setShowProjectSummaryTask(taskSheet ? taskSheetProjectSummaryVisible : projectSummaryTaskVisible);
			viewCache.update();
		}
	}
	/** Task Path highlight of the active mode (null when off); see {@link #refreshTaskPath()}. */
	public TaskPathAnalyzer.Kind getTaskPathKind() {
		return gantt == null ? null : gantt.getTaskPathKind();
	}
	/** Turns a Task Path highlight on for the selected tasks, or off with null. */
	public void setTaskPathKind(TaskPathAnalyzer.Kind kind) {
		if (gantt != null)
			gantt.setTaskPath(kind, selectedTasks());
	}
	/** Re-evaluates the Task Path for the current selection; call when the selection changes. */
	public void refreshTaskPath() {
		if (gantt != null && gantt.getTaskPathKind() != null)
			gantt.setTaskPath(gantt.getTaskPathKind(), selectedTasks());
	}
	/** Ribbon Format Bar: the bar format dialog for the first selected task. */
	public void showFormatBarDialog() {
		List<Task> tasks = selectedTasks();
		if (gantt != null && !tasks.isEmpty())
			gantt.showFormatBarDialog(tasks.get(0));
	}

	private List<Task> selectedTasks() {
		List<Task> tasks = new java.util.ArrayList<>();
		if (spreadSheet != null) {
			for (Object impl : spreadSheet.getSelectedNodesImpl()) {
				if (impl instanceof Task task)
					tasks.add(task);
			}
		}
		return tasks;
	}

	public boolean isProgressLineEnabled() {
		return gantt != null && gantt.isProgressLineEnabled();
	}
	public void setProgressLineEnabled(boolean progressLineEnabled) {
		if (tracking)
			trackingProgressLineEnabled = progressLineEnabled;
		else
			standardProgressLineEnabled = progressLineEnabled;
		if (gantt != null)
			gantt.setProgressLineEnabled(progressLineEnabled);
	}
	public String getCurrentAnnotationFieldId() {
		return currentAnnotationFieldId;
	}
	public void setCurrentAnnotationFieldId(String fieldId) {
		Project.GanttAnnotation selected = switch (fieldId) {
			case ANNOTATION_FIELD_TASK_NAME -> Project.GanttAnnotation.TASK_NAME;
			case Gantt.ANNOTATION_FIELD_HIDDEN -> Project.GanttAnnotation.HIDDEN;
			case null, default -> Project.GanttAnnotation.RESOURCE_NAMES;
		};
		// An explicitly read-only document still allows local chart formatting.
		if (!project.isReadOnly()) project.chooseGanttAnnotation(selected);
		updateAnnotationFieldId(annotationFieldId(selected, ANNOTATION_FIELD_RESOURCE_NAMES));
	}

	public void refreshAnnotationFromProject() {
		updateAnnotationFieldId(annotationFieldId(project.getGanttAnnotationState().current(), currentAnnotationFieldId));
	}

	private static String annotationFieldId(Project.GanttAnnotation annotation, String fallback) {
		return switch (annotation) {
			case TASK_NAME -> ANNOTATION_FIELD_TASK_NAME;
			case RESOURCE_NAMES -> ANNOTATION_FIELD_RESOURCE_NAMES;
			case HIDDEN -> Gantt.ANNOTATION_FIELD_HIDDEN;
			case null -> fallback == null ? ANNOTATION_FIELD_RESOURCE_NAMES : fallback;
		};
	}

	private void updateAnnotationFieldId(String fieldId) {
		currentAnnotationFieldId = fieldId;
		if (gantt != null && !java.util.Objects.equals(gantt.getAnnotationFieldId(), fieldId)) {
			gantt.setAnnotationFieldId(fieldId);
			gantt.getModel().updateAll(true);
		}
		if (documentFrame != null)
			documentFrame.getGraphicManager().refreshGanttAnnotationRibbonState(this);
	}
	public boolean isResourceNameAnnotationSelected() {
		return ANNOTATION_FIELD_RESOURCE_NAMES.equals(getCurrentAnnotationFieldId());
	}
	public boolean isTaskNameAnnotationSelected() {
		return ANNOTATION_FIELD_TASK_NAME.equals(getCurrentAnnotationFieldId());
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
	public int getScaleCount() {
		return coord.getTimescaleManager().getScaleCount();
	}
	public TimeScale getTimeScale(int scaleIndex) {
		return coord.getTimescaleManager().getScale(scaleIndex);
	}
	public void setScale(int scaleIndex) {
		if (coord == null)
			return;
		int boundedScale = ScrollPaneSynchronizer.clampTargetScaleIndex(scaleIndex, getScaleCount());
		if (boundedScale != getScale())
			cancelInitialProjectFit();
		if (gantt != null && ScrollPaneSynchronizer.zoomToScale(gantt, boundedScale, selectedTaskStart())) {
			return;
		}
		while (getScale() < boundedScale && canZoomOut()) {
			zoomOut();
		}
		while (getScale() > boundedScale && canZoomIn()) {
			zoomIn();
		}
	}
	public String getCurrentBarStyleName() {
		return currentBarStyleName;
	}
	public boolean isSpreadsheetGridVisible() {
		return spreadsheetGridVisible;
	}
	public void setSpreadsheetGridVisible(boolean visible) {
		spreadsheetGridVisible = visible;
		applySpreadsheetGridStyle();
	}
	public boolean hasNormalMinWidth() {
		return true;
	}
	public String getViewName() {
		return MenuActionConstants.ACTION_GANTT;
	}
	public boolean showsTasks() {
		return true;
	}
	public boolean showsResources() {
		return false;
	}
	@Override
	public boolean showsTimescale() {
		return !isTaskSheet();
	}
	public void onActivate(boolean activate) {
	}



	public Gantt getGantt() {
		return gantt;
	}
	public boolean isPrintable() {
		return true;
	}

	public void reinitialize() { // applet
		removeWorkspaceRestoreLayoutListener();
		removeSpreadsheetViewportListener();
		removeDividerColumnListener();
		removeTaskSelectionController();
		if (coord != null && ganttScrollPane != null) {
			coord.removeTimeScaleListener(ganttScrollPane);
		}
		cleanupContentViews();
		super.reinitialize();
		if (taskSheet && rightScrollPane != null)
			rightScrollPane.setVisible(false);
		setSpreadsheetGridVisible(spreadsheetGridVisible);
		updateHeight(project);
		updateSize();
		installSpreadsheetViewportListener();
		installTaskSelectionController();
		synchronizeGanttHeightWithSpreadsheet(leftScrollPane.getViewport().getViewSize());
		requestResponsiveDividerLayout();
		requestSplitHierarchyValidation();
	}

	private void removeDividerColumnListener() {
		if (spreadSheet != null)
			spreadSheet.getColumnModel().removeColumnModelListener(dividerColumnListener);
	}
	public void restoreWorkspace(WorkspaceSetting w, int context) {
		cancelInitialProjectFit();
		beginWorkspaceRestoreLayout();
		Workspace ws = (Workspace) w;
		spreadSheet.restoreWorkspace(ws.spreadSheet, context);
		setSpreadsheetGridVisible(gridLinesVisibleFromWorkspace(ws));
		gantt.setProjectStartLineVisible(ws == null || ws.projectStartLineVisible == null ? true : ws.projectStartLineVisible.booleanValue());
		gantt.setStatusDateLineVisible(ws == null || ws.statusDateLineVisible == null ? true : ws.statusDateLineVisible.booleanValue());
		gantt.setCurrentDateLineVisible(ws == null || ws.currentDateLineVisible == null ? true : ws.currentDateLineVisible.booleanValue());
		if (ws != null && ws.projectLineStyle != null) gantt.setProjectLineStyle(ws.projectLineStyle.intValue());
		if (ws != null && ws.statusDateLineStyle != null) gantt.setStatusDateLineStyle(ws.statusDateLineStyle.intValue());
		if (ws != null && ws.currentDateLineStyle != null) gantt.setCurrentDateLineStyle(ws.currentDateLineStyle.intValue());
		if (ws != null && ws.projectLineColor != null) gantt.setProjectLineColor(new java.awt.Color(ws.projectLineColor.intValue(), true));
		if (ws != null && ws.statusDateLineColor != null) gantt.setStatusDateLineColor(new java.awt.Color(ws.statusDateLineColor.intValue(), true));
		if (ws != null && ws.currentDateLineColor != null) gantt.setCurrentDateLineColor(new java.awt.Color(ws.currentDateLineColor.intValue(), true));
		gantt.setTimescaleMajorLineVisible(ws == null || ws.timescaleMajorLineVisible == null ? false : ws.timescaleMajorLineVisible.booleanValue());
		gantt.setTimescaleMinorLineVisible(ws == null || ws.timescaleMinorLineVisible == null ? false : ws.timescaleMinorLineVisible.booleanValue());
		gantt.setNonWorkingBoundaryVisible(ws == null || ws.nonWorkingBoundaryVisible == null ? false : ws.nonWorkingBoundaryVisible.booleanValue());
		if (ws != null && ws.timescaleMajorLineStyle != null) gantt.setTimescaleMajorLineStyle(ws.timescaleMajorLineStyle.intValue());
		if (ws != null && ws.timescaleMinorLineStyle != null) gantt.setTimescaleMinorLineStyle(ws.timescaleMinorLineStyle.intValue());
		if (ws != null && ws.nonWorkingBoundaryStyle != null) gantt.setNonWorkingBoundaryStyle(ws.nonWorkingBoundaryStyle.intValue());
		if (ws != null && ws.timescaleMajorLineColor != null) gantt.setTimescaleMajorLineColor(new java.awt.Color(ws.timescaleMajorLineColor.intValue(), true));
		if (ws != null && ws.timescaleMinorLineColor != null) gantt.setTimescaleMinorLineColor(new java.awt.Color(ws.timescaleMinorLineColor.intValue(), true));
		if (ws != null && ws.nonWorkingBoundaryColor != null) gantt.setNonWorkingBoundaryColor(new java.awt.Color(ws.nonWorkingBoundaryColor.intValue(), true));
		String workspaceAnnotation = ws.annotationFieldId == null
			? documentFrame.getGraphicManager().getPreferences().getDefaultGanttBarText() : ws.annotationFieldId;
		updateAnnotationFieldId(annotationFieldId(project.getGanttAnnotationState().current(), workspaceAnnotation));
		applyBarFormat(gantt, ws);
		updateHeight(project);
		setOutlineNumbersVisible(ws.outlineNumbersVisible != null && ws.outlineNumbersVisible.booleanValue());
		setSummaryTasksVisible(ws.summaryTasksVisible == null || ws.summaryTasksVisible.booleanValue());
		// Workspace values are the local session fallback; an explicitly saved document flag wins.
		var savedSummary = ProjectSummaryVisibility.snapshot(project);
		projectSummaryTaskVisible = savedSummary.getOrDefault(ProjectSummaryVisibility.View.GANTT,
			Boolean.TRUE.equals(ws.projectSummaryTaskVisible));
		taskSheetProjectSummaryVisible = savedSummary.getOrDefault(ProjectSummaryVisibility.View.TASK_SHEET,
			Boolean.TRUE.equals(ws.taskSheetProjectSummaryVisible));
		showProjectSummaryForCurrentMode();
		if (project == null || project.getProgressLineSettings() == null)
			setProgressLineEnabled(ws.progressLineEnabled);
		ganttScrollPane.restoreWorkspace(ws.scrollPane, context);
		restoreDividerLocation(ws.dividerLocation);
	}
	public WorkspaceSetting createWorkspace(int context) {
		Workspace ws = new Workspace();
		ws.spreadSheet = spreadSheet.createWorkspace(context);
		ws.scrollPane = ganttScrollPane.createWorkspace(context);
		ws.progressLineEnabled = gantt.isLegacyProgressLineEnabled();
		ws.gridLinesVisible = spreadsheetGridVisible;
		ws.projectStartLineVisible = Boolean.valueOf(gantt.isProjectStartLineVisible());
		ws.statusDateLineVisible = Boolean.valueOf(gantt.isStatusDateLineVisible());
		ws.currentDateLineVisible = Boolean.valueOf(gantt.isCurrentDateLineVisible());
		ws.projectLineStyle = Integer.valueOf(gantt.getProjectLineStyle());
		ws.statusDateLineStyle = Integer.valueOf(gantt.getStatusDateLineStyle());
		ws.currentDateLineStyle = Integer.valueOf(gantt.getCurrentDateLineStyle());
		if (gantt.getProjectLineColor() != null) ws.projectLineColor = Integer.valueOf(gantt.getProjectLineColor().getRGB());
		if (gantt.getStatusDateLineColor() != null) ws.statusDateLineColor = Integer.valueOf(gantt.getStatusDateLineColor().getRGB());
		if (gantt.getCurrentDateLineColor() != null) ws.currentDateLineColor = Integer.valueOf(gantt.getCurrentDateLineColor().getRGB());
		ws.timescaleMajorLineVisible = Boolean.valueOf(gantt.isTimescaleMajorLineVisible());
		ws.timescaleMinorLineVisible = Boolean.valueOf(gantt.isTimescaleMinorLineVisible());
		ws.nonWorkingBoundaryVisible = Boolean.valueOf(gantt.isNonWorkingBoundaryVisible());
		ws.timescaleMajorLineStyle = Integer.valueOf(gantt.getTimescaleMajorLineStyle());
		ws.timescaleMinorLineStyle = Integer.valueOf(gantt.getTimescaleMinorLineStyle());
		ws.nonWorkingBoundaryStyle = Integer.valueOf(gantt.getNonWorkingBoundaryStyle());
		if (gantt.getTimescaleMajorLineColor() != null) ws.timescaleMajorLineColor = Integer.valueOf(gantt.getTimescaleMajorLineColor().getRGB());
		if (gantt.getTimescaleMinorLineColor() != null) ws.timescaleMinorLineColor = Integer.valueOf(gantt.getTimescaleMinorLineColor().getRGB());
		if (gantt.getNonWorkingBoundaryColor() != null) ws.nonWorkingBoundaryColor = Integer.valueOf(gantt.getNonWorkingBoundaryColor().getRGB());
		captureBarFormat(gantt, ws);
		ws.outlineNumbersVisible = Boolean.valueOf(isOutlineNumbersVisible());
		ws.summaryTasksVisible = Boolean.valueOf(isSummaryTasksVisible());
		ws.projectSummaryTaskVisible = projectSummaryTaskVisible;
		ws.taskSheetProjectSummaryVisible = taskSheetProjectSummaryVisible;
		ws.annotationFieldId = currentAnnotationFieldId;
		ws.dividerLocation = getDividerLocation();
		return ws;
	}

	/** Writes the Gantt Chart Format bar switches of the chart into the workspace. */
	static void captureBarFormat(Gantt gantt, Workspace ws) {
		ws.criticalTasksVisible = Boolean.valueOf(gantt.isCriticalTasksVisible());
		ws.slackVisible = Boolean.valueOf(gantt.isSlackVisible());
		ws.lateTasksVisible = Boolean.valueOf(gantt.isLateTasksVisible());
		ws.baselineVisible = Boolean.valueOf(gantt.isBaselineVisible());
		ws.slippageVisible = Boolean.valueOf(gantt.isSlippageVisible());
		ws.ccpmBuffersVisible = Boolean.valueOf(gantt.isCcpmBuffersVisible());
		ws.barColorScheme = gantt.getBarColorScheme().getId();
	}

	/** Applies the bar switches of a workspace; workspaces saved before they existed get the defaults. */
	static void applyBarFormat(Gantt gantt, Workspace ws) {
		gantt.setCriticalTasksVisible(ws.criticalTasksVisible == null || ws.criticalTasksVisible.booleanValue());
		gantt.setSlackVisible(ws.slackVisible != null && ws.slackVisible.booleanValue());
		gantt.setLateTasksVisible(ws.lateTasksVisible != null && ws.lateTasksVisible.booleanValue());
		gantt.setBaselineVisible(ws.baselineVisible == null || ws.baselineVisible.booleanValue());
		gantt.setSlippageVisible(ws.slippageVisible != null && ws.slippageVisible.booleanValue());
		gantt.setCcpmBuffersVisible(ws.ccpmBuffersVisible != null && ws.ccpmBuffersVisible.booleanValue());
		gantt.setBarColorScheme(GanttBarColorScheme.fromId(ws.barColorScheme));
	}

	static boolean gridLinesVisibleFromWorkspace(Workspace workspace) {
		// Older serialized workspaces have no field and deserialize it as null.
		return workspace == null || workspace.gridLinesVisible == null
				? Gantt.DEFAULT_GRID_LINES_VISIBLE
				: workspace.gridLinesVisible.booleanValue();
	}

	public static class Workspace implements WorkspaceSetting {
		private static final long serialVersionUID = -407561451956813994L;
		WorkspaceSetting spreadSheet;
		WorkspaceSetting scrollPane;
		boolean progressLineEnabled;
		Boolean gridLinesVisible;
		Boolean projectStartLineVisible;
		Boolean statusDateLineVisible;
		Boolean currentDateLineVisible;
		Integer projectLineStyle;
		Integer statusDateLineStyle;
		Integer currentDateLineStyle;
		Integer projectLineColor;
		Integer statusDateLineColor;
		Integer currentDateLineColor;
		Boolean timescaleMajorLineVisible;
		Boolean timescaleMinorLineVisible;
		Boolean nonWorkingBoundaryVisible;
		// Gantt Chart Format switches; null in workspaces saved before they existed (defaults apply).
		Boolean criticalTasksVisible;
		Boolean slackVisible;
		Boolean lateTasksVisible;
		Boolean baselineVisible;
		Boolean slippageVisible;
		Boolean ccpmBuffersVisible;
		String barColorScheme;
		Boolean outlineNumbersVisible;
		Boolean summaryTasksVisible;
		// Project summary row switch; null in workspaces saved before it existed (row hidden).
		Boolean projectSummaryTaskVisible;
		Boolean taskSheetProjectSummaryVisible;
		Integer timescaleMajorLineStyle;
		Integer timescaleMinorLineStyle;
		Integer nonWorkingBoundaryStyle;
		Integer timescaleMajorLineColor;
		Integer timescaleMinorLineColor;
		Integer nonWorkingBoundaryColor;
		String annotationFieldId = ANNOTATION_FIELD_RESOURCE_NAMES;
		int dividerLocation;
		public WorkspaceSetting getSpreadSheet() {
			return spreadSheet;
		}
		public void setSpreadSheet(WorkspaceSetting spreadSheet) {
			this.spreadSheet = spreadSheet;
		}
		public WorkspaceSetting getScrollPane() {
			return scrollPane;
		}
		public void setScrollPane(WorkspaceSetting scrollPane) {
			this.scrollPane = scrollPane;
		}
		public boolean isProgressLineEnabled() {
			return progressLineEnabled;
		}
		public void setProgressLineEnabled(boolean progressLineEnabled) {
			this.progressLineEnabled = progressLineEnabled;
		}
		public Boolean getGridLinesVisible() {
			return gridLinesVisible;
		}
		public void setGridLinesVisible(Boolean gridLinesVisible) {
			this.gridLinesVisible = gridLinesVisible;
		}
		public String getAnnotationFieldId() {
			return annotationFieldId;
		}
		public void setAnnotationFieldId(String annotationFieldId) {
			this.annotationFieldId = annotationFieldId;
		}
		public int getDividerLocation() {
			return dividerLocation;
		}
		public void setDividerLocation(int dividerLocation) {
			this.dividerLocation = dividerLocation;
		}
	}

	/** Centres the current system date in the chart; selection and model data are untouched. */
	public boolean scrollToToday() {
		if (!canScrollChart()) return false;
		cancelInitialProjectFit();
		return gantt != null && gantt.scrollToDate(DateTime.localNow());
	}

	/** Task Sheet reuses this view but hides the chart and its time axis. */
	public boolean canScrollChart() {
		return !isTaskSheet();
	}

	public boolean canScrollToTask() {
		return canScrollChart();
	}
	public boolean canZoomToSelectedTasks() {
		return spreadSheet != null && SelectedTasksTimescaleZoom.canZoom(spreadSheet.getSelectedNodesImpl());
	}
	public void zoomToSelectedTasks() {
		cancelInitialProjectFit();
		if (spreadSheet != null)
			SelectedTasksTimescaleZoom.zoom(spreadSheet.getSelectedNodesImpl(), coord, ganttScrollPane);
	}
	public boolean canZoomToProject() {
		return SelectedTasksTimescaleZoom.canZoomProject(project);
	}
	public void zoomToProject() {
		cancelInitialProjectFit();
		fitWholeProject(() -> true);
	}
	public SelectedTasksTimescaleZoom.DateRange getVisibleDateRange() {
		return SelectedTasksTimescaleZoom.visibleRange(coord, ganttScrollPane);
	}
	public void scrollToTask() {
		if (!canScrollChart()) return;
		cancelInitialProjectFit();
		List<Object> impls = spreadSheet.getSelectedNodesImpl();
		if (impls.isEmpty() || !(impls.get(0) instanceof HasStartAndEnd interval)) {
			return;
		}
		gantt.scrollToTask(interval, false);
	}

	/** Follows from the scale shown now, whatever an earlier period of following did to it. */
	public void startFollowingSelectedTask() {
		scaleBeforeFollow = -1;
		followSelectedTask();
	}

	/** Moves the chart only as far as needed to show the tasks selected in the table. */
	public void followSelectedTask() {
		// The opening fit and a restored workspace place the chart themselves.
		if (!canScrollChart() || spreadSheet == null || coord == null || ganttScrollPane == null
				|| initialProjectFitListener != null || workspaceRestoreLayoutPending)
			return;
		var viewport = ganttScrollPane.getViewport();
		int width = viewport.getExtentSize().width;
		List<Object> selected = spreadSheet.getSelectedNodesImpl();
		var all = SelectedTasksTimescaleZoom.resolve(selected);
		if (width <= 0 || all == null)
			return;
		var leadNode = spreadSheet.getNodeAtRow(spreadSheet.getSelectionModel().getLeadSelectionIndex());
		Object lead = leadNode == null ? null : leadNode.getImpl();
		Object last = selected.contains(lead) ? lead : selected.get(selected.size() - 1);
		var lastRange = SelectedTasksTimescaleZoom.resolve(java.util.Collections.singletonList(last));
		if (lastRange == null)
			lastRange = all;
		var scales = coord.getTimescaleManager();
		double origin = coord.getOrigin();
		int scaleNow = scales.getCurrentScaleIndex();
		int userScale = scaleBeforeFollow >= 0 ? scaleBeforeFollow : scaleNow;
		var placement = SelectionFollowPolicy.place(
				(scale, time) -> scales.getScale(scale).toX(time - origin),
				new SelectionFollowPolicy.View(scaleNow, userScale, scales.getScaleCount(),
						viewport.getViewPosition().x, width),
				all, lastRange, last instanceof Task task && task.isSummary());
		if (placement == null)
			return;
		cancelInitialProjectFit();
		// Growing the range moves the origin, so the target is kept as dates.
		var target = scales.getScale(placement.scale());
		long leftDate = (long) (origin + target.toTime(placement.left()));
		long rightDate = (long) Math.ceil(origin + target.toTime(placement.left() + width));
		scaleBeforeFollow = placement.scale() > userScale ? userScale : -1;
		followChangesScale = true;
		try {
			coord.zoomTo(placement.scale());
		} finally {
			followChangesScale = false;
		}
		coord.ensureRangeIncludes(leftDate, 0);
		coord.ensureRangeIncludes(rightDate, 0);
		ganttScrollPane.validate();
		ganttScrollPane.scrollToViewX((int) Math.round(coord.toX(leftDate)));
	}

	public NodeModelCache getCache(){
		return cache;
	}
	public boolean isTracking() {
		return tracking;
	}
	/** True while the view is shown as the Task Sheet: the task table with the chart collapsed. */
	public boolean isTaskSheet() {
		return taskSheet;
	}
	/**
	 * Collapses the chart pane (Task Sheet) or brings it back (Gantt Chart views).  The divider is
	 * left where it was, so the chart layout returns unchanged when the sheet is closed.
	 */
	public void setTaskSheet(boolean sheet) {
		if (this.taskSheet == sheet)
			return;
		// Task Sheet keeps this same chart instance, but its tool is no longer
		// visible. Close Split here rather than relying on a later focus change.
		if (sheet && gantt != null && gantt.getInteractor() != null)
			gantt.getInteractor().cancelSplitMode();
		this.taskSheet = sheet;
		showProjectSummaryForCurrentMode();
		if (rightScrollPane == null)
			return;
		if (sheet) {
			sheetSavedDividerSize = getDividerSize();
			setDividerSize(0);
		} else {
			setDividerSize(sheetSavedDividerSize);
		}
		rightScrollPane.setVisible(!sheet);
		revalidate();
		repaint();
	}

	/** Switches the task sheet to its transient CCPM management presentation. */
	public void setCcpmManagement(boolean enabled) {
		if (ccpmManagement == enabled)
			return;
		if (spreadSheet == null) {
			ccpmManagement = enabled;
			return;
		}
		spreadSheet.putClientProperty("ccpm.management", Boolean.valueOf(enabled));
		List<Node> selected = selectedTaskNodes();
		if (enabled) {
			standardTaskLayout = spreadSheet.getFieldArrayWithWidths(null);
			if (ccpmTaskLayout == null)
				ccpmTaskLayout = createCcpmLayout(savedCcpmColumns());
			ccpmManagement = true;
			spreadSheet.setFieldArrayWithWidths(ccpmTaskLayout);
			// JTable replaces the scroll pane header when it becomes displayable.
			// Keep management controls outside the scrolling table and its row header.
			JPanel management = new JPanel(new BorderLayout());
			management.setMinimumSize(new java.awt.Dimension(0, 0));
			JPanel header = new JPanel(new BorderLayout());
			header.add(ccpmManagementPanel, BorderLayout.NORTH);
			// Created on first use: opening a document must not build the comparison or touch the look and feel.
			if (ccpmComparison == null)
				ccpmComparison = new com.microproject.ui.dialog.CcpmLevelingPanel(project, this::finishCcpmCellEdit, () -> {
					refreshCcpmManagementSnapshot();
					documentFrame.planChanged();
				}, this::selectComparedTask);
			header.add(ccpmComparison, BorderLayout.CENTER);
			if (ccpmSelectionDetails == null)
				ccpmSelectionDetails = new CcpmSelectionDetails(project, spreadSheet, this::changeSelectedAssignment,
					() -> documentFrame.activateView(MenuActionConstants.ACTION_CCPM_NETWORK));
			header.add(ccpmSelectionDetails, BorderLayout.SOUTH);
			management.add(header, BorderLayout.NORTH);
			management.add(leftScrollPane, BorderLayout.CENTER);
			setLeftComponent(management);
			ccpmManagementPanel.setVisible(true);
			ccpmManagementPanel.setWritable(!project.isReadOnly());
			refreshCcpmManagementSnapshot();
		} else {
			if (ccpmComparison != null) ccpmComparison.cancel();
			ccpmTaskLayout = spreadSheet.getFieldArrayWithWidths(null);
			ccpmManagement = false;
			spreadSheet.setCcpmTaskFilterMode(CcpmTaskFilterMode.ALL, null);
			ccpmManagementPanel.setFilter(CcpmTaskFilterMode.ALL);
			if (standardTaskLayout != null)
				spreadSheet.setFieldArrayWithWidths(standardTaskLayout);
			ccpmManagementPanel.setVisible(false);
			setLeftComponent(leftScrollPane);
			ccpmManagementSnapshot = null;
			if (ccpmSelectionDetails != null) ccpmSelectionDetails.show(null);
			CriticalChainManagementSnapshot.publish(project, null);
		}
		spreadSheet.restoreTaskRowSelection(selected);
		if (leftScrollPane != null) {
			leftScrollPane.revalidate();
			leftScrollPane.repaint();
		}
	}

	/** The management preset is a local view, never the document's normal task layout. */
	public SpreadSheetFieldArray documentTaskLayout() {
		return ccpmManagement && standardTaskLayout != null
			? standardTaskLayout.clone() : spreadSheet.getFieldArrayWithWidths(null);
	}

	public void restoreDocumentTaskLayout(SpreadSheetFieldArray fields) {
		if (ccpmManagement) standardTaskLayout = fields == null ? null : fields.clone();
		else spreadSheet.setFieldArrayWithWidths(fields);
	}

	public boolean isCcpmManagement() { return ccpmManagement; }

	private List<Node> selectedTaskNodes() {
		if (spreadSheet == null) return List.of();
		List<Node> selected = new ArrayList<>();
		for (int row : spreadSheet.getSelectedRows()) {
			Node node = spreadSheet.getNodeAtViewRow(row);
			if (node != null) selected.add(node);
		}
		return selected;
	}

	private SpreadSheetFieldArray createCcpmLayout(List<String> fieldIds) {
		SpreadSheetFieldArray fields = new SpreadSheetFieldArray();
		for (String id : fieldIds) {
			Field field = FieldDictionary.getInstance().getFieldFromId(id);
			if (field != null && fields.stream().noneMatch(existing -> id.equals(existing.getId()))) fields.add(field);
		}
		return fields;
	}

	private static final String CCPM_COLUMNS = "ccpm.management.columns";
	private static final List<String> CCPM_INPUT_COLUMNS = List.of("Field.resourceNames", "Field.predecessors",
		"Field.remainingDuration", "Field.percentComplete", "Field.actualStart");

	private static List<String> savedCcpmColumns() {
		List<String> ids = new ArrayList<>(CriticalChainManagementFields.DEFAULT_TASK_FIELD_IDS);
		String saved = java.util.prefs.Preferences.userNodeForPackage(GanttView.class).get(CCPM_COLUMNS, "");
		for (String id : saved.split(",")) {
			if ((CCPM_INPUT_COLUMNS.contains(id) || CriticalChainManagementFields.OPTIONAL_FIELD_IDS.contains(id))
					&& !ids.contains(id)) ids.add(id);
		}
		return ids;
	}

	public boolean finishCcpmCellEdit() {
		return spreadSheet == null || !spreadSheet.isEditing() || spreadSheet.getCellEditor().stopCellEditing();
	}

	private void showCcpmColumns() {
		if (!ccpmManagement || spreadSheet == null) return;
		var options = new java.util.LinkedHashMap<String, String>();
		for (String id : CCPM_INPUT_COLUMNS) {
			Field field = FieldDictionary.getInstance().getFieldFromId(id);
			if (field != null) options.put(id, field.getName());
		}
		for (String id : CriticalChainManagementFields.OPTIONAL_FIELD_IDS) {
			Field field = FieldDictionary.getInstance().getFieldFromId(id);
			if (field != null) options.put(id, field.getName());
		}
		Set<String> present = spreadSheet.getFieldArray().stream().map(Field::getId).collect(java.util.stream.Collectors.toSet());
		JPopupMenu menu = new JPopupMenu();
		options.forEach((id, label) -> {
			JCheckBoxMenuItem item = new JCheckBoxMenuItem(label, present.contains(id));
			item.addActionListener(event -> {
				Set<String> selected = new LinkedHashSet<>(present);
				if (item.isSelected()) selected.add(id); else selected.remove(id);
				applyCcpmLayout(selected);
			});
			menu.add(item);
		});
		menu.show(ccpmManagementPanel, 0, ccpmManagementPanel.getHeight());
	}

	private void resetCcpmColumns() {
		if (!ccpmManagement) return;
		ccpmHintDismissed = false;
		applyCcpmLayout(new LinkedHashSet<>(CriticalChainManagementFields.DEFAULT_TASK_FIELD_IDS));
	}

	private void applyCcpmLayout(Set<String> selectedFields) {
		if (!finishCcpmCellEdit()) return;
		List<String> ordered = new ArrayList<>(CriticalChainManagementFields.DEFAULT_TASK_FIELD_IDS);
		for (String id : CriticalChainManagementFields.OPTIONAL_FIELD_IDS)
			if (selectedFields.contains(id) && !ordered.contains(id)) ordered.add(id);
		for (String id : selectedFields)
			if (!ordered.contains(id)) ordered.add(id);
		ccpmTaskLayout = createCcpmLayout(ordered);
		java.util.prefs.Preferences.userNodeForPackage(GanttView.class).put(CCPM_COLUMNS, String.join(",", ordered));
		List<Node> selected = selectedTaskNodes();
		spreadSheet.setFieldArrayWithWidths(ccpmTaskLayout);
		spreadSheet.restoreTaskRowSelection(selected);
	}

	private void setCcpmFilterMode(CcpmTaskFilterMode mode) {
		if (!ccpmManagement) return;
		if (!finishCcpmCellEdit()) {
			ccpmManagementPanel.setFilter(spreadSheet.getCcpmTaskFilterMode());
			return;
		}
		if (spreadSheet != null) {
			suppressCcpmSnapshotRefresh = true;
			try {
				spreadSheet.setCcpmTaskFilterMode(mode, mode == CcpmTaskFilterMode.ALL ? null : ccpmManagementSnapshot);
			} finally {
				suppressCcpmSnapshotRefresh = false;
			}
		}
	}

	private void completeSelectedTaskToday() {
		if (ccpmManagement && CcpmCompletion.today(spreadSheet)) refreshCcpmManagementSnapshot();
	}

	/** The management view's plan button compares above the sheet; the ribbon still opens the dialog. */
	private void openCcpmPlanDialog() {
		if (ccpmComparison != null && finishCcpmCellEdit()) ccpmComparison.preview();
	}

	private void selectComparedTask(com.microproject.model.task.Task task) {
		if (spreadSheet == null || spreadSheet.isEditing()) return;
		Node node = project.getTaskModel().search(task);
		if (node == null || node.getImpl() != task || spreadSheet.taskNodeToViewRow(node) < 0) return;
		spreadSheet.restoreTaskRowSelection(List.of(node));
		spreadSheet.scrollRectToVisible(spreadSheet.getCellRect(spreadSheet.taskNodeToViewRow(node), 0, true));
	}

	private void changeSelectedAssignment() {
		GraphicManager manager = documentFrame.getGraphicManager();
		if (manager != null) manager.getAction(MenuActionConstants.ACTION_ASSIGN_RESOURCES).actionPerformed(
			new ActionEvent(this, ActionEvent.ACTION_PERFORMED, MenuActionConstants.ACTION_ASSIGN_RESOURCES));
	}

	private void openCcpmHistory() {
		GraphicManager manager = documentFrame.getGraphicManager();
		if (manager != null) manager.getAction(MenuActionConstants.ACTION_CCPM_BUFFER_STATUS).actionPerformed(
			new ActionEvent(this, ActionEvent.ACTION_PERFORMED, MenuActionConstants.ACTION_CCPM_BUFFER_STATUS));
	}

	private void dismissCcpmHint() { ccpmHintDismissed = true; }

	private void refreshCcpmManagementSnapshot() {
		if (!SwingUtilities.isEventDispatchThread()) {
			queueCcpmManagementRefresh();
			return;
		}
		if (!ccpmManagement || project == null || ccpmManagementPanel == null) return;
		ccpmManagementSnapshot = CriticalChainManagementSnapshot.capture(project, new CriticalChainService());
		CriticalChainManagementSnapshot.publish(project, ccpmManagementSnapshot);
		if (CriticalChainManagementSnapshot.current(project) != ccpmManagementSnapshot) {
			queueCcpmManagementRefresh();
			return;
		}
		ccpmManagementPanel.setWritable(!project.isReadOnly());
		spreadSheet.repaint();
		ccpmManagementPanel.refreshSummary(ccpmManagementSnapshot);
		if (ccpmSelectionDetails != null) ccpmSelectionDetails.show(ccpmManagementSnapshot);
		CcpmTaskFilterMode mode = spreadSheet.getCcpmTaskFilterMode();
		if (mode != CcpmTaskFilterMode.ALL) {
			suppressCcpmSnapshotRefresh = true;
			try {
				spreadSheet.setCcpmTaskFilterMode(mode, ccpmManagementSnapshot);
			} finally {
				suppressCcpmSnapshotRefresh = false;
			}
		}
		if (!ccpmHintDismissed) ccpmManagementPanel.setHint(CcpmManagementPanel.label(
			ccpmManagementSnapshot.rows().isEmpty() ? "empty" : "hint"));
	}

	private void queueCcpmManagementRefresh() {
		if (suppressCcpmSnapshotRefresh || !ccpmManagement || ccpmRefreshPending) return;
		ccpmRefreshPending = true;
		SwingUtilities.invokeLater(() -> {
			ccpmRefreshPending = false;
			refreshCcpmManagementSnapshot();
			if (ccpmComparison != null) ccpmComparison.validateSource();
		});
	}
	public void setTracking(boolean tracking) {
		if (gantt != null) {
			if (this.tracking)
				trackingProgressLineEnabled = gantt.isLegacyProgressLineEnabled();
			else
				standardProgressLineEnabled = gantt.isLegacyProgressLineEnabled();
		}
		this.tracking = tracking;
		if (gantt != null) {
			gantt.setTrackingView(tracking);
		applyBarStyle(project.getGanttBarFormatOverrides().usesTracking(tracking));
			gantt.setProgressLineEnabled(tracking ? trackingProgressLineEnabled : standardProgressLineEnabled);
		}
		HelpUtil.addDocHelp(this,tracking ? "Tracking_Gantt_Chart":"Gantt_Chart");
	}

	private void cleanupContentViews() {
		SpreadsheetViewSupport.cleanup(spreadSheet);
		if (gantt != null) {
			gantt.cleanUp();
		}
	}

	/** Changes only the default height, so per-row and wrapped heights stay as they are. */
	private void applyRowHeight(int rowHeight) {
		if (synchronizingRowGeometry) {
			return;
		}
		synchronizingRowGeometry = true;
		try {
			if (spreadSheet != null) spreadSheet.setRowHeight(rowHeight);
			if (gantt != null) gantt.setRowHeight(rowHeight);
			if (leftScrollPane != null) {
				synchronizeGanttHeightWithSpreadsheet(leftScrollPane.getViewport().getViewSize());
			}
		} finally {
			synchronizingRowGeometry = false;
		}
	}

	private void installSpreadsheetViewportListener() {
		if (spreadsheetViewportListener == null && leftScrollPane != null) {
			spreadsheetViewportListener = new ChangeListener() {
				private Dimension oldSize;

				@Override
				public void stateChanged(ChangeEvent e) {
					if (synchronizingRowGeometry || leftScrollPane == null) {
						return;
					}
					requestDividerBoundsEnforcement();
					Dimension size = leftScrollPane.getViewport().getViewSize();
					if (oldSize != null && oldSize.height == size.height) {
						return;
					}
					oldSize = new Dimension(size);
					synchronizeGanttHeightWithSpreadsheet(size);
				}
			};
			leftScrollPane.getViewport().addChangeListener(spreadsheetViewportListener);
		}
	}

	private void removeSpreadsheetViewportListener() {
		if (spreadsheetViewportListener != null && leftScrollPane != null
				&& leftScrollPane.getViewport() != null) {
			leftScrollPane.getViewport().removeChangeListener(spreadsheetViewportListener);
		}
		spreadsheetViewportListener = null;
	}

	/**
	 * Keeps the Gantt chart's row highlight in sync with the task table
	 * selection: selecting tasks in the table highlights their complete
	 * calendar row in the chart (issue #179).
	 */
	private void installTaskSelectionController() {
		if (taskSelectionController == null && spreadSheet != null && gantt != null) {
			taskSelectionController = new TaskSelectionController(gantt, spreadSheet, selectionFollow);
			gantt.durationFeedback().bind(spreadSheet);
		}
	}

	private void removeTaskSelectionController() {
		if (taskSelectionController != null) {
			gantt.durationFeedback().unbind(spreadSheet);
			taskSelectionController.close();
			taskSelectionController = null;
		}
	}

	private void applySpreadsheetGridStyle() {
		TaskGanttSyncSupport.applySpreadsheetGridStyle(spreadSheet, gantt, spreadsheetGridVisible, getSpreadsheetGridLineColor());
	}

	private Color getSpreadsheetGridLineColor() {
		Integer configuredColor = documentFrame.getGraphicManager().getPreferences().getGridLineColor();
		if (configuredColor != null) return new Color(configuredColor.intValue());
		// Clear the user override before resolving the current theme palette.
		if (gantt != null) gantt.setGridLineColor(null);
		return TaskGanttSyncSupport.resolveGridLineColor(gantt);
	}

	private void synchronizeGanttHeightWithSpreadsheet(Dimension spreadsheetSize) {
		TaskGanttSyncSupport.synchronizeGanttHeightWithSpreadsheet(rightScrollPane, spreadsheetSize);
	}

}

