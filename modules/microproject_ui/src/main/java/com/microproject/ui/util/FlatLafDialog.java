/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import java.awt.Dialog;
import java.awt.Frame;
import java.awt.Window;

import javax.swing.JDialog;

/**
 * Application dialog whose root pane is created after FlatLaf is active and whose content is laid out
 * in the writing direction of the display language.
 */
public class FlatLafDialog extends JDialog {
	private static final long serialVersionUID = 1L;

	static {
		FlatLafSupport.ensureInitialized();
	}

	public FlatLafDialog() {
		super();
		LocaleOrientation.follow(this);
	}

	public FlatLafDialog(Frame owner, String title, boolean modal) {
		super(owner, title, modal);
		LocaleOrientation.follow(this);
	}

	public FlatLafDialog(Window owner, String title, Dialog.ModalityType modalityType) {
		super(owner, title, modalityType);
		LocaleOrientation.follow(this);
	}

	// The display language can change between construction, layout and a later showing.
	@Override
	public void pack() {
		LocaleOrientation.apply(this);
		super.pack();
	}

	@Override
	public void setVisible(boolean visible) {
		if (visible) LocaleOrientation.apply(this);
		super.setVisible(visible);
	}
}
