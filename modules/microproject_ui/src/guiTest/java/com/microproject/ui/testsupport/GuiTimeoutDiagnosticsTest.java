/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.job.Job;
import com.microproject.job.JobQueue;
import com.microproject.job.JobRunnable;

/** A failed wait names the running job, the open dialog, the logged cause and the place where the Swing thread is. */
class GuiTimeoutDiagnosticsTest {
	@Test
	void aTimedOutWaitNamesTheJobTheDialogTheWarningAndTheSwingStack() throws Exception {
		var queue = new JobQueue("diagnostics", false);
		var started = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		var job = new Job(queue, "saveProbe", "Saving...", false);
		job.addRunnable(new JobRunnable("probe save") {
			@Override public Object run() throws Exception {
				started.countDown();
				release.await();
				return null;
			}
		});
		var pane = new JOptionPane[1];
		try {
			queue.schedule(job);
			started.await();
			Logger.getLogger("com.microproject.runtime").log(Level.WARNING, "Project save failed",
				new java.nio.file.AccessDeniedException("probe.mpo"));
			SwingUtilities.invokeLater(() -> {
				pane[0] = new JOptionPane("a question blocks the step");
				pane[0].createDialog("probe question").setVisible(true);
			});
			GuiAcceptanceSupport.await(() -> GuiTimeoutDiagnostics.windows().contains("probe question"), "no dialog");

			String message = assertThrows(AssertionError.class, () -> GuiAcceptanceSupport.await(() -> false,
				"the save did not finish", () -> GuiTimeoutDiagnostics.describe(queue))).getMessage();

			assertTrue(message.startsWith("the save did not finish"), message);
			assertTrue(message.contains("executing=true") && message.contains("saveProbe["), message);
			assertTrue(message.contains("modal text=\"") && message.contains("a question blocks the step"), message);
			assertTrue(message.contains("java.nio.file.AccessDeniedException: probe.mpo"), message);
			assertTrue(message.contains("Swing thread: \n  AWT-EventQueue") && message.contains("java.awt.Dialog.show"), message);
			assertTrue(message.contains("GuiTimeoutDiagnosticsTest$1.run"), "the job's own stack is missing: " + message);
		} finally {
			release.countDown();
			SwingUtilities.invokeAndWait(() -> { if (pane[0] != null) SwingUtilities.getWindowAncestor(pane[0]).dispose(); });
			job.join(5_000L);
		}
	}
}
