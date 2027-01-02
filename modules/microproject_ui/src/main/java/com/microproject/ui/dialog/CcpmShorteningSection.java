/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import java.awt.FlowLayout;
import java.text.NumberFormat;
import java.text.ParsePosition;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import com.microproject.model.task.Task;
import com.microproject.util.FullWidthInput;

/**
 * The optional, closed by default choices for shortening durations. It only holds what the user typed; the document
 * is not touched. A closed section always means "keep every duration".
 */
final class CcpmShorteningSection {
	enum Mode { KEEP, UNIFORM, PER_TASK }

	private static final String DEFAULT_SHARE = "50";

	final JToggleButton toggle = new JToggleButton(CcpmLevelingPanel.text("shorten"));
	final JScrollPane row;
	final JComboBox<Mode> mode = new JComboBox<>(Mode.values());
	final JTextField uniform = new JTextField(4);
	final JTextField share = new JTextField(DEFAULT_SHARE, 4);
	/** Typed proposed durations and excluded tasks, kept while the proposal is recalculated. */
	final Map<Task, String> typed = new LinkedHashMap<>();
	final Set<Task> excluded = Collections.newSetFromMap(new IdentityHashMap<>());
	private final JLabel uniformLabel = new JLabel(CcpmLevelingPanel.text("shorten.uniform"));
	/** Typing only marks the proposal outdated; it is recalculated when the typing pauses or on Enter. */
	private final Timer debounce;
	private boolean resetting;

	CcpmShorteningSection(Runnable pending, Runnable changed) {
		debounce = new Timer(600, event -> flush(changed));
		debounce.setRepeats(false);
		toggle.setName("ccpm.leveling.shorten");
		toggle.setMnemonic(CcpmLevelingPanel.text("shorten.key").charAt(0));
		mode.setName("ccpm.leveling.shorten.mode");
		mode.setRenderer(new DefaultListCellRenderer() {
			private static final long serialVersionUID = 1L;
			@Override public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
					boolean selected, boolean focused) {
				String text = value instanceof Mode choice
					? CcpmLevelingPanel.text("shorten.mode." + choice.name()) : "";
				return super.getListCellRendererComponent(list, text, index, selected, focused);
			}
		});
		uniform.setName("ccpm.leveling.shorten.uniform");
		share.setName("ccpm.leveling.shorten.share");

		JPanel fields = new JPanel(new FlowLayout(FlowLayout.LEADING, 5, 2));
		JLabel modeLabel = new JLabel(CcpmLevelingPanel.text("shorten.mode"));
		modeLabel.setLabelFor(mode);
		modeLabel.setDisplayedMnemonic(CcpmLevelingPanel.text("shorten.mode.key").charAt(0));
		uniformLabel.setLabelFor(uniform);
		JLabel shareLabel = new JLabel(CcpmLevelingPanel.text("shorten.share"));
		shareLabel.setLabelFor(share);
		uniform.getAccessibleContext().setAccessibleName(uniformLabel.getText());
		share.getAccessibleContext().setAccessibleName(shareLabel.getText());
		mode.getAccessibleContext().setAccessibleName(modeLabel.getText());
		for (java.awt.Component component : new java.awt.Component[] { modeLabel, mode, uniformLabel, uniform,
				shareLabel, share }) fields.add(component);
		row = com.microproject.ui.util.ToolbarRow.wrap(fields);

		toggle.addActionListener(event -> {
			row.setVisible(toggle.isSelected());
			if (!toggle.isSelected() && mode.getSelectedItem() != Mode.KEEP) mode.setSelectedItem(Mode.KEEP);
			row.getParent().revalidate();
		});
		mode.addActionListener(event -> {
			showFields();
			if (!resetting) changed.run();
		});
		DocumentListener typing = new DocumentListener() {
			@Override public void insertUpdate(DocumentEvent event) { edited(); }
			@Override public void removeUpdate(DocumentEvent event) { edited(); }
			@Override public void changedUpdate(DocumentEvent event) { edited(); }
			private void edited() {
				if (resetting) return;
				pending.run();
				debounce.restart();
			}
		};
		for (JTextField field : List.of(uniform, share)) {
			field.getDocument().addDocumentListener(typing);
			field.addActionListener(event -> flush(changed));
		}
		row.setVisible(false);
		showFields();
	}

	private void flush(Runnable changed) {
		debounce.stop();
		changed.run();
	}

	private void showFields() {
		boolean all = mode() == Mode.UNIFORM;
		uniformLabel.setVisible(all);
		uniform.setVisible(all);
		share.setEnabled(mode() != Mode.KEEP);
		row.revalidate();
	}

	Mode mode() {
		return (Mode) mode.getSelectedItem();
	}

	boolean shortening() {
		return mode() != Mode.KEEP;
	}

	/** Stops a recalculation that is still waiting for the typing to pause. */
	void stopWaiting() {
		debounce.stop();
	}

	/** Back to keeping every duration, so that a later comparison never shortens again by itself. */
	void reset() {
		debounce.stop();
		resetting = true;
		try {
			typed.clear();
			excluded.clear();
			uniform.setText("");
			share.setText(DEFAULT_SHARE);
			mode.setSelectedItem(Mode.KEEP);
			toggle.setSelected(false);
			row.setVisible(false);
		} finally {
			resetting = false;
		}
	}

	/** The share of the extracted time that goes into the buffer, or null when the text is not 0 to 100. */
	Double shareFraction() {
		Double percent = percent(share.getText());
		return percent == null || percent < 0D || percent > 100D ? null : percent / 100D;
	}

	/** The uniform shortening, 0 while nothing is typed, or null when it is not 0 to under 100. */
	Double uniformFraction() {
		if (uniform.getText().isBlank()) return 0D;
		Double percent = percent(uniform.getText());
		return percent == null || percent < 0D || percent >= 100D ? null : percent / 100D;
	}

	private static Double percent(String typed) {
		String text = FullWidthInput.normalize(typed).strip();
		if (text.endsWith("%")) text = text.substring(0, text.length() - 1).strip();
		ParsePosition position = new ParsePosition(0);
		var format = NumberFormat.getNumberInstance(java.util.Locale.getDefault(java.util.Locale.Category.FORMAT));
		// With grouping, the other locale's decimal point would pass as a thousands separator: "7.5" as 75.
		format.setGroupingUsed(false);
		Number value = format.parse(text, position);
		return value == null || text.isEmpty() || position.getIndex() != text.length() ? null : value.doubleValue();
	}

	/** Tasks that are no longer in the document take their choices with them. */
	void retain(List<Task> tasks) {
		var present = Collections.newSetFromMap(new IdentityHashMap<Task, Boolean>());
		present.addAll(tasks);
		typed.keySet().removeIf(task -> !present.contains(task));
		new ArrayList<>(excluded).stream().filter(task -> !present.contains(task)).forEach(excluded::remove);
	}
}
