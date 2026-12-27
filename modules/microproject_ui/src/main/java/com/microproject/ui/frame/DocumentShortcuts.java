/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.HeadlessException;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

import javax.swing.AbstractAction;
import javax.swing.AbstractButton;
import javax.swing.Action;
import javax.swing.ActionMap;
import javax.swing.ComponentInputMap;
import javax.swing.InputMap;
import javax.swing.JLayeredPane;
import javax.swing.JPopupMenu;
import javax.swing.JRootPane;
import javax.swing.KeyStroke;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;

import com.microproject.ribbon.CommandId;
import com.microproject.ui.menu.FileWideShortcuts;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.ribbon.RibbonController;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheet;
import com.microproject.ui.view.views.BaseView;
import com.microproject.ui.view.views.GanttView;
import com.microproject.ui.view.views.UsageDetailView;

/**
 * The keyboard shortcuts of one document window: the key bindings on its root pane and the
 * choice of the sheet, chart or menu action that a key reaches. It reads the active document
 * of its {@link GraphicManager} when a key is pressed and keeps no document state.
 */
final class DocumentShortcuts implements MenuActionConstants {
	private static final String ACTION_CANCEL_FORMAT_PAINTER = "CancelFormatPainter";
	private static final String DELETE_ROW_ACTION = "DeleteRow";

	private final GraphicManager manager;
	private final MainRibbonFrame shortcutFrame;

	DocumentShortcuts(GraphicManager manager, MainRibbonFrame shortcutFrame) {
		this.manager = manager;
		this.shortcutFrame = shortcutFrame;
	}

	/**
	 * Installs every document-wide shortcut onto the supplied root-pane maps. Keys resolve
	 * to the existing action constants, or to {@link SpreadSheetDispatchAction} instances
	 * that route to the active spreadsheet.
	 */
	void install(InputMap inputMap, ActionMap actionMap) {
		Action expandAction = new TaskCommandActions(manager).new ExpandAction();
		Action collapseAction = new TaskCommandActions(manager).new CollapseAction();
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_G, ACTION_GOTO, 0, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_L, ACTION_GOTO, 0, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_F, ACTION_FIND, 0, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_Z, ACTION_UNDO, 0, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_Y, ACTION_REDO, 0, null);
		// File-wide shortcuts: the IDs are FileWideShortcuts.ACTION_IDS, which Backstage leaves unblocked.
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_N, ACTION_NEW_PROJECT, 0, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_O, ACTION_OPEN_PROJECT, 0, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_S, ACTION_SAVE_PROJECT, 0, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_P, ACTION_PRINT, 0, null);
		// Microsoft Project uses the numeric keypad divide/multiply keys to zoom
		// the active Gantt timescale. Keep this on the document root pane so there
		// is one keyboard registration layer, and ignore it in non-Gantt views.
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_DIVIDE, GANTT_KEYPAD_ZOOM_IN, 0,
			new GanttKeypadZoomAction(true));
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_MULTIPLY, GANTT_KEYPAD_ZOOM_OUT, 0,
			new GanttKeypadZoomAction(false));
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_I, ACTION_INSERT_TASK, 0, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_PERIOD, ACTION_INDENT, 0, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_COMMA, ACTION_OUTDENT, 0, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_PLUS, ACTION_EXPAND, 0, expandAction);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_ADD, ACTION_EXPAND, 0, expandAction);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_EQUALS, ACTION_EXPAND, 0, expandAction);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_R, ACTION_RECALCULATE, 0, new ProjectCommandActions(manager).new RecalculateAction());
		// Project Windows: Ctrl+Shift+M sets Manual; Ctrl+Shift+A sets Automatic.
		// Keep the legacy Ctrl+Alt+M as an alias of the same Automatic action.
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_M, ACTION_TASK_MODE_MANUAL,
			InputEvent.SHIFT_DOWN_MASK, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_M, ACTION_TASK_MODE_AUTOMATIC,
			InputEvent.ALT_DOWN_MASK, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_A, ACTION_TASK_MODE_AUTOMATIC,
			InputEvent.SHIFT_DOWN_MASK, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_T, ACTION_MARK_ON_TRACK,
			InputEvent.SHIFT_DOWN_MASK, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_S, ACTION_STATUS_DATE,
			InputEvent.ALT_DOWN_MASK, null);

		// Critical Chain (CCPM) shortcuts. CCPM is a feature Microsoft Project does not
		// have, so there is no MS-conformant binding to follow. We use chords that do NOT
		// collide with MS Project's reserved keys (Ctrl+B = Bold, Ctrl+Shift+B = set work
		// to 100%, Ctrl+Shift+P = task information, etc.) so the rest of the app stays
		// MS-conformant: Ctrl+Shift+K shows the remaining-buffer chart, Ctrl+Shift+N the
		// CCPM network, Ctrl+Alt+C opens CCPM settings, Ctrl+Shift+J toggles the
		// critical-chain Gantt overlay.
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_K, ACTION_CCPM_BUFFER_STATUS, InputEvent.SHIFT_DOWN_MASK, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_N, ACTION_CCPM_NETWORK, InputEvent.SHIFT_DOWN_MASK, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_C, ACTION_CCPM_SETTINGS, InputEvent.ALT_DOWN_MASK, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_J, ACTION_TOGGLE_CRITICAL_CHAIN, InputEvent.SHIFT_DOWN_MASK, null);

		// MS Project-conformant editing shortcuts. These bind the same action constants
		// MS Project uses for the same keys, so the keyboard behaves like Project.
		// Ctrl+Shift+F opens Text Styles like the Font command of the ribbon, Ctrl+Shift+P opens Task Information
		// (MSP; also reachable via Shift+F2).
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_F, ACTION_TEXT_STYLES, InputEvent.SHIFT_DOWN_MASK, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_P, ACTION_INFORMATION, InputEvent.SHIFT_DOWN_MASK, null);

		// Spreadsheet editing / outline / information shortcuts (issue #47).
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_X, ACTION_CUT, 0, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_C, ACTION_COPY, 0, null);
		// MSP Ctrl+Delete clears selected field values. Keep this distinct from plain
		// Delete (row deletion) and bind it only on the document root pane.
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_DELETE, ACTION_CLEAR_CONTENTS, 0, null);
		// Clipboard and task-edit commands must reuse the menu actions.  Those actions
		// perform the document-level writability, collaboration-routing, and history
		// checks; spreadsheet-local implementations would make keyboard behavior differ
		// from the corresponding menu command.
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_V, ACTION_PASTE, 0, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_D, ACTION_FILL_DOWN, 0, new SpreadSheetDispatchAction("FillDown") {
			private static final long serialVersionUID = 1L;
			@Override protected void runOnSpreadSheet(SpreadSheet sheet) { sheet.fillDownSelection(); }
		});
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_F2, ACTION_LINK, 0, null);
		putCtrlAccel(inputMap, actionMap, KeyEvent.VK_F2, ACTION_UNLINK, InputEvent.SHIFT_DOWN_MASK, null);
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_F5, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), ACTION_SCROLL_TO_TASK, null);
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0), ACTION_GOTO, null);
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_F5, InputEvent.SHIFT_DOWN_MASK), ACTION_FIND, null);
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_F1, 0), ACTION_MICROPROJECT_DOCUMENTATION, null);
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_F1, InputEvent.CTRL_DOWN_MASK),
			com.microproject.ui.util.WorkspaceRibbonShortcut.ACTION_ID, new AbstractAction() {
				private static final long serialVersionUID = 1L;
				@Override public void actionPerformed(ActionEvent event) {
					if (shortcutFrame == null || shortcutFrame.getRibbonPanel() == null) return;
					Object controller = shortcutFrame.getRibbonPanel()
						.getClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY);
					if (controller instanceof RibbonController ribbon) ribbon.toggleRibbonCollapseMode();
				}
			});
		// Microsoft Project uses F3 to clear the active view's filter and show all
		// rows. Find is Ctrl+F (and Shift+F5).
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_F3, 0), ACTION_CLEAR_FILTER, null);
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_INSERT, 0), ACTION_NEW, null);
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), ACTION_DELETE, null);
		JRootPane escapeRoot = inputMap instanceof ComponentInputMap componentMap
			&& componentMap.getComponent() instanceof JRootPane root ? root : null;
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), ACTION_CANCEL_FORMAT_PAINTER,
			new AbstractAction() {
				private static final long serialVersionUID = 1L;
				@Override public void actionPerformed(ActionEvent event) {
					if (event.getSource() == escapeRoot)
						cancelDocumentOperation(escapeRoot);
				}
			});
		putShortcut(inputMap, actionMap,
			KeyStroke.getKeyStroke(KeyEvent.VK_UP, InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK),
			ACTION_MOVE_TASK_UP, null);
		putShortcut(inputMap, actionMap,
			KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK),
			ACTION_MOVE_TASK_DOWN, null);
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0), "EditField", new SpreadSheetDispatchAction("EditField") {
			private static final long serialVersionUID = 1L;
			@Override protected void runOnSpreadSheet(SpreadSheet sheet) { sheet.editActiveCell(); }
		});
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_F2, InputEvent.SHIFT_DOWN_MASK), ACTION_INFORMATION, null);
		// Microsoft Project outline keys.  Project documents both the top-row
		// spelling (=/-) and the numeric-keypad spelling (+/-); keep both physical
		// key codes because Windows reports them differently to Swing.  The
		// editor-local VK_CONVERT binding is intentionally not installed here: the
		// Japanese IME conversion key belongs to the active cell editor.
		// Keep the root-pane binding enabled while a reused cell editor owns
		// focus. The canonical DocumentFrame command performs the real selection
		// and precondition checks; using a dispatch action here avoids stale menu
		// enablement suppressing the physical root-pane route.
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), ACTION_INDENT,
			new SpreadSheetDispatchAction(ACTION_INDENT) {
				private static final long serialVersionUID = 1L;
				@Override protected void runOnSpreadSheet(SpreadSheet sheet) {
					manager.publishTaskCommandOutcome(this, manager.dispatchTaskCommand(CommandId.INDENT));
				}
			});
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), ACTION_OUTDENT,
			new SpreadSheetDispatchAction(ACTION_OUTDENT) {
				private static final long serialVersionUID = 1L;
				@Override protected void runOnSpreadSheet(SpreadSheet sheet) {
					manager.publishTaskCommandOutcome(this, manager.dispatchTaskCommand(CommandId.OUTDENT));
				}
			});
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), ACTION_EXPAND, expandAction);
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_ADD, InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), ACTION_EXPAND, expandAction);
		// Plus is on the ";" key of a Japanese keyboard, where Alt+Shift+= arrives as Alt+Shift+- and collapses.
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_SEMICOLON, InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), ACTION_EXPAND, expandAction);
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), ACTION_COLLAPSE, collapseAction);
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_SUBTRACT, InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), ACTION_COLLAPSE, collapseAction);
		// Microsoft Project: Alt+Shift+numpad * shows all tasks, that is, opens every outline level.
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_MULTIPLY, InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), "ExpandAllOutlineLevels",
			new SpreadSheetDispatchAction("ExpandAllOutlineLevels") {
				private static final long serialVersionUID = 1L;
				@Override protected void runOnSpreadSheet(SpreadSheet sheet) {
					sheet.expandAllOutlineLevels();
				}
			});
		// Microsoft Project: select the active column with Ctrl+Space or row with Shift+Space.
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, InputEvent.CTRL_DOWN_MASK), "SelectColumn",
			new SheetSelectionShortcut("SelectColumn", true, this::selectionShortcutSheet));
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, InputEvent.SHIFT_DOWN_MASK), "SelectRow",
			new SheetSelectionShortcut("SelectRow", false, this::selectionShortcutSheet));
		// Select All resolves to the single menu/ribbon Action registered in actionsMap.
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), ACTION_SELECT_ALL, null);
		// Project reserves Ctrl+Numpad Minus for row deletion. Keep top-row minus as an alias.
		Action deleteRow = new SheetDeleteRowShortcut(DELETE_ROW_ACTION, this::rowDeleteShortcutSheet);
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, InputEvent.CTRL_DOWN_MASK),
			DELETE_ROW_ACTION, deleteRow);
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(KeyEvent.VK_SUBTRACT, InputEvent.CTRL_DOWN_MASK),
			DELETE_ROW_ACTION, deleteRow);
		for (String fileWideAction : FileWideShortcuts.ACTION_IDS) {
			if (!hasLocalBindingTo(inputMap, fileWideAction))
				throw new IllegalStateException("File-wide shortcut is not bound: " + fileWideAction);
		}
	}

	private static boolean hasLocalBindingTo(InputMap inputMap, String actionConstant) {
		KeyStroke[] keys = inputMap.keys();
		if (keys == null)
			return false;
		for (KeyStroke key : keys) {
			if (actionConstant.equals(inputMap.get(key)))
				return true;
		}
		return false;
	}

	private void putCtrlAccel(InputMap inputMap, ActionMap actionMap, int vk, String actionConstant, int extraModifiers, Action action) {
		int modifiers = menuShortcutMask() | extraModifiers;
		putShortcut(inputMap, actionMap, KeyStroke.getKeyStroke(vk, modifiers), actionConstant, action);
	}

	private final class GanttKeypadZoomAction extends AbstractAction {
		private static final long serialVersionUID = 1L;
		private final boolean zoomIn;

		private GanttKeypadZoomAction(boolean zoomIn) {
			this.zoomIn = zoomIn;
		}

		@Override
		public boolean isEnabled() {
			DocumentFrame frame = manager.getCurrentFrame();
			return frame != null && manager.isDocumentActive() && supportsGanttKeypadZoom(frame.getActiveTopView());
		}

		@Override
		public void actionPerformed(ActionEvent event) {
			if (!isEnabled())
				return;
			new TimescaleCommands(manager).applyZoom(zoomIn);
		}
	}

	static boolean supportsGanttKeypadZoom(BaseView activeTopView) {
		return activeTopView instanceof GanttView;
	}

	/**
	 * The platform menu-shortcut mask (Ctrl on Windows/Linux, Cmd on macOS).
	 * {@link Toolkit#getMenuShortcutKeyMaskEx()} throws {@link HeadlessException} under a
	 * headless toolkit, which would crash shortcut wiring during headless tests and any
	 * future headless launch. Fall back to {@link InputEvent#CTRL_DOWN_MASK} so the wiring
	 * is always safe and the same key bindings resolve on every platform.
	 */
	private static int menuShortcutMask() {
		try {
			return Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
		} catch (HeadlessException e) {
			return InputEvent.CTRL_DOWN_MASK;
		}
	}

	/**
	 * Document fallback only: menus, overlays and dialogs retain their own
	 * Escape routes. An open sheet editor takes precedence over chart tools.
	 * A delayed/detached root must not act
	 * on whichever project happens to be active in another native window.
	 */
	private void cancelDocumentOperation(JRootPane root) {
		var workspace = manager.getFrameManager();
		if (root == null || manager.isCleanedUp() || workspace == null || !workspace.isActive())
			return;
		if (!(workspace.getActiveFrame() instanceof DocumentFrame document) || document.getGraphicManager() != manager
				|| manager.getFrameForProject(document.getProject()) != document || manager.getFrameManager() != workspace
				|| SwingUtilities.getRootPane(document) != root)
			return;
		// A menu that keeps no focus of its own, such as a collapsed ribbon group that stays open
		// after its command runs, cannot take Escape itself. Escape closes that menu first, as in
		// any menu, ends an armed Format Painter and leaves chart tools such as Split mode running.
		MenuElement[] menuPath = MenuSelectionManager.defaultManager().getSelectedPath();
		if (menuPath.length != 0 && menuPath[0] instanceof JPopupMenu popup && popup.getInvoker() != null
				&& SwingUtilities.getRootPane(popup.getInvoker()) == root) {
			MenuSelectionManager.defaultManager().clearSelectedPath();
			// Format Painter stays armed behind that popup (a second click on it means continuous mode),
			// so the same Escape ends the mode too; no key press may be left that has no effect.
			document.cancelFormatPainter();
			return;
		}
		var keyboard = KeyboardFocusManager.getCurrentKeyboardFocusManager();
		if (!GraphicsEnvironment.isHeadless()) {
			Window owner = SwingUtilities.getWindowAncestor(root);
			if (owner == null || !root.isShowing() || keyboard.getFocusedWindow() != owner)
				return;
		}
		Component focus = keyboard.getFocusOwner();
		if (focus != null && SwingUtilities.getRootPane(focus) != root)
			return;
		if (MenuSelectionManager.defaultManager().getSelectedPath().length != 0)
			return;
		// File Backstage is a modal-layer component, not a separate Swing Window.
		for (Component overlay : root.getLayeredPane().getComponentsInLayer(JLayeredPane.MODAL_LAYER.intValue())) {
			if (overlay.isVisible())
				return;
		}

		if (cancelDocumentSheetEditor(document, root, focus))
			return;
		if (document.getActiveTopView() instanceof GanttView view && !view.isTaskSheet()
				&& view.getRightScrollPane() != null && view.getRightScrollPane().isVisible()) {
			Gantt chart = view.getGantt();
			if (chart != null && chart.isVisible() && chart.getProject() == document.getProject()
					&& SwingUtilities.getRootPane(chart) == root
					&& (GraphicsEnvironment.isHeadless() || chart.isShowing())
					&& chart.getInteractor() != null && chart.getInteractor().isSplitMode()) {
				chart.getInteractor().cancelSplitMode();
				return;
			}
		}
		document.cancelFormatPainter();
	}

	private static boolean cancelDocumentSheetEditor(DocumentFrame document, JRootPane root, Component focus) {
		CommonSpreadSheet sheet = null;
		for (Component component = focus; component != null && component != document; component = component.getParent()) {
			if (component instanceof CommonSpreadSheet focused) {
				sheet = focused;
				break;
			}
		}
		// Preserve the existing sheet fallback from the Ribbon. If focus belongs
		// to another table, do not use that table to cancel an unrelated editor.
		if (sheet == null && (focus == null || focus instanceof AbstractButton
				|| !SwingUtilities.isDescendingFrom(focus, document)))
			sheet = document.getActiveSpreadSheet();
		else if (sheet != null) {
			Component editor = sheet.getEditorComponent();
			if (focus != sheet && (editor == null || !SwingUtilities.isDescendingFrom(focus, editor)))
				return false;
		}
		if (sheet == null || !(isDocumentViewSheet(document.getActiveTopView(), sheet)
				|| isDocumentViewSheet(document.getActiveBottomView(), sheet)) || !sheet.isEditing())
			return false;
		Component editorComponent = sheet.getEditorComponent();
		var editor = sheet.getCellEditor();
		if (editor == null || editorComponent == null || !SwingUtilities.isDescendingFrom(editorComponent, sheet)
				|| !isVisibleThroughRoot(editorComponent, root))
			return false;
		editor.cancelCellEditing();
		return true;
	}

	/** The active Usage/Resource sheet must not substitute for an unrelated editor or text field. */
	private CommonSpreadSheet selectionShortcutSheet() {
		if (!manager.isDocumentActive()) return null;
		DocumentFrame frame = manager.getCurrentFrame();
		return selectionShortcutSheet(frame, KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner());
	}

	static CommonSpreadSheet selectionShortcutSheet(DocumentFrame frame, Component focus) {
		if (frame == null || focus instanceof javax.swing.text.JTextComponent) return null;
		for (Component component = focus; component != null && component != frame; component = component.getParent()) {
			if (component instanceof CommonSpreadSheet sheet) {
				return isDocumentViewSheet(frame.getActiveTopView(), sheet)
					|| isDocumentViewSheet(frame.getActiveBottomView(), sheet) ? sheet : null;
			}
		}
		return frame.getActiveSpreadSheet();
	}

	private static boolean isDocumentViewSheet(BaseView view, CommonSpreadSheet sheet) {
		return view instanceof Component pane && SwingUtilities.isDescendingFrom(sheet, pane)
			&& (view.getSpreadSheet() == sheet || view instanceof UsageDetailView usage && usage.getTimeSpreadSheet() == sheet);
	}

	private static boolean isVisibleThroughRoot(Component child, JRootPane root) {
		for (Component component = child; component != null; component = component.getParent()) {
			if (!component.isVisible()) return false;
			if (component instanceof JRootPane) return component == root;
		}
		return false;
	}

	private SpreadSheet rowDeleteShortcutSheet() {
		if (!manager.isDocumentActive()) return null;
		DocumentFrame frame = manager.getCurrentFrame();
		if (frame == null) return null;
		SpreadSheet sheet = frame.getActiveSpreadSheet();
		Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
		if (focus instanceof javax.swing.text.JTextComponent) return null;
		for (Component c = focus; c != null && c != frame; c = c.getParent()) {
			if (c instanceof CommonSpreadSheet focused) {
				// The usage time grid must not delete a row from the adjacent sheet.
				return focused == sheet ? sheet : null;
			}
		}
		return sheet;
	}

	private void putShortcut(InputMap inputMap, ActionMap actionMap, KeyStroke key, String actionConstant, Action action) {
		Object existing = localBinding(inputMap, key);
		if (existing != null && !actionConstant.equals(existing)) {
			throw new IllegalStateException("Duplicate shortcut " + key + ": " + existing + " vs " + actionConstant);
		}
		inputMap.put(key, actionConstant);
		if (action == null) {
			action = manager.shortcutMenuAction(actionConstant);
		}
		actionMap.put(actionConstant, action);
	}

	/** Reads only this registration layer; inherited UI defaults must not count as conflicts. */
	private static Object localBinding(InputMap inputMap, KeyStroke key) {
		KeyStroke[] keys = inputMap.keys();
		if (keys == null) {
			return null;
		}
		for (KeyStroke registeredKey : keys) {
			if (key.equals(registeredKey)) {
				return inputMap.get(registeredKey);
			}
		}
		return null;
	}

	/**
	 * Routes a shortcut to the active spreadsheet when one exists. Keeps the existing
	 * document/frame handlers authoritative for selection and collaboration locking while
	 * letting keyboard shortcuts fire from anywhere in the focused document window.
	 */
	private abstract class SpreadSheetDispatchAction extends AbstractAction {
		private static final long serialVersionUID = 1L;
		protected SpreadSheetDispatchAction(String name) { putValue(Action.NAME, name); }
		@Override
		public void actionPerformed(ActionEvent event) {
			manager.setMeAsLastGraphicManager();
			if (!manager.isDocumentActive())
				return;
			DocumentFrame frame = manager.getCurrentFrame();
			if (frame == null)
				return;
			SpreadSheet sheet = frame.getActiveSpreadSheet();
			if (sheet != null)
				runOnSpreadSheet(sheet);
		}
		protected abstract void runOnSpreadSheet(SpreadSheet sheet);
	}
}
