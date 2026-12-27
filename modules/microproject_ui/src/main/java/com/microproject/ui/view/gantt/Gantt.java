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
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

import javax.swing.JToolTip;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.undo.AbstractUndoableEdit;

import com.microproject.view.configuration.GanttBarFormatOverrides;
import com.microproject.view.configuration.GanttBarFormatOverrides.BarFormat;
import com.microproject.ui.view.link_routing.DefaultGanttLinkRouting;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.ProjectionRowKey;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.view.TaskBarScreenTip;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.util.MarkupEscape;
import com.microproject.ui.view.graph.Graph;
import com.microproject.ui.view.graph.GraphParams;
import com.microproject.ui.view.graph.GraphUI;
import com.microproject.ui.view.graph.GraphZone;
import com.microproject.ui.view.graph.LinkRouting;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.ui.view.timescale.ScaledScrollPane;
import com.microproject.ui.view.timescale.ScaledComponent;
import com.microproject.model.gantt.GanttDrawing;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProgressLineSettings;
import com.microproject.model.task.Task;
import com.microproject.schedule.ScheduleInterval;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.model.task.TaskPathAnalyzer;
import com.microproject.model.time.HasStartAndEnd;
import com.microproject.ui.view.views.RowHeights;
import com.microproject.preference.GlobalPreferences;
import com.microproject.i18n.Messages;
import com.microproject.timescale.TimeScaleEvent;
import com.microproject.timescale.TimeScaleListener;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.util.GanttColorPalette;

/**
 *
 */
public class Gantt extends Graph implements ScaledComponent, TimeScaleListener, GanttParams{

	private static final long serialVersionUID = -1806070019043393474L;
	private static final int AUTO_SCROLL_START_THRESHOLD = 150;
	private static final int AUTO_SCROLL_LEFT_PADDING = 50;
	private static final int SCROLL_RANGE_MARGIN_DAYS = 30;
	private static final int BOTTOM_SCROLL_BUFFER_ROWS = 5;
	/** Default display policy shared by standalone and task-table Gantt views. */
	public static final boolean DEFAULT_GRID_LINES_VISIBLE = true;
	/** A view-local annotation field value that suppresses all task labels. */
	public static final String ANNOTATION_FIELD_HIDDEN = "Gantt.Annotation.Hidden";
	private boolean legacyProgressLineEnabled;
	/** Gantt Chart Format bar display switches; critical bars and baselines are on by default. */
	private boolean criticalTasksVisible = true;
	private boolean slackVisible;
	private boolean lateTasksVisible;
	private boolean baselineVisible = true;
	private boolean slippageVisible;
	/** The buffers of an applied CCPM plan; off until the user asks for them. */
	private boolean ccpmBuffersVisible;
	private GanttBarColorScheme barColorScheme = GanttBarColorScheme.DEFAULT;
	/** Task Path highlight: null when off, otherwise the kind and the tasks it currently covers. */
	private TaskPathAnalyzer.Kind taskPathKind;
	private Set<Task> taskPathTasks = Collections.emptySet();
	private boolean projectStartLineVisible = true;
	private boolean statusDateLineVisible = true;
	private boolean currentDateLineVisible = true;
	private boolean timescaleMajorLineVisible;
	private boolean timescaleMinorLineVisible;
	private boolean nonWorkingBoundaryVisible;
	private int timescaleMajorLineStyle;
	private int timescaleMinorLineStyle = 7;
	private int nonWorkingBoundaryStyle = 7;
	private int currentDateLineStyle = 7;
	private Color timescaleMajorLineColor;
	private Color timescaleMinorLineColor;
	private Color nonWorkingBoundaryColor;
	private int projectLineStyle = 5;
	private int statusDateLineStyle = 7;
	private Color projectLineColor;
	private Color statusDateLineColor;
	private Color currentDateLineColor;
	private boolean gridLinesVisible = DEFAULT_GRID_LINES_VISIBLE;
	private Color customGridLineColor;
	private String annotationFieldId;
	private String annotationPosition = GlobalPreferences.GANTT_BAR_TEXT_POSITION_AUTO;
	private String formatViewName = GanttBarFormatOverrides.STANDARD_VIEW;
	/** Stable rows selected in this view; row numbers are resolved only for paint. */
	private Set<ProjectionRowKey> highlightedRowKeys = Collections.emptySet();
	private Consumer<BarClick> barSelectionListener;
	private transient Consumer<String> annotationFieldChoiceListener;
	private transient Point compactBarHover;
	private transient Point compactBarMarker;

	/**
	 * A click on the Gantt chart that drives task selection, mirroring
	 * Microsoft Project: a plain click selects the task, Ctrl/Cmd+click
	 * toggles it in the selection, Shift+click extends the selection, and a
	 * click on empty chart space (node == null) clears the selection.
	 */
	public record BarClick(GraphicNode node, ProjectionRowKey rowKey, boolean toggle, boolean extend) {
		public BarClick(GraphicNode node, boolean toggle, boolean extend) {
			this(node, null, toggle, extend);
		}
	}
	private final transient DurationChangeFeedback durationFeedback = new DurationChangeFeedback(this);

	public DurationChangeFeedback durationFeedback() { return durationFeedback; }

	public Gantt(Project project,String viewName) {
		this(new GanttModel(project,viewName),project);
	}
	protected Gantt(GanttModel model, Project project) {
		super(model,project);
		this.setToolTipText(Messages.getString("Text.rightClickForOptions"));
		setFocusable(true);
		MouseAdapter affordance = new MouseAdapter() {
			@Override public void mouseMoved(MouseEvent event) { showCompactBarMarker(event.getPoint()); }
			@Override public void mouseEntered(MouseEvent event) { showCompactBarMarker(event.getPoint()); }
			@Override public void mouseDragged(MouseEvent event) { showCompactBarMarker(null); }
			@Override public void mousePressed(MouseEvent event) { showCompactBarMarker(null); }
			@Override public void mouseExited(MouseEvent event) { showCompactBarMarker(null); }
		};
		addMouseListener(affordance);
		addMouseMotionListener(affordance);
	}

	public void cleanUp() {
		barSelectionListener = null;
		annotationFieldChoiceListener = null;
		showCompactBarMarker(null);
		var coord = getCoord();
		if (coord != null) {
			coord.removeTimeScaleListener(this);
		}
		super.cleanUp();
	}

	public void updateUI() {
		setUI(new GanttUI(this));
		invalidate();
	}

	/**
	 * Returns the annotation field selected for this chart only. Bar styles are
	 * shared configuration objects, so view state must not be stored in them.
	 */
	public String getAnnotationFieldId() {
		return annotationFieldId;
	}

	public void setAnnotationFieldId(String annotationFieldId) {
		this.annotationFieldId = annotationFieldId;
	}
	/** Sends popup choices to the view that owns this chart's workspace settings. */
	public void setAnnotationFieldChoiceListener(Consumer<String> listener) {
		annotationFieldChoiceListener = listener;
	}

	void chooseAnnotationField(String fieldId) {
		if (annotationFieldChoiceListener != null)
			annotationFieldChoiceListener.accept(fieldId);
	}

	public String getAnnotationPosition() { return annotationPosition; }
	public void setAnnotationPosition(String value) {
		annotationPosition = GlobalPreferences.GANTT_BAR_TEXT_POSITION_LEFT.equals(value)
				|| GlobalPreferences.GANTT_BAR_TEXT_POSITION_RIGHT.equals(value)
				? value : GlobalPreferences.GANTT_BAR_TEXT_POSITION_AUTO;
	}

	public boolean isAnnotationHidden() {
		return ANNOTATION_FIELD_HIDDEN.equals(annotationFieldId);
	}

	/**
	 * Rows whose complete calendar width should be highlighted in the chart,
	 * mirroring the selection made in the task table on the left. Row indexes
	 * refer to the shared node cache that backs both the table and the chart.
	 */
	public void setHighlightedRowKeys(Set<ProjectionRowKey> keys) {
		Set<ProjectionRowKey> copy = (keys == null || keys.isEmpty()) ? Collections.emptySet() : Set.copyOf(keys);
		if (copy.equals(highlightedRowKeys)) {
			return;
		}
		highlightedRowKeys = copy;
		repaint();
	}

	public Set<Integer> getHighlightedRows() {
		if (getCache() == null) {
			return Collections.emptySet();
		}
		var projection = getCache().getVisibleNodes().getProjectionIndex();
		Set<ProjectionRowKey> keys = highlightedRowKeys;
		// The projection index and the key set are both immutable snapshots that are replaced
		// (never mutated) on change, so identity comparison is a sufficient invalidation test.
		if (highlightedRowsProjection == projection && highlightedRowsKeys == keys && highlightedRowsCache != null) {
			return highlightedRowsCache;
		}
		Set<Integer> rows = new HashSet<>();
		for (ProjectionRowKey key : keys) {
			int row = projection.rowForKey(key);
			if (row >= 0) {
				rows.add(row);
			}
		}
		Set<Integer> result = Set.copyOf(rows);
		highlightedRowsProjection = projection;
		highlightedRowsKeys = keys;
		highlightedRowsCache = result;
		return result;
	}

	private transient Object highlightedRowsProjection;
	private transient Set<ProjectionRowKey> highlightedRowsKeys;
	private transient Set<Integer> highlightedRowsCache;

	public Set<ProjectionRowKey> getHighlightedRowKeys() {
		return highlightedRowKeys;
	}

	/**
	 * Registers a callback invoked when the user clicks the chart (a task bar
	 * or empty chart space). The view uses it to keep the task table selection
	 * in sync with the chart.
	 */
	public void setBarSelectionListener(Consumer<BarClick> listener) {
		barSelectionListener = listener;
	}

	void notifyBarSelection(BarClick click) {
		repaint();
		if (barSelectionListener != null) {
			barSelectionListener.accept(click);
		}
	}

	/**
	 * The ScreenTip for the task bar under a chart point, or null when the point is not on a bar or
	 * the option is off. The hover ScreenTip and the acceptance tests share this one hit test, so a
	 * tested bar is the bar the user sees.
	 */
	public String getTaskBarTooltipAt(Point point) {
		if (point == null || !GlobalPreferences.isTaskBarTooltipShown()) return null;
		if (!(getUI() instanceof GanttUI ganttUi)) return null;
		GraphZone zone = ganttUi.getNodeAt(point.x, point.y);
		if (zone == null || !(zone.getObject() instanceof GraphicNode node)) return null;
		if (!(node.getNode().getImpl() instanceof Task task)) return null;
		String details = TaskBarScreenTip.forTask(task);
		if (ganttUi.compactBarLinkMarkerAt(point, zone) == null) return details;
		return details.substring(0, details.length() - "</html>".length()) + "<br>"
			+ MarkupEscape.escapeHtml(UsabilityStrings.text("gantt.compactBarGestures")) + "</html>";
	}

	private void showCompactBarMarker(Point pointer) {
		compactBarHover = pointer;
		Point next = compactBarMarkerAt(pointer);
		if (Objects.equals(next, compactBarMarker)) return;
		repaintCompactBarMarker(compactBarMarker);
		compactBarMarker = next;
		repaintCompactBarMarker(next);
	}

	private void repaintCompactBarMarker(Point marker) {
		if (marker != null) repaint(marker.x - 2, marker.y - 1, 5, 3);
	}

	private Point compactBarMarkerAt(Point pointer) {
		if (pointer == null || !(getUI() instanceof GanttUI ganttUi)) return null;
		return ganttUi.compactBarLinkMarkerAt(pointer, ganttUi.getNodeAt(pointer.x, pointer.y));
	}

	private java.util.function.Consumer<Rectangle> drawingGesture;
	private Point drawingStart, drawingPointer;
	private boolean drawingLine;
	private boolean suppressDrawingRelease;
	/** True once the armed chart owns the keyboard focus; only a later focus loss cancels the tool. */
	private boolean drawingFocusOwned;

	/** One-shot drawing tool. Before release no project edit exists. */
	/** Same as {@link #armDrawingGesture(java.util.function.Consumer)}; a line may also be dragged exactly horizontally or vertically. */
	public void armDrawingGesture(boolean line, java.util.function.Consumer<Rectangle> completion) {
		armDrawingGesture(completion);
		drawingLine = line;
	}

	public void armDrawingGesture(java.util.function.Consumer<Rectangle> completion) {
		finishDrawingText();
		drawingGesture = java.util.Objects.requireNonNull(completion);
		drawingLine = false;
		drawingStart = drawingPointer = null;
		// The tool is armed after a modal dialog closes, when focus may still be on its way back to the previous
		// owner. A focus loss before the chart ever held the focus must not disarm the tool silently.
		drawingFocusOwned = isFocusOwner();
		requestFocusInWindow();
	}

	/** Text box being typed into on the chart, and what to do with its text; null while none is open. */
	private DrawingTextEditor drawingText;

	/**
	 * Lets the user type the text of a text box on the spot where it was dragged. Esc drops the text; a click elsewhere,
	 * another command or leaving the chart hands it to {@code completion}, once.
	 */
	public void editDrawingText(Rectangle bounds, int lineColor, int fillColor, String accessibleName,
			java.util.function.Consumer<String> completion) {
		finishDrawingText();
		drawingText = new DrawingTextEditor(this, bounds, lineColor, fillColor, completion);
		drawingText.getAccessibleContext().setAccessibleName(accessibleName);
		add(drawingText);
		drawingText.fitText();
		drawingText.requestFocusInWindow();
	}

	/** Commits the text box that is being typed into, if there is one. */
	public void finishDrawingText() {
		var editor = drawingText;
		if (editor == null) return;
		String text = editor.finishedText();
		closeDrawingText();
		editor.completion().accept(text);
	}

	void cancelDrawingText() {
		if (drawingText != null) closeDrawingText();
	}

	private void closeDrawingText() {
		var editor = drawingText;
		// Removing the editor takes its focus away; the field is cleared first so that this does not commit it again.
		drawingText = null;
		if (editor.isFocusOwner()) requestFocusInWindow();
		remove(editor);
		repaint();
	}

	/** True while a drawing tool waits for (or tracks) the drag that creates a shape. */
	public boolean isDrawingGestureArmed() { return drawingGesture != null; }

	public void cancelDrawingGesture() {
		drawingGesture = null;
		drawingFocusOwned = false;
		drawingStart = drawingPointer = null;
		repaint();
	}

	/** The drawing chosen by a click on the chart, or 0. Selection is view state and never touches the project. */
	private long selectedDrawingId;
	private GanttDrawing movingDrawing;
	private Point moveStart, moveDelta;

	public long getSelectedDrawingId() { return selectedDrawingId; }

	/** The selected drawing, or null when none is selected or it no longer exists. */
	public GanttDrawing getSelectedDrawing() {
		var store = getProject() == null ? null : getProject().findGanttDrawings();
		return selectedDrawingId == 0 || store == null ? null : store.find(selectedDrawingId);
	}

	@Override public long getDrawingPreviewId() { return movingDrawing == null || isPaintingForPrint() ? 0 : movingDrawing.id(); }
	@Override public Point getDrawingPreviewDelta() { return movingDrawing == null || isPaintingForPrint() ? null : moveDelta; }

	/** Selects a drawing as view state; listeners of "selectedDrawingId" refresh the ribbon. */
	public void selectDrawing(long id) {
		if (selectedDrawingId == id) return;
		long old = selectedDrawingId;
		selectedDrawingId = id;
		firePropertyChange("selectedDrawingId", old, id);
		repaint();
	}

	/** Where a drawing anchored to this task is measured from, or null when the task is not shown. */
	public java.awt.geom.Point2D drawingOrigin(long taskUniqueId, GanttDrawing.AnchorSide side) {
		var cache = getCache();
		if (cache == null || getCoord() == null || cache.getVisibleNodes() == null) return null;
		return GanttDrawingLayer.origin(getCoord(), getRowHeights(), cache.getVisibleNodes().getProjectionIndex(),
				taskUniqueId, side);
	}

	private GanttDrawing drawingAt(Point p) {
		var cache = getCache();
		var coord = getCoord();
		if (cache == null || coord == null || cache.getVisibleNodes() == null) return null;
		return GanttDrawingLayer.hit(coord, getRowHeights(), cache.getVisibleNodes().getProjectionIndex(), p);
	}

	/**
	 * Whether drawings of this project may be added, formatted, moved or deleted. Every route asks this: a shared
	 * project has no collaboration operation for drawings, and a masked one does not show them.
	 */
	public static boolean drawingsEditable(com.microproject.model.task.Project project) {
		return project != null && !project.isReadOnly() && project.getCollaborationSession() == null
				&& !com.microproject.ui.privacy.PrivacyDisplayMode.isMasked(project);
	}

	/** Deletes the selected drawing as one undoable operation. */
	public boolean deleteSelectedDrawing() {
		var project = getProject();
		var store = project == null ? null : project.findGanttDrawings();
		long id = selectedDrawingId;
		if (id == 0 || store == null || !drawingsEditable(project)) return false;
		selectDrawing(0);
		boolean removed = project.runModelMutation(applied -> {
			if (store.find(id) == null) return false;
			applied.run();
			store.remove(project, id);
			project.setDirty(true);
			return true;
		});
		repaint();
		return removed;
	}

	private void commitDrawingMove(GanttDrawing drawing, Point delta) {
		var project = getProject();
		var store = project == null ? null : project.findGanttDrawings();
		if (store == null || !drawingsEditable(project) || (delta.x == 0 && delta.y == 0)) return;
		project.runModelMutation(applied -> {
			var current = store.find(drawing.id());
			if (current == null) return false;
			applied.run();
			store.move(project, drawing.id(), current.x() + delta.x, current.y() + delta.y);
			project.setDirty(true);
			return true;
		});
	}

	@Override protected boolean processKeyBinding(javax.swing.KeyStroke key, java.awt.event.KeyEvent event,
			int condition, boolean pressed) {
		if (drawingGesture != null && pressed && event.getKeyCode() == java.awt.event.KeyEvent.VK_ESCAPE) {
			cancelDrawingGesture();
			return true;
		}
		if (selectedDrawingId != 0 && pressed && drawingGesture == null
				&& event.getKeyCode() == java.awt.event.KeyEvent.VK_DELETE) {
			var store = getProject() == null ? null : getProject().findGanttDrawings();
			if (store != null && store.find(selectedDrawingId) != null) {
				deleteSelectedDrawing();
				return true;
			}
			// The selected drawing is gone (for example after Undo): drop the selection and let Delete act as usual.
			selectDrawing(0);
		}
		return super.processKeyBinding(key, event, condition, pressed);
	}

	@Override protected void processFocusEvent(java.awt.event.FocusEvent event) {
		if (drawingGesture != null) {
			if (event.getID() == java.awt.event.FocusEvent.FOCUS_GAINED) drawingFocusOwned = true;
			else if (event.getID() == java.awt.event.FocusEvent.FOCUS_LOST && drawingFocusOwned)
				cancelDrawingGesture();
		}
		super.processFocusEvent(event);
	}

	@Override protected void processMouseEvent(java.awt.event.MouseEvent e) {
		switch (e.getID()) {
		case java.awt.event.MouseEvent.MOUSE_PRESSED:
			suppressDrawingRelease = false;
			finishDrawingText();
			if (drawingGesture != null && javax.swing.SwingUtilities.isLeftMouseButton(e) && !e.isPopupTrigger()) {
				drawingStart = drawingPointer = e.getPoint();
				suppressDrawingRelease = true;
				return;
			}
			if (drawingGesture == null && javax.swing.SwingUtilities.isLeftMouseButton(e) && !e.isPopupTrigger()) {
				var hit = drawingAt(e.getPoint());
				if (hit != null) {
					// A click on a shape selects the shape only; it does not reach the row selection.
					selectDrawing(hit.id());
					movingDrawing = hit;
					moveStart = e.getPoint();
					moveDelta = new Point();
					suppressDrawingRelease = true;
					requestFocusInWindow();
					return;
				}
				selectDrawing(0);
			}
			break;
		case java.awt.event.MouseEvent.MOUSE_RELEASED:
			if (suppressDrawingRelease && movingDrawing != null && javax.swing.SwingUtilities.isLeftMouseButton(e)) {
				var moved = movingDrawing;
				var delta = moveDelta;
				movingDrawing = null;
				moveStart = moveDelta = null;
				commitDrawingMove(moved, delta);
				repaint();
				return;
			}
			if (suppressDrawingRelease && javax.swing.SwingUtilities.isLeftMouseButton(e)) {
				var completion = drawingGesture;
				var bounds = drawingStart == null ? null : drawingBounds(drawingStart, e.getPoint());
				boolean drawsLine = drawingLine;
				cancelDrawingGesture();
				boolean big = bounds != null && (drawsLine ? Math.max(bounds.width, bounds.height) >= 4 : bounds.width >= 4 && bounds.height >= 4);
				var visible = getVisibleRect();
				// Rectangle.contains rejects an empty box, which a horizontal or vertical line is.
				if (completion != null && big && bounds.x >= visible.x && bounds.y >= visible.y
						&& bounds.x + bounds.width <= visible.x + visible.width && bounds.y + bounds.height <= visible.y + visible.height) completion.accept(bounds);
				return;
			}
			break;
		case java.awt.event.MouseEvent.MOUSE_CLICKED:
			if (suppressDrawingRelease && javax.swing.SwingUtilities.isLeftMouseButton(e)) {
				suppressDrawingRelease = false;
				return;
			}
			break;
		default:
		}
		super.processMouseEvent(e);
	}

	@Override protected void processMouseMotionEvent(java.awt.event.MouseEvent e) {
		if (suppressDrawingRelease && e.getID() == java.awt.event.MouseEvent.MOUSE_DRAGGED) {
			if (movingDrawing != null) {
				if (!drawingsEditable(getProject())) return; // A shape that cannot move does not follow the pointer.
				moveDelta = new Point(e.getX() - moveStart.x, e.getY() - moveStart.y);
				repaint();
			} else if (drawingGesture != null) {
				drawingPointer = e.getPoint();
				repaint();
			}
			return;
		}
		super.processMouseMotionEvent(e);
	}

	private static Rectangle drawingBounds(Point a, Point b) {
		return new Rectangle(Math.min(a.x, b.x), Math.min(a.y, b.y), Math.abs(a.x - b.x), Math.abs(a.y - b.y));
	}

	/** Outline of the drawing being made or selected. */
	static Color drawingOutlineColor() {
		return GanttRendererSupport.forChart(new Color(0x005A57), FlatUiSupport.accentColor());
	}

	@Override protected void paintComponent(Graphics graphics) {
		growRangeForCcpmBuffers();
		super.paintComponent(graphics);
		if (!isPaintingForPrint() && drawingStart != null && drawingPointer != null) {
			var rect = drawingBounds(drawingStart, drawingPointer);
			var preview = graphics.create();
			try {
				preview.setColor(drawingOutlineColor());
				preview.drawRect(rect.x, rect.y, rect.width, rect.height);
			} finally { preview.dispose(); }
		}
		if (!isPaintingForPrint() && selectedDrawingId != 0 && getCache() != null && getCoord() != null
				&& !com.microproject.ui.privacy.PrivacyDisplayMode.isMasked(getProject())) {
			var store = getProject() == null ? null : getProject().findGanttDrawings();
			var selected = store == null ? null : store.find(selectedDrawingId);
			var box = selected == null ? null : GanttDrawingLayer.bounds(getCoord(), getRowHeights(),
					getCache().getVisibleNodes().getProjectionIndex(), selected);
			if (box != null) {
				var outline = graphics.create();
				try {
					int dx = moveDelta == null ? 0 : moveDelta.x, dy = moveDelta == null ? 0 : moveDelta.y;
					outline.setColor(drawingOutlineColor());
					((java.awt.Graphics2D) outline).setStroke(new java.awt.BasicStroke(1f, java.awt.BasicStroke.CAP_BUTT,
							java.awt.BasicStroke.JOIN_MITER, 10f, new float[] {3f, 3f}, 0f));
					outline.drawRect((int) Math.round(box.getX()) + dx - 2, (int) Math.round(box.getY()) + dy - 2,
							(int) Math.round(box.getWidth()) + 4, (int) Math.round(box.getHeight()) + 4);
				} finally { outline.dispose(); }
			}
		}
		if (!isPaintingForPrint()) durationFeedback.paint(graphics);
		if (isPaintingForPrint() || compactBarMarker == null) return;
		// Revalidate the hover against the current scale/row after scrolling or
		// editing. The shared Gantt data/print renderer never draws this cue.
		Point marker = compactBarMarkerAt(compactBarHover);
		if (!compactBarMarker.equals(marker)) return;
		Color before = graphics.getColor();
		Color foreground = UIManager.getColor("Label.foreground");
		graphics.setColor(foreground == null ? Color.BLACK : foreground);
		graphics.drawLine(marker.x - 1, marker.y, marker.x + 1, marker.y);
		Color edge = graphics.getColor();
		graphics.setColor(edge.getRed() + edge.getGreen() + edge.getBlue() >= 384 ? Color.BLACK : Color.WHITE);
		graphics.drawLine(marker.x, marker.y, marker.x, marker.y);
		graphics.setColor(before);
	}

	// Observe only our own Swing-created tooltip, not menus or ad-hoc popups.
	private transient WeakReference<JToolTip> swingTooltip;

	@Override
	public JToolTip createToolTip() {
		JToolTip tip = super.createToolTip();
		swingTooltip = new WeakReference<>(tip);
		return tip;
	}

	JToolTip visibleSwingTooltip() {
		JToolTip tip = swingTooltip == null ? null : swingTooltip.get();
		return tip != null && tip.isShowing() && tip.getComponent() == this ? tip : null;
	}

	/** Task details on a bar; every other chart point keeps the chart-wide hint. */
	@Override
	public String getToolTipText(MouseEvent event) {
		String barTooltip = getTaskBarTooltipAt(event.getPoint());
		return barTooltip == null ? super.getToolTipText(event) : barTooltip;
	}

	public CoordinatesConverter getCoord() {
		return ((GanttModel) model).getCoord();
	}

	@Override
	public void setCache(com.microproject.ui.view.model.cache.NodeModelCache cache) {
		super.setCache(cache);
		if (cache != null) {
			((GanttModel) model).getRowHeights().setRowCount(cache.getSize());
		}
	}

	public GanttInteractor getInteractor() {
		return ((GanttUI) ui).getInteractor();
	}

	public void setCoord(CoordinatesConverter coord) {
		var modelCoord = getCoord();
		if (modelCoord != null) {
			modelCoord.removeTimeScaleListener(this);
		}
		coord.addTimeScaleListener(this);
		((GanttModel) model).setCoord(coord);
	}

	public void timeScaleChanged(TimeScaleEvent e) {
		// The editor would stay at its old pixels while the chart moves under it.
		if (drawingText != null) javax.swing.SwingUtilities.invokeLater(this::finishDrawingText);
		updateSize();
	}



	public int getRow(double y){
		return ((GanttModel)model).getRowHeights().rowAt((int)y);
	}


	public int getRowHeight(){
	    return ((GanttModel)model).getRowHeight();
	}
	public void setRowHeight(int rowHeight){
		((GanttModel)model).setRowHeight(rowHeight);
	}

	/** Returns the RowHeights instance for per-row height management. */
	public RowHeights getRowHeights() {
		return ((GanttModel)model).getRowHeights();
	}
	public Font getColumnHeaderFont() {
		return null;
	}
	public void setColumnHeaderFont(Font columnHeaderFont) {
	}

	protected LinkRouting routing = new DefaultGanttLinkRouting();
	public LinkRouting getRouting(){
		return routing;
	}
	public void setRouting(LinkRouting routing) {
		this.routing = routing;
	}

	public boolean isCriticalTasksVisible() {
		return criticalTasksVisible;
	}

	public void setCriticalTasksVisible(boolean criticalTasksVisible) {
		this.criticalTasksVisible = criticalTasksVisible;
		repaint();
	}

	public boolean isSlackVisible() {
		return slackVisible;
	}

	public void setSlackVisible(boolean slackVisible) {
		this.slackVisible = slackVisible;
		repaint();
	}

	public boolean isLateTasksVisible() {
		return lateTasksVisible;
	}

	public void setLateTasksVisible(boolean lateTasksVisible) {
		this.lateTasksVisible = lateTasksVisible;
		repaint();
	}

	@Override
	public Project getBaselineProject() {
		return getProject();
	}

	@Override
	public boolean isBaselineVisible() {
		return baselineVisible;
	}

	public void setBaselineVisible(boolean baselineVisible) {
		this.baselineVisible = baselineVisible;
		repaint();
	}

	public boolean isSlippageVisible() {
		return slippageVisible;
	}

	public void setSlippageVisible(boolean slippageVisible) {
		this.slippageVisible = slippageVisible;
		repaint();
	}

	public boolean isCcpmBuffersVisible() {
		return ccpmBuffersVisible;
	}

	public void setCcpmBuffersVisible(boolean ccpmBuffersVisible) {
		this.ccpmBuffersVisible = ccpmBuffersVisible;
		repaint();
	}

	/**
	 * A project buffer can be longer than the empty margin after the project, so let the chart, or its printed
	 * copy, reach the end of it. The schedule does not change.
	 */
	public static void includeCcpmBuffersInRange(Project project, CoordinatesConverter coord) {
		if (project == null || coord == null) return;
		for (CriticalChainService.AppliedBuffer buffer : new CriticalChainService().appliedBuffers(project)) {
			coord.ensureRangeIncludes(buffer.start(), 1);
			coord.ensureRangeIncludes(buffer.end(), 1);
		}
	}

	/** The earliest start of a shown CCPM buffer, or {@code start} when none begins before it. */
	public long firstBufferTime(long start) {
		if (!ccpmBuffersVisible) return start;
		return new CriticalChainService().appliedBuffers(getProject()).stream()
			.mapToLong(CriticalChainService.AppliedBuffer::start).reduce(start, Math::min);
	}

	/** Every edit can move a buffer, so the range is checked here; it must not change while painting. */
	private void growRangeForCcpmBuffers() {
		CoordinatesConverter coord = getCoord();
		if (!ccpmBuffersVisible || isPaintingForPrint() || coord == null) return;
		for (CriticalChainService.AppliedBuffer buffer : new CriticalChainService().appliedBuffers(getProject())) {
			if (buffer.start() < coord.getOrigin() || buffer.end() > coord.getEnd()) {
				SwingUtilities.invokeLater(() -> includeCcpmBuffersInRange(getProject(), getCoord()));
				return;
			}
		}
	}

	public GanttBarColorScheme getBarColorScheme() {
		return barColorScheme;
	}

	public void setBarColorScheme(GanttBarColorScheme barColorScheme) {
		this.barColorScheme = barColorScheme == null ? GanttBarColorScheme.DEFAULT : barColorScheme;
		repaint();
	}

	/** The active Task Path highlight, or null when none is shown. */
	public TaskPathAnalyzer.Kind getTaskPathKind() {
		return taskPathKind;
	}

	/** Tasks covered by the active Task Path highlight (never contains the selection itself). */
	public Set<Task> getTaskPathTasks() {
		return taskPathTasks;
	}

	/**
	 * Switches the Task Path highlight on for the given selection, or off when {@code kind} is null.
	 * Callers pass the selection again whenever it changes so the highlight follows it.
	 */
	/** Opens the Format Bar dialog (the one of the bar context menu) for a task. */
	public void showFormatBarDialog(Task task) {
		if (task != null)
			GanttBarFormatDialog.show(this, this, task);
	}

	public void setTaskPath(TaskPathAnalyzer.Kind kind, java.util.Collection<? extends Task> selection) {
		this.taskPathKind = kind;
		this.taskPathTasks = kind == null || selection == null || selection.isEmpty()
				? Collections.emptySet()
				: Collections.unmodifiableSet(TaskPathAnalyzer.path(selection, kind));
		repaint();
	}

	public boolean isProgressLineEnabled() {
		Project project = getProject();
		ProgressLineSettings settings = project == null ? null : project.getProgressLineSettings();
		return settings == null ? legacyProgressLineEnabled : settings.isVisible();
	}

	/** View-local fallback only for projects without native progress-line settings. */
	public boolean isLegacyProgressLineEnabled() {
		return legacyProgressLineEnabled;
	}

	public void setProgressLineEnabled(boolean progressLineEnabled) {
		this.legacyProgressLineEnabled = progressLineEnabled;
		repaint();
	}

	public boolean isGridLinesVisible() {
		return gridLinesVisible;
	}

	public void setGridLinesVisible(boolean visible) {
		this.gridLinesVisible = visible;
		repaint();
	}

	public Color getGridLineColor() {
		if (customGridLineColor != null) return customGridLineColor;
		if (getUI() != null && getUI().getGraphRenderer() instanceof GanttRenderer ganttRenderer) {
			GanttColorPalette palette = ganttRenderer.getPalette();
			if (palette != null) {
				return palette.getGridLine();
			}
		}
		return FlatUiSupport.tableGridColor();
	}

	public void setGridLineColor(Color color) {
		customGridLineColor = color;
		repaint();
	}
	@Override public boolean isProjectStartLineVisible() { return projectStartLineVisible; }
	@Override public void setProjectStartLineVisible(boolean visible) { projectStartLineVisible = visible; repaint(); }
	@Override public boolean isStatusDateLineVisible() { return statusDateLineVisible; }
	@Override public void setStatusDateLineVisible(boolean visible) { statusDateLineVisible = visible; repaint(); }
	@Override public boolean isCurrentDateLineVisible() { return currentDateLineVisible; }
	@Override public void setCurrentDateLineVisible(boolean visible) { currentDateLineVisible = visible; repaint(); }
	@Override public int getProjectLineStyle() { return projectLineStyle; }
	@Override public void setProjectLineStyle(int style) { projectLineStyle = style; repaint(); }
	@Override public int getStatusDateLineStyle() { return statusDateLineStyle; }
	@Override public void setStatusDateLineStyle(int style) { statusDateLineStyle = style; repaint(); }
	@Override public Color getProjectLineColor() { return projectLineColor; }
	@Override public void setProjectLineColor(Color color) { projectLineColor = color; repaint(); }
	@Override public Color getStatusDateLineColor() { return statusDateLineColor; }
	@Override public void setStatusDateLineColor(Color color) { statusDateLineColor = color; repaint(); }
	@Override public Color getCurrentDateLineColor() { return currentDateLineColor; }
	@Override public void setCurrentDateLineColor(Color color) { currentDateLineColor = color; repaint(); }
	@Override public int getCurrentDateLineStyle() { return currentDateLineStyle; }
	@Override public void setCurrentDateLineStyle(int style) { currentDateLineStyle = style; repaint(); }
	@Override public boolean isTimescaleMajorLineVisible() { return timescaleMajorLineVisible; }
	@Override public void setTimescaleMajorLineVisible(boolean visible) { timescaleMajorLineVisible = visible; repaint(); }
	@Override public boolean isTimescaleMinorLineVisible() { return timescaleMinorLineVisible; }
	@Override public void setTimescaleMinorLineVisible(boolean visible) { timescaleMinorLineVisible = visible; repaint(); }
	@Override public boolean isNonWorkingBoundaryVisible() { return nonWorkingBoundaryVisible; }
	@Override public void setNonWorkingBoundaryVisible(boolean visible) { nonWorkingBoundaryVisible = visible; repaint(); }
	@Override public int getTimescaleMajorLineStyle() { return timescaleMajorLineStyle; }
	@Override public void setTimescaleMajorLineStyle(int style) { timescaleMajorLineStyle = style; repaint(); }
	@Override public int getTimescaleMinorLineStyle() { return timescaleMinorLineStyle; }
	@Override public void setTimescaleMinorLineStyle(int style) { timescaleMinorLineStyle = style; repaint(); }
	@Override public int getNonWorkingBoundaryStyle() { return nonWorkingBoundaryStyle; }
	@Override public void setNonWorkingBoundaryStyle(int style) { nonWorkingBoundaryStyle = style; repaint(); }
	@Override public Color getTimescaleMajorLineColor() { return timescaleMajorLineColor; }
	@Override public void setTimescaleMajorLineColor(Color color) { timescaleMajorLineColor = color; repaint(); }
	@Override public Color getTimescaleMinorLineColor() { return timescaleMinorLineColor; }
	@Override public void setTimescaleMinorLineColor(Color color) { timescaleMinorLineColor = color; repaint(); }
	@Override public Color getNonWorkingBoundaryColor() { return nonWorkingBoundaryColor; }
	@Override public void setNonWorkingBoundaryColor(Color color) { nonWorkingBoundaryColor = color; repaint(); }

	private boolean trackingBarStyle;

	@Override
	public GanttViewSettings getViewSettings() {
		GanttRenderer renderer = getUI() instanceof GanttUI ganttUi ? ganttUi.getGanttRenderer() : null;
		return new GanttViewSettings(gridLinesVisible, customGridLineColor,
				projectStartLineVisible, projectLineStyle, projectLineColor,
				statusDateLineVisible, statusDateLineStyle, statusDateLineColor,
				currentDateLineVisible, currentDateLineStyle, currentDateLineColor,
				timescaleMajorLineVisible, timescaleMajorLineStyle, timescaleMajorLineColor,
				timescaleMinorLineVisible, timescaleMinorLineStyle, timescaleMinorLineColor,
				nonWorkingBoundaryVisible, nonWorkingBoundaryStyle, nonWorkingBoundaryColor,
				baselineVisible, criticalTasksVisible, slackVisible, slippageVisible,
				ccpmBuffersVisible, lateTasksVisible, taskPathKind, taskPathTasks,
				trackingBarStyle, barColorScheme, formatViewName,
				isProgressLineEnabled(), annotationFieldId, annotationPosition,
				renderer == null ? null : renderer.getDefaultTaskBarColor(),
				renderer == null ? null : renderer.getDefaultMilestoneShape());
	}

	/** The part of the chart on screen; the date range of recurring progress lines. */
	@Override
	public Rectangle getVisibleChartBounds() {
		return getVisibleRect();
	}

	public boolean isTrackingBarStyle() { return trackingBarStyle; }

	public void setTrackingBarStyle(boolean selected) {
		trackingBarStyle = selected;
		repaint();
	}

	public String getFormatViewName() {
		return formatViewName;
	}

	public void setTrackingView(boolean tracking) {
		formatViewName = tracking
				? GanttBarFormatOverrides.TRACKING_VIEW
				: GanttBarFormatOverrides.STANDARD_VIEW;
		repaint();
	}

	public BarFormat getBarFormat(Task task) {
		if (task == null)
			return BarFormat.automatic();
		return project.getGanttBarFormatOverrides().get(formatViewName, task.getUniqueId());
	}

	/**
	 * Returns the colors currently used to paint this task, including automatic
	 * palette colors and any individual overrides. UI previews must use this
	 * instead of a fixed fallback color.
	 */
	/** Rightmost pixel the labels right of the bars need when times map to x through {@code toX}. */
	public double barLabelRightEdge(int clipWidth, java.util.function.DoubleUnaryOperator toX) {
		return getUI() instanceof GanttUI ganttUi
				? ganttUi.getGanttRenderer().barLabelRightEdge(clipWidth, toX) : Double.NEGATIVE_INFINITY;
	}

	public GanttRenderer.DisplayedBarColors getDisplayedBarColors(Task task) {
		if (getUI() instanceof GanttUI ganttUi)
			return ganttUi.getGanttRenderer().resolveDisplayedBarColors(task);
		return new GanttRenderer.DisplayedBarColors(
				BarColorField.DEFAULT_BAR_RGB,
				BarColorField.DEFAULT_BAR_RGB,
				BarColorField.DEFAULT_BAR_RGB);
	}

	public void setDefaultTaskBarColor(Integer rgb) {
		if (getUI() instanceof GanttUI ganttUi)
			ganttUi.getGanttRenderer().setDefaultTaskBarColor(rgb);
	}

	public void setDefaultMilestoneShape(String shapeName) {
		if (getUI() instanceof GanttUI ganttUi) {
			ganttUi.getGanttRenderer().setDefaultMilestoneShape(shapeName);
		repaint();
		}
	}

	public void applyBarFormat(Task task, BarFormat format) {
		if (task == null || project.isReadOnly())
			return;
		BarFormat normalized = format == null ? BarFormat.automatic() : format;
		BarFormat previous = getBarFormat(task);
		if (Objects.equals(previous, normalized))
			return;
		setBarFormat(task, normalized);
		if (project.getUndoController() != null) {
			project.getUndoController().getEditSupport().postEdit(
					new BarFormatEdit(this, task.getUniqueId(), formatViewName, previous, normalized));
		}
		GraphicManager manager = GraphicManager.getInstance(this);
		if (manager != null && manager.getCurrentFrame() != null)
			manager.getCurrentFrame().refreshUndoButtons();
	}

	private void setBarFormat(Task task, BarFormat format) {
		project.getGanttBarFormatOverrides().set(formatViewName, task.getUniqueId(), format);
		project.setDirty(true);
		repaint();
	}

	private void setBarFormat(long taskUniqueId, String viewName, BarFormat format) {
		project.getGanttBarFormatOverrides().set(viewName, taskUniqueId, format);
		project.setDirty(true);
		repaint();
	}

	private static final class BarFormatEdit extends AbstractUndoableEdit {
		private static final long serialVersionUID = 1L;
		private final Gantt gantt;
		private final long taskUniqueId;
		private final String viewName;
		private final BarFormat before;
		private final BarFormat after;

		private BarFormatEdit(Gantt gantt, long taskUniqueId, String viewName, BarFormat before, BarFormat after) {
			this.gantt = gantt;
			this.taskUniqueId = taskUniqueId;
			this.viewName = viewName;
			this.before = before;
			this.after = after;
		}

		@Override
		public String getPresentationName() {
			return Messages.getString("Gantt.FormatBar.title");
		}

		@Override
		public void undo() {
			super.undo();
			gantt.setBarFormat(taskUniqueId, viewName, before);
		}

		@Override
		public void redo() {
			super.redo();
			gantt.setBarFormat(taskUniqueId, viewName, after);
		}
	}

	public void updateSize(){
		((GraphUI) ui).updateShapes();
		synchronizeViewportSize();
		revalidate();
	}

	public void synchronizeViewportSize() {
		var parent = getParent();
		if (parent instanceof JViewport viewport) {
			int height = getScrollableHeight(viewport.getExtentSize().height);
			viewport.setViewSize(new Dimension(getDrawingWidth(), height));
			setPreferredSize(new Dimension(getDrawingWidth(), height));
			clampViewportPosition(viewport, height);
			return;
		}
		setPreferredSize(new Dimension(getDrawingWidth(), getScrollableHeight(getVisibleRect().height)));
	}

	private int getDrawingWidth() {
		var coord = getCoord();
		return coord == null ? 0 : (int) Math.ceil(coord.getWidth());
	}

	public int getScrollableHeight(int viewportHeight) {
		RowHeights rowHeights = ((GanttModel)model).getRowHeights();
		int rowCount = getCache() == null ? 0 : knownRowCount(getCache().getSize(), rowHeights);
		int bufferedRowsHeight = rowHeights.totalHeight(rowCount) + BOTTOM_SCROLL_BUFFER_ROWS * getRowHeight();
		return Math.max(viewportHeight, bufferedRowsHeight);
	}

	/**
	 * Schedule events can fire while the cache's visible nodes are updated but the projection that
	 * RowHeights is bound to is not yet republished; only rows RowHeights knows can be measured.
	 */
	static int knownRowCount(int cacheRowCount, RowHeights rowHeights) {
		return Math.min(cacheRowCount, rowHeights.getRowCount());
	}

	public void clampViewportPosition(JViewport viewport, int viewHeight) {
		Point position = viewport.getViewPosition();
		int maxY = Math.max(0, viewHeight - viewport.getExtentSize().height);
		if (position.y > maxY) {
			position.y = maxY;
			viewport.setViewPosition(position);
		}
	}

	public Rectangle getGanttBounds(){
		return getDrawingBounds();
	}
	public boolean useTextures() {
		return true;
	}
	public Rectangle getPrintBounds() {
		return null;
	}
	public void setPrintBounds(Rectangle printBounds) {
	}
	public int getPrintCols() {
		return 0;
	}
	public int getPrintRows() {
		return 0;
	}


	public void scrollToTask(HasStartAndEnd interval,boolean automatic){
		var coord = getCoord();
		if (interval == null || coord == null) {
			return;
		}
		// A task outside the browsing range must be reachable: grow the range first.
		coord.ensureRangeIncludes(interval.getStart(), SCROLL_RANGE_MARGIN_DAYS);
		var start = coord.toX(interval.getStart());
		var end = coord.toX(interval.getEnd());
		var visible = getVisibleRect();
		if (automatic && isAlreadyVisible(visible, start, end))
			return; //already visible

		var parent = getParent();
		if (parent instanceof JViewport viewport) {
			var position = viewport.getViewPosition();
			position.x = scrollToTaskViewX(start, viewport.getExtentSize().width,
					Math.max(getWidth(), getDrawingWidth()));
			viewport.setViewPosition(position);
		}
	}

	/**
	 * Left edge for "Scroll to Task": the task start sits {@link #AUTO_SCROLL_LEFT_PADDING}
	 * pixels from the left edge (flush at 0 for tasks near the beginning), clamped to the
	 * scrollable range.
	 */
	static int scrollToTaskViewX(double startX, int extentWidth, int viewWidth) {
		int max = Math.max(0, viewWidth - extentWidth);
		int x = startX < AUTO_SCROLL_START_THRESHOLD ? 0 : (int) Math.ceil(startX) - AUTO_SCROLL_LEFT_PADDING;
		return Math.max(0, Math.min(max, x));
	}

	/**
	 * Scrolls the timescale horizontally so that {@code date} is centred in the
	 * visible chart area. The timescale is not bounded by the project: the
	 * browsing range grows first, so the date can be centred even when it lies
	 * near or outside the range the chart currently shows (#1595).
	 *
	 * @return true when the chart is hosted in a viewport and was positioned
	 */
	public boolean scrollToDate(long date) {
		var coord = getCoord();
		if (coord == null || !(getParent() instanceof JViewport viewport)) {
			return false;
		}
		int extentWidth = viewport.getExtentSize().width;
		// The view is resized to the grown range before the position is set.
		growRangeToCentre(coord, date, extentWidth);
		synchronizeViewportSize();
		int x = centredViewX(coord.toX(date), extentWidth, Math.max(getWidth(), getDrawingWidth()));
		if (viewport.getParent() instanceof ScaledScrollPane pane) {
			// Replaces any left-edge restore the range change left pending.
			pane.scrollToViewX(x);
		} else {
			var position = viewport.getViewPosition();
			position.x = x;
			viewport.setViewPosition(position);
		}
		return true;
	}

	/** Grows the browsing range so that half a viewport fits on each side of {@code date}. */
	static void growRangeToCentre(CoordinatesConverter coord, long date, int extentWidth) {
		double dateX = coord.toX(date);
		double half = Math.max(0, extentWidth) / 2.0;
		long before = (long) Math.floor(coord.toTime(dateX - half));
		long after = (long) Math.ceil(coord.toTime(dateX + half));
		coord.ensureRangeIncludes(before, SCROLL_RANGE_MARGIN_DAYS);
		coord.ensureRangeIncludes(after, SCROLL_RANGE_MARGIN_DAYS);
	}

	static int centredViewX(double dateX, int extentWidth, int viewWidth) {
		int max = Math.max(0, viewWidth - extentWidth);
		long x = Math.round(dateX - extentWidth / 2.0);
		return (int) Math.max(0, Math.min(max, x));
	}

	/** Keep the pointer date when possible, without pulling off-screen work into view. */
	public double wheelZoomDate(Rectangle visible, int cursorX) {
		var coord = getCoord();
		double cursorDate = coord.toTime(cursorX);
		var cache = getCache();
		if (cache == null || visible.isEmpty() || cursorX < visible.x || cursorX >= visible.getMaxX())
			return cursorDate;

		class Nearest {
			double date = cursorDate;
			double distance = Double.POSITIVE_INFINITY;

			void consider(ScheduleInterval interval) {
				long start = interval.getStart();
				long end = interval.getEnd();
				if (end < start || !isAlreadyVisible(visible, coord.toX(start), coord.toX(end)))
					return;
				double candidate = Math.clamp(cursorDate, start, end);
				double delta = Math.abs(coord.toX(candidate) - cursorX);
				if (delta < distance || (delta == distance && candidate < date)) {
					date = candidate;
					distance = delta;
				}
			}
		}
		var nearest = new Nearest();
		int count = knownRowCount(cache.getSize(), getRowHeights());
		int last = Math.min(count - 1, getRow(visible.getMaxY() - 1));
		for (int row = Math.max(0, getRow(visible.y)); row <= last; row++) {
			if (cache.getElementAt(row) instanceof GraphicNode node && node.isSchedule())
				node.consumeIntervals(nearest::consider);
			if (nearest.date == cursorDate && Double.isFinite(nearest.distance))
				break;
		}
		return nearest.date;
	}

	/** A bar touching an edge of the visible area without any drawn width is not visible. */
	static boolean isAlreadyVisible(Rectangle visible, double start, double end) {
		return (start >= visible.x && start < visible.x + visible.width)
				|| (end > visible.x && end <= visible.x + visible.width)
				|| (start < visible.x && end > visible.x + visible.width);
	}
	public boolean isLeftPartVisible() {
		return true;
	}
	public boolean isRightPartVisible() {
		return true;
	}
	public void setLeftPartVisible(boolean visible){}
	public void setRightPartVisible(boolean visible){}
	public boolean isSupportLeftAndRightParts(){return false;}
	public void setSupportLeftAndRightParts(boolean supports){}
	public GraphParams createSafePrintCopy(){return this;}


}

