/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridLayout;
import java.text.MessageFormat;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;

import com.microproject.schedule.ccpm.CriticalChainService.Analysis;
import com.microproject.schedule.ccpm.CriticalChainService.Buffer;
import com.microproject.schedule.ccpm.CriticalChainService.Generation;
import com.microproject.ui.dialog.CriticalChainStatusDialogBox.Surface;
import com.microproject.ui.util.FlatUiSupport;

/** EDT-only status surface. The header consumes the finished analysis, never the live project. */
final class CriticalChainStatusContent extends JPanel {
	private static final long serialVersionUID = 1L;
	private Analysis displayedAnalysis;

	Analysis displayedAnalysis() { return displayedAnalysis; }

	private final Generation generation = new Generation();

	CriticalChainStatusContent() {
		super(new BorderLayout());
		// Also shown outside a dialog, as the network view of a document.
		com.microproject.ui.util.LocaleOrientation.follow(this);
	}

	// A refresh may overtake even the invokeLater that will create the worker.
	long begin(boolean configured) {
		long request = generation.begin();
		message(request, configured ? "ccpm.loading" : "ccpm.noAppliedPlan");
		return request;
	}

	boolean current(long request) {
		return generation.isCurrent(request);
	}

	void cancelPending() {
		displayedAnalysis = null;
		generation.begin();
	}

	void message(long request, String key) {
		if (!current(request)) return;
		displayedAnalysis = null;
		removeAll();
		add(FlatUiSupport.emptyStateLabel(UsabilityStrings.text(key)), BorderLayout.CENTER);
		revalidate();
		repaint();
	}

	void display(long request, Surface surface, Analysis analysis, JComponent chart) {
		if (!current(request)) return;
		JPanel heading = new JPanel(new GridLayout(0, 1, 0, 2));
		heading.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
		boolean network = surface == Surface.NETWORK;
		var buffer = analysis == null ? null : analysis.projectBuffer();
		if (buffer != null) {
			String title = MessageFormat.format(UsabilityStrings.text(network
				? "ccpm.summary.network" : "ccpm.summary.monitor"), analysis.criticalTaskIds().size());
			JLabel titleLine = label(title, title);
			titleLine.setFont(titleLine.getFont().deriveFont(Font.BOLD));
			heading.add(titleLine);
			String value = bufferText(buffer);
			heading.add(label(value, value));
		} else {
			String unavailable = UsabilityStrings.text("ccpm.summary.recorded");
			heading.add(label(unavailable, unavailable));
		}
		String hint = buffer == null ? "ccpm.summary.reopen"
			: network ? "ccpm.summary.explore" : "ccpm.summary.history";
		String help = UsabilityStrings.text(network ? "ccpm.summary.exploreHelp" : "ccpm.summary.historyHelp");
		heading.add(label(UsabilityStrings.text(hint), help));
		heading.getAccessibleContext().setAccessibleName(UsabilityStrings.text("ccpm.summary.title"));
		heading.getAccessibleContext().setAccessibleDescription(help);
		removeAll();
		displayedAnalysis = analysis;
		add(heading, BorderLayout.NORTH);
		add(chart, BorderLayout.CENTER);
		revalidate();
		repaint();
	}

	private static JLabel label(String text, String help) {
		JLabel label = new JLabel(text);
		label.setToolTipText(help);
		label.getAccessibleContext().setAccessibleDescription(help);
		label.setMinimumSize(new Dimension(0, label.getPreferredSize().height));
		return label;
	}

	private static String bufferText(Buffer buffer) {
		if (buffer.plannedMillis() == 0) return UsabilityStrings.text("ccpm.summary.none");
		String planned = UsabilityStrings.ccpmDuration(buffer.plannedMillis());
		if (buffer.consumedMillis() > buffer.plannedMillis())
			return MessageFormat.format(UsabilityStrings.text("ccpm.summary.overrun"),
				UsabilityStrings.ccpmDuration(buffer.consumedMillis() - buffer.plannedMillis()), planned);
		if (buffer.remainingMillis() == 0)
			return MessageFormat.format(UsabilityStrings.text("ccpm.summary.exhausted"), planned);
		return MessageFormat.format(UsabilityStrings.text("ccpm.summary.buffer"),
			UsabilityStrings.ccpmDuration(buffer.remainingMillis()), planned);
	}
}
