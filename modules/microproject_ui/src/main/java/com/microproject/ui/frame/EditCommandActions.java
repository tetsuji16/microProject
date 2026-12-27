/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.*;

import java.awt.event.ActionEvent;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JOptionPane;
import javax.swing.JTextField;

import com.microproject.configuration.Configuration;
import com.microproject.field.Field;
import com.microproject.i18n.Messages;
import com.microproject.ribbon.CommandId;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ui.menu.MenuActionsMap;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.ui.view.spreadsheet.SpreadSheet;

/** Registers the editing commands: Undo, clipboard, find, fill, delete and text format. */
final class EditCommandActions {
	private static final Logger logger = Logger.getLogger(EditCommandActions.class.getName());

	private final GraphicManager manager;

	EditCommandActions(GraphicManager manager) {
		this.manager = manager;
	}

	void register() {
		manager.actionsMap.addHandler(ACTION_FIND, new FindAction());
		manager.actionsMap.addHandler(ACTION_GOTO, new GoToAction());
		manager.actionsMap.addHandler(ACTION_CLEAR_CONTENTS, new ClearContentsAction());
		manager.actionsMap.addHandler(ACTION_SELECT_ALL, new SelectAllAction());
		manager.actionsMap.addHandler(ACTION_UNDO, new UndoAction());
		manager.actionsMap.addHandler(ACTION_REDO, new RedoAction());
		manager.actionsMap.addHandler(ACTION_CUT, new CutAction());
		manager.actionsMap.addHandler(ACTION_COPY, new CopyAction());
		manager.actionsMap.addHandler(ACTION_PASTE, new PasteAction());
		manager.actionsMap.addHandler("PasteSpecialAction", new PasteSpecialAction());
		manager.actionsMap.addHandler("CopyPictureAction", new CopyPictureAction());
		manager.actionsMap.addHandler("ReplaceAction", new ReplaceAction());
		manager.actionsMap.addHandler(ACTION_PASTE_INSERT, new PasteInsertAction());
		manager.actionsMap.addHandler("RibbonFormatPainter", new FormatPainterAction());
		manager.actionsMap.addHandler(ACTION_BOLD, new TaskFontAction(ACTION_BOLD));
		manager.actionsMap.addHandler(ACTION_ITALIC, new TaskFontAction(ACTION_ITALIC));
		manager.actionsMap.addHandler(ACTION_FONT_COLOR, new TaskFontAction(ACTION_FONT_COLOR));
		manager.actionsMap.addHandler(ACTION_UNDERLINE, new TaskFontAction(ACTION_UNDERLINE));
		manager.actionsMap.addHandler(ACTION_BACKGROUND_COLOR, new TaskFontAction(ACTION_BACKGROUND_COLOR));
		manager.actionsMap.addHandler(ACTION_FONT_NAME, new TaskFontAction(ACTION_FONT_NAME));
		manager.actionsMap.addHandler(ACTION_FONT_SIZE, new TaskFontAction(ACTION_FONT_SIZE));
		manager.actionsMap.addHandler(ACTION_DELETE, new DeleteAction());
		for (String fillAction : List.of(ACTION_FILL_DOWN, ACTION_FILL_UP, ACTION_FILL_LEFT, ACTION_FILL_RIGHT))
			manager.actionsMap.addHandler(fillAction, new FillAction(fillAction));
	}

	final class FindAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive()) {
				String query = arg0.getSource() instanceof JTextField ? arg0.getActionCommand() : null;
				Field field = query == null || query.isBlank() ? null : Configuration.getFieldFromId("Field.name");
				manager.doFind(manager.currentSearchSheet(), field, query);
			}
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			return manager.currentSearchSheet() != null;
		}
	}

	final class GoToAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive())
				manager.doFind(manager.currentSearchSheet(), Configuration.getFieldFromId("Field.id"));
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			return manager.currentSearchSheet() != null;
		}
	}

	private final class UndoAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive()){
				manager.doUndoRedo(true);
			}
		}
	}

	private final class RedoAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive()){
				manager.doUndoRedo(false);
			}
		}
	}

	/** Task &gt; Editing &gt; Select (Ctrl+Shift+Space): the one Select All action for ribbon and shortcut. */
	private final class SelectAllAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (!manager.isDocumentActive()) return;
			DocumentFrame frame = manager.getCurrentFrame();
			SpreadSheet sheet = frame == null ? null : frame.getActiveSpreadSheet();
			if (sheet != null) sheet.selectAll();
		}
	}

	private final class CutAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.publishTaskCommandOutcome(this, manager.isDocumentActive()
				? manager.dispatchTaskCommand(CommandId.CUT)
				: RibbonCommandResult.rejected(CommandId.CUT.actionId(), "no-active-document"));
		}
	}

	private final class CopyAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.publishTaskCommandOutcome(this, manager.isDocumentActive()
				? manager.dispatchTaskCommand(CommandId.COPY)
				: RibbonCommandResult.rejected(CommandId.COPY.actionId(), "no-active-document"));
		}
	}

	/** Task > Font group: Bold, Italic and Font Color of the selected tasks (one undoable edit each). */
	private final class TaskFontAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		private final String fontAction;
		public TaskFontAction(String fontAction) {
			this.fontAction = fontAction;
		}
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			DocumentFrame frame = manager.isDocumentActive() ? manager.getCurrentFrame() : null;
			if (frame == null || !manager.isDocumentWritable())
				return;
			switch (fontAction) {
			case ACTION_BOLD -> frame.toggleSelectedTaskBold();
			case ACTION_ITALIC -> frame.toggleSelectedTaskItalic();
			case ACTION_UNDERLINE -> frame.toggleSelectedTaskUnderline();
			case ACTION_BACKGROUND_COLOR -> applyTaskBackground(frame, event);
			case ACTION_FONT_COLOR -> applyTaskFontColor(frame, event);
			case ACTION_FONT_NAME, ACTION_FONT_SIZE -> { }
			default -> frame.chooseSelectedTaskFontColor();
			}
			manager.getMenuManager().setActionSelected(ACTION_BOLD, frame.isSelectedTaskTextBold());
			manager.getMenuManager().setActionSelected(ACTION_ITALIC, frame.isSelectedTaskTextItalic());
			manager.getMenuManager().setActionSelected(ACTION_UNDERLINE, frame.isSelectedTaskTextUnderline());
		}
		private void applyTaskBackground(DocumentFrame frame, ActionEvent event) {
			String value = event.getActionCommand();
			if ("__automatic__".equals(value)) {
				frame.applySelectedTaskBackground(null);
			} else if (isColorValue(value)) {
				frame.applySelectedTaskBackground(Integer.parseInt(value.substring(1), 16));
			} else {
				frame.chooseSelectedTaskBackground();
			}
		}
		private void applyTaskFontColor(DocumentFrame frame, ActionEvent event) {
			String value = event.getActionCommand();
			if ("__automatic__".equals(value)) {
				frame.applySelectedTaskFontColor(null);
			} else if (isColorValue(value)) {
				frame.applySelectedTaskFontColor(Integer.parseInt(value.substring(1), 16));
			} else {
				frame.chooseSelectedTaskFontColor();
			}
		}
		private boolean isColorValue(String value) {
			return value != null && value.matches("#[0-9A-Fa-f]{6}");
		}
		@Override protected boolean allowed(boolean enable) {
			return !enable || manager.isDocumentActive() && manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().canFormatSelectedTaskText();
		}
	}

	private final class FormatPainterAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		@Override public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive() && manager.getCurrentFrame() != null)
				manager.getCurrentFrame().startOrPromoteFormatPainter();
		}
		@Override protected boolean allowed(boolean enable) {
			return !enable || manager.isDocumentActive() && manager.getCurrentFrame() != null
				&& manager.getCurrentFrame().canStartFormatPainter();
		}
	}

	private final class PasteAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive() && manager.beforeActionRoute("paste")) {
				manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(CommandId.PASTE.actionId(), "route-rejected"));
				return;
			}
			manager.publishTaskCommandOutcome(this, manager.isDocumentActive()
				? manager.dispatchTaskCommand(CommandId.PASTE)
				: RibbonCommandResult.rejected(CommandId.PASTE.actionId(), "no-active-document"));
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			return manager.isDocumentWritable();
		}
	}

	private final class PasteInsertAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive() && manager.beforeActionRoute("pasteInsert")) {
				manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(CommandId.PASTE_INSERT.actionId(), "route-rejected"));
				return;
			}
			manager.publishTaskCommandOutcome(this, manager.isDocumentActive()
				? manager.dispatchTaskCommand(CommandId.PASTE_INSERT)
				: RibbonCommandResult.rejected(CommandId.PASTE_INSERT.actionId(), "no-active-document"));
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			return manager.isDocumentWritable();
		}
	}

	/** Paste: lets the user choose how the clipboard is pasted (Paste Special). */
	private final class PasteSpecialAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		private static final String COMMAND_ID = "PasteSpecial";
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (!manager.isDocumentActive() || manager.getCurrentFrame() == null) {
				manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(COMMAND_ID, "no-active-document"));
				return;
			}
			DocumentFrame frame = manager.getCurrentFrame();
			javax.swing.JPanel panel = new javax.swing.JPanel(new java.awt.GridLayout(0, 1, 0, 4));
			panel.add(new javax.swing.JLabel(Messages.getString("PasteSpecial.Prompt")));
			javax.swing.JRadioButton paste = new javax.swing.JRadioButton(Messages.getString("PasteSpecial.Paste"), true);
			javax.swing.JRadioButton insert = new javax.swing.JRadioButton(Messages.getString("PasteSpecial.PasteInsert"));
			javax.swing.JRadioButton values = new javax.swing.JRadioButton(Messages.getString("PasteSpecial.PasteValues"));
			javax.swing.ButtonGroup group = new javax.swing.ButtonGroup();
			for (javax.swing.JRadioButton option : new javax.swing.JRadioButton[] { paste, insert, values }) {
				group.add(option);
				panel.add(option);
			}
			int choice = PopupDialogSupport.showConfirmDialog(manager.getFrame(), panel, Messages.getString("PasteSpecial.Title"),
				JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE, JOptionPane.CANCEL_OPTION);
			if (choice != JOptionPane.OK_OPTION) {
				manager.publishTaskCommandOutcome(this, new RibbonCommandResult(COMMAND_ID, RibbonCommandResult.Status.NO_CHANGE,
					"dialog-cancelled").withActiveView(frame.getTopViewId()));
			} else if (insert.isSelected()) {
				new PasteInsertAction().actionPerformed(event);
			} else if (values.isSelected()) {
				SpreadSheet sheet = frame.getActiveSpreadSheet();
				boolean pasted = sheet != null && sheet.pasteClipboardAsValues();
				manager.publishTaskCommandOutcome(this, (pasted ? RibbonCommandResult.changed(COMMAND_ID)
					: RibbonCommandResult.rejected(COMMAND_ID, "nothing-to-paste")).withActiveView(frame.getTopViewId()));
			} else {
				new PasteAction().actionPerformed(event);
			}
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			return manager.isDocumentWritable();
		}
	}

	/** Copy: puts an image of the active view on the system clipboard (Copy Picture). */
	private final class CopyPictureAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		private static final String COMMAND_ID = "CopyPicture";
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (!manager.isDocumentActive() || manager.getCurrentFrame() == null) {
				manager.publishTaskCommandOutcome(this, RibbonCommandResult.rejected(COMMAND_ID, "no-active-document"));
				return;
			}
			DocumentFrame frame = manager.getCurrentFrame();
			boolean copied = false;
			try {
				copied = frame.getActiveTopView() instanceof javax.swing.JComponent view && ViewPictureClipboard.copy(view);
			} catch (java.awt.HeadlessException | IllegalStateException failure) {
				logger.log(Level.WARNING, "Unable to copy the view picture", failure);
			}
			manager.publishTaskCommandOutcome(this, (copied ? RibbonCommandResult.noChange(COMMAND_ID)
				: RibbonCommandResult.rejected(COMMAND_ID, "no-view-image")).withActiveView(frame.getTopViewId()));
		}
	}

	/** Find: the Find dialog in replace mode (Replace). */
	private final class ReplaceAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentWritable())
				manager.doFind(manager.currentSearchSheet(), null, null, true);
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			return manager.isDocumentWritable() && manager.currentSearchSheet() != null;
		}
	}

	private final class DeleteAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			manager.publishTaskCommandOutcome(this, manager.isDocumentActive()
				? manager.dispatchTaskCommand(CommandId.DELETE)
				: RibbonCommandResult.rejected(CommandId.DELETE.actionId(), "no-active-document"));
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			return manager.isDocumentWritable();
		}
	}

	/** Microsoft Project Ctrl+Delete: clear selected field values without deleting rows. */
	private final class ClearContentsAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive())
				manager.getCurrentFrame().doClearContents();
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			return manager.isDocumentWritable();
		}
	}

	/** Edit > Fill (Down, Up, Left, Right) on the active sheet's selected cells. */
	private final class FillAction extends MenuActionsMap.DocumentMenuAction {
		private static final long serialVersionUID = 1L;
		private final String fillAction;
		public FillAction(String fillAction) {
			this.fillAction = fillAction;
		}
		public void actionPerformed(ActionEvent arg0) {
			manager.setMeAsLastGraphicManager();
			if (manager.isDocumentActive() && manager.isDocumentWritable())
				manager.getCurrentFrame().doFill(fillAction);
		}
		protected boolean allowed(boolean enable) {
			if (enable==false) return true;
			return manager.isDocumentWritable();
		}
	}
}
