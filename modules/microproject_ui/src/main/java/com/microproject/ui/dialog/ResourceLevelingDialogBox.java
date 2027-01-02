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

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.text.MessageFormat;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;

import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;

import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceLevelingService;
import com.microproject.schedule.ccpm.CriticalChainPlanEligibility;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.ui.help.HelpUtil;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.model.task.Project;
import com.microproject.ui.view.views.CriticalChainBufferChartPanel;
import com.microproject.ui.view.views.CriticalChainGraphPanel;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.util.FlatLafDialog;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.ui.util.ScheduleDateDisplay;

/** Preview-first resource leveling workflow. */
public final class ResourceLevelingDialogBox extends FlatLafDialog {
	private static final long serialVersionUID = 1L;
	private final Project project;
	private final CriticalChainService criticalChainService = new CriticalChainService();
	private final CriticalChainService.Settings workingSettings;
	private final JComboBox<ResourceLevelingService.Order> order = new JComboBox<>(ResourceLevelingService.Order.values());
	private final JComboBox<ResourceLevelingService.Sensitivity> sensitivity = new JComboBox<>(ResourceLevelingService.Sensitivity.values());
	private final JCheckBox slackOnly = new JCheckBox(UsabilityStrings.text("leveling.slackOnly"));
	private final JCheckBox allowSplits = new JCheckBox(UsabilityStrings.text("leveling.splits"), true);
	private final JCheckBox levelAssignments = new JCheckBox(UsabilityStrings.text("leveling.assignments"), true);
	private final JCheckBox includeProposed = new JCheckBox(UsabilityStrings.text("leveling.includeProposed"));
	private final JCheckBox includeManual = new JCheckBox(UsabilityStrings.text("leveling.includeManual"));
	private final JCheckBox ccpm = new JCheckBox(UsabilityStrings.text("ccpm.enabled"));
	private final JSpinner bufferPercent = new JSpinner(new javax.swing.SpinnerNumberModel(50, 0, 100, 5));
	private final JList<Resource> resources;
	private final ChangeTableModel changes;
	private final JTable table;
	private final UnresolvedPanel unresolved;
	private final JButton showTask = new JButton(UsabilityStrings.text("ccpm.impact.jump"));
	private final JButton showResource = new JButton(UsabilityStrings.text("leveling.showResource"));
	private final JLabel inputSummary;
	private final WrappingRow status = new WrappingRow();
	private final JTextArea scopeNote = wrappingText();
	private final JButton clear = new JButton(UsabilityStrings.text("leveling.clear"));
	private final JButton apply = new JButton(UsabilityStrings.text("leveling.apply"));
	private final CriticalChainGraphPanel criticalChainGraph;
	private final CriticalChainBufferChartPanel criticalChainBufferChart;
	private ResourceLevelingService.Plan currentPlan;
	private Runnable onApply;
	private final ApplySession session;
	/** Asks before the Critical Chain plan and leveling delays are cleared; tests replace it. */
	static volatile java.util.function.Predicate<java.awt.Component> clearConfirmation = parent ->
		PopupDialogSupport.showConfirmDialog(parent, UsabilityStrings.text("ccpm.clearPrompt"),
			UsabilityStrings.text("ccpm.clearTitle"), JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION;

	public static ResourceLevelingDialogBox getInstance(Frame owner, Project project) {
		return new ResourceLevelingDialogBox(owner, project, false, null);
	}

	public static ResourceLevelingDialogBox getInstance(Frame owner, Project project, Runnable onApply) {
		return new ResourceLevelingDialogBox(owner, project, false, onApply);
	}

	/** Project > CCPM entry point; it shares the preview/apply controller with leveling. */
	public static ResourceLevelingDialogBox getCriticalChainInstance(Frame owner, Project project) {
		return new ResourceLevelingDialogBox(owner, project, true, null);
	}

	public static ResourceLevelingDialogBox getCriticalChainInstance(Frame owner, Project project, Runnable onApply) {
		return new ResourceLevelingDialogBox(owner, project, true, onApply);
	}

	/** Set when the dialog only chooses settings and scope for the task sheet comparison. */
	private final java.util.function.BiConsumer<List<Resource>, CriticalChainService.Settings> chosen;

	/**
	 * Settings for the comparison above the task sheet: confirming hands back the settings and scope and applies nothing.
	 * {@code initial} is null to open with the saved values.
	 */
	static ResourceLevelingDialogBox forSettings(Frame owner, Project project, CriticalChainService.Settings initial,
			List<Resource> initialScope, java.util.function.BiConsumer<List<Resource>, CriticalChainService.Settings> chosen) {
		return new ResourceLevelingDialogBox(owner, project, true, null, initial, initialScope, chosen);
	}

	private ResourceLevelingDialogBox(Frame owner, Project project, boolean startInCriticalChainMode, Runnable onApply) {
		this(owner, project, startInCriticalChainMode, onApply, null, null, null);
	}

	private ResourceLevelingDialogBox(Frame owner, Project project, boolean startInCriticalChainMode, Runnable onApply,
			CriticalChainService.Settings initial, List<Resource> initialScope,
			java.util.function.BiConsumer<List<Resource>, CriticalChainService.Settings> chosen) {
		super(owner, UsabilityStrings.text(startInCriticalChainMode ? "ccpm.settingsTitle" : "leveling.title"), true);
		HelpUtil.addDocHelp(getRootPane(), "Resource_Leveling");
		getAccessibleContext().setAccessibleDescription(UsabilityStrings.text("leveling.slackOnly"));
		PopupDialogSupport.bindEscapeToDispose(this);
		this.project = project;
		this.chosen = chosen;
		changes = new ChangeTableModel(project);
		table = new JTable(changes);
		unresolved = new UnresolvedPanel(project);
		inputSummary = startInCriticalChainMode ? new JLabel() : null;
		this.onApply = onApply;
		session = new ApplySession(project, criticalChainService);
		criticalChainGraph = new CriticalChainGraphPanel(project);
		criticalChainBufferChart = CriticalChainBufferChartPanel.createPreview(project);
		CriticalChainService.Settings settings = initial != null ? initial : criticalChainService.findSettings(project);
		workingSettings = settings == null ? new CriticalChainService.Settings() : settings.copy();
		ccpm.setSelected(startInCriticalChainMode || workingSettings.isEnabled());
		bufferPercent.setValue(Integer.valueOf((int) Math.round(workingSettings.getBufferFraction() * 100D)));
		order.setSelectedItem(workingSettings.getLevelingOrder());
		sensitivity.setSelectedItem(workingSettings.getSensitivity());
		order.setRenderer(enumRenderer("leveling.order."));
		sensitivity.setRenderer(enumRenderer("leveling.sensitivity."));
		slackOnly.setSelected(workingSettings.isOnlyWithinAvailableSlack());
		allowSplits.setSelected(workingSettings.isAllowTaskSplits());
		levelAssignments.setSelected(workingSettings.isLevelAssignments());
		includeProposed.setSelected(workingSettings.isIncludeProposedResources());
		includeManual.setSelected(workingSettings.isLevelManuallyScheduledTasks());
		var saved = criticalChainService.findBaseline(project);
		ScopeSelection scope = ScopeSelection.of(project.getResourcePool().getResourceList(), saved);
		resources = new JList<>(scope.listed().toArray(Resource[]::new));
		resources.setCellRenderer(resourceRenderer(project));
		resources.setVisibleRowCount(3);
		resources.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
		resources.setSelectedIndices(scope.selected());
		if (scope.selected().length > 0) resources.ensureIndexIsVisible(scope.selected()[0]);
		if (initial != null) {
			resources.clearSelection();
			if (initialScope != null) for (int row = 0; row < scope.listed().size(); row++)
				if (initialScope.contains(scope.listed().get(row))) resources.addSelectionInterval(row, row);
		}
		if (chosen != null) {
			ccpm.setEnabled(false);
			apply.setText(CcpmLevelingPanel.text("useSettings"));
			apply.setName("ccpm.leveling.useSettings");
		}
		scopeNote.setText(scope.note());
		scopeNote.setVisible(!scope.note().isEmpty());
		scopeNote.setFocusable(false);
		configureBufferEditor();
		buildUi();
		preview();
		installPreviewInvalidation();
	}

	static javax.swing.ListCellRenderer<Resource> resourceRenderer(Project project) {
		var renderer = new javax.swing.DefaultListCellRenderer();
		return (list, value, index, selected, focus) -> renderer.getListCellRendererComponent(
			list, PrivacyDisplayMode.resourceName(project, value), index, selected, focus);
	}

	/** Shows the bundle label {@code prefix + name} of a combo box value instead of its enum name. */
	static <E extends Enum<E>> javax.swing.ListCellRenderer<E> enumRenderer(String prefix) {
		return (list, value, index, selected, focus) -> new javax.swing.DefaultListCellRenderer().getListCellRendererComponent(
			list, UsabilityStrings.text(prefix + value.name().toLowerCase(java.util.Locale.ROOT)), index, selected, focus);
	}

	// The spinner model is not updated while the user types. Never silently revert
	// an invalid edit to the previous percentage when focus moves to Preview.
	private void configureBufferEditor() {
		javax.swing.JFormattedTextField field = ((JSpinner.NumberEditor) bufferPercent.getEditor()).getTextField();
		field.setFocusLostBehavior(javax.swing.JFormattedTextField.PERSIST);
		// NumberFormat normally accepts a numeric prefix (e.g. "35x").
		// Enter and the spinner arrows must validate the same whole input as Preview.
		field.setFormatterFactory(new javax.swing.text.DefaultFormatterFactory(
			new javax.swing.text.NumberFormatter(java.text.NumberFormat.getIntegerInstance()) {
				@Override public Object stringToValue(String text) throws java.text.ParseException {
					Integer value = parseBufferPercent(text);
					if (value == null) throw new java.text.ParseException(text, 0);
					return value;
				}
			}));
		field.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
			@Override public void insertUpdate(javax.swing.event.DocumentEvent e) { changed(); }
			@Override public void removeUpdate(javax.swing.event.DocumentEvent e) { changed(); }
			@Override public void changedUpdate(javax.swing.event.DocumentEvent e) { changed(); }

			private void changed() {
				// Formatting on focus changes can replace the entire document.
				javax.swing.SwingUtilities.invokeLater(() -> {
					if (currentPlan != null && !bufferPercent.getValue().equals(typedBufferPercent()))
						invalidatePreview();
				});
			}
		});
	}

	private Integer typedBufferPercent() {
		return parseBufferPercent(((JSpinner.NumberEditor) bufferPercent.getEditor()).getTextField().getText());
	}

	private static Integer parseBufferPercent(String text) {
		if (text == null || text.isEmpty() || text.length() > 3 || !text.chars().allMatch(Character::isDigit)) return null;
		int percent = Integer.parseInt(text);
		return percent <= 100 ? percent : null;
	}

	private void installPreviewInvalidation() {
		java.awt.event.ActionListener changed = event -> invalidatePreview();
		order.addActionListener(changed);
		sensitivity.addActionListener(changed);
		for (JCheckBox option : List.of(slackOnly, allowSplits, levelAssignments, includeProposed, includeManual, ccpm))
			option.addActionListener(changed);
		bufferPercent.addChangeListener(event -> invalidatePreview());
		resources.addListSelectionListener(event -> { if (!event.getValueIsAdjusting()) invalidatePreview(); });
	}

	private void invalidatePreview() {
		session.result.hideResult();
		currentPlan = null;
		changes.setPlan(null);
		unresolved.setPlan(null);
		criticalChainGraph.setAnalysis(null);
		criticalChainBufferChart.setAnalysis(null, false);
		apply.setEnabled(chosen != null);
		status.setText(UsabilityStrings.text(isEmptyCcpmPlan() ? "ccpm.addTaskBeforeApply" : "ccpm.analysisStale"));
	}

	private void buildUi() {
		FlatUiSupport.styleDialogRoot(getRootPane());
		JPanel options = new OptionsPanel();
		options.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
		GridBagConstraints constraints = new GridBagConstraints();
		constraints.gridx = 0;
		constraints.gridy = 0;
		constraints.anchor = GridBagConstraints.LINE_START;
		constraints.insets = new Insets(3, 3, 3, 8);
		options.add(new JLabel(UsabilityStrings.text("leveling.order")), constraints);
		constraints.gridx = 1;
		constraints.weightx = 1;
		constraints.fill = GridBagConstraints.HORIZONTAL;
		options.add(order, constraints);
		constraints.gridx = 0;
		constraints.gridy++;
		constraints.weightx = 0;
		constraints.fill = GridBagConstraints.NONE;
		options.add(new JLabel(UsabilityStrings.text("leveling.sensitivity")), constraints);
		constraints.gridx = 1;
		constraints.weightx = 1;
		constraints.fill = GridBagConstraints.HORIZONTAL;
		options.add(sensitivity, constraints);
		constraints.gridx = 0;
		constraints.gridy++;
		constraints.gridwidth = 2;
		options.add(slackOnly, constraints);
		constraints.gridy++;
		options.add(allowSplits, constraints);
		constraints.gridy++;
		options.add(levelAssignments, constraints);
		constraints.gridy++;
		options.add(includeProposed, constraints);
		constraints.gridy++;
		options.add(includeManual, constraints);
		constraints.gridy++;
		options.add(ccpm, constraints);
		constraints.gridy++;
		constraints.gridwidth = 1;
		options.add(new JLabel(UsabilityStrings.text("ccpm.buffer")), constraints);
		constraints.gridx = 1;
		options.add(bufferPercent, constraints);
		constraints.gridx = 0;
		constraints.gridy++;
		constraints.gridwidth = 2;
		constraints.weighty = 1;
		constraints.fill = GridBagConstraints.BOTH;
		options.add(resourceScopePanel(), constraints);

		table.setAutoCreateRowSorter(true);
		table.setFillsViewportHeight(true);
		leaveTableWithTab(table);
		// The two date columns need the most room.
		int[] widths = { 90, 125, 125, 55, 75 };
		for (int column = 0; column < widths.length; column++)
			table.getColumnModel().getColumn(column).setPreferredWidth(widths[column]);
		JPanel results = new JPanel(new BorderLayout(0, 6));
		JPanel tables = new JPanel(new BorderLayout(0, 6));
		tables.add(new JScrollPane(table), BorderLayout.CENTER);
		tables.add(unresolved, BorderLayout.SOUTH);
		results.add(tables, BorderLayout.CENTER);
		results.add(revealButtons(), BorderLayout.SOUTH);
		// The column scrolls when the dialog is too short, so no option or resource disappears.
		JScrollPane optionsScroll = new JScrollPane(options, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
			JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		optionsScroll.setBorder(BorderFactory.createEmptyBorder());
		optionsScroll.getVerticalScrollBar().setUnitIncrement(16);
		JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, optionsScroll, results);
		split.setResizeWeight(0.25D);
		// Wide enough for the longest option label, with room for the scroll bar.
		split.setDividerLocation(options.getPreferredSize().width + optionsScroll.getVerticalScrollBar().getPreferredSize().width);

		JButton preview = new JButton(UsabilityStrings.text("leveling.preview"));
		preview.addActionListener(event -> {
			session.result.hideResult();
			preview();
		});
		apply.addActionListener(event -> apply());
		clear.addActionListener(event -> clear());
		JButton close = new JButton(UsabilityStrings.text("common.close"));
		getRootPane().setDefaultButton(close); // Enter presses the primary command (Windows/Office dialog rule)
		close.addActionListener(event -> dispose());
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING));
		buttons.add(preview);
		if (chosen == null) buttons.add(clear);
		buttons.add(apply);
		buttons.add(close);

		JTabbedPane tabs = new JTabbedPane();
		FlatUiSupport.styleTabbedPane(tabs);
		tabs.addTab(UsabilityStrings.text("leveling.title"), split);
		tabs.addTab(UsabilityStrings.text("ccpm.networkTab"), new JScrollPane(criticalChainGraph));
		tabs.addTab(UsabilityStrings.text("ccpm.bufferChartTab"), criticalChainBufferChart);
		setLayout(new BorderLayout());
		add(tabs, BorderLayout.CENTER);
		if (inputSummary != null) {
			JPanel overview = new JPanel(new java.awt.GridLayout(0, 1, 0, 2));
			overview.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
			overview.add(inputSummary);
			overview.add(new JLabel(UsabilityStrings.text("ccpm.planPreviewHelp")));
			add(overview, BorderLayout.NORTH);
		}
		JPanel south = new JPanel(new BorderLayout());
		// The text starts where the options do; on the right the button row adds its own 5 px.
		south.setBorder(BorderFactory.createEmptyBorder(0, 14, 0, 9));
		// The CCPM status text is longer than a line, so it wraps above the action buttons.
		south.add(session.result, BorderLayout.NORTH);
		south.add(status, BorderLayout.CENTER);
		south.add(buttons, BorderLayout.SOUTH);
		add(south, BorderLayout.SOUTH);
		// A fixed 900x520 would be wider than the usable area of a 1024x768 screen at 125% or 150%,
		// which pushes the bottom-right action row off the screen; the shared sizing keeps it on it.
		// Narrower than this the change table cuts off its dates and the option column its labels.
		DialogSizing.applyInitialSize(this, new Dimension(900, 420), new Dimension(900, 520), getOwner());
	}

	/** The two jumps sit under the tables whose selected row they act on. */
	private JPanel revealButtons() {
		showTask.addActionListener(event -> reveal(selectedTask(), null));
		showResource.addActionListener(event -> reveal(null, selectedResource()));
		keepOneSelection(table, unresolved.table);
		keepOneSelection(unresolved.table, table);
		updateRevealButtons();
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 5, 0));
		// Line the last button up with Close below it.
		buttons.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 9));
		buttons.add(showTask);
		buttons.add(showResource);
		return buttons;
	}

	/** Selecting in one table clears the other, so the buttons never have two rows to choose from. */
	private void keepOneSelection(JTable selected, JTable other) {
		selected.getSelectionModel().addListSelectionListener(event -> {
			if (selected.getSelectedRow() >= 0) other.clearSelection();
			updateRevealButtons();
		});
	}

	private void updateRevealButtons() {
		showTask.setEnabled(selectedTask() != null);
		showResource.setEnabled(selectedResource() != null);
	}

	private com.microproject.model.task.Task selectedTask() {
		ResourceLevelingService.Conflict conflict = selectedConflict();
		if (conflict != null) return conflict.task();
		int row = table.getSelectedRow();
		return row < 0 || row >= table.getRowCount() ? null : changes.taskAt(table.convertRowIndexToModel(row));
	}

	private Resource selectedResource() {
		ResourceLevelingService.Conflict conflict = selectedConflict();
		return conflict == null ? null : conflict.resource();
	}

	private ResourceLevelingService.Conflict selectedConflict() {
		int row = unresolved.table.getSelectedRow();
		return row < 0 || row >= unresolved.table.getRowCount() ? null
			: unresolved.model.conflictAt(unresolved.table.convertRowIndexToModel(row));
	}

	private void reveal(com.microproject.model.task.Task task, Resource resource) {
		PlanItemNavigator.Window window = getOwner() instanceof Frame frame ? PlanItemNavigator.windowOf(frame) : null;
		boolean shown = task != null ? PlanItemNavigator.revealTask(window, project, task, this::dispose)
			: PlanItemNavigator.revealResource(window, project, resource, this::dispose);
		if (!shown) status.setText(UsabilityStrings.text("leveling.rowNotShown"));
	}

	private JPanel resourceScopePanel() {
		JLabel heading = new JLabel(UsabilityStrings.text("leveling.scope"));
		heading.setLabelFor(resources);
		JTextArea help = wrappingText();
		help.setText(UsabilityStrings.text("leveling.scopeHelp"));
		help.setFocusable(false);
		resources.getAccessibleContext().setAccessibleDescription(help.getText());
		JPanel header = new JPanel(new BorderLayout(0, 2));
		header.add(heading, BorderLayout.NORTH);
		header.add(help, BorderLayout.CENTER);
		header.add(scopeNote, BorderLayout.SOUTH);
		JPanel panel = new JPanel(new BorderLayout(0, 2));
		panel.add(header, BorderLayout.NORTH);
		panel.add(new JScrollPane(resources), BorderLayout.CENTER);
		return panel;
	}

	/** Label-like text that wraps instead of being cut off at the edge. */
	private static JTextArea wrappingText() {
		return asWrappingText(new JTextArea());
	}

	private static <T extends JTextArea> T asWrappingText(T text) {
		text.setLineWrap(true);
		text.setWrapStyleWord(true);
		text.setEditable(false);
		text.setOpaque(false);
		text.setBorder(BorderFactory.createEmptyBorder());
		text.setFont(javax.swing.UIManager.getFont("Label.font"));
		return text;
	}

	/** Read-only tables must not trap the focus: Tab moves on instead of walking the cells. */
	static void leaveTableWithTab(JTable table) {
		table.getActionMap().put("selectNextColumnCell", new javax.swing.AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(java.awt.event.ActionEvent event) { table.transferFocus(); }
		});
		table.getActionMap().put("selectPreviousColumnCell", new javax.swing.AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(java.awt.event.ActionEvent event) { table.transferFocusBackward(); }
		});
	}

	private void preview() {
		clear.setEnabled(!project.isReadOnly());
		if (inputSummary != null) inputSummary.setText(projectInputsText(project, criticalChainService.findBaseline(project)));
		Integer percent = typedBufferPercent();
		if (percent == null) {
			invalidatePreview();
			status.setText(UsabilityStrings.text("ccpm.buffer") + " 0–100%");
			javax.swing.JFormattedTextField field = ((JSpinner.NumberEditor) bufferPercent.getEditor()).getTextField();
			field.requestFocusInWindow();
			field.selectAll();
			return;
		}
		bufferPercent.setValue(percent);
		List<Resource> selected = resourceScope(resources.getSelectedValuesList());
		readControls();
		CriticalChainService.Analysis analysis;
		try {
			analysis = session.previewAsApplied(selected, workingSettings);
		} catch (CriticalChainService.DuplicateTaskIdentityException conflict) {
			showDuplicateTaskIdentityWarning();
			return;
		}
		criticalChainGraph.setAnalysis(analysis);
		criticalChainBufferChart.setAnalysis(analysis, ccpm.isSelected());
		currentPlan = analysis.levelingPlan();
		changes.setPlan(currentPlan);
		unresolved.setPlan(currentPlan);
		if (isEmptyCcpmPlan()) {
			showEmptyCcpmGuidance();
			return;
		}
		// CCPM application also captures the critical-chain baseline.  It must
		// remain available when leveling finds no date changes; otherwise a
		// conflict-free project can never produce the baseline used by the
		// buffer graph/status view.
		if (project.isReadOnly()) { showReadOnlyGuidance(); return; }
		apply.setEnabled(ccpm.isSelected() || currentPlan.hasChanges());
		status.setText(MessageFormat.format(UsabilityStrings.text("leveling.status"),
			currentPlan.changes().size() + currentPlan.assignmentChanges().size(),
			currentPlan.splits().size() + currentPlan.assignmentSplits().size(), currentPlan.unresolved().size())
			+ (ccpm.isSelected() ? " " + ccpmPreviewText(analysis) : ""));
	}

	private void readControls() {
		workingSettings.setEnabled(ccpm.isSelected());
		workingSettings.setBufferFraction(((Number) bufferPercent.getValue()).doubleValue() / 100D);
		workingSettings.setLevelingOrder((ResourceLevelingService.Order) order.getSelectedItem());
		workingSettings.setSensitivity((ResourceLevelingService.Sensitivity) sensitivity.getSelectedItem());
		workingSettings.setOnlyWithinAvailableSlack(slackOnly.isSelected());
		workingSettings.setAllowTaskSplits(allowSplits.isSelected());
		workingSettings.setLevelAssignments(levelAssignments.isSelected());
		workingSettings.setIncludeProposedResources(includeProposed.isSelected());
		workingSettings.setLevelManuallyScheduledTasks(includeManual.isSelected());
	}

	/** Hands the typed settings back to the comparison; an invalid percentage stays in the field. */
	private void chooseSettings() {
		Integer percent = typedBufferPercent();
		if (percent == null) {
			preview();
			return;
		}
		bufferPercent.setValue(percent);
		readControls();
		List<Resource> scope = resourceScope(resources.getSelectedValuesList());
		dispose();
		chosen.accept(scope, workingSettings.copy());
	}

	static String projectInputsText(Project project, CriticalChainService.Baseline baseline) {
		int withFinish = 0;
		int withoutFinish = 0;
		long latest = 0;
		for (var task : project.getTaskList()) {
			if (task.isSummary() || task.isExternal() || task.isSubproject()) continue;
			long finish = task.getActualFinish();
			if (finish == 0L) withoutFinish++;
			else {
				withFinish++;
				if (withFinish == 1 || finish > latest) latest = finish;
			}
		}
		return MessageFormat.format(UsabilityStrings.text("ccpm.planInputs"), withFinish, withoutFinish,
			withFinish == 0 ? UsabilityStrings.text("ccpm.planNoDate") : ScheduleDateDisplay.day(latest),
			baseline == null || baseline.projectFinishMillis() == 0 ? UsabilityStrings.text("ccpm.planNoDate")
				: ScheduleDateDisplay.day(baseline.projectFinishMillis()));
	}

	static String ccpmPreviewText(CriticalChainService.Analysis analysis) {
		var buffer = analysis.projectBuffer();
		return MessageFormat.format(UsabilityStrings.text("ccpm.status"),
			analysis.criticalTaskIds().size(), UsabilityStrings.ccpmDuration(analysis.projectBufferMillis()))
			+ " " + MessageFormat.format(UsabilityStrings.text("ccpm.bufferStatus"),
				UsabilityStrings.ccpmDuration(buffer.remainingMillis()), UsabilityStrings.ccpmDuration(buffer.plannedMillis()),
				UsabilityStrings.ccpmBufferStatus(buffer.status()));
	}

	/**
	 * Resolves the resource list selection to the scope used by both Preview and
	 * Apply: no selection means all resources ({@code null}), never "no resources".
	 */
	static List<Resource> resourceScope(List<Resource> selected) {
		return selected == null || selected.isEmpty() ? null : selected;
	}

	private boolean isEmptyCcpmPlan() {
		return ccpm.isSelected() && !CriticalChainPlanEligibility.hasTasks(project);
	}

	private void showEmptyCcpmGuidance() {
		apply.setEnabled(false);
		status.setText(UsabilityStrings.text("ccpm.addTaskBeforeApply"));
	}

	private void showReadOnlyGuidance() {
		apply.setEnabled(false);
		clear.setEnabled(false);
		status.setText(UsabilityStrings.text("ccpm.planReadOnly"));
	}

	private void apply() {
		if (chosen != null) { chooseSettings(); return; }
		if (project.isReadOnly()) { showReadOnlyGuidance(); return; }
		session.result.hideResult();
		if (!bufferPercent.getValue().equals(typedBufferPercent())) {
			invalidatePreview();
			return;
		}
		if (isEmptyCcpmPlan()) {
			showEmptyCcpmGuidance();
			return;
		}
		if (currentPlan == null || (!currentPlan.hasChanges() && !ccpm.isSelected())) {
			return;
		}
		int conflicts = currentPlan.unresolved().size();
		try {
			if (!session.apply(currentPlan, ccpm.isSelected(), () -> confirmPartial(this, conflicts)))
				return;
		} catch (CriticalChainService.DuplicateTaskIdentityException conflict) {
			showDuplicateTaskIdentityWarning();
			return;
		} catch (CriticalChainService.StaleProposalException | ResourceLevelingService.StalePreviewException
				| java.util.concurrent.CancellationException stale) {
			invalidatePreview();
			status.setText(UsabilityStrings.text("ccpm.previewRequired"));
			return;
		} catch (CriticalChainService.ReadOnlyPlanException readOnly) {
			showReadOnlyGuidance();
			return;
		}
		// The scope saved now holds only existing resources.
		scopeNote.setVisible(false);
		preview();
		if (onApply != null) {
			onApply.run();
		}
	}

	/** Asks before a plan with conflicts left is applied. */
	static boolean confirmPartial(java.awt.Component parent, int conflicts) {
		return PopupDialogSupport.showConfirmDialog(parent,
			MessageFormat.format(UsabilityStrings.text("leveling.partial"), conflicts),
			UsabilityStrings.text("leveling.title"), JOptionPane.YES_NO_OPTION,
			JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION;
	}

	private void showDuplicateTaskIdentityWarning() {
		currentPlan = null;
		changes.setPlan(null);
		unresolved.setPlan(null);
		criticalChainGraph.setAnalysis(null);
		criticalChainBufferChart.setAnalysis(null, false);
		apply.setEnabled(false);
		status.setText(duplicateTaskIdentityMessage());
		JOptionPane.showMessageDialog(this, duplicateTaskIdentityMessage(),
			UsabilityStrings.text("leveling.title"), JOptionPane.WARNING_MESSAGE);
	}

	static String duplicateTaskIdentityMessage() {
		return UsabilityStrings.text("ccpm.duplicateTaskId");
	}

	private void clear() {
		if (project.isReadOnly()) { showReadOnlyGuidance(); return; }
		if (!session.clear(this)) {
			if (project.isReadOnly()) showReadOnlyGuidance();
			return;
		}
		ccpm.setSelected(false);
		workingSettings.setEnabled(false);
		preview();
	}

	/** The resource rows the dialog opens with, taken from the scope saved with the plan. */
	record ScopeSelection(List<Resource> listed, int[] selected, int deleted) {
		/** No saved plan selects every row; a saved "all resources" scope selects none, which means all. */
		static ScopeSelection of(List<Resource> pool, CriticalChainService.Baseline saved) {
			var ids = saved == null || saved.allResources() ? java.util.Set.<Long>of() : java.util.Set.copyOf(saved.resourceIds());
			// A saved resource stays listed without assignments, so applying again keeps it in the scope.
			List<Resource> listed = pool.stream()
				.filter(Resource::isLabor)
				.filter(value -> !value.getAssignments().isEmpty() || ids.contains(value.getUniqueId()))
				.toList();
			int[] selected = java.util.stream.IntStream.range(0, listed.size())
				.filter(row -> saved == null || ids.contains(listed.get(row).getUniqueId()))
				.toArray();
			long found = pool.stream().filter(value -> ids.contains(value.getUniqueId())).count();
			return new ScopeSelection(listed, selected, (int) (ids.size() - found));
		}

		/** What to say about saved resources that no longer exist; empty when there are none. */
		String note() {
			if (deleted == 0) return "";
			if (selected.length == 0) return UsabilityStrings.text("leveling.scopeAllDeleted");
			return MessageFormat.format(UsabilityStrings.text("leveling.scopeDeleted"), deleted);
		}
	}

	/** Text that takes the whole width of its row and as many lines as it needs. */
	static class WrappingRow extends JTextArea {
		private static final long serialVersionUID = 1L;

		WrappingRow() {
			asWrappingText(this);
			setFocusable(false);
		}

		/** The height depends on the width, which the layout asks about before it sets it. */
		@Override public Dimension getPreferredSize() {
			java.awt.Container parent = getParent();
			if (parent != null && parent.getWidth() > 0) {
				java.awt.Insets insets = parent.getInsets();
				setSize(parent.getWidth() - insets.left - insets.right, Short.MAX_VALUE);
			}
			return super.getPreferredSize();
		}

		/** A new width changes the number of lines, so the row asks to be laid out again. */
		@Override public void setBounds(int x, int y, int width, int height) {
			boolean widthChanged = width != getWidth();
			super.setBounds(x, y, width, height);
			if (widthChanged) javax.swing.SwingUtilities.invokeLater(this::revalidate);
		}
	}

	/** What the last Apply did. It wraps to the dialog width and stays hidden until then. */
	static final class ResultText extends WrappingRow {
		private static final long serialVersionUID = 1L;

		ResultText() {
			setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
			getAccessibleContext().setAccessibleName(UsabilityStrings.text("leveling.resultAccessible"));
			setVisible(false);
		}

		void showResult(String message) {
			setText(message);
			setVisible(true);
			revalidate();
		}

		void hideResult() {
			setText("");
			setVisible(false);
		}

	}

	/** Apply, clear and the result they leave behind, without any window state. */
	static final class ApplySession {
		final ResultText result = new ResultText();
		private final Project project;
		private final CriticalChainService service;

		ApplySession(Project project, CriticalChainService service) {
			this.project = project;
			this.service = service;
		}

		private CriticalChainService.Proposal proposal;
		/** The Critical Chain proposal of the last preview, or null. */
		CriticalChainService.Proposal proposal() { return proposal; }

		CriticalChainService.Analysis preview(List<Resource> scope, CriticalChainService.Settings settings) {
			proposal = null;
			if (!settings.isEnabled()) return service.preview(project, scope, settings);
			proposal = service.prepareProposal(project, scope, settings);
			return proposal.analysis();
		}

		/** Like preview, but a Critical Chain result carries the chain and buffers that applying it will fix. */
		CriticalChainService.Analysis previewAsApplied(List<Resource> scope, CriticalChainService.Settings settings) {
			var analysis = preview(scope, settings);
			return proposal == null ? analysis : service.appliedAnalysis(project, proposal);
		}

		/**
		 * Applies the previewed leveling plan, or the Critical Chain plan, and reports what it did.
		 * Returns false, changing nothing, when the user declines to apply only part of the plan.
		 */
		boolean apply(ResourceLevelingService.Plan previewed, boolean criticalChain, java.util.function.BooleanSupplier confirmPartial) {
			result.hideResult();
			if (!previewed.isComplete() && !confirmPartial.getAsBoolean()) return false;
			if (criticalChain) {
				if (proposal == null || proposal.analysis().levelingPlan() != previewed)
					throw new IllegalStateException("The displayed CCPM proposal is no longer available");
				CriticalChainService.Analysis analysis = committed(() -> service.applyProposal(project, proposal));
				result.showResult(resultText(analysis.levelingPlan(), analysis.projectBufferMillis(), true));
			} else {
				com.microproject.undo.EditSupport edits = project.getUndoController().getEditSupport();
				if (edits != null) edits.beginUpdate();
				try {
					previewed.apply(edits, () -> service.forget(project, edits));
				} finally {
					if (edits != null) edits.endUpdate();
				}
				result.showResult(resultText(previewed, 0L, false));
			}
			return true;
		}

		/** Applies a shown shortening. The caller reports it, because its summary differs from a plain leveling. */
		CriticalChainService.Analysis applyCompression(CriticalChainService.CompressionProposal shortening) {
			result.hideResult();
			return committed(() -> service.applyCompression(project, shortening));
		}

		private static CriticalChainService.Analysis committed(
				java.util.function.Supplier<CriticalChainService.Analysis> apply) {
			try {
				return apply.get();
			} catch (CriticalChainService.CommittedPlanNoticeException notice) {
				// The plan is in the document with its Undo step; only a display failed to follow it.
				java.util.logging.Logger.getLogger(ResourceLevelingDialogBox.class.getName())
					.log(java.util.logging.Level.WARNING, notice.getMessage(), notice);
				return notice.applied();
			}
		}

		/** Clears the Critical Chain plan and leveling delays once the user confirms. */
		boolean clear(java.awt.Component parent) {
			if (project.isReadOnly() || !clearConfirmation.test(parent)) return false;
			try {
				if (!service.clearWithReport(project).cleared()) return false;
			} catch (CriticalChainService.CommittedPlanNoticeException notice) {
				// Cleared with its Undo step; only a display failed to follow it.
				java.util.logging.Logger.getLogger(ResourceLevelingDialogBox.class.getName())
					.log(java.util.logging.Level.WARNING, notice.getMessage(), notice);
			}
			result.hideResult();
			return true;
		}
	}

	/** Counts tasks and splits the way the ribbon command does. */
	static String resultText(ResourceLevelingService.Plan plan, long projectBufferMillis, boolean criticalChain) {
		long tasks = plan.affectedTasks().stream().map(com.microproject.model.task.Task::getUniqueId)
			.filter(java.util.Objects::nonNull).distinct().count();
		StringBuilder text = new StringBuilder(MessageFormat.format(UsabilityStrings.text("leveling.applied"),
			tasks, plan.splits().size() + plan.assignmentSplits().size()));
		if (!plan.unresolved().isEmpty())
			text.append(' ').append(MessageFormat.format(UsabilityStrings.text("leveling.applied.unresolved"),
				plan.unresolved().size()));
		if (criticalChain) {
			text.append(' ').append(UsabilityStrings.text("ccpm.applied.baseline"));
			if (projectBufferMillis > 0L)
				text.append(' ').append(MessageFormat.format(UsabilityStrings.text("ccpm.applied.buffer"),
					UsabilityStrings.ccpmDuration(projectBufferMillis)));
		}
		return text.toString();
	}

	/** Shared by this dialog and the Critical Chain clear command. */
	public static boolean confirmClear(java.awt.Component parent) {
		return clearConfirmation.test(parent);
	}

	/** The option column: as wide as its viewport, and as tall unless it needs to scroll. */
	private static final class OptionsPanel extends JPanel implements javax.swing.Scrollable {
		private static final long serialVersionUID = 1L;

		OptionsPanel() {
			super(new GridBagLayout());
		}

		@Override public Dimension getPreferredScrollableViewportSize() {
			return getPreferredSize();
		}

		@Override public int getScrollableUnitIncrement(java.awt.Rectangle visible, int orientation, int direction) {
			return 16;
		}

		@Override public int getScrollableBlockIncrement(java.awt.Rectangle visible, int orientation, int direction) {
			return visible.height;
		}

		@Override public boolean getScrollableTracksViewportWidth() {
			return true;
		}

		@Override public boolean getScrollableTracksViewportHeight() {
			return getParent() != null && getParent().getHeight() >= getPreferredSize().height;
		}
	}

	/** The conflicts the preview leaves unresolved; hidden when there are none. */
	static final class UnresolvedPanel extends JPanel {
		private static final long serialVersionUID = 1L;
		private static final int VISIBLE_ROWS = 5;
		final JLabel heading = new JLabel();
		final UnresolvedTableModel model;
		final JTable table = new JTable() {
			private static final long serialVersionUID = 1L;

			/** Grows each row until its wrapped reason fits the current column width. */
			@Override public void doLayout() {
				super.doLayout();
				int column = convertColumnIndexToView(UnresolvedTableModel.REASON_COLUMN);
				for (int row = 0; row < getRowCount(); row++) {
					java.awt.Component cell = prepareRenderer(getCellRenderer(row, column), row, column);
					cell.setSize(getCellRect(row, column, false).width, Short.MAX_VALUE);
					int height = Math.max(getRowHeight(), cell.getPreferredSize().height);
					if (height != getRowHeight(row)) setRowHeight(row, height);
				}
			}
		};

		UnresolvedPanel(Project project) {
			super(new BorderLayout(0, 2));
			model = new UnresolvedTableModel(project);
			table.setModel(model);
			table.setAutoCreateRowSorter(true);
			table.setFillsViewportHeight(true);
			leaveTableWithTab(table);
			javax.swing.table.TableColumn reason = table.getColumnModel().getColumn(UnresolvedTableModel.REASON_COLUMN);
			reason.setPreferredWidth(220);
			JTextArea text = wrappingText();
			text.setBorder(BorderFactory.createEmptyBorder(1, 4, 1, 4));
			reason.setCellRenderer((owner, value, selected, focus, row, column) -> {
				text.setText(String.valueOf(value));
				text.setOpaque(selected);
				text.setForeground(selected ? owner.getSelectionForeground() : owner.getForeground());
				text.setBackground(selected ? owner.getSelectionBackground() : owner.getBackground());
				return text;
			});
			heading.setLabelFor(table);
			add(heading, BorderLayout.NORTH);
			add(new JScrollPane(table), BorderLayout.CENTER);
			setPlan(null);
		}

		void setPlan(ResourceLevelingService.Plan plan) {
			model.setConflicts(plan == null ? List.of() : plan.unresolved());
			heading.setText(MessageFormat.format(UsabilityStrings.text("leveling.unresolvedHeading"), model.getRowCount()));
			table.getAccessibleContext().setAccessibleName(heading.getText());
			table.setPreferredScrollableViewportSize(new Dimension(320, VISIBLE_ROWS * table.getRowHeight()));
			setVisible(model.getRowCount() > 0);
			revalidate();
		}
	}

	static final class UnresolvedTableModel extends AbstractTableModel {
		private static final long serialVersionUID = 1L;
		private final Project project;

		UnresolvedTableModel(Project project) {
			this.project = project;
		}

		static final int REASON_COLUMN = 2;
		private static final String[] COLUMN_KEYS = { "common.resource", "common.task", "leveling.conflictReason" };
		/** Rows keep the resource and task objects, not only their names. */
		private List<ResourceLevelingService.Conflict> rows = List.of();

		void setConflicts(List<ResourceLevelingService.Conflict> conflicts) {
			rows = List.copyOf(conflicts);
			fireTableDataChanged();
		}

		ResourceLevelingService.Conflict conflictAt(int row) {
			return rows.get(row);
		}

		@Override public int getRowCount() {
			return rows.size();
		}

		@Override public int getColumnCount() {
			return COLUMN_KEYS.length;
		}

		@Override public String getColumnName(int column) {
			return UsabilityStrings.text(COLUMN_KEYS[column]);
		}

		@Override public Object getValueAt(int row, int column) {
			ResourceLevelingService.Conflict conflict = rows.get(row);
			return switch (column) {
				case 0 -> conflict.resource() == null ? "\u2014" : PrivacyDisplayMode.resourceName(project, conflict.resource());
				case 1 -> conflict.task() == null ? "\u2014" : PrivacyDisplayMode.taskName(project, conflict.task());
				default -> UsabilityStrings.conflictReason(conflict.reason());
			};
		}
	}

	static final class ChangeTableModel extends AbstractTableModel {
		private static final long serialVersionUID = 1L;
		private final Project project;

		ChangeTableModel(Project project) {
			this.project = project;
		}

		private static final String[] COLUMN_KEYS = { "common.task", "leveling.currentStart",
			"leveling.leveledStart", "leveling.delay", "common.resource" };
		private record Row(com.microproject.model.task.Task task, long oldStart, long projectedStart, long delay, String resource) { }
		private List<Row> rows = List.of();

		void setPlan(ResourceLevelingService.Plan plan) {
			if (plan == null) {
				rows = List.of();
			} else {
				java.util.ArrayList<Row> values = new java.util.ArrayList<>();
				java.util.Set<com.microproject.model.task.Task> splitTasks = plan.splits().stream()
					.map(ResourceLevelingService.Split::task).collect(java.util.stream.Collectors.toSet());
				for (ResourceLevelingService.Change change : plan.changes()) {
					// The service lists a split-only task as a Change that moves nothing; its split row covers it.
					if (change.addedDelayMillis() == 0L && change.oldStart() == change.projectedStart()
							&& splitTasks.contains(change.task())) continue;
					values.add(new Row(change.task(), change.oldStart(), change.projectedStart(),
						change.addedDelayMillis(), change.limitingResource()));
				}
				for (ResourceLevelingService.AssignmentChange change : plan.assignmentChanges()) {
					long delay = com.microproject.datatype.Duration.millis(change.newDelay())
						- com.microproject.datatype.Duration.millis(change.oldDelay());
					long start = change.assignment().getStart();
					long projected = change.assignment().getEffectiveWorkCalendar().add(start, delay, false);
					values.add(new Row(change.assignment().getTask(), start, projected, delay,
						change.assignment().getResource().getName()));
				}
				// An assignment split keeps its start and inserts a working-time gap.
				for (ResourceLevelingService.AssignmentSplit split : plan.assignmentSplits()) {
					long start = split.assignment().getStart();
					long gap = com.microproject.datatype.Duration.millis(
						split.assignment().getEffectiveWorkCalendar().compare(split.to(), split.from(), false));
					values.add(new Row(split.assignment().getTask(), start, start, gap,
						split.limitingResource()));
				}
				for (ResourceLevelingService.Split split : plan.splits()) {
					long start = split.task().getStart();
					long gap = com.microproject.datatype.Duration.millis(
						split.task().getEffectiveWorkCalendar().compare(split.to(), split.from(), false));
					values.add(new Row(split.task(), start, start, gap, split.limitingResource()));
				}
				rows = List.copyOf(values);
			}
			fireTableDataChanged();
		}

		com.microproject.model.task.Task taskAt(int row) {
			return rows.get(row).task();
		}

		public int getRowCount() {
			return rows.size();
		}

		public int getColumnCount() {
			return COLUMN_KEYS.length;
		}

		public String getColumnName(int column) {
			return UsabilityStrings.text(COLUMN_KEYS[column]);
		}

		public Object getValueAt(int rowIndex, int columnIndex) {
			Row change = rows.get(rowIndex);
			return switch (columnIndex) {
				case 0 -> PrivacyDisplayMode.taskName(project, change.task());
				case 1 -> startText(change.oldStart());
				case 2 -> startText(change.projectedStart());
				case 3 -> UsabilityStrings.ccpmDuration(change.delay());
				case 4 -> PrivacyDisplayMode.resourceLabel(project, change.resource());
				default -> "";
			};
		}

		static String startText(long start) {
			return ScheduleDateDisplay.tableDateTime(start);
		}
	}
}
