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

import static com.microproject.ui.view.graph.GestureState.*;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Shape;
import java.awt.geom.Rectangle2D;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.beans.PropertyChangeListener;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.logging.Logger;

import javax.swing.AbstractButton;
import javax.swing.JLayeredPane;
import javax.swing.JToolTip;
import javax.swing.JViewport;
import javax.swing.MenuSelectionManager;
import javax.swing.Popup;
import javax.swing.PopupFactory;
import javax.swing.SwingUtilities;
import com.microproject.i18n.Messages;
import com.microproject.timescale.TimeScale;
import com.microproject.undo.EditSupport;

import com.microproject.ui.view.graph.GestureState;
import com.microproject.ui.view.graph.GraphInteractor;
import com.microproject.ui.view.graph.GraphUI;
import com.microproject.ui.view.graph.GraphZone;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.view.model.cache.GraphicDependency;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.ProjectionRowKey;
import com.microproject.ui.view.spreadsheet.command.TaskCommandGateway;
import com.microproject.ui.view.spreadsheet.command.TaskCommandResult;
import com.microproject.ui.view.spreadsheet.command.TaskScheduleEditIntent;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.ui.view.views.GanttView;
import com.microproject.association.InvalidAssociationException;
import com.microproject.schedule.IdentifiedIntervalConsumer;
import com.microproject.schedule.IntervalDragConstraintPolicy;
import com.microproject.schedule.IntervalDragRequest;
import com.microproject.schedule.IntervalIdentity;
import com.microproject.model.dependency.HasDependencies;
import com.microproject.schedule.ConstraintType;
import com.microproject.schedule.Schedule;
import com.microproject.schedule.ScheduleInterval;
import com.microproject.schedule.ScheduleService;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectTaskSnapshot;
import com.microproject.model.task.Task;
import com.microproject.undo.ScheduleEdit;
import com.microproject.util.Alert;
import com.microproject.util.ClassUtils;
import com.microproject.util.DateTime;

/**
 *
 */
public class GanttInteractor extends GraphInteractor{
	private static final Logger LOGGER = Logger.getLogger(GanttInteractor.class.getName());
	private boolean calendarRangeSelecting;
	private GraphicNode lastCalendarRangeNode;
	private static final long serialVersionUID = -555882007216388246L;
	private static final int HORIZONTAL_PAN_SPEED_MULTIPLIER = 2;

	/** Immutable snapshot used while committing a bar-to-bar dependency drag. */
	private record DependencyLinkEndpoints(GraphicNode sourceNode, GraphicNode destinationNode) { }

	protected Consumer<String> modeListener;

	public void setModeListener(Consumer<String> modeListener) {
		this.modeListener = modeListener;
	}

	protected void notifyMode() {
		notifyMode(modeText(state));
	}

	protected void notifyMode(String modeKey) {
		if (modeListener != null)
			modeListener.accept(modeKey);
	}

	private static String modeText(GestureState state) {
		switch (state) {
		case BAR_MOVE_START:
		case BAR_MOVE_END:
			return "StatusBar.Resizing";
		case PROGRESS_BAR_MOVE:
			return "StatusBar.UpdatingProgress";
		case SPLIT:
			return "StatusBar.Splitting";
		case BAR_MOVE:
			return "StatusBar.Dragging";
		case LINK_CREATION:
		case LINK_SELECTION:
			return "StatusBar.Linking";
		default:
			return "StatusBar.Ready";
		}
	}

	protected ScheduleInterval selectedInterval;
	protected IntervalIdentity selectedIntervalIdentity;
	/** False once the pointer is known to target an interval other than the first (or none). */
	protected boolean selectedIntervalIsFirst = true;
	protected double t;
	/** Fallback when the platform reports no drag threshold. */
	private static final int DEFAULT_DRAG_THRESHOLD_PX = 4;
	/**
	 * Date under the pointer when a bar drag started. Pixel positions are not stable
	 * during a drag (auto-scroll can move the converter origin), so every delta is
	 * measured in dates.
	 */
	private double dragStartTime = Double.NaN;
	private int barPressScreenX;
	private boolean horizontalBarDrag;
	private Popup dragFeedbackPopup;
	private String dragFeedbackText;
	private boolean panning;
	private Point panStartScreenPoint;
	private Point panStartViewPosition;
	private Point pendingPanScreenPoint;
	private boolean panUpdateScheduled;
	/**
	 *
	 */
	public GanttInteractor(GraphUI ui) {
		super(ui);
		popup=new GanttPopupMenu(this);
	}


    private class NodeSelectionIntervalConsumer implements IdentifiedIntervalConsumer{
    	private boolean consumed=false;
    	private GraphicNode node;
    	private double deltaResize0;
    	private double deltaResize1;
    	private double deltaOutside;
		private double completedDeltaT0;
		private double completedDeltaT1;
    	private ScheduleInterval completedInterval;
		private double t;
		private CoordinatesConverter coord;


    	public NodeSelectionIntervalConsumer init(double x,GraphicNode node){
    		this.t=getCoord().toTime(x);
    		consumed=false;
    		selectedInterval=null;
    		completedInterval=null;
			selectedIntervalIdentity=null;
			selectedIntervalIsFirst=true;
    		coord=getCoord();
    		completedDeltaT0=coord.toDuration(config.getSelectionProgress0());
    		completedDeltaT1=coord.toDuration(config.getSelectionProgress1());
    		deltaResize0=coord.toDuration(config.getSelectionResize0());
    		deltaResize1=coord.toDuration(config.getSelectionResize1());
    		deltaOutside=coord.toDuration(config.getSelectionSquare());
    		this.node=node;
    		return this;
    	}
		public void consumeInterval(ScheduleInterval interval, IntervalIdentity identity){
    		if (consumed) return; //Consumer need to consume all the intervals
    		if (ClassUtils.isObjectReadOnly(((GraphicNode)selected).getNode().getImpl())) // pre
    			return;
			if (coord!=null){
				long completedT=((GraphicNode)selected).getCompleted();
	    		if (completedT>=interval.getStart()&&completedT<=interval.getEnd()){
	    			completedInterval=new ScheduleInterval(interval.getStart(),completedT);
	    			if (interval.getEnd()>interval.getStart()) completedInterval=coord.adaptSmallBarTimeInterval(completedInterval,node,config);
	    		}
				interval=coord.adaptSmallBarTimeInterval(interval, node,config);

			}
		GestureState candidate;
    		if (isMilestoneInterval(interval)) {
    			// Milestones have no resizable body. Treat the diamond as a movable point.
				candidate=BAR_MOVE;
			}else if (completedInterval!=null&&t>=completedInterval.getEnd()-completedDeltaT0
					&&t<=completedInterval.getEnd()+completedDeltaT1&&selectedZone!=null
					&&selectedZone.getZoneId()==GanttUI.PROGRESS_BAR_ZONE_ID){
				// Progress handles sit exactly at the completed interval boundary. Resolve
				// their hit target before resize-edge tolerance, which can otherwise win
				// when pixel-to-time conversion puts the pointer a fraction past the bar.
				candidate=PROGRESS_BAR_MOVE;
			}else if (t<interval.getStart()&&t>=interval.getStart()-deltaOutside){
				candidate=BAR_MOVE_START;
			}else if (t>interval.getEnd()&&t<=interval.getEnd()+deltaOutside){
				candidate=BAR_MOVE_END;
			}else if (t<interval.getStart()||t>interval.getEnd()){
				selectedIntervalIsFirst=false;
				return;
			}else if (t<=interval.getStart()+deltaResize0){
				candidate=BAR_MOVE_START;
			}else if (t>=interval.getEnd()-deltaResize1){
				candidate=BAR_MOVE_END;
		} else candidate=BAR_MOVE;
			// The hit test only proposes a gesture; the permission policy decides.
			if (isGesturePermitted(candidate)) state=candidate;
    		selectedInterval=interval;
			selectedIntervalIdentity=identity;
			selectedIntervalIsFirst=identity.isFirst();
			consumed=true;
     	}
    }
    private static final GanttBarIntervalGenerator INTERVAL_GENERATOR=new GanttBarIntervalGenerator();
    private NodeSelectionIntervalConsumer nodeSelectionIntervalConsumer=new NodeSelectionIntervalConsumer();

	public void mousePressed(MouseEvent e) {
		if (SwingUtilities.isLeftMouseButton(e)) {
			barPressScreenX = e.getXOnScreen();
			horizontalBarDrag = false;
		}
    	if (isReadOnly()) {
			// Read-only applies to bar editing, not to inspecting a task.  Keep
			// Task Information available for imported/read-only projects.
			if (SwingUtilities.isLeftMouseButton(e)) {
				select(e.getX(), e.getY());
				notifyBarSelection(e);
				if (e.getClickCount() == 2)
				openTaskInformationAt(e.getX(), e.getY());
			}
    		super.mousePressed(e);
    		return;
    	}
    	getGraph().requestFocusInWindow();
		if (SwingUtilities.isRightMouseButton(e) || e.isPopupTrigger()) {
			// The context menu ends Split mode. Where the menu opens on press, it takes
			// the release, so the mode cannot wait for mouseReleased.
			cancelSplitMode();
			select(e.getX(), e.getY());
			notifyBarSelection(e);
			super.mousePressed(e);
			return;
		}
		if (!SwingUtilities.isLeftMouseButton(e)) {
    		super.mousePressed(e);
    		return;
    	}

		select(e.getX(), e.getY());
		if (state == SPLIT && !(selected instanceof GraphicNode)) {
			// A click that misses every task bar ends Split mode without splitting,
			// then is handled as an ordinary chart click (row selection or pan).
			cancelSplitMode();
			select(e.getX(), e.getY());
		}
		notifyBarSelection(e);
		if (selected instanceof GraphicDependency dependency) {
			// Dependency inspection is a Gantt double-click action. Clear the
			// generic link action state before release can dispatch it.
			state = NOTHING_SELECTED;
			if (e.getClickCount() == 2) {
				showDependencyPropertiesDialog(dependency);
			}
			return;
		}
		if (selected == null) {
			// MSP selects the task row when the user clicks the calendar portion
			// of that row, even when no task bar occupies that particular pixel.
			// Do not pass this through GraphInteractor: its drag path treats a
			// selected node as a bar-edit gesture.
			GraphicNode calendarNode = getTaskRowAt(e.getY());
			if (calendarNode != null) {
				// A drag in calendar whitespace selects visible task rows.  It deliberately
				// reuses the chart-to-table BarClick contract rather than entering the
				// bar-edit drag path, so it cannot alter dates or dependencies.
				calendarRangeSelecting = !isToggleModifier(e) && !e.isShiftDown();
				lastCalendarRangeNode = calendarNode;
				notifyMode("StatusBar.Ready");
				return;
			}
			startPan(e);
    		notifyMode("StatusBar.Panning");
    		return;
    	}
		// The Gantt component begins its drag interaction from mousePressed and
		// can consume the following click notification.  Handle a double-click
		// here, after hit-testing has selected the bar, rather than relying on
		// mouseClicked() which is not reliably delivered for this component.
		if (e.getClickCount() == 2) {
			openTaskInformationAt(e.getX(), e.getY());
			return;
		}
     dragStartTime = Double.NaN;
     super.mousePressed(e);
     dragStartTime = isMove() && getCoord() != null ? getCoord().toTime(x0) : Double.NaN;
     notifyMode();
    }

    public void mouseDragged(MouseEvent e) {
		if (calendarRangeSelecting) {
			GraphicNode calendarNode = getTaskRowAt(e.getY());
			if (calendarNode != null && calendarNode != lastCalendarRangeNode) {
				if (getGraph() instanceof Gantt gantt && gantt.getCache() != null) {
					var projection = gantt.getCache().getVisibleNodes().getProjectionIndex();
					int row = ((GanttUI) ui).getRowAt(e.getY());
					var key = row < projection.size() ? projection.keyAt(row) : null;
					gantt.notifyBarSelection(new Gantt.BarClick(calendarNode, key, false, true));
				}
				lastCalendarRangeNode = calendarNode;
			}
			e.consume();
			return;
		}
    	if (panning) {
    		updatePan(e);
    		e.consume();
    		return;
    	}
		if (SwingUtilities.isLeftMouseButton(e) && !horizontalBarDrag && isPotentialBarLink()
			&& Math.abs((long) e.getXOnScreen() - barPressScreenX) >= dragThresholdPixels()) {
			horizontalBarDrag = true;
			// Vertical-only events may have throttled scrolling. The first
			// genuine horizontal move should take effect at the edge immediately.
			resetDragAutoScrollThrottle();
		}
     super.mouseDragged(e);
     updateDragFeedback(e);
    }

	@Override
	protected boolean allowsHorizontalDragAutoScroll() {
		// Anchor the time axis during a near-edge vertical link gesture. Scrolling
		// changes local x by itself; only motion of the native pointer sets intent.
		return horizontalBarDrag || !isPotentialBarLink();
	}

	private boolean isPotentialBarLink() {
		return (state.isBarEdit() || state == LINK_CREATION) && selected instanceof GraphicNode node
			&& node.isLinkable() && node.getNode().getImpl() instanceof HasDependencies;
	}

    public void mouseReleased(MouseEvent e) {
		if (e.isPopupTrigger() || wasPopupTriggeredOnPress()) {
			if (calendarRangeSelecting) {
				calendarRangeSelecting = false;
				lastCalendarRangeNode = null;
			}
			if (panning) stopPan();
			super.mouseReleased(e);
			state = NOTHING_SELECTED;
			reset();
			// The context menu ends any pending mode (including Split), so the
			// chart cursor must follow the state now rather than on the next move.
			selectCursor();
			notifyMode("StatusBar.Ready");
			return;
		}
		if (calendarRangeSelecting) {
			calendarRangeSelecting = false;
			lastCalendarRangeNode = null;
			getGraph().requestFocusInWindow();
			notifyMode("StatusBar.Ready");
			e.consume();
			return;
		}
    	if (panning) {
    		stopPan();
    		notifyMode("StatusBar.Ready");
    		e.consume();
    		return;
    	}
    	getGraph().requestFocusInWindow();
    	hideDragFeedback();
    	super.mouseReleased(e);
		if (!isSplitMode()) removeSplitModeListeners();
    	dragStartTime = Double.NaN;
    	notifyMode("StatusBar.Ready");
    }

	@Override
	public void dispose() {
		hideDragFeedback();
		removeSplitModeListeners();
		super.dispose();
	}

    public void mouseClicked(MouseEvent e) {
		// Double-click handling is deliberately in mousePressed(); see above.
    }

    protected void computeNodeSelection(double x,double y){
		//would have prefered an iterator
    	GraphicNode node=(GraphicNode)selected;
		INTERVAL_GENERATOR.consumeIdentifiedIntervals(node, nodeSelectionIntervalConsumer.init(x,node));
    }


	protected Shape getBarShadowBounds(double x,double y){
		if (!(selected instanceof GraphicNode node)) {
			return null;
		}
		double startX = dragStartX();
		return new GanttSelectionGeometrySupport(node, getCoord(), (GanttUI)ui, config, startX, snappedShadowX(startX, x), state,
				selectedIntervalIsFirst, selectedInterval).createBarShadowBounds();
    }
	protected Rectangle2D getLinkSelectionShadowBounds(GraphicNode node){
		return new GanttSelectionGeometrySupport(node, getCoord(), (GanttUI)ui, config, x0, x0, state, selectedIntervalIsFirst, selectedInterval)
				.createLinkSelectionShadowBounds();
	}


    public CoordinatesConverter getCoord(){
    	return ((GanttUI)ui).getCoord();
    }

	protected void setLinkOrigin(){
    	GraphicNode node=(GraphicNode)selected;
		GanttSelectionGeometrySupport geometry = new GanttSelectionGeometrySupport(node, getCoord(), (GanttUI)ui, config, x0, x0, state, selectedIntervalIsFirst, selectedInterval);
		x0link = geometry.getLinkOriginX();
		y0link = geometry.getLinkOriginY();

    }

    protected boolean allowLinkSelectionToMove(){
		return beforeLinkState.isBarEdit();
    }

    protected boolean switchOnLinkCreation(double x, double y){
	    if (!state.canSwitchToLinkCreation()) return false;
		GraphicNode node=(GraphicNode)selected;
		Object impl = node.getNode().getImpl();
		return impl instanceof HasDependencies &&
				((GanttUI) ui).getRowAt(y) != getGraph().getCache().getVisibleNodes()
						.getProjectionIndex().rowForNode(node) ;
    }

    public Cursor selectCursor(){
    	Cursor cursor=null;
    	switch (state) {
		case BAR_MOVE_START:
			cursor=new Cursor(Cursor.W_RESIZE_CURSOR);
			break;
		case BAR_MOVE_END:
			cursor=new Cursor(Cursor.E_RESIZE_CURSOR);
			break;
		case PROGRESS_BAR_MOVE:
			cursor=getProgressCursor();
			break;
		case SPLIT:
			cursor=getSplitCursor();
			break;
		}
    	if (cursor==null) super.selectCursor();
    	else getGraph().setCursor(cursor);
    	return cursor;
    }

    public boolean executeAction(double x,double y){
		if (state == SPLIT)
			LOGGER.info(() -> "Gantt split point dispatched: selected=" + selected + " x=" + x + " x0=" + x0
				+ " interval=" + selectedInterval);
		if (selected==null || !hasMeaningfulAction(state == LINK_CREATION, dragStartX(), x)) return false;
		if (state.isScheduleEdit()){
    		if (!(selected instanceof GraphicNode)) return false;
    		sourceNode=(GraphicNode)selected;
    	}
	EditSupport undoSupport = getEditSupport();
		boolean actionPerformed;
		switch (state) {
		case BAR_MOVE:
		case BAR_MOVE_START:
		case BAR_MOVE_END:
		case PROGRESS_BAR_MOVE:
		case SPLIT:
			RibbonCommandResult scheduleOutcome = executeScheduleEdit(x, undoSupport);
			return refreshUndoState(scheduleOutcome != null
				&& scheduleOutcome.status() == RibbonCommandResult.Status.CHANGED);
		case LINK_CREATION:
			actionPerformed = createDependencyLink();
			break;
		case LINK_SELECTION:
			showDependencyPropertiesDialog((GraphicDependency)selected);
			return true;
		default:
			return false;
		}
		// Every mutating Gantt gesture goes through this one gate.  This prevents
		// new gesture types from silently omitting the root-pane Ctrl+Z refresh.
		return refreshUndoState(actionPerformed);
    }

	private RibbonCommandResult executeScheduleEdit(double x, EditSupport undoSupport) {
		if (sourceNode == null || selectedInterval == null || !(getGraph() instanceof Gantt gantt)
				|| gantt.getCache() == null || !(sourceNode.getNode().getImpl() instanceof Task task))
			return null;
		var projection = gantt.getCache().getVisibleNodes().getProjectionIndex();
		int row = projection.rowForNode(sourceNode);
		if (row < 0 || !(projection.keyAt(row) instanceof ProjectionRowKey.TaskRow taskRow))
			return null;
		TaskScheduleEditIntent.Operation operation;
		Schedule schedule = getSourceSchedule();
		long requestedStart = selectedInterval.getStart();
		long requestedEnd = selectedInterval.getEnd();
		long requestedValue = 0L;
		switch (state) {
		case BAR_MOVE:
			operation = TaskScheduleEditIntent.Operation.MOVE;
			break;
		case BAR_MOVE_START:
			operation = TaskScheduleEditIntent.Operation.RESIZE_START;
			break;
		case BAR_MOVE_END:
			operation = TaskScheduleEditIntent.Operation.RESIZE_END;
			break;
		case PROGRESS_BAR_MOVE:
			operation = TaskScheduleEditIntent.Operation.PROGRESS;
			requestedValue = (long)getCoord().toTime(x);
			break;
		case SPLIT:
			operation = TaskScheduleEditIntent.Operation.SPLIT;
			requestedStart = (long)getCoord().toTime(dragStartX());
			requestedEnd = (long)getCoord().toTime(x);
			requestedValue = (long)getCoord().toTime(x);
			break;
		default:
			return null;
		}
		if (operation == TaskScheduleEditIntent.Operation.MOVE || operation == TaskScheduleEditIntent.Operation.RESIZE_START
				|| operation == TaskScheduleEditIntent.Operation.RESIZE_END) {
			// The rendered first interval can be normalized to working time and
			// differ from the task's persisted start. A finish-only resize anchors
			// to the schedule start or it silently shifts the task start.
			long[] requested = requestedInterval(x, schedule.getStart());
			requestedStart = requested[0];
			requestedEnd = requested[1];
		}
		TaskScheduleEditIntent intent = new TaskScheduleEditIntent(taskRow, projection.topologyRevision(), operation,
			schedule.getStart(), schedule.getEnd(), schedule.getCompletedThrough(), selectedInterval.getStart(),
			selectedInterval.getEnd(), task.getConstraintType(), task.getConstraintDate(), requestedStart,
			requestedEnd, requestedValue);
		IntervalDragRequest dragRequest = intervalDragRequest(operation, selectedIntervalIdentity);
		long committedRequestedValue = requestedValue;
		Schedule committedSchedule = schedule;
		TaskCommandResult result = TaskCommandGateway.executeScheduleEdit(gantt.getCache(), intent, gantt, () -> {
			switch (operation) {
			case MOVE, RESIZE_START, RESIZE_END:
				return dragRequest != null
					&& applyIntervalDrag(intent.requestedStart(), intent.requestedEnd(), dragRequest, undoSupport);
			case PROGRESS:
				return applyProgressDrag(committedRequestedValue, undoSupport);
			case SPLIT:
				return ScheduleService.getInstance().split(this, committedSchedule, intent.requestedStart(),
					intent.requestedEnd(), undoSupport);
			default:
				return false;
			}
		});
		if (operation == TaskScheduleEditIntent.Operation.SPLIT)
			LOGGER.info(() -> "Gantt split command result: " + result.status() + " reason=" + result.reason());
		long taskId = intent.task().taskKey().taskUniqueId();
		RibbonCommandResult.Status status = switch (result.status()) {
		case CHANGED -> RibbonCommandResult.Status.CHANGED;
		case NO_CHANGE -> RibbonCommandResult.Status.NO_CHANGE;
		default -> RibbonCommandResult.Status.REJECTED;
		};
		String commandId = "gantt.schedule." + operation.name().toLowerCase(java.util.Locale.ROOT);
		RibbonCommandResult outcome = new RibbonCommandResult(commandId, status, result.reason(),
			java.util.List.of(taskId), status == RibbonCommandResult.Status.CHANGED
				? java.util.List.of(taskId) : java.util.List.of(), "");
		GraphicManager graphicManager = GraphicManager.getInstance(getGraph());
		return graphicManager == null ? outcome : graphicManager.recordUserCommandOutcome(outcome);
	}

	/** Pixels the pointer must travel before a press becomes a drag edit (platform threshold). */
	static int dragThresholdPixels() {
		try {
			int threshold = java.awt.dnd.DragSource.getDragThreshold();
			return threshold > 0 ? threshold : DEFAULT_DRAG_THRESHOLD_PX;
		} catch (RuntimeException | LinkageError unavailable) {
			return DEFAULT_DRAG_THRESHOLD_PX;
		}
	}

	/**
	 * Rounds {@code requested} to the minor timescale unit, measured from
	 * {@code original}: sub-day units (hours, minutes) round the delta to the nearest
	 * whole unit; day-or-longer units round it to the nearest whole calendar day. Working
	 * on the delta keeps the time of day of the bar, as Microsoft Project does when a bar
	 * is moved in whole days. Deterministic and independent of the screen.
	 */
	static long snapToMinorUnit(long original, long requested, int calendarField, int number) {
		int count = Math.max(1, number);
		long unitMillis;
		switch (calendarField) {
		case java.util.Calendar.HOUR:
		case java.util.Calendar.HOUR_OF_DAY:
			unitMillis = 3_600_000L * count;
			break;
		case java.util.Calendar.MINUTE:
			unitMillis = 60_000L * count;
			break;
		case java.util.Calendar.SECOND:
			unitMillis = 1_000L * count;
			break;
		case java.util.Calendar.MILLISECOND:
			unitMillis = count;
			break;
		default:
			long days = Math.round((requested - original) / 86_400_000d);
			var calendar = DateTime.calendarInstance();
			calendar.setTimeInMillis(original);
			calendar.add(java.util.Calendar.DAY_OF_MONTH, (int) days);
			return calendar.getTimeInMillis();
		}
		return original + Math.round((requested - original) / (double) unitMillis) * unitMillis;
	}

	private static long snapToScale(long original, long requested, TimeScale scale) {
		return scale == null ? requested
				: snapToMinorUnit(original, requested, scale.getCalendarField1(), scale.getNumber1());
	}

	/** Start x of the current drag in today's coordinates (the origin may have moved since the press). */
	private double dragStartX() {
		return Double.isNaN(dragStartTime) || getCoord() == null ? x0 : getCoord().toX(dragStartTime);
	}

	/** Starts a bar drag at pixel {@code x}, remembering the date under it. */
	void beginDragAt(double x) {
		x0 = x;
		dragStartTime = getCoord().toTime(x);
	}

	/** Date delta (ms) the pointer at {@code x} indicates since the drag started, before snapping. */
	long dragDeltaMillis(double x) {
		return rawDragDelta(x);
	}

	private long rawDragDelta(double x) {
		if (Double.isNaN(dragStartTime))
			return (long) getCoord().toDuration(x - x0);
		return (long) (getCoord().toTime(x) - dragStartTime);
	}

	/** Snapped {start, end} a move/resize drag to {@code x} would request. */
	private long[] requestedInterval(double x, long scheduleStart) {
		TimeScale scale = getCoord().getTimescaleManager().getScale();
		long start = selectedInterval.getStart();
		long end = selectedInterval.getEnd();
		long raw = rawDragDelta(x);
		switch (state) {
		case BAR_MOVE:
			long movedStart = snapToScale(start, start + raw, scale);
			return new long[] { movedStart, end + (movedStart - start) };
		case BAR_MOVE_START:
			return new long[] { snapToScale(start, start + raw, scale), end };
		case BAR_MOVE_END:
			return new long[] { scheduleStart, snapToScale(end, end + raw, scale) };
		default:
			return new long[] { start, end };
		}
	}

	/** Pointer x equivalent to the snapped drag, so the shadow shows where the bar will land. */
	private double snappedShadowX(double startX, double x) {
		if (!state.isBarEdit() || selectedInterval == null || getCoord() == null || !(sourceOrSelected() instanceof Schedule schedule))
			return x;
		long[] requested = requestedInterval(x, schedule.getStart());
		long delta = state == BAR_MOVE_END ? requested[1] - selectedInterval.getEnd()
				: requested[0] - selectedInterval.getStart();
		return startX + getCoord().toW(delta);
	}

	private Object sourceOrSelected() {
		return selected instanceof GraphicNode node ? node.getNode().getImpl() : null;
	}

	private void updateDragFeedback(MouseEvent e) {
		if (!state.isBarEdit() || selectedInterval == null || Double.isNaN(dragStartTime) || getCoord() == null
				|| !(sourceOrSelected() instanceof Schedule schedule)
				|| Math.abs(e.getX() - dragStartX()) < dragThresholdPixels()) {
			return;
		}
		long[] requested = requestedInterval(e.getX(), schedule.getStart());
		String text = formatDragFeedback(requested[0], requested[1]);
		if (text.equals(dragFeedbackText))
			return;
		hideDragFeedback();
		dragFeedbackText = text;
		if (GraphicsEnvironment.isHeadless() || !getGraph().isShowing())
			return;
		try {
			JToolTip tip = getGraph().createToolTip();
			tip.setTipText(text);
			Point screen = new Point(e.getX() + 16, e.getY() + 24);
			SwingUtilities.convertPointToScreen(screen, getGraph());
			dragFeedbackPopup = PopupFactory.getSharedInstance().getPopup(getGraph(), tip, screen.x, screen.y);
			dragFeedbackPopup.show();
		} catch (RuntimeException unavailable) {
			dragFeedbackPopup = null;
		}
	}

	private void hideDragFeedback() {
		if (dragFeedbackPopup != null) {
			dragFeedbackPopup.hide();
			dragFeedbackPopup = null;
		}
		dragFeedbackText = null;
	}

	/** "Start: ... Finish: ..." text shown while moving or resizing a bar. */
	static String formatDragFeedback(long start, long end) {
		java.text.DateFormat format = DateTime.utcDateFormatInstance();
		return Messages.getString("Field.start") + ": " + format.format(new java.util.Date(start)) + "   "
				+ Messages.getString("Field.finish") + ": " + format.format(new java.util.Date(end));
	}

	static boolean hasMeaningfulDrag(boolean linkCreation, double startX, double endX) {
		// Link creation can be a vertical drag between bars on the same date.
		return hasMeaningfulAction(linkCreation, startX, endX);
	}

	static boolean hasMeaningfulAction(boolean linkCreation, double startX, double endX) {
		// A press that barely moves is a click (selection only), never a date edit.
		return linkCreation || Math.abs(endX - startX) >= dragThresholdPixels();
	}

	private boolean createDependencyLink() {
		DependencyLinkEndpoints endpoints = resolveDependencyLinkEndpoints();
		if (endpoints == null) {
			recordDependencyLinkOutcome(new TaskCommandResult(TaskCommandResult.Status.INVALID_INTENT,
				"dependency-endpoint-unavailable"), null);
			return false;
		}
		try {
			// MS Project creates a Finish-to-Start link with zero lag when users drag between bars.
			TaskCommandResult result = TaskCommandGateway.createDependency(getGraph().getModel().getCache(), endpoints.sourceNode(),
				endpoints.destinationNode(), this, getGraph());
			recordDependencyLinkOutcome(result, endpoints);
			return result.status() == TaskCommandResult.Status.CHANGED
				|| result.status() == TaskCommandResult.Status.NO_CHANGE;
		} catch (InvalidAssociationException e) {
			recordDependencyLinkOutcome(new TaskCommandResult(TaskCommandResult.Status.REJECTED, e.getMessage()), endpoints);
			Alert.error(e.getMessage());
			return false;
		}
	}

	private void recordDependencyLinkOutcome(TaskCommandResult result, DependencyLinkEndpoints endpoints) {
		List<Long> endpointTaskIds = endpoints == null ? List.of() : List.of(
			((Task) endpoints.sourceNode().getNode().getImpl()).getUniqueId(),
			((Task) endpoints.destinationNode().getNode().getImpl()).getUniqueId());
		RibbonCommandResult.Status status = switch (result.status()) {
		case CHANGED -> RibbonCommandResult.Status.CHANGED;
		case NO_CHANGE -> RibbonCommandResult.Status.NO_CHANGE;
		default -> RibbonCommandResult.Status.REJECTED;
		};
		RibbonCommandResult outcome = new RibbonCommandResult("gantt.dependency.create", status, result.reason(),
			endpointTaskIds, status == RibbonCommandResult.Status.CHANGED ? endpointTaskIds : List.of(), "");
		GraphicManager graphicManager = GraphicManager.getInstance(getGraph());
		if (graphicManager != null)
			graphicManager.recordUserCommandOutcome(outcome);
	}

	/**
	 * Resolves and validates both ends once, before collaboration locks or model
	 * mutation. This keeps the drag commit from locking an invalid target and
	 * gives the command one canonical endpoint snapshot.
	 */
	private DependencyLinkEndpoints resolveDependencyLinkEndpoints() {
		if (sourceNode == null || destinationNode == null || sourceNode == destinationNode
				|| !sourceNode.isLinkable() || !destinationNode.isLinkable()
				|| sourceNode.getNode() == null || destinationNode.getNode() == null) {
			return null;
		}
		Object sourceImpl = sourceNode.getNode().getImpl();
		Object destinationImpl = destinationNode.getNode().getImpl();
		if (!(sourceImpl instanceof HasDependencies source)
				|| !(destinationImpl instanceof HasDependencies destination)) {
			return null;
		}
		return new DependencyLinkEndpoints(sourceNode, destinationNode);
	}

	/** The typed request for a bar gesture, or null when the operation is not an interval drag or no interval was hit. */
	static IntervalDragRequest intervalDragRequest(TaskScheduleEditIntent.Operation operation,
			IntervalIdentity identity) {
		if (identity == null)
			return null;
		return switch (operation) {
		case MOVE -> IntervalDragRequest.move(identity);
		case RESIZE_START -> IntervalDragRequest.resize(IntervalDragRequest.Operation.RESIZE_START, identity);
		case RESIZE_END -> IntervalDragRequest.resize(IntervalDragRequest.Operation.RESIZE_END, identity);
		default -> null;
		};
	}

	/**
	 * Applies a bar drag in stages: reject no-op drags, decide the constraint the drag pins (the policy
	 * lives in core), then either apply the plain move or the move together with that constraint.
	 */
	private boolean applyIntervalDrag(long start, long end, IntervalDragRequest request, EditSupport undoSupport) {
		if (!state.isBarEdit())
			return false;
		if (!changesIntervalAtHourPrecision(selectedInterval, start, end)) {
			// Do not turn a sub-hour, visually ineffective drag into a constraint
			// edit.  The old ordering changed SNET/FNLT before ScheduleService
			// rejected the rounded no-op interval.
			return false;
		}
		Task task = getSourceTask();
		ConstraintType.Kind pinnedConstraint = sourceNode == null || task == null ? null
			: IntervalDragConstraintPolicy.constraintFor(request).orElse(null);
		if (pinnedConstraint == null)
			return applyPlainIntervalDrag(start, end, request, undoSupport);
		return applyIntervalDragWithConstraint(task, pinnedConstraint, start, end, request, undoSupport);
	}

	/** A drag that leaves the task constraint alone: the move itself registers the undo edit. */
	private boolean applyPlainIntervalDrag(long start, long end, IntervalDragRequest request, EditSupport undoSupport) {
		Schedule schedule = getSourceSchedule();
		Task task = getSourceTask();
		long originalScheduleStart = schedule.getStart();
		long originalScheduleEnd = schedule.getEnd();
		long originalTaskStart = task == null ? 0L : task.getStart();
		long originalTaskEnd = task == null ? 0L : task.getEnd();
		boolean scheduleChanged = ScheduleService.getInstance().setInterval(this, schedule, start, end, selectedInterval,
			undoSupport, request);
		if (!scheduleChanged)
			scheduleChanged = didScheduleChange(schedule, task, originalScheduleStart, originalScheduleEnd, originalTaskStart, originalTaskEnd);
		return scheduleChanged;
	}

	/**
	 * A drag that pins {@code targetConstraintType} on the task. Stages: prepare (snapshot the project and
	 * set the requested constraint), apply (move the interval), commit (pin the final start, recalculate,
	 * register one exact undo edit) or roll back when the move changes nothing or throws.
	 */
	private boolean applyIntervalDragWithConstraint(Task task, ConstraintType.Kind targetConstraintType, long start,
			long end, IntervalDragRequest request, EditSupport undoSupport) {
		Schedule schedule = getSourceSchedule();
		long originalScheduleStart = schedule.getStart();
		long originalScheduleEnd = schedule.getEnd();
		long originalTaskStart = task.getStart();
		long originalTaskEnd = task.getEnd();
		int originalConstraintTypeCode = task.getConstraintType();
		ConstraintType.Kind originalConstraintType = task.getConstraintTypeKind();
		long originalConstraintDate = task.getConstraintDate();
		Project project = task.getProject();
		ProjectTaskSnapshot beforeProjectState = project == null ? null : ProjectTaskSnapshot.captureWithScheduling(project);
		Map<Task, Integer> beforeCalculationStates = ProjectTaskSnapshot.captureCalculationStates(project);
		long requestedConstraintDate = getRequestedConstraintDate(start, end);
		boolean preparedConstraint = false;
		boolean scheduleChanged = false;
		try {
			preparedConstraint = prepareConstraintForIntervalUpdate(task, targetConstraintType, requestedConstraintDate, originalConstraintType, originalConstraintDate);
			scheduleChanged = ScheduleService.getInstance().setInterval(this, schedule, start, end, selectedInterval,
				null, request);
			if (!scheduleChanged)
				scheduleChanged = didScheduleChange(schedule, task, originalScheduleStart, originalScheduleEnd, originalTaskStart, originalTaskEnd);
			if (scheduleChanged) {
				long resolvedDate = getConstraintDateForDrag(task);
				boolean resolvedConstraint = task.getConstraintTypeKind() == targetConstraintType
					&& task.getConstraintDate() == resolvedDate;
				// A NormalTask interval is now calculated by the core command while the requested
				// constraint is in place. If its resolved start is already the authored date, a
				// second identical project pass and notification would be redundant. When a link
				// forces a different start, keep the existing policy: pin that resolved date and
				// calculate again, before TaskCommandGateway publishes the outer transaction.
				if (!resolvedConstraint || !(schedule instanceof com.microproject.model.task.NormalTask && schedule == task)) {
					applyConstraintAfterDrag(task, targetConstraintType, resolvedDate);
					if (project != null) project.recalculate();
				}
				if (project != null && undoSupport != null)
					ScheduleEdit.postExactProjectSnapshotEdit(project, beforeProjectState, beforeCalculationStates,
						ProjectTaskSnapshot.captureCalculationStates(project), this);
			} else if (preparedConstraint) {
				task.setScheduleConstraint(originalConstraintTypeCode, originalConstraintDate);
			}
		} catch (RuntimeException | Error failure) {
			if (beforeProjectState != null) {
				try {
					beforeProjectState.restoreExact(project, this);
					if (!beforeProjectState.includesSchedulingState())
						beforeCalculationStates.forEach(Task::setCalculationStateCount);
				}
				catch (RuntimeException | Error rollbackFailure) { failure.addSuppressed(rollbackFailure); }
			} else if (preparedConstraint) {
				task.setScheduleConstraint(originalConstraintTypeCode, originalConstraintDate);
			}
			throw failure;
		}
		return scheduleChanged;
	}

	static boolean changesIntervalAtHourPrecision(ScheduleInterval original, long start, long end) {
		return original != null
				&& (original.getStart() != DateTime.hourFloor(start)
						|| original.getEnd() != DateTime.hourFloor(end));
	}

	private boolean applyProgressDrag(long completed, EditSupport undoSupport) {
		return ScheduleService.getInstance().setCompleted(this,getSourceSchedule(),completed,undoSupport);
	}

    private Schedule getSourceSchedule() {
    	return (Schedule)sourceNode.getNode().getImpl();
    }

    private Task getSourceTask() {
    	Object impl = sourceNode == null ? null : sourceNode.getNode().getImpl();
    	return impl instanceof Task ? (Task) impl : null;
    }

	private long getConstraintDateForDrag(Task task) {
		return task.getStart();
	}

	private long getRequestedConstraintDate(long requestedStart, long requestedEnd) {
		Task task = getSourceTask();
		return task == null ? requestedStart : task.getStartForFirstBarStart(requestedStart, selectedInterval);
	}

    private boolean prepareConstraintForIntervalUpdate(Task task, ConstraintType.Kind constraintType, long constraintDate, ConstraintType.Kind originalConstraintType, long originalConstraintDate) {
    	if (task == null) {
    		return false;
    	}
    	if (originalConstraintType == constraintType && originalConstraintDate == constraintDate) {
    		return false;
    	}
	    task.setScheduleConstraint(constraintType, constraintDate);
    	return true;
    }

	private void applyConstraintAfterDrag(Task task, ConstraintType.Kind constraintType, long constraintDate) {
    	if (task == null) {
    		return;
    	}
		task.setScheduleConstraint(constraintType, constraintDate);
    }

    private boolean didScheduleChange(Schedule schedule, Task task, long originalScheduleStart, long originalScheduleEnd, long originalTaskStart, long originalTaskEnd) {
    	if (task != null) {
    		switch (state) {
    		case BAR_MOVE:
    			return task.getStart() != originalTaskStart || task.getEnd() != originalTaskEnd;
    		case BAR_MOVE_START:
    			return task.getStart() != originalTaskStart;
    		case BAR_MOVE_END:
    			return task.getEnd() != originalTaskEnd;
    		default:
    			return false;
    		}
    	}
    	switch (state) {
    	case BAR_MOVE:
    		return schedule.getStart() != originalScheduleStart || schedule.getEnd() != originalScheduleEnd;
    	case BAR_MOVE_START:
    		return schedule.getStart() != originalScheduleStart;
    	case BAR_MOVE_END:
    		return schedule.getEnd() != originalScheduleEnd;
    	default:
    		return false;
    	}
    }

    private boolean isMilestoneInterval(ScheduleInterval interval) {
    	if (interval == null || selected == null || !(selected instanceof GraphicNode)) {
    		return false;
    	}
    	Object impl = ((GraphicNode) selected).getNode().getImpl();
    	return impl instanceof Task && ((Task) impl).isMilestone() && interval.getStart() == interval.getEnd();
    }

    private EditSupport getEditSupport() {
    	if (ui.getGraph().getProject().getUndoController() == null) {
    		return null;
    	}
    	return ui.getGraph().getProject().getUndoController().getEditSupport();
    }

    private boolean refreshUndoState(boolean actionPerformed) {
    	if (!actionPerformed) {
    		return false;
    	}
    	GraphicManager graphicManager = GraphicManager.getInstance(getGraph());
    	if (graphicManager != null) {
    		DocumentFrame currentFrame = graphicManager.getCurrentFrame();
    		if (currentFrame != null) {
    			currentFrame.refreshUndoButtons();
    		}
    	}
    	return true;
    }

	public boolean canStartSplitMode() {
		if (isReadOnly() || getGraph() == null || getGraph().getProject() == null
				|| getGraph().getProject().isReadOnly())
			return false;
		return true;
	}

	public boolean setSplitMode(){
		if (!canStartSplitMode())
			return false;
    	state=SPLIT;
    	selectCursor();
		notifyMode("StatusBar.Splitting");
		// Moving focus to the table or another view ends the mode.
		KeyboardFocusManager focusManager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
		removeSplitModeListeners();
		splitModeKeyboard = focusManager;
		splitArm = new Object();
		focusManager.addPropertyChangeListener(PERMANENT_FOCUS_OWNER, splitModeFocusOwnerListener);
		focusManager.addKeyEventDispatcher(splitModeEscapeObserver);
		getGraph().addHierarchyListener(splitModeVisibilityListener);
		getGraph().requestFocusInWindow();
		return true;
    }

	public boolean isSplitMode() {
		return state == SPLIT;
	}

	/**
	 * Leaves Split mode without changing any task: Escape, a click outside
	 * every task bar, the context menu, or moving focus to another component
	 * (the task table, another view) all end it, and the cursor returns to the
	 * chart default at once.
	 */
	public void cancelSplitMode() {
		if (state != SPLIT) {
			removeSplitModeListeners();
			return;
		}
		state = NOTHING_SELECTED;
		selectedInterval = null;
		removeSplitModeListeners();
		selectCursor();
		notifyMode("StatusBar.Ready");
	}

	/**
	 * Ends Split mode when another component takes the window's permanent
	 * focus: the task table or another view. The chart itself and command
	 * buttons keep the mode, because the ribbon button that started it can take
	 * focus back after its action runs. Temporary owners (menus, tooltips) never
	 * become the permanent focus owner. A collapsed ribbon group that closes after
	 * its command runs can leave the focus on this document's root pane, which is
	 * not another view either; another window's root pane is.
	 */
	void splitModeFocusOwnerChanged(Object newOwner) {
		if (state == SPLIT && newOwner instanceof Component owner && owner != getGraph()
			&& !(owner instanceof AbstractButton && SwingUtilities.getRootPane(owner) == SwingUtilities.getRootPane(getGraph()))
			&& owner != SwingUtilities.getRootPane(getGraph()))
			cancelSplitMode();
	}

	private void removeSplitModeListeners() {
		var keyboard = splitModeKeyboard;
		splitModeKeyboard = null;
		splitArm = null;
		if (keyboard != null) {
			keyboard.removePropertyChangeListener(PERMANENT_FOCUS_OWNER, splitModeFocusOwnerListener);
			keyboard.removeKeyEventDispatcher(splitModeEscapeObserver);
			getGraph().removeHierarchyListener(splitModeVisibilityListener);
		}
	}

	// Let Swing dismiss its tooltip first. In the focused Gantt a visible tooltip
	// consumes Escape before the document root action can cancel Split. A queued
	// fallback takes effect only if that same Split arm is still active.
	private boolean observeSplitEscape(KeyEvent event) {
		if (event.getID() == KeyEvent.KEY_PRESSED && event.getKeyCode() == KeyEvent.VK_ESCAPE
				&& event.getModifiersEx() == 0 && !event.isConsumed()
				&& event.getComponent() instanceof Gantt chart && chart == getGraph() && ownsFocusedSplit()) {
			JToolTip tip = chart.visibleSwingTooltip();
			if (tip == null) return false;
			Object arm = splitArm;
			SwingUtilities.invokeLater(() -> {
				if (splitArm == arm && event.isConsumed() && !tip.isShowing() && ownsFocusedSplit())
					cancelSplitMode();
			});
		}
		return false;
	}

	private boolean ownsFocusedSplit() {
		if (!isSplitMode() || splitModeKeyboard == null || splitArm == null) return false;
		var chart = getGraph();
		if (!chart.isShowing() || splitModeKeyboard.getFocusOwner() != chart
				|| splitModeKeyboard.getFocusedWindow() != SwingUtilities.getWindowAncestor(chart)
				|| MenuSelectionManager.defaultManager().getSelectedPath().length != 0) return false;
		var root = SwingUtilities.getRootPane(chart);
		if (root == null) return false;
		for (Component overlay : root.getLayeredPane().getComponentsInLayer(JLayeredPane.MODAL_LAYER.intValue())) {
			if (overlay.isVisible()) return false;
		}
		var manager = GraphicManager.getInstance(chart);
		var frame = manager == null ? null : manager.getCurrentFrame();
		return frame != null && frame.isActive() && frame.getProject() == chart.getProject()
			&& SwingUtilities.getRootPane(frame) == root
			&& frame.getActiveTopView() instanceof GanttView view && !view.isTaskSheet()
			&& view.getGantt() == chart && view.getRightScrollPane() != null && view.getRightScrollPane().isShowing()
			&& (frame.getActiveSpreadSheet() == null || !frame.getActiveSpreadSheet().isEditing())
			&& (view.getSpreadSheet() == null || !view.getSpreadSheet().isEditing());
	}

	private KeyboardFocusManager splitModeKeyboard;
	private Object splitArm;
	private final KeyEventDispatcher splitModeEscapeObserver = this::observeSplitEscape;
	private final HierarchyListener splitModeVisibilityListener = event -> {
		if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && !getGraph().isShowing())
			cancelSplitMode();
	};

	private static final String PERMANENT_FOCUS_OWNER = "permanentFocusOwner";
	private final PropertyChangeListener splitModeFocusOwnerListener =
		event -> splitModeFocusOwnerChanged(event.getNewValue());

    private void startPan(MouseEvent e) {
    	panning = true;
    	panStartScreenPoint = getScreenPoint(e);
    	JViewport viewport = getViewport();
    	panStartViewPosition = viewport == null ? null : viewport.getViewPosition();
    	selection = false;
    	state = NOTHING_SELECTED;
    	getGraph().setCursor(new Cursor(Cursor.MOVE_CURSOR));
    }

    private void updatePan(MouseEvent e) {
    	pendingPanScreenPoint = getScreenPoint(e);
    	if (panUpdateScheduled) {
    		return;
    	}
    	panUpdateScheduled = true;
    	SwingUtilities.invokeLater(new Runnable() {
			public void run() {
				applyPendingPan();
			}
		});
    }

    private void applyPendingPan() {
    	panUpdateScheduled = false;
    	JViewport viewport = getViewport();
    	if (!panning || viewport == null || panStartScreenPoint == null || panStartViewPosition == null || pendingPanScreenPoint == null) {
    		return;
    	}

    	Point viewPosition = new Point(panStartViewPosition);
    	viewPosition.x -= (pendingPanScreenPoint.x - panStartScreenPoint.x) * HORIZONTAL_PAN_SPEED_MULTIPLIER;
    	viewPosition.y -= pendingPanScreenPoint.y - panStartScreenPoint.y;
    	clampViewPosition(viewport, viewPosition);
    	viewport.setViewPosition(viewPosition);
    }

    private void stopPan() {
    	applyPendingPan();
    	panning = false;
    	selection = true;
    	panStartScreenPoint = null;
    	panStartViewPosition = null;
    	pendingPanScreenPoint = null;
    	panUpdateScheduled = false;
    	reset();
    	selectCursor();
    }

    private Point getScreenPoint(MouseEvent e) {
    	return new Point(e.getXOnScreen(), e.getYOnScreen());
    }

    private JViewport getViewport() {
    	if (getGraph().getParent() instanceof JViewport) {
    		return (JViewport) getGraph().getParent();
    	}
    	return null;
    }

    private void clampViewPosition(JViewport viewport, Point viewPosition) {
    	Dimension viewSize = viewport.getViewSize();
    	Dimension extentSize = viewport.getExtentSize();
    	int maxX = Math.max(0, viewSize.width - extentSize.width);
    	int maxY = Math.max(0, viewSize.height - extentSize.height);
    	viewPosition.x = clamp(viewPosition.x, 0, maxX);
    	viewPosition.y = clamp(viewPosition.y, 0, maxY);
    }

    private int clamp(int value, int min, int max) {
    	if (value < min) {
    		return min;
    	}
    	if (value > max) {
    		return max;
    	}
    	return value;
    }

    private void openTaskInformationAt(int x, int y) {
    	GraphZone clickedZone = ui.getObjectAt(x, y);
    	Object clickedObject = clickedZone == null ? null : clickedZone.getObject();
		// A Gantt bar can select its node even when the renderer has no zone at
		// the exact click coordinate (notably narrow bars and endpoint markers).
		// Prefer the hit-tested object but fall back to that selection.
		GraphicNode graphicNode = clickedObject instanceof GraphicNode
				? (GraphicNode) clickedObject
				: selected instanceof GraphicNode ? (GraphicNode) selected : null;
		if (graphicNode == null) {
			return;
		}
		Object impl = graphicNode.getNode().getImpl();
		if (!(impl instanceof Task task)) {
			return;
		}
		GraphicManager graphicManager = GraphicManager.getInstance(getGraph());
		if (graphicManager != null)
			// Finish the graph's press/release sequence before showing a dialog.
			// Opening it during mousePressed competes with the drag/selection cleanup.
			SwingUtilities.invokeLater(() -> graphicManager.doInformationDialog(task, false));
    }

    Task getSelectedTask() {
		if (!(selected instanceof GraphicNode graphicNode))
			return null;
		Object impl = graphicNode.getNode().getImpl();
		return impl instanceof Task task ? task : null;
    }

    protected void select(int x,int y){
    	if (selection){
    		selectedZone=ui.getObjectAt(x,y);
    		selected=selectedZone==null?null:selectedZone.getObject();
		if (state==SPLIT) {
			// Keep Split mode active while resolving the clicked task interval. The
			// interval consumer also chooses resize/move states, so restore SPLIT
			// after it records the bar interval under the pointer.
			selectedInterval = null;
			if (selected instanceof GraphicNode)
				computeNodeSelection(x, y);
			state = SPLIT;
			selectCursor();
			return;
		}
	    	if (selected==null ){
	    		state=NOTHING_SELECTED;
	    	}else{
	    		 findState(x,y);
	    	}
	    	selectCursor();
    	}
    }

    /**
     * Informs the Gantt that the chart was clicked so the view can keep the
     * task table selection in sync with the chart, matching Microsoft Project:
     * plain click selects the task, Ctrl/Cmd+click toggles it, Shift+click
     * extends the selection, and a left click on empty chart space clears the
     * selection.  Only fired on an actual press (not on hover), so moving the
     * pointer over bars never changes the table selection.
     */
    private void notifyBarSelection(MouseEvent e){
    	if (!(getGraph() instanceof Gantt gantt)) return;
    	GraphicNode node = selected instanceof GraphicNode graphicNode ? graphicNode : null;
    	boolean leftClick = e != null && SwingUtilities.isLeftMouseButton(e);
		if (node == null && leftClick) {
			node = getTaskRowAt(e.getY());
		}
    	// A right click on empty space (or on a link) keeps the current
    	// selection; only left clicks on empty chart space clear it.
    	if (node == null && !(leftClick && selected == null)) return;
		var projection = gantt.getCache() == null ? null
				: gantt.getCache().getVisibleNodes().getProjectionIndex();
		int row = e == null ? -1 : ((GanttUI) ui).getRowAt(e.getY());
		var key = projection != null && row >= 0 && row < projection.size() ? projection.keyAt(row) : null;
		gantt.notifyBarSelection(new Gantt.BarClick(node, key, isToggleModifier(e), e != null && e.isShiftDown()));
    }

	private GraphicNode getTaskRowAt(int y) {
		return ui instanceof GanttUI ganttUi ? ganttUi.getTaskRowAt(y) : null;
	}

    private static boolean isToggleModifier(MouseEvent e){
    	return e != null && (e.isControlDown() || e.isMetaDown());
    }

    protected boolean isMove(){
	    return state.isScheduleEdit();
    }
    protected boolean isDirectAction(){
	    return super.isDirectAction();
    }
    protected boolean isRepaintOnRelease(){
		return state.repaintsOnRelease();
    }

}

