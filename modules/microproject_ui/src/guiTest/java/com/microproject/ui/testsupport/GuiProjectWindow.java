/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Dialog;
import java.awt.Frame;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.SwingUtilities;

import com.microproject.job.JobQueue;
import com.microproject.model.task.Project;
import com.microproject.session.SessionFactory;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.ui.util.SwingFileChooserProvider;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.util.Environment;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiServices;

/**
 * A real main window showing one project, opened the way the ribbon acceptance tests need it, and
 * closed with every process-wide setting it changed restored.
 */
public final class GuiProjectWindow implements AutoCloseable {
	/** The thread {@code UiDispatch} uses when no UI dispatcher is installed. */
	private static final String BACKGROUND_DISPATCH_THREAD_PREFIX = "microproject-callback-dispatch-";

	private final MainRibbonFrame window;
	private final GraphicManager manager;
	private final Project project;
	private final Robot robot;
	private final boolean previousNewLook;
	private final RibbonDisplayMode previousDisplayMode;
	private final UiServices.FileChooserProvider previousFileChooser;
	private final String previousSystemChooserProperty;
	private final AtomicInteger chooserFileNameCalls;
	private final AtomicInteger chooserFileNamesCalls;
	private final JobQueue previousSessionJobQueue;

	private GuiProjectWindow(MainRibbonFrame window, GraphicManager manager, Project project, Robot robot,
		boolean newLook, RibbonDisplayMode displayMode,
		UiServices.FileChooserProvider previousFileChooser, String previousSystemChooserProperty,
		AtomicInteger chooserFileNameCalls, AtomicInteger chooserFileNamesCalls, JobQueue previousSessionJobQueue) {
		this.window = window;
		this.manager = manager;
		this.project = project;
		this.robot = robot;
		this.previousNewLook = newLook;
		this.previousDisplayMode = displayMode;
		this.previousFileChooser = previousFileChooser;
		this.previousSystemChooserProperty = previousSystemChooserProperty;
		this.chooserFileNameCalls = chooserFileNameCalls;
		this.chooserFileNamesCalls = chooserFileNamesCalls;
		this.previousSessionJobQueue = previousSessionJobQueue;
	}

	/** Opens the main window on {@code project} and waits until its task table shows. */
	public static GuiProjectWindow open(Project project) throws Exception {
		// The product installs this in StartupFactory before it shows a window, so the fixture must
		// install it too: the Job callbacks that publish the title, tabs and chrome then run on the
		// EDT, as they do in the application.
		UiDispatch.setDispatcher(new SwingUiDispatcher());
		try {
			return openWindow(project);
		} catch (Exception | Error failure) {
			UiDispatch.setDispatcher(null);
			throw failure;
		}
	}

	private static GuiProjectWindow openWindow(Project project) throws Exception {
		boolean newLook = Environment.isNewLook();
		RibbonDisplayMode displayMode = RibbonDisplayPreferences.load();
		UiServices.FileChooserProvider previousFileChooser = UiServices.getFileChooserProvider();
		String previousSystemChooserProperty = System.getProperty("flatlaf.useSystemFileChooser");
		JobQueue previousSessionJobQueue = SessionFactory.getInstance().getLocalSession().getJobQueue();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		SwingFileChooser.select();
		Environment.setNewLook(true);

		MainRibbonFrame[] frame = new MainRibbonFrame[1];
		GraphicManager[] manager = new GraphicManager[1];
		SwingUtilities.invokeAndWait(() -> {
			for (Window candidate : Window.getWindows()) {
				if (candidate instanceof MainRibbonFrame) candidate.dispose();
			}
			frame[0] = new MainRibbonFrame("microProject ribbon command acceptance", null);
			manager[0] = new GraphicManager(frame[0]);
			// StartupFactory wires the application's LocalSession to the active manager's queue.
			// A standalone ribbon fixture must follow that same initialization path for file commands.
			SessionFactory.getInstance().setJobQueue(manager[0].getJobQueue());
			frame[0].setGraphicManager(manager[0]);
			manager[0].initView();
			manager[0].addProjectFrame(project);
			frame[0].setSize(1600, 700);
			frame[0].setLocationByPlatform(true);
			frame[0].setAlwaysOnTop(true);
			frame[0].setVisible(true);
			frame[0].toFront();
			frame[0].requestFocus();
		});
		// FlatLaf installs its provider while the first frame initializes.
		// Attach the counters afterwards so first-use and warm runs see the same calls.
		SwingFileChooserProvider swingChooser = new SwingFileChooserProvider();
		AtomicInteger chooserFileNameCalls = new AtomicInteger();
		AtomicInteger chooserFileNamesCalls = new AtomicInteger();
		UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
			@Override public String chooseFileName(boolean save, String selectedFileName, Object parent) {
				chooserFileNameCalls.incrementAndGet();
				return swingChooser.chooseFileName(save, selectedFileName, parent);
			}
			@Override public List<String> chooseFileNames(boolean save, String selectedFileName, Object parent) {
				chooserFileNamesCalls.incrementAndGet();
				return swingChooser.chooseFileNames(save, selectedFileName, parent);
			}
		});
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		GuiProjectWindow opened = new GuiProjectWindow(frame[0], manager[0], project, robot, newLook,
			displayMode, previousFileChooser, previousSystemChooserProperty, chooserFileNameCalls,
			chooserFileNamesCalls, previousSessionJobQueue);
		GuiAcceptanceSupport.await(() -> frame[0].isShowing() && manager[0].getCurrentFrame() != null
			&& manager[0].getCurrentFrame().getActiveSpreadSheet() != null, "the main window did not show its project");
		opened.activate();
		// Pin only while activating the fixture. A pinned primary otherwise covers a normal
		// secondary project window and receives clicks meant for that window's ribbon.
		SwingUtilities.invokeAndWait(() -> frame[0].setAlwaysOnTop(false));
		return opened;
	}

	public MainRibbonFrame window() {
		return window;
	}

	public GraphicManager manager() {
		return manager;
	}

	public Project project() {
		return project;
	}

	public Robot robot() {
		return robot;
	}

	/** The chooser that was installed before this window replaced it. */
	public UiServices.FileChooserProvider previousFileChooser() {
		return previousFileChooser;
	}

	public AtomicInteger chooserFileNameCalls() {
		return chooserFileNameCalls;
	}

	public AtomicInteger chooserFileNamesCalls() {
		return chooserFileNamesCalls;
	}

	/** Clicks the title bar so the window owns the keyboard focus. */
	public void activate() throws Exception {
		Rectangle[] bounds = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> bounds[0] = window.isShowing()
			? new Rectangle(window.getLocationOnScreen(), window.getSize()) : null);
		java.awt.Point target = new java.awt.Point(bounds[0].x + Math.min(40, bounds[0].width / 2), bounds[0].y + 12);
		if (coveredByAnotherWindow(target)) {
			// A second project's window can cascade over this title-bar point; the click
			// would then land on that window and leave this one behind it.
			SwingUtilities.invokeAndWait(window::toFront);
			robot.waitForIdle();
			GuiAcceptanceSupport.await(() -> !coveredByAnotherWindowUnchecked(target),
				"another window still covers " + target + " after bringing this project window to the front");
		}
		robot.mouseMove(target.x, target.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
		if (Boolean.getBoolean("microproject.gui.focusedRibbonMatrix"))
			SwingUtilities.invokeAndWait(() -> recordFocusedRibbonWindow("activate"));
	}

	/** Record actual focus and geometry, not only requested scale or runner dimensions. */
	private void recordFocusedRibbonWindow(String stage) {
		var focus = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
		var configuration = window.getGraphicsConfiguration();
		System.out.println("focused-ribbon " + stage + ": active=" + window.isActive()
			+ ", focusOwner=" + (focus == null ? "none" : focus.getClass().getName())
			+ ", focusInWindow=" + (focus != null && SwingUtilities.isDescendingFrom(focus, window))
			+ ", windowBounds=" + window.getBounds() + ", screenBounds=" + configuration.getBounds()
			+ ", actualTransform=" + configuration.getDefaultTransform());
	}

	private boolean coveredByAnotherWindowUnchecked(java.awt.Point point) {
		try {
			return coveredByAnotherWindow(point);
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(interrupted);
		} catch (Exception failure) {
			throw new IllegalStateException(failure);
		}
	}

	/** Whether a showing window above this one in z-order contains the screen point. */
	private boolean coveredByAnotherWindow(java.awt.Point point) throws Exception {
		boolean[] covered = new boolean[1];
		SwingUtilities.invokeAndWait(() -> {
			if (window.isActive()) return;
			for (Window candidate : Window.getWindows()) {
				if (candidate == window || !candidate.isShowing() || !(candidate instanceof Frame || candidate instanceof Dialog))
					continue;
				if (new Rectangle(candidate.getLocationOnScreen(), candidate.getSize()).contains(point)
						&& (candidate.isActive() || candidate.isFocused())) {
					covered[0] = true;
					return;
				}
			}
		});
		return covered[0];
	}

	@Override
	public void close() throws Exception {
		try {
			SwingUtilities.invokeAndWait(() -> {
				if (Boolean.getBoolean("microproject.gui.focusedRibbonMatrix")) recordFocusedRibbonWindow("close");
				for (Window candidate : Window.getWindows()) {
					if (candidate != window && candidate.isShowing() && (candidate instanceof Dialog || candidate instanceof Frame)) {
						candidate.dispose();
					}
				}
				manager.cleanUp();
				window.dispose();
			});
			SessionFactory.getInstance().setJobQueue(previousSessionJobQueue);
			RibbonDisplayPreferences.save(previousDisplayMode);
			Environment.setNewLook(previousNewLook);
			UiServices.setFileChooserProvider(previousFileChooser);
			if (previousSystemChooserProperty == null) System.clearProperty("flatlaf.useSystemFileChooser");
			else System.setProperty("flatlaf.useSystemFileChooser", previousSystemChooserProperty);
		} finally {
			// Restore the process-wide default even when the teardown above failed.
			UiDispatch.setDispatcher(null);
		}
		assertUiCallbacksRanOnTheDispatchThread();
	}

	/**
	 * Fails the test when a UI callback ran on {@code UiDispatch}'s background thread. The product
	 * installs {@link com.microproject.ui.util.SwingUiDispatcher} at startup, so a fixture that leaves
	 * the default dispatcher in place drives Swing on a thread the application never uses and its
	 * assertions no longer describe the shipped behaviour.
	 */
	private static void assertUiCallbacksRanOnTheDispatchThread() {
		GuiRunRecorder.Session recorder = GuiRunRecorder.current();
		if (recorder.directory() == null) return; // nothing is recording this run
		int violations = recorder.countOnThread("edt-violation", BACKGROUND_DISPATCH_THREAD_PREFIX);
		assertEquals(0, violations, "UI callbacks ran on " + BACKGROUND_DISPATCH_THREAD_PREFIX
			+ "* " + violations + " time(s) instead of the EDT; install SwingUiDispatcher for the test window"
			+ " (recorded in " + recorder.directory() + ")");
	}
}
