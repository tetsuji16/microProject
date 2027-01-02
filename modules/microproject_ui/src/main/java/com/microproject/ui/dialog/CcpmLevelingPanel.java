/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.event.HierarchyEvent;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;

import com.microproject.datatype.TimeUnit;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceLevelingService;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.schedule.ccpm.CriticalChainPlanEligibility;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.ui.util.LocaleOrientation;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.ui.util.ScheduleDateDisplay;

/**
 * Non-modal comparison of a Critical Chain proposal above the task sheet. Nothing in it changes the document until
 * Apply, which applies the shown proposal once. Keeping every duration compares the leveling alone; a chosen
 * shortening compares the durations, the leveling and the new buffer together.
 */
public final class CcpmLevelingPanel extends JPanel {
	private static final long serialVersionUID = 1L;
	private static final int VISIBLE_ROWS = 5;
	private static final int CELL_ROOM = 8;
	private static final int MAXIMUM_WIDTH = 320;
	private static final int[] WIDTHS = { 180, 125, 125, 125, 125, 80, 150, 130, 160, 220 };
	private static final int[] SHORTENING_WIDTHS = { 180, 100, 120, 90, 80, 150, 125, 125, 125, 125 };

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
	private final ShorteningRows shorteningRows = new ShorteningRows();
	private final CcpmShorteningSection shortening = new CcpmShorteningSection(this::awaitTyping, this::recalculate);
	private final JTable table = new JTable(rows);
	private final JScrollPane scroll = new JScrollPane(table);
	/** Notices changes made where no listener reaches, without recomputing the analysis. */
	private final javax.swing.Timer watch = new javax.swing.Timer(500, event -> watchRevision());
	private CcpmLevelingComparison comparison;
	private CcpmShorteningTrial trial;
	private boolean reselecting;
	/** The proposal on screen when Apply was pressed, while the button is held. */
	private Object shownAtPress;
	private long revision;
	/** Settings and scope chosen with Settings…, kept until a plan is saved. A null scope means all resources. */
	private CriticalChainService.Settings chosenSettings;
	private List<Resource> chosenScope;
	private CriticalChainService.Baseline chosenBaseline;
	/** Asks before a plan with conflicts left is applied; tests replace it. */
	java.util.function.IntPredicate partialConfirmation =
		conflicts -> ResourceLevelingDialogBox.confirmPartial(this, conflicts);
	/** Asks before durations are shortened; tests replace it. */
	java.util.function.Predicate<String> shorteningConfirmation = message -> PopupDialogSupport.showConfirmDialog(this,
		message, text("title"), JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION;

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
		controls.add(shortening.toggle);
		for (JButton button : List.of(settingsButton, again, apply, cancel)) controls.add(button);
		JScrollPane controlScroll = oneRow(controls);

		table.setName("ccpm.leveling.rows");
		table.getAccessibleContext().setAccessibleName(text("title"));
		table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
		table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		table.getTableHeader().setReorderingAllowed(false);
		ResourceLevelingDialogBox.leaveTableWithTab(table);
		table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
		fitColumns(WIDTHS, true);
		table.getSelectionModel().addListSelectionListener(event -> {
			int row = table.getSelectedRow();
			if (!event.getValueIsAdjusting() && !reselecting && row >= 0)
				selectTask.accept(taskAt(table.convertRowIndexToModel(row)));
		});
		scroll.setPreferredSize(new Dimension(480, table.getRowHeight() * VISIBLE_ROWS
			+ table.getTableHeader().getPreferredSize().height + scroll.getHorizontalScrollBar().getPreferredSize().height + 2));

		JPanel top = new JPanel(new BorderLayout(0, 2));
		top.add(session.result, BorderLayout.NORTH);
		top.add(summary, BorderLayout.CENTER);
		JPanel choices = new JPanel(new BorderLayout(0, 2));
		choices.add(controlScroll, BorderLayout.NORTH);
		choices.add(shortening.row, BorderLayout.SOUTH);
		top.add(choices, BorderLayout.SOUTH);
		add(top, BorderLayout.NORTH);
		add(scroll, BorderLayout.CENTER);

		PopupDialogSupport.bindEscapeWithin(this, this::cancel);
		addHierarchyListener(event -> {
			if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) validateSource();
		});
		apply.getModel().addChangeListener(event -> {
			if (!apply.getModel().isPressed()) shownAtPress = null;
			else if (shownAtPress == null) shownAtPress = proposalShown();
		});
		LocaleOrientation.follow(this);
		setVisible(false);
	}

	/** A row of controls that scrolls sideways when it does not fit, with room for the scroll bar below it. */
	static JScrollPane oneRow(JPanel controls) {
		JScrollPane row = new JScrollPane(controls, JScrollPane.VERTICAL_SCROLLBAR_NEVER,
				JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED) {
			private static final long serialVersionUID = 1L;
			@Override public Dimension getPreferredSize() {
				Dimension size = super.getPreferredSize();
				int width = getParent() == null ? 0 : getParent().getWidth();
				if (width > 0 && width < controls.getPreferredSize().width)
					size.height += getHorizontalScrollBar().getPreferredSize().height;
				return size;
			}
			@Override public Dimension getMinimumSize() {
				return new Dimension(0, getPreferredSize().height);
			}
		};
		row.setBorder(null);
		return row;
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
		recalculate();
	}

	private void recalculate() {
		shortening.stopWaiting();
		if (project.isReadOnly()) {
			invalidate(UsabilityStrings.text("ccpm.planReadOnly"));
			return;
		}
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
			if (shortening.shortening()) {
				trial = CcpmShorteningTrial.of(project, service, scope, settings, shortening);
				comparison = null;
			} else {
				session.preview(scope, settings);
				var outcome = service.movements(project, session.proposal());
				comparison = CcpmLevelingComparison.of(project, outcome.applied(), outcome.movements());
				trial = null;
			}
		} catch (CriticalChainService.DuplicateTaskIdentityException conflict) {
			invalidate(ResourceLevelingDialogBox.duplicateTaskIdentityMessage());
			return;
		} catch (IllegalStateException | IllegalArgumentException unavailable) {
			java.util.logging.Logger.getLogger(CcpmLevelingPanel.class.getName())
				.log(java.util.logging.Level.WARNING, unavailable.getMessage(), unavailable);
			invalidate(unavailable instanceof IllegalArgumentException && shortening.shortening()
				? text("shorten.unsupported") : UsabilityStrings.text("ccpm.analysisStale"));
			return;
		}
		revision = project.getMutationState().revision();
		if (trial != null) {
			apply.setEnabled(trial.invalid() == null && trial.shortenedTasks() > 0L);
			showShorteningSummary();
		} else {
			apply.setEnabled(true);
			showSummary();
		}
		showRows();
		watch.start();
	}

	/** What is typed is not in the shown proposal yet, so it cannot be applied. */
	private void awaitTyping() {
		if (shortening.shortening()) apply.setEnabled(false);
	}

	private void showSummary() {
		String finish = comparison.finishDelta() == 0L ? text("none") : signed(comparison.finishDelta());
		String message = MessageFormat.format(text("summary"), comparison.changedTasks(), comparison.conflictsBefore(),
			comparison.conflictsAfter(), finish, comparison.analysis().levelingPlan().unresolved().size(),
			UsabilityStrings.ccpmDuration(comparison.analysis().projectBufferMillis()));
		if (comparison.changedTasks() == 0L) message += " " + text("noMove");
		setSummary(message);
	}

	private void showShorteningSummary() {
		if (trial.invalid() != null) {
			setSummary(trial.invalid());
			return;
		}
		var proposal = trial.proposal();
		WorkCalendar calendar = project.getEffectiveWorkCalendar();
		long start = project.getStart();
		long proposedSpan = CcpmLevelingComparison.working(calendar, start, proposal.proposedFinish());
		long buffer = proposal.durations().projectBufferMillis();
		String message = MessageFormat.format(text("shorten.summary"), trial.shortenedTasks(),
			days(CcpmLevelingComparison.working(calendar, start, proposal.finish())), days(proposedSpan),
			days(proposal.durations().safetyExtractedMillis()), days(buffer), days(proposedSpan + buffer),
			proposal.conflictsBefore(), proposal.conflictsAfter());
		var baseline = service.findBaseline(project);
		if (baseline != null) {
			// The promised date is the fixed finish plus its buffer. Without a shortening that buffer stays.
			long promised = calendar.add(baseline.projectFinishMillis(), baseline.projectBufferMillis(), true);
			long proposed = calendar.add(proposal.proposedFinish(),
				trial.shortenedTasks() == 0L ? baseline.projectBufferMillis() : buffer, true);
			long difference = CcpmLevelingComparison.working(calendar, promised, proposed);
			message += " " + MessageFormat.format(text("shorten.due"), ScheduleDateDisplay.tableDateTime(promised),
				difference == 0L ? text("none") : (difference > 0L ? "+" : "−") + days(Math.abs(difference)));
		}
		if (trial.shortenedTasks() == 0L) message = text("shorten.nothing") + " " + message;
		setSummary(message);
	}

	private String days(long millis) {
		return CcpmShorteningTrial.format(project, millis, TimeUnit.DAYS);
	}

	private void setSummary(String message) {
		summary.setText(message);
		summary.getAccessibleContext().setAccessibleName(message);
		revalidate();
	}

	private void showRows() {
		int selected = table.getSelectedRow();
		Task kept = selected < 0 ? null : taskAt(table.convertRowIndexToModel(selected));
		int column = table.getColumnModel().getSelectionModel().getLeadSelectionIndex();
		reselecting = true;
		try {
			if (table.isEditing()) table.getCellEditor().cancelCellEditing();
			boolean shortened = trial != null;
			AbstractTableModel model = shortened ? shorteningRows : rows;
			boolean swapped = table.getModel() != model;
			if (swapped) table.setModel(model);
			rows.values = comparison == null ? List.of() : comparison.rows().stream()
				.filter(row -> !changedOnly.isSelected() || row.changed() || !row.reasons().isEmpty()).toList();
			// A task whose duration can be chosen stays listed, whether or not it changes yet.
			shorteningRows.values = trial == null ? List.of() : trial.rows().stream()
				.filter(row -> !changedOnly.isSelected() || row.editable() || row.movement().moved()).toList();
			model.fireTableDataChanged();
			fitColumns(shortened ? SHORTENING_WIDTHS : WIDTHS, swapped);
			for (int row = 0; kept != null && row < table.getRowCount(); row++)
				if (taskAt(table.convertRowIndexToModel(row)) == kept) {
					table.changeSelection(row, Math.max(0, column), false, false);
					break;
				}
		} finally {
			reselecting = false;
		}
		scroll.setVisible(table.getRowCount() > 0);
		revalidate();
		repaint();
	}

	private Task taskAt(int row) {
		return table.getModel() == shorteningRows ? shorteningRows.values.get(row).task() : rows.values.get(row).task();
	}

	/** Widens a column that would cut off its header or a value, as longer languages and larger text need. */
	private void fitColumns(int[] widths, boolean reset) {
		var headers = table.getTableHeader().getDefaultRenderer();
		for (int column = 0; column < widths.length; column++) {
			var current = table.getColumnModel().getColumn(column);
			int width = Math.max(reset ? widths[column] : current.getPreferredWidth(), headers
				.getTableCellRendererComponent(table, current.getHeaderValue(), false, false, -1, column)
				.getPreferredSize().width + CELL_ROOM);
			for (int row = 0; row < table.getRowCount(); row++)
				width = Math.max(width, Math.min(MAXIMUM_WIDTH,
					table.prepareRenderer(table.getCellRenderer(row, column), row, column).getPreferredSize().width + CELL_ROOM));
			current.setPreferredWidth(width);
		}
	}

	/** After Apply only the result and the Close button remain. */
	private void showControls(boolean comparing) {
		summary.setVisible(comparing);
		for (AbstractButton button : List.of(changedOnly, shortening.toggle, settingsButton, again, apply))
			button.setVisible(comparing);
		shortening.row.setVisible(comparing && shortening.toggle.isSelected());
		cancel.setText(text(comparing ? "cancel" : "close"));
		cancel.setMnemonic(text(comparing ? "cancel.key" : "close.key").charAt(0));
	}

	private void invalidate(String message) {
		watch.stop();
		comparison = null;
		trial = null;
		apply.setEnabled(false);
		setSummary(message);
		showRows();
	}

	/** Refuses the shown proposal once any of its inputs changed. */
	public void validateSource() {
		if (comparison != null && !service.isCurrent(project, session.proposal())
				|| trial != null && !service.isCurrent(project, trial.proposal()))
			invalidate(text("stale"));
	}

	private void watchRevision() {
		if ((comparison != null || trial != null) && (project.isReadOnly() || revision != project.getMutationState().revision()))
			invalidate(text("stale"));
	}

	/** Drops the proposal only; what the user typed in the sheet stays. */
	public void cancel() {
		session.result.hideResult();
		shortening.reset();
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

	private Object proposalShown() {
		return trial != null ? trial : comparison;
	}

	private void apply() {
		// Pressing Apply takes the focus from an edited cell, which commits and recalculates before the click ends.
		if (shownAtPress != null && shownAtPress != proposalShown()) return;
		// A value still being edited becomes part of the proposal first, and is shown before anything is applied.
		if (table.isEditing()) {
			table.getCellEditor().stopCellEditing();
			return;
		}
		if (comparison == null && trial == null || !commitEdits.getAsBoolean()) return;
		validateSource();
		if (trial != null) applyShortening();
		else if (comparison != null) applyLeveling();
	}

	private void applyLeveling() {
		var shown = comparison;
		var plan = shown.analysis().levelingPlan();
		int conflicts = plan.unresolved().size();
		boolean[] declined = new boolean[1];
		if (!committed(() -> declined[0] = !session.apply(plan, true, () -> partialConfirmation.test(conflicts)))) return;
		if (declined[0]) {
			validateSource();
			return;
		}
		long direct = shown.rows().stream().filter(CcpmLevelingComparison.Row::direct).count();
		finish(MessageFormat.format(text("applied"), shown.changedTasks(), direct), plan,
			service.findBaseline(project).projectBufferMillis(), UsabilityStrings::ccpmDuration);
	}

	private void applyShortening() {
		var shown = trial;
		if (shown.invalid() != null || shown.shortenedTasks() == 0L) return;
		var proposal = shown.proposal();
		String question = MessageFormat.format(text("shorten.confirm"), shown.shortenedTasks(), days(shown.takenOut()),
			days(proposal.durations().projectBufferMillis()));
		if (!shorteningConfirmation.test(question)
				|| proposal.conflictsAfter() > 0 && !partialConfirmation.test(proposal.conflictsAfter())) {
			validateSource();
			return;
		}
		long changed = shown.rows().stream().filter(row -> row.takenOut() > 0L || row.movement().moved()).count();
		CriticalChainService.Analysis[] applied = new CriticalChainService.Analysis[1];
		if (!committed(() -> applied[0] = session.applyCompression(proposal))) return;
		finish(MessageFormat.format(text("shorten.applied"), shown.shortenedTasks(), days(shown.takenOut()), changed),
			applied[0].levelingPlan(), service.findBaseline(project).projectBufferMillis(), this::days);
	}

	/** Runs an apply, which changes everything or nothing. Returns false after saying why nothing changed. */
	private boolean committed(Runnable operation) {
		try {
			operation.run();
			return true;
		} catch (CriticalChainService.DuplicateTaskIdentityException conflict) {
			invalidate(ResourceLevelingDialogBox.duplicateTaskIdentityMessage());
		} catch (CriticalChainService.StaleProposalException | ResourceLevelingService.StalePreviewException
				| java.util.concurrent.CancellationException stale) {
			invalidate(text("stale"));
		} catch (CriticalChainService.ReadOnlyPlanException readOnly) {
			invalidate(UsabilityStrings.text("ccpm.planReadOnly"));
		} catch (RuntimeException failure) {
			java.util.logging.Logger.getLogger(CcpmLevelingPanel.class.getName())
				.log(java.util.logging.Level.WARNING, failure.getMessage(), failure);
			invalidate(text("failed"));
		}
		return false;
	}

	private void finish(String changes, ResourceLevelingService.Plan plan, long bufferMillis,
			java.util.function.LongFunction<String> duration) {
		List<String> sentences = new ArrayList<>(List.of(changes));
		int splits = plan.splits().size() + plan.assignmentSplits().size();
		if (splits > 0) sentences.add(MessageFormat.format(text("applied.splits"), splits));
		if (!plan.unresolved().isEmpty())
			sentences.add(MessageFormat.format(UsabilityStrings.text("leveling.applied.unresolved"), plan.unresolved().size()));
		sentences.add(UsabilityStrings.text("ccpm.applied.baseline"));
		if (bufferMillis > 0L)
			sentences.add(MessageFormat.format(UsabilityStrings.text("ccpm.applied.buffer"), duration.apply(bufferMillis)));
		session.result.showResult(String.join(" ", sentences));
		shortening.reset();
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
			return CcpmLevelingPanel.taskLabel(project, task);
		}
	}

	private static String taskLabel(Project project, Task task) {
		return task.getId() + " " + PrivacyDisplayMode.taskName(project, task);
	}

	private final class ShorteningRows extends AbstractTableModel {
		private static final long serialVersionUID = 1L;
		private static final int PROPOSED = 2;
		private static final int EXCLUDE = 4;
		private List<CcpmShorteningTrial.Row> values = List.of();
		private final String[] headers = text("shorten.headers").split("[|]");
		@Override public int getColumnCount() { return headers.length; }
		@Override public int getRowCount() { return values.size(); }
		@Override public String getColumnName(int column) { return headers[column]; }
		@Override public Class<?> getColumnClass(int column) { return column == EXCLUDE ? Boolean.class : String.class; }

		@Override public boolean isCellEditable(int index, int column) {
			var row = values.get(index);
			if (!row.editable()) return false;
			return column == EXCLUDE || column == PROPOSED && shortening.mode() == CcpmShorteningSection.Mode.PER_TASK
				&& !shortening.excluded.contains(row.task());
		}

		@Override public Object getValueAt(int index, int column) {
			var row = values.get(index);
			int unit = row.task() instanceof NormalTask normal ? normal.getDurationDisplayUnit() : TimeUnit.NONE;
			boolean excluded = shortening.excluded.contains(row.task());
			return switch (column) {
				case 0 -> taskLabel(project, row.task());
				case 1 -> CcpmShorteningTrial.format(project, row.original(), unit);
				case PROPOSED -> isCellEditable(index, column) && shortening.typed.containsKey(row.task())
						&& row.takenOut() == 0L ? shortening.typed.get(row.task())
						: CcpmShorteningTrial.format(project, row.proposed(), unit);
				case 3 -> row.takenOut() == 0L ? "" : CcpmShorteningTrial.format(project, row.takenOut(), unit);
				case EXCLUDE -> excluded;
				case 5 -> !row.editable() ? text("shorten.reason." + row.reason().name())
						: excluded ? text("shorten.reason.EXCLUDED") : "";
				case 6 -> ScheduleDateDisplay.tableDateTime(row.movement().start());
				case 7 -> ScheduleDateDisplay.tableDateTime(row.movement().finish());
				case 8 -> ScheduleDateDisplay.tableDateTime(row.movement().proposedStart());
				case 9 -> ScheduleDateDisplay.tableDateTime(row.movement().proposedFinish());
				default -> throw new IndexOutOfBoundsException(column);
			};
		}

		@Override public void setValueAt(Object value, int index, int column) {
			Task task = values.get(index).task();
			if (column == EXCLUDE) {
				if (Boolean.TRUE.equals(value) == shortening.excluded.contains(task)) return;
				if (Boolean.TRUE.equals(value)) shortening.excluded.add(task);
				else shortening.excluded.remove(task);
			} else {
				String typed = value == null ? "" : value.toString().strip();
				if (typed.equals(getValueAt(index, column))) return;
				if (typed.isEmpty()) shortening.typed.remove(task);
				else shortening.typed.put(task, typed);
			}
			recalculate();
		}
	}
}
