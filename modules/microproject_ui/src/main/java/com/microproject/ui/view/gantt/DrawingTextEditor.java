/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.gantt;

import java.awt.Color;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.util.function.Consumer;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.undo.UndoManager;

import com.microproject.ui.util.TextEntryShortcuts;

/** Types the text of a Gantt text box in place. It looks like the box that {@link GanttDrawingLayer} paints afterwards. */
final class DrawingTextEditor extends JTextArea {
	private static final long serialVersionUID = 1L;
	private static final int BORDER = 1;
	private static final int INSET = 1;
	private static final int MINIMUM_WIDTH = 40;

	private final Gantt chart;
	private final Rectangle box;
	private final Consumer<String> completion;

	DrawingTextEditor(Gantt chart, Rectangle box, int lineColor, int fillColor, Consumer<String> completion) {
		this.chart = chart;
		this.box = new Rectangle(box);
		this.completion = completion;
		setName("ganttDrawingText");
		setFont(chart.getFont());
		Color line = new Color(lineColor, true);
		setBackground(new Color(fillColor, true));
		setForeground(line);
		setCaretColor(line);
		setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(line, BORDER),
			BorderFactory.createEmptyBorder(INSET, INSET, INSET, INSET)));
		bind("ESCAPE", chart::cancelDrawingText);
		bind("TAB", chart::finishDrawingText);
		TextEntryShortcuts.keepTaskCommandKeys(this);
		var save = KeyStroke.getKeyStroke(KeyEvent.VK_S, TextEntryShortcuts.menuShortcutMask());
		getInputMap().put(save, "save");
		getActionMap().put("save", new AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) { saveWithTypedText(save); }
		});
		// Undo while typing belongs to the text; without this the shortcut would undo the project's last edit.
		var typed = new UndoManager();
		getDocument().addUndoableEditListener(typed);
		bind("ctrl Z", () -> { if (typed.canUndo()) typed.undo(); });
		bind("ctrl Y", () -> { if (typed.canRedo()) typed.redo(); });
		getDocument().addDocumentListener(new DocumentListener() {
			@Override public void insertUpdate(DocumentEvent event) { fitText(); }
			@Override public void removeUpdate(DocumentEvent event) { fitText(); }
			@Override public void changedUpdate(DocumentEvent event) { fitText(); }
		});
		addFocusListener(new FocusAdapter() {
			@Override public void focusLost(FocusEvent event) {
				// Switching to another window and back is temporary and keeps the text open.
				if (!event.isTemporary()) chart.finishDrawingText();
			}
		});
	}

	Consumer<String> completion() { return completion; }

	/**
	 * The window's Save must find the typed text in the project, and is disabled while the project has no other
	 * change. So the text is committed first and the window's own command for the key runs afterwards.
	 */
	private void saveWithTypedText(KeyStroke key) {
		var root = SwingUtilities.getRootPane(chart);
		chart.finishDrawingText();
		if (root == null) return;
		Object name = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(key);
		var action = name == null ? null : root.getActionMap().get(name);
		if (action != null && action.isEnabled())
			action.actionPerformed(new ActionEvent(root, ActionEvent.ACTION_PERFORMED, name.toString()));
	}

	/** The text, including characters an input method has not committed yet. */
	String finishedText() {
		var input = getInputContext();
		if (input != null) input.endComposition();
		return getText();
	}

	/** Grows the editor with its text up to the visible edge of the chart; the drawn box keeps its size. */
	void fitText() {
		var metrics = getFontMetrics(getFont());
		var insets = getInsets();
		int longest = getText().lines().mapToInt(metrics::stringWidth).max().orElse(0) + metrics.charWidth('m');
		var visible = chart.getVisibleRect();
		int most = Math.max(MINIMUM_WIDTH, visible.x + visible.width - box.x);
		int wanted = Math.max(Math.max(MINIMUM_WIDTH, box.width), longest + insets.left + insets.right);
		int height = Math.max(1, getLineCount()) * metrics.getHeight() + insets.top + insets.bottom;
		// The painted outline lies on the last pixel after the box, hence the extra pixel.
		setBounds(box.x, box.y, Math.min(most, wanted + 1), Math.max(box.height + 1, height));
		revalidate();
		chart.repaint();
	}

	/** Following the caret must not scroll the time axis. */
	@Override public void scrollRectToVisible(Rectangle area) {}

	private void bind(String key, Runnable action) {
		getInputMap().put(KeyStroke.getKeyStroke(key), key);
		getActionMap().put(key, new AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(ActionEvent event) { action.run(); }
		});
	}
}
