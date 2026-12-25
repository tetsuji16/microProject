/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.JRootPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/** Keys pressed while a drawing's text is typed stay with the text, and Save keeps that text (#3191). */
class GanttDrawingTextEntryTest {
	private static final int HIERARCHY = InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK;

	@Test
	void taskKeysStopAtTheTextAndSaveCommitsItFirst() throws Exception {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("text", undo), undo);
		project.initialize(false, false);
		SwingUtilities.invokeAndWait(() -> {
			var view = new Gantt(project, "Gantt");
			try {
				var root = new JRootPane();
				root.getContentPane().add(view);
				var typed = new ArrayList<String>();
				var savedWith = new ArrayList<String>();
				var save = KeyStroke.getKeyStroke(KeyEvent.VK_S, menuMask());
				root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(save, "save");
				root.getActionMap().put("save", new AbstractAction() {
					private static final long serialVersionUID = 1L;
					@Override public void actionPerformed(ActionEvent event) { savedWith.addAll(typed); }
				});
				view.editDrawingText(new Rectangle(10, 10, 80, 20), 0xff000000, 0, "text", typed::add);
				var editor = (DrawingTextEditor) view.getComponent(view.getComponentCount() - 1);
				editor.setText("note");

				assertTrue(press(editor, KeyEvent.VK_INSERT, 0), "Insert");
				for (int key : new int[] { KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_UP, KeyEvent.VK_DOWN })
					assertTrue(press(editor, key, HIERARCHY), "Alt+Shift+" + KeyEvent.getKeyText(key));
				for (int key : new int[] { KeyEvent.VK_I, KeyEvent.VK_PERIOD, KeyEvent.VK_COMMA })
					assertTrue(press(editor, key, menuMask()), "shortcut+" + KeyEvent.getKeyText(key));
				assertEquals("note", editor.getText(), "the keys type nothing");

				press(editor, KeyEvent.VK_S, menuMask());
				assertEquals(java.util.List.of("note"), savedWith, "the text is committed before the save runs");
			} finally {
				view.cleanUp();
			}
		});
	}

	private static int menuMask() {
		try {
			return Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
		} catch (java.awt.HeadlessException e) {
			return InputEvent.CTRL_DOWN_MASK;
		}
	}

	/** Runs what the focused text does with a key; false leaves the key to the window's task commands. */
	private static boolean press(DrawingTextEditor editor, int key, int modifiers) {
		var stroke = KeyStroke.getKeyStroke(key, modifiers);
		Object name = editor.getInputMap(JComponent.WHEN_FOCUSED).get(stroke);
		var action = name == null ? null : editor.getActionMap().get(name);
		if (action == null || !action.isEnabled()) return false;
		action.actionPerformed(new ActionEvent(editor, ActionEvent.ACTION_PERFORMED, null));
		return true;
	}
}
