/*******************************************************************************
 * MIT License
 * Copyright (c) 2027 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import javax.swing.JComboBox;

/** Display and tooltip both derive from the current document privacy state of the item. */
final class CcpmNavigationComboBox<E> extends JComboBox<E> {
	private static final long serialVersionUID = 1L;
	CcpmNavigationComboBox() {
		setToolTipText(" "); // register with ToolTipManager, never cache sensitive text
	}
	@Override public String getToolTipText() {
		Object item = getSelectedItem();
		return item == null ? null : item.toString();
	}
	void refreshPrivacyDisplay() {
		hidePopup();
		javax.swing.ToolTipManager.sharedInstance().mouseExited(new java.awt.event.MouseEvent(this,
			java.awt.event.MouseEvent.MOUSE_EXITED, 0L, 0, -1, -1, 0, false));
		repaint();
	}
}
