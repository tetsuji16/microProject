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
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.geom.RoundRectangle2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.Toolkit;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.image.BufferedImage;
import java.text.DateFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;

import com.microproject.util.DateTime;
import com.microproject.ui.frame.ViewPictureClipboard;
import com.microproject.ui.theme.ThemeColor;
import com.microproject.ui.view.TaskFontStyle;
import com.microproject.ui.view.TimelineVisibilityCommand;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectHierarchyQueries;
import com.microproject.model.task.Task;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.ui.help.HelpUtil;
import com.microproject.ui.util.ColorLuminance;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.util.FontUtil;
import com.microproject.ui.util.FlatLafDialog;
import com.microproject.ui.util.ScheduleDateDisplay;

/** Concise, selectable project timeline suitable for status communication. */
public final class TimelineDialogBox extends FlatLafDialog {
	private static final long serialVersionUID = 1L;
	/** Client property of an embedded timeline panel that carries its {@link TimelineDialogBox}. */
	public static final String DIALOG_PROPERTY = "microproject.timelineDialog";
	private static final int LEFT = 80;
	private static final int AXIS_OFFSET = 56;
	private static final int BAR_TAIL = 34;
	private static final long MAX_PICTURE_PIXELS = 64L * 1024L * 1024L;
	private final Project project;
	private final List<Task> tasks = new ArrayList<>();
	private final TimelineViewSettings settings;
	private final Runnable refreshStyles = this::refreshTimelineStyles;
	private final TimelineCanvas canvas = new TimelineCanvas();
	private final JTable chooser;
	private final JButton selectMilestones = new JButton(UsabilityStrings.text("timeline.selectMilestones"));
	private final JButton clear = new JButton(UsabilityStrings.text("common.clear"));
	private final JSlider zoomSlider = new JSlider(100, 400, 100);
	private Runnable closeAction = this::dispose;
	private Runnable selectionListener = () -> { };
	private int selectedBar = -1;

	/** How large a copied timeline picture is. */
	public enum PictureSize { EMAIL, PRESENTATION, FULL }

	public TimelineDialogBox(Frame owner, Project project) {
		super(owner, UsabilityStrings.text("timeline.title"), false);
		HelpUtil.addDocHelp(getRootPane(), "Timeline");
		getAccessibleContext().setAccessibleDescription(UsabilityStrings.text("timeline.hint"));
		PopupDialogSupport.bindEscapeToDispose(this);
		this.project = project;
		var styles = project.getOrCreateTransientDocumentState(TimelineStyleStore.class,TimelineStyleStore::new);
		settings = new TimelineViewSettings(styles);
		styles.listen(refreshStyles);
		loadTasks();
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		setLayout(new BorderLayout(8, 8));
		add(FlatUiSupport.hintLabel(UsabilityStrings.text("timeline.hint")), BorderLayout.NORTH);
		chooser = new JTable(new TaskChoiceModel());
		chooser.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
		chooser.setAutoCreateRowSorter(true);
		chooser.getColumnModel().getColumn(0).setMaxWidth(52);
		chooser.getSelectionModel().addListSelectionListener(event -> {
			if (event.getValueIsAdjusting()) return;
			if (!getSelectedTasks().isEmpty()) selectedBar = -1;
			canvas.repaint();
			selectionListener.run();
		});
		zoomSlider.setVisible(false);
		zoomSlider.getAccessibleContext().setAccessibleName(UsabilityStrings.text("timeline.panZoom"));
		zoomSlider.addChangeListener(event -> canvas.refresh());
		JPanel timelinePane = new JPanel(new BorderLayout());
		timelinePane.add(zoomSlider, BorderLayout.NORTH);
		timelinePane.add(new JScrollPane(canvas), BorderLayout.CENTER);
		JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(chooser), timelinePane);
		split.setResizeWeight(0.28D);
		add(split, BorderLayout.CENTER);
		JPanel buttons = new JPanel();
		selectMilestones.addActionListener(event -> {
			displayTasks(tasks.stream().filter(Task::isMilestone).toList(), true);
		});
		clear.addActionListener(event -> {
			displayTasks(tasks, false);
		});
		JButton close = new JButton(UsabilityStrings.text("common.close"));
		getRootPane().setDefaultButton(close); // Enter presses the primary command (Windows/Office dialog rule)
		close.setName("timelineClose");
		close.addActionListener(event -> closeAction.run());
		refreshChooserActions();
		buttons.add(selectMilestones); buttons.add(clear); buttons.add(close);
		add(buttons, BorderLayout.SOUTH);
		DialogSizing.applyInitialSize(this, new Dimension(900, 480), new Dimension(1100, 620), owner);
		FlatUiSupport.styleDialogRoot(getRootPane());
		FlatUiSupport.styleDialogComponents(getContentPane());
	}

	/** Creates the same timeline UI for embedding in a document view. */
	public static JPanel createEmbeddedPanel(Frame owner, Project project, Runnable closeAction) {
		TimelineDialogBox dialog = new TimelineDialogBox(owner, project);
		dialog.closeAction = java.util.Objects.requireNonNull(closeAction);
		JPanel panel = PopupDialogSupport.detachContentPanel(dialog, "Timeline");
		panel.putClientProperty(DIALOG_PROPERTY, dialog);
		panel.putClientProperty(ViewSettingsState.PROPERTY, dialog.settings);
		panel.putClientProperty(ViewSettingsState.REFRESH_PROPERTY, (Runnable) dialog::settingsChanged);
		return panel;
	}

	public TimelineViewSettings getSettings() { return settings; }

	public int selectedBar() { return settings.containsBar(selectedBar) ? selectedBar : -1; }
	public boolean canEditSelectedBar() { return selectedBar() >= 0 && !project.isReadOnly(); }
	public boolean changeSelectedBarRange(int bar, TimelineViewSettings.BarRange range) {
		return bar == selectedBar() && TimelineRangeCommand.change(project,settings,bar,range);
	}
	public TimelineViewSettings.BarRange selectedAxisRule() {
		var selected = settings.barRangeOverride(selectedBar());
		return selected == null ? settings.getInheritedBarRange() : selected;
	}


	private void refreshTimelineStyles() { settingsChanged(); selectionListener.run(); }

	public boolean changeSelectedTaskStyle(java.util.Collection<Task> targets, java.util.function.UnaryOperator<TimelineTaskStyle> mutation) {
		return TimelineAppearanceCommand.apply(project,settings,targets,mutation,() -> {});
	}


	/** Called when the user changes the selection of the task chooser. */
	public void setSelectionListener(Runnable listener) { selectionListener = listener == null ? () -> { } : listener; }

	private void loadTasks() {
		tasks.clear();
		for (Task task : ProjectHierarchyQueries.outline(project)) {
			if (!task.isSummary()) tasks.add(task);
		}
	}

	/** Re-reads the project's tasks after a change that adds or removes tasks, keeping the chooser selection. */
	public void reloadTasks() {
		List<Task> selected = getSelectedTasks();
		loadTasks();
		((AbstractTableModel) chooser.getModel()).fireTableDataChanged();
		selectTasks(selected);
		refreshChooserActions();
		canvas.refresh();
	}

	/** Applies the settings after a Format command changed them. */
	public void settingsChanged() {
		refreshChooserActions();
		zoomSlider.setVisible(settings.isShowPanZoom());
		if (!settings.isShowPanZoom()) zoomSlider.setValue(100);
		canvas.refresh();
		chooser.repaint();
	}

	/** The chooser rows the user has selected, as tasks. */
	public List<Task> getSelectedTasks() {
		List<Task> selected = new ArrayList<>();
		for (int viewRow : chooser.getSelectedRows()) {
			int row = chooser.convertRowIndexToModel(viewRow);
			if (row >= 0 && row < tasks.size()) selected.add(tasks.get(row));
		}
		return selected;
	}

	/** Selects the given tasks in the chooser. */
	public void selectTasks(List<Task> toSelect) {
		var selection = chooser.getSelectionModel();
		selection.setValueIsAdjusting(true);
		try {
			chooser.clearSelection();
			var requested = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Task, Boolean>());
			requested.addAll(toSelect);
			for (int row = 0; row < tasks.size() && !requested.isEmpty(); row++) {
				if (!requested.remove(tasks.get(row))) continue;
				int viewRow = chooser.convertRowIndexToView(row);
				if (viewRow >= 0) chooser.addRowSelectionInterval(viewRow, viewRow);
			}
		} finally { selection.setValueIsAdjusting(false); }
	}

	private void refreshChooserActions() {
		List<Task> editable = TimelineVisibilityCommand.editableTargets(project, tasks);
		selectMilestones.setEnabled(editable.stream().anyMatch(task -> task.isMilestone() && !task.isDisplayOnTimeline()));
		clear.setEnabled(editable.stream().anyMatch(Task::isDisplayOnTimeline));
	}

	/** Shows or hides the given tasks on the timeline as one undoable edit. */
	public void displayTasks(List<Task> targets, boolean display) {
		TimelineVisibilityCommand.apply(project, targets, display, () -> {
			refreshChooserActions();
			if (!tasks.isEmpty()) ((AbstractTableModel) chooser.getModel()).fireTableRowsUpdated(0, tasks.size() - 1);
			canvas.refresh();
			selectionListener.run();
		});
	}

	/** Applies callout style and any required timeline visibility as one Undo step. */
	public void setCallouts(List<Task> targets, boolean callout) {
		TimelineVisibilityCommand.applyCallout(project, targets, callout, settings, () -> {
			settingsChanged();
			selectionListener.run();
		});
	}

	public boolean canInsertBar() {
		if (project.isReadOnly() || !settings.canAddBar()) return false;
		List<Task> selected = getSelectedTasks();
		return selected.isEmpty() || !TimelineVisibilityCommand.editableTargets(project, selected).isEmpty();
	}

	/** An empty selection adds an empty bar; a nonempty selection moves only live editable tasks. */
	public int insertBar() {
		if (project.isReadOnly() || !settings.canAddBar()) return -1;
		List<Task> selected = getSelectedTasks();
		List<Task> editable = TimelineVisibilityCommand.editableTargets(project, selected);
		if (!selected.isEmpty() && editable.isEmpty()) return -1;
		int bar = settings.addBar();
		if (bar < 0) return -1;
		for (Task task : editable) settings.setBarOf(task.getUniqueId(), bar);
		displayTasks(editable, true);
		settings.refreshStyles();
		return bar;
	}

	/** Creates a task or milestone, shows it on the timeline (as a callout when asked) and selects it. */
	public Task insertNewTask(boolean milestone, boolean callout) {
		if (project.isReadOnly()) return null;
		var editSupport = project.getUndoController() == null ? null : project.getUndoController().getEditSupport();
		if (editSupport != null) editSupport.beginUpdate();
		Task created;
		try {
			created = (Task) project.createLocalTaskNode(null).getImpl();
			created.setName(UsabilityStrings.text(milestone ? "insert.milestone.name"
				: callout ? "timeline.newCallout" : "timeline.newTask"));
			if (milestone) created.setDuration(0L);
			created.setDisplayOnTimeline(true);
		} finally {
			if (editSupport != null) editSupport.endUpdate();
		}
		settings.setCallout(created.getUniqueId(), callout);
		if (settings.getBarCount() > 1) settings.setBarOf(created.getUniqueId(), settings.getBarCount() - 1);
		reloadTasks();
		selectTasks(List.of(created));
		return created;
	}

	/** Every non-summary task of the project, in outline order, whether or not it is shown on the timeline. */
	public List<Task> allTasks() {
		return List.copyOf(tasks);
	}

	/** The tasks shown on the timeline, in outline order. */
	public List<Task> displayedTasks() {
		return tasks.stream().filter(Task::isDisplayOnTimeline).toList();
	}

	/** The start and finish the timeline axis spans, honouring an explicit date range. */
	public long[] axisRange() { return projectAxis(-1).bounds(); }

	/** Each actual selected bar may have an independent axis; old bars inherit the legacy one. */
	public long[] axisRange(int bar) { return projectAxis(bar).bounds(); }

	private TimelineAxisProjection.Axis projectAxis(int bar) {
		return TimelineAxisProjection.axis(settings,bar,displayedTasks(),project.getStart(),project.getEnd());
	}

	/** Renders the timeline as a picture; {@code null} when it would be too large. */
	public BufferedImage renderPicture(PictureSize size) {
		Dimension preferred = canvas.pictureSize();
		int width = Math.max(1, preferred.width);
		int height = Math.max(1, preferred.height);
		double scale = switch (size) {
			case EMAIL -> Math.min(1D, 640D / width);
			case PRESENTATION -> Math.max(1D, 1920D / width);
			case FULL -> 1D;
		};
		int imageWidth = (int) Math.max(1, Math.round(width * scale));
		int imageHeight = (int) Math.max(1, Math.round(height * scale));
		if ((long) imageWidth * imageHeight > MAX_PICTURE_PIXELS) return null;
		BufferedImage image = new BufferedImage(imageWidth, imageHeight, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = image.createGraphics();
		try {
			// The raster starts as white so an unpainted pixel is never black. The visible
			// picture background is painted by paintForPicture from the canvas background,
			// so this fill does not decide the picture colour.
			g.setColor(Color.WHITE);
			g.fillRect(0, 0, imageWidth, imageHeight);
			g.scale(scale, scale);
			canvas.paintForPicture(g, width, height);
		} finally {
			g.dispose();
		}
		return image;
	}

	/** Copies the timeline picture to the clipboard; false when nothing was copied. */
	public boolean copyPicture(PictureSize size) {
		if (GraphicsEnvironment.isHeadless()) return false;
		BufferedImage image = renderPicture(size);
		if (image == null) return false;
		Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new ViewPictureClipboard.ImageTransferable(image), null);
		return true;
	}

	private final class TaskChoiceModel extends AbstractTableModel {
		private static final long serialVersionUID = 1L;
		@Override public int getRowCount() { return tasks.size(); }
		@Override public int getColumnCount() { return 4; }
		@Override public String getColumnName(int column) {
			return switch (column) { case 0 -> UsabilityStrings.text("timeline.show"); case 1 -> UsabilityStrings.text("common.task"); case 2 -> UsabilityStrings.text("common.start"); default -> UsabilityStrings.text("common.finish"); };
		}
		@Override public Class<?> getColumnClass(int column) { return column == 0 ? Boolean.class : String.class; }
		@Override public boolean isCellEditable(int row, int column) { return column == 0 && !tasks.get(row).isReadOnly(); }
		@Override public Object getValueAt(int row, int column) {
			Task task = tasks.get(row);
			return switch (column) {
				case 0 -> task.isDisplayOnTimeline();
				case 1 -> PrivacyDisplayMode.taskName(task);
				case 2 -> ScheduleDateDisplay.date(DateFormat.SHORT).format(new Date(task.getStart()));
				default -> ScheduleDateDisplay.date(DateFormat.SHORT).format(new Date(task.getEnd()));
			};
		}
		@Override public void setValueAt(Object value, int row, int column) {
			if (isCellEditable(row, column) && value instanceof Boolean display)
				displayTasks(List.of(tasks.get(row)), display);
		}
	}

	/** The font of a task on the timeline, from the text style of the timeline and the font of the task. */
	static Font taskFont(Font base, Task task) {
		var fallback = TimelineTaskStyle.fromTask(task);
		if (base.isBold() && !fallback.bold()) fallback = new TimelineTaskStyle(fallback.family(),fallback.size(),fallback.color(),
			true,fallback.italic(),fallback.strikethrough(),fallback.underline(),fallback.background(),false);
		return taskFont(base,task,fallback);
	}
	private static Font taskFont(Font base, Task task, TimelineTaskStyle text) {
		// Keep the old inherited Text Styles weight and fallback family.
		int style = (text.bold() ? Font.BOLD : Font.PLAIN) | (text.italic() ? Font.ITALIC : Font.PLAIN);
		String family = text.family();
		float size = text.size() > 0 ? text.size() : base.getSize2D();
		Font font = family == null || family.isBlank() ? base : TaskFontStyle.createFont(family, style, Math.round(size));
		return FontUtil.withJapaneseFallback(font.deriveFont(style, size), PrivacyDisplayMode.taskName(task));
	}

	/** A task with the pixels of its bar and the place of its name; no name when it is not written at the bar. */
	private record PlacedTask(Task task, int left, int right, BarNameLayout.Name name) { }

	private final class TimelineCanvas extends JPanel {
		private static final long serialVersionUID = 1L;
		private TimelineHitIndex<Task> screenHits;
		private TimelineHitIndex<Integer> screenBars;
		TimelineCanvas() {
			setName("timelineCanvas");
			addMouseListener(new MouseAdapter() {
				@Override public void mousePressed(MouseEvent event) {
					if (!javax.swing.SwingUtilities.isLeftMouseButton(event)) return;
					if (screenHits == null) return; // never interpret pre-layout coordinates
					Task hit = screenHits.hit(event.getPoint(), TimelineCanvas.this::isLiveShownTask);
					if (hit == null && event.isControlDown()) return;
					Integer bar = hit == null && screenBars != null ? screenBars.hit(event.getPoint(), settings::containsBar) : null;
					selectedBar = bar == null ? -1 : bar;
					selectTasks(TimelineHitIndex.selection(getSelectedTasks(), hit, event.isControlDown()));
					// Selection of empty sections has no JTable event if no task was selected.
					repaint();
					selectionListener.run();
				}
			});
			com.microproject.ui.util.LocaleOrientation.keepLeftToRight(this);
			setBackground(ThemeColor.of(FlatUiSupport::dataSurfaceBackground));
			setPreferredSize(new Dimension(900, 520));
			// The room for the names, and so the number of lanes, depends on the width.
			addComponentListener(new ComponentAdapter() {
				@Override public void componentResized(ComponentEvent event) {
					screenHits = null; screenBars = null; updatePreferredSize(); revalidate();
				}
			});
		}
		private boolean isLiveShownTask(Task task) {
			return task.isDisplayOnTimeline() && task.getOwningProject() == project
				&& project.getTasks().stream().anyMatch(candidate -> candidate == task);
		}

		void refresh() { screenHits = null; screenBars = null; updatePreferredSize(); revalidate(); repaint(); }

		private int contentWidth() { return Math.max(300, (int) Math.round(900 * zoomSlider.getValue() / 100D)); }

		/** Tasks of one timeline bar packed into lanes; a single lane when overlapped tasks are hidden. */
		private List<List<PlacedTask>> lanesOf(List<Task> barTasks, int width, long[] range) {
			List<List<PlacedTask>> lanes = new ArrayList<>();
			List<List<BarNameLayout.Item>> taken = new ArrayList<>();
			for (Task task : barTasks) {
				PlacedTask placed = place(task, width, range);
				BarNameLayout.Item item = BarNameLayout.Item.of(task.getStart(), task.getEnd(), placed.left(), placed.right(), placed.name());
				int lane = settings.isShowOverlapped() ? BarNameLayout.addToLane(taken, item, true) : 0;
				if (lane == lanes.size()) lanes.add(new ArrayList<>());
				lanes.get(lane).add(placed);
			}
			return lanes;
		}

		private static int rightEdge(int width) { return Math.max(LEFT + 1, width - 40); }

		private boolean hasProgressBar(Task task) {
			return !task.isMilestone() && settings.isShowProgress() && task.getPercentComplete() > 0D;
		}

		/** The bar of a task and the place of its name, the one source for lanes, height and painting. */
		private PlacedTask place(Task task, int width, long[] range) {
			int right = rightEdge(width);
			int x1 = taskLeft(task,range[0],range[1],right);
			int x2 = taskRight(task,x1,range[0],range[1],right);
			int barLeft = x1, barRight = x2;
			if (task.isMilestone()) {
				int half = settings.laneHeight() / 2;
				barLeft = x1 - half;
				barRight = x1 + half;
			}
			BarNameLayout.Name name = null;
			if (settings.isBarLabels() && !settings.isCallout(task.getUniqueId())) {
				Color fill = barColor(task);
				// A name across the finished and the open part must be readable on both.
				boolean oneTextColor = !hasProgressBar(task)
					|| ColorLuminance.textOn(fill).equals(ColorLuminance.textOn(progressColor(fill)));
				name = BarNameLayout.place(PrivacyDisplayMode.taskName(task),
					getFontMetrics(taskFont(styled(TimelineViewSettings.TextItem.LABEL), task, settings.taskStyle(task))), barLeft, barRight, 8,
					!task.isMilestone() && oneTextColor, settings.getTextLines(), 4, width - 4);
			}
			return new PlacedTask(task, barLeft, barRight, name);
		}

		private int taskLeft(Task task,long min,long max,int right) {
			return new TimelineAxisProjection.Axis(min,max).leftOf(task,LEFT,right);
		}
		private int taskRight(Task task,int x,long min,long max,int right) {
			return new TimelineAxisProjection.Axis(min,max).rightOf(task,x,LEFT,right);
		}

		private int lanePitch() { return settings.laneHeight() + 22 + (settings.isShowTaskDates() ? 12 : 0) + calloutExtra(); }

		/** Height the callout text boxes hang below a bar, so a callout never overlaps the next lane. */
		private int calloutExtra() {
			int extra = 0;
			Font labelFont = styled(TimelineViewSettings.TextItem.LABEL);
			for (Task task : displayedTasks()) {
				if (!settings.isCallout(task.getUniqueId())) continue;
				int lineHeight = getFontMetrics(taskFont(labelFont, task, settings.taskStyle(task))).getHeight();
				extra = Math.max(extra, 10 + settings.getTextLines() * lineHeight + 6);
			}
			return extra;
		}

		private int barSectionHeight(int laneCount) {
			return AXIS_OFFSET + Math.max(1, laneCount) * lanePitch() + BAR_TAIL;
		}

		private List<Task> tasksOfBar(int bar,long[] range) {
			var axis = new TimelineAxisProjection.Axis(range[0],range[1]);
			return displayedTasks().stream().filter(task -> settings.barOf(task.getUniqueId()) == bar
				&& axis.intersects(task)).toList();
		}

		void updatePreferredSize() {
			setPreferredSize(new Dimension(contentWidth(), heightFor(Math.max(contentWidth(), getWidth()))));
		}

		Dimension pictureSize() { return new Dimension(contentWidth(), heightFor(contentWidth())); }

		private int heightFor(int width) {
			int height = 20;
			for (int bar = 0; bar < settings.getBarCount(); bar++) {
				long[] range=axisRange(bar);
				height += barSectionHeight(lanesOf(tasksOfBar(bar,range),width,range).size());
			}
			return Math.max(220, height);
		}

		@Override protected void paintComponent(Graphics graphics) {
			super.paintComponent(graphics);
			var hits = new TimelineHitIndex<Task>();
			var bars = new TimelineHitIndex<Integer>();
			paintTimeline((Graphics2D) graphics.create(), getWidth(), hits,bars);
			screenHits = hits; screenBars = bars;
		}

		void paintForPicture(Graphics2D g, int width, int height) {
			g.setColor(getBackground());
			g.fillRect(0, 0, width, height);
			paintTimeline((Graphics2D) g.create(), width, null,null);
		}

		private Font styled(TimelineViewSettings.TextItem item) {
			CalendarViewSettings.TextStyle style = settings.getTextStyle(item);
			Font font = FlatUiSupport.uiFont();
			if (style.size() > 0) font = font.deriveFont((float) style.size());
			return style.bold() ? font.deriveFont(Font.BOLD) : font;
		}

		private void paintTimeline(Graphics2D g, int width, TimelineHitIndex<Task> hits, TimelineHitIndex<Integer> bars) {
			try {
				g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				Font labelFont = styled(TimelineViewSettings.TextItem.LABEL);
				Font dateFont = styled(TimelineViewSettings.TextItem.DATES);
				g.setFont(labelFont);
				// Even an empty timeline has its own axis and selectable section.
				int right = rightEdge(width);
				List<Task> selected = getSelectedTasks();
				int top = 10;
				DateFormat medium = ScheduleDateDisplay.date(DateFormat.MEDIUM);
				for (int bar = 0; bar < settings.getBarCount(); bar++) {
					long[] range=axisRange(bar);
					long min=range[0],max=range[1];
					List<Task> barTasks = tasksOfBar(bar,range);
					List<List<PlacedTask>> lanes = lanesOf(barTasks,width,range);
					int sectionHeight = barSectionHeight(lanes.size());
					if (bars != null) {
						bars.record(bar,new Rectangle(0,top,width,sectionHeight));
						if (selectedBar() == bar) {
							g.setColor(FlatUiSupport.accentColor());
							g.setStroke(new BasicStroke(2F));g.drawRect(1,top,width-3,sectionHeight-1);
						}
					}
					int axisY = top + AXIS_OFFSET - 10;
					g.setColor(FlatUiSupport.headerForeground()); g.setStroke(new BasicStroke(2F)); g.drawLine(LEFT, axisY, right, axisY);
					if (settings.isShowDates()) {
						g.setFont(dateFont); g.setColor(FlatUiSupport.headerForeground());
						g.drawString(medium.format(new Date(min)), LEFT, axisY - 24);
						String finish = medium.format(new Date(max));
						g.drawString(finish, right - g.getFontMetrics().stringWidth(finish), axisY - 24);
					}
					if (settings.isShowTimescale()) paintTimescale(g, dateFont, min, max, right, axisY);
					g.setFont(labelFont);
					if (barTasks.isEmpty()) {
						g.setColor(FlatUiSupport.secondaryForeground());
						g.drawString(UsabilityStrings.text("timeline.emptyBar"), LEFT, axisY + 28);
					}
					int laneIndex = 0;
					for (List<PlacedTask> lane : lanes) {
						int y = axisY + 26 + laneIndex++ * lanePitch();
						for (PlacedTask placed : lane) paintTask(g, placed, y, min, max, right, selected.contains(placed.task()), labelFont, dateFont, hits);
					}
					if (settings.isShowToday()) {
						long now = DateTime.localNow();
						if (now >= min && now <= max) {
							int today = position(now, min, max, right);
							g.setFont(dateFont);
							g.setColor(FlatUiSupport.errorForeground()); g.setStroke(new BasicStroke(1.5F));
							g.drawLine(today, axisY - 15, today, top + sectionHeight - BAR_TAIL / 2);
							g.drawString(UsabilityStrings.text("common.today"), today + 4, axisY - 8);
						}
					}
					top += sectionHeight;
				}
			} finally { g.dispose(); }
		}

		private void paintTimescale(Graphics2D g, Font font, long min, long max, int right, int axisY) {
			LocalDate day = ScheduleDateDisplay.day(min).withDayOfMonth(1);
			DateTimeFormatter label = DateTimeFormatter.ofPattern("MMM");
			g.setFont(font);
			g.setStroke(new BasicStroke(1F));
			int lastLabelEnd = -1;
			for (int guard = 0; guard < 600; guard++) {
				long at = ScheduleDateDisplay.midnight(day);
				if (at > max) break;
				if (at >= min) {
					int x = position(at, min, max, right);
					g.setColor(FlatUiSupport.headerForeground());
					g.drawLine(x, axisY - 4, x, axisY + 4);
					String text = day.format(label);
					if (x > lastLabelEnd) {
						g.setColor(FlatUiSupport.tableForeground());
						g.drawString(text, x + 2, axisY + 14);
						lastLabelEnd = x + g.getFontMetrics().stringWidth(text) + 6;
					}
				}
				day = day.plusMonths(1);
			}
		}

		private Color barColor(Task task) {
			var text = settings.taskStyle(task);
			if (text.fillOverride() && text.background() != null && !settings.isCallout(task.getUniqueId()))
				return new Color(text.background());
			return task.isInactiveTask() ? FlatUiSupport.disabledForeground()
				: task.isManuallyScheduled() ? FlatUiSupport.accentColor().darker() : FlatUiSupport.ribbonAccentColor();
		}

		private static Color progressColor(Color bar) { return bar.darker().darker(); }

		private void paintTask(Graphics2D g, PlacedTask placed, int y, long min, long max, int right, boolean selected, Font labelFont, Font dateFont, TimelineHitIndex<Task> hits) {
			Task task = placed.task();
			int barHeight = settings.laneHeight();
			int x1 = taskLeft(task,min,max,right);
			int x2 = taskRight(task,x1,min,max,right);
			Color color = barColor(task);
			g.setColor(color);
			int top = y - barHeight / 2;
			Shape barShape;
			if (task.isMilestone()) {
				int half = barHeight / 2;
				barShape = new Polygon(new int[] { x1, x1 + half, x1, x1 - half }, new int[] { y - half, y, y + half, y }, 4);
				g.fill(barShape);
			} else {
				barShape = new RoundRectangle2D.Double(x1, top, x2 - x1, barHeight, 8, 8);
				g.fill(barShape);
				if (hasProgressBar(task)) {
					int done=new TimelineAxisProjection.Axis(min,max).progressWidth(task,x1,x2,LEFT,right);
					if (done>0) {
						g.setColor(progressColor(color));
						g.fillRoundRect(x1,top,done,barHeight,8,8);
					}
				}
			}
			if (hits != null) hits.record(task, barShape);
			if (selected) {
				g.setColor(FlatUiSupport.accentColor()); g.setStroke(new BasicStroke(2F));
				g.drawRoundRect(x1 - 2, top - 2, Math.max(4, x2 - x1) + 4, barHeight + 4, 10, 10);
			}
			boolean callout = settings.isCallout(task.getUniqueId());
			var textStyle = settings.taskStyle(task);
			Integer labelBackground = textStyle.fillOverride() && !callout ? null : textStyle.background();
			int below = y + barHeight / 2;
			if (callout || settings.isBarLabels()) {
				g.setFont(taskFont(labelFont, task, settings.taskStyle(task)));
				FontMetrics fm = g.getFontMetrics();
				BarNameLayout.Name name = placed.name();
				List<String> lines = callout ? wrap(PrivacyDisplayMode.taskName(task), fm, 150, settings.getTextLines()) : name.lines();
				int textWidth = 0;
				for (String line : lines) textWidth = Math.max(textWidth, fm.stringWidth(line));
				int textHeight = lines.size() * fm.getHeight();
				int textX = callout ? Math.max(LEFT, Math.min(x1, right - textWidth - 8)) : name.x();
				int textY = callout ? below + 10 + fm.getAscent() : y - textHeight / 2 + fm.getAscent();
				if (hits != null && (callout || textWidth > 0)) {
					// Names outside bars, and callout boxes, select the same task as their bar.
					var label = callout
						? new RoundRectangle2D.Double(textX - 4, textY - fm.getAscent() - 2, textWidth + 8, textHeight + 4, 6, 6)
						: new Rectangle(textX - 2, textY - fm.getAscent(), textWidth + 4, textHeight);
					hits.record(task, label);
				}
				if (callout) {
					g.setColor(FlatUiSupport.headerForeground()); g.setStroke(new BasicStroke(1F));
					g.drawLine(x1, below, x1, below + 10);
					g.setColor(labelBackground == null ? FlatUiSupport.dataSurfaceBackground() : new Color(labelBackground));
					g.fillRoundRect(textX - 4, textY - fm.getAscent() - 2, textWidth + 8, textHeight + 4, 6, 6);
					g.setColor(FlatUiSupport.headerForeground());
					g.drawRoundRect(textX - 4, textY - fm.getAscent() - 2, textWidth + 8, textHeight + 4, 6, 6);
					below = textY - fm.getAscent() + textHeight + 4;
				} else if (labelBackground != null) {
					g.setColor(new Color(labelBackground));
					g.fillRect(textX - 2, textY - fm.getAscent(), textWidth + 4, textHeight);
				}
				Color chosen = textStyle.color() == null ? null : new Color(textStyle.color());
				if (!callout && name.inside() && labelBackground == null) {
					// The bar is the background here, so a color chosen for the table may be unreadable.
					g.setColor(chosen != null && ColorLuminance.contrast(chosen, color) >= 4.5D ? chosen : ColorLuminance.textOn(color));
				} else {
					g.setColor(labelBackground != null && textStyle.fillOverride()
						? (chosen != null && ColorLuminance.contrast(chosen,new Color(labelBackground)) >= 4.5D
							? chosen : ColorLuminance.textOn(new Color(labelBackground)))
						: chosen == null ? FlatUiSupport.tableForeground() : chosen);
				}
				int lineY = textY;
				for (String line : lines) {
					g.drawString(line, textX, lineY);
					if (textStyle.underline()) g.drawLine(textX, lineY + 2, textX + fm.stringWidth(line), lineY + 2);
					lineY += fm.getHeight();
				}
			}
			if (settings.isShowTaskDates()) {
				DateFormat shortDate = ScheduleDateDisplay.date(DateFormat.SHORT);
				g.setFont(dateFont);
				g.setColor(FlatUiSupport.tableForeground());
				String dates = shortDate.format(new Date(task.getStart())) + (task.isMilestone() ? "" : " - " + shortDate.format(new Date(task.getEnd())));
				g.drawString(dates, x1, below + 14);
			}
			g.setFont(labelFont);
		}

		private int position(long value, long min, long max, int right) {
			return new TimelineAxisProjection.Axis(min,max).position(value,LEFT,right);
		}
	}

	/** Splits a name over at most {@code maxLines} lines no wider than {@code width}; the last line is cut with an ellipsis. */
	static List<String> wrap(String text, FontMetrics metrics, int width, int maxLines) {
		List<String> lines = new ArrayList<>();
		String rest = text == null ? "" : text.trim();
		while (!rest.isEmpty() && lines.size() < maxLines) {
			if (metrics.stringWidth(rest) <= width) { lines.add(rest); rest = ""; break; }
			int cut = rest.length();
			while (cut > 1 && metrics.stringWidth(rest.substring(0, cut)) > width) cut--;
			int space = rest.lastIndexOf(' ', cut);
			if (space > 0 && lines.size() < maxLines - 1) cut = space;
			lines.add(rest.substring(0, cut).trim());
			rest = rest.substring(cut).trim();
		}
		if (!rest.isEmpty() && !lines.isEmpty()) {
			String last = lines.remove(lines.size() - 1);
			lines.add(last.length() > 1 ? last.substring(0, last.length() - 1) + "…" : last + "…");
		}
		if (lines.isEmpty()) lines.add("");
		return lines;
	}
}
