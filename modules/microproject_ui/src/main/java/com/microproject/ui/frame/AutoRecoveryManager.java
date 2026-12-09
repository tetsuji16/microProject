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

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.prefs.Preferences;

import java.awt.event.KeyEvent;

import javax.swing.JButton;
import javax.swing.JOptionPane;
import javax.swing.Timer;


import com.microproject.ui.shell.AutoSaveControl;
import com.microproject.application.AutoRecoveryStore;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.session.LocalSession;
import com.microproject.session.SaveOptions;
import com.microproject.job.Job;
import com.microproject.job.JobQueue;
import com.microproject.util.UiDispatch;
import com.microproject.ui.util.PopupDialogSupport;

/** Periodically writes complete, non-destructive recovery snapshots. */
final class AutoRecoveryManager implements AutoSaveControl {
	static final String ENABLED_PREFERENCE = "autoRecovery.enabled";
	static final String INTERVAL_MINUTES_PREFERENCE = "autoRecovery.intervalMinutes";
	static final int DEFAULT_INTERVAL_MINUTES = AutoSaveControl.DEFAULT_INTERVAL_MINUTES;
	static final int MINIMUM_INTERVAL_MINUTES = 1;
	static final int MAXIMUM_INTERVAL_MINUTES = 24 * 60;
	private static final Logger LOGGER = Logger.getLogger(AutoRecoveryManager.class.getName());

	private record Owner(GraphicManager manager, JobQueue queue) { }
	private enum LeaseDisposition { RELEASE, DISMISS, RETIRE }

	private final ProjectFactory projectFactory;
	private final Object ownerLock = new Object();
	private volatile Owner owner;
	private final Set<Job> admissions = Collections.newSetFromMap(new IdentityHashMap<>());
	private boolean awaitingReplacement;
	private boolean stopped;
	private final AutoRecoveryStore store;
	private final Preferences preferences;
	private final Set<Long> savesInProgress = ConcurrentHashMap.newKeySet();
	private final Object publicationLock = new Object();
	private final Object recoveryIoLock = new Object();
	private final java.util.Map<Long, Long> publicationEpochs = new java.util.HashMap<>();
	private boolean normalShutdown;
	private final java.util.Map<Long, java.util.Set<java.nio.file.Path>> ownedSnapshots = new java.util.HashMap<>();
	// Guarded by publicationLock. Receipt ownership is the loaded model object,
	// not a filename or a reused numeric ID. Store-issued leases identify the
	// exact old generations while this desktop session continues.
	private final Map<Project, Set<OfferCandidate>> recoveredLeases = new IdentityHashMap<>();
	private final Set<Project> confirmedRetirements = Collections.newSetFromMap(new IdentityHashMap<>());
	private final String recoverySeries = java.util.UUID.randomUUID().toString();
	private final ExecutorService recoveryExecutor;
	private final Timer timer;

	AutoRecoveryManager(ProjectFactory projectFactory, GraphicManager graphicManager) {
		this(projectFactory, graphicManager, AutoRecoveryStore.forCurrentUser(),
			Preferences.userNodeForPackage(AutoRecoveryManager.class));
	}

	AutoRecoveryManager(ProjectFactory projectFactory, GraphicManager graphicManager, AutoRecoveryStore store, Preferences preferences) {
		this(projectFactory, graphicManager, store, preferences, Executors.newSingleThreadExecutor(task -> {
			Thread thread = new Thread(task, "microProject-auto-recovery");
			thread.setDaemon(true);
			return thread;
		}));
	}

	AutoRecoveryManager(ProjectFactory projectFactory, GraphicManager graphicManager, AutoRecoveryStore store,
			Preferences preferences, ExecutorService executor) {
		this.projectFactory = projectFactory;
		owner = graphicManager == null ? null : new Owner(graphicManager, graphicManager.getJobQueue());
		this.store = store;
		this.preferences = preferences;
		recoveryExecutor = executor;
		timer = new Timer(recoveryDelayMillis(preferences.getInt(INTERVAL_MINUTES_PREFERENCE,
			DEFAULT_INTERVAL_MINUTES)), event -> saveDirtyProjects());
		timer.setRepeats(true);
		if (owner != null && isEnabled()) timer.start();
	}

	@Override
	public boolean isEnabled() {
		return preferences.getBoolean(ENABLED_PREFERENCE, true);
	}

	@Override
	public void setEnabled(boolean enabled) {
		preferences.putBoolean(ENABLED_PREFERENCE, enabled);
		synchronized (ownerLock) {
			if (enabled && owner != null) timer.restart();
			else timer.stop();
		}
		if (enabled) saveDirtyProjects();
	}

	void pauseForWorkspaceRebuild(GraphicManager previous) {
		synchronized (ownerLock) {
			if (owner == null || owner.manager() != previous || stopped)
				throw new IllegalStateException("The workspace does not own this recovery session");
			owner = null;
			awaitingReplacement = true;
			timer.stop();
			cancelWaitingAdmissions();
		}
	}

	void resumeAfterWorkspaceRebuild(GraphicManager replacement, JobQueue queue) {
		synchronized (ownerLock) {
			if (!awaitingReplacement || owner != null || stopped)
				throw new IllegalStateException("No recovery session is awaiting a workspace");
			owner = new Owner(replacement, queue);
			awaitingReplacement = false;
			if (isEnabled()) timer.restart();
		}
	}

	void stopForOwner(GraphicManager current) {
		synchronized (ownerLock) {
			if (owner != null && owner.manager() == current) stop();
		}
	}

	void stop() {
		synchronized (ownerLock) {
			if (stopped) return;
			stopped = true;
			owner = null;
			awaitingReplacement = false;
			timer.stop();
			cancelWaitingAdmissions();
			// An abandoned workspace is not a confirmed document close. Release
			// its borrowed leases without consuming recoverable generations.
			submitCleanup(() -> closeRecoveredLeases(false));
			// Do not interrupt a native export or file replacement already running.
			recoveryExecutor.shutdown();
		}
	}

	/** Must hold ownerLock; running writers already have their own completion path. */
	private void cancelWaitingAdmissions() {
		for (Job job : admissions) {
			if (!job.isAlive()) job.cancel();
		}
	}

	@SuppressWarnings("unchecked")
	void saveDirtyProjects() {
		Owner captured = owner;
		if (captured == null || !isEnabled()) return;
		Collection<Project> projects = projectFactory.getDirtyProjectList();
		for (Project project : projects) save(project, captured);
	}

	void discard(Project project) {
		if (project != null) discard(project.getUniqueId(), project);
	}

	void discard(long projectId) {
		discard(projectId, null);
	}

	private void discard(long projectId, Project ownerOfReceipt) {
		synchronized (publicationLock) {
			publicationEpochs.merge(projectId, 1L, Long::sum);
			if (recoveredLeases.containsKey(ownerOfReceipt)) confirmedRetirements.add(ownerOfReceipt);
			submitCleanup(() -> {
				Set<OfferCandidate> receipts;
				synchronized (publicationLock) {
					receipts = recoveredLeases.remove(ownerOfReceipt);
					confirmedRetirements.remove(ownerOfReceipt);
				}
				if (receipts != null) for (var receipt : receipts) finishLease(receipt, LeaseDisposition.RETIRE);
				java.util.Set<java.nio.file.Path> snapshots = ownedSnapshots.remove(projectId);
				if (snapshots != null) for (var snapshot : snapshots) store.discardGeneration(projectId, snapshot);
			});
		}
	}

	@FunctionalInterface
	private interface Cleanup { void run() throws IOException; }

	private void submitCleanup(Cleanup cleanup) {
		try {
			recoveryExecutor.execute(() -> {
				try { synchronized (recoveryIoLock) { cleanup.run(); } }
				catch (IOException ex) { LOGGER.log(Level.WARNING, "Could not clear recovery state", ex); }
			});
		} catch (RejectedExecutionException ex) {
			LOGGER.log(Level.WARNING, "Could not schedule recovery cleanup", ex);
		}
	}

	void offerRecoveryAtStartup(Consumer<Boolean> completed) {
		Owner captured = owner;
		if (captured == null) {
			javax.swing.SwingUtilities.invokeLater(() -> completed.accept(false));
			return;
		}
		try {
			recoveryExecutor.execute(() -> {
				if (owner != captured) return;
				try {
					store.cleanupOrphanGenerations(Instant.now(), AutoRecoveryStore.DEFAULT_RETENTION);
					offerNext(captured, new OfferQueue(store), false, completed);
				} catch (IOException ex) {
					LOGGER.log(Level.WARNING, "Could not inspect recovery snapshots", ex);
					finishStartupOffer(captured, false, completed, true);
				}
			});
		} catch (RejectedExecutionException ex) { finishStartupOffer(captured, false, completed, false); }
	}

	/** Shows a recovery snapshot's save time in the user's own zone and locale, not as a UTC ISO instant. */
	static String formatSavedAt(Instant savedAt) {
		return formatSavedAt(savedAt, Locale.getDefault(), ZoneId.systemDefault());
	}

	static String formatSavedAt(Instant savedAt, Locale locale, ZoneId zone) {
		return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
			.withLocale(locale).withZone(zone).format(savedAt);
	}

	record OfferCandidate(AutoRecoveryStore.Entry entry, AutoRecoveryStore.OfferLease lease) { }
	/** One startup scan, with bounded refresh when a scanned generation disappeared. */
	static final class OfferQueue {
		private final AutoRecoveryStore store;
		private java.util.Iterator<AutoRecoveryStore.Entry> entries;
		private final java.util.Set<AutoRecoveryStore.Entry> seen = new java.util.HashSet<>();
		private int refreshes;
		OfferQueue(AutoRecoveryStore store) throws IOException {
			this.store = store;
			entries = store.listRecoverable().iterator();
		}
		OfferCandidate next() throws IOException {
			while (entries.hasNext()) {
				var entry = entries.next();
				if (!seen.add(entry)) continue;
				var lease = store.tryOffer(entry);
				if (lease != null) return new OfferCandidate(entry, lease);
				if (!store.isCurrent(entry) && refreshes++ < 32)
					entries = store.listRecoverable().iterator();
			}
			return null;
		}
	}

	private void offerNext(Owner captured, OfferQueue queue, boolean recovered, Consumer<Boolean> completed) {
		if (owner != captured) return;
		try {
			OfferCandidate candidate = queue.next();
			if (candidate != null) {
				javax.swing.SwingUtilities.invokeLater(() -> presentOffer(captured, candidate, queue, recovered, completed));
				return;
			}
		} catch (IOException ex) {
			LOGGER.log(Level.WARNING, "Could not claim recovery snapshot", ex);
			finishStartupOffer(captured, recovered, completed, true);
			return;
		}
		finishStartupOffer(captured, recovered, completed, false);
	}

	private void presentOffer(Owner captured, OfferCandidate candidate, OfferQueue queue,
			boolean recovered, Consumer<Boolean> completed) {
		if (owner != captured) {
			finishOffer(captured, candidate, queue, recovered, null, false, completed);
			return;
		}
		AutoRecoveryStore.Entry entry = candidate.entry();
		String title = entry.displayName() == null ? UsabilityStrings.text("recovery.untitled") : entry.displayName();
		String message = java.text.MessageFormat.format(UsabilityStrings.text("recovery.prompt"), title,
			formatSavedAt(entry.savedAt()));
		Object[] options = { withMnemonic(UsabilityStrings.text("recovery.recover"), KeyEvent.VK_R),
			withMnemonic(UsabilityStrings.text("recovery.discard"), KeyEvent.VK_D),
			withMnemonic(UsabilityStrings.text("recovery.later"), KeyEvent.VK_L) };
		int choice;
		try {
			choice = PopupDialogSupport.showOptionDialog(captured.manager().getFrame(), message,
				UsabilityStrings.text("recovery.title"), JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
				null, options, options[0], JOptionPane.CLOSED_OPTION);
		} catch (RuntimeException ex) {
			LOGGER.log(Level.WARNING, "Could not present recovery offer", ex);
			finishOffer(captured, candidate, queue, recovered, null, false, completed);
			return;
		}
		if (owner == captured && choice == 0) {
			try {
				captured.manager().loadRecoveryDocument(entry, loaded ->
					finishOffer(captured, candidate, queue, recovered, loaded, false, completed));
				return;
			} catch (RuntimeException ex) {
				LOGGER.log(Level.WARNING, "Could not start recovery load", ex);
			}
		}
		finishOffer(captured, candidate, queue, recovered, null, owner == captured && choice == 1, completed);
	}

	private void finishOffer(Owner captured, OfferCandidate candidate, OfferQueue queue,
			boolean recovered, Project loaded, boolean discard, Consumer<Boolean> completed) {
		// Called by the load's actual EDT completion. Capture exact ownership
		// before a rebuild can postpone worker tasks; a late or mismatched
		// result may not adopt or consume the original generation.
		boolean release;
		synchronized (ownerLock) {
			release = owner != captured || !retainRecoveredGeneration(loaded, candidate);
		}
		boolean accepted = recovered || loaded != null;
		try {
			recoveryExecutor.execute(() -> {
				if (release && !finishLease(candidate, discard ? LeaseDisposition.DISMISS : LeaseDisposition.RELEASE)) {
					finishStartupOffer(captured, accepted, completed, true);
					return;
				}
				if (discard || loaded != null) offerNext(captured, queue, accepted, completed);
				else finishStartupOffer(captured, accepted, completed, false);
			});
		} catch (RejectedExecutionException ex) {
			if (release) {
				Thread cleanup = new Thread(() -> finishLease(candidate, LeaseDisposition.RELEASE), "microProject-recovery-lease-cleanup");
				cleanup.setDaemon(true);
				cleanup.start();
			}
			finishStartupOffer(captured, accepted, completed, false);
		}
	}

	/** Retains an actually loaded owner's receipt, never a same-ID substitute. */
	boolean retainRecoveredGeneration(Project loaded, OfferCandidate candidate) {
		if (loaded == null || !loaded.isGroupDirty() || loaded.getUniqueId() != candidate.entry().projectId()
				|| projectFactory.findFromId(loaded.getUniqueId()) != loaded) return false;
		synchronized (publicationLock) {
			if (normalShutdown) return false;
			recoveredLeases.computeIfAbsent(loaded, ignored -> new java.util.HashSet<>()).add(candidate);
			return true;
		}
	}

	private void finishStartupOffer(Owner captured, boolean recovered, Consumer<Boolean> completed, boolean error) {
		javax.swing.SwingUtilities.invokeLater(() -> {
			if (owner != captured) return;
			if (error) {
				JOptionPane.showMessageDialog(captured.manager().getFrame(), UsabilityStrings.text("recovery.error"),
					UsabilityStrings.text("recovery.title"), JOptionPane.WARNING_MESSAGE);
			}
			if (owner == captured) completed.accept(recovered);
		});
	}

	private boolean finishLease(OfferCandidate receipt, LeaseDisposition disposition) {
		// The exact receipt is consumed while the OS lease is still held.
		// Shared or noncanonical archive bytes are never deleted.
		try (var lease = receipt.lease()) {
			switch (disposition) {
				case RELEASE -> { }
				case DISMISS -> lease.complete();
				case RETIRE -> lease.retireRecoveredGeneration();
			}
		} catch (IOException ex) {
			LOGGER.log(Level.WARNING, "Could not close recovery offer", ex);
			return false;
		}
		return true;
	}

	private void closeRecoveredLeases(boolean normal) {
		Map<Project, Set<OfferCandidate>> receipts;
		Set<Project> confirmed = Collections.newSetFromMap(new IdentityHashMap<>());
		synchronized (publicationLock) {
			receipts = new IdentityHashMap<>(recoveredLeases);
			confirmed.addAll(confirmedRetirements);
			recoveredLeases.clear();
			confirmedRetirements.clear();
		}
		receipts.forEach((project, candidates) -> {
			boolean retire = normal && (confirmed.contains(project) || !project.isGroupDirty());
			for (var candidate : candidates) finishLease(candidate, retire ? LeaseDisposition.RETIRE : LeaseDisposition.RELEASE);
		});
	}

	@Override
	public int getIntervalMinutes() {
		return Math.clamp(preferences.getInt(INTERVAL_MINUTES_PREFERENCE, DEFAULT_INTERVAL_MINUTES),
			MINIMUM_INTERVAL_MINUTES, MAXIMUM_INTERVAL_MINUTES);
	}

	@Override
	public void setIntervalMinutes(int requestedMinutes) {
		int minutes = Math.clamp(requestedMinutes, MINIMUM_INTERVAL_MINUTES, MAXIMUM_INTERVAL_MINUTES);
		preferences.putInt(INTERVAL_MINUTES_PREFERENCE, minutes);
		int delayMillis = recoveryDelayMillis(minutes);
		timer.setDelay(delayMillis);
		timer.setInitialDelay(delayMillis);
		synchronized (ownerLock) {
			if (owner != null && isEnabled()) timer.restart();
		}
	}

	/** Converts a user preference to a Swing-safe bounded delay. */
	static int recoveryDelayMillis(int requestedMinutes) {
		int minutes = Math.clamp(requestedMinutes, MINIMUM_INTERVAL_MINUTES, MAXIMUM_INTERVAL_MINUTES);
		return Math.toIntExact(TimeUnit.MINUTES.toMillis(minutes));
	}

	void completeNormalShutdown() {
		synchronized (publicationLock) { normalShutdown = true; }
		// Existing quit callers perform this on their completion worker. Wait for
		// any publication already in progress before removing recovery metadata.
		try {
			synchronized (recoveryIoLock) {
				closeRecoveredLeases(true);
				for (var owned : ownedSnapshots.entrySet())
					for (var snapshot : owned.getValue()) store.discardGeneration(owned.getKey(), snapshot);
				ownedSnapshots.clear();
			}
		} catch (IOException ex) {
			LOGGER.log(Level.WARNING, "Could not clear recovery state after normal shutdown", ex);
		}
	}

	private static JButton withMnemonic(String label, int keyEvent) {
		JButton button = new JButton(label);
		button.setMnemonic(keyEvent);
		return button;
	}

	private void save(Project project, Owner captured) {
		if (project == null) {
			return;
		}
		long projectId = project.getUniqueId();
		long epoch;
		synchronized (publicationLock) {
			if (owner != captured || normalShutdown || !beginSave(projectId)) return;
			epoch = publicationEpochs.getOrDefault(projectId, 0L);
		}
		try {
			recoveryExecutor.execute(() -> saveOnWorker(project, projectId, epoch, captured));
		} catch (RejectedExecutionException ex) {
			// stop() may race with a timer event.  A rejected task must not leave
			// the project permanently claimed for a recovery save.
			completeSave(projectId);
			LOGGER.log(Level.FINE, "Recovery save skipped after shutdown", ex);
		}
	}

	/** Builds and schedules the complete save job away from the Swing EDT. */
	private void saveOnWorker(Project project, long projectId, long epoch, Owner captured) {
		java.util.concurrent.atomic.AtomicBoolean released = new java.util.concurrent.atomic.AtomicBoolean();
		java.util.concurrent.atomic.AtomicBoolean publicationStarted = new java.util.concurrent.atomic.AtomicBoolean();
		Runnable release = () -> { if (released.compareAndSet(false, true)) completeSave(projectId); };
		try {
			if (owner != captured) {
				release.run();
				return;
			}
			// Read the model inside the mutation barrier: the job builder updates
			// project dates and must not interleave with an in-flight EDT command.
			String originalFileName = com.microproject.transaction.ProjectMutationState.coordinated(project::getFileName);
			// Always MPO, whatever the source format: only its writer detects an edit
			// made during the snapshot.  POD snapshots from earlier versions still open.
			java.nio.file.Path snapshotPath = store.newSnapshotPath(projectId, true);
			SaveOptions options = new SaveOptions();
			options.setLocal(true);
			options.setSaveAs(true);
			options.setRecoverySnapshot(true);
			options.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
			options.setFileName(snapshotPath.toString());
			options.setPostSaving(new Consumer<Object>() { public void accept(Object ignored) {
					// LocalSession invokes postSaving from a Swing completion runnable.
					// Metadata is file I/O too, so keep it off the EDT (especially for
					// MPO snapshots, whose replacement may otherwise stall repainting).
					String projectName = project.getName();
					publicationStarted.set(true);
					recordSnapshotAsync(projectId, projectName, originalFileName, snapshotPath, epoch, release);
				}
			});
			// Building the job updates project dates; never interleave that with an
			// in-flight EDT model command on this worker thread.
			Job job = com.microproject.transaction.ProjectMutationState.coordinated(
					() -> projectFactory.getSaveProjectJob(project, options));
			if (job == null) {
				release.run();
				return;
			}
			// A successful job keeps the claim until its metadata is published.
			// The post-saving callback schedules publication before job completion.
			job.addCompletionRunnable(() -> {
				synchronized (ownerLock) { admissions.remove(job); }
				releaseAfterCompletion(publicationStarted, job, release);
			});
			// JobQueue admission on the UI thread reserves the key and hands
			// blocking execution to its scheduler. A worker must never hold
			// ownerLock while waiting for a native load/save critical section.
			javax.swing.SwingUtilities.invokeLater(() -> admitRecoveryJob(captured, job, release));
		} catch (RuntimeException | IOException ex) {
			// Covers job construction and queue admission failures.  If admission
			// succeeded, Job's completion callback owns the release; this path is
			// only reached before that callback can run.
			release.run();
			LOGGER.log(Level.WARNING, "Could not save recovery snapshot", ex);
		}
	}

	private void admitRecoveryJob(Owner captured, Job job, Runnable release) {
		synchronized (ownerLock) {
			if (owner != captured || job.getJobQueue() != captured.queue() || !UiDispatch.isDispatchThread()) {
				release.run();
				return;
			}
			admissions.add(job);
			try {
				if (captured.queue().trySchedule(job)) return;
			} catch (RuntimeException ex) {
				LOGGER.log(Level.WARNING, "Could not schedule recovery snapshot", ex);
			}
			admissions.remove(job);
			release.run();
		}
	}

	/**
	 * Completion hook for one recovery save. The post-saving callback hands the
	 * release to {@link #recordSnapshotAsync}; this hook covers the paths where
	 * it never ran, including a successful job that produced no snapshot (for
	 * example a save target with no runnable). Without it the project stayed
	 * claimed and every later {@link #beginSave} returned false (issue #1858).
	 */
	static void releaseAfterCompletion(java.util.concurrent.atomic.AtomicBoolean publicationStarted,
			com.microproject.job.Job job, Runnable release) {
		if (publicationStarted.get()) return;
		if (job.getFailureException() == null && !job.isCanceled() && !job.isInterrupted())
			LOGGER.fine("Recovery save completed without publishing a snapshot; releasing its claim");
		release.run();
	}

	void recordSnapshotAsync(long projectId, String projectName, String originalFileName,
			java.nio.file.Path snapshotPath, long epoch, Runnable release) {
		try {
			recoveryExecutor.execute(() -> {
				try {
					synchronized (recoveryIoLock) {
						boolean current;
						synchronized (publicationLock) {
							current = !normalShutdown && publicationEpochs.getOrDefault(projectId, 0L) == epoch;
						}
						if (current) {
							store.recordCompletedSnapshot(projectId, projectName, originalFileName, Instant.now(), snapshotPath, recoverySeries);
							ownedSnapshots.computeIfAbsent(projectId, ignored -> new java.util.HashSet<>()).add(snapshotPath);
						} else {
							java.nio.file.Files.deleteIfExists(snapshotPath);
						}
					}
				} catch (IOException ex) {
					LOGGER.log(Level.WARNING, "Could not record recovery snapshot", ex);
				} finally {
					release.run();
				}
			});
		} catch (RuntimeException ex) {
			// The callback can arrive after shutdown. Do not leave its unadvertised
			// snapshot behind, and never perform deletion on the Swing callback.
			Thread cleanup = new Thread(() -> {
				try { java.nio.file.Files.deleteIfExists(snapshotPath); }
				catch (IOException failure) { LOGGER.log(Level.WARNING, "Could not remove unpublished snapshot", failure); }
				finally { release.run(); }
			}, "microProject-recovery-late-cleanup");
			cleanup.setDaemon(true);
			cleanup.start();
			LOGGER.log(Level.WARNING, "Could not schedule recovery metadata", ex);
		}
	}

	/** Atomically claims a project for one in-flight recovery save. */
	boolean beginSave(long projectId) {
		return savesInProgress.add(projectId);
	}

	/** Releases a recovery-save claim after success or failure. */
	void completeSave(long projectId) {
		synchronized (publicationLock) {
			savesInProgress.remove(projectId);
			publicationLock.notifyAll();
		}
	}
}
