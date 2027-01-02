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
package com.microproject.ui.dialog;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JViewport;
import javax.swing.JTextArea;
import javax.swing.ToolTipManager;

import com.microproject.configuration.Configuration;
import com.microproject.timescale.CalendarUtil;
import com.microproject.timescale.TimeScale;
import com.microproject.timescale.TimeScaleManager;
import com.microproject.options.EditOption;
import com.microproject.ui.theme.ThemeColor;
import com.microproject.ui.util.FontUtil;
import com.microproject.ui.view.timescale.TimeScaleComponent;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.TeamPlannerService;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.model.task.Task;
import com.microproject.ui.help.HelpUtil;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.model.task.Project;
import com.microproject.model.task.TaskMoveService;
import com.microproject.ui.util.ColorLuminance;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.util.FlatLafDialog;
import com.microproject.util.MarkupEscape;
import com.microproject.ui.util.ScheduleDateDisplay;

/** Resource-row timeline supporting drag rescheduling and reassignment. */
public final class TeamPlannerDialogBox extends FlatLafDialog {
	private static final long serialVersionUID = 1L;
	private final Project project;
	private Runnable selectionListener = () -> { };
	private Runnable closeAction = this::dispose;
	private JPanel side;
	private final TeamPlannerCanvas canvas;
	private final TeamPlannerViewSettings settings = new TeamPlannerViewSettings();
	private final DefaultListModel<String> unassignedModel = new DefaultListModel<>();
	private final DefaultListModel<String> unscheduledModel = new DefaultListModel<>();
	private JPanel unassignedPane;
	private JPanel unscheduledPane;

	/** Client property of an embedded Team Planner panel that carries its {@link TeamPlannerDialogBox}. */
	public static final String DIALOG_PROPERTY = "microproject.teamPlannerDialog";

	public static TeamPlannerDialogBox getInstance(java.awt.Frame owner, Project project) {
		return new TeamPlannerDialogBox(owner, project);
	}

	private TeamPlannerDialogBox(java.awt.Frame owner, Project project) {
		super(owner, UsabilityStrings.text("team.title"), false);
		HelpUtil.addDocHelp(getRootPane(), "Team_Planner");
		getAccessibleContext().setAccessibleDescription(UsabilityStrings.text("team.hint"));
		PopupDialogSupport.bindEscapeToDispose(this);
		this.project = project;
		this.canvas = new TeamPlannerCanvas(project, settings, () -> selectionListener.run());
		buildUi();
	}

	private void buildUi() {
		FlatUiSupport.styleDialogRoot(getRootPane());
		JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEADING));
		JButton today = new JButton(UsabilityStrings.text("team.today"));
		today.setDefaultCapable(false);
		JSplitPane schedule = createSchedulePane();
		today.addActionListener(event -> canvas.scrollDateToVisible(ScheduleDateDisplay.midnight(LocalDate.now())));
		toolbar.add(today);
		JButton level = new JButton(UsabilityStrings.text("team.resolve"));
		level.setDefaultCapable(false);
		level.addActionListener(event -> ResourceLevelingDialogBox.getInstance(
			(java.awt.Frame) getOwner(), project).setVisible(true));
		toolbar.add(level);
		JButton close = new JButton(UsabilityStrings.text("common.close"));
		getRootPane().setDefaultButton(close); // Enter presses the primary command (Windows/Office dialog rule)
		close.addActionListener(event -> closeAction.run());
		JPanel footer = new JPanel(new FlowLayout(FlowLayout.TRAILING));
		footer.add(new JLabel(UsabilityStrings.text("team.hint") + " "));
		footer.add(close);

		setLayout(new BorderLayout());
		add(toolbar, BorderLayout.NORTH);
		add(schedule, BorderLayout.CENTER);
		unassignedPane = taskPane(UsabilityStrings.text("team.unassigned.title"), unassignedModel);
		unscheduledPane = taskPane(UsabilityStrings.text("team.unscheduled.title"), unscheduledModel);
		side = new JPanel(new java.awt.GridLayout(0, 1, 0, 8));
		side.add(unassignedPane);
		side.add(unscheduledPane);
		side.setPreferredSize(new Dimension(220, 100));
		add(side, BorderLayout.LINE_END);
		JPanel status = new JPanel(new BorderLayout());
		status.add(capacityReadout(canvas), BorderLayout.CENTER);
		status.add(footer, BorderLayout.SOUTH);
		add(status, BorderLayout.SOUTH);
		canvas.setReloadListener(this::refreshSideTaskLists);
		settingsChanged();
		FlatUiSupport.styleDialogComponents(getContentPane());
		DialogSizing.applyInitialSize(this, new Dimension(720, 460), new Dimension(1120, 680), getOwner());
	}

	static JScrollPane capacityReadout(TeamPlannerCanvas canvas) {
		// Readable without waiting for a transient tooltip. Wrapping keeps the Close button
		// available even at narrow widths or with a long resource name.
		JTextArea readout = new JTextArea(UsabilityStrings.text("team.util.title"), 2, 1);
		readout.setName("TeamPlannerCapacityReadout");
		readout.setFont(FlatUiSupport.uiFont());
		readout.setLineWrap(true);
		readout.setWrapStyleWord(true);
		readout.setEditable(false);
		// It is read-only, so Tab should leave it normally, not insert a tab.
		for (int direction : new int[] {java.awt.KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS,
				java.awt.KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS}) {
			readout.setFocusTraversalKeys(direction, java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
				.getDefaultFocusTraversalKeys(direction));
		}
		readout.setOpaque(false);
		readout.getAccessibleContext().setAccessibleName(UsabilityStrings.text("team.util.label"));
		canvas.getAccessibleContext().addPropertyChangeListener(event -> {
			if (javax.accessibility.AccessibleContext.ACCESSIBLE_DESCRIPTION_PROPERTY.equals(event.getPropertyName())) {
				readout.setText((String) event.getNewValue());
				readout.setCaretPosition(0);
			}
		});
		JScrollPane pane = new JScrollPane(readout, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
			JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		pane.setBorder(null);
		pane.getViewport().setLayout(new javax.swing.ViewportLayout() {
			@Override public void layoutContainer(java.awt.Container container) {
				super.layoutContainer(container);
				// Adding a vertical scrollbar changes the wrap width. Measure the text *after*
				// ViewportLayout assigns that width, not at the previous width used above.
				var viewport = (JViewport) container;
				int height = Math.max(viewport.getExtentSize().height, readout.getPreferredSize().height);
				if (readout.getHeight() != height)
					viewport.setViewSize(new Dimension(readout.getWidth(), height));
			}
		});
		return pane;
	}

	private JSplitPane createSchedulePane() {
		JScrollPane timeline = new JScrollPane(canvas, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
			JScrollPane.HORIZONTAL_SCROLLBAR_ALWAYS);
		timeline.setBorder(null);
		TeamPlannerDateHeader dateHeader = new TeamPlannerDateHeader(canvas);
		timeline.setColumnHeaderView(dateHeader);
		TeamPlannerRowHeader rowHeader = new TeamPlannerRowHeader(canvas);
		JScrollPane resources = new JScrollPane(rowHeader, JScrollPane.VERTICAL_SCROLLBAR_ALWAYS,
			JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		resources.setBorder(null);
		JPanel corner = new JPanel() {
			@Override protected void paintComponent(Graphics graphics) {
				graphics.setColor(FlatUiSupport.spreadsheetHeaderBackground());
				graphics.fillRect(0, 0, getWidth(), getHeight());
				graphics.setColor(FlatUiSupport.ganttHeaderGridColor());
				graphics.fillRect(0, getHeight() - 1, getWidth(), 1);
			}
		};
		corner.setPreferredSize(new Dimension(0, TeamPlannerCanvas.HEADER_HEIGHT));
		resources.setColumnHeaderView(corner);
		// Both scroll panes use Swing's wheel handling and share one vertical position.
		// The timeline presents the scrollbar for the two panes.
		resources.getVerticalScrollBar().setPreferredSize(new Dimension(0, 0));
		resources.getVerticalScrollBar().setModel(timeline.getVerticalScrollBar().getModel());

		JPanel resourcePane = new JPanel(new BorderLayout());
		resourcePane.add(resources, BorderLayout.CENTER);
		JPanel scrollbarSpace = new JPanel() {
			@Override public Dimension getPreferredSize() {
				return new Dimension(0, timeline.getHorizontalScrollBar().getPreferredSize().height);
			}
		};
		resourcePane.add(scrollbarSpace, BorderLayout.SOUTH);
		resourcePane.setMinimumSize(new Dimension(TeamPlannerRowHeader.MIN_WIDTH, 0));
		timeline.setMinimumSize(new Dimension(TeamPlannerRowHeader.MIN_WIDTH, 0));

		JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, resourcePane, timeline);
		split.setName("TeamPlannerScheduleSplit");
		split.setContinuousLayout(true);
		split.setOneTouchExpandable(true);
		split.setDividerLocation(TeamPlannerRowHeader.DEFAULT_WIDTH);
		canvas.setGeometryListener(() -> {
			rowHeader.revalidate();
			rowHeader.repaint();
			dateHeader.revalidate();
			dateHeader.repaint();
		});
		return split;
	}

	/** Creates the Team Planner UI for embedding in a document view. */
	public static JPanel createEmbeddedPanel(java.awt.Frame owner, Project project, Runnable closeAction) {
		TeamPlannerDialogBox dialog = new TeamPlannerDialogBox(owner, project);
		dialog.closeAction = closeAction;
		JPanel panel = PopupDialogSupport.detachContentPanel(dialog, "Team Planner");
		panel.putClientProperty(DIALOG_PROPERTY, dialog);
		panel.putClientProperty(ViewSettingsState.PROPERTY, dialog.settings);
		panel.putClientProperty(ViewSettingsState.REFRESH_PROPERTY, (Runnable) dialog::settingsChanged);
		return panel;
	}

	private JPanel taskPane(String title, DefaultListModel<String> model) {
		JPanel pane = new JPanel(new BorderLayout());
		pane.setBorder(BorderFactory.createTitledBorder(title));
		JList<String> list = new JList<>(model);
		list.getAccessibleContext().setAccessibleName(title);
		pane.add(new JScrollPane(list), BorderLayout.CENTER);
		return pane;
	}

	public TeamPlannerViewSettings getSettings() { return settings; }

	/** The time unit the timeline and its date header are drawn with. */
	public TeamPlannerViewSettings.Timescale getTimescale() { return canvas.getTimescale(); }

	/** Chooses the time unit, as the View tab's Timescale gallery does. */
	public void setTimescale(TeamPlannerViewSettings.Timescale unit) { canvas.setTimescale(unit); }

	/** Moves the timeline one unit finer, as the View tab's Zoom In command does. */
	public void zoomIn() { canvas.zoomIn(); }

	/** Moves the timeline one unit coarser, as the View tab's Zoom Out command does. */
	public void zoomOut() { canvas.zoomOut(); }

	public boolean canZoomIn() { return canvas.canZoomIn(); }

	public boolean canZoomOut() { return canvas.canZoomOut(); }

	/** Tasks whose bars the user has selected on the planner. */
	public List<Task> getSelectedTasks() { return canvas.selectedTasks(); }

	/** Receives selection changes from the embedded planner. */
	public void setSelectionListener(Runnable listener) { selectionListener = listener == null ? () -> { } : listener; }

	/** Selects the bars of the given tasks. */
	public void selectTasks(List<Task> tasks) { canvas.select(tasks); }

	/** Applies the settings after a Format command changed them, and refreshes the side panes. */
	public void settingsChanged() {
		canvas.reload();
		unassignedPane.setVisible(settings.isShowUnassigned());
		unscheduledPane.setVisible(settings.isShowUnscheduled());
		side.setVisible(unassignedPane.isVisible() || unscheduledPane.isVisible());
		revalidate();
	}

	/** Model reloads update both the timeline and its side-list projections. */
	private void refreshSideTaskLists() {
		TeamPlannerService service = new TeamPlannerService();
		updateTaskList(unassignedModel, service.unassignedTasks(project).stream().map(task -> PrivacyDisplayMode.taskName(project, task)).toList());
		updateTaskList(unscheduledModel, service.unscheduledTasks(project).stream().map(task -> PrivacyDisplayMode.taskName(project, task)).toList());
	}

	private static void updateTaskList(DefaultListModel<String> model, List<String> names) {
		if (Collections.list(model.elements()).equals(names)) return;
		model.clear();
		model.addAll(names);
	}

	/** Number of tasks listed in the Unassigned Tasks pane. */
	public int unassignedCount() { return unassignedModel.size(); }

	/** Number of tasks listed in the Unscheduled Tasks pane. */
	public int unscheduledCount() { return unscheduledModel.size(); }

	public boolean isUnassignedPaneVisible() { return unassignedPane.isVisible(); }

	public boolean isUnscheduledPaneVisible() { return unscheduledPane.isVisible(); }

	/** The fill colour a task bar is painted with, honouring the Format tab's styles. */
	public Color fillColorOf(Task task) { return canvas.fillOf(task); }

	static final class TeamPlannerCanvas extends JPanel {
		private static final long serialVersionUID = 1L;
		static final int HEADER_HEIGHT = com.microproject.view.configuration.GraphicConfiguration.getInstance().getColumnHeaderHeight();
		private static final int ROW_HEIGHT = 54;
		private static final int BAR_HEIGHT = 28;
		private static final long DAY = 24L * 60L * 60L * 1000L;
		/** Bound on the unit boundaries one paint walks, so a malformed range cannot spin forever. */
		private static final int MAX_TIMESCALE_PERIODS = 8192;
		private final Project project;
		private final TeamPlannerViewSettings settings;
		private final Runnable selectionListener;
		private final java.util.function.BiConsumer<java.awt.Component, String> dragWarning;
		private Runnable geometryListener = () -> { };
		private Runnable reloadListener = () -> { };
		private final Set<Task> selection = Collections.newSetFromMap(new IdentityHashMap<>());
		private int[] rowTops = new int[0];
		private int[] rowHeights = new int[0];
		private final Map<TeamPlannerService.Slot, Integer> laneOf = new IdentityHashMap<>();
		private final Map<TeamPlannerService.Slot, BarNameLayout.Name> nameOf = new IdentityHashMap<>();
		private int contentRight;
		private final java.util.concurrent.atomic.AtomicBoolean reloadPending = new java.util.concurrent.atomic.AtomicBoolean();
		private final com.microproject.document.ObjectEvent.Listener modelChanged = event -> scheduleReload();
		private final com.microproject.schedule.ScheduleEventListener scheduleChanged = event -> scheduleReload();
		// The resource belongs to the pool; the assignments and schedule events belong to its member projects.
		private final Set<Project> observedProjects = Collections.newSetFromMap(new IdentityHashMap<>());
		private ResourcePool observedPool;
		private boolean heatFocusVisited;
		private final TeamPlannerHeatmap heatmap = new TeamPlannerHeatmap();
		private int heatRow = 1;
		private long heatPeriod;
		private final TeamPlannerService service = new TeamPlannerService();
		private final LinkedHashMap<Rectangle, TeamPlannerService.Slot> hitAreas = new LinkedHashMap<>();
		private List<Resource> rows = List.of();
		private List<TeamPlannerService.Slot> slots = List.of();
		private long timelineStart;
		private long timelineEnd;
		private TeamPlannerService.Slot dragged;
		private boolean inspectingCapacity;
		private Point dragOrigin;
		private Point dragPoint;

		TeamPlannerCanvas(Project project, TeamPlannerViewSettings settings, Runnable selectionListener) {
			this(project, settings, selectionListener, (parent, message) ->
				javax.swing.JOptionPane.showMessageDialog(parent, message, UsabilityStrings.text("team.title"),
					javax.swing.JOptionPane.WARNING_MESSAGE));
		}

		TeamPlannerCanvas(Project project, TeamPlannerViewSettings settings, Runnable selectionListener,
				java.util.function.BiConsumer<java.awt.Component, String> dragWarning) {
			this.project = project;
			this.settings = settings;
			this.selectionListener = selectionListener;
			this.dragWarning = java.util.Objects.requireNonNull(dragWarning);
			com.microproject.ui.util.LocaleOrientation.keepLeftToRight(this);
			setOpaque(true);
		setBackground(ThemeColor.of(FlatUiSupport::dataSurfaceBackground));
			setToolTipText("");
			ToolTipManager.sharedInstance().registerComponent(this);
			MouseAdapter mouse = new MouseAdapter() {
				public void mousePressed(MouseEvent event) {
					inspectingCapacity = false;
					dragged = slotAt(event.getPoint());
					int capacityRow = heatRowAt(event.getPoint());
					if (dragged == null && javax.swing.SwingUtilities.isLeftMouseButton(event) && capacityRow > 0) {
						// Inspecting a period is not a clear-selection or drag command.
						inspectingCapacity = true;
						heatRow = capacityRow;
						heatPeriod = timescaleStart(atX(event.getX()), getTimescale());
						heatFocusVisited = true;
						updateHeatDescription();
						requestFocusInWindow();
						repaint();
						return;
					}
					if (dragged != null) {
						if (!event.isControlDown()) selection.clear();
						if (!selection.add(dragged.task())) selection.remove(dragged.task());
					} else if (!event.isControlDown()) {
						selection.clear();
					}
					selectionListener.run();
					repaint();
					dragOrigin = event.getPoint();
					dragPoint = event.getPoint();
				}

				public void mouseDragged(MouseEvent event) {
					if (dragged != null) {
						dragPoint = event.getPoint();
						repaint();
					}
				}

				public void mouseReleased(MouseEvent event) {
					if (inspectingCapacity) { inspectingCapacity = false; return; }
					if (dragged != null) {
						commitDrag(event.getPoint());
					}
					dragged = null;
					dragOrigin = null;
					dragPoint = null;
					reload();
				}
			};
			setFocusable(true);
			getAccessibleContext().setAccessibleName(UsabilityStrings.text("team.util.title"));
			installHeatKey("LEFT", -1, 0); installHeatKey("RIGHT", 1, 0);
			installHeatKey("UP", 0, -1); installHeatKey("DOWN", 0, 1);
			addFocusListener(new java.awt.event.FocusAdapter() {
				public void focusGained(java.awt.event.FocusEvent e) { moveHeatFocus(0, 0); }
				public void focusLost(java.awt.event.FocusEvent e) { repaint(); }
			});
			addMouseListener(mouse);
			addMouseMotionListener(mouse);
			reload();
		}

		/** The width of one day, fixed by the time unit the View tab's Timescale command chose. */
		int getPixelsPerDay() {
			return settings.getTimescale().getPixelsPerDay();
		}

		long getTimelineStart() {
			return timelineStart;
		}

		TeamPlannerViewSettings.Timescale getTimescale() {
			return settings.getTimescale();
		}

		/** The upper and lower header bands: the chosen unit below the one coarser than it. */
		TeamPlannerViewSettings.Timescale[] headerUnits() {
			TeamPlannerViewSettings.Timescale lower = getTimescale();
			return new TeamPlannerViewSettings.Timescale[] { lower.coarser(), lower };
		}

		void setTimescale(TeamPlannerViewSettings.Timescale unit) {
			if (unit == getTimescale())
				return;
			settings.setTimescale(unit);
			applyTimescale();
		}

		/** One step finer, so the project covers more width; stays at the finest unit. */
		void zoomIn() {
			setTimescale(getTimescale().finer());
		}

		/** One step coarser, so the project covers less width; stays at the coarsest unit. */
		void zoomOut() {
			setTimescale(getTimescale().coarser());
		}

		boolean canZoomIn() {
			return getTimescale().hasFiner();
		}

		boolean canZoomOut() {
			return getTimescale().hasCoarser();
		}

		private void applyTimescale() {
			heatPeriod = timescaleStart(heatPeriod, getTimescale());
			updateHeatDescription();
			layoutRows();
			updatePreferredSize();
			geometryListener.run();
			revalidate();
			repaint();
		}

		/** Called when the row geometry or the timeline range changed, so the headers can follow. */
		void setGeometryListener(Runnable listener) {
			geometryListener = listener == null ? () -> { } : listener;
		}

		void setReloadListener(Runnable listener) {
			reloadListener = listener == null ? () -> { } : listener;
		}

		void reload() {
			if (isDisplayable()) observeProjectPool();
			Resource previousRow = heatRow > 0 && heatRow < rows.size() ? rows.get(heatRow) : null;
			heatmap.clear();
			int level = settings.getOutlineLevel();
			slots = service.slots(project).stream()
				.filter(slot -> level == 0 || slot.task().getOutlineLevel() <= level).toList();
			List<Resource> resources = new ArrayList<>(project.getResourcePool().getResourceList().size() + 1);
			resources.add(ResourceImpl.getUnassignedInstance());
			for (Resource resource : project.getResourcePool().getResourceList()) {
				if (resource.isLabor() && !resources.contains(resource) && !TeamPlannerService.isUnassignedPlaceholder(resource)) {
					resources.add(resource);
				}
			}
			rows = List.copyOf(resources);
			long minimum = slots.stream().mapToLong(TeamPlannerService.Slot::start).min().orElse(project.getStart());
			long maximum = slots.stream().mapToLong(TeamPlannerService.Slot::end).max().orElse(project.getEnd());
			timelineStart = ScheduleDateDisplay.midnight(ScheduleDateDisplay.day(minimum).minusDays(7));
			timelineEnd = Math.max(timelineStart + 30L * DAY, maximum + 7L * DAY);
			if (previousRow != null) {
				for (int i = 1; i < rows.size(); i++) {
					if (rows.get(i) == previousRow) { heatRow = i; break; }
				}
			}
			heatRow = Math.min(Math.max(1, heatRow), rows.size()-1);
			heatPeriod = timescaleStart(heatPeriod >= timelineStart && heatPeriod <= timelineEnd ? heatPeriod : minimum, getTimescale());
			layoutRows();
			updateHeatDescription();
			updatePreferredSize();
			geometryListener.run();
			reloadListener.run();
			revalidate();
			repaint();
		}

		List<Resource> rows() { return rows; }

		int rowTop(int row) { return rowTops[row]; }

		List<Task> selectedTasks() { return new ArrayList<>(selection); }

		void select(List<Task> tasks) {
			selection.clear();
			selection.addAll(tasks);
			selectionListener.run();
			repaint();
		}

		private int barHeight() { return BAR_HEIGHT + (settings.getTextLines() - 1) * 13; }

		private Font nameFont() {
			CalendarViewSettings.TextStyle text = settings.getTextStyle();
			Font font = FlatUiSupport.uiFont();
			if (text.size() > 0) font = font.deriveFont((float) text.size());
			return text.bold() ? font.deriveFont(Font.BOLD) : font;
		}

		private int barWidth(TeamPlannerService.Slot slot) {
			return Math.max(18, dateToX(slot.end()) - dateToX(slot.start()));
		}

		/** The bar and its name as painted; the name stands beside a bar that is too short for it. */
		Map<TeamPlannerService.Slot, BarNameLayout.Name> names() { return nameOf; }

		/**
		 * Assigns slots to lanes and computes the row geometry. Bars of overlapping tasks are stacked when rows are
		 * expanded; a name beside a bar always gets free space of its own.
		 */
		private void layoutRows() {
			laneOf.clear();
			nameOf.clear();
			contentRight = 0;
			Font nameFont = nameFont();
			rowTops = new int[rows.size()];
			rowHeights = new int[rows.size()];
			int top = 0;
			for (int row = 0; row < rows.size(); row++) {
				List<List<BarNameLayout.Item>> lanes = new ArrayList<>();
				for (TeamPlannerService.Slot slot : slots) {
					if (rowOf(slot.resource()) != row) continue;
					FontMetrics metrics = getFontMetrics(FontUtil.withJapaneseFallback(nameFont, taskLabel(slot.task())));
					int left = dateToX(slot.start());
					int right = left + barWidth(slot);
					// The canvas grows with its contents, so there is always room on the right.
					BarNameLayout.Name name = BarNameLayout.place(taskLabel(slot.task()), metrics, left, right, 5, true,
						settings.getTextLines(), 0, Integer.MAX_VALUE);
					BarNameLayout.Item item = BarNameLayout.Item.of(slot.start(), slot.end(), left, right, name);
					nameOf.put(slot, name);
					laneOf.put(slot, BarNameLayout.addToLane(lanes, item, settings.isExpandRows()));
					contentRight = Math.max(contentRight, item.right() + BarNameLayout.GAP);
				}
				rowTops[row] = top;
				rowHeights[row] = Math.max(ROW_HEIGHT, Math.max(1, lanes.size()) * (barHeight() + 6) + 20) + (row == 0 ? 0 : heatHeight());
				top += rowHeights[row];
			}
		}

		Color fillOf(Task task) {
			Integer override = settings.getTaskFill(task.getUniqueId());
			if (override != null) return new Color(override);
			Integer fill = settings.getFill(categoryOf(task));
			return fill != null ? new Color(fill) : defaultFill(categoryOf(task));
		}

		Color borderOf(Task task) {
			Integer override = settings.getTaskBorder(task.getUniqueId());
			if (override != null) return new Color(override);
			Integer border = settings.getBorder(categoryOf(task));
			return border == null ? null : new Color(border);
		}

		static Color defaultFill(TeamPlannerViewSettings.Category category) {
			return switch (category) {
				case AUTO -> FlatUiSupport.ribbonAccentColor();
				case MANUAL -> FlatUiSupport.accentColor().darker();
				case ACTUAL -> FlatUiSupport.ribbonAccentColor().darker().darker();
				case EXTERNAL -> FlatUiSupport.disabledForeground();
				case LATE -> FlatUiSupport.errorForeground();
			};
		}

		/** The style category of a task bar: external, late, in progress, manual, otherwise automatic. */
		TeamPlannerViewSettings.Category categoryOf(Task task) {
			if (task.isExternal() || task.getOwningProject() != project) return TeamPlannerViewSettings.Category.EXTERNAL;
			long deadline = task.getDeadline();
			if (deadline != 0L && task.getEnd() > deadline) return TeamPlannerViewSettings.Category.LATE;
			if (task.getPercentComplete() > 0D) return TeamPlannerViewSettings.Category.ACTUAL;
			if (task.isManuallyScheduled()) return TeamPlannerViewSettings.Category.MANUAL;
			return TeamPlannerViewSettings.Category.AUTO;
		}

		void scrollDateToVisible(long date) {
			int x = dateToX(date);
			scrollRectToVisible(new Rectangle(Math.max(0, x - 200), 0, 400, HEADER_HEIGHT));
		}

		private void updatePreferredSize() {
			long days = Math.max(30L, (timelineEnd - timelineStart + DAY - 1L) / DAY);
			setPreferredSize(new Dimension((int) Math.min(Integer.MAX_VALUE, Math.max(contentRight, days * getPixelsPerDay())),
				rows.isEmpty() ? ROW_HEIGHT : rowTops[rows.size() - 1] + rowHeights[rows.size() - 1]));
		}

		@Override
		protected void paintComponent(Graphics graphics) {
			super.paintComponent(graphics);
			Graphics2D g2 = (Graphics2D) graphics.create();
			try {
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setFont(FlatUiSupport.uiFont());
				paintGrid(g2);
				paintHeatmap(g2);
				paintSlots(g2);
				paintDragGhost(g2);
			} finally {
				g2.dispose();
			}
		}

		private void paintGrid(Graphics2D g2) {
			for (int row = 0; row < rows.size(); row++)
				paintRowBackground(g2, row, getWidth());
			if (!settings.isGridlines()) {
				return;
			}
			// The vertical lines follow the chosen time unit, so a coarse scale is not covered by day lines.
			TeamPlannerViewSettings.Timescale unit = getTimescale();
			long period = timescaleStart(timelineStart, unit);
			for (int guard = 0; period <= timelineEnd && guard < MAX_TIMESCALE_PERIODS;
					guard++, period = nextTimescaleStart(period, unit)) {
				int x = dateToX(period);
				if (x < 0) {
					continue;
				}
				g2.setColor(FlatUiSupport.spreadsheetGridColor());
				g2.fillRect(x, 0, 1, getHeight());
			}
		}

		private void paintRowBackground(Graphics2D g2, int row, int width) {
			int y = rowTops[row];
			g2.setColor(row % 2 == 0 ? FlatUiSupport.dataSurfaceBackground() : FlatUiSupport.panelBackground());
			g2.fillRect(0, y, width, rowHeights[row]);
			g2.setColor(FlatUiSupport.spreadsheetGridColor());
			g2.fillRect(0, y + rowHeights[row] - 1, width, 1);
		}

		private int heatHeight() { return getFontMetrics(FlatUiSupport.uiFont()).getHeight() + 3; }

		private int heatY(int row) { return rowTops[row] + rowHeights[row] - heatHeight() - 1; }

		private long atX(int x) { return timelineStart + Math.round(x * ((double) DAY / getPixelsPerDay())); }

		@Override public void addNotify() {
			super.addNotify();
			observeProjectPool();
			scheduleReload();
		}

		@Override public void removeNotify() {
			for (Project old : observedProjects) stopObserving(old);
			observedProjects.clear();
			if (observedPool != null) observedPool.removeObjectListener(modelChanged);
			observedPool = null;
			super.removeNotify();
		}

		/** Reconcile the actual event producers. A sharer can join or change pools while this panel is open. */
		private void observeProjectPool() {
			var pool = project.getResourcePool();
			if (pool != observedPool) {
				if (observedPool != null) observedPool.removeObjectListener(modelChanged);
				observedPool = pool;
				if (pool != null) pool.addObjectListener(modelChanged);
			}
			Set<Project> members = Collections.newSetFromMap(new IdentityHashMap<>());
			members.add(project);
			if (pool != null) members.addAll(pool.getProjects());
			for (var it = observedProjects.iterator(); it.hasNext();) {
				Project old = it.next();
				if (!members.contains(old)) { stopObserving(old); it.remove(); }
			}
			for (Project member : members) {
				if (observedProjects.add(member)) {
					member.addObjectListener(modelChanged);
					member.addScheduleListener(scheduleChanged);
				}
			}
		}

		private void stopObserving(Project old) {
			old.removeObjectListener(modelChanged);
			old.removeScheduleListener(scheduleChanged);
		}

		private void scheduleReload() {
			if (reloadPending.compareAndSet(false, true)) javax.swing.SwingUtilities.invokeLater(() -> {
				reloadPending.set(false);
				if (isDisplayable() && dragged == null) reload();
			});
		}

		private void installHeatKey(String key, int dx, int dy) {
			getInputMap(WHEN_FOCUSED).put(javax.swing.KeyStroke.getKeyStroke(key), key);
			getActionMap().put(key, new javax.swing.AbstractAction() {
				public void actionPerformed(java.awt.event.ActionEvent e) { moveHeatFocus(dx, dy); }
			});
		}

		private void moveHeatFocus(int dx, int dy) {
			heatFocusVisited = true;
			if (rows.size() <= 1) { updateHeatDescription(); return; }
			var scale = getTimescale();
			heatRow = Math.max(1, Math.min(rows.size()-1, heatRow + dy));
			long next = dx > 0 ? nextTimescaleStart(heatPeriod,scale) : dx < 0 ? timescaleStart(heatPeriod-1,scale) : heatPeriod;
			if (next <= timelineEnd && nextTimescaleStart(next,scale) > timelineStart) heatPeriod = next;
			long end = nextTimescaleStart(heatPeriod,scale);
			updateHeatDescription();
			int x = Math.max(0,dateToX(heatPeriod));
			scrollRectToVisible(new Rectangle(x,heatY(heatRow),Math.min(72,Math.max(1,dateToX(end)-x)),heatHeight()));
			repaint();
		}

		/** A stationary keyboard cursor must describe the same current cell as its tooltip and paint. */
		private void updateHeatDescription() {
			if (!heatFocusVisited) return;
			String description = null;
			if (heatRow > 0 && heatRow < rows.size()) {
				var resource = rows.get(heatRow);
				long end = nextTimescaleStart(heatPeriod, getTimescale());
				description = TeamPlannerHeatmap.describe(resourceLabel(resource), heatPeriod, end, heatmap.cell(resource, heatPeriod, end));
			}
			getAccessibleContext().setAccessibleDescription(description);
		}

		private void paintHeatmap(Graphics2D g) {
			Rectangle clip = g.getClipBounds();
			if (clip == null) clip = new Rectangle(0, 0, getWidth(), getHeight());
			var scale = getTimescale();
			for (int row = 1; row < rows.size(); row++) {
				int y = heatY(row);
				if (y >= clip.getMaxY()) break;
				if (y + heatHeight() <= clip.y) continue;
				Resource r = rows.get(row);
				long start = timescaleStart(atX(Math.max(0, clip.x - 1)),scale);
				for (int count = 0; start <= timelineEnd && count < MAX_TIMESCALE_PERIODS; count++) {
					long end = nextTimescaleStart(start,scale);
					int x = dateToX(start), right = dateToX(end);
					if (x >= clip.getMaxX()) break;
					TeamPlannerHeatmap.paint(g,heatmap.cell(r,start,end),x,y,Math.max(1,right-x-1),heatHeight());
					if (hasFocus() && row == heatRow && start == heatPeriod) {
						g.setColor(Color.BLACK); g.drawRect(x,y,Math.max(1,right-x-2),heatHeight()-1);
					}
					start = end;
				}
			}
		}

		private void paintSlots(Graphics2D g2) {
			hitAreas.clear();
			Font base = g2.getFont();
			Font nameFont = nameFont();
			for (TeamPlannerService.Slot slot : slots) {
				int row = rowOf(slot.resource());
				if (row < 0) {
					continue;
				}
				int x = dateToX(slot.start());
				int width = barWidth(slot);
				int lane = laneOf.getOrDefault(slot, 0);
				int y = rowTops[row] + 10 + lane * (barHeight() + 6);
				Rectangle rectangle = new Rectangle(x, y, width, barHeight());
				// Coincident bars must also move to the front when painted again.
				hitAreas.putLast(rectangle, slot);
				g2.setColor(fillOf(slot.task()));
				g2.fillRoundRect(x, y, width, barHeight(), 8, 8);
				Color border = borderOf(slot.task());
				if (border != null) {
					g2.setColor(border);
					g2.setStroke(new BasicStroke(2F));
					g2.drawRoundRect(x, y, width, barHeight(), 8, 8);
				}
				if (slot.overallocated()) {
					g2.setColor(FlatUiSupport.errorForeground());
					g2.setStroke(new BasicStroke(2F));
					g2.drawRoundRect(x - 1, y - 1, width + 2, barHeight() + 2, 8, 8);
				}
				if (selection.contains(slot.task())) {
					g2.setColor(FlatUiSupport.accentColor());
					g2.setStroke(new BasicStroke(3F));
					g2.drawRoundRect(x - 2, y - 2, width + 4, barHeight() + 4, 10, 10);
				}
				BarNameLayout.Name name = nameOf.get(slot);
				if (name == null) continue;
				g2.setFont(FontUtil.withJapaneseFallback(nameFont, taskLabel(slot.task())));
				g2.setColor(name.inside() ? ColorLuminance.textOn(fillOf(slot.task())) : FlatUiSupport.tableForeground());
				FontMetrics metrics = g2.getFontMetrics();
				int lineY = y + metrics.getAscent() + (barHeight() - name.lines().size() * metrics.getHeight()) / 2;
				for (String line : name.lines()) {
					g2.drawString(line, name.x(), lineY);
					lineY += metrics.getHeight();
				}
			}
			g2.setFont(base);
		}

		private void paintDragGhost(Graphics2D g2) {
			if (dragged == null || dragOrigin == null || dragPoint == null) {
				return;
			}
			Rectangle original = hitAreas.entrySet().stream().filter(value -> value.getValue() == dragged)
				.map(Map.Entry::getKey).findFirst().orElse(null);
			if (original == null) {
				return;
			}
			int targetRow = targetRow(dragPoint.y);
			int y = targetRow < 0 ? original.y : rowTops[targetRow] + 10;
			int x = original.x + dragPoint.x - dragOrigin.x;
			Color accent = FlatUiSupport.accentColor();
			g2.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 180));
			g2.setStroke(new BasicStroke(2F));
			g2.drawRoundRect(x, y, original.width, original.height, 8, 8);
		}

		/**
		 * The start after dragging a bar {@code dayDelta} days: whole working days of the task's own
		 * calendar, so a 6-hour day moves 6 hours, not the application-wide 8 (#1848). Uses the same
		 * step as the Move Task command.
		 */
		static long dayDragStart(Task task, int dayDelta) {
			return TaskMoveService.moveWorkingDays(task.getEffectiveWorkCalendar(), task.getStart(), dayDelta);
		}

		private void commitDrag(Point release) {
			int dayDelta = Math.round((release.x - dragOrigin.x) / (float) getPixelsPerDay());
			int row = targetRow(release.y);
			Resource sourceResource = dragged.resource();
			Resource target = row >= 0 && rows.get(row) != sourceResource ? rows.get(row) : null;
			Long newStart = null;
			if (dayDelta != 0) {
				newStart = dayDragStart(dragged.task(), dayDelta);
			}
			if (target == null && newStart == null) return;
			try {
				service.applyDrag(dragged.assignment(), target, newStart, settings.isPreventOverallocation(), this);
			} catch (IllegalArgumentException ex) {
				dragWarning.accept(this, ex.getMessage());
			}
		}

		@Override
		public String getToolTipText(MouseEvent event) {
			TeamPlannerService.Slot slot = slotAt(event.getPoint());
			if (slot == null) {
				int row = heatRowAt(event.getPoint());
				if (row < 0) return null;
				long start = timescaleStart(atX(event.getX()),getTimescale());
				long end = nextTimescaleStart(start,getTimescale());
				var r = rows.get(row);
				return TeamPlannerHeatmap.describe(resourceLabel(r),start,end,heatmap.cell(r,start,end));
			}
			Project sourceProject = slot.task().getOwningProject();
			String source = sourceProject == null ? null : PrivacyDisplayMode.isMasked(project)
				? PrivacyDisplayMode.projectName(project) : sourceProject.getName();
			java.text.DateFormat dates = EditOption.getInstance().getShortDateFormat();
			return "<html><b>" + MarkupEscape.escapeHtml(taskLabel(slot.task())) + "</b><br>"
				+ (source == null || source.isBlank() ? "" : UsabilityStrings.text("team.tip.project") + " " + MarkupEscape.escapeHtml(source) + "<br>")
				+ dates.format(new java.util.Date(slot.start())) + " – "
				+ dates.format(new java.util.Date(slot.end())) + "<br>"
				+ java.text.MessageFormat.format(UsabilityStrings.text("team.tip.units"), Math.round(slot.units() * 100D))
				+ (slot.overallocated() ? "<br><b>" + UsabilityStrings.text("team.tip.overallocated") + "</b>" : "") + "</html>";
		}

		private String taskLabel(Task task) {
			return PrivacyDisplayMode.taskName(project, task);
		}

		private String resourceLabel(Resource resource) {
			return resource == null || resource == ResourceImpl.getUnassignedInstance()
				|| !PrivacyDisplayMode.isMasked(project)
					? TeamPlannerService.displayName(resource) : PrivacyDisplayMode.resourceName(project, resource);
		}

		private TeamPlannerService.Slot slotAt(Point point) {
			// Hit-test from the topmost painted bar, for both hover and drag.
			return hitAreas.reversed().entrySet().stream().filter(value -> value.getKey().contains(point))
				.map(Map.Entry::getValue).findFirst().orElse(null);
		}

		private int rowOf(Resource resource) {
			Resource normalized = resource == null ? ResourceImpl.getUnassignedInstance() : resource;
			return rows.indexOf(normalized);
		}

		private int heatRowAt(Point point) {
			int row = targetRow(point.y);
			return row > 0 && point.y >= heatY(row) && point.x >= 0 && atX(point.x) <= timelineEnd ? row : -1;
		}

		private int targetRow(int y) {
			for (int row = 0; row < rows.size(); row++) {
				if (y >= rowTops[row] && y < rowTops[row] + rowHeights[row]) return row;
			}
			return -1;
		}

		private int dateToX(long date) {
			return (int) Math.round((date - timelineStart) / (double) DAY * getPixelsPerDay());
		}

		/** The start of the unit period containing the date, using the Gantt period rules. */
		static long timescaleStart(long date, TeamPlannerViewSettings.Timescale unit) {
			var time = Instant.ofEpochMilli(date).atZone(ZoneOffset.UTC);
			return CalendarUtil.floor(time, unit.calendarField(), unit.calendarAmount()).toInstant().toEpochMilli();
		}

		/** The start of the unit period after the one beginning at {@code start}. */
		static long nextTimescaleStart(long start, TeamPlannerViewSettings.Timescale unit) {
			var time = Instant.ofEpochMilli(start).atZone(ZoneOffset.UTC);
			// Keep the established non-aligned-call contract: non-hour units advance
			// from plan midnight, while the hourly route keeps its input time offset.
			if (unit != TeamPlannerViewSettings.Timescale.HOURS) time = CalendarUtil.dayFloor(time);
			return CalendarUtil.increment(time, unit.calendarField(), unit.calendarAmount()).toInstant().toEpochMilli();
		}

		/** Uses the same configured label and floating project clock as Gantt (ADR-0003). */
		static String timescaleLabel(long start, TeamPlannerViewSettings.Timescale unit) {
			return timescaleLabel(start, nextTimescaleStart(start, unit), unit, false, ganttLabelScale(unit, false));
		}

		private static String timescaleLabel(long start, long end, TeamPlannerViewSettings.Timescale unit,
				boolean upper, TimeScale scale) {
			if (scale == null)
				return DateTimeFormatter.ofPattern("yyyy").withZone(ZoneOffset.UTC)
					.format(Instant.ofEpochMilli(start));
			return TimeScaleComponent.formatCalendarLabel(
				upper ? scale.getText2(start) : scale.getText1(start), start, end, upper);
		}

		private static TimeScale ganttLabelScale(TeamPlannerViewSettings.Timescale unit, boolean upper) {
			TimeScaleManager scales = Configuration.getInstance().getTimeScales();
			for (int index = 0; index < scales.getScaleCount(); index++) {
				TimeScale scale = scales.getScale(index);
				int field = upper ? scale.getCalendarField2() : scale.getCalendarField1();
				int count = upper ? scale.getNumber2() : scale.getNumber1();
				boolean matchingField = field == unit.calendarField()
					|| (unit == TeamPlannerViewSettings.Timescale.DAYS && field == java.util.Calendar.DAY_OF_MONTH);
				if (matchingField && (count == unit.calendarAmount()
						|| (!upper && unit == TeamPlannerViewSettings.Timescale.HOURS)))
					return scale;
			}
			return null;
		}

		/** Keeps a period's label visible when its start is before the left edge of the viewport. */
		static int visibleLabelStartX(int periodStartX) {
			return Math.max(0, periodStartX) + 3;
		}

		static String ellipsize(String value, FontMetrics metrics, int width) {
			String text = value == null ? "" : value;
			if (metrics.stringWidth(text) <= width) {
				return text;
			}
			while (!text.isEmpty() && metrics.stringWidth(text + "…") > width) {
				text = text.substring(0, text.length() - 1);
			}
			return text + "…";
		}
	}

	/**
	 * The fixed resource-name column of the Team Planner. It shares the canvas row geometry, so a name always lines
	 * up with its bars, and its right edge can be dragged to widen the column. It is the scroll pane's row header,
	 * which keeps it in place while the timeline scrolls sideways.
	 */
	static final class TeamPlannerRowHeader extends JComponent {
		private static final long serialVersionUID = 1L;
		static final int MIN_WIDTH = 80;
		static final int DEFAULT_WIDTH = 180;
		private final TeamPlannerCanvas canvas;
		TeamPlannerRowHeader(TeamPlannerCanvas canvas) {
			this.canvas = canvas;
			com.microproject.ui.util.LocaleOrientation.keepLeftToRight(this);
			setOpaque(true);
			setBackground(ThemeColor.of(FlatUiSupport::panelBackground));
			ToolTipManager.sharedInstance().registerComponent(this);
		}

		/** The whole name of a resource whose name is shortened in the column. */
		@Override
		public String getToolTipText(MouseEvent event) {
			int row = rowAt(event.getY());
			if (row < 0) return null;
			String name = canvas.resourceLabel(canvas.rows.get(row));
			return shownName(name).equals(name) ? null : "<html>" + MarkupEscape.escapeHtml(name) + "</html>";
		}

		private String shownName(String name) {
			return TeamPlannerCanvas.ellipsize(name, getFontMetrics(nameFont(name)), getWidth() - 20);
		}

		private static Font nameFont(String name) {
			return FontUtil.withJapaneseFallback(FlatUiSupport.uiFont(), name);
		}

		private int rowAt(int y) {
			for (int row = 0; row < canvas.rowTops.length; row++) {
				if (y >= canvas.rowTops[row] && y < canvas.rowTops[row] + canvas.rowHeights[row]) return row;
			}
			return -1;
		}

		@Override
		public Dimension getPreferredSize() {
			int width = getParent() instanceof JViewport viewport && viewport.getWidth() > 0
				? viewport.getWidth() : DEFAULT_WIDTH;
			return new Dimension(width, canvas.getPreferredSize().height);
		}

		@Override
		protected void paintComponent(Graphics graphics) {
			Graphics2D g2 = (Graphics2D) graphics.create();
			try {
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setColor(FlatUiSupport.panelBackground());
				g2.fillRect(0, 0, getWidth(), getHeight());
				for (int row = 0; row < canvas.rowTops.length; row++) {
					int y = canvas.rowTops[row];
					canvas.paintRowBackground(g2, row, getWidth());
					g2.setColor(FlatUiSupport.tableForeground());
					String name = canvas.resourceLabel(canvas.rows.get(row));
					g2.setFont(nameFont(name));
					g2.drawString(shownName(name), 10, y + 31);
				}
			} finally {
				g2.dispose();
			}
		}
	}

	/** The date strip above the timeline. It is the scroll pane's column header, so it stays while rows scroll. */
	static final class TeamPlannerDateHeader extends JComponent {
		private static final long serialVersionUID = 1L;
		private final TeamPlannerCanvas canvas;

		TeamPlannerDateHeader(TeamPlannerCanvas canvas) {
			this.canvas = canvas;
			com.microproject.ui.util.LocaleOrientation.keepLeftToRight(this);
			setOpaque(true);
		}

		@Override
		public Dimension getPreferredSize() {
			return new Dimension(canvas.getPreferredSize().width, TeamPlannerCanvas.HEADER_HEIGHT);
		}

		@Override
		protected void paintComponent(Graphics graphics) {
			Graphics2D g2 = (Graphics2D) graphics.create();
			try {
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setFont(FlatUiSupport.ganttHeaderFont());
				g2.setColor(FlatUiSupport.spreadsheetHeaderBackground());
				g2.fillRect(0, 0, getWidth(), getHeight());
				int middle = TeamPlannerCanvas.HEADER_HEIGHT / 2;
				TeamPlannerViewSettings.Timescale[] units = canvas.headerUnits();
				paintBand(g2, units[0], 0, middle, true);
				g2.setColor(FlatUiSupport.ganttHeaderGridColor());
				g2.fillRect(0, middle, getWidth(), 1);
				paintBand(g2, units[1], middle, TeamPlannerCanvas.HEADER_HEIGHT, false);
				g2.setColor(FlatUiSupport.ganttHeaderGridColor());
				g2.fillRect(0, getHeight() - 1, getWidth(), 1);
			} finally {
				g2.dispose();
			}
		}

		/** Draws one header band: a tick at each unit boundary and the period's start label when it fits. */
		private void paintBand(Graphics2D g2, TeamPlannerViewSettings.Timescale unit, int top, int bottom, boolean upper) {
			TimeScale scale = TeamPlannerCanvas.ganttLabelScale(unit, upper);
			FontMetrics metrics = g2.getFontMetrics();
			long period = TeamPlannerCanvas.timescaleStart(canvas.timelineStart, unit);
			for (int guard = 0; period <= canvas.timelineEnd && guard < TeamPlannerCanvas.MAX_TIMESCALE_PERIODS;
					guard++, period = TeamPlannerCanvas.nextTimescaleStart(period, unit)) {
				long next = TeamPlannerCanvas.nextTimescaleStart(period, unit);
				int x = canvas.dateToX(period);
				int labelX = TeamPlannerCanvas.visibleLabelStartX(x);
				int available = canvas.dateToX(next) - labelX - 3;
				g2.setColor(FlatUiSupport.ganttHeaderGridColor());
				g2.fillRect(x, top, 1, bottom - top);
				String label = TeamPlannerCanvas.timescaleLabel(period, next, unit, upper, scale);
				if (available >= metrics.stringWidth(label)) {
					g2.setColor(FlatUiSupport.headerForeground());
					g2.drawString(label, labelX, bottom - metrics.getDescent() - 1);
				}
			}
		}
	}
}
