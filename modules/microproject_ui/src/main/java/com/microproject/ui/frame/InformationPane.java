/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Frame;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.ResourceBundle;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import com.microproject.configuration.Configuration;
import com.microproject.document.ObjectEvent;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectEvent;
import com.microproject.model.task.ProjectListener;
import com.microproject.node.Node;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.ui.view.spreadsheet.SheetNameTarget;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;

/** Document-local inspector. A draft belongs to the original node even after a selection event. */
final class InformationPane extends JPanel implements Scrollable {
	/** Places of the answers in {@link GraphicManager#chooseInformationDraft}. */
	static final int APPLY = 0;
	static final int DISCARD = 1;
	private static final int SIDE_MARGIN = 12;
	private static final int FIRST_WIDTH = 260;
	private static final int DOCUMENT_WIDTH = 120;
	private final DocumentFrame frame;
	private final JLabel title = new JLabel();
	private final JLabel caption = new JLabel(Configuration.getFieldFromId("Field.name").getName());
	private final JTextField name = new JTextField(16);
	private final JButton apply = button("apply");
	private final JButton discard = button("discard");
	private final JButton close = button("close");
	private final ObjectEvent.Listener changes = event -> queueRefresh();
	private final ProjectListener ownershipChanges = new ProjectListener() {
		@Override public void nameChanged(ProjectEvent event) { }
		@Override public void groupDirtyChanged(ProjectEvent event) { }
		@Override public void resourcePoolChanged(ProjectEvent event) { queueRefresh(); }
	};
	private Project subscribedProject;
	private ResourcePool subscribedPool;
	private JSplitPane split;
	private int keptWidth;
	private SheetNameTarget target;
	private String original = "";
	private String displayed = "";
	private boolean resolving;
	private boolean pending;

	static String text(String key) {
		return ResourceBundle.getBundle("com.microproject.ui.dialog.usability").getString("informationPane." + key);
	}

	private static JButton button(String key) {
		JButton button = new JButton(text(key));
		button.setName("informationPane." + key);
		return button;
	}

	InformationPane(DocumentFrame frame) {
		super(new BorderLayout());
		this.frame = frame;
		setName("informationPane");
		name.setName("informationPane.name");
		caption.setLabelFor(name);
		JPanel fields = new JPanel(new GridLayout(0, 1, 0, 6));
		fields.setBorder(BorderFactory.createEmptyBorder(10, SIDE_MARGIN, 10, SIDE_MARGIN));
		fields.add(title);
		fields.add(caption);
		fields.add(name);
		fields.add(apply);
		fields.add(discard);
		fields.add(close);
		add(fields, BorderLayout.NORTH);
		name.getDocument().addDocumentListener(new DocumentListener() {
			@Override public void insertUpdate(DocumentEvent e) { updateButtons(); }
			@Override public void removeUpdate(DocumentEvent e) { updateButtons(); }
			@Override public void changedUpdate(DocumentEvent e) { updateButtons(); }
		});
		apply.addActionListener(e -> resolve(APPLY));
		name.addActionListener(e -> { if (apply.isEnabled()) resolve(APPLY); });
		discard.addActionListener(e -> resolve(DISCARD));
		close.addActionListener(e -> frame.toggleInformationPane());
	}

	boolean open() { return split != null; }

	/** Returns to a draft whose document the user chose not to leave, also from another document's window. */
	void resumeEdit() {
		// The other window is still handling the click that activated it; take the focus back once that is over.
		SwingUtilities.invokeLater(() -> {
			if (!dirty()) return;
			Window window = SwingUtilities.getWindowAncestor(this);
			if (window instanceof Frame minimized && (minimized.getExtendedState() & Frame.ICONIFIED) != 0)
				minimized.setExtendedState(minimized.getExtendedState() & ~Frame.ICONIFIED);
			if (window != null && !window.isActive()) window.toFront();
			name.requestFocus();
		});
	}

	@Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
	@Override public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) { return name.getPreferredSize().height; }
	@Override public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) { return visible.height; }
	/** A narrow pane shrinks its controls; cut off at the right, a button would not show what it does. */
	@Override public boolean getScrollableTracksViewportWidth() { return true; }
	@Override public boolean getScrollableTracksViewportHeight() { return false; }

	void showIn(JSplitPane host) {
		setLocation(0, 0); // open at the top, not where the last scroll bar left it
		JScrollPane scroll = new JScrollPane(this);
		scroll.setMinimumSize(new Dimension(narrowestWidth(scroll), 60));
		split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, frame.getMainView(), scroll);
		split.setBorder(null);
		split.setResizeWeight(1);
		setDocument(host, split);
		if (host.getWidth() > 0) placeDivider(host, scroll);
		else placeDividerAfterLayout(host, scroll);
		refresh();
	}

	private void placeDivider(JSplitPane host, JScrollPane scroll) {
		// The task inspector can take the left side of the host; the divider counts from where the inspector ends.
		int available = host.getWidth() - host.getDividerLocation() - host.getDividerSize();
		int wanted = keptWidth == 0 ? Math.min(FIRST_WIDTH, available / 2)
			: Math.min(keptWidth, available - split.getDividerSize() - DOCUMENT_WIDTH);
		int pane = Math.max(scroll.getMinimumSize().width, wanted);
		split.setDividerLocation(Math.max(0, available - pane - split.getDividerSize()));
	}

	/** A rebuilt screen has no width yet, and a divider placed now would give the whole document to the pane. */
	private void placeDividerAfterLayout(JSplitPane host, JScrollPane scroll) {
		JSplitPane placing = split;
		host.addComponentListener(new ComponentAdapter() {
			@Override public void componentResized(ComponentEvent event) {
				if (split == placing) {
					if (host.getWidth() == 0) return;
					placeDivider(host, scroll);
				}
				host.removeComponentListener(this);
			}
		});
	}

	/** The width at which every button still shows its whole caption beside a vertical scroll bar. */
	private int narrowestWidth(JScrollPane scroll) {
		int buttons = 0;
		for (JButton button : new JButton[] { apply, discard, close })
			buttons = Math.max(buttons, button.getPreferredSize().width);
		return buttons + 2 * SIDE_MARGIN + scroll.getVerticalScrollBar().getPreferredSize().width
			+ scroll.getInsets().left + scroll.getInsets().right;
	}

	void detach(JSplitPane host) {
		if (!open()) return;
		// Before its first layout the pane has no width to remember.
		if (split.getRightComponent().getWidth() > 0 && split.getLeftComponent().getWidth() > 0)
			keptWidth = split.getRightComponent().getWidth();
		releaseSubscriptions();
		setDocument(host, frame.getMainView());
		split = null;
		load(null);
	}

	/** Swing resets the divider when a side is replaced; the task inspector keeps the width the user gave it. */
	private static void setDocument(JSplitPane host, Component document) {
		int inspector = host.getDividerLocation();
		host.setRightComponent(document);
		host.setDividerLocation(inspector);
	}

	void queueRefresh() {
		if (!SwingUtilities.isEventDispatchThread()) {
			SwingUtilities.invokeLater(this::queueRefresh);
		} else if (open() && !pending) {
			pending = true;
			SwingUtilities.invokeLater(() -> {
				pending = false;
				if (open()) refresh();
			});
		}
	}

	private SheetNameTarget selected() {
		SpreadSheet sheet = frame.getTopSpreadSheet();
		return SheetNameTarget.selected(frame.getProject(), sheet, frame.supportsTaskForm(), frame.supportsResourceForm());
	}

	/** Bind to the exact current owners; a shared-pool change does not replace the frame. */
	private void refreshSubscriptions() {
		Project current = frame.getProject();
		if (subscribedProject != current) {
			releaseSubscriptions();
			subscribedProject = current;
			if (current != null) {
				current.addObjectListener(changes);
				current.addProjectListener(ownershipChanges);
			}
		}
		ResourcePool pool = current == null ? null : current.getResourcePool();
		if (subscribedPool != pool) {
			if (subscribedPool != null) subscribedPool.removeObjectListener(changes);
			subscribedPool = pool;
			if (pool != null) pool.addObjectListener(changes);
		}
	}

	private void releaseSubscriptions() {
		if (subscribedPool != null) subscribedPool.removeObjectListener(changes);
		if (subscribedProject != null) {
			subscribedProject.removeObjectListener(changes);
			subscribedProject.removeProjectListener(ownershipChanges);
		}
		subscribedPool = null;
		subscribedProject = null;
	}

	void refresh() {
		if (!open()) return;
		refreshSubscriptions();
		if (resolving || subscribedProject == null) return;
		SheetNameTarget next = selected();
		if (target != null && target.same(next)) {
			if (dirty() || original.equals(next.value())) {
				updateButtons();
				return;
			}
		}
		if (dirty()) {
			if (!finish()) {
				target.restoreSelection();
				name.requestFocusInWindow();
			}
			return;
		}
		load(next);
	}

	private void load(SheetNameTarget next) {
		target = next;
		original = next == null ? "" : next.value();
		title.setText(text(next == null ? "empty" : next.object() instanceof NormalTask ? "task" : "resource"));
		title.setToolTipText(title.getText());
		name.setText(original);
		displayed = name.getText();
		name.setCaretPosition(0);
		caption.setVisible(next != null);
		name.setVisible(next != null);
		apply.setVisible(next != null);
		discard.setVisible(next != null);
		updateButtons();
	}

	boolean dirty() { return target != null && !displayed.equals(name.getText()); }

	private void updateButtons() {
		boolean editable = target != null && target.editable();
		name.setEditable(editable);
		apply.setEnabled(editable && dirty());
		discard.setEnabled(dirty());
	}

	/** Asks about the draft and settles it at once. */
	boolean finish() {
		return settle(false);
	}

	/**
	 * Asks the same question before the document closes. "Discard" only allows the close: the draft stays until
	 * {@link #dropDraft()}, because the answer about another draft can still call the close off.
	 */
	boolean mayClose() {
		return settle(true);
	}

	void dropDraft() {
		if (dirty()) load(selected());
	}

	private boolean settle(boolean closing) {
		if (resolving) return false;
		if (!dirty()) return true;
		// Settling drops or writes the draft at once, but a later answer can still call the close off.
		if (!closing && GraphicManager.isAskingBeforeClose()) return false;
		resolving = true;
		try {
			int choice = frame.getGraphicManager().chooseInformationDraft(this);
			boolean accepted = closing && choice == DISCARD || resolve(choice);
			if (!accepted) name.requestFocusInWindow();
			return accepted;
		} finally {
			resolving = false;
		}
	}

	/** The name being typed, and the name of the row when typing began. */
	record Draft(Node row, String original, String displayed, String text) { }

	/** @return the draft, or null when there is none; the pane keeps it */
	Draft captureDraft() {
		return dirty() ? new Draft(target.node(), original, displayed, name.getText()) : null;
	}

	/** Continues the draft of another pane on the same row, which this selects. The pane has to be open. */
	void restoreDraft(Draft draft) {
		SpreadSheet sheet = frame.getTopSpreadSheet();
		if (sheet == null || !(sheet.getModel() instanceof SpreadSheetModel model)) return;
		SheetNameTarget row = new SheetNameTarget(frame.getProject(), sheet, model, draft.row(), draft.row().getImpl());
		if (!row.owned()) return;
		row.restoreSelection();
		load(row);
		original = draft.original();
		displayed = draft.displayed();
		name.setText(draft.text());
		updateButtons();
	}

	private boolean resolve(int choice) {
		if (choice != APPLY && choice != DISCARD) return false;
		if (choice == APPLY && !target.write(original, name.getText())) {
			PopupDialogSupport.showMessageDialog(this, text("invalid"), text("title"), JOptionPane.WARNING_MESSAGE);
			name.requestFocusInWindow();
			return false;
		}
		load(selected());
		return true;
	}
}
