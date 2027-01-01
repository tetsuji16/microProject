/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.taskboard;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.util.List;

import javax.swing.JButton;
import javax.swing.JPanel;

import com.microproject.i18n.Messages;
import com.microproject.model.task.Project;
import com.microproject.ui.util.FlatLafDialog;
import com.microproject.ui.util.PopupDialogSupport;

/** The View tab task board window of one project; the board inside owns all edits. */
public final class TaskBoardDialog extends FlatLafDialog {
	private static final long serialVersionUID = 1L;

	private final TaskBoard board;

	private TaskBoardDialog(Frame owner, Project project, TaskBoard.Host host) {
		super(owner, Messages.getString("TaskBoard.title"), true);
		board = new TaskBoard(project, host);
		setName("TaskBoardDialog");
		JPanel content = new JPanel(new BorderLayout());
		content.add(board, BorderLayout.CENTER);
		JButton close = new JButton(Messages.getString("TaskBoard.close"));
		close.setName("taskBoardClose");
		close.addActionListener(e -> dispose());
		JPanel south = new JPanel(new FlowLayout(FlowLayout.RIGHT));
		JButton history = new JButton(Messages.getString("TaskHistory.title"));
		history.setEnabled(!com.microproject.ui.privacy.PrivacyDisplayMode.isMasked(project));
		history.addActionListener(e -> {
			if (com.microproject.ui.privacy.PrivacyDisplayMode.isMasked(project)) return;
			javax.swing.JOptionPane.showMessageDialog(this,
				new TaskHistoryPanel(project, board::apply), Messages.getString("TaskHistory.title"),
				javax.swing.JOptionPane.PLAIN_MESSAGE);
		});
		south.add(history);
		south.add(close);
		content.add(south, BorderLayout.SOUTH);
		setContentPane(content);
		getRootPane().setDefaultButton(close);
		PopupDialogSupport.bindEscapeToDispose(this);
		pack();
		setLocationRelativeTo(owner);
	}

	/** Shows the task board of the project and returns after the window closes. */
	public static void show(Frame owner, Project project, TaskBoard.Host host) {
		if (owner == null || project == null) return;
		TaskBoardDialog[] ref = new TaskBoardDialog[1];
		TaskBoard.Host closingHost = new TaskBoard.Host() {
			@Override public void openTask(long taskId) {
				revealTask(taskId);
			}

			@Override public boolean revealTask(long taskId) {
				boolean shown = host == null || host.revealTask(taskId);
				if (shown && ref[0] != null) ref[0].dispose();
				return shown;
			}

			@Override public List<Long> selectedTaskIds() {
				return host == null ? List.of() : host.selectedTaskIds();
			}
		};
		ref[0] = new TaskBoardDialog(owner, project, closingHost);
		ref[0].setVisible(true);
	}

	/** The board panel, for tests. */
	public TaskBoard getBoard() {
		return board;
	}
}
