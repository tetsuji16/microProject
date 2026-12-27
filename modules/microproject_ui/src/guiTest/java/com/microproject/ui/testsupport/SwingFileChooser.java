package com.microproject.ui.testsupport;

import java.awt.EventQueue;

import javax.swing.JFileChooser;

/**
 * Selects FlatLaf's Swing file chooser for a test. The first one of a run asks the Windows shell for
 * its folders on the event thread, and once in a while that takes longer than the time a test gives a
 * window to show (#3600). A test of what the chooser does must not depend on it, so the shell is asked
 * here, before the test clicks anything.
 */
public final class SwingFileChooser {
	private static boolean shellAsked;

	private SwingFileChooser() { }

	public static void select() throws Exception {
		System.setProperty("flatlaf.useSystemFileChooser", "false");
		if (EventQueue.isDispatchThread()) askShell();
		else EventQueue.invokeAndWait(SwingFileChooser::askShell);
	}

	private static void askShell() {
		if (shellAsked) return;
		new JFileChooser();
		shellAsked = true;
	}
}
