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

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.AffineTransform;
import java.awt.geom.GeneralPath;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.geom.Rectangle2D;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.Calendar;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import java.util.HashSet;
import java.util.Set;
import java.util.Collections;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JComponent;


import com.microproject.ui.view.link_routing.GanttLinkRouting;
import com.microproject.ui.view.graph.GraphParams;
import com.microproject.ui.view.TaskFontStyle;
import com.microproject.ui.view.TexturedShapeRenderer;
import com.microproject.ui.view.graph.GraphRenderer;
import com.microproject.ui.view.model.cache.GraphicDependency;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.RevisionedProjectionIndex;
import com.microproject.ui.view.timescale.CoordinatesConverter;
import com.microproject.ui.view.views.RowHeights;
import com.microproject.field.Field;
import com.microproject.configuration.Configuration;
import com.microproject.schedule.IntervalConsumer;
import com.microproject.schedule.ScheduleIntervalGenerator;
import com.microproject.view.configuration.BarFormat;
import com.microproject.view.configuration.BarStyles;
import com.microproject.view.configuration.GanttBarFormatOverrides;
import com.microproject.view.configuration.GraphicConfiguration;
import com.microproject.view.configuration.TexturedShape;
import com.microproject.view.configuration.shape.PredefinedPaint;
import com.microproject.node.transform.TransformList;
import com.microproject.node.transform.CommonTransform;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyType;
import com.microproject.schedule.ScheduleInterval;
import com.microproject.schedule.Schedule;
import com.microproject.model.task.Project;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Task;
import com.microproject.model.task.TaskPathAnalyzer;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.timescale.TimeInterval;
import com.microproject.timescale.TimeIterator;
import com.microproject.util.DateTime;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.util.GanttColorPalette;
import com.microproject.ui.util.GanttProgress;
import com.microproject.ui.util.DateFieldSupport;
import com.microproject.ui.util.MicrosoftProjectGanttPalette;
import com.microproject.ui.util.MicrosoftProjectGanttTheme;
import com.microproject.ui.privacy.PrivacyDisplayMode;

public class GanttRenderer extends GraphRenderer implements Serializable {
	/**
	 *
	 */
	private static final long serialVersionUID = -7437190083991277084L;
	private static final Logger logger = Logger.getLogger(GanttRenderer.class.getName());
	private static final Stroke PROGRESS_LINE_STROKE = new BasicStroke(2.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
	private static final Stroke PROGRESS_LINE_HALO_STROKE = new BasicStroke(4.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
	private static final Stroke PROGRESS_BAR_STROKE = new BasicStroke(1.25f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
	private static final Stroke SPLIT_CONNECTOR_STROKE = new BasicStroke(1.0f, BasicStroke.CAP_BUTT,
			BasicStroke.JOIN_MITER, 10.0f, new float[] { 1.5f, 2.5f }, 0.0f);
	private static final int PROGRESS_LINE_POINT_SIZE = 6;
	protected NodeRenderer nodeRenderer = new NodeRenderer();
	protected LinkRenderer linkRenderer = new LinkRenderer();
	protected AnnotationRenderer annotationRenderer = new AnnotationRenderer();
	private transient CriticalChainService ccpmService;
	private transient Project ccpmProject;
	private transient CriticalChainService.Baseline ccpmBaseline;
	private transient CriticalChainService.Analysis ccpmAnalysis;
	private transient Set<Long> ccpmTaskIds = Set.of();

    protected GraphicConfiguration config;
    protected JComponent container;
	protected GanttColorPalette palette = new MicrosoftProjectGanttPalette();
	private Integer defaultTaskBarColor;

	/** Colors resolved exactly as an automatically formatted task bar is painted. */
	public record DisplayedBarColors(Integer startRgb, Integer middleRgb, Integer endRgb) {
	}


	public GanttRenderer(){
		super();
		config=GraphicConfiguration.getInstance();
	}
	public GanttRenderer(GraphParams graphInfo){
		super(graphInfo);
		config=GraphicConfiguration.getInstance();
		container=graphInfoContainer(container);
	}

	static Font resolveTaskAnnotationFont(Object task, Font fallback) {
		return TaskFontStyle.resolveFont(task, fallback);
	}

    private Color getProgressLineColor() {
        return palette.getProjectLineColor();
    }
    
    private Color getProgressLineHaloColor() {
        return palette.getChartBackground();
    }

	private void enablePaintHints(Graphics2D g2) {
		FlatUiSupport.enableAntialiasing(g2);
	}

	private boolean isTextureEnabled() {
		return graphInfo != null && graphInfo.useTextures();
	}

    private Schedule getSchedule(Object impl) {
        if (impl instanceof Schedule)
            return (Schedule)impl;
        return null;
    }

	private Object getNodeImpl(GraphicNode node) {
		return node == null || node.getNode() == null ? null : node.getNode().getImpl();
	}
    
    /**
     * Get the current color palette.
     */
    public GanttColorPalette getPalette() {
        return palette;
    }
    
    /**
     * Set the color palette for Gantt rendering.
     */
    public void setPalette(GanttColorPalette palette) {
        if (palette != null) {
            this.palette = palette;
        }
    }

	public void setDefaultTaskBarColor(Integer rgb) {
		defaultTaskBarColor = rgb == null ? null : Integer.valueOf(rgb.intValue() & 0x00ffffff);
	}

	private String defaultMilestoneShape;

	public void setDefaultMilestoneShape(String shapeName) {
		defaultMilestoneShape = GanttRendererSupport.resolveMilestoneShapeName(null, shapeName);
	}

	public Integer getDefaultTaskBarColor() { return defaultTaskBarColor; }

	public DisplayedBarColors resolveDisplayedBarColors(Task task) {
		if (task == null)
			return new DisplayedBarColors(BarColorField.DEFAULT_BAR_RGB, BarColorField.DEFAULT_BAR_RGB,
					BarColorField.DEFAULT_BAR_RGB);
		BarFormat format = resolveMainBarFormat(task);
		Color middle = resolveEffectiveTaskBarColor(task, false, null, task);
		Color endpoint = format != null && GanttBarSupport.shouldUseUniformEndpointColor(format)
				? middle
				: palette.getAccentColor(format, middle, task);
		GanttBarFormatOverrides.BarFormat individual = graphInfo instanceof Gantt gantt
				&& GanttBarSupport.isIndividuallyFormattable(format)
				? gantt.getBarFormat(task)
				: GanttBarFormatOverrides.BarFormat.automatic();
		return new DisplayedBarColors(
				individual.getStartRgb() == null ? endpoint.getRGB() & 0x00FFFFFF : individual.getStartRgb(),
				individual.getMiddleRgb() == null ? middle.getRGB() & 0x00FFFFFF : individual.getMiddleRgb(),
				individual.getEndRgb() == null ? endpoint.getRGB() & 0x00FFFFFF : individual.getEndRgb());
	}

	private BarFormat resolveMainBarFormat(Task task) {
		BarStyles barStyles = graphInfo == null ? null : graphInfo.getBarStyles();
		if (barStyles == null)
			return null;
		final BarFormat[] mainFormat = new BarFormat[1];
		barStyles.apply(task, argument -> {
			BarFormat candidate = (BarFormat)argument;
			if (mainFormat[0] == null && candidate.isMain())
				mainFormat[0] = candidate;
		});
		return mainFormat[0];
	}

    private Color resolveTaskFillColor(GraphicNode node, BarFormat format, Schedule schedule) {
		boolean baseline = GanttBarSupport.isBaselineBarFormat(format);
        GanttBarFormatOverrides.BarFormat individualFormat = getIndividualBarFormat(node, format);
		return resolveEffectiveTaskBarColor(getNodeImpl(node), baseline, individualFormat.getMiddleRgb(), schedule);
	}

	/** The one colour resolution shared by painting and {@link #resolveDisplayedBarColors(Task)}. */
	private Color resolveEffectiveTaskBarColor(Object impl, boolean baseline, Integer middleRgb, Schedule schedule) {
		if (!baseline && middleRgb == null) {
			Color viewColor = resolveViewHighlightColor(impl);
			if (viewColor != null)
				return viewColor;
		}
		Integer configuredRgb = defaultTaskBarColor;
		Color criticalColor = palette.getCriticalTaskColor();
		if (graphInfo instanceof Gantt gantt && gantt.getBarColorScheme().getTaskColor() != null) {
			GanttBarColorScheme scheme = gantt.getBarColorScheme();
			configuredRgb = Integer.valueOf(scheme.getTaskColor().getRGB() & 0x00ffffff);
			criticalColor = scheme.getCriticalColor();
		}
		return GanttRendererSupport.resolveTaskBarColor(baseline, isCriticalTask(impl),
				middleRgb, configuredRgb, palette.getStatusColor(schedule, impl),
				palette.getBaselineBarColor(), criticalColor);
    }

	/** Task Path highlight colours, one per kind so the four modes can be told apart. */
	static Color taskPathColor(TaskPathAnalyzer.Kind kind) {
		return switch (kind) {
			case PREDECESSORS -> new Color(0xF2A33A);
			case DRIVING_PREDECESSORS -> new Color(0xC2410C);
			case SUCCESSORS -> new Color(0x3DB5C9);
			case DRIVEN_SUCCESSORS -> new Color(0x7C3AED);
		};
	}

	static final Color LATE_TASK_COLOR = new Color(0xB4237A);

	/** A task is late when it now finishes after its baseline finish. */
	static boolean isLate(Object impl) {
		if (!(impl instanceof NormalTask task) || task.isSummary())
			return false;
		long baselineFinish = task.getBaselineFinishOrZero();
		return baselineFinish > 0L && task.getEnd() > baselineFinish;
	}

	/** Colour forced by this Gantt's Task Path or Late Tasks display, or null when none applies. */
	private Color resolveViewHighlightColor(Object impl) {
		if (!(graphInfo instanceof Gantt gantt) || !(impl instanceof Task task))
			return null;
		if (gantt.getTaskPathKind() != null && gantt.getTaskPathTasks().contains(task))
			return taskPathColor(gantt.getTaskPathKind());
		if (gantt.isLateTasksVisible() && isLate(impl))
			return LATE_TASK_COLOR;
		return null;
	}

	/** False for formats the view switched off (the baseline bars of Baseline). */
	private boolean isFormatDisplayed(BarFormat format) {
		return !(graphInfo instanceof Gantt gantt) || gantt.isBaselineVisible() || !GanttBarSupport.isBaselineBarFormat(format);
	}

	private boolean isCriticalTask(Object impl) {
		if (!(impl instanceof Task task)) return false;
		if (task.isCritical() && (!(graphInfo instanceof Gantt gantt) || gantt.isCriticalTasksVisible())) return true;
		// Resource-constrained CCPM edges are not part of the legacy
		// critical-path flag.  Prefer the document's shared CCPM analysis
		// snapshot, so Gantt, network and buffer status expose one chain.
		Project project = task.getProject();
		if (ccpmService == null) ccpmService = new CriticalChainService();
		CriticalChainService.Settings settings = ccpmService.findSettings(project);
		CriticalChainService.Baseline baseline = ccpmService.findBaseline(project);
		CriticalChainService.Analysis analysis = ccpmService.findAnalysis(project);
		if (project != ccpmProject || baseline != ccpmBaseline || analysis != ccpmAnalysis) {
			ccpmProject = project;
			ccpmBaseline = baseline;
			ccpmAnalysis = analysis;
			ccpmTaskIds = analysis != null ? Set.copyOf(analysis.criticalTaskIds())
				: baseline == null ? Collections.emptySet() : Set.copyOf(baseline.criticalTaskIds());
		}
		return CriticalChainDisplayState.isVisible(project) && settings != null && settings.isEnabled() && baseline != null
			&& ccpmTaskIds.contains(Long.valueOf(task.getUniqueId()));
	}

	private Color resolveTaskFillColor(GraphicNode node, BarFormat format) {
		Object impl = getNodeImpl(node);
		return resolveTaskFillColor(node, format, getSchedule(impl));
	}

	private Color resolveProgressFillColor(GraphicNode node) {
		Object impl = getNodeImpl(node);
		return palette.getProgressFillColor(palette.getStatusColor(getSchedule(impl), impl));
	}

	private Color resolveAccentColor(GraphicNode node, BarFormat format, Color statusColor) {
		return palette.getAccentColor(format, statusColor, getNodeImpl(node));
	}

	private Color resolveAccentColor(GraphicNode node, BarFormat format) {
		Color statusColor = resolveTaskFillColor(node, format);
		return resolveAccentColor(node, format, statusColor);
	}

	private GanttBarFormatOverrides.BarFormat getIndividualBarFormat(GraphicNode node, BarFormat format) {
		Object impl = getNodeImpl(node);
		if (!(graphInfo instanceof Gantt gantt)
				|| !(impl instanceof Task task)
				|| !GanttBarSupport.isIndividuallyFormattable(format))
			return GanttBarFormatOverrides.BarFormat.automatic();
		return gantt.getBarFormat(task);
	}

	private Color resolveEndpointColor(GraphicNode node, BarFormat format, Color defaultColor, boolean start) {
		return GanttRendererSupport.resolveEndpointColor(getIndividualBarFormat(node, format), defaultColor, start);
	}

	private Paint createBarPaint(Color fillColor, Rectangle2D bounds, boolean backgroundLayer) {
		if (fillColor == null || bounds == null)
			return fillColor;
		return palette.createBarPaint(fillColor, bounds, backgroundLayer, isTextureEnabled());
	}

	private Shape drawConfiguredShape(TexturedShape shape, Graphics2D g2, double w, double h, double x, double y, Color fillColor, Color strokeColor, Rectangle2D bounds, boolean backgroundLayer) {
		Paint paint = isTextureEnabled()
				? createBarPaint(fillColor, bounds, backgroundLayer)
				: palette.createBarPaint(fillColor, bounds, backgroundLayer, false);
		return TexturedShapeRenderer.draw(shape, g2, w, h, x, y, paint, strokeColor, isTextureEnabled());
	}

	private void drawIndividualMilestoneShape(String shapeName, Graphics2D g2, double size, double x, double y,
			Color fillColor, Color strokeColor) {
		Shape path = GanttRendererSupport.individualMilestoneShape(shapeName, size, x, y);
		if (path == null)
			return;
		Color oldColor = g2.getColor();
		try {
			g2.setColor(fillColor);
			g2.fill(path);
			g2.setColor(strokeColor);
			g2.draw(path);
		} finally {
			g2.setColor(oldColor);
		}
	}

	private boolean shouldSuppressTaskBarForAssignments(GraphicNode node, BarFormat format) {
		return GanttRendererSupport.shouldSuppressTaskBarForAssignments(
				getNodeImpl(node),
				node != null && node.isSummary(),
				format,
				isAssignmentRowsVisible());
	}

	private boolean shouldSuppressTaskAnnotationForAssignments(GraphicNode node) {
		return GanttRendererSupport.shouldSuppressTaskAnnotationForAssignments(
				getNodeImpl(node),
				node != null && node.isSummary(),
				isAssignmentRowsVisible());
	}

	private boolean isAssignmentRowsVisible() {
		Object transform = TransformList.getInstance("hidden_filters").getTransform("Filter.Gantt");
		return transform instanceof CommonTransform && ((CommonTransform) transform).isShowAssignments();
	}

	void paintTaskCapsuleTrack(Graphics2D g2, Rectangle2D bounds, Color taskColor, Color accentColor,
			double progressRatio, boolean hasIndividualColor) {
		// A chosen middle color styles the task bar, not the progress overlay.
		Color track = progressRatio < 1.0d && !hasIndividualColor
				? palette.getProgressTrackColor(taskColor) : taskColor;
		paintCapsuleBar(g2, bounds, track, accentColor, true);
	}

	private void paintCapsuleBar(Graphics2D g2, Rectangle2D bounds, Color fillColor, Color accentColor, boolean backgroundLayer) {
		if (g2 == null || bounds == null)
			return;

		Paint oldPaint = g2.getPaint();
		Color oldColor = g2.getColor();
		double arc = Math.min(bounds.getHeight(), bounds.getWidth());
		try {
			RoundRectangle2D outer = new RoundRectangle2D.Double(
					bounds.getX(),
					bounds.getY(),
					bounds.getWidth(),
					bounds.getHeight(),
					arc,
					arc);
			Paint outerPaint = createBarPaint(fillColor, bounds, backgroundLayer);
			if (outerPaint instanceof Color)
				g2.setColor((Color)outerPaint);
			else
				g2.setPaint(outerPaint);
			g2.fill(outer);

			if (!backgroundLayer)
				return;

			double inset = Math.max(0.75d, bounds.getHeight() * 0.12d);
			double innerWidth = Math.max(1.0d, bounds.getWidth() - inset * 2.0d);
			double innerHeight = Math.max(1.0d, bounds.getHeight() - inset * 2.0d);
			RoundRectangle2D inner = new RoundRectangle2D.Double(
					bounds.getX() + inset,
					bounds.getY() + inset,
					innerWidth,
					innerHeight,
					Math.min(innerHeight, innerWidth),
					Math.min(innerHeight, innerWidth));
			Paint innerPaint = createBarPaint(fillColor, inner.getBounds2D(), false);
			if (innerPaint instanceof Color)
				g2.setColor((Color)innerPaint);
			else
				g2.setPaint(innerPaint);
			g2.fill(inner);

			g2.setColor(accentColor);
			g2.draw(inner);
		} finally {
			g2.setPaint(oldPaint);
			g2.setColor(oldColor);
		}
	}

	private void paintSummaryBar(Graphics2D g2, Rectangle2D bounds, Color barColor, Color progressColor,
			Color accentColor, double progressRatio) {
		if (g2 == null || bounds == null)
			return;

			Paint oldPaint = g2.getPaint();
			Color oldColor = g2.getColor();
			try {
				Color baseColor = barColor == null ? palette.getProjectLineColor() : barColor;
				Color progressBaseColor = palette.getSummaryProgressColor(progressColor == null ? baseColor : progressColor);
				Color summaryFill = palette.getSummaryBackgroundColor(baseColor);
				Color summaryStroke = accentColor == null ? baseColor : accentColor;
			Rectangle2D backgroundBand = new Rectangle2D.Double(
					bounds.getX(),
					bounds.getY(),
					bounds.getWidth(),
					bounds.getHeight());
			Paint backgroundPaint = createBarPaint(summaryFill, bounds, false);
			if (backgroundPaint instanceof Color)
				g2.setColor((Color)backgroundPaint);
			else
				g2.setPaint(backgroundPaint);
			g2.fill(backgroundBand);

			Rectangle2D progressBounds = GanttBarSupport.summaryProgressBounds(bounds, progressRatio);
			if (progressBounds != null) {
				Rectangle2D progressBand = new Rectangle2D.Double(
						progressBounds.getX(),
						progressBounds.getY(),
						progressBounds.getWidth(),
						progressBounds.getHeight());
				Paint progressPaint = createBarPaint(progressBaseColor, progressBand.getBounds2D(), false);
				if (progressPaint instanceof Color)
					g2.setColor((Color)progressPaint);
				else
					g2.setPaint(progressPaint);
				g2.fill(progressBand);
				paintProgressIndicator(g2, progressBand);
			}

			g2.setColor(summaryStroke);
			g2.draw(backgroundBand);
		} finally {
			g2.setPaint(oldPaint);
			g2.setColor(oldColor);
		}
	}

	static void paintProgressIndicator(Graphics2D g2, Rectangle2D bounds) {
		if (g2 == null || bounds == null || bounds.getWidth() <= 0.0d)
			return;
		Color oldColor = g2.getColor();
		Stroke oldStroke = g2.getStroke();
		try {
			double inset = Math.min(2.0d, bounds.getWidth() / 2.0d);
			double startX = bounds.getX() + inset;
			double endX = Math.max(startX, bounds.getMaxX() - inset);
			g2.setColor(Color.BLACK);
			g2.setStroke(PROGRESS_BAR_STROKE);
			g2.draw(new Line2D.Double(startX, bounds.getCenterY(), endX, bounds.getCenterY()));
		} finally {
			g2.setColor(oldColor);
			g2.setStroke(oldStroke);
		}
	}

	private boolean shouldPaintProgressOverlay(GraphicNode node, BarFormat format) {
		return GanttRendererSupport.shouldPaintProgressOverlay(getNodeImpl(node), format);
	}

	private double progressRatioFor(GraphicNode node) {
		Object impl = getNodeImpl(node);
		return GanttProgress.ratioForObject(impl);
	}

	private static Schedule getScheduleForObject(Object impl) {
		return impl instanceof Schedule ? (Schedule)impl : null;
	}

	private ScheduleInterval plannedIntervalFor(GraphicNode node, BarFormat format) {
		if (node == null || format == null || format.getFromField() == null || format.getToField() == null || graphInfo == null || graphInfo.getCache() == null)
			return null;
		NodeModel nodeModel = graphInfo.getCache().getModel();
		Node modelNode = node.getNode();
		if (nodeModel == null || modelNode == null)
			return null;
		Object startDate = format.getFromField().getValue(modelNode, nodeModel, null);
		Object finishDate = format.getToField().getValue(modelNode, nodeModel, null);
		if (!(startDate instanceof Date) || !(finishDate instanceof Date))
			return null;
		return new ScheduleInterval(((Date)startDate).getTime(), ((Date)finishDate).getTime());
	}

	private void paintVerticalMarkerLine(Graphics2D g2, Rectangle bounds, int x, PredefinedPaint paint) {
		if (x < bounds.getX() || x > bounds.getMaxX())
			return;
		Paint oldPaint = g2.getPaint();
		try {
			g2.setPaint(paint);
			g2.drawLine(x, bounds.y, x, bounds.y + bounds.height);
		} finally {
			g2.setPaint(oldPaint);
		}
	}



	/** Height and offset of one main bar, in this view's local geometry. */
	public record BarShape(double offset, double height, boolean rendered) {}

	private transient java.util.IdentityHashMap<GraphicNode, BarShape> barShapes;
	private transient RevisionedProjectionIndex barsProjection;
	private transient BarStyles barsStyles;
	private transient CoordinatesConverter barsCoord;
	private transient double barsScale;
	private transient long barsOrigin;

	private void prepareBarShapes() {
		GanttParams params = (GanttParams) graphInfo;
		CoordinatesConverter coord = params.getCoord();
		var projection = currentProjection();
		var style = params.getBarStyles();
		double scale = coord == null ? 0 : coord.toDuration(100);
		long origin = coord == null ? 0 : coord.getOrigin();
		if (barShapes == null) barShapes = new java.util.IdentityHashMap<>();
		if (barsProjection != projection || barsStyles != style || barsCoord != coord
				|| barsScale != scale || barsOrigin != origin) {
			barShapes.clear();
			barsProjection = projection;
			barsStyles = style;
			barsCoord = coord;
			barsScale = scale;
			barsOrigin = origin;
		}
	}

	public BarShape barShapeFor(GraphicNode node) {
		prepareBarShapes();
		BarShape cached = barShapes.get(node);
		if (cached != null) return cached;
		int row = barsProjection.rowForNode(node);
		if (row >= 0) {
			cached = computeBarShape(node,row);
			barShapes.put(node,cached);
		}
		return cached == null ? defaultBarShape() : cached;
	}

		private transient BarShape defaultBarShape;
	private BarShape defaultBarShape() {
		if (defaultBarShape == null) defaultBarShape = new BarShape(0, config.getGanttBarHeight(), false);
		return defaultBarShape;
	}

	boolean isBarProjectionCurrent() {
		var cache = graphInfo.getCache();
		if (cache == null) return false;
		var factory = cache.getModel().getDataFactory();
		var projection = cache.getVisibleNodes().getProjectionIndex();
		return !(factory instanceof Project project) || projection.modelRevision() < 0
			|| projection.modelRevision() == project.getMutationState().revision();
	}

	private class NodeRenderer implements Consumer<Object>, IntervalConsumer, Serializable {
		private static final long serialVersionUID = -1348039741030744803L;
		GraphicNode node;
		Graphics2D g2;
		protected GanttBarSingleIntervalGenerator singleIntervalGenerator=new GanttBarSingleIntervalGenerator();
		protected ScheduleInterval interval;
		protected BarFormat format;
		protected int yrow;
		protected int maxLayer=Integer.MAX_VALUE;
		protected int minLayer=0;
		protected double intervalProgressRatio;
		private transient BarShape calculatedBarShape;

		public void initialize(Graphics2D g2, GraphicNode node, int row) {
			this.g2 = g2;
			this.node = node;
			calculatedBarShape = g2 == null ? defaultBarShape() : null;
			RowHeights rowHeights = ((GanttParams)graphInfo).getRowHeights();
			yrow = rowHeights.contentYOf(row);
			setLayers(BarFormat.MIN_FOREGROUND_LAYER,BarFormat.MAX_FOREGROUND_LAYER);
		}

		public int getMaxLayer() {
			return maxLayer;
		}
		public void setMaxLayer(int maxLayer) {
			this.maxLayer = maxLayer;
		}

		public int getMinLayer() {
			return minLayer;
		}
		public void setMinLayer(int minLayer) {
			this.minLayer = minLayer;
		}

		public void setLayers(int minLayer,int maxLayer) {
			this.minLayer = minLayer;
			this.maxLayer = maxLayer;
		}

/**
 * This is the callback which is called from barStyles.apply() below
 */
		public void accept(Object arg0) {
			format = (BarFormat)arg0;
			if (format.getLayer()>maxLayer||format.getLayer()<minLayer) return;
			if (!isFormatDisplayed(format)) return;
			if (shouldSuppressTaskBarForAssignments(node, format)) return;



		    ScheduleIntervalGenerator intervalGenerator;
			if (format.getScheduleIntervalGenerator()==null){
				singleIntervalGenerator.initialize(graphInfo.getCache().getModel(),format.getFromField(),format.getToField());
				intervalGenerator=singleIntervalGenerator;
			}else{
				intervalGenerator=format.getScheduleIntervalGenerator();
			}

			ArrayList<ScheduleInterval> intervals = new ArrayList<ScheduleInterval>();
			intervalGenerator.consumeIntervals(node, new IntervalConsumer() {
				@Override
				public void consumeInterval(ScheduleInterval interval) {
					intervals.add(interval);
				}
			});
			List<ScheduleInterval> displayIntervals = GanttBarSupport.displayIntervals(
					format, intervals, plannedIntervalFor(node, format));
			if (displayIntervals.isEmpty())
				return;
			paintSplitConnectors(displayIntervals);
			List<Double> progressRatios = GanttBarSupport.progressRatiosForIntervals(
					displayIntervals, progressRatioFor(node));
			for (int i = 0; i < displayIntervals.size(); i++) {
				intervalProgressRatio = progressRatios.get(i);
				consumeInterval(displayIntervals.get(i));
			}

		}

		private void paintSplitConnectors(List<ScheduleInterval> displayIntervals) {
			if (g2 == null || !GanttBarSupport.shouldPreserveSplitIntervals(format))
				return;
			List<ScheduleInterval> gaps = GanttBarSupport.splitGaps(displayIntervals);
			if (gaps.isEmpty())
				return;
			CoordinatesConverter coord = ((GanttParams)graphInfo).getCoord();
			double height = format.getRow() == 1 ? config.getGanttBarHeight() : config.getBaselineHeight();
			double y = yrow + config.getGanttBarYOffset() + height / 2.0d;
			Color oldColor = g2.getColor();
			Stroke oldStroke = g2.getStroke();
			try {
				g2.setColor(resolveTaskFillColor(node, format));
				g2.setStroke(SPLIT_CONNECTOR_STROKE);
				for (ScheduleInterval gap : gaps) {
					g2.draw(new Line2D.Double(coord.toX(gap.getStart()), y, coord.toX(gap.getEnd()), y));
				}
			} finally {
				g2.setColor(oldColor);
				g2.setStroke(oldStroke);
			}
		}



		public void consumeInterval(ScheduleInterval interval){
			CoordinatesConverter coord=((GanttParams)graphInfo).getCoord();
			if (interval.getEnd()>100000000000000L){
				// this hasn't happened in years. whatever caused it is fixed, but keeping just in case
				logger.log(Level.SEVERE, "Suspicious gantt interval that could lead to OutOfMemoryError: start={0}, end={1}",
					new Object[] { interval.getStart(), interval.getEnd() });
				return;
			}
			double x=coord.toX(interval.getStart());
			double width=CoordinatesConverter.adaptSmallBarEndX(x,coord.toX(interval.getEnd()),node,config)-x;
			double height;
			double y=yrow+config.getGanttBarYOffset();
			int row=format.getRow();
		    if (row==1){
		    	height=config.getGanttBarHeight();
		    }
		    else{
		    	height=config.getBaselineHeight();
			    y+=config.getGanttBarHeight()+config.getBaselineHeight()*(row-2);
		    }
	    	y+=height/2;

			double dw=height;

			if (format.getMiddle()!=null){
				Color statusColor = resolveTaskFillColor(node, format);
				Color accentColor = resolveAccentColor(node, format, statusColor);
				Rectangle2D barBounds = GanttBarSupport.createCapsuleBarBounds(x, y, width, height);
				Rectangle2D summaryBounds = GanttBarSupport.createSummaryBandBounds(x, y, width, height);

				if (g2==null&&format.isMain()){
					if (format != null && "Bar.summary".equals(format.getId())) {
						calculatedBarShape = new BarShape(summaryBounds.getY()-y+height/2, Math.max(height, summaryBounds.getHeight()), true);
					} else if (GanttBarSupport.shouldUseModernCapsuleBar(format)) {
						calculatedBarShape = new BarShape(0.0d, barBounds.getHeight(), true);
					} else {
						Shape shape=format.getMiddle().toGeneralPath(
								width,
								height,
								x,
								y,
								null);
						Rectangle2D bounds=shape.getBounds2D();
						calculatedBarShape = new BarShape(bounds.getY()-y+height/2, bounds.getHeight(), true);
					}
				}else if (g2 != null){
					double progressRatio = intervalProgressRatio;
					Color progressFillColor = resolveProgressFillColor(node);
					if ("Bar.summary".equals(format.getId()))
						paintSummaryBar(g2, summaryBounds, statusColor, progressFillColor, accentColor, progressRatio);
					else if (GanttBarSupport.shouldUseModernCapsuleBar(format))
						paintTaskCapsuleTrack(g2, barBounds, statusColor, accentColor, progressRatio,
								getIndividualBarFormat(node, format).getMiddleRgb() != null);
					else
						drawConfiguredShape(format.getMiddle(), g2, width, height, x, y, statusColor, accentColor, barBounds, true);

					// draw middle before ends
					if (shouldPaintProgressOverlay(node, format) && !(format != null && "Bar.summary".equals(format.getId()))){
						double progressHeight = config.getGanttProgressBarHeight();
						Rectangle2D progressBounds = GanttBarSupport.progressOverlayBounds(x, y, width, progressHeight, progressRatio);
						if (progressBounds != null) {
							paintCapsuleBar(g2, progressBounds, progressFillColor, accentColor, false);
							paintProgressIndicator(g2, progressBounds);
						}
					}
				}
			}
			if (g2==null) return;

			Color statusColor = resolveTaskFillColor(node, format);
			Color accentColor = resolveAccentColor(node, format, statusColor);
			Color endpointColor = GanttBarSupport.shouldUseUniformEndpointColor(format) ? statusColor : accentColor;
			Color startColor = resolveEndpointColor(node, format, endpointColor, true);
			Color endColor = resolveEndpointColor(node, format, endpointColor, false);
			String milestoneShape = GanttRendererSupport.resolveMilestoneShapeName(
					getIndividualBarFormat(node, format).getMilestoneShapeName(), defaultMilestoneShape);
			if (format.getStart()!=null) {
				if (milestoneShape != null && getNodeImpl(node) instanceof Task task && task.isMilestone())
					drawIndividualMilestoneShape(milestoneShape, g2, dw, x, y, startColor, startColor);
				else
					drawConfiguredShape(format.getStart(), g2, dw, height, x, y, startColor, startColor, new Rectangle2D.Double(x, y - height / 2.0, dw, height), false);
			}
			if (format.getEnd()!=null) drawConfiguredShape(format.getEnd(), g2, dw, height, x+width, y, endColor, endColor, new Rectangle2D.Double(x + width, y - height / 2.0, dw, height), false);


		}

	}

	private class AnnotationRenderer implements Consumer<Object>, Serializable {
		private static final long serialVersionUID = -137778741030744803L;
		protected BarFormat format;
		GraphicNode node;
		Graphics2D g2;
		protected int yrow;
		protected int row;
		FontMetrics fontMetrics;
		Font annotationFont;
		private transient Font cachedUiFont;
		private transient Font cachedPlainFont;
		Set<String> renderedAnnotationKeys;
		boolean annotationRenderedForNode;

		public void initialize(Graphics2D g2, GraphicNode node, int row) {
			this.g2 = g2;
			this.node = node;
			this.row = row;
			RowHeights rowHeights = ((GanttParams)graphInfo).getRowHeights();
			config=((GanttParams)graphInfo).getConfiguration();
			yrow = rowHeights.yOf(row);
			Font uiFont = FlatUiSupport.uiFont();
			if (uiFont != cachedUiFont || cachedPlainFont == null) {
				cachedUiFont = uiFont;
				cachedPlainFont = uiFont.deriveFont(Font.PLAIN);
			}
			annotationFont = resolveTaskAnnotationFont(getNodeImpl(node), cachedPlainFont);
			fontMetrics = g2.getFontMetrics(annotationFont);
			if (renderedAnnotationKeys == null)
				renderedAnnotationKeys = new HashSet<String>();
			else
				renderedAnnotationKeys.clear();
			annotationRenderedForNode = false;
		}

		public void accept(Object arg0) {
			format = (BarFormat)arg0;
			if (shouldSuppressTaskAnnotationForAssignments(node))
				return;
			Field field=resolveAnnotationField(format);
			if (field==null) return;
			if (annotationRenderedForNode)
				return;
			String annotationKey = GanttRendererSupport.annotationKey(field, format);
			if (!renderedAnnotationKeys.add(annotationKey))
				return;
			Object value=getAnnotationValue(field);
			if (value==null) return;
			CoordinatesConverter coord=((GanttParams)graphInfo).getCoord();

			String s = DateFieldSupport.annotationTextFor(value, field);
			if (getNodeImpl(node) instanceof Task task)
				s = PrivacyDisplayMode.annotationText(task, field.getId(), s);
			if (s==null||s.trim().length()==0) return;
			int y=yrow+config.getGanttBarYOffset();//+config.getGanttBarAnnotationYOffset();
			double x0=coord.toX(node.getStart());
			double x1=coord.toX(node.getEnd());
			x1=CoordinatesConverter.adaptSmallBarEndX(x0,x1,node,config);

			int h=config.getGanttBarHeight();
			int annotationOffset = config.getGanttBarAnnotationXOffset();
			Rectangle clipBounds = g2.getClipBounds();
			if (clipBounds == null)
				clipBounds = ((GanttParams)graphInfo).getGanttBounds();
			int estimatedWidth = fontMetrics.stringWidth(s);
			String annotationPosition = graphInfo instanceof Gantt gantt ? gantt.getAnnotationPosition() : null;
			GanttRendererSupport.AnnotationLayout layout = GanttRendererSupport.resolveAnnotationLayout(
					clipBounds, x0, x1, annotationOffset, estimatedWidth, annotationPosition);
			if (layout == null)
				return;
			int x = layout.x;
			int availableWidth = layout.availableWidth;
			String clipped = GanttRendererSupport.clipAnnotationText(fontMetrics, s, availableWidth);
			if (clipped == null || clipped.isEmpty())
				return;
			annotationRenderedForNode = true;
			RowHeights rowHeights = ((GanttParams)graphInfo).getRowHeights();
			int rowHeight = rowHeights.heightOf(row);
			int textTop = yrow + Math.max(0, (rowHeight - fontMetrics.getHeight()) / 2);
			int textBaseline = textTop + fontMetrics.getAscent();
			int clipHeight = Math.min(rowHeight, Math.max(fontMetrics.getHeight() + 2, h + 2));
			Shape originalClip = g2.getClip();
			Font oldFont = g2.getFont();
			Color oldColor = g2.getColor();
			g2.setFont(annotationFont);
			g2.clipRect(x, textTop, availableWidth, clipHeight);
			// Dependency connectors are painted before annotations.  Paint an
			// opaque chart-background strip first so a connector cannot remain
			// visible through the glyphs or obscure the task label (issue #322).
			Color annotationBackground = palette.getChartBackground();
			if (annotationBackground != null) {
				g2.setColor(annotationBackground);
				int backgroundWidth = Math.min(availableWidth, fontMetrics.stringWidth(clipped) + 4);
				g2.fillRect(Math.max(x - 2, clipBounds.x), textTop, backgroundWidth + 2, clipHeight);
			}
			g2.setColor(TaskFontStyle.resolveColor(getNodeImpl(node), GanttRendererSupport.resolveAnnotationColor()));
			g2.drawString(clipped, x, textBaseline);
			restoreClip(g2, originalClip);
			g2.setFont(oldFont);
			g2.setColor(oldColor);
		}

		private Object getAnnotationValue(Field field) {
			Object value=field.getValue(node.getNode(),graphInfo.getCache().getModel(),null);
			if (value!=null) return value;
			Object impl=getNodeImpl(node);
			return impl==null?null:field.getValue(impl,null);
		}

		private Field resolveAnnotationField(BarFormat format) {
			if (graphInfo instanceof Gantt) {
				Gantt gantt = (Gantt) graphInfo;
				if (gantt.isAnnotationHidden()) {
					return null;
				}
				String fieldId = gantt.getAnnotationFieldId();
				if (fieldId != null) {
					return Configuration.getFieldFromId(fieldId);
				}
			}
			return format == null ? null : format.getField();
		}



	}


	private class LinkRenderer implements Consumer<Object>, Serializable {
		private static final long serialVersionUID = -2031158189787837110L;
		protected BarFormat format;
		protected GraphicDependency dependency;
		protected Graphics2D g2;
		protected int predecessorRow;
		protected int successorRow;
		void initialize(Graphics2D g2, GraphicDependency dependency, int predecessorRow, int successorRow) {
			this.g2 = g2;
			this.dependency = dependency;
			this.predecessorRow = predecessorRow;
			this.successorRow = successorRow;
		}


		private double[] extraPoints=new double[3];
		public void accept(Object arg0) {
			format = (BarFormat)arg0;

			GanttLinkRouting routing=(GanttLinkRouting)((GanttParams)graphInfo).getRouting();
			CoordinatesConverter coord=((GanttParams)graphInfo).getCoord();
			    GraphicNode from=dependency.getPredecessor();
			    GraphicNode to=dependency.getSuccessor();
			    DependencyType.Kind type=dependency.getType();
				int fromSign=(type==DependencyType.Kind.SF||type==DependencyType.Kind.SS)?-1:1;
				int toSign=(type==DependencyType.Kind.FS||type==DependencyType.Kind.SS)?-1:1;
				// A milestone has zero scheduled width but is painted as a diamond.
				// Route links from/to that painted edge, rather than its centre, so the
				// subsequent bar paint cannot hide the first segment of the connector.
				double fromHeight = GanttSelectionGeometrySupport.isMilestoneNode(from) ? barShapeFor(from).height() : 0;
				double toHeight = barShapeFor(to).height();
				double fx0=GanttSelectionGeometrySupport.getSelectionStartForNode(from,coord,config,fromHeight);
				double fx1=GanttSelectionGeometrySupport.getSelectionEndForNode(from,coord,config,fromHeight);
				double tx0=GanttSelectionGeometrySupport.getSelectionStartForNode(to,coord,config,toHeight);
				double tx1=GanttSelectionGeometrySupport.getSelectionEndForNode(to,coord,config,toHeight);
				double x0=fromSign<0?fx0:fx1;
				double x1=toSign<0?tx0:tx1;
				RowHeights rowHeights = ((GanttParams)graphInfo).getRowHeights();
				int yOffset=config.getGanttBarYOffset()+config.getGanttBarHeight()/2;
				int y0=rowHeights.contentYOf(predecessorRow);
				int y1=rowHeights.contentYOf(successorRow);
				double y2=Math.max(y0,y1);
				y0+=yOffset;
				y1+=yOffset;

				GeneralPath path = linkPaths.get(dependency);
				if (path == null) {
					path = new GeneralPath();
					linkPaths.put(dependency, path);
				}
				(routing).routePath(path,x0,y0,x1,y1,y2,y1+toHeight/2,y1-toHeight/2,type);



				enablePaintHints(g2);
				Color oldColor=g2.getColor();
				Stroke oldStroke = g2.getStroke();
				Dependency dep = dependency.getDependency();
				if (dep.isDisabled()) g2.setStroke(DISABLED_LINK_STROKE);
				Color linkColor = dep.isCrossProject() ? palette.getExternalLinkColor() : palette.getDependencyLinkColor();
				g2.setColor(linkColor);
				g2.draw(path);
				paintCrossProjectLinkLabel(dep, path, linkColor);

			try {
				if (format.getStart()!=null){
					double theta=routing.getFirstAngle();
					AffineTransform transform=(theta==0)?null:AffineTransform.getRotateInstance(theta,routing.getFirstX(),routing.getFirstY());
					drawLinkArrows(dep,transform,format.getStart(),routing.getFirstX(),routing.getFirstY());
				}
				if (format.getEnd()!=null){
					double theta=routing.getLastAngle();
					AffineTransform transform=(theta==Math.PI||theta==-Math.PI)?null:AffineTransform.getRotateInstance(Math.PI-theta,routing.getLastX(),routing.getLastY());
					drawLinkArrows(dep,transform,format.getEnd(),routing.getLastX(),routing.getLastY());
				}
			} finally {
				if (oldColor!=null) g2.setColor(oldColor);
				if (oldStroke!= null) g2.setStroke(oldStroke);
			}
		}

		private void drawLinkArrows(Dependency dep, AffineTransform transform, TexturedShape shape, double x, double y) {
			Color linkColor = dep.isCrossProject() ? palette.getExternalLinkColor() : palette.getDependencyLinkColor();
			g2.setColor(linkColor);
			TexturedShapeRenderer.draw(shape, g2, shape.getShapeScaleX(), shape.getShapeScaleY(), x, y,
					transform, linkColor, linkColor, useTextures());
		}

		/** Labels external connectors so equal task names stay understandable in the Gantt itself. */
		private void paintCrossProjectLinkLabel(Dependency dep, GeneralPath path, Color linkColor) {
			String label = crossProjectLinkLabel(dep);
			if (label.isEmpty()) return;
			Rectangle bounds = path.getBounds();
			Font oldFont = g2.getFont();
			Font labelFont = oldFont.deriveFont(Math.max(9F, oldFont.getSize2D() - 1F));
			g2.setFont(labelFont);
			FontMetrics metrics = g2.getFontMetrics(labelFont);
			g2.setColor(linkColor.darker());
			g2.drawString(label, bounds.x + 3, Math.max(metrics.getAscent(), bounds.y - 3));
			g2.setFont(oldFont);
		}
	}

	private PredefinedPaint linePattern(int style, Color foreground, Color background) {
		PredefinedPaint pattern = style == 7 ? PredefinedPaint.DOT_LINE2
			: style == 6 ? PredefinedPaint.DOT_LINE : style == 5 ? PredefinedPaint.DASH_LINE
			: PredefinedPaint.SOLID;
		return new PredefinedPaint(pattern, foreground, background);
	}

	static String crossProjectLinkLabel(Dependency dependency) {
		if (dependency == null || !dependency.isCrossProject()) return "";
		Task predecessor = (Task) dependency.getPredecessor();
		Project project = predecessor.getOwningProject() == null ? predecessor.getProject() : predecessor.getOwningProject();
		String projectName = project == null || project.getName() == null ? "" : project.getName();
		String taskName = predecessor.getName() == null ? "" : predecessor.getName();
		if (project != null && PrivacyDisplayMode.isMasked(project)) {
			projectName = PrivacyDisplayMode.projectName(project);
			taskName = PrivacyDisplayMode.taskName(predecessor);
		}
		return projectName.isBlank() ? taskName : projectName + ": " + taskName;
	}


	public void updateShapes(ListIterator nodeIterator){

    	Rectangle bounds = ((GanttParams)graphInfo).getGanttBounds();
    	CoordinatesConverter coord=((GanttParams)graphInfo).getCoord();
    	if (coord==null) return;
		RowHeights rowHeights = ((GanttParams)graphInfo).getRowHeights();
		if (rowHeights.getRowCount() == 0) return;

		int i0 = rowHeights.rowAt((int)bounds.getY());
		int i1 = rowHeights.rowAt((int)bounds.getMaxY()) + 1;

		GraphicNode node;
		@SuppressWarnings("unchecked")
		ListIterator<GraphicNode> i=((GanttParams)graphInfo).getCache().getIterator(i0);
		while (i.hasNext()&&i.nextIndex()<i1){
			int row=i.nextIndex();
			node=i.next();
			if (!node.isVoid()) updateShape(node, row);
		}
    }

    public void updateShape(GraphicNode node){
		RevisionedProjectionIndex projection = currentProjection();
		updateShape(node, projection.rowForNode(node));
	}

	private void updateShape(GraphicNode node, int row){
		if (row < 0) return;
		prepareBarShapes();
		var shape = computeBarShape(node, row);
		BarShape previous = barShapes.put(node, shape);
		if (previous != null && !previous.equals(shape)) linkEpoch = null;
	}

	private BarShape computeBarShape(GraphicNode node, int row) {
		if (((GanttParams)graphInfo).getCoord()==null) return defaultBarShape();
		BarStyles barStyles = graphInfo.getBarStyles();
		if (barStyles == null) return defaultBarShape();
		nodeRenderer.initialize(null,node,row);
		barStyles.apply(node.getNode().getImpl(),nodeRenderer);
		return nodeRenderer.calculatedBarShape;

	}

	public void paintNode(Graphics2D g2,GraphicNode node, boolean background){
		paintNode(g2, node, background, currentProjection());
	}

	private void paintNode(Graphics2D g2, GraphicNode node, boolean background,
			RevisionedProjectionIndex projection) {
		int row = projection.rowForNode(node);
		if (row < 0) return;
		BarStyles barStyles = graphInfo.getBarStyles();
		if (barStyles == null) return;
		enablePaintHints(g2);
		nodeRenderer.initialize(g2,node,row);

		if (background)
			nodeRenderer.setLayers(BarFormat.MIN_BACKGROUND_LAYER,BarFormat.MAX_BACKGROUND_LAYER);
		else nodeRenderer.setLayers(BarFormat.MIN_FOREGROUND_LAYER,BarFormat.MAX_FOREGROUND_LAYER);
		barStyles.apply(node.getNode().getImpl(),nodeRenderer);

	}

	public void paintAnnotation(Graphics2D g2,GraphicNode node){
		paintAnnotation(g2, node, currentProjection());
	}

	private void paintAnnotation(Graphics2D g2, GraphicNode node, RevisionedProjectionIndex projection) {
		int row = projection.rowForNode(node);
		if (row < 0) return;
		BarStyles barStyles = graphInfo.getBarStyles();
		if (barStyles == null) return;
		enablePaintHints(g2);
		annotationRenderer.initialize(g2,node,row);
		barStyles.apply(node.getNode().getImpl(),annotationRenderer,false,true,false, false);
	}

	public void paintHorizontalLine(Graphics2D g2,GraphicNode node){
		if (node == null) return;
		paintHorizontalLine(g2, currentProjection().rowForNode(node));
	}

	private RevisionedProjectionIndex currentProjection() {
		return graphInfo.getCache().getVisibleNodes().getProjectionIndex();
	}

	/** Paints the Gantt-row separator independently of task/bar formatting. */
	void paintHorizontalLine(Graphics2D g2, int row) {
		if (g2 == null || row < 0 || !(graphInfo instanceof GanttParams params)
				|| !params.isGridLinesVisible()) return;
		Rectangle bounds = g2.getClipBounds();
		if (bounds == null) return;
		Color oldColor = g2.getColor();
		try {
			enablePaintHints(g2);
			g2.setColor(graphInfo instanceof Gantt gantt ? gantt.getGridLineColor() : palette.getGridLine());
			int y = params.getRowHeights().yOf(row + 1) - 1;
			g2.drawLine(bounds.x, y, bounds.x + bounds.width, y);
		} finally {
			g2.setColor(oldColor);
		}
	}

	// The dependency cache can share edge elements with another view or with print.
	// Only this renderer owns these coordinates. A clip does not define a new
	// geometry epoch: paths outside a narrow repaint remain valid.
	private record LinkEpoch(RevisionedProjectionIndex projection, BarStyles styles,
			CoordinatesConverter coord, long origin, double scale, RowHeights rows,
			long rowRevision, GanttLinkRouting routing, boolean verticalArrow) { }

	private transient LinkEpoch linkEpoch;
	private transient java.util.IdentityHashMap<GraphicDependency, GeneralPath> linkPaths;

	private void prepareLinkPaths(RevisionedProjectionIndex projection) {
		GanttParams params = (GanttParams) graphInfo;
		var coord = params.getCoord();
		var rows = params.getRowHeights();
		var routing = (GanttLinkRouting) params.getRouting();
		var current = new LinkEpoch(projection, params.getBarStyles(), coord,
			coord == null ? 0 : coord.getOrigin(), coord == null ? 0 : coord.toDuration(100),
			rows, rows.geometryRevision(), routing, routing != null && routing.isVerticalArrow());
		if (linkPaths == null) linkPaths = new java.util.IdentityHashMap<>();
		if (!current.equals(linkEpoch)) {
			linkPaths.clear();
			linkEpoch = current;
		}
	}

	boolean prepareLinkHitTest() {
		if (!isBarProjectionCurrent()) return false;
		prepareLinkPaths(currentProjection());
		return !linkPaths.isEmpty();
	}

	GeneralPath paintedLinkPath(GraphicDependency dependency) {
		return linkPaths.get(dependency);
	}

	/** Returns a detached copy of the path actually painted in this view, if still current. */
	public GeneralPath copyPaintedLinkPath(GraphicDependency dependency) {
		GeneralPath path = prepareLinkHitTest() ? paintedLinkPath(dependency) : null;
		return path == null ? new GeneralPath() : (GeneralPath) path.clone();
	}

	public void paintLink(Graphics2D g2, GraphicDependency dependency){
		var projection = currentProjection();
		prepareLinkPaths(projection);
		paintLink(g2, dependency, projection);
	}

	private void paintLink(Graphics2D g2, GraphicDependency dependency,
			RevisionedProjectionIndex projection){
		BarStyles barStyles = graphInfo.getBarStyles();
		if (barStyles == null) return;
		enablePaintHints(g2);
		GraphicNode predecessor = dependency.getPredecessor();
		GraphicNode successor = dependency.getSuccessor();
		int predecessorRow = predecessor == null ? -1 : projection.rowForNode(predecessor);
		int successorRow = successor == null ? -1 : projection.rowForNode(successor);
		if (predecessorRow < 0 || successorRow < 0) {
			linkPaths.remove(dependency);
			return;
		}
		var oldPath = linkPaths.get(dependency);
		if (oldPath != null) oldPath.reset();
		linkRenderer.initialize(g2,dependency,predecessorRow,successorRow);
		barStyles.apply(dependency,linkRenderer,true,false,false, false);
	}

	/**
	 * A dependency can only contribute pixels near the rows of its two endpoint
	 * tasks. Keep one extra row on either side because the routed connector and
	 * its arrow head may extend beyond an endpoint's bar.
	 */
	static boolean isDependencyPotentiallyVisible(int fromRow, int toRow, int rowHeight, Rectangle clipBounds) {
		if (clipBounds == null || rowHeight <= 0 || fromRow < 0 || toRow < 0) {
			return true;
		}
		long minY = (long) Math.min(fromRow, toRow) * rowHeight - rowHeight;
		long maxY = (long) (Math.max(fromRow, toRow) + 2) * rowHeight;
		long clipMinY = clipBounds.y;
		long clipMaxY = (long) clipBounds.y + clipBounds.height;
		return maxY >= clipMinY && minY <= clipMaxY;
	}

	/**
	 * Same test as {@link #isDependencyPotentiallyVisible(int, int, int, Rectangle)}
	 * but the band is computed from the cumulative row heights, so rows with a
	 * height override (for example wrapped text) are positioned where the bars are.
	 */
	static boolean isDependencyPotentiallyVisible(int fromRow, int toRow, RowHeights rowHeights, Rectangle clipBounds) {
		if (clipBounds == null || rowHeights == null || rowHeights.getDefaultHeight() <= 0 || fromRow < 0 || toRow < 0) {
			return true;
		}
		long minY = rowTop(rowHeights, Math.min(fromRow, toRow) - 1);
		long maxY = rowTop(rowHeights, Math.max(fromRow, toRow) + 2);
		long clipMinY = clipBounds.y;
		long clipMaxY = (long) clipBounds.y + clipBounds.height;
		return maxY >= clipMinY && minY <= clipMaxY;
	}

	private static long rowTop(RowHeights rowHeights, int row) {
		int count = rowHeights.getRowCount();
		int defaultHeight = rowHeights.getDefaultHeight();
		if (row < 0)
			return (long) row * defaultHeight;
		if (row > count)
			return (long) rowHeights.yOf(count) + (long) (row - count) * defaultHeight;
		return rowHeights.yOf(row);
	}

	private void paintChartBackground(Graphics2D g2, Rectangle bounds) {
		if (g2 == null || bounds == null)
			return;
		Paint oldPaint = g2.getPaint();
        g2.setColor(palette.getChartBackground());
		g2.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
		if (oldPaint != null)
			g2.setPaint(oldPaint);
	}

	/**
	 * Highlights the complete calendar row of every selected task, spanning the
	 * full chart width so the selection made in the task table is also visible
	 * in the chart (issue #179). The band is painted before the bars so task
	 * bars and grid lines stay visible on top.
	 */
	void paintSelectedRows(Graphics2D g2, Rectangle bounds) {
		if (g2 == null || bounds == null || !(graphInfo instanceof Gantt gantt))
			return;
		Set<Integer> rows = gantt.getHighlightedRows();
		if (rows == null || rows.isEmpty())
			return;
		RowHeights rowHeights = ((GanttParams) graphInfo).getRowHeights();
		if (rowHeights.getDefaultHeight() <= 0)
			return;
		Color oldColor = g2.getColor();
		try {
			g2.setColor(FlatUiSupport.spreadsheetRangeSelectionBackground());
			var projection = gantt.getCache().getVisibleNodes().getProjectionIndex();
			for (int row : rows) {
				// An insert placeholder can have keyboard focus, but has no task bar to highlight.
				if (row < 0 || row >= projection.size() || projection.nodeAt(row).isVoid())
					continue;
				int y = rowHeights.yOf(row);
				int rowH = rowHeights.heightOf(row);
				if (y + rowH < bounds.y || y > bounds.y + bounds.height)
					continue;
				g2.fillRect(bounds.x, y, bounds.width, rowH);
			}
		} finally {
			g2.setColor(oldColor);
		}
	}

	/**
	 * Slack (thin hatched bar from a task's finish to its late finish) and Slippage (line from the baseline
	 * start to the current start) of the Gantt Chart Format tab; both are view-local overlays.
	 */
	private void paintSlackAndSlippage(Graphics2D g2, RevisionedProjectionIndex projection) {
		if (!(graphInfo instanceof Gantt gantt) || (!gantt.isSlackVisible() && !gantt.isSlippageVisible()))
			return;
		CoordinatesConverter coord = ((GanttParams) graphInfo).getCoord();
		if (coord == null)
			return;
		Color oldColor = g2.getColor();
		Stroke oldStroke = g2.getStroke();
		enablePaintHints(g2);
		int barHeight = config.getGanttBarHeight();
		for (GraphicNode node : nodeList) {
			if (node.isAssignment() || node.getNode() == null || !(node.getNode().getImpl() instanceof Task task))
				continue;
			int row = projection.rowForNode(node);
			if (row < 0)
				continue;
			double top = ((GanttParams) graphInfo).getRowHeights().contentYOf(row) + config.getGanttBarYOffset();
			double centre = top + barHeight / 2.0d;
			if (gantt.isSlackVisible() && !node.isSummary() && !task.isMilestone() && task.getEnd() > 0L
					&& task.getLateFinish() > task.getEnd()) {
				double x0 = coord.toX(task.getEnd());
				double x1 = coord.toX(task.getLateFinish());
				double height = Math.max(3.0d, barHeight / 3.0d);
				g2.setColor(SLACK_COLOR);
				g2.fill(new Rectangle2D.Double(x0, centre - height / 2.0d, Math.max(1.0d, x1 - x0), height));
			}
			if (gantt.isSlippageVisible() && task instanceof NormalTask normal && !node.isSummary()) {
				long baselineStart = normal.getBaselineStartOrZero();
				if (baselineStart > 0L && task.getStart() > 0L && baselineStart != task.getStart()) {
					double x0 = coord.toX(baselineStart);
					double x1 = coord.toX(task.getStart());
					g2.setStroke(SLIPPAGE_STROKE);
					g2.setColor(task.getStart() > baselineStart ? SLIPPAGE_LATE_COLOR : SLIPPAGE_EARLY_COLOR);
					g2.draw(new Line2D.Double(x0, centre, x1, centre));
					g2.fill(new Rectangle2D.Double(x0 - 2.0d, centre - 2.0d, 4.0d, 4.0d));
				}
			}
		}
		if (oldColor != null)
			g2.setColor(oldColor);
		if (oldStroke != null)
			g2.setStroke(oldStroke);
	}

	private static final Color SLACK_COLOR = new Color(0x6B7280, false);
	private static final Color SLIPPAGE_LATE_COLOR = new Color(0xD9372B);
	private static final Color SLIPPAGE_EARLY_COLOR = new Color(0x3C9A4F);
	private static final Stroke SLIPPAGE_STROKE = new BasicStroke(1.5f);

	private void paintProgressLine(Graphics2D g2, RevisionedProjectionIndex projection) {
		if (!(graphInfo instanceof Gantt))
			return;

		Gantt gantt = (Gantt) graphInfo;
		CoordinatesConverter coord = ((GanttParams) graphInfo).getCoord();
		if (coord == null)
			return;
		Project project = coord.getProject();
		com.microproject.model.task.ProgressLineSettings settings = project.getProgressLineSettings();
		java.awt.Rectangle visibleChart = gantt.getVisibleRect();
		long visibleStart = visibleChart.width > 0 ? (long) coord.toTime(visibleChart.x) : coord.getOrigin();
		long visibleEnd = visibleChart.width > 0
			? (long) coord.toTime(visibleChart.x + visibleChart.width) : coord.getEnd();
		java.util.List<Long> referenceDates = !gantt.isProgressLineEnabled()
			? java.util.List.of()
			: settings == null ? java.util.List.of(Long.valueOf(project.getStatusDate()))
				: GanttProgress.progressLineReferenceDates(project, settings, visibleStart, visibleEnd);
		if (referenceDates.isEmpty())
			return;

		Color oldColor = g2.getColor();
		Stroke oldStroke = g2.getStroke();
		for (Long referenceDate : referenceDates) {
			GeneralPath path = createProgressLinePath(projection, referenceDate.longValue());
			if (path == null)
				continue;
			paintProgressLinePath(g2, path, getProgressLineHaloColor(), PROGRESS_LINE_HALO_STROKE);
			paintProgressLinePath(g2, path, getProgressLineColor(), PROGRESS_LINE_STROKE);
			paintProgressLinePoints(g2, projection, referenceDate.longValue());
		}
		if (oldColor != null)
			g2.setColor(oldColor);
		if (oldStroke != null)
			g2.setStroke(oldStroke);
	}

	private void paintProgressLinePath(Graphics2D g2, GeneralPath path, Color color, Stroke stroke) {
		enablePaintHints(g2);
		g2.setColor(color);
		g2.setStroke(stroke);
		g2.draw(path);
	}

	private void paintProgressLinePoints(Graphics2D g2, RevisionedProjectionIndex projection, long referenceDate) {
		CoordinatesConverter coord=((GanttParams)graphInfo).getCoord();
		if (coord == null)
			return;
		int size = PROGRESS_LINE_POINT_SIZE;
		int half = size / 2;
		for (Iterator<GraphicNode> i=nodeList.iterator(); i.hasNext();) {
			GraphicNode node = i.next();
			if (!shouldIncludeInProgressLine(node))
				continue;
			Task task = (Task)node.getNode().getImpl();
			int x = (int)Math.round(getProgressLineX(coord, task, referenceDate));
			int y = (int)Math.round(getProgressLineY(node, projection));
			g2.setColor(getProgressLineHaloColor());
			g2.fillOval(x - half - 1, y - half - 1, size + 2, size + 2);
			g2.setColor(getProgressLineColor());
			g2.fillOval(x - half, y - half, size, size);
		}
	}

	private GeneralPath createProgressLinePath(RevisionedProjectionIndex projection) {
		CoordinatesConverter coord = ((GanttParams) graphInfo).getCoord();
		return createProgressLinePath(projection, coord.getProject().getStatusDate());
	}

	private GeneralPath createProgressLinePath(RevisionedProjectionIndex projection, long referenceDate) {
		CoordinatesConverter coord=((GanttParams)graphInfo).getCoord();
		if (coord == null)
			return null;

		GeneralPath path = null;
		double referenceX = Double.NaN;
		double lastY = Double.NaN;
		int lastRow = -1;
		for (Iterator<GraphicNode> i=nodeList.iterator(); i.hasNext();) {
			GraphicNode node = i.next();
			if (!shouldIncludeInProgressLine(node))
				continue;

			Task task = (Task)node.getNode().getImpl();
			double progressX = getProgressLineX(coord, task, referenceDate);
			double y = getProgressLineY(node, projection);
			if (path == null) {
				path = new GeneralPath();
				referenceX = coord.toX(referenceDate);
				RowHeights rowHeights = ((GanttParams)graphInfo).getRowHeights();
				path.moveTo((float)referenceX, (float)(y - rowHeights.heightOf(projection.rowForNode(node)) / 2.0d));
			}
			path.lineTo((float)progressX, (float)y);
			lastY = y;
			lastRow = projection.rowForNode(node);
		}
		if (path != null) {
			RowHeights rowHeights = ((GanttParams)graphInfo).getRowHeights();
			path.lineTo((float)referenceX, (float)progressLineEndY(rowHeights, lastRow, lastY));
		}
		return path;
	}

	/** End point of the progress line: half of the last included row's height below its centre line. */
	static double progressLineEndY(RowHeights rowHeights, int lastIncludedRow, double lastY) {
		return lastY + rowHeights.heightOf(lastIncludedRow) / 2.0d;
	}

	boolean shouldIncludeInProgressLine(GraphicNode node) {
		if (node == null || !node.isSchedule() || node.isAssignment() || node.getNode() == null)
			return false;

		Object impl = node.getNode().getImpl();
		if (!(impl instanceof Task))
			return false;

		Task task = (Task)impl;
		if (node.isSummary() && !node.isCollapsed())
			return false;
		if (task.isMilestone() || task.isExternal() || task.isSubproject())
			return false;

		long start = task.getStart();
		long end = task.getEnd();
		return start != 0L && end > start;
	}

	double getProgressLineX(CoordinatesConverter coord, Task task) {
		return getProgressLineX(coord, task, getProgressReferenceDate(task));
	}

	double getProgressLineX(CoordinatesConverter coord, Task task, long referenceDate) {
		long progressDate = GanttProgress.progressLineDate(task, referenceDate);
		return coord.toX(progressDate);
	}

	static long getProgressReferenceDate(Task task) {
		Project project = task.getProject();
		return project == null ? 0L : project.getStatusDate();
	}

	double getProgressLineY(GraphicNode node, RevisionedProjectionIndex projection) {
		RowHeights rowHeights = ((GanttParams)graphInfo).getRowHeights();
		int yOffset=config.getGanttBarYOffset()+config.getGanttBarHeight()/2;
		return rowHeights.contentYOf(projection.rowForNode(node))+yOffset;
	}

	double getProgressLineY(GraphicNode node) {
		return getProgressLineY(node, currentProjection());
	}

	protected BarFormat calendarFormat;
	protected Consumer<Object> calendarClosure = arg0 -> calendarFormat = (BarFormat)arg0;
	protected BarFormat getCalendarFormat(){
		calendarFormat=null;
		if (calendarFormat==null){
			BarStyles barStyles = graphInfo.getBarStyles();
			if (barStyles == null) {
				return null;
			}
			barStyles.apply(null,calendarClosure,false,false,true, false);
		}
		return calendarFormat;
	}

	public void paintNonWorkingDays(Graphics2D g2,Rectangle bounds){
		BarFormat calFormat=getCalendarFormat();
		if (calFormat==null) return;
		//non working days
			Color oldColor=g2.getColor();
			Paint oldPaint=g2.getPaint();
			CoordinatesConverter coord=((GanttParams)graphInfo).getCoord();
			Project project=coord.getProject();
			WorkingCalendar wc=(WorkingCalendar)project.getWorkCalendar();

			if (coord.getTimescaleManager().isShowWholeDays()){
				boolean useScale2=coord.getTimescaleManager().getCurrentScaleIndex()==0; //valid only for current time scales
				TimeIterator i=coord.getTimeIterator(bounds.getX(), bounds.getMaxX(),useScale2);
				long startNonworking=-1L,endNonWorking=-1L;
				Calendar cal=DateTime.calendarInstance();

				PredefinedPaint paint=(PredefinedPaint)calFormat.getMiddle().getPaint();//new PredefinedPaint(PredefinedPaint.DOT_LINE,Colors.VERY_LIGHT_GRAY,Color.WHITE);
				TexturedShapeRenderer.applyPaint(g2, paint, useTextures());
				// The stored non-working paint is a light pattern; on a dark chart it
				// glares, so draw a subtle lifted surface tint instead (issue #798).
				if (FlatUiSupport.isDarkTheme())
					g2.setColor(MicrosoftProjectGanttTheme.nonWorkingFill());
				while (i.hasNext()){
					TimeInterval interval=i.next();
					long s=interval.getStart();
					if (CalendarService.getInstance().getDay(wc, s).isWorking()){
						if (startNonworking!=-1L){
							drawNonWorking(g2, startNonworking, endNonWorking, coord, bounds,useScale2);
							startNonworking=endNonWorking=-1L;
						}
					}else{
						if (startNonworking==-1L) startNonworking=s;
						endNonWorking=s;

					}
				}
				if (startNonworking!=-1L){
					drawNonWorking(g2, startNonworking, endNonWorking, coord, bounds,useScale2);
					startNonworking=endNonWorking=-1L;
				}
			}

		if (container!=null){

//Slow with with Java >6

			//project start
			int projectStartX=(int)Math.round(coord.toX(project.getStart()));
			GanttParams lineParams = graphInfo instanceof GanttParams ? (GanttParams) graphInfo : null;
			if (lineParams == null || lineParams.isProjectStartLineVisible()) {
				paintVerticalMarkerLine(g2, bounds, projectStartX,
					linePattern(lineParams == null ? 5 : lineParams.getProjectLineStyle(),
						lineParams != null && lineParams.getProjectLineColor() != null ? lineParams.getProjectLineColor() : palette.getProjectLineColor(), g2.getBackground()));
			}
			paintTimescaleGridLines(g2, bounds, coord);

			//project start
			long statusDate = project.getStatusDate();
			if (statusDate != 0 && (lineParams == null || lineParams.isStatusDateLineVisible())) {
				int statusDateX=(int)Math.round(coord.toX(statusDate));
				paintVerticalMarkerLine(g2, bounds, statusDateX,
						linePattern(lineParams == null ? 7 : lineParams.getStatusDateLineStyle(),
							lineParams != null && lineParams.getStatusDateLineColor() != null ? lineParams.getStatusDateLineColor() : palette.getStatusDateLineColor(), g2.getBackground()));
			}
			long currentDate = project.getCurrentDate();
			if (currentDate != 0 && (lineParams == null || lineParams.isCurrentDateLineVisible())) {
				int currentDateX = (int)Math.round(coord.toX(currentDate));
				paintVerticalMarkerLine(g2, bounds, currentDateX,
					linePattern(lineParams == null ? 7 : lineParams.getCurrentDateLineStyle(), lineParams != null && lineParams.getCurrentDateLineColor() != null ? lineParams.getCurrentDateLineColor() : palette.getProjectLineColor(), g2.getBackground()));
			}


			if (oldColor!=null) g2.setColor(oldColor);
			if (oldPaint!=null) g2.setPaint(oldPaint);

		}
	}

	private void drawNonWorking(Graphics2D g2,long startNonworking,long endNonWorking,CoordinatesConverter coord, Rectangle bounds,boolean userScale2){
		GanttParams params = graphInfo instanceof GanttParams ? (GanttParams) graphInfo : null;
		if (userScale2) endNonWorking=coord.getTimescaleManager().getScale().increment2(endNonWorking);
		else endNonWorking=coord.getTimescaleManager().getScale().increment1(endNonWorking);
		g2.fillRect((int)Math.round(coord.toX(startNonworking)), bounds.y, (int)Math.round(coord.toW(endNonWorking-startNonworking)), bounds.height);
		if (params != null && params.isNonWorkingBoundaryVisible()) {
			Color color = params.getNonWorkingBoundaryColor() == null ? palette.getGridLine() : params.getNonWorkingBoundaryColor();
			PredefinedPaint paint = linePattern(params.getNonWorkingBoundaryStyle(), color, g2.getBackground());
			paintVerticalMarkerLine(g2, bounds, (int)Math.round(coord.toX(startNonworking)), paint);
			paintVerticalMarkerLine(g2, bounds, (int)Math.round(coord.toX(endNonWorking)), paint);
		}
	}

	/** Draws the two independent MSP timescale grid layers. */
	private void paintTimescaleGridLines(Graphics2D g2, Rectangle bounds, CoordinatesConverter coord) {
		if (!(graphInfo instanceof GanttParams params) || coord == null) return;
		if (params.isTimescaleMajorLineVisible()) {
			paintTimescaleLayer(g2, bounds, coord, true, params.getTimescaleMajorLineStyle(),
				params.getTimescaleMajorLineColor() == null ? palette.getGridLine() : params.getTimescaleMajorLineColor());
		}
		if (params.isTimescaleMinorLineVisible()) {
			paintTimescaleLayer(g2, bounds, coord, false, params.getTimescaleMinorLineStyle(),
				params.getTimescaleMinorLineColor() == null ? palette.getGridLine() : params.getTimescaleMinorLineColor());
		}
	}

	private void paintTimescaleLayer(Graphics2D g2, Rectangle bounds, CoordinatesConverter coord, boolean major,
			int style, Color color) {
		TimeIterator iterator = coord.getTimeIterator(bounds.getX(), bounds.getMaxX(), major);
		PredefinedPaint paint = linePattern(style, color, g2.getBackground());
		while (iterator.hasNext()) {
			TimeInterval interval = iterator.next();
			paintVerticalMarkerLine(g2, bounds, (int)Math.round(coord.toX(interval.getStart())), paint);
		}
	}


	ArrayList<GraphicNode> nodeList = new ArrayList<GraphicNode>();
    public void paint(Graphics g) {
    	paint(g,null);
    }
    public void paint(Graphics g,Rectangle visibleBounds) {
		Graphics2D g2=(Graphics2D)g;

		Rectangle clipBounds = g2.getClipBounds();
		Rectangle svgClip=clipBounds;
		if (clipBounds==null){
			clipBounds=((GanttParams)getGraphInfo()).getGanttBounds();
			//start at O,O because it's already translated
			if (visibleBounds==null) clipBounds=new Rectangle(0,1,clipBounds.width,clipBounds.height-2);//1 pixel offset needed for edge
			else {
				clipBounds=visibleBounds;
				g2.setClip(clipBounds);
			}
		}

		paintChartBackground(g2, clipBounds);
		paintNonWorkingDays(g2,clipBounds);
		paintSelectedRows(g2, clipBounds);

		//Modif for offline graphics

		RowHeights rowHeights = ((GanttParams)graphInfo).getRowHeights();

		int i0 = rowHeights.rowAt((int)clipBounds.getY());
		// Screen and offline output share one range so a partial bottom row is painted in both.
		int i1 = endRowExclusive(rowHeights, (int)clipBounds.getMaxY());

		nodeList.clear();

		GraphicNode node;

		NodeModelCache cache=graphInfo.getCache();
		RevisionedProjectionIndex projection = cache.getVisibleNodes().getProjectionIndex();
		int rowCount = projection.size();
		i0 = clampVisibleRow(i0, rowCount);
		i1 = Math.max(i0, clampVisibleRow(i1, rowCount));
		for (int row = i0; row < i1; row++) {
			node = projection.nodeAt(row);
			// Gantt row separators belong to the row grid, not to a bar style.
			// Paint them for empty and non-scheduled rows as well (issue #451).
			paintHorizontalLine(g2, row);
			if (!node.isSchedule()) continue;
			nodeList.add(node);
			paintNode(g2,node,true,projection);
		}

		GraphicDependency dependency;
		@SuppressWarnings("unchecked")
		Iterator<GraphicDependency> dependencyIterator = cache.getVisibleDependencies().getIterator();
		prepareLinkPaths(projection);
		for (;dependencyIterator.hasNext();){
			dependency=dependencyIterator.next();
			GraphicNode predecessor = dependency.getPredecessor();
			GraphicNode successor = dependency.getSuccessor();
			if (predecessor == null || successor == null) {
				paintLink(g2,dependency,projection);
				continue;
			}
			int predecessorRow = projection.rowForNode(predecessor);
			int successorRow = projection.rowForNode(successor);
			if (isDependencyPotentiallyVisible(predecessorRow, successorRow,
					rowHeights, clipBounds))
				paintLink(g2,dependency,projection);
		}

		for (ListIterator<GraphicNode> nodeIterator=nodeList.listIterator();nodeIterator.hasNext();){
			node=nodeIterator.next();
			paintNode(g2,node,false,projection);
		}
		// Slack and slippage lie under the labels.
		paintSlackAndSlippage(g2,projection);
		// Keep bar labels in the topmost layer.  Dependency paths can cross the
		// area beside a task bar, so painting annotations before links makes task
		// names hard to read.
		for (ListIterator<GraphicNode> nodeIterator=nodeList.listIterator();nodeIterator.hasNext();){
			node=nodeIterator.next();
			paintAnnotation(g2,node,projection);
		}
		paintProgressLine(g2,projection);
		GanttDrawingLayer.paint(g2, ((GanttParams) graphInfo).getCoord(), projection);

		if (visibleBounds!=null) g2.setClip(svgClip);

	}

	/** Restores a saved clip; a null clip (unclipped graphics) must be restored too, as clipRect only narrows. */
	static void restoreClip(Graphics2D g2, Shape savedClip) {
		g2.setClip(savedClip);
	}

	/** Exclusive end row for a paint range: the row containing {@code maxY}, plus one. */
	static int endRowExclusive(RowHeights rowHeights, int maxY) {
		return rowHeights.rowAt(maxY) + 1;
	}

	static int clampVisibleRow(int row, int rowCount) {
		return Math.min(rowCount, Math.max(0, row));
	}



}

