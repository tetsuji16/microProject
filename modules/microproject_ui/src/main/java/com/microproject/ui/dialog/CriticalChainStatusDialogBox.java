/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.JTextField;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.GridLayout;
import java.time.format.DateTimeFormatter;
import java.time.Instant;
import java.text.MessageFormat;

import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.schedule.ccpm.CriticalChainBufferHistoryService;
import com.microproject.schedule.ccpm.CriticalChainReportService;
import com.microproject.ui.view.spreadsheet.command.DependencyHistoryFeedback;
import com.microproject.ui.view.views.CriticalChainBufferChartPanel;
import com.microproject.ui.view.views.CriticalChainGraphPanel;
import com.microproject.ui.view.views.CriticalChainTrendViews;
import com.microproject.model.task.Project;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.util.ObservationTimeDisplay;
import com.microproject.ui.util.FlatLafDialog;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.ui.util.PhysicalButtonRoute;
import com.microproject.util.UiServices;
import java.util.Locale;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.ui.view.CcpmNavigationStrings;
import com.microproject.ui.view.TaskNavigationIdentity;

/** Read-only CCPM result surface used by the Report and View ribbon commands. */
public final class CriticalChainStatusDialogBox extends FlatLafDialog {
	private static final long serialVersionUID = 1L;
	public static final String EMBEDDED_DIALOG_PROPERTY = "microProject.criticalChainDialog";
	private final Project project;
	private final CriticalChainStatusContent analysisContent = new CriticalChainStatusContent();
	private final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING));
	private final Frame owner;
	private final Surface surface;
	private CriticalChainBufferChartPanel bufferChart;
	private CriticalChainTrendViews trendViews;
	/** Today's project buffer as measured for the shown analysis, or null without one. */
	private CriticalChainService.Buffer measuredBuffer;
	private JButton recordObservation;
	private CriticalChainBufferHistory.Point pendingObservation;
	private java.util.function.BooleanSupplier measurementCurrent = () -> false;
	private JButton retractObservation;
	private JButton configureButton;
	private final JButton close;
	private final JLabel feedback = new JLabel(" ");
	private boolean settingsOpening;
	private final boolean embeddedNetwork;
	private Runnable closeAction = this::dispose;
	private javax.swing.SwingWorker<CriticalChainService.ResourceWorkResult, Void> analysisWorker;
	private boolean embeddedNetworkClosed;
	private com.microproject.model.task.Task initialTask;
	private CcpmRelatedTasks navigation;
	private CcpmNavigationComboBox<CcpmRelatedTasks.Entry> relatedTasks;
	private CriticalChainGraphPanel displayedGraph;
	private JButton jumpRelated;
	private CriticalChainImpactPanel impact;

	public void setInitialTask(com.microproject.model.task.Task task) { initialTask = task; }

	private com.microproject.ui.frame.DocumentFrame navigationFrame() {
		var manager = com.microproject.ui.frame.GraphicManager.getInstance(owner);
		var frame = manager == null || manager.getFrame() != owner ? null : manager.getCurrentFrame();
		return frame != null && frame.getProject() == project ? frame : null;
	}

	private JPanel createNavigation(CcpmRelatedTasks receipt) {
		navigation = receipt;
		JPanel row = new JPanel(new BorderLayout(4, 2));
		relatedTasks = new CcpmNavigationComboBox<>();
		relatedTasks.setName("ccpm.navigation.tasks");
		relatedTasks.getAccessibleContext().setAccessibleName(UsabilityStrings.text("ccpm.impact.tasks"));
		relatedTasks.setPrototypeDisplayValue(null);
		relatedTasks.setPreferredSize(new Dimension(200, relatedTasks.getPreferredSize().height));
		jumpRelated = new JButton(UsabilityStrings.text("ccpm.navigation.show"));
		jumpRelated.setName("ccpm.navigation.show");
		jumpRelated.addActionListener(event -> navigateRelated());
		JPanel actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 4, 2));
		actions.add(jumpRelated);
		row.add(relatedTasks, BorderLayout.CENTER);
		row.add(actions, BorderLayout.LINE_END);
		return row;
	}

	private void updateRelated(String key, boolean available) {
		if (relatedTasks == null) return;
		relatedTasks.removeAllItems();
		if (available) for (var entry : navigation.related(key)) relatedTasks.addItem(entry);
		boolean any = relatedTasks.getItemCount() > 0;
		jumpRelated.setEnabled(any);
		setNavigationFeedback(any ? null : available ? "ccpm.navigation.noTask" : "ccpm.navigation.history");
	}

	private void setNavigationFeedback(String key) {
		showFeedback(key == null ? " " : UsabilityStrings.text(key));
	}

	/** A node selected in the network is already selected in the sheet when the user returns to it. */
	private void selectSheetRow(CcpmRelatedTasks receipt, String key) {
		var frame = navigationFrame();
		if (frame == null || key == null || !key.startsWith("task:")) return;
		var task = TaskNavigationIdentity.resolve(project, Long.parseLong(key.substring(5)));
		if (receipt.resolve(frame.getProject(), task) != null) frame.selectCcpmRow(task);
	}

	private void navigateRelated() {
		var frame = navigationFrame();
		var selected = relatedTasks.getSelectedItem();
		if (frame == null || !(selected instanceof CcpmRelatedTasks.Entry entry) || navigation == null
			|| navigation.resolve(frame.getProject(), entry.task()) == null || !frame.canNavigateCcpm()) {
			setNavigationFeedback("ccpm.navigation.stale");
			return;
		}
		if (!frame.revealCcpmTask(entry.task())) {
			setNavigationFeedback("ccpm.impact.hidden");
			return;
		}
		if (!embeddedNetwork) dispose();
	}

	/** Shows the tasks behind an opened trend point: one directly, several or renamed ones by choice. */
	void showTrendTasks(com.microproject.ui.frame.DocumentFrame frame, java.util.Map<Long,String> frozen) {
		if (frame == null || frame.getProject() != project || !frame.canNavigateCcpm()) {
			setNavigationFeedback("ccpm.navigation.stale");
			return;
		}
		var choices = new java.util.ArrayList<TaskNavigationIdentity.Lookup>();
		var unavailable = new java.util.ArrayList<String>();
		frozen.forEach((id, name) -> {
			var found = TaskNavigationIdentity.lookUp(project, id, name);
			if (found.task() != null) choices.add(found);
			else unavailable.add(CcpmNavigationStrings.text("unavailable." + found.availability(), String.valueOf(id),
				PrivacyDisplayMode.taskName(project, id, name)));
		});
		if (choices.isEmpty()) {
			showFeedback(String.join(" ", unavailable));
			return;
		}
		var chosen = choices.size() == 1 && unavailable.isEmpty()
			&& choices.get(0).availability() == TaskNavigationIdentity.Availability.AVAILABLE
			? choices.get(0) : chooseTask(choices, unavailable);
		if (chosen == null) return;
		if (!frame.revealCcpmTask(chosen.task())) {
			setNavigationFeedback("ccpm.impact.hidden");
			return;
		}
		if (!embeddedNetwork) dispose();
	}

	private String choiceText(TaskNavigationIdentity.Lookup choice) {
		String text = "#" + choice.id() + " " + PrivacyDisplayMode.taskName(project, choice.task());
		return choice.availability() != TaskNavigationIdentity.Availability.RENAMED ? text : text + " — "
			+ CcpmNavigationStrings.text("choose.renamed", PrivacyDisplayMode.taskName(project, choice.id(), choice.frozenName()));
	}

	private TaskNavigationIdentity.Lookup chooseTask(java.util.List<TaskNavigationIdentity.Lookup> choices,
			java.util.List<String> unavailable) {
		var list = new javax.swing.JList<>(choices.stream().map(this::choiceText).toArray(String[]::new));
		list.setName("ccpm.trend.choose");
		list.getAccessibleContext().setAccessibleName(CcpmNavigationStrings.text("choose.message"));
		list.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
		list.setSelectedIndex(0);
		list.setVisibleRowCount(Math.min(8, choices.size()));
		list.addAncestorListener(new javax.swing.event.AncestorListener() {
			@Override public void ancestorAdded(javax.swing.event.AncestorEvent event) { list.requestFocusInWindow(); }
			@Override public void ancestorRemoved(javax.swing.event.AncestorEvent event) { }
			@Override public void ancestorMoved(javax.swing.event.AncestorEvent event) { }
		});
		var content = new JPanel(new BorderLayout(0, 4));
		content.add(new JLabel(CcpmNavigationStrings.text("choose.message")), BorderLayout.NORTH);
		content.add(new JScrollPane(list), BorderLayout.CENTER);
		if (!unavailable.isEmpty()) {
			var reasons = new JPanel(new java.awt.GridLayout(0, 1));
			for (String reason : unavailable) reasons.add(new JLabel(reason));
			content.add(reasons, BorderLayout.SOUTH);
		}
		int answer = javax.swing.JOptionPane.showConfirmDialog(this, content, CcpmNavigationStrings.text("choose.title"),
			javax.swing.JOptionPane.OK_CANCEL_OPTION, javax.swing.JOptionPane.PLAIN_MESSAGE);
		return answer == javax.swing.JOptionPane.OK_OPTION && list.getSelectedIndex() >= 0
			? choices.get(list.getSelectedIndex()) : null;
	}

	private void showFeedback(String text) {
		feedback.setText(text);
		feedback.setToolTipText(text);
		feedback.getAccessibleContext().setAccessibleDescription(text);
	}

	public enum Surface { BUFFER_STATUS, NETWORK }

	public static void show(Frame owner, Project project, Surface surface) {
		if (java.awt.GraphicsEnvironment.isHeadless()) return;
		new CriticalChainStatusDialogBox(owner, project, surface, false).setVisible(true);
	}

	private CriticalChainStatusDialogBox(Frame owner, Project project, Surface surface, boolean embeddedNetwork) {
		super(owner, UsabilityStrings.text(surface == Surface.NETWORK ? "ccpm.networkTitle" : "ccpm.bufferTitle"), !embeddedNetwork);
		this.project = project;
		this.owner = owner;
		this.surface = surface;
		var frame = navigationFrame();
		initialTask = frame == null ? null : frame.selectedCcpmTask();
		this.embeddedNetwork = embeddedNetwork;
		FlatUiSupport.styleDialogRoot(getRootPane());
		PopupDialogSupport.bindEscapeToDispose(this);
		setLayout(new BorderLayout());
		installUndoRedoBindings();

		CriticalChainService service = new CriticalChainService();
		boolean configured = hasAppliedPlan(service, project);
		add(analysisContent, BorderLayout.CENTER);
		if (!embeddedNetwork) {
			long request = analysisContent.begin(configured);
			if (configured) loadAnalysis(service, request);
		}

		close = createCloseButton();
		getRootPane().setDefaultButton(close);
		if (!embeddedNetwork) {
			setDefaultCloseOperation(DISPOSE_ON_CLOSE);
			refreshButtons(configured);
		}
		JPanel south = new JPanel(new BorderLayout());
		south.add(feedback, BorderLayout.CENTER);
		south.add(buttons, BorderLayout.LINE_END);
		add(south, BorderLayout.SOUTH);
		// Keep the export and close buttons on screen at a large display scale, where 820 px is
		// wider than the usable area of a 1024x768 screen.
		DialogSizing.applyInitialSize(this, new Dimension(660, 420), new Dimension(820, 510), owner);
	}

	/** Creates the network surface inside a document's active top view. */
	public static JPanel createEmbeddedNetworkPanel(Frame owner, Project project) {
		CriticalChainStatusDialogBox dialog = new CriticalChainStatusDialogBox(owner, project, Surface.NETWORK, true);
		JPanel panel = PopupDialogSupport.detachContentPanel(dialog, "Critical Chain Network");
		com.microproject.ui.util.LocaleOrientation.follow(dialog.analysisContent);
		panel.putClientProperty(EMBEDDED_DIALOG_PROPERTY, dialog);
		return panel;
	}

	public static CriticalChainStatusDialogBox embeddedNetwork(JPanel panel) {
		return panel != null && panel.getClientProperty(EMBEDDED_DIALOG_PROPERTY) instanceof CriticalChainStatusDialogBox dialog
			? dialog : null;
	}

	public void setCloseAction(Runnable action) {
		closeAction = action == null ? this::dispose : action;
	}

	public void closeEmbeddedNetwork() {
		embeddedNetworkClosed = true;
		analysisContent.cancelPending();
		if (analysisWorker != null) analysisWorker.cancel(true);
	}

	private JButton createCloseButton() {
		JButton close = new JButton(UsabilityStrings.text("common.close"));
		close.addActionListener(event -> closeAction.run());
		return close;
	}

	private static boolean hasAppliedPlan(CriticalChainService service, Project project) {
		CriticalChainService.Settings settings = service.findSettings(project);
		return settings != null && settings.isEnabled() && service.findBaseline(project) != null;
	}

	public void refreshEmbeddedNetwork() {
		if (embeddedNetworkClosed) return;
		if (analysisWorker != null) analysisWorker.cancel(true);
		CriticalChainService service = new CriticalChainService();
		boolean configured = hasAppliedPlan(service, project);
		long request = analysisContent.begin(configured);
		refreshButtons(configured);
		if (configured) loadAnalysis(service, request);
	}

	private void refreshButtons(boolean configured) {
		buttons.removeAll();
		navigation = null;
		relatedTasks = null;
		displayedGraph = null;
		impact = null;
		recordObservation = null;
		pendingObservation = null;
		retractObservation = null;
		if (!configured) {
			if (configureButton == null) configureButton = createConfigureButton(owner, project, surface);
			buttons.add(configureButton);
		} else {
			addExportButtons();
			if (surface == Surface.BUFFER_STATUS && project != null && !project.isReadOnly()) {
				recordObservation = new JButton(UsabilityStrings.text("ccpm.recordObservation"));
				recordObservation.setEnabled(false);
				recordObservation.addActionListener(event -> recordMeasurement());
				buttons.add(recordObservation);
				retractObservation = new JButton(UsabilityStrings.text("ccpm.retractObservation"));
				retractObservation.setActionCommand(MenuActionConstants.ACTION_CCPM_BUFFER_OBSERVATION_RETRACT);
				retractObservation.setToolTipText(UsabilityStrings.text("ccpm.retractObservationTooltip"));
				retractObservation.setEnabled(false);
				retractObservation.addActionListener(event -> retractSelectedObservation());
				buttons.add(retractObservation);
			}
		}
		buttons.add(close);
		buttons.revalidate();
		buttons.repaint();
	}

	private void addExportButtons() {
		JButton csv = new JButton("CSV");
		csv.addActionListener(event -> exportReport(project, false));
		JButton html = new JButton("HTML");
		html.addActionListener(event -> exportReport(project, true));
		buttons.add(csv);
		buttons.add(html);
	}

	private JButton createConfigureButton(Frame owner, Project project, Surface surface) {
		JButton configure = new JButton(UsabilityStrings.text("ccpm.configure"));
		configure.setToolTipText(UsabilityStrings.text("ccpm.configureTooltip"));
		configure.getAccessibleContext().setAccessibleDescription(UsabilityStrings.text("ccpm.configureTooltip"));
		configure.addActionListener(event -> openSettingsAndReturn(owner, project, surface));
		if (embeddedNetwork) return configure;
		PhysicalButtonRoute.install(this, configure, () -> openSettingsAndReturn(owner, project, surface), () -> settingsOpening);
		return configure;
	}

	private void installUndoRedoBindings() {
		JComponent root = getRootPane();
		var input = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
		var actions = root.getActionMap();
		input.put(KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK), "ccpm-undo");
		input.put(KeyStroke.getKeyStroke(KeyEvent.VK_Y, InputEvent.CTRL_DOWN_MASK), "ccpm-redo");
		actions.put("ccpm-undo", new javax.swing.AbstractAction() {
			@Override public void actionPerformed(java.awt.event.ActionEvent event) {
				replay(true);
			}
		});
		actions.put("ccpm-redo", new javax.swing.AbstractAction() {
			@Override public void actionPerformed(java.awt.event.ActionEvent event) {
				replay(false);
			}
		});
	}

	private void replay(boolean undo) {
		if (project == null) return;
		var controller = project.getUndoController();
		if (undo ? !controller.canUndo() : !controller.canRedo()) return;
		if (!replayHistory(project, undo, bufferChart, feedback)) return;

		// History can include a schedule or plan edit. Do not replay an old measurement
		// or record a new observation merely because a history step was restored.
		boolean configured = hasAppliedPlan(new CriticalChainService(), project);
		long request = analysisContent.begin(configured);
		if (analysisWorker != null) analysisWorker.cancel(true);
		refreshButtons(configured);
		if (!configured) {
			bufferChart = null;
			trendViews = null;
		} else showHistoryOrMessage(request, "ccpm.analysisStale");
	}

	/**
	 * Replays one undo/redo step. Buffer observation edits restore transient history without necessarily
	 * advancing the mutation revision, so the chart reloads on every replay. Returns whether the project
	 * mutation revision advanced.
	 */
	static boolean replayHistory(Project project, boolean undo, CriticalChainBufferChartPanel chart) {
		return replayHistory(project, undo, chart, null);
	}

	private static boolean replayHistory(Project project, boolean undo, CriticalChainBufferChartPanel chart, JLabel feedback) {
		long revision = project.getMutationState().revision();
		var controller = project.getUndoController();
		String previous = feedback == null ? null : feedback.getText();
		var result = DependencyHistoryFeedback.replay(controller, undo, undo ? controller::undo : controller::redo, feedback);
		if (result == DependencyHistoryFeedback.Result.REFUSED) return false;
		if (chart != null) chart.reloadHistory();
		boolean changed = revision != project.getMutationState().revision();
		if (changed && result == DependencyHistoryFeedback.Result.OTHER && feedback != null
				&& !DependencyHistoryFeedback.showing(feedback) && java.util.Objects.equals(previous, feedback.getText()))
			feedback.setText(" ");
		return changed;
	}

	/** Only the buffer status screen falls back to recorded history; the network graph needs just an analysis. */
	static boolean showsHistoryOnly(Surface surface, CriticalChainService.Analysis analysis,
			CriticalChainService.Baseline baseline, CriticalChainService.Settings settings) {
		return surface == Surface.BUFFER_STATUS && (analysis.projectBuffer() == null || !isMeasured(baseline, settings));
	}

	private void openSettingsAndReturn(Frame owner, Project project, Surface surface) {
		if (settingsOpening) return;
		settingsOpening = true;
		if (!embeddedNetwork) dispose();
		// Do not open the next modal dialog from the action that is still closing
		// this one.  That nested modal loop can consume the physical button release
		// under FlatLaf and leave the settings surface undisplayed.
		SwingUtilities.invokeLater(() -> {
			ResourceLevelingDialogBox.getCriticalChainInstance(owner, project).setVisible(true);
			if (project != null && embeddedNetwork) {
				settingsOpening = false;
				refreshEmbeddedNetwork();
				if (buttons.isShowing())
					buttons.getComponent(0).requestFocusInWindow();
			} else if (project != null) {
				new CriticalChainStatusDialogBox(owner, project, surface, false).setVisible(true);
			}
		});
	}

	@Override public void dispose() {
		analysisContent.cancelPending();
		if (analysisWorker != null) analysisWorker.cancel(true);
		super.dispose();
	}

	private boolean acceptsAnalysis(long request) {
		return analysisContent.current(request) && (embeddedNetwork ? !embeddedNetworkClosed : isDisplayable());
	}

	public void refreshPrivacyDisplay() {
		if (displayedGraph != null) displayedGraph.refreshPrivacyDisplay();
		if (relatedTasks != null) relatedTasks.refreshPrivacyDisplay();
		if (impact != null) impact.refreshPrivacyDisplay();
		if (trendViews != null) trendViews.refreshPrivacyDisplay();
		analysisContent.repaint();
	}

	/** Freeze navigation receipt and measured analysis in the same model barrier. */
	static CcpmRelatedTasks finishNavigation(Project project, CriticalChainService service,
			CriticalChainService.PendingAnalysis pending, CriticalChainService.ResourceWorkResult result) {
		return com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			var analysis = service.finishAnalysis(pending, result);
			return analysis == null ? null : new CcpmRelatedTasks(project, analysis);
		});
	}

	private void loadAnalysis(CriticalChainService service, long request) {
		// Capture and the remaining model operations stay on the EDT. Only the
		// immutable resource interval sweep and buffer aggregation run in the worker.
		SwingUtilities.invokeLater(() -> {
			if (!acceptsAnalysis(request)) return;
			try {
				CriticalChainService.PendingAnalysis pending = service.prepareAnalysis(project);
				if (!acceptsAnalysis(request)) return;
				if (pending == null) {
					if (hasAppliedPlan(service, project)) showHistoryOrMessage(request, "ccpm.summary.unavailable");
					else analysisContent.message(request, "ccpm.noAppliedPlan");
					return;
				}
				CriticalChainService.ResourceWork work = pending.work();
				analysisWorker = new javax.swing.SwingWorker<>() {
					@Override protected CriticalChainService.ResourceWorkResult doInBackground() { return work.compute(); }
					@Override protected void done() {
						if (!acceptsAnalysis(request) || isCancelled()) return;
						try {
							var computed = get();
							var receipt = finishNavigation(project, service, pending, computed);
							if (!acceptsAnalysis(request)) return;
							if (receipt == null || !receipt.current(project)) {
								analysisContent.message(request, "ccpm.analysisStale"); return;
							}
							CriticalChainService.Analysis analysis = receipt.analysis();
							if (showsHistoryOnly(surface, analysis, service.findBaseline(project), service.findSettings(project))) {
								showHistoryOrMessage(request, "ccpm.summary.unavailable");
								return;
							}
							JComponent chart;
							CriticalChainGraphPanel graph = null;
							if (surface == Surface.NETWORK) {
								graph = new CriticalChainGraphPanel(project);
								graph.setAnalysis(analysis);
								displayedGraph = graph;
								chart = new JScrollPane(graph);
							} else {
								chart = bufferView(analysis);
								measurementCurrent = () -> {
									var now = service.finishAnalysis(pending, computed);
									return now != null && now.projectBuffer() != null && pendingObservation != null
										&& pendingObservation.sameObservation(CriticalChainBufferChartPanel.currentPoint(project, now.projectBuffer()));
								};
							}
							analysisContent.display(request, surface, analysis, chart);
							navigation = receipt;
							JPanel details = new JPanel(new BorderLayout());
							if (graph != null) {
								details.add(createNavigation(receipt), BorderLayout.SOUTH);
								graph.setSelectionListener(key -> {
									updateRelated(key, true);
									if (embeddedNetwork) selectSheetRow(receipt, key);
								});
								if (initialTask != null && receipt.resolve(project, initialTask) != null) {
									graph.selectTask(initialTask.getUniqueId());
									if (graph.getSelectedNodeKey() == null) {
										updateRelated("task:" + initialTask.getUniqueId(), false);
										setNavigationFeedback("ccpm.navigation.noTask");
									}
								} else updateRelated(null, true);
							}
							if (surface == Surface.BUFFER_STATUS) {
								var starts = service.findBaseline(project).feedingTaskStartMillis();
								impact = new CriticalChainImpactPanel(project, analysis, starts,
									project.getTaskList(), CriticalChainStatusDialogBox.this::revealTask);
								impact.networkAction(task -> {
									var frame = navigationFrame();
									if (!revealTask(task) || frame == null) return false;
									return frame.activateView(MenuActionConstants.ACTION_CCPM_NETWORK);
								});
								impact.selectTask(initialTask);
								impact.setVisible(showingRecordedChart());
								updateObservationNavigation();
								details.add(impact, BorderLayout.CENTER);
							}
							if (!receipt.current(project)) {
								analysisContent.message(request, "ccpm.analysisStale");
								return;
							}
							analysisContent.add(details, BorderLayout.SOUTH);
							analysisContent.revalidate();
							analysisContent.repaint();
						} catch (Exception failure) {
							analysisContent.message(request, duplicateTaskIdentityFailure(failure)
								? "ccpm.duplicateTaskId" : "ccpm.analysisFailed");
						}
					}
				};
				analysisWorker.execute();
			} catch (Exception failure) {
				analysisContent.message(request, duplicateTaskIdentityFailure(failure)
					? "ccpm.duplicateTaskId" : "ccpm.analysisFailed");
			}
		});
	}

	private void updateObservationNavigation() {
		if (impact == null) return;
		boolean available = bufferChart != null
			&& (bufferChart.selectedPoint() == null || bufferChart.selectedCurrentMeasurement());
		impact.enableNavigation(available);
		setNavigationFeedback(available ? null : "ccpm.navigation.history");
	}

	private boolean revealTask(com.microproject.model.task.Task task) {
		if (surface == Surface.BUFFER_STATUS && bufferChart != null
			&& bufferChart.selectedPoint() != null && !bufferChart.selectedCurrentMeasurement()) return false;
		var frame = navigationFrame();
		if (frame == null || navigation == null || navigation.resolve(frame.getProject(), task) == null
			|| !frame.canNavigateCcpm() || !frame.revealCcpmTask(task)) return false;
		if (!embeddedNetwork) dispose();
		return true;
	}

	private void showHistoryOrMessage(long request, String key) {
		if (!acceptsAnalysis(request)) return;
		if (surface == Surface.NETWORK) {
			analysisContent.message(request, key);
		} else {
			analysisContent.display(request, surface, null, bufferView(null));
		}
	}

	private boolean showingRecordedChart() {
		return trendViews == null || trendViews.showingRecorded();
	}

	private CriticalChainTrendViews bufferView(CriticalChainService.Analysis measurement) {
		if (bufferChart == null) {
			bufferChart = CriticalChainBufferChartPanel.createPreview(project);
			bufferChart.setSelectionListener(ignored -> {
				updateRetractionEnabled();
				updateObservationNavigation();
			});
			trendViews = new CriticalChainTrendViews(project, bufferChart);
			trendViews.setTaskActivationListener(tasks -> showTrendTasks(navigationFrame(), tasks));
			// The impact list belongs to the recorded chart; the plan views need its height.
			trendViews.setTabListener(() -> {
				if (impact != null) impact.setVisible(showingRecordedChart());
				updateRetractionEnabled();
				analysisContent.revalidate();
			});
		}
		if (measurement == null) bufferChart.showRecordedHistory();
		else bufferChart.setAnalysis(measurement, true);
		pendingObservation = measurement == null ? null : CriticalChainBufferChartPanel.currentPoint(project, measurement.projectBuffer());
		measurementCurrent = () -> false;
		if (recordObservation != null) recordObservation.setEnabled(pendingObservation != null && !alreadyRecorded(pendingObservation));
		updateRetractionEnabled();
		measuredBuffer = measurement == null ? null : measurement.projectBuffer();
		reloadViews(null, trendViews, measuredBuffer);
		return trendViews;
	}

	/** Shows the current history in the recorded chart, when given, and rereads the plan views. */
	static void reloadViews(CriticalChainBufferChartPanel recorded, CriticalChainTrendViews plans,
			CriticalChainService.Buffer buffer) {
		if (recorded != null) recorded.reloadHistory();
		if (plans != null) plans.reload(buffer);
	}

	// A different buffer policy yields a recommendation, not measured consumption.
	static boolean isMeasured(CriticalChainService.Baseline baseline, CriticalChainService.Settings settings) {
		return baseline != null && baseline.projectFinishMillis() > 0 && settings != null && settings.isEnabled()
			&& Double.compare(baseline.bufferFraction(), settings.getBufferFraction()) == 0;
	}

	private static boolean duplicateTaskIdentityFailure(Throwable failure) {
		for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
			if (cause instanceof CriticalChainService.DuplicateTaskIdentityException) return true;
		}
		return false;
	}

	private boolean alreadyRecorded(CriticalChainBufferHistory.Point point) {
		var history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
		if (history == null) return false;
		var active = history.points();
		return !active.isEmpty() && active.getLast().sameObservation(point);
	}

	private void recordMeasurement() {
		if (pendingObservation == null || project.isReadOnly()) return;
		if (!measurementCurrent.getAsBoolean()) {
			pendingObservation = null;
			recordObservation.setEnabled(false);
			feedback.setText(UsabilityStrings.text("ccpm.analysisStale"));
			return;
		}
		var sample = pendingObservation;
		var recorded = new CriticalChainBufferHistory.Point(Instant.now(), sample.actorId(), sample.actorName(),
			sample.progressPercent(), sample.consumptionPercent(), sample.zone(), sample.baselineId());
		var result = new CriticalChainBufferHistoryService().record(project, recorded);
		if (!result.changed()) return;
		pendingObservation = null;
		recordObservation.setEnabled(false);
		reloadViews(bufferChart, trendViews, measuredBuffer);
		feedback.setText(UsabilityStrings.text("ccpm.observationRecorded"));
		updateRetractionEnabled();
	}

	private void updateRetractionEnabled() {
		if (retractObservation == null) return;
		var selected = bufferChart == null ? null : bufferChart.selectedPoint();
		var history = project == null ? null : project.findTransientDocumentState(CriticalChainBufferHistory.class);
		retractObservation.setEnabled(selected != null && history != null && !project.isReadOnly() && showingRecordedChart()
			&& history.points().stream().anyMatch(p -> p.observationId().equals(selected.observationId())));
	}

	private void retractSelectedObservation() {
		if (bufferChart == null || bufferChart.selectedPoint() == null || project == null || project.isReadOnly()) {
			updateRetractionEnabled();
			return;
		}
		CriticalChainBufferHistory.Point point = bufferChart.selectedPoint();
		JTextField reason = new JTextField(28);
		JPanel form = new JPanel(new GridLayout(0, 2, 6, 6));
		form.add(new JLabel(UsabilityStrings.text("ccpm.observationTime")));
		form.add(new JLabel(ObservationTimeDisplay.format(point.observedAt())));
		form.add(new JLabel(UsabilityStrings.text("ccpm.observationValues")));
		form.add(new JLabel(Math.round(point.progressPercent()) + "% / " + Math.round(point.consumptionPercent()) + "% (" + point.zone() + ")"));
		form.add(new JLabel(UsabilityStrings.text("ccpm.retractionReason")));
		form.add(reason);
		boolean latest = false;
		CriticalChainBufferHistory history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
		if (history != null) latest = history.points().stream().max(java.util.Comparator.comparing(CriticalChainBufferHistory.Point::observedAt))
			.map(value -> value.observationId().equals(point.observationId())).orElse(false);
		String message = latest ? UsabilityStrings.text("ccpm.retractLatestWarning") : UsabilityStrings.text("ccpm.retractPrompt");
		int choice = javax.swing.JOptionPane.showConfirmDialog(this, new Object[] { message, form },
			UsabilityStrings.text("ccpm.retractTitle"), javax.swing.JOptionPane.OK_CANCEL_OPTION,
			javax.swing.JOptionPane.WARNING_MESSAGE);
		if (choice != javax.swing.JOptionPane.OK_OPTION) return;
		CriticalChainBufferHistoryService.Outcome outcome = new CriticalChainBufferHistoryService().retract(project,
			point.observationId(), reason.getText(), "local", "Local user");
		if (!outcome.changed()) {
			feedback.setText(retractionFailureMessage(outcome));
			updateRetractionEnabled();
			return;
		}
		reloadViews(bufferChart, trendViews, measuredBuffer);
		feedback.setText(MessageFormat.format(UsabilityStrings.text("ccpm.retractSuccess"),
			reason.getText().trim(), DateTimeFormatter.ISO_INSTANT.format(Instant.now())));
		updateRetractionEnabled();
	}

	static String retractionFailureMessage(CriticalChainBufferHistoryService.Outcome outcome) {
		if (outcome == null)
			return UsabilityStrings.text("ccpm.retractRejected");
		if (outcome.status() == CriticalChainBufferHistoryService.Status.FAILED)
			return UsabilityStrings.text("ccpm.retractFailed");
		String reason = outcome.reason() == null ? "" : outcome.reason();
		return switch (reason) {
			case "reason-required" -> UsabilityStrings.text("ccpm.retractReasonRequired");
			case "read-only" -> UsabilityStrings.text("ccpm.retractReadOnly");
			case "history-empty" -> UsabilityStrings.text("ccpm.retractHistoryEmpty");
			case "observation-not-found" -> UsabilityStrings.text("ccpm.retractNotFound");
			default -> UsabilityStrings.text("ccpm.retractRejected");
		};
	}

	private void exportReport(Project project, boolean html) {
		String extension = html ? "html" : "csv";
		String title = UsabilityStrings.text("ccpm.reportTitle", "CCPM Report");
		try {
			exportDisplayedReport(project, analysisContent, html, () -> UiServices.getFileChooserProvider().chooseFileName(
			new UiServices.FileChooserOptions(true, "ccpm-report." + extension, title,
				html ? "HTML (*.html)" : "CSV (*.csv)", extension), embeddedNetwork ? getOwner() : this));
		} catch (java.io.IOException exception) {
			javax.swing.JOptionPane.showMessageDialog(embeddedNetwork ? owner : this, exception.getMessage(),
				UsabilityStrings.text("ccpm.reportTitle", "CCPM report"), javax.swing.JOptionPane.ERROR_MESSAGE);
		}
	}
	static void exportDisplayedReport(Project project, CriticalChainStatusContent content, boolean html,
			java.util.function.Supplier<String> chooseTarget) throws java.io.IOException {
		// A native or Swing file chooser can dispatch a pending refresh before returning.
		String snapshot = renderReport(project, content, html);
		String file = chooseTarget.get();
		if (file != null) java.nio.file.Files.writeString(java.nio.file.Path.of(file), snapshot);
	}

	private static String renderReport(Project project, CriticalChainStatusContent content, boolean html) {
		CriticalChainBufferHistory history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
		CriticalChainService.Analysis analysis = content.displayedAnalysis();
		CriticalChainReportService reports = new CriticalChainReportService();
		if (html) {
			CriticalChainReportService.ReportText text = new CriticalChainReportService.ReportText(
				UsabilityStrings.text("ccpm.reportLanguage", "en"),
				UsabilityStrings.text("ccpm.reportTitle", "CCPM Report"),
				UsabilityStrings.text("ccpm.reportHistoryHeading"),
				UsabilityStrings.text("ccpm.reportHistoryObserved", "Observed"),
				UsabilityStrings.text("ccpm.reportHistoryActor", "Actor"),
				UsabilityStrings.text("ccpm.reportHistoryProgressPercent", "Progress %"),
				UsabilityStrings.text("ccpm.reportHistoryConsumptionPercent", "Buffer %"),
				UsabilityStrings.text("ccpm.reportHistoryZone", "Zone"),
				UsabilityStrings.text("ccpm.reportCurrentBufferKind", "Current Buffer"),
				UsabilityStrings.text("ccpm.reportCurrentBufferPlanned", "Planned"),
				UsabilityStrings.text("ccpm.reportCurrentBufferConsumed", "Consumed"),
				UsabilityStrings.text("ccpm.reportCurrentBufferRemaining", "Remaining"),
				UsabilityStrings.text("ccpm.reportCurrentBufferStatus", "Status"),
				UsabilityStrings.text("ccpm.reportNoAnalysis", "No current analysis available."),
				UsabilityStrings.text("ccpm.reportBufferKindProject", "Project buffer"),
				UsabilityStrings.text("ccpm.reportBufferKindFeeding", "Feeding buffer"),
				UsabilityStrings.text("ccpm.reportBufferKindResource", "Resource buffer"),
				UsabilityStrings.ccpmBufferStatus(CriticalChainService.BufferStatus.GREEN),
				UsabilityStrings.ccpmBufferStatus(CriticalChainService.BufferStatus.AMBER),
				UsabilityStrings.ccpmBufferStatus(CriticalChainService.BufferStatus.RED), UsabilityStrings::ccpmDuration
			);
			return reports.toHtml(project.getName(), history, analysis, text);
		} else {
			return reports.toCsv(history);
		}
	}
}
