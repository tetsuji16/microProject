/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.myday;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Frame;

import javax.swing.JButton;
import javax.swing.JPanel;

import com.microproject.i18n.Messages;
import com.microproject.model.task.Project;
import com.microproject.ui.util.FlatLafDialog;

/** The View tab My Day window of one project; the panel inside owns all edits. */
public final class MyDayDialog extends FlatLafDialog {
	private static final long serialVersionUID = 1L;

	private final MyDay myDay;

	private MyDayDialog(Frame owner, Project project, MyDay.Host host) {
		super(owner, Messages.getString("MyDay.title"), true);
		myDay = new MyDay(project, host);
		setName("MyDayDialog");
		JPanel content = new JPanel(new BorderLayout());
		content.add(myDay, BorderLayout.CENTER);
		JButton close = new JButton(Messages.getString("MyDay.close"));
		close.setName("myDayClose");
		close.addActionListener(e -> dispose());
		JPanel south = new JPanel(new FlowLayout(FlowLayout.RIGHT));
		south.add(close);
		content.add(south, BorderLayout.SOUTH);
		setContentPane(content);
		getRootPane().setDefaultButton(close);
		pack();
		setLocationRelativeTo(owner);
	}

	/** Shows My Day of the project and returns after the window closes. */
	public static void show(Frame owner, Project project, MyDay.Host host) {
		if (owner == null || project == null) return;
		MyDayDialog[] ref = new MyDayDialog[1];
		MyDay.Host closingHost = taskId -> {
			if (ref[0] != null) ref[0].dispose();
			if (host != null) host.openTask(taskId);
		};
		ref[0] = new MyDayDialog(owner, project, closingHost);
		ref[0].setVisible(true);
	}

	/** The My Day panel, for tests. */
	public MyDay getMyDay() {
		return myDay;
	}
}
