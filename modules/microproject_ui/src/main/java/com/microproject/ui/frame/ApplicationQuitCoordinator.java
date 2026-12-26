/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import java.awt.Frame;
import java.awt.desktop.QuitResponse;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.SwingUtilities;

import com.microproject.job.Job;
import com.microproject.job.JobRunnable;
import com.microproject.model.task.ProjectFactory;

/**
 * Quits the application: admits one exit for all windows that share a portfolio, closes the
 * projects through the job queue, finishes recovery and answers the caller once.
 */
final class ApplicationQuitCoordinator {
	private static final Logger logger = Logger.getLogger(ApplicationQuitCoordinator.class.getName());

	private final GraphicManager manager;

	ApplicationQuitCoordinator(GraphicManager manager) {
		this.manager = manager;
	}

	enum QuitMode { WINDOW_CLOSE, MACOS_QUIT_BLOCKING, MACOS_QUIT_ASYNC }

	/** All managers sharing a portfolio share one in-flight exit. Only the EDT accesses this table. */
	private static final Map<ProjectFactory, QuitAttempt> ACTIVE_EXITS = new IdentityHashMap<>();

	private static final class QuitAttempt {
		private final QuitMode mode;
		private final QuitResponse response;
		private final AtomicBoolean unclaimed = new AtomicBoolean(true);
		private final AtomicBoolean finishing = new AtomicBoolean();
		private final CompletableFuture<Boolean> result = new CompletableFuture<>();

		private QuitAttempt(QuitMode mode, QuitResponse response) {
			this.mode = mode;
			this.response = response;
		}

		private boolean awaitResult() {
			boolean interrupted = false;
			try {
				for (;;) {
					try {
						return result.get();
					} catch (InterruptedException failure) {
						interrupted = true;
						// Only a request that has not started can be abandoned. An admitted
						// writer can still finish; do not report cancellation while it runs.
						if (unclaimed.compareAndSet(true, false)) {
							result.complete(false);
							return false;
						}
					} catch (ExecutionException unexpected) {
						throw new IllegalStateException("Could not observe the exit result", unexpected);
					}
				}
			} finally {
				if (interrupted) Thread.currentThread().interrupt();
			}
		}
	}

	boolean performExit(QuitMode mode, QuitResponse response) {
		Objects.requireNonNull(mode, "mode");
		if (mode == QuitMode.MACOS_QUIT_ASYNC) Objects.requireNonNull(response, "response");
		boolean edt = SwingUtilities.isEventDispatchThread();
		if (mode == QuitMode.MACOS_QUIT_BLOCKING && edt)
			throw new IllegalStateException("quitApplication must not wait on the EDT");

		var attempt = new QuitAttempt(mode, response);
		if (edt) startQuitAttempt(attempt);
		else SwingUtilities.invokeLater(() -> startQuitAttempt(attempt));
		return mode == QuitMode.MACOS_QUIT_BLOCKING ? attempt.awaitResult() : attempt.result.getNow(true);
	}

	private void startQuitAttempt(QuitAttempt attempt) {
		if (!attempt.unclaimed.compareAndSet(true, false)) return;
		QuitAttempt owner = ACTIVE_EXITS.get(manager.projectFactory);
		if (owner != null || manager.isCleanedUp()) {
			// Deliver at most one response for an OS token already attached to the owner.
			try {
				if (attempt.response != null && (owner == null || owner.response != attempt.response))
					attempt.response.cancelQuit();
			} finally {
				attempt.result.complete(false);
			}
			return;
		}
		ACTIVE_EXITS.put(manager.projectFactory, attempt); // Before any reentrant EDT modal prompt.
		try {
			if (!manager.finishInformationEdits()) {
				finishQuitAttempt(attempt, false);
				return;
			}
			Job operation = prepareQuitOperation(attempt);
			if (!operation.getJobQueue().trySchedule(operation))
				finishQuitAttempt(attempt, false);
		} catch (RuntimeException ex) {
			logger.log(Level.WARNING, "Could not start application quit", ex);
			finishQuitAttempt(attempt, false);
		}
	}

	private Job prepareQuitOperation(QuitAttempt attempt) {
		manager.finishDrawingTexts();
		var reachedExitFence = new AtomicBoolean();
		var completion = new JobRunnable("Local: closeProjects") {
			@Override public Object run() {
				reachedExitFence.set(true);
				return null;
			}
		};
		final boolean[] closeStatus = {false};
		Job job = manager.projectFactory.getPortfolio().getRemoveAllProjectsJob(completion, false, closeStatus, manager.documentClose.closeView);
		// The final runnable confirms the portfolio/workspace fence. Consume the
		// actual terminal callback, not a timeout or an unadmitted queue request.
		job.addCompletionRunnable(() -> finishQuitAttempt(attempt,
			reachedExitFence.get() && closeStatus[0] && !job.isCanceled() && job.getFailureException() == null));
		return job;
	}

	private void finishQuitAttempt(QuitAttempt attempt, boolean success) {
		if (!attempt.finishing.compareAndSet(false, true)) return;
		if (!success) {
			finishQuitOnEdt(attempt, false);
			return;
		}
		Thread.ofPlatform().daemon(true).name("microproject-exit-recovery").start(() -> {
			boolean recoveryFinished = false;
			try {
				manager.finalizeRecoveryForExit();
				recoveryFinished = true;
			} catch (RuntimeException failure) {
				logger.log(Level.WARNING, "Could not finish application recovery cleanup", failure);
			} finally {
				finishQuitOnEdt(attempt, recoveryFinished);
			}
		});
	}

	private void finishQuitOnEdt(QuitAttempt attempt, boolean success) {
		Runnable finish = () -> {
			boolean disposed = false;
			try {
				if (success) disposeFrame();
				if (attempt.mode == QuitMode.MACOS_QUIT_ASYNC) {
					if (success) attempt.response.performQuit();
					else attempt.response.cancelQuit();
				} else if (success && attempt.mode == QuitMode.WINDOW_CLOSE) {
					manager.terminateProcess();
				}
				disposed = success;
			} finally {
				ACTIVE_EXITS.remove(manager.projectFactory, attempt);
				attempt.result.complete(disposed);
			}
		};
		if (SwingUtilities.isEventDispatchThread()) finish.run();
		else SwingUtilities.invokeLater(finish);
	}

	private void disposeFrame() {
		Frame frame = manager.getFrame();
		if (frame != null) frame.dispose();
	}
}
