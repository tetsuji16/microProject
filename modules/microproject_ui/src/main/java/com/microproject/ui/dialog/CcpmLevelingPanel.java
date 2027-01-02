/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.event.ActionEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.KeyEvent;
import java.text.MessageFormat;
import java.util.List;
import java.util.ResourceBundle;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import javax.swing.AbstractAction;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;

import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceLevelingService;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.schedule.ccpm.CriticalChainPlanEligibility;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.ui.util.LocaleOrientation;
import com.microproject.ui.util.ScheduleDateDisplay;

/**
 * Non-modal comparison of a Critical Chain proposal above the task sheet. Nothing in it changes the document until
 * Apply, which applies the shown proposal once.
 */
public final class CcpmLevelingPanel extends JPanel {
	private static final long serialVersionUID = 1L;
	private static final int VISIBLE_ROWS = 5;

	private final Project project;
	private final BooleanSupplier commitEdits;
	private final Runnable applied;
	private final Consumer<Task> selectTask;
	private final CriticalChainService service = new CriticalChainService();
	private final ResourceLevelingDialogBox.ApplySession session;
	private final ResourceLevelingDialogBox.WrappingRow summary = new ResourceLevelingDialogBox.WrappingRow();
	private final JCheckBox changedOnly = new JCheckBox(text("changedOnly"), true);
	private final JButton settingsButton = button("settings", this::openSettings);
	private final JButton again = button("again", this::preview);
	private final JButton apply = button("apply", this::apply);
	private final JButton cancel = button("cancel", this::cancel);
	private final Rows rows = new Rows();
	private final JTable table = new JTable(rows);
	private final JScrollPane scroll = new JScrollPane(table);
	/** Notices changes made where no listener reaches, without recomputing the analysis. */
	private final javax.swing.Timer watch = new javax.swing.Timer(500, event -> watchRevision());
	private CcpmLevelingComparison comparison;
	private long revision;
	/** Settings and scope chosen with Settings…, kept until a plan is saved. A null scope means all resources. */
	private CriticalChainService.Settings chosenSettings;
	private List<Resource> chosenScope;
	private CriticalChainService.Baseline chosenBaseline;
	/** Asks before a plan with conflicts left is applied; tests replace it. */
	java.util.function.IntPredicate partialConfirmation =
		conflicts -> ResourceLevelingDialogBox.confirmPartial(this, conflicts);

	public CcpmLevelingPanel(Project project, BooleanSupplier commitEdits, Runnable applied, Consumer<Task> selectTask) {
		super(new BorderLayout(0, 2));
		this.project = project;
		this.commitEdits = commitEdits;
		this.applied = applied;
		this.selectTask = selectTask;
		session = new ResourceLevelingDialogBox.ApplySession(project, service);
		setName("ccpm.leveling");
		getAccessibleContext().setAccessibleName(text("title"));
		setBorder(BorderFactory.createTitledBorder(text("title")));
		summary.setName("ccpm.leveling.summary");
		summary.setFocusable(true);
		session.result.setName("ccpm.leveling.result");

		JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEADING, 5, 2));
		changedOnly.setName("ccpm.leveling.changedOnly");
		changedOnly.setMnemonic(text("changedOnly.key").charAt(0));
		changedOnly.addActionListener(event -> showRows());
		controls.add(changedOnly);
		for (JButton button : List.of(settingsButton, again, apply, cancel)) controls.add(button);
		JScrollPane controlScroll = new JScrollPane(controls, JScrollPane.VERTICAL_SCROLLBAR_NEVER,
			JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
		controlScroll.setBorder(null);
		controlScroll.setMinimumSize(new Dimension(0, controls.getPreferredSize().height));

		table.setName("ccpm.leveling.rows");
		table.getAccessibleContext().setAccessibleName(text("title"));
		table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
		table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		table.getTableHeader().setReorderingAllowed(false);
		ResourceLevelingDialogBox.leaveTableWithTab(table);
		int[] widths = { 180, 125, 125, 125, 125, 80, 150, 130, 160, 220 };
		for (int column = 0; column < widths.length; column++)
			table.getColumnModel().getColumn(column).setPreferredWidth(widths[column]);
		table.getSelectionModel().addListSelectionListener(event -> {
			int row = table.getSelectedRow();
			if (!event.getValueIsAdjusting() && row >= 0)
				selectTask.accept(rows.values.get(table.convertRowIndexToModel(row)).task());
		});
		scroll.setPreferredSize(new Dimension(480, table.getRowHeight() * VISIBLE_ROWS
			+ table.getTableHeader().getPreferredSize().height + scroll.getHorizontalScrollBar().getPreferredSize().height + 2));

		JPanel top = new JPanel(new BorderLayout(0, 2));
		top.add(session.result, BorderLayout.NORTH);
		top.add(summary, BorderLayout.CENTER);
		top.add(controlScroll, BorderLayout.SOUTH);
		add(top, BorderLayout.NORTH);
		add(scroll, BorderLayout.CENTER);

		getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "cancel");
		getActionMap().put("cancel", new AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) { cancel(); }
		});
		addHierarchyListener(event -> {
			if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) validateSource();
		});
		LocaleOrientation.follow(this);
		setVisible(false);
	}

	static String text(String key) {
		return ResourceBundle.getBundle("com.microproject.ui.dialog.CcpmLeveling").getString(key);
	}

	private static JButton button(String key, Runnable action) {
		JButton button = new JButton(text(key));
		button.setName("ccpm.leveling." + key);
		button.setMnemonic(text(key + ".key").charAt(0));
		button.addActionListener(event -> action.run());
		return button;
	}

	/** Prepares a new proposal with the chosen or saved settings and shows it. */
	public void preview() {
		if (project.isReadOnly()) return;
		session.result.hideResult();
		setVisible(true);
		showControls(true);
		if (!CriticalChainPlanEligibility.hasTasks(project)) {
			invalidate(UsabilityStrings.text("ccpm.addTaskBeforeApply"));
			return;
		}
		dropOutdatedChoice();
		CriticalChainService.Settings settings;
		List<Resource> scope;
		if (chosenSettings != null) {
			settings = chosenSettings.copy();
			scope = chosenScope == null ? null : chosenScope.stream()
				.filter(project.getResourcePool().getResourceList()::contains).toList();
		} else {
			var saved = service.findSettings(project);
			settings = saved == null ? new CriticalChainService.Settings() : saved.copy();
			var selection = ResourceLevelingDialogBox.ScopeSelection.of(
				List.copyOf(project.getResourcePool().getResourceList()), service.findBaseline(project));
			scope = ResourceLevelingDialogBox.resourceScope(
				java.util.Arrays.stream(selection.selected()).mapToObj(selection.listed()::get).toList());
		}
		settings.setEnabled(true);
		try {
			var analysis = session.preview(scope, settings);
			comparison = CcpmLevelingComparison.of(project, analysis, service.movements(project, session.proposal()));
		} catch (CriticalChainService.DuplicateTaskIdentityException conflict) {
			invalidate(ResourceLevelingDialogBox.duplicateTaskIdentityMessage());
			return;
		} catch (IllegalStateException | IllegalArgumentException unavailable) {
			java.util.logging.Logger.getLogger(CcpmLevelingPanel.class.getName())
				.log(java.util.logging.Level.WARNING, unavailable.getMessage(), unavailable);
			invalidate(UsabilityStrings.text("ccpm.analysisStale"));
			return;
		}
		revision = project.getMutationState().revision();
		apply.setEnabled(true);
		showSummary();
		showRows();
		watch.start();
	}

	private void showSummary() {
		String finish = comparison.finishDelta() == 0L ? text("none") : signed(comparison.finishDelta());
		String message = MessageFormat.format(text("summary"), comparison.changedTasks(), comparison.conflictsBefore(),
			comparison.conflictsAfter(), finish, comparison.analysis().levelingPlan().unresolved().size(),
			UsabilityStrings.ccpmDuration(comparison.analysis().projectBufferMillis()));
		if (comparison.changedTasks() == 0L) message += " " + text("noMove");
		setSummary(message);
	}

	private void setSummary(String message) {
		summary.setText(message);
		summary.getAccessibleContext().setAccessibleName(message);
		revalidate();
	}

	private void showRows() {
		rows.values = comparison == null ? List.of() : comparison.rows().stream()
			.filter(row -> !changedOnly.isSelected() || row.changed() || !row.reasons().isEmpty()).toList();
		rows.fireTableDataChanged();
		scroll.setVisible(!rows.values.isEmpty());
		revalidate();
		repaint();
	}

	/** After Apply only the result and the Close button remain. */
	private void showControls(boolean comparing) {
		summary.setVisible(comparing);
		for (AbstractButton button : List.of(changedOnly, settingsButton, again, apply)) button.setVisible(comparing);
		cancel.setText(text(comparing ? "cancel" : "close"));
		cancel.setMnemonic(text(comparing ? "cancel.key" : "close.key").charAt(0));
	}

	private void invalidate(String message) {
		watch.stop();
		comparison = null;
		apply.setEnabled(false);
		setSummary(message);
		showRows();
	}

	/** Refuses the shown proposal once any of its inputs changed. */
	public void validateSource() {
		if (comparison != null && !service.isCurrent(project, session.proposal()))
			invalidate(text("stale"));
	}

	private void watchRevision() {
		if (comparison != null && (project.isReadOnly() || revision != project.getMutationState().revision()))
			invalidate(text("stale"));
	}

	/** Drops the proposal only; what the user typed in the sheet stays. */
	public void cancel() {
		session.result.hideResult();
		invalidate("");
		setVisible(false);
	}

	private void dropOutdatedChoice() {
		if (chosenSettings != null && chosenBaseline != service.findBaseline(project)) {
			chosenSettings = null;
			chosenScope = null;
		}
	}

	private void openSettings() {
		if (project.isReadOnly() || !commitEdits.getAsBoolean()) return;
		dropOutdatedChoice();
		var window = SwingUtilities.getWindowAncestor(this);
		ResourceLevelingDialogBox.forSettings(window instanceof Frame owner ? owner : null, project, chosenSettings,
			chosenScope, this::useSettings).setVisible(true);
	}

	void useSettings(List<Resource> scope, CriticalChainService.Settings settings) {
		chosenSettings = settings.copy();
		chosenScope = scope == null ? null : List.copyOf(scope);
		chosenBaseline = service.findBaseline(project);
		preview();
	}

	private void apply() {
		if (comparison == null || !commitEdits.getAsBoolean()) return;
		validateSource();
		if (comparison == null) return;
		var plan = comparison.analysis().levelingPlan();
		int conflicts = plan.unresolved().size();
		try {
			if (!session.apply(plan, true, () -> partialConfirmation.test(conflicts))) {
				validateSource();
				return;
			}
		} catch (CriticalChainService.DuplicateTaskIdentityException conflict) {
			invalidate(ResourceLevelingDialogBox.duplicateTaskIdentityMessage());
			return;
		} catch (CriticalChainService.StaleProposalException | ResourceLevelingService.StalePreviewException
				| java.util.concurrent.CancellationException stale) {
			invalidate(text("stale"));
			return;
		} catch (CriticalChainService.ReadOnlyPlanException readOnly) {
			invalidate(UsabilityStrings.text("ccpm.planReadOnly"));
			return;
		}
		invalidate("");
		chosenSettings = null;
		chosenScope = null;
		showControls(false);
		applied.run();
		cancel.requestFocusInWindow();
	}

	private static String signed(long millis) {
		return (millis > 0L ? "+" : millis < 0L ? "−" : "") + UsabilityStrings.ccpmDuration(Math.abs(millis));
	}

	private final class Rows extends AbstractTableModel {
		private static final long serialVersionUID = 1L;
		private List<CcpmLevelingComparison.Row> values = List.of();
		private final String[] headers = text("headers").split("[|]");
		@Override public int getColumnCount() { return headers.length; }
		@Override public int getRowCount() { return values.size(); }
		@Override public String getColumnName(int column) { return headers[column]; }

		@Override public Object getValueAt(int index, int column) {
			var row = values.get(index);
			return switch (column) {
				case 0 -> taskLabel(row.task());
				case 1 -> ScheduleDateDisplay.tableDateTime(row.start());
				case 2 -> ScheduleDateDisplay.tableDateTime(row.finish());
				case 3 -> ScheduleDateDisplay.tableDateTime(row.proposedStart());
				case 4 -> ScheduleDateDisplay.tableDateTime(row.proposedFinish());
				case 5 -> row.delay() == 0L ? "" : signed(row.delay());
				case 6 -> !row.changed() ? "" : text(row.delay() < 0L ? "earlier" : row.direct() ? "direct" : "follow");
				case 7 -> java.util.stream.Stream.concat(
						row.resources().stream().map(name -> PrivacyDisplayMode.resourceLabel(project, name)),
						row.blockedResources().stream().map(resource -> PrivacyDisplayMode.resourceName(project, resource)))
					.distinct().collect(Collectors.joining(", "));
				case 8 -> row.movedPredecessors().stream().map(this::taskLabel).collect(Collectors.joining(", "));
				case 9 -> java.util.stream.Stream.concat(java.util.stream.Stream.of(row.constraint()).filter(value -> !value.isEmpty()),
						row.reasons().stream().map(UsabilityStrings::conflictReason))
					.collect(Collectors.joining(" / "));
				default -> throw new IndexOutOfBoundsException(column);
			};
		}

		private String taskLabel(Task task) {
			return task.getId() + " " + PrivacyDisplayMode.taskName(project, task);
		}
	}
}
