/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.shell;

import java.awt.Component;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.util.ArrayList;
import java.util.List;

import javax.swing.InputMap;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.JRootPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import com.microproject.ui.menu.FileWideShortcuts;
import com.microproject.ui.ribbon.RibbonBackstageHost;

/** Places Backstage over the ribbon and workspace while leaving Office title chrome interactive. */
final class OfficeBackstageHost implements RibbonBackstageHost {
	private final JComponent header;
	private static final String BLOCKED_DOCUMENT_SHORTCUT = "microproject.backstage.blockedDocumentShortcut";
	private final JLayeredPane layeredPane;
	private final JRootPane rootPane;
	private JPanel overlay;
	private JComponent blockedView;
	private final List<KeyStroke> blockedKeys = new ArrayList<>();
	private ComponentAdapter resizeListener;

	OfficeBackstageHost(JFrame frame, JComponent header) {
		this(frame.getRootPane(), header);
	}

	OfficeBackstageHost(JRootPane rootPane, JComponent header) {
		this.header = header;
		this.rootPane = rootPane;
		this.layeredPane = rootPane.getLayeredPane();
	}

	@Override
	public void show(JComponent backstageView, Runnable dismiss) {
		if (!SwingUtilities.isEventDispatchThread()) {
			SwingUtilities.invokeLater(() -> show(backstageView, dismiss));
			return;
		}
		hide();
		overlay = new JPanel(null);
		overlay.setName("officeBackstageOverlay");
		overlay.setOpaque(true);
		overlay.setBackground(backstageView.getBackground());
		overlay.add(backstageView);
		overlay.putClientProperty("microproject.backstage.view", backstageView);
		// Swing sends a mouse event to the topmost component that listens for it. Without
		// listeners here, pointer events over empty Backstage areas fall through to the ribbon
		// underneath, which then shows its tooltips and hover states.
		MouseAdapter swallow = new MouseAdapter() { };
		overlay.addMouseListener(swallow);
		overlay.addMouseMotionListener(swallow);
		resizeListener = new ComponentAdapter() {
			@Override public void componentResized(ComponentEvent event) { layoutOverlay(); }
			@Override public void componentMoved(ComponentEvent event) { layoutOverlay(); }
		};
		layeredPane.addComponentListener(resizeListener);
		layeredPane.add(overlay, JLayeredPane.MODAL_LAYER);
		layoutOverlay();
		installEscape(backstageView, dismiss);
		blockDocumentShortcuts(backstageView);
		Object focusTarget = backstageView.getClientProperty("microproject.backstage.initialFocus");
		if (focusTarget instanceof Component component) component.requestFocusInWindow();
		else backstageView.requestFocusInWindow();
	}

	private void layoutOverlay() {
		if (overlay == null) return;
		int top = 0;
		if (header.isShowing() && layeredPane.isShowing()) {
			top = SwingUtilities.convertPoint(header, 0, header.getHeight(), layeredPane).y;
		} else {
			top = Math.max(0, header.getHeight());
		}
		top = Math.min(top, layeredPane.getHeight());
		overlay.setBounds(0, top, layeredPane.getWidth(), layeredPane.getHeight() - top);
		Component[] children = overlay.getComponents();
		if (children.length > 0) children[0].setBounds(0, 0, overlay.getWidth(), overlay.getHeight());
		overlay.revalidate();
		overlay.repaint();
	}

	private void installEscape(JComponent backstageView, Runnable dismiss) {
		backstageView.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
			.put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "closeBackstage");
		backstageView.getActionMap().put("closeBackstage", new javax.swing.AbstractAction() {
			@Override public void actionPerformed(java.awt.event.ActionEvent event) { dismiss.run(); }
		});
	}

	/**
	 * The document shortcuts live on the root pane's WHEN_IN_FOCUSED_WINDOW map and would act on the
	 * hidden sheet. Swing consults WHEN_ANCESTOR_OF_FOCUSED_COMPONENT first, so a no-op bound there
	 * swallows each key except the file-wide ones, Esc, and keys the view already binds itself.
	 */
	private void blockDocumentShortcuts(JComponent backstageView) {
		restoreDocumentShortcuts();
		InputMap documentMap = rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
		KeyStroke[] documentKeys = documentMap.allKeys();
		if (documentKeys == null) return;
		InputMap viewMap = backstageView.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
		KeyStroke escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
		for (KeyStroke key : documentKeys) {
			if (escape.equals(key) || FileWideShortcuts.isFileWide(documentMap.get(key)) || viewMap.get(key) != null) continue;
			viewMap.put(key, BLOCKED_DOCUMENT_SHORTCUT);
			blockedKeys.add(key);
		}
		if (blockedKeys.isEmpty()) return;
		blockedView = backstageView;
		backstageView.getActionMap().put(BLOCKED_DOCUMENT_SHORTCUT, new javax.swing.AbstractAction() {
			@Override public void actionPerformed(java.awt.event.ActionEvent event) { }
		});
	}

	private void restoreDocumentShortcuts() {
		if (blockedView != null) {
			InputMap viewMap = blockedView.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
			for (KeyStroke key : blockedKeys) viewMap.remove(key);
			blockedView.getActionMap().remove(BLOCKED_DOCUMENT_SHORTCUT);
		}
		blockedKeys.clear();
		blockedView = null;
	}

	@Override
	public void hide() {
		restoreDocumentShortcuts();
		if (overlay == null) return;
		layeredPane.removeComponentListener(resizeListener);
		layeredPane.remove(overlay);
		overlay = null;
		resizeListener = null;
		layeredPane.revalidate();
		layeredPane.repaint();
	}
}
