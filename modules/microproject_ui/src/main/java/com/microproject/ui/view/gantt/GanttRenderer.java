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
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.Serializable;
import java.util.function.DoubleUnaryOperator;
import java.util.SortedSet;
import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.Calendar;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.Collections;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JComponent;


import com.microproject.preference.GlobalPreferences;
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
import com.microproject.ui.view.views.GanttRowHeight;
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
import com.microproject.ui.view.model.transform.NodeCacheTransformer;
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
import com.microproject.ui.util.FontUtil;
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
	/** The buffers drawn by the current paint, by the task whose row they are in. */
	private transient Map<Task, List<CriticalChainService.AppliedBuffer>> ccpmBuffers = Map.of();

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
		// On the screen the chart itself is the parameter object; an export or a print has its own.
		FlatUiSupport.enableAntialiasing(g2, graphInfo instanceof java.awt.Component chart ? chart : null);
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

	String getDefaultMilestoneShape() { return defaultMilestoneShape; }

	public DisplayedBarColors resolveDisplayedBarColors(Task task) {
		if (task == null)
			return new DisplayedBarColors(BarColorField.DEFAULT_BAR_RGB, BarColorField.DEFAULT_BAR_RGB,
					BarColorField.DEFAULT_BAR_RGB);
		BarFormat format = resolveMainBarFormat(task);
		Color middle = resolveEffectiveTaskBarColor(task, false, null, task);
		Color endpoint = format != null && GanttBarSupport.shouldUseUniformEndpointColor(format)
				? middle
				: palette.getAccentColor(format, middle, task);
		GanttBarFormatOverrides.BarFormat individual = GanttBarSupport.isIndividuallyFormattable(format)
				? individualFormat(task)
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
		GanttBarColorScheme scheme = viewSettings().barColorScheme();
		if (scheme.getTaskColor() != null) {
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
			case DRIVEN_SUCCESSORS -> GanttRendererSupport.forChart(new Color(0x7C3AED), new Color(0xA78BFA));
		};
	}

	static Color lateTaskColor() {
		return GanttRendererSupport.forChart(new Color(0xB4237A), new Color(0xE0559F));
	}

	/** A task is late when it now finishes after its baseline finish. */
	static boolean isLate(Object impl) {
		if (!(impl instanceof NormalTask task) || task.isSummary())
			return false;
		long baselineFinish = task.getBaselineFinishOrZero();
		return baselineFinish > 0L && task.getEnd() > baselineFinish;
	}

	/** Colour forced by this Gantt's Task Path or Late Tasks display, or null when none applies. */
	private Color resolveViewHighlightColor(Object impl) {
		if (!(impl instanceof Task task))
			return null;
		GanttViewSettings settings = viewSettings();
		if (settings.taskPathKind() != null && settings.taskPathTasks().contains(task))
			return taskPathColor(settings.taskPathKind());
		if (settings.lateTasksVisible() && isLate(impl))
			return lateTaskColor();
		return null;
	}

	/** False for formats the view switched off (the baseline bars of Baseline). */
	private boolean isFormatDisplayed(BarFormat format) {
		return !(graphInfo instanceof GanttParams params) || params.isBaselineVisible() || !GanttBarSupport.isBaselineBarFormat(format);
	}

	private boolean isCriticalTask(Object impl) {
		if (!(impl instanceof Task task)) return false;
		if (task.isCritical() && viewSettings().criticalTasksVisible()) return true;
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
		// A bar the user coloured keeps the red outline, the only sign left that its task is critical.
		boolean userColouredCritical = format != null && "Bar.critical".equals(format.getId())
				&& getIndividualBarFormat(node, format).getMiddleRgb() != null;
		return palette.getAccentColor(format, userColouredCritical ? null : statusColor, getNodeImpl(node));
	}

	private Color resolveAccentColor(GraphicNode node, BarFormat format) {
		Color statusColor = resolveTaskFillColor(node, format);
		return resolveAccentColor(node, format, statusColor);
	}

	private GanttBarFormatOverrides.BarFormat getIndividualBarFormat(GraphicNode node, BarFormat format) {
		Object impl = getNodeImpl(node);
		if (!(impl instanceof Task task)
				|| !GanttBarSupport.isIndividuallyFormattable(format))
			return GanttBarFormatOverrides.BarFormat.automatic();
		return individualFormat(task);
	}

	private GanttBarFormatOverrides.BarFormat individualFormat(Task task) {
		Project project = graphInfo instanceof GanttParams params ? params.getBaselineProject() : null;
		return project == null ? GanttBarFormatOverrides.BarFormat.automatic()
				: project.getGanttBarFormatOverrides().get(viewSettings().formatViewName(), task.getUniqueId());
	}

	/** Every formatting choice of the chart, the same for the screen and for paper. */
	private GanttViewSettings viewSettings() {
		return graphInfo instanceof GanttParams params ? params.getViewSettings() : GanttViewSettings.DEFAULT;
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
		return graphInfo != null && graphInfo.getCache() != null
			&& graphInfo.getCache().getVisibleNodes().getTransformer() instanceof NodeCacheTransformer transformer
			&& transformer.getTransformer().hasAssignmentRows();
	}

	/** A compact current-schedule band leaves a visible gap above the existing baseline lane.
	 * Keep the same date extents, centre line and pointer target in both layouts. */
	private Rectangle2D trackingPaintBounds(Rectangle2D body) {
		if (!viewSettings().trackingBarStyle()) return body;
		double height = Math.min(body.getHeight(), Math.max(3d, body.getHeight() * 0.65d));
		return new Rectangle2D.Double(body.getX(), body.getCenterY() - height / 2d, body.getWidth(), height);
	}

	void paintTaskCapsuleTrack(Graphics2D g2, Rectangle2D bounds, Color taskColor, Color accentColor,
			double progressRatio, boolean hasIndividualColor) {
		// A chosen middle color styles the task bar, not the progress overlay.
		Color track = progressRatio < 1.0d && !hasIndividualColor
				? palette.getProgressTrackColor(taskColor) : taskColor;
		GanttShapePainter.paintCapsule(g2, bounds, track, accentColor, true, palette, isTextureEnabled());
	}

	static void paintProgressIndicator(Graphics2D g2, Rectangle2D bounds) {
		GanttShapePainter.paintProgressIndicator(g2, bounds);
	}

	private boolean shouldPaintProgressOverlay(GraphicNode node, BarFormat format) {
		return GanttRendererSupport.shouldPaintProgressOverlay(getNodeImpl(node), format);
	}

	private double progressRatioFor(GraphicNode node) {
		Object impl = getNodeImpl(node);
		return GanttProgress.ratioForObject(impl);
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



	/** Saved baseline numbers, collected at most once per paint. */
	private transient SortedSet<Integer> savedBaselines;

	/** Row number 2 holds baseline 0; baseline bars are packed, other lower bars keep their row. */
	private int barSlot(BarFormat format) {
		int slot = format.getRow() - 2;
		if (!GanttBarSupport.isBaselineBarFormat(format)) return slot;
		if (savedBaselines == null) {
			Project project = ((GanttParams) graphInfo).getBaselineProject();
			if (project == null) return slot;
			savedBaselines = GanttRowHeight.savedBaselines(project);
		}
		return GanttRowHeight.slotOf(savedBaselines, slot);
	}

	private double barHeightFor(BarFormat format) {
		return format.getRow() == 1 ? config.getGanttBarHeight() : config.getBaselineHeight();
	}

	/** Offset of a bar's top edge from the top of its row. */
	private double barTopFor(BarFormat format) {
		double top = config.getGanttBarYOffset();
		if (format.getRow() != 1)
			top += config.getGanttBarHeight() + config.getBaselineHeight() * barSlot(format);
		return top;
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
			double y = yrow + barTopFor(format) + barHeightFor(format) / 2.0d;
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
			double height=barHeightFor(format);
			double y=yrow+barTopFor(format)+height/2;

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
						GanttShapePainter.paintSummary(g2, summaryBounds, statusColor, progressFillColor, accentColor,
								progressRatio, palette, isTextureEnabled());
					else if (GanttBarSupport.shouldUseModernCapsuleBar(format))
						paintTaskCapsuleTrack(g2, trackingPaintBounds(barBounds), statusColor, accentColor, progressRatio,
								getIndividualBarFormat(node, format).getMiddleRgb() != null);
					else
						drawConfiguredShape(format.getMiddle(), g2, width, height, x, y, statusColor, accentColor, barBounds, true);

					// draw middle before ends
					if (shouldPaintProgressOverlay(node, format) && !(format != null && "Bar.summary".equals(format.getId()))){
						double progressHeight = Math.min(config.getGanttProgressBarHeight(), trackingPaintBounds(barBounds).getHeight());
						Rectangle2D progressBounds = GanttBarSupport.progressOverlayBounds(x, y, width, progressHeight, progressRatio);
						if (progressBounds != null) {
							GanttShapePainter.paintCapsule(g2, progressBounds, progressFillColor, accentColor, false, palette, isTextureEnabled());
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
					GanttShapePainter.drawMilestone(milestoneShape, g2, dw, x, y, startColor, startColor);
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
		Font annotationFont;
		private transient Font cachedUiFont;
		private transient Font cachedPlainFont;
		Set<String> renderedAnnotationKeys;
		boolean annotationRenderedForNode;
		/** Set to measure the labels against another time scale instead of painting them. */
		private transient DoubleUnaryOperator measureToX;
		private int measureClipWidth;
		private double measuredRightEdge = Double.NEGATIVE_INFINITY;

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
			Font textFont = FontUtil.withJapaneseFallback(annotationFont, s);
			FontMetrics metrics = g2.getFontMetrics(textFont);
			int y=yrow+config.getGanttBarYOffset();
			double x0=measureToX == null ? coord.toX(node.getStart()) : measureToX.applyAsDouble(node.getStart());
			double x1=measureToX == null ? coord.toX(node.getEnd()) : measureToX.applyAsDouble(node.getEnd());
			x1=CoordinatesConverter.adaptSmallBarEndX(x0,x1,node,config);
			// The label stands clear of the buffers beside the bar.
			DoubleUnaryOperator bufferToX = measureToX == null ? coord::toX : measureToX;
			for (CriticalChainService.AppliedBuffer buffer : ccpmBuffersOf(node)) {
				x0 = Math.min(x0, bufferToX.applyAsDouble(buffer.start()));
				x1 = Math.max(x1, bufferToX.applyAsDouble(buffer.end()));
			}

			int h=config.getGanttBarHeight();
			int annotationOffset = config.getGanttBarAnnotationXOffset();
			if (measureToX != null) {
				annotationRenderedForNode = true;
				int textWidth = Math.min(metrics.stringWidth(s), GanttRendererSupport.annotationMaxWidth(measureClipWidth));
				// The painter also keeps 4 pixels clear at the right edge of the chart.
				measuredRightEdge = Math.max(measuredRightEdge, 4 + textWidth + GanttRendererSupport.clearOfPoints(
						(int)Math.ceil(x1) + annotationOffset, textWidth, progressLinePoints(measureToX), PROGRESS_LINE_POINT_SIZE, false));
				return;
			}
			Rectangle clipBounds = g2.getClipBounds();
			if (clipBounds == null)
				clipBounds = ((GanttParams)graphInfo).getGanttBounds();
			int estimatedWidth = metrics.stringWidth(s);
			String annotationPosition = viewSettings().annotationPosition();
			GanttRendererSupport.AnnotationLayout layout = GanttRendererSupport.resolveAnnotationLayout(
					clipBounds, x0, x1, annotationOffset, estimatedWidth, annotationPosition);
			if (layout == null)
				return;
			layout = GanttRendererSupport.clearOfPoints(layout, x0, estimatedWidth, progressLinePoints(coord::toX),
					PROGRESS_LINE_POINT_SIZE);
			int x = layout.x;
			int availableWidth = layout.availableWidth;
			String clipped = GanttRendererSupport.clipAnnotationText(metrics, s, availableWidth);
			if (clipped == null || clipped.isEmpty())
				return;
			annotationRenderedForNode = true;
			RowHeights rowHeights = ((GanttParams)graphInfo).getRowHeights();
			int rowHeight = rowHeights.heightOf(row);
			int textTop = yrow + Math.max(0, (rowHeight - metrics.getHeight()) / 2);
			int textBaseline = textTop + metrics.getAscent();
			int clipHeight = Math.min(rowHeight, Math.max(metrics.getHeight() + 2, h + 2));
			Shape originalClip = g2.getClip();
			Font oldFont = g2.getFont();
			Color oldColor = g2.getColor();
			g2.setFont(textFont);
			g2.clipRect(x, textTop, availableWidth, clipHeight);
			// Dependency connectors are painted before annotations.  Paint an
			// opaque strip in the color of the row first so a connector cannot remain
			// visible through the glyphs or obscure the task label (issues #322, #3171).
			Color annotationBackground = isRowHighlighted(row)
				? FlatUiSupport.spreadsheetRangeSelectionBackground() : palette.getChartBackground();
			if (annotationBackground != null) {
				g2.setColor(annotationBackground);
				int backgroundWidth = Math.min(availableWidth, metrics.stringWidth(clipped) + 4);
				g2.fillRect(Math.max(x - 2, clipBounds.x), textTop, backgroundWidth + 2, clipHeight);
			}
			g2.setColor(TaskFontStyle.resolveColor(getNodeImpl(node), GanttRendererSupport.resolveAnnotationColor()));
			g2.drawString(clipped, x, textBaseline);
			restoreClip(g2, originalClip);
			g2.setFont(oldFont);
			g2.setColor(oldColor);
		}

		/** Where the points of the progress lines are in the row of the node; they are painted after the label. */
		private double[] progressLinePoints(DoubleUnaryOperator toX) {
			if (!shouldIncludeInProgressLine(node)) return new double[0];
			Task task = (Task)node.getNode().getImpl();
			return progressLineReferenceDates().stream()
				.mapToDouble(date -> toX.applyAsDouble(GanttProgress.progressLineDate(task, date))).sorted().toArray();
		}

		private Object getAnnotationValue(Field field) {
			Object value=field.getValue(node.getNode(),graphInfo.getCache().getModel(),null);
			if (value!=null) return value;
			Object impl=getNodeImpl(node);
			return impl==null?null:field.getValue(impl,null);
		}

		private Field resolveAnnotationField(BarFormat format) {
			if (viewSettings().isAnnotationHidden()) {
				return null;
			}
			String fieldId = viewSettings().annotationFieldId();
			if (fieldId != null) {
				return Configuration.getFieldFromId(fieldId);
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
			Font labelFont = FontUtil.withJapaneseFallback(oldFont.deriveFont(Math.max(9F, oldFont.getSize2D() - 1F)), label);
			g2.setFont(labelFont);
			FontMetrics metrics = g2.getFontMetrics(labelFont);
			g2.setColor(linkColor.darker());
			g2.drawString(label, bounds.x + 3, Math.max(metrics.getAscent(), bounds.y - 3));
			g2.setFont(oldFont);
		}
	}

	/** The colour between the dashes: the component's own on screen, the chart's on paper. */
	private Color lineBackground(Graphics2D g2) {
		return container != null ? g2.getBackground() : palette.getChartBackground();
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
		savedBaselines = null;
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

	/**
	 * Rightmost chart pixel the labels right of the bars need when times map to x
	 * through {@code toX}; negative infinity when no label sits there.
	 */
	double barLabelRightEdge(int clipWidth, DoubleUnaryOperator toX) {
		BarStyles barStyles = graphInfo.getBarStyles();
		prepareCcpmBuffers();
		double bufferEdge = ccpmBuffers.values().stream().flatMap(List::stream)
				.mapToDouble(buffer -> toX.applyAsDouble(buffer.end())).max().orElse(Double.NEGATIVE_INFINITY);
		if (barStyles == null || graphInfo.getCache() == null
				|| GlobalPreferences.GANTT_BAR_TEXT_POSITION_LEFT.equals(viewSettings().annotationPosition()))
			return bufferEdge;
		Graphics2D g2 = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();
		try {
			enablePaintHints(g2);
			AnnotationRenderer measure = new AnnotationRenderer();
			measure.measureToX = toX;
			measure.measureClipWidth = clipWidth;
			var projection = currentProjection();
			for (int row = 0; row < projection.size(); row++) {
				GraphicNode node = projection.nodeAt(row);
				if (!node.isSchedule()) continue;
				measure.initialize(g2, node, row);
				barStyles.apply(node.getNode().getImpl(), measure, false, true, false, false);
			}
			return Math.max(bufferEdge, measure.measuredRightEdge);
		} finally {
			g2.dispose();
		}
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
			Color custom = viewSettings().gridLineColor();
			g2.setColor(custom != null ? custom : palette.getGridLine());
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

	static long rowTop(RowHeights rowHeights, int row) {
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

	private boolean isRowHighlighted(int row) {
		return graphInfo instanceof Gantt gantt && gantt.getHighlightedRows().contains(row);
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
		GanttViewSettings settings = viewSettings();
		if (!settings.slackVisible() && !settings.slippageVisible())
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
			if (settings.slackVisible() && !node.isSummary() && !task.isMilestone() && task.getEnd() > 0L
					&& task.getLateFinish() > task.getEnd()) {
				double x0 = coord.toX(task.getEnd());
				double x1 = coord.toX(task.getLateFinish());
				double height = Math.max(3.0d, barHeight / 3.0d);
				g2.setColor(SLACK_COLOR);
				g2.fill(new Rectangle2D.Double(x0, centre - height / 2.0d, Math.max(1.0d, x1 - x0), height));
			}
			if (settings.slippageVisible() && task instanceof NormalTask normal && !node.isSummary()) {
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

	private void prepareCcpmBuffers() {
		Project project = graphInfo instanceof GanttParams params && viewSettings().ccpmBuffersVisible()
				? params.getBaselineProject() : null;
		if (project == null) {
			ccpmBuffers = Map.of();
			return;
		}
		if (ccpmService == null) ccpmService = new CriticalChainService();
		Map<Task, List<CriticalChainService.AppliedBuffer>> byTask = new IdentityHashMap<>();
		for (CriticalChainService.AppliedBuffer buffer : ccpmService.appliedBuffers(project))
			byTask.computeIfAbsent(buffer.task(), task -> new ArrayList<>(1)).add(buffer);
		ccpmBuffers = byTask;
	}

	private List<CriticalChainService.AppliedBuffer> ccpmBuffersOf(GraphicNode node) {
		return !ccpmBuffers.isEmpty() && getNodeImpl(node) instanceof Task task ? ccpmBuffers.getOrDefault(task, List.of()) : List.of();
	}

	/**
	 * The buffers of an applied CCPM plan: an outlined bar beside the task, with the part that is used up filled,
	 * so the amount reads without the colour. They lie under the links and the task bars. A late last task covers the
	 * used part of the project buffer, so {@code usedStripOnly} marks that part again along the lower edge of the
	 * finished bar. The buffers are an overlay; no task or date belongs to them.
	 */
	private void paintCcpmBuffers(Graphics2D g2, RevisionedProjectionIndex projection, boolean usedStripOnly) {
		CoordinatesConverter coord = ((GanttParams) graphInfo).getCoord();
		if (ccpmBuffers.isEmpty() || coord == null)
			return;
		Color oldColor = g2.getColor();
		Stroke oldStroke = g2.getStroke();
		enablePaintHints(g2);
		double height = Math.max(5.0d, config.getGanttBarHeight() * 0.6d);
		g2.setStroke(BUFFER_STROKE);
		for (GraphicNode node : nodeList) {
			int row = projection.rowForNode(node);
			if (row < 0) continue;
			double barTop = ((GanttParams) graphInfo).getRowHeights().contentYOf(row) + config.getGanttBarYOffset();
			double top = barTop + (config.getGanttBarHeight() - height) / 2.0d;
			for (CriticalChainService.AppliedBuffer buffer : ccpmBuffersOf(node)) {
				Color color = switch (buffer.buffer().status()) {
					case GREEN -> BUFFER_GREEN;
					case AMBER -> BUFFER_AMBER;
					case RED -> BUFFER_RED;
				};
				double x0 = coord.toX(buffer.start());
				double x1 = Math.max(x0 + 2.0d, coord.toX(buffer.end()));
				// The project buffer is used up to the date at which the plan now ends.
				double used = buffer.buffer().kind() == CriticalChainService.BufferKind.PROJECT
					? Math.min(x1, Math.max(x0, coord.toX(buffer.task().getEnd())))
					: x0 + (x1 - x0) * buffer.buffer().consumptionRatio();
				if (usedStripOnly) {
					if (buffer.buffer().kind() != CriticalChainService.BufferKind.PROJECT) continue;
					g2.setColor(color);
					g2.fill(new Rectangle2D.Double(x0, barTop + config.getGanttBarHeight() - BUFFER_STRIP, used - x0, BUFFER_STRIP));
					continue;
				}
				g2.setColor(palette.getChartBackground());
				g2.fill(new Rectangle2D.Double(x0, top, x1 - x0, height));
				g2.setColor(color);
				g2.fill(new Rectangle2D.Double(x0, top, used - x0, height));
				g2.draw(new Rectangle2D.Double(x0, top, x1 - x0, height));
			}
		}
		if (oldColor != null)
			g2.setColor(oldColor);
		if (oldStroke != null)
			g2.setStroke(oldStroke);
	}

	private static final Color SLACK_COLOR = new Color(0x6B7280, false);
	// 3:1 or more against both the light and the dark chart.
	private static final Color BUFFER_GREEN = new Color(0x2E8B57);
	private static final Color BUFFER_AMBER = new Color(0xB8741A);
	private static final Color BUFFER_RED = new Color(0xD9372B);
	private static final Stroke BUFFER_STROKE = new BasicStroke(1.5f);
	private static final double BUFFER_STRIP = 3.0d;
	private static final Color SLIPPAGE_LATE_COLOR = new Color(0xD9372B);
	private static final Color SLIPPAGE_EARLY_COLOR = new Color(0x3C9A4F);
	private static final Stroke SLIPPAGE_STROKE = new BasicStroke(1.5f);

	/** The dates of the progress lines on the visible part of the chart; empty when none are shown. */
	private java.util.List<Long> progressLineReferenceDates() {
		if (!(graphInfo instanceof GanttParams params) || !viewSettings().progressLineEnabled())
			return java.util.List.of();
		CoordinatesConverter coord = params.getCoord();
		if (coord == null)
			return java.util.List.of();
		Project project = coord.getProject();
		com.microproject.model.task.ProgressLineSettings settings = project.getProgressLineSettings();
		// Paper shows the whole chart, so its recurring lines cover the whole date range.
		java.awt.Rectangle visibleChart = params.getVisibleChartBounds();
		if (visibleChart == null) visibleChart = new java.awt.Rectangle();
		long visibleStart = visibleChart.width > 0 ? (long) coord.toTime(visibleChart.x) : coord.getOrigin();
		long visibleEnd = visibleChart.width > 0
			? (long) coord.toTime(visibleChart.x + visibleChart.width) : coord.getEnd();
		return settings == null ? java.util.List.of(Long.valueOf(project.getStatusDate()))
			: GanttProgress.progressLineReferenceDates(project, settings, visibleStart, visibleEnd);
	}

	private void paintProgressLine(Graphics2D g2, RevisionedProjectionIndex projection) {
		java.util.List<Long> referenceDates = progressLineReferenceDates();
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

				PredefinedPaint paint=(PredefinedPaint)calFormat.getMiddle().getPaint();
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

		// The date and timescale lines belong to the chart, so paper gets them too.

//Slow with with Java >6

		//project start
		int projectStartX=(int)Math.round(coord.toX(project.getStart()));
		GanttParams lineParams = graphInfo instanceof GanttParams ? (GanttParams) graphInfo : null;
		if (lineParams == null || lineParams.isProjectStartLineVisible()) {
			paintVerticalMarkerLine(g2, bounds, projectStartX,
				linePattern(lineParams == null ? 5 : lineParams.getProjectLineStyle(),
					lineParams != null && lineParams.getProjectLineColor() != null ? lineParams.getProjectLineColor() : palette.getProjectLineColor(), lineBackground(g2)));
		}
		paintTimescaleGridLines(g2, bounds, coord);

		//project start
		long statusDate = project.getStatusDate();
		if (statusDate != 0 && (lineParams == null || lineParams.isStatusDateLineVisible())) {
			int statusDateX=(int)Math.round(coord.toX(statusDate));
			paintVerticalMarkerLine(g2, bounds, statusDateX,
					linePattern(lineParams == null ? 7 : lineParams.getStatusDateLineStyle(),
						lineParams != null && lineParams.getStatusDateLineColor() != null ? lineParams.getStatusDateLineColor() : palette.getStatusDateLineColor(), lineBackground(g2)));
		}
		long currentDate = project.getCurrentDate();
		if (currentDate != 0 && (lineParams == null || lineParams.isCurrentDateLineVisible())) {
			int currentDateX = (int)Math.round(coord.toX(currentDate));
			paintVerticalMarkerLine(g2, bounds, currentDateX,
				linePattern(lineParams == null ? 7 : lineParams.getCurrentDateLineStyle(), lineParams != null && lineParams.getCurrentDateLineColor() != null ? lineParams.getCurrentDateLineColor() : palette.getProjectLineColor(), lineBackground(g2)));
		}


		if (oldColor!=null) g2.setColor(oldColor);
		if (oldPaint!=null) g2.setPaint(oldPaint);
	}

	private void drawNonWorking(Graphics2D g2,long startNonworking,long endNonWorking,CoordinatesConverter coord, Rectangle bounds,boolean userScale2){
		GanttParams params = graphInfo instanceof GanttParams ? (GanttParams) graphInfo : null;
		if (userScale2) endNonWorking=coord.getTimescaleManager().getScale().increment2(endNonWorking);
		else endNonWorking=coord.getTimescaleManager().getScale().increment1(endNonWorking);
		g2.fillRect((int)Math.round(coord.toX(startNonworking)), bounds.y, (int)Math.round(coord.toW(endNonWorking-startNonworking)), bounds.height);
		if (params != null && params.isNonWorkingBoundaryVisible()) {
			Color color = params.getNonWorkingBoundaryColor() == null ? palette.getGridLine() : params.getNonWorkingBoundaryColor();
			PredefinedPaint paint = linePattern(params.getNonWorkingBoundaryStyle(), color, lineBackground(g2));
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
		PredefinedPaint paint = linePattern(style, color, lineBackground(g2));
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
		savedBaselines = null;
		prepareCcpmBuffers();

		Rectangle clipBounds = g2.getClipBounds();
		Shape savedClip=g2.getClip();
		if (visibleBounds!=null){
			clipBounds=visibleBounds;
			g2.clip(clipBounds);
		} else if (clipBounds==null){
			clipBounds=((GanttParams)getGraphInfo()).getGanttBounds();
			//start at O,O because it's already translated
			clipBounds=new Rectangle(0,1,clipBounds.width,clipBounds.height-2);//1 pixel offset needed for edge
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

		paintCcpmBuffers(g2,projection,false);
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
		paintCcpmBuffers(g2,projection,true);
		// Keep bar labels in the topmost layer.  Dependency paths can cross the
		// area beside a task bar, so painting annotations before links makes task
		// names hard to read.
		for (ListIterator<GraphicNode> nodeIterator=nodeList.listIterator();nodeIterator.hasNext();){
			node=nodeIterator.next();
			paintAnnotation(g2,node,projection);
		}
		paintProgressLine(g2,projection);
		GanttDrawingLayer.paint(g2, ((GanttParams) graphInfo).getCoord(), rowHeights, projection,
				((GanttParams) graphInfo).getDrawingPreviewId(), ((GanttParams) graphInfo).getDrawingPreviewDelta());

		if (visibleBounds!=null) g2.setClip(savedClip);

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

