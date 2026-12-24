/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.util;

import java.awt.GraphicsEnvironment;
import java.io.File;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import com.formdev.flatlaf.util.SystemFileChooser;

/** A native dialog that is closed while Windows still fills it must not end the application (#3071). */
@EnabledOnOs(OS.WINDOWS)
class NativeFileDialogCloseGuiAcceptanceTest {
	/** The crash depends on timing: without the fix, two of three runs of this test ended the JVM. */
	private static final int DIALOGS = 60;
	private static final int WM_CLOSE = 0x10;

	@Test
	void closingManyFileDialogsKeepsTheApplicationRunning() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for native dialogs.");
		Linker linker = Linker.nativeLinker();
		SymbolLookup user32 = SymbolLookup.libraryLookup("user32.dll", Arena.global());
		MethodHandle findWindow = linker.downcallHandle(user32.find("FindWindowW").orElseThrow(),
			FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
		MethodHandle postMessage = linker.downcallHandle(user32.find("PostMessageW").orElseThrow(),
			FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT,
				ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG));
		String title = "microProject dialog close test " + ProcessHandle.current().pid();
		MemorySegment nativeTitle = Arena.global().allocateFrom(title, StandardCharsets.UTF_16LE);
		// Not user.home, which the GUI tests point at an empty folder: the crash needs a folder Windows has to fill.
		File profile = new File(System.getenv("USERPROFILE"));
		AtomicReference<Throwable> failure = new AtomicReference<>();
		JFrame[] owner = new JFrame[1];
		SwingUtilities.invokeAndWait(() -> {
			owner[0] = new JFrame("native dialog close test");
			owner[0].setSize(300, 200);
			owner[0].setVisible(true);
		});
		try {
			Random random = new Random(1);
			for (int dialog = 0; dialog < DIALOGS && failure.get() == null; dialog++) {
				AtomicBoolean open = new AtomicBoolean(true);
				int shownMillis = random.nextInt(400);
				// Only the window with this test's own title is closed; no key or click is sent.
				Thread closer = new Thread(() -> {
					try {
						while (open.get()) {
							long window = (long) findWindow.invokeExact(MemorySegment.NULL, nativeTitle);
							if (window != 0) {
								Thread.sleep(shownMillis);
								int posted = (int) postMessage.invokeExact(window, WM_CLOSE, 0L, 0L);
							}
							Thread.sleep(20);
						}
					} catch (Throwable problem) {
						failure.set(problem);
					}
				}, "native dialog closer");
				closer.start();
				SwingUtilities.invokeAndWait(() -> {
					SystemFileChooser chooser = NativeFileDialogs.create(profile);
					chooser.setDialogTitle(title);
					chooser.showOpenDialog(owner[0]);
				});
				open.set(false);
				closer.join();
			}
		} finally {
			SwingUtilities.invokeAndWait(owner[0]::dispose);
		}
		if (failure.get() != null) throw new AssertionError("could not close the native dialog", failure.get());
	}
}
