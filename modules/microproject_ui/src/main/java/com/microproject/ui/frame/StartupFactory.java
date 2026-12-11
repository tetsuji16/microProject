/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.frame;

import java.awt.Container;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.HashMap;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;


import com.microproject.ui.dialog.UpdateChecker;
import com.microproject.ui.util.DesktopBrowserLauncher;
import com.microproject.ui.util.SwingAlertPresenter;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.ui.util.SwingJobQueueUiProvider;
import com.microproject.ui.theme.LafManagerImpl;
import com.microproject.session.SessionFactory;
import com.microproject.util.Alert;
import com.microproject.util.BrowserControl;
import com.microproject.util.UiDispatch;
import com.microproject.job.JobQueueUiServices;
import com.microproject.node.transform.TransformParameterDialogServices;
import com.microproject.ui.dialog.TransformParameterDialog;
import com.microproject.util.DebugUtils;
import com.microproject.util.Environment;

@SuppressWarnings("deprecation")
public abstract class StartupFactory {
	private static final long COLD_CONFIGURATION_TIMEOUT_SECONDS = 30;
	static {
		Alert.setPresenter(new SwingAlertPresenter());
		BrowserControl.setBrowserLauncher(new DesktopBrowserLauncher());
		UiDispatch.setDispatcher(new SwingUiDispatcher());
		JobQueueUiServices.setProvider(new SwingJobQueueUiProvider());
		TransformParameterDialogServices.setProvider(() -> {
			TransformParameterDialog dialog = new TransformParameterDialog();
			return dialog::accept;
		});
	}
	protected String[] projectUrls=null;
	protected HashMap<String, Object> opts = null;

	protected StartupFactory() {
	}

	/**
	 * Used to test restoring of workspace to simulate applet restart
	 * @param old
	 * @return
	 */
	public GraphicManager restart(GraphicManager old) {
		return SwingUiDispatcher.callAndWait(() -> {
			RootPaneContainer con = (RootPaneContainer) old.getContainer();
			old.encodeWorkspace();
			AutoRecoveryManager recovery = old.handoffRecoveryForWorkspaceRebuild();
			boolean rebound = false;
			try {
				con.getContentPane().removeAll();
				GraphicManager replacement = instanceFromExistingSession((Container) con, recovery);
				rebound = true;
				return replacement;
			} finally {
				if (!rebound) recovery.stop();
			}
		});
	}

	public GraphicManager instanceFromExistingSession(Container container) {
		return instanceFromExistingSession(container, null);
	}

	private GraphicManager instanceFromExistingSession(Container container, AutoRecoveryManager retainedRecovery) {
		// isMemoryOk collects only when free memory is low; a forced full collection here
		// would only delay the first window.
		DebugUtils.isMemoryOk(true);

		final GraphicManager graphicManager = new GraphicManager(container, retainedRecovery);
		graphicManager.setRestartAction(() -> restart(graphicManager));
		SessionFactory.getInstance().setJobQueue(graphicManager.getJobQueue());
		graphicManager.initLookAndFeel();
		SwingUiDispatcher.runAndWait(() -> {
			graphicManager.beginInitialization();
			try {
				graphicManager.initView();
				graphicManager.rebindRestoredCollaborationHandlers();
			} finally {
				graphicManager.finishInitialization();
			}
			if (retainedRecovery != null)
				retainedRecovery.resumeAfterWorkspaceRebuild(graphicManager, graphicManager.getJobQueue());
		});
		return graphicManager;
	}

	/** Synchronous cold-start entry for callers that supply an already constructed container. */
	public GraphicManager instanceFromNewSession(Container container, boolean doWelcome) {
		return startNewDesktopSession(() -> container, doWelcome, () -> {});
	}

	/** The launcher supplies a frame only after process configuration has succeeded. */
	public GraphicManager startNewDesktopSession(Supplier<? extends Container> frameFactory, boolean doWelcome,
			Runnable configurationReady) {
		Objects.requireNonNull(frameFactory);
		Objects.requireNonNull(configurationReady);
		if (SwingUtilities.isEventDispatchThread())
			throw new IllegalStateException("Cold startup requires a non-EDT coordinator");
		Environment.setClientSide(true);
		awaitColdConfiguration();
		configurationReady.run();

		return completeColdUiStartup(() -> {
			GraphicManager newGraphicManager = new GraphicManager(frameFactory.get());
			newGraphicManager.setRestartAction(() -> restart(newGraphicManager));
			Environment.setUser(new com.microproject.user.DefaultUser());
			newGraphicManager.setConnected(true);
			newGraphicManager.initLookAndFeel();
			SessionFactory.getInstance().setJobQueue(newGraphicManager.getJobQueue());
			return newGraphicManager;
		}, gm -> {
			gm.beginInitialization();
			try {
				gm.initView();
				doStartupAction(gm, projectUrls, doWelcome);
				doPostInitView(gm.getContainer());
				UpdateChecker.checkInBackground(gm.getPreferences());
			} finally {
				gm.finishInitialization();
				activateStartupWindow(gm.getContainer());
			}
		});
	}

	/**
	 * Only the coordinator may cancel an unclaimed cold startup; only the EDT
	 * may claim and continue it. Once claimed, interruption cannot abandon it
	 * between frame construction and view initialization. This is not a
	 * rollback of failures thrown by construction or initialization.
	 */
	static <T> T completeColdUiStartup(Supplier<? extends T> construct, Consumer<? super T> initialize) {
		if (SwingUtilities.isEventDispatchThread())
			throw new IllegalStateException("Cold startup requires a non-EDT coordinator");
		if (Thread.currentThread().isInterrupted())
			throw coldUiInterrupted(new InterruptedException());

		ColdUiStartup<T> startup = new ColdUiStartup<>();
		SwingUtilities.invokeLater(() -> startup.claimAndConstruct(construct, initialize));
		return startup.awaitResult();
	}

	private enum ColdUiAdmission { QUEUED, CLAIMED, CANCELLED }

	private static final class ColdUiStartup<T> {
		private final AtomicReference<ColdUiAdmission> admission = new AtomicReference<>(ColdUiAdmission.QUEUED);
		private final CountDownLatch complete = new CountDownLatch(1);
		// Both fields are published to the coordinator by the completion latch.
		private T value;
		private Throwable failure;

		private void claimAndConstruct(Supplier<? extends T> construct, Consumer<? super T> initialize) {
			if (!admission.compareAndSet(ColdUiAdmission.QUEUED, ColdUiAdmission.CLAIMED)) return;
			try {
				T prepared = construct.get();
				// Keep the separate EDT turn. Once claimed, the EDT itself
				// owns posting this continuation, not the waiting coordinator.
				SwingUtilities.invokeLater(() -> {
					try {
						initialize.accept(prepared);
						value = prepared;
					} catch (Throwable error) {
						failure = error;
					} finally {
						complete.countDown();
					}
				});
			} catch (Throwable error) {
				failure = error;
				complete.countDown();
			}
		}

		private T awaitResult() {
			boolean interrupted = false;
			try {
				for (;;) {
					try {
						complete.await();
						break;
					} catch (InterruptedException interruption) {
						interrupted = true;
						if (admission.compareAndSet(ColdUiAdmission.QUEUED, ColdUiAdmission.CANCELLED))
							throw coldUiInterrupted(interruption);
						// An EDT that already claimed owns both phases. Wait
						// off the EDT for its actual result, then restore the flag.
					}
				}
				if (failure instanceof RuntimeException runtime) throw runtime;
				if (failure instanceof Error error) throw error;
				if (failure != null) throw new IllegalStateException("UI task failed", failure);
				return value;
			} finally {
				if (interrupted) Thread.currentThread().interrupt();
			}
		}
	}

	private static IllegalStateException coldUiInterrupted(InterruptedException interruption) {
		return new IllegalStateException("Interrupted before the UI claimed cold startup", interruption);
	}

	private void awaitColdConfiguration() {
		var load = new FutureTask<Void>(this::doLoadConfig, null);
		Thread.ofPlatform().daemon(true).name("loadConfig").start(load);
		try {
			load.get(COLD_CONFIGURATION_TIMEOUT_SECONDS, TimeUnit.SECONDS);
		} catch (InterruptedException interrupted) {
			load.cancel(true);
			Thread.currentThread().interrupt();
			throw new ColdConfigurationException("Interrupted while loading application configuration", interrupted);
		} catch (TimeoutException timeout) {
			load.cancel(true);
			throw new ColdConfigurationException("Timed out loading application configuration", timeout);
		} catch (ExecutionException failed) {
			throw new ColdConfigurationException("Could not load application configuration", failed.getCause());
		}
	}

	public static final class ColdConfigurationException extends RuntimeException {
		private static final long serialVersionUID = 1L;

		private ColdConfigurationException(String message, Throwable cause) {
			super(message, cause);
		}
	}

	/**
	 * Showing a frame does not guarantee that Windows activates it after the
	 * startup bootstrap.  Restore the native shell's foreground/focus state so
	 * the next physical Robot or user click is delivered to the ribbon window.
	 */
	private static void activateStartupWindow(Container container) {
		if (!(container instanceof Window window)) return;
		Runnable activate = () -> {
			if (!window.isDisplayable() || !window.isVisible()) return;
			window.setFocusableWindowState(true);
			if (!window.isAlwaysOnTop()) window.setAlwaysOnTop(true);
			window.toFront();
			window.requestFocus();
			window.requestFocusInWindow();
		};
		window.addWindowListener(new WindowAdapter() {
			@Override public void windowOpened(WindowEvent event) { activate.run(); }
		});
		SwingUtilities.invokeLater(activate);
		// Windows can reject the first foreground request while the launcher is
		// still handing off focus. Retry briefly without listening to
		// windowActivated (that event is emitted by requestFocus itself and would
		// recurse through DefaultFrameManager).
		javax.swing.Timer retry = new javax.swing.Timer(100, null);
		final int[] attempts = {0};
		retry.addActionListener(event -> {
			if (!window.isDisplayable() || !window.isVisible() || window.isActive() || ++attempts[0] >= 10) {
				((javax.swing.Timer) event.getSource()).stop();
				if (window.isDisplayable() && window.isVisible() && window.isAlwaysOnTop())
					window.setAlwaysOnTop(false);
				return;
			}
			activate.run();
		});
		retry.setInitialDelay(100);
		retry.start();
	}

	public void doLoadConfig() {
		com.microproject.configuration.Init.initialize();
	}
	public void doPostInitView(Container container) {
	}

	public void doStartupAction(final GraphicManager gm, final String[] projectUrls, final boolean welcome) {
		if (Environment.isClientSide()) {
			if (projectUrls!=null && projectUrls.length > 0) {
				// A desktop invocation may contain several file names.  Route all of
				// them through the same serial local-file flow as File/Open so every
				// requested project obtains its own registered document window.
				gm.openLocalProjectsSequentially(projectUrls);
			} else if (!gm.hasDesktopOpenRequests()) {
				gm.offerRecoveryAtStartup(recovered -> {
					if (recovered || gm.hasDesktopOpenRequests()) {
						return;
					}
					if (welcome&&!Environment.isPlugin()) {
						if (!true && !LafManagerImpl.isLafOk()) // for startup glitch - we don't want people to work until restarting.
							return;
						gm.doWelcomeDialog();
					}
					if (Environment.isPlugin()) gm.doNewProjectNoDialog(opts);
				});

			}
		}

	}


}

