/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.util;

import java.io.File;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.formdev.flatlaf.util.SystemFileChooser;

/** The only place that creates native file dialogs, so that all of them are safe to close. */
public final class NativeFileDialogs {
	private static final Logger LOGGER = Logger.getLogger(NativeFileDialogs.class.getName());

	private NativeFileDialogs() {
	}

	/** Install only into the current FlatLaf theme; the native-dialog provider is untouched. */
	static void installWindowsSwingFallbackUi() {
		javax.swing.UIManager.getLookAndFeelDefaults().put("FileChooserUI",
			WindowsSwingFallbackFileChooserUI.class.getName());
	}

	public static SystemFileChooser create() {
		keepExplorerFrameLoaded();
		return new SystemFileChooser();
	}

	public static SystemFileChooser create(File directory) {
		keepExplorerFrameLoaded();
		return new SystemFileChooser(directory);
	}

	/**
	 * Keeps the Windows library behind the file dialogs in memory until the application ends.
	 * Each dialog runs on its own thread, and COM unloads the library when that thread ends. A
	 * background task of the dialog can still be running in it then, which ends the whole
	 * application with an access violation (#3071).
	 *
	 * @return whether the library is held; always false on other systems
	 */
	static boolean keepExplorerFrameLoaded() {
		return ExplorerFrame.HELD;
	}

	private static final class ExplorerFrame {
		static final boolean HELD = hold();

		private static boolean hold() {
			String windows = System.getenv("SystemRoot");
			if (windows == null || !System.getProperty("os.name", "").startsWith("Windows")) return false;
			try {
				System.load(new File(windows, "System32\\explorerframe.dll").getAbsolutePath());
				return true;
			} catch (UnsatisfiedLinkError | SecurityException unavailable) {
				LOGGER.log(Level.WARNING, "Could not keep the file dialog library loaded", unavailable);
				return false;
			}
		}
	}
}
