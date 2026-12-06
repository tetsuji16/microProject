/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Graphics;
import java.awt.image.BufferedImage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.ui.view.views.CriticalChainBufferChartPanel;
import com.microproject.ui.view.views.CriticalChainGraphPanel;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Verifies the "empty file -> CCPM screen" flow does not throw.  An empty
 * project (no tasks, no resources, no applied CCPM plan) must reach the CCPM
 * status surfaces without a NullPointerException and must show the
 * "no applied plan" placeholder rather than crashing the dialog.
 */
class CriticalChainEmptyProjectViewTest {

	private static Project emptyProject() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("ccpm-empty", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName("Empty CCPM Project");
		// Deliberately no tasks, no resources, no baseline, no CCPM settings.
		return project;
	}

	/**
	 * Opens the dialog with {@code invokeLater} and disposes it from a timer. The dialog is modal on a
	 * real desktop, so opening it inside {@code invokeAndWait} would block until a person closes it.
	 */
	private static void showAndClose(Project project, CriticalChainStatusDialogBox.Surface surface)
			throws Exception {
		CountDownLatch done = new CountDownLatch(1);
		java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
		SwingUtilities.invokeLater(() -> {
			javax.swing.Timer closer = new javax.swing.Timer(500, e -> {
				for (java.awt.Window window : java.awt.Window.getWindows())
					if (window instanceof java.awt.Dialog && window.isShowing()) window.dispose();
			});
			closer.start();
			try {
				CriticalChainStatusDialogBox.show(null, project, surface);
			} catch (Throwable t) {
				failure.set(t);
			} finally {
				closer.stop();
				done.countDown();
			}
		});
		assertTrue(done.await(30, TimeUnit.SECONDS), "the dialog must open and close without a person");
		if (failure.get() != null) throw new AssertionError(failure.get());
	}

	@Test
	void emptyProjectAnalysisReturnsNoAppliedPlan() {
		Project project = emptyProject();
		CriticalChainService service = new CriticalChainService();
		// analysis() must return null for an unconfigured, empty project so the
		// dialog can show the "no applied plan" placeholder instead of crashing.
		assertNull(service.analysis(project), "analysis() must be null for an empty project");
	}

	@Test
	void bufferStatusDialogShowIsSafeOnEmptyProject() throws Exception {
		Project project = emptyProject();
		// In a headless environment show() must return without building the
		// JDialog (consistent with DocumentFrame.doCriticalChainDialog); on a
		// real desktop it opens the placeholder surface.  Either way it must
		// not throw for an empty project.  owner is null because a JFrame
		// cannot be constructed under headless().
		showAndClose(project, CriticalChainStatusDialogBox.Surface.BUFFER_STATUS);
	}

	@Test
	void networkDialogShowIsSafeOnEmptyProject() throws Exception {
		Project project = emptyProject();
		showAndClose(project, CriticalChainStatusDialogBox.Surface.NETWORK);
	}

	@Test
	void graphPanelRendersNullAnalysisWithoutException() {
		Project project = emptyProject();
		CriticalChainGraphPanel panel = new CriticalChainGraphPanel(project);
		assertDoesNotThrow(() -> panel.setAnalysis(null));
		BufferedImage image = new BufferedImage(200, 120, BufferedImage.TYPE_INT_ARGB);
		panel.setSize(200, 120);
		Graphics g = image.getGraphics();
		try {
			panel.paint(g);
		} finally {
			g.dispose();
		}
	}

	@Test
	void bufferChartPanelRendersNullAnalysisWithoutException() {
		Project project = emptyProject();
		CriticalChainBufferChartPanel panel = new CriticalChainBufferChartPanel(project);
		assertDoesNotThrow(() -> panel.setAnalysis(null, true));
		BufferedImage image = new BufferedImage(200, 120, BufferedImage.TYPE_INT_ARGB);
		panel.setSize(200, 120);
		Graphics g = image.getGraphics();
		try {
			panel.paint(g);
		} finally {
			g.dispose();
		}
	}
}
