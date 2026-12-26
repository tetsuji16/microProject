/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import java.awt.BorderLayout;
import java.awt.GridLayout;

import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.border.EmptyBorder;
import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.CannotUndoException;

import com.microproject.model.task.ProgressLineSettings;
import com.microproject.model.task.Project;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.views.GanttView;

/**
 * Edits the progress lines of the active Gantt chart. The ribbon dialog and the chart popup
 * both end in {@link #apply}, which checks the target, records Undo and repaints.
 */
final class ProgressLineCommands {
	private final GraphicManager manager;

	ProgressLineCommands(GraphicManager manager) {
		this.manager = manager;
	}

	void showDialog() {
		GanttView ganttView = manager.getActiveGanttView();
		DocumentFrame owner = manager.getCurrentFrame();
		Project project = owner == null ? null : owner.getProject();
		if (!isProgressLineTarget(project, ganttView))
			return;
		ProgressLineSettings current = effectiveProgressLineSettings(project, ganttView);
		MenuManager menus = manager.getMenuManager();
		JCheckBox showReference = new JCheckBox(menus.getString("ProgressLines.showCurrent"), current.showCurrentLine());
		JRadioButton statusDate = new JRadioButton(menus.getString("ProgressLines.statusDate"),
			current.referenceDate() == ProgressLineSettings.ReferenceDate.STATUS_DATE);
		JRadioButton currentDate = new JRadioButton(menus.getString("ProgressLines.currentDate"),
			current.referenceDate() == ProgressLineSettings.ReferenceDate.CURRENT_DATE);
		ButtonGroup referenceDates = new ButtonGroup();
		referenceDates.add(statusDate);
		referenceDates.add(currentDate);
		JCheckBox showRecurring = new JCheckBox(menus.getString("ProgressLines.showRecurring"), current.showRecurringLines());
		JSpinner interval = new JSpinner(new SpinnerNumberModel(current.recurringInterval(), 1,
			ProgressLineSettings.MAX_RECURRING_INTERVAL, 1));
		JComboBox<String> unit = new JComboBox<>(new String[] { menus.getString("ProgressLines.day"),
			menus.getString("ProgressLines.week"), menus.getString("ProgressLines.month") });
		unit.setSelectedIndex(current.recurringIntervalUnit().ordinal());
		JPanel panel = new JPanel(new GridLayout(0, 1, 0, 6));
		panel.setBorder(new EmptyBorder(8, 8, 8, 8));
		panel.add(showReference);
		panel.add(statusDate);
		panel.add(currentDate);
		panel.add(showRecurring);
		panel.add(new JLabel(menus.getString("ProgressLines.interval")));
		panel.add(interval);
		panel.add(unit);
		JButton ok = new JButton(UsabilityStrings.text("dialog.ok", "OK"));
		JButton cancel = new JButton(UsabilityStrings.text("dialog.cancel", "Cancel"));
		ok.setName("progress-lines-ok");
		cancel.setName("progress-lines-cancel");
		JPanel content = new JPanel(new BorderLayout(0, 8));
		content.setBorder(new EmptyBorder(8, 8, 8, 8));
		content.add(panel, BorderLayout.CENTER);
		JPanel buttons = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.TRAILING));
		buttons.add(ok);
		buttons.add(cancel);
		content.add(buttons, BorderLayout.SOUTH);
		javax.swing.JOptionPane optionPane = new javax.swing.JOptionPane(content,
			JOptionPane.PLAIN_MESSAGE, JOptionPane.DEFAULT_OPTION);
		JDialog dialog = optionPane.createDialog(manager.getFrame(), menus.getString("RibbonToggleProgressLine.text"));
		PopupDialogSupport.bindEscapeToDispose(dialog);
		dialog.getRootPane().setDefaultButton(ok);
		int[] choice = { JOptionPane.CANCEL_OPTION };
		ok.addActionListener(event -> {
			try {
				interval.commitEdit();
			} catch (java.text.ParseException | IllegalArgumentException invalidInterval) {
				PopupDialogSupport.showMessageDialog(dialog, menus.getString("ProgressLines.invalidInterval"),
					menus.getString("RibbonToggleProgressLine.text"), JOptionPane.ERROR_MESSAGE);
				interval.requestFocusInWindow();
				return;
			}
			choice[0] = JOptionPane.OK_OPTION;
			dialog.setVisible(false);
			dialog.dispose();
		});
		cancel.addActionListener(event -> {
			choice[0] = JOptionPane.CANCEL_OPTION;
			dialog.setVisible(false);
			dialog.dispose();
		});
		dialog.setAlwaysOnTop(true);
		dialog.setVisible(true);
		dialog.setAlwaysOnTop(false);
		if (choice[0] != JOptionPane.OK_OPTION)
			return;
		var updated = new ProgressLineSettings(showReference.isSelected(),
			statusDate.isSelected()
				? ProgressLineSettings.ReferenceDate.STATUS_DATE
				: ProgressLineSettings.ReferenceDate.CURRENT_DATE,
			showRecurring.isSelected(), ((Number) interval.getValue()).intValue(),
			ProgressLineSettings.IntervalUnit.values()[unit.getSelectedIndex()]);
		apply(project, ganttView, updated, true);
	}

	/** The chart popup delegates to the same edit as the ribbon dialog. */
	boolean canChangeVisibility(Gantt chart) {
		return progressLineViewFor(chart) != null;
	}

	boolean setVisibility(Gantt chart, boolean visible) {
		GanttView view = progressLineViewFor(chart);
		if (view == null)
			return false;
		Project project = chart.getProject();
		return apply(project, view,
			effectiveProgressLineSettings(project, view).withVisibility(visible), true);
	}

	private GanttView progressLineViewFor(Gantt chart) {
		DocumentFrame current = manager.getCurrentFrame();
		if (chart == null || current == null || !(current.getActiveTopView() instanceof GanttView view)
				|| view.getGantt() != chart || !isProgressLineTarget(chart.getProject(), view))
			return null;
		return view;
	}

	private boolean isProgressLineTarget(Project project, GanttView view) {
		DocumentFrame current = manager.getCurrentFrame();
		return project != null && !project.isReadOnly() && current != null && current.getProject() == project
			&& view != null && current.getActiveTopView() == view && !view.isTaskSheet()
			&& view.getGantt() != null && view.getGantt().getProject() == project;
	}

	private static ProgressLineSettings effectiveProgressLineSettings(Project project, GanttView view) {
		ProgressLineSettings settings = project.getProgressLineSettings();
		return settings != null ? settings : ProgressLineSettings.defaults().withVisibility(view.isProgressLineEnabled());
	}

	boolean apply(Project project, GanttView ganttView,
		ProgressLineSettings requested, boolean postUndo) {
		if (requested == null || !isProgressLineTarget(project, ganttView))
			return false;
		ProgressLineSettings previous = project.getProgressLineSettings();
		ProgressLineSettings effectivePrevious = effectiveProgressLineSettings(project, ganttView);
		ProgressLineSettings updated = requested.retainingVisibilityFrom(effectivePrevious);
		if (effectivePrevious.equals(updated))
			return false;
		mutateProgressLineSettings(project, updated);
		repaintProgressLines(project, ganttView);
		if (postUndo && project.getUndoController() != null) {
			project.getUndoController().getEditSupport().postEdit(new AbstractUndoableEdit() {
				private static final long serialVersionUID = 1L;
				private void restore(ProgressLineSettings settings) {
					mutateProgressLineSettings(project, settings);
					repaintProgressLines(project, ganttView);
				}
				@Override public void undo() throws CannotUndoException { super.undo(); restore(previous); }
				@Override public void redo() throws CannotRedoException { super.redo(); restore(updated); }
				@Override public String getPresentationName() { return "Progress Lines"; }
			});
		}
		DocumentFrame current = manager.getCurrentFrame();
		if (current != null && current.getProject() == project) {
			current.refreshUndoButtons();
			manager.syncGanttViewRibbonState();
		}
		return true;
	}

	private static void repaintProgressLines(Project project, GanttView view) {
		Gantt chart = view.getGantt();
		if (chart != null && chart.getProject() == project)
			chart.repaint();
	}

	private static void mutateProgressLineSettings(Project project,
		ProgressLineSettings settings) {
		project.runModelMutation(markApplied -> {
			markApplied.run();
			project.setProgressLineSettings(settings);
			project.setDirty(true);
			return true;
		});
	}
}
