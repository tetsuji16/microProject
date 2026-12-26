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
package com.microproject.collaboration;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.microproject.collaboration.CollaborationMetadataStore.Metadata;
import com.microproject.collaboration.CollaborationMetadataStore.UserRecord;
import com.microproject.i18n.Messages;
import com.microproject.model.task.Project;
import com.microproject.session.FileHelper.NativeArchiveStamp;
import com.microproject.model.task.Task;
import com.microproject.session.FileHelper;
import com.microproject.util.SafeObjectInput;
import com.microproject.workspace.WorkspaceSetting;
import com.microproject.util.OpenProjectFileIdentity;
import com.microproject.util.RetirableFileLock;

public class CollaborationSession {
	private static final Logger logger = Logger.getLogger(CollaborationSession.class.getName());
	private static final long POLL_INTERVAL_MS = 2000L;
	private static final long HEARTBEAT_INTERVAL_MS = 5000L;
	private static final long AUTO_RELOAD_SETTLE_MS = 1500L;
	// Detaching a frame/model happens before collaboration's accepted-close
	// worker finishes. Its selected sidecar must remain reserved during that gap.
	private static final Set<CollaborationSession> OPEN_SIDECAR_OWNERS = ConcurrentHashMap.newKeySet();

	public static final int SAVE_CANCEL = 0;
	public static final int SAVE_PROCEED = 1;
	public static final int SAVE_AS_COPY = 2;
	public static final long CLOSE_OPERATION_WAIT_TIMEOUT_MS = 3000L;

	public interface ExternalProjectReloadHandler {
		void reload(Project project);
	}

	private final Project project;
	// The original filename still locates the sidecar and local workspace. Only data
	// detection and reads use the immutable path actually opened by this session.
	private final File projectFile;
	private final File projectDataFile;
	private final OpenProjectFileIdentity boundProjectFileIdentity;
	private final CollaborationMetadataStore store;
	private final SelectedSidecarIdentity selectedSidecar;
	private final AtomicInteger metadataPollsInFlight = new AtomicInteger();
	private volatile boolean sidecarFinalizerFinished;
	private final TaskLockManager lockManager;
	private final String userKey;
	private final String displayName;
	private final String clientInstanceId;
	private final Map<Long, ProjectMergeService.TaskState> lockBaselineStates = new LinkedHashMap<Long, ProjectMergeService.TaskState>();
	private final Map<Long, Long> lockBaselineGenerations = new LinkedHashMap<Long, Long>();
	private final Map<Long, Long> lostLockBaselineGenerations = new LinkedHashMap<Long, Long>();
	private volatile ExternalProjectReloadHandler externalReloadHandler;
	private volatile Consumer<String> externalChangeNoticeHandler;
	private volatile ScheduledExecutorService poller;
	private final Object stateLock = new Object();
	private final Object lifecycleLock = new Object();
	private final AtomicReference<Object> operationGateToken = new AtomicReference<Object>();
	private final AtomicLong workspaceSaveGeneration = new AtomicLong();
	private final AtomicLong workspaceFallbackDurableGeneration = new AtomicLong();
	private final AtomicLong workspaceLastSuccessfulGeneration = new AtomicLong();
	private final AtomicLong workspaceConflictNoticeGeneration = new AtomicLong();
	private volatile LongSupplier workspaceSaveClock = System::currentTimeMillis;
	private volatile java.util.function.LongConsumer workspaceFallbackStagedHook = generation -> { };
	private final ThreadLocal<Object> acquisitionBatchToken = new ThreadLocal<Object>();
	private final AtomicBoolean stopFinalizationStarted = new AtomicBoolean();
	private final CompletableFuture<Void> stopFinalization = new CompletableFuture<Void>();
	private volatile boolean stopDeferredUntilOperationCompletes;
	private boolean closeWaitOwnsFinalization;
	private volatile boolean stopFinalizationAbandoned;
	private volatile long lastKnownProjectModified;
	private volatile long lastKnownProjectLength;
	private volatile KnownMetadataState lastKnownMetadataState;
	private volatile boolean externalChangePending;
	private boolean externalRefreshFailureWarned;
	private volatile boolean externalChangeWarned;
	private volatile boolean externalReloadRequested;
	private volatile boolean pendingExternalReload;
	private volatile boolean workspaceFallbackAmbiguous;
	private volatile boolean workspaceBaselineKnown;
	private volatile String workspaceBaselinePayload;
	private volatile long pendingExternalReloadModified;
	private volatile long pendingExternalReloadLength;
	private volatile long pendingExternalReloadDetectedAt;
	private volatile long lastHeartbeatAt;
	private volatile boolean projectStatsRefreshPending;
	private volatile boolean stopped;
	private final AtomicReference<ClosePreparation> closePreparation = new AtomicReference<>();

	public CollaborationSession(Project project, String fileName, String userKey) {
		this(project, fileName, userKey, new CollaborationMetadataStore(fileName == null ? null : new File(fileName)));
	}

	CollaborationSession(Project project, String fileName, String userKey, CollaborationMetadataStore store) {
		this(project, fileName, userKey, store, true);
	}

	private CollaborationSession(Project project, String fileName, String userKey, CollaborationMetadataStore store,
			boolean readInitialStats) {
		this.project = project;
		this.projectFile = fileName == null ? null : new File(fileName);
		this.boundProjectFileIdentity = project == null ? null : project.getOpenedFileIdentity();
		this.projectDataFile = boundProjectFileIdentity == null ? projectFile : boundProjectFileIdentity.path().toFile();
		this.userKey = CollaborationUserIdentity.normalize(userKey);
		this.displayName = this.userKey;
		this.clientInstanceId = UUID.randomUUID().toString();
		this.store = store;
		this.selectedSidecar = SelectedSidecarIdentity.capture(store.getSidecarFile().getPath());
		this.lockManager = new TaskLockManager(store, this.userKey, this.displayName, this.clientInstanceId, true,
				() -> !stopped, this::isTaskAcquisitionAllowed);
		if (readInitialStats) refreshKnownFileStats();
	}

	/** Persists the detached workspace from a verified first native write without starting a session. */
	public static void publishFirstNativeCloseWorkspace(NativeArchiveStamp archive, String userKey,
			WorkspaceSetting workspace) {
		if (!archive.isCurrent()) return;
		var identity = OpenProjectFileIdentity.capture(archive.path().toString());
		if (identity == null) return;
		var store = new CollaborationMetadataStore(archive.path().toFile());
		store.beginClosing();
		new CollaborationSession(null, archive.path().toString(), userKey, store, false)
			.saveWorkspace(workspace, true, new FirstWorkspaceTarget(archive, identity));
	}

	private record FirstWorkspaceTarget(NativeArchiveStamp archive, OpenProjectFileIdentity identity) {}

	private boolean firstWorkspaceTargetChanged(FirstWorkspaceTarget target) {
		return target != null && (!target.archive().isCurrent()
			|| sidecarReservedByAnotherOpenFile(selectedSidecar, target.identity()));
	}

	public OpenProjectFileIdentity getBoundProjectFileIdentity() {
		return boundProjectFileIdentity;
	}

	/** An active session for this exact model and cached file identity; does not read the filesystem. */
	public boolean isActiveBindingFor(Project model, OpenProjectFileIdentity file) {
		return project == model && !stopped && poller != null
			&& file != null && file.equals(boundProjectFileIdentity);
	}

	public static boolean sidecarReservedByAnotherOpenFile(SelectedSidecarIdentity sidecar, OpenProjectFileIdentity requested) {
		for (CollaborationSession owner : OPEN_SIDECAR_OWNERS) {
			if (!sidecar.matches(owner.selectedSidecar) || requested.equals(owner.boundProjectFileIdentity))
				continue;
			// A timed-out close can abandon its finalizer altogether. Once its
			// in-flight operation is gone, it no longer owns this process admission.
			if (!owner.releaseSelectedSidecarIfSettled())
				return true;
		}
		return false;
	}

	/**
	 * Sidecar paths of stopped sessions whose close work or last metadata poll has not finished yet.
	 * Until then the session may still hold a file beside its project, which on Windows keeps the
	 * folder from being deleted. Sessions of open projects are not listed.
	 */
	public static java.util.List<String> stoppedSessionsStillHoldingFiles() {
		java.util.List<String> pending = new java.util.ArrayList<>();
		for (CollaborationSession owner : OPEN_SIDECAR_OWNERS) {
			if (owner.stopped && !owner.releaseSelectedSidecarIfSettled())
				pending.add(owner.getSidecarFileName());
		}
		return pending;
	}

	private boolean releaseSelectedSidecarIfSettled() {
		if (!sidecarFinalizerFinished
				&& (!stopFinalizationAbandoned || operationGateToken.get() != null || lockManager.hasPendingOperations()))
			return false;
		// Read the in-flight count after establishing that stopping has begun.
		// A later poll can enter the counter but will observe stopped before any I/O.
		if (metadataPollsInFlight.get() != 0)
			return false;
		OPEN_SIDECAR_OWNERS.remove(this);
		return true;
	}

	boolean ownsSidecarReservationForTests() {
		return OPEN_SIDECAR_OWNERS.contains(this);
	}

	private File verifiedProjectDataFile() {
		if (boundProjectFileIdentity == null) return projectDataFile;
		return boundProjectFileIdentity.equals(OpenProjectFileIdentity.capture(projectDataFile.getPath()))
			? projectDataFile : null;
	}

	public static CollaborationSession create(Project project, String fileName, String userKey) {
		if (project == null || fileName == null || !CollaborationMetadataStore.isMpoCollaborationCandidate(fileName)) {
			return null;
		}
		File sidecarFile = CollaborationMetadataStore.buildSidecarFile(new File(fileName));
		File sidecarParent = sidecarFile.getParentFile();
		if (sidecarParent != null && (!sidecarParent.exists() || !sidecarParent.canWrite())) {
			return null;
		}
		try {
			return new CollaborationSession(project, fileName, userKey);
		} catch (RuntimeException e) {
			logger.log(Level.FINE, "Collaboration metadata is unavailable for " + fileName, e);
			return null;
		}
	}

	public void start() {
		synchronized (lifecycleLock) {
			if (stopped || poller != null) return;
			registerUser();
			Metadata initial = store.load();
			captureWorkspaceBaseline(initial);
			refreshKnownState(initial);
			ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(
					Thread.ofPlatform().daemon(true).name("microproject-collaboration-" + clientInstanceId).factory());
			poller = scheduler;
			if (boundProjectFileIdentity != null)
				OPEN_SIDECAR_OWNERS.add(this);
			scheduler.scheduleAtFixedRate(() -> runGuardedPoll(CollaborationSession.this::poll),
					POLL_INTERVAL_MS, POLL_INTERVAL_MS, TimeUnit.MILLISECONDS);
		}
	}

	private void captureWorkspaceBaseline(Metadata metadata) {
		UserWorkspaceState state = metadata == null ? null : metadata.getPerUserWorkspace().get(userKey);
		workspaceBaselinePayload = state == null ? null : state.getWorkspacePayload();
		workspaceBaselineKnown = true;
	}

	/**
	 * Runs one scheduled poll without letting a failure escape to the
	 * scheduler.  An uncaught exception suppresses every later execution of a
	 * periodic task, which would silently stop heartbeats and lock renewal for
	 * the rest of the session (issue #946).  JVM-level errors still propagate.
	 */
	static void runGuardedPoll(Runnable poll) {
		try {
			poll.run();
		} catch (VirtualMachineError fatal) {
			throw fatal;
		} catch (Throwable failure) {
			logger.log(Level.WARNING, "Collaboration poll failed; polling continues", failure);
		}
	}

	/**
	 * Reserves admission for an attempted document close without stopping polling,
	 * releasing leases, or retiring the existing session. The ticket may always
	 * be released without stopping the session.
	 */
	public ClosePreparation beginClosePreparation() {
		ClosePreparation ticket = new ClosePreparation();
		if (stopped || !closePreparation.compareAndSet(null, ticket)) return null;
		if (!stopped) return ticket;
		ticket.close();
		return null;
	}

	public final class ClosePreparation implements AutoCloseable {
		private ClosePreparation() {}

		/** In-flight refreshes and task-lock operations must leave before accepting close. */
		public boolean isReady() {
			return closePreparation.get() == this && !stopped && operationGateToken.get() == null
				&& !lockManager.hasPendingOperations();
		}

		/** Waits only on the close worker, while the original document and session are still active. */
		public boolean awaitReady(long timeoutMillis, BooleanSupplier canceled) {
			if (com.microproject.util.UiDispatch.isDispatchThread())
				throw new IllegalStateException("Collaboration close preparation must run off the event thread");
			if (timeoutMillis < 0L) throw new IllegalArgumentException("timeoutMillis must not be negative");
			long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
			while (!canceled.getAsBoolean() && closePreparation.get() == this && !stopped) {
				if (isReady()) return true;
				long remaining = deadline - System.nanoTime();
				if (remaining <= 0L) break;
				try {
					TimeUnit.NANOSECONDS.sleep(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(20)));
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
					break;
				}
			}
			return false;
		}

		@Override
		public void close() {
			closePreparation.compareAndSet(this, null);
		}
	}

	/** Ends the session, whether or not it got as far as starting.  Failures never block closing the project. */
	public void stop() {
		synchronized (lifecycleLock) {
			if (stopped) return;
			stopDeferredUntilOperationCompletes = true;
			stopped = true;
		}
		ScheduledExecutorService runningPoller = poller;
		poller = null;
		if (runningPoller != null) runningPoller.shutdown();
		if (operationGateToken.get() != null) {
			if (operationGateToken.get() == null) finishStop(true);
			return;
		}
		finishStop(false);
	}

	/** Stops collaboration and waits for any in-flight guarded operation off the EDT. */
	public boolean stopAndAwaitClose(long timeoutMillis) {
		if (com.microproject.util.UiDispatch.isDispatchThread()) {
			throw new IllegalStateException("Collaboration close must be coordinated by a background job");
		}
		if (timeoutMillis < 0L) throw new IllegalArgumentException("timeoutMillis must not be negative");
		ScheduledExecutorService runningPoller;
		synchronized (lifecycleLock) {
			if (stopFinalizationAbandoned) return false;
			if (!stopped) {
				stopDeferredUntilOperationCompletes = true;
				stopped = true;
			}
			closeWaitOwnsFinalization = !stopFinalizationStarted.get();
			runningPoller = poller;
			poller = null;
		}
		if (runningPoller != null) runningPoller.shutdown();

		long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
		while (operationGateToken.get() != null) {
			long remaining = deadline - System.nanoTime();
			if (remaining <= 0L) {
				synchronized (lifecycleLock) {
					if (operationGateToken.get() != null && !stopFinalizationStarted.get()) {
						stopFinalizationAbandoned = true;
						closeWaitOwnsFinalization = false;
						return false;
					}
				}
				break;
			}
			try {
				long sleepMillis = Math.max(1L, Math.min(20L,
						java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(remaining)));
				Thread.sleep(sleepMillis);
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
				synchronized (lifecycleLock) {
					if (operationGateToken.get() != null && !stopFinalizationStarted.get()) {
						stopFinalizationAbandoned = true;
						closeWaitOwnsFinalization = false;
						return false;
					}
				}
				break;
			}
		}

		boolean runCloseFinalizer;
		synchronized (lifecycleLock) {
			if (stopFinalizationAbandoned) return false;
			if (operationGateToken.get() != null) return false;
			if (System.nanoTime() >= deadline && !stopFinalizationStarted.get()) {
				stopFinalizationAbandoned = true;
				closeWaitOwnsFinalization = false;
				releaseSelectedSidecarIfSettled();
				return false;
			}
			closeWaitOwnsFinalization = false;
			runCloseFinalizer = stopFinalizationStarted.compareAndSet(false, true);
		}
		if (runCloseFinalizer) runStopFinalizer(false);
		if (runCloseFinalizer) return !stopFinalization.isCompletedExceptionally();
		long remaining = deadline - System.nanoTime();
		try {
			if (remaining <= 0L && !stopFinalization.isDone()) return false;
			stopFinalization.get(Math.max(0L, remaining), java.util.concurrent.TimeUnit.NANOSECONDS);
			return true;
		} catch (java.util.concurrent.TimeoutException timeout) {
			return false;
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			return false;
		} catch (java.util.concurrent.ExecutionException failure) {
			logger.log(Level.WARNING, "Collaboration session cleanup failed during project close", failure.getCause());
			return false;
		}
	}

	private void finishStop(boolean deferred) {
		synchronized (lifecycleLock) {
			if (stopFinalizationAbandoned || closeWaitOwnsFinalization || operationGateToken.get() != null
					|| !stopFinalizationStarted.compareAndSet(false, true)) return;
		}
		runStopFinalizer(deferred);
	}

	private void runStopFinalizer(boolean deferred) {
		Runnable finalizer = () -> {
			try {
				try {
					performStopFinalization();
				} finally {
					// An old polling cycle may still own metadata work even after
					// the exact close worker finishes. It releases the reservation on exit.
					sidecarFinalizerFinished = true;
					releaseSelectedSidecarIfSettled();
				}
				stopFinalization.complete(null);
			} catch (Throwable failure) {
				stopFinalization.completeExceptionally(failure);
				logger.log(Level.WARNING, "Collaboration session cleanup failed", failure);
			}
		};
		if (deferred) {
			Thread worker = new Thread(finalizer, "microproject-collaboration-close-" + clientInstanceId);
			worker.setDaemon(true);
			worker.start();
		} else {
			finalizer.run();
		}
	}

	private void performStopFinalization() {
		store.beginClosing();
		WorkspaceSetting closingWorkspace = project == null ? null : project.getCollaborationWorkspace();
		boolean workspaceSaved = saveWorkspace(closingWorkspace, true);
		try {
			lockManager.releaseAll();
		} catch (RuntimeException e) {
			logger.log(Level.WARNING, "Collaboration locks could not be released; leases will expire", e);
		} finally {
				synchronized (lockBaselineStates) {
					lockBaselineStates.clear();
					lockBaselineGenerations.clear();
					lostLockBaselineGenerations.clear();
				}
		}
		boolean unregistered = false;
		try {
			store.mutate(metadata -> CollaborationMetadataStore.removeSession(metadata, userKey, clientInstanceId, System.currentTimeMillis()));
			unregistered = true;
		} catch (RuntimeException e) {
			logger.log(Level.WARNING, "Collaboration session metadata could not be unregistered; artifacts stay in place", e);
		}
		if (workspaceSaved && unregistered) {
			LocalWorkspaceStore localWorkspaces = projectFile == null ? null : new LocalWorkspaceStore(projectFile, userKey);
			if (closingWorkspace == null && localWorkspaces != null && localWorkspaces.hasAnyFallback()) {
				throw new IllegalStateException("A local workspace fallback is pending; shared artifacts were retained");
			}
			removeProjectArtifacts();
		}
		if (!workspaceSaved) throw new IllegalStateException("The latest collaboration workspace could not be saved; shared files were retained");
	}

	void awaitStopFinalizationForTests() {
		stopFinalization.join();
	}

	void setWorkspaceSaveClockForTests(LongSupplier clock) {
		workspaceSaveClock = Objects.requireNonNull(clock);
	}

	void setWorkspaceFallbackStagedHookForTests(java.util.function.LongConsumer hook) {
		workspaceFallbackStagedHook = Objects.requireNonNull(hook);
	}

	private void clearSupersededFallbackIfSafe(LocalWorkspaceStore localWorkspaceStore, long generation) throws java.io.IOException {
		if (workspaceFallbackDurableGeneration.get() > generation) {
			localWorkspaceStore.clearFallbacksForSessionThrough(clientInstanceId, generation);
		}
	}

	private void markWorkspaceConflict(long generation) {
		while (true) {
			if (generation < workspaceLastSuccessfulGeneration.get()) return;
			long current = workspaceConflictNoticeGeneration.get();
			if (current >= generation) return;
			if (!workspaceConflictNoticeGeneration.compareAndSet(current, generation)) continue;
			if (generation < workspaceLastSuccessfulGeneration.get())
				workspaceConflictNoticeGeneration.compareAndSet(generation, 0L);
			return;
		}
	}

	private void clearWorkspaceConflictThrough(long generation) {
		workspaceLastSuccessfulGeneration.accumulateAndGet(generation, Math::max);
		workspaceConflictNoticeGeneration.updateAndGet(conflict -> conflict <= generation ? 0L : conflict);
		workspaceFallbackAmbiguous = false;
	}

	/** Leaves nothing beside the project once no other user needs it (issue #967). */
	private void removeProjectArtifacts() {
		if (projectFile == null) return;
		try {
			LocalWorkspaceStore workspaces = new LocalWorkspaceStore(projectFile, userKey);
			store.retireIfSoleUser(userKey, clientInstanceId, workspaces::save);
		} catch (RuntimeException e) {
			logger.log(Level.WARNING, "Collaboration files stay beside " + projectFile, e);
		}
		Path saveMarker = projectFile.toPath().resolveSibling(projectFile.getName() + ".lock");
		while (Files.isRegularFile(saveMarker) && !RetirableFileLock.retireIfUnheld(saveMarker)) {
			if (!store.pauseWhileClosing()) {
				logger.log(Level.WARNING, "The save marker stays beside {0}: it stayed in use while it closed", projectFile);
				return;
			}
		}
	}

	private void registerUser() {
		registerUser(true);
	}

	private void registerUser(boolean refreshKnownState) {
		if (stopped) return;
		store.mutate(metadata -> {
			if (stopped) return;
			CollaborationMetadataStore.upsertSession(metadata, userKey, displayName, clientInstanceId, System.currentTimeMillis());
			store.refreshProjectStats(metadata, verifiedProjectDataFile());
		});
		if (refreshKnownState) {
			refreshKnownState(store.load());
		}
	}

	private void poll() {
		pollAt(System.currentTimeMillis());
	}

	/** Runs one change-detection cycle at the supplied time for deterministic package tests. */
	void pollAt(long now) {
		metadataPollsInFlight.incrementAndGet();
		try {
			if (projectFile != null && !stopped)
				pollLiveSession(now);
		} finally {
			if (metadataPollsInFlight.decrementAndGet() == 0 && stopped)
				releaseSelectedSidecarIfSettled();
		}
	}

	private void pollLiveSession(long now) {
		if (projectStatsRefreshPending) {
			refreshProjectStatsIfPending();
		}
		if (now - lastHeartbeatAt >= HEARTBEAT_INTERVAL_MS) {
			reconcileLostLockBaselines(lockManager.renewAll());
			lastHeartbeatAt = now;
			registerUser(false);
		}
		File data = verifiedProjectDataFile();
		// A missing or newly redirected physical pathname is not an observed revision
		// of the opened document. Keep the last baseline until that data path returns.
		if (data == null) return;
		long projectModified = data.exists() ? data.lastModified() : 0L;
		long projectLength = data.exists() ? data.length() : 0L;
		Metadata metadata = store.load();
		KnownMetadataState currentMetadataState = KnownMetadataState.capture(metadata, userKey, clientInstanceId);

		boolean projectChanged;
		boolean metadataChanged;
		boolean shouldRequestReload = false;

		synchronized (stateLock) {
			projectChanged = projectModified != lastKnownProjectModified || projectLength != lastKnownProjectLength;
			metadataChanged = !currentMetadataState.equals(lastKnownMetadataState);
			if (pendingExternalReload) {
				if (!isPendingProjectStable(projectModified, projectLength)) {
					rememberPendingExternalReload(projectModified, projectLength, now);
					return;
				}
				if (canAutoReloadExternalProject() && now - pendingExternalReloadDetectedAt >= AUTO_RELOAD_SETTLE_MS) {
					shouldRequestReload = true;
				} else if (!canAutoReloadExternalProject()) {
					clearPendingExternalReload();
				}
			}
			if (!shouldRequestReload) {
				if (projectChanged) {
					markExternalProjectChanged(projectModified, projectLength, now);
					return;
				}
				if (metadataChanged) {
					markExternalMetadataChanged();
					if (metadataChanged && !externalChangeWarned) {
						externalChangeWarned = true;
						String message = Messages.getString("Message.externallyUpdated");
						Consumer<String> noticeHandler = externalChangeNoticeHandler;
						if (noticeHandler == null) {
							logger.warning(message);
						} else {
							noticeHandler.accept(message);
						}
					}
				}
				refreshKnownState(projectModified, projectLength, currentMetadataState);
			}
		}

		if (shouldRequestReload) {
			requestExternalProjectReload(projectModified, projectLength, currentMetadataState);
		}
	}

	private void markExternalProjectChanged(long projectModified, long projectLength, long now) {
		synchronized (stateLock) {
			externalChangePending = true;
			rememberPendingExternalReload(projectModified, projectLength, now);
		}
	}

	private void markExternalMetadataChanged() {
		synchronized (stateLock) {
			externalChangePending = true;
		}
	}

	private boolean isPendingProjectStable(long projectModified, long projectLength) {
		synchronized (stateLock) {
			return projectModified == pendingExternalReloadModified && projectLength == pendingExternalReloadLength;
		}
	}

	private boolean canAutoReloadExternalProject() {
		return project != null
			&& externalReloadHandler != null
			&& !externalReloadRequested;
	}

	private void requestExternalProjectReload(long projectModified, long projectLength, KnownMetadataState currentMetadataState) {
		ExternalProjectReloadHandler handler;
		synchronized (stateLock) {
			externalReloadRequested = true;
			clearPendingExternalReload();
			refreshKnownState(projectModified, projectLength, currentMetadataState);
			resetExternalChangeState(false);
			handler = externalReloadHandler;
		}
		if (handler != null) {
			handler.reload(project);
		}
	}

	private void refreshKnownFileStats() {
		if (projectFile != null)
			refreshKnownState(store.load());
	}

	private void refreshKnownState(Metadata metadata) {
		File data = verifiedProjectDataFile();
		if (data == null && boundProjectFileIdentity != null) return;
		long projectModified = data != null && data.exists() ? data.lastModified() : 0L;
		long projectLength = data != null && data.exists() ? data.length() : 0L;
		refreshKnownState(projectModified, projectLength, KnownMetadataState.capture(metadata, userKey, clientInstanceId));
	}

	private void refreshKnownState(long projectModified, long projectLength, KnownMetadataState metadataState) {
		synchronized (stateLock) {
			lastKnownProjectModified = projectModified;
			lastKnownProjectLength = projectLength;
			lastKnownMetadataState = metadataState;
		}
	}

	private void rememberPendingExternalReload(long projectModified, long projectLength, long detectedAt) {
		synchronized (stateLock) {
			pendingExternalReload = true;
			pendingExternalReloadModified = projectModified;
			pendingExternalReloadLength = projectLength;
			pendingExternalReloadDetectedAt = detectedAt;
		}
	}

	private void clearPendingExternalReload() {
		synchronized (stateLock) {
			pendingExternalReload = false;
			pendingExternalReloadModified = 0L;
			pendingExternalReloadLength = 0L;
			pendingExternalReloadDetectedAt = 0L;
		}
	}

	private void rememberLockBaseline(Task task, boolean replace, long generation) {
		if (task == null) {
			return;
		}
		Long taskId = Long.valueOf(task.getUniqueId());
		synchronized (lockBaselineStates) {
			if (lostLockBaselineGenerations.containsKey(taskId) && lockBaselineStates.containsKey(taskId)) {
				lockBaselineGenerations.put(taskId, Long.valueOf(generation));
				lostLockBaselineGenerations.put(taskId, Long.valueOf(generation));
				return;
			}
			if (!replace && lockBaselineStates.containsKey(taskId)) {
				lockBaselineGenerations.put(taskId, Long.valueOf(generation));
				return;
			}
			ProjectMergeService.TaskState state = ProjectMergeService.TaskState.capture(task);
			if (state != null) {
				lockBaselineStates.put(taskId, state);
				lockBaselineGenerations.put(taskId, Long.valueOf(generation));
			} else {
				lockBaselineStates.remove(taskId);
				lockBaselineGenerations.remove(taskId);
			}
		}
	}

	private void refreshLockBaselines() {
		for (Long taskId : lockManager.getLocalLocks()) {
			Long generation = lockManager.getHeldGeneration(taskId.longValue());
			if (generation == null) continue;
			Task task = project == null ? null : project.findByUniqueId(taskId.longValue());
			ProjectMergeService.TaskState state = ProjectMergeService.TaskState.capture(task);
			synchronized (lockBaselineStates) {
				if (state != null) {
					lockBaselineStates.put(taskId, state);
					lockBaselineGenerations.put(taskId, generation);
				}
				else {
					lockBaselineStates.remove(taskId);
					lockBaselineGenerations.remove(taskId);
					lostLockBaselineGenerations.remove(taskId);
				}
			}
		}
	}

	/**
	 * Reserve the next editor without retaining the operation gate while the current editor
	 * commits. Closing an unused reservation compensates only its own new lease generation.
	 */
	public TaskEditorReservation reserveTaskEditor(Task task) {
		Objects.requireNonNull(task, "task");
		Object token = acquireOperationGate();
		acquisitionBatchToken.set(token);
		try {
			var outcome = acquireTaskLock(task);
			return outcome.acquired ? new TaskEditorReservation(task.getUniqueId(), outcome) : null;
		} finally {
			acquisitionBatchToken.remove();
			releaseOperationGate(token);
		}
	}

	public final class TaskEditorReservation implements AutoCloseable {
		private final long taskId;
		private final TaskLockManager.AcquireOutcome outcome;
		private boolean retained;
		private boolean closed;

		private TaskEditorReservation(long taskId, TaskLockManager.AcquireOutcome outcome) {
			this.taskId = taskId;
			this.outcome = outcome;
		}

		/** A destination editor has actually opened; keep its normal edit lease. */
		public void retain() { retained = true; }

		@Override public void close() {
			if (closed) return;
			closed = true;
			if (!retained && outcome.newlyAcquired)
				releaseNewlyAcquiredLocks(Map.of(taskId, outcome.generation));
		}
	}

	/** Acquires a task lock without showing UI; suitable for background sync. */
	public boolean tryAcquireTaskLock(Task task) {
		Object token = acquireOperationGate();
		acquisitionBatchToken.set(token);
		try {
			return acquireTaskLock(task).acquired;
		} finally {
			acquisitionBatchToken.remove();
			releaseOperationGate(token);
		}
	}

	private TaskLockManager.AcquireOutcome acquireTaskLock(Task task) {
		if (task == null) return new TaskLockManager.AcquireOutcome(true, false, false, 0L);
		try {
			TaskLockManager.AcquireOutcome outcome = lockManager.acquireWithStatus(task.getUniqueId());
			if (!outcome.acquired && outcome.confirmedFailure) {
				markBaselineLostIfNotNewer(Long.valueOf(task.getUniqueId()), outcome.generation);
			} else if (outcome.acquired && outcome.newlyAcquired) {
				rememberLockBaseline(task, true, outcome.generation);
			} else if (outcome.acquired) {
				rememberLockBaseline(task, false, outcome.generation);
			}
			return outcome;
		} catch (RuntimeException failure) {
			Long retainedGeneration = lockManager.getHeldGeneration(task.getUniqueId());
			if (retainedGeneration != null) {
				synchronized (lockBaselineStates) {
					Long taskId = Long.valueOf(task.getUniqueId());
					if (lockBaselineStates.containsKey(taskId)) lockBaselineGenerations.put(taskId, retainedGeneration);
				}
			}
			throw failure;
		}
	}

	private void removeBaselineIfNotNewer(Long taskId, long generation) {
		synchronized (lockBaselineStates) {
			if (lostLockBaselineGenerations.containsKey(taskId)) return;
			Long current = lockBaselineGenerations.get(taskId);
			if (current != null && current.longValue() <= generation) {
				lockBaselineStates.remove(taskId);
				lockBaselineGenerations.remove(taskId);
			}
		}
	}

	private void markBaselineLostIfNotNewer(Long taskId, long generation) {
		synchronized (lockBaselineStates) {
			Long current = lockBaselineGenerations.get(taskId);
			if (current != null && current.longValue() <= generation) {
				lostLockBaselineGenerations.put(taskId, current);
			}
		}
	}

	public String describeLockOwner(Task task) {
		String owner = task == null ? null : lockManager.describeOwner(task.getUniqueId());
		return owner == null || owner.length() == 0 ? Messages.getString("Collaboration.AnotherUser") : owner;
	}

	public Task tryAcquireTasks(Iterable<Task> tasks) {
		if (tasks == null) {
			return null;
		}
		Object batchToken = acquireOperationGate();
		acquisitionBatchToken.set(batchToken);
		try {
			return tryAcquireTasksWithinBatch(tasks);
		} finally {
			acquisitionBatchToken.remove();
			releaseOperationGate(batchToken);
		}
	}

	/**
	 * Runs a single task edit with its lease. A rejected or failed edit releases
	 * only a lease this edit newly acquired, never a lease already held by this client.
	 */
	public <T> T runWithTaskEditLock(Task task, Supplier<T> edit, BooleanSupplier hasAppliedEdit) {
		Objects.requireNonNull(task, "task");
		Object token = acquireOperationGate();
		acquisitionBatchToken.set(token);
		try {
			TaskLockManager.AcquireOutcome outcome = acquireTaskLock(task);
			if (!outcome.acquired)
				throw new IllegalArgumentException(Messages.format("Collaboration.TaskLockedBy", describeLockOwner(task)));
			try {
				return edit.get();
			} finally {
				// A publication listener may throw after a commit; check the model result
				// instead of equating a thrown exception with a rolled-back edit.
				if (outcome.newlyAcquired && !hasAppliedEdit.getAsBoolean())
					releaseNewlyAcquiredLocks(Map.of(task.getUniqueId(), outcome.generation));
			}
		} finally {
			acquisitionBatchToken.remove();
			releaseOperationGate(token);
		}
	}

	/** A scoped edit refused by another collaborator's task lease. */
	public static final class TaskEditLockedException extends IllegalArgumentException {
		private static final long serialVersionUID = 1L;
		private final Task task;
		private final String owner;

		private TaskEditLockedException(Task task, String owner) {
			super(Messages.format("Collaboration.TaskLockedBy", owner));
			this.task = task;
			this.owner = owner;
		}

		public Task task() { return task; }
		public String owner() { return owner; }
	}

	/**
	 * Acquires one selection's edit leases and compensates only leases newly obtained for
	 * tasks that did not commit. Existing owned leases and committed edits remain held.
	 */
	public <T> T runWithTaskEditLocks(Iterable<? extends Task> tasks, Supplier<T> edit,
			Predicate<Task> hasAppliedTaskEdit) {
		Objects.requireNonNull(tasks, "tasks");
		Objects.requireNonNull(edit, "edit");
		Objects.requireNonNull(hasAppliedTaskEdit, "hasAppliedTaskEdit");
		Object token = acquireOperationGate();
		acquisitionBatchToken.set(token);
		Map<Long, Long> newlyAcquired = new LinkedHashMap<>();
		Map<Long, Task> borrowed = new LinkedHashMap<>();
		boolean allAcquired = false;
		try {
			for (Task task : tasks) {
				if (task == null || borrowed.containsKey(task.getUniqueId())) continue;
				var outcome = acquireTaskLock(task);
				if (!outcome.acquired) throw new TaskEditLockedException(task, describeLockOwner(task));
				if (outcome.newlyAcquired) {
					newlyAcquired.put(task.getUniqueId(), outcome.generation);
					borrowed.put(task.getUniqueId(), task);
				}
			}
			allAcquired = true;
			return edit.get();
		} finally {
			try {
				if (allAcquired) {
					// Inspect model state, not the exception type: an observer can throw after commit.
					newlyAcquired.keySet().removeIf(taskId -> hasAppliedTaskEdit.test(borrowed.get(taskId)));
				}
				releaseNewlyAcquiredLocks(newlyAcquired);
			} finally {
				acquisitionBatchToken.remove();
				releaseOperationGate(token);
			}
		}
	}

	private Task tryAcquireTasksWithinBatch(Iterable<Task> tasks) {
		Map<Long, Long> newlyAcquired = new LinkedHashMap<Long, Long>();
		for (Task task : tasks) {
			if (task == null) continue;
			long taskId = task.getUniqueId();
			try {
				TaskLockManager.AcquireOutcome outcome = acquireTaskLock(task);
				if (!outcome.acquired) {
					releaseNewlyAcquiredLocks(newlyAcquired);
					return task;
				}
				if (outcome.newlyAcquired) newlyAcquired.put(Long.valueOf(taskId), Long.valueOf(outcome.generation));
			} catch (RuntimeException e) {
				releaseNewlyAcquiredLocks(newlyAcquired);
				throw e;
			}
		}
		return null;
	}

	private void releaseNewlyAcquiredLocks(Map<Long, Long> taskIds) {
		for (Map.Entry<Long, Long> entry : taskIds.entrySet()) {
			Long taskId = entry.getKey();
			boolean released = false;
			try {
				released = lockManager.releaseIfGeneration(taskId.longValue(), entry.getValue().longValue());
			} catch (RuntimeException e) {
				// release() forgets the local lease in a finally block; an unreleased lease expires.
				logger.log(Level.WARNING, "Could not roll back a task lock after a later lock request failed", e);
			}
			if (released) removeBaselineIfNotNewer(taskId, entry.getValue().longValue());
		}
	}

	public boolean requiresSaveConfirmation() {
		return externalChangePending && !isMpoProject();
	}

	private boolean isMpoProject() {
		return projectFile != null && FileHelper.isMpoFile(projectFile.getName());
	}

	public void afterSave() {
		projectStatsRefreshPending = true;
		refreshProjectStatsIfPending();
		Map<Long, Long> savedLostGenerations;
		synchronized (lockBaselineStates) {
			savedLostGenerations = new LinkedHashMap<Long, Long>(lostLockBaselineGenerations);
		}
		refreshLockBaselines();
		Set<Long> activeLocks = lockManager.getLocalLocks();
		synchronized (lockBaselineStates) {
			for (Map.Entry<Long, Long> savedLost : savedLostGenerations.entrySet()) {
				Long taskId = savedLost.getKey();
				if (!savedLost.getValue().equals(lostLockBaselineGenerations.get(taskId))) continue;
				if (!activeLocks.contains(taskId)) {
					lockBaselineStates.remove(taskId);
					lockBaselineGenerations.remove(taskId);
				}
				lostLockBaselineGenerations.remove(taskId);
			}
		}
		refreshKnownFileStats();
		resetExternalChangeState(true);
	}

	private void refreshProjectStatsIfPending() {
		try {
			store.mutate(metadata -> store.refreshProjectStats(metadata, verifiedProjectDataFile()));
			projectStatsRefreshPending = false;
		} catch (CollaborationLockUnavailableException e) {
			logger.log(Level.WARNING, "Could not update collaboration metadata after save; a later poll will retry", e);
		}
	}

	public void afterExternalProjectRefresh() {
		refreshKnownFileStats();
		resetExternalChangeState(true);
	}

	/** Completes a successful refresh and releases only unchanged lost-lock baselines. */
	public void afterExternalProjectRefresh(ExternalProjectRefreshLease lease) {
		if (lease != null) {
			synchronized (lockBaselineStates) {
				for (Map.Entry<Long, Long> entry : lease.unchangedLostTaskGenerations.entrySet()) {
					if (entry.getValue().equals(lostLockBaselineGenerations.get(entry.getKey()))) {
						lostLockBaselineGenerations.remove(entry.getKey());
						lockBaselineStates.remove(entry.getKey());
						lockBaselineGenerations.remove(entry.getKey());
					}
				}
			}
		}
		afterExternalProjectRefresh();
	}

	/** Returns true only for the first warning in one failed-refresh period. */
	public boolean shouldWarnExternalProjectRefreshFailure() {
		synchronized (stateLock) {
			if (externalRefreshFailureWarned) {
				return false;
			}
			externalRefreshFailureWarned = true;
			return true;
		}
	}

	/** Keeps the external-change guard armed so the next poll can retry the load. */
	public void afterExternalProjectRefreshFailure() {
		File data = verifiedProjectDataFile();
		long modified = data == null ? lastKnownProjectModified : data.exists() ? data.lastModified() : 0L;
		long length = data == null ? lastKnownProjectLength : data.exists() ? data.length() : 0L;
		synchronized (stateLock) {
			externalChangePending = true;
			externalReloadRequested = false;
			pendingExternalReload = true;
			pendingExternalReloadModified = modified;
			pendingExternalReloadLength = length;
			pendingExternalReloadDetectedAt = System.currentTimeMillis();
		}
	}

	private void resetExternalChangeState(boolean clearReloadRequest) {
		synchronized (stateLock) {
			externalChangePending = false;
			externalChangeWarned = false;
			externalRefreshFailureWarned = false;
			if (clearReloadRequest) {
				externalReloadRequested = false;
			}
			clearPendingExternalReload();
		}
	}

	public Set<Long> getLocalLocks() {
		return lockManager.getLocalLocks();
	}

	/** Reconciles task leases and holds an acquisition gate until the refresh finishes. */
	public ExternalProjectRefreshLease beginExternalProjectRefresh() {
		Object token = acquireOperationGate();
		try {
			if (stopped || lockManager.hasPendingOperations()) {
				throw new CollaborationLockUnavailableException(Messages.getString("Collaboration.LockOperationInProgress"));
			}
			reconcileLostLockBaselines(lockManager.renewAll());
			if (stopped || lockManager.hasPendingOperations()) {
				throw new CollaborationLockUnavailableException(Messages.getString("Collaboration.LockOperationChanged"));
			}
			LostBaselineSnapshot lost = snapshotLostLockBaselines();
			Set<Long> protectedTaskIds = new java.util.LinkedHashSet<Long>(lockManager.getLocalLocks());
			protectedTaskIds.addAll(lost.dirty.keySet());
			return new ExternalProjectRefreshLease(token, protectedTaskIds, lost.dirty, lost.unchanged);
		} catch (RuntimeException failure) {
			releaseOperationGate(token);
			throw failure;
		}
	}

	public final class ExternalProjectRefreshLease implements AutoCloseable {
		private final Object token;
		private final Set<Long> lockedTaskIds;
		private final Map<Long, Long> dirtyLostTaskGenerations;
		private final Map<Long, Long> unchangedLostTaskGenerations;

		private ExternalProjectRefreshLease(Object token, Set<Long> lockedTaskIds,
				Map<Long, Long> dirtyLostTaskGenerations, Map<Long, Long> unchangedLostTaskGenerations) {
			this.token = token;
			this.lockedTaskIds = java.util.Collections.unmodifiableSet(new java.util.LinkedHashSet<Long>(lockedTaskIds));
			this.dirtyLostTaskGenerations = java.util.Collections.unmodifiableMap(new LinkedHashMap<Long, Long>(dirtyLostTaskGenerations));
			this.unchangedLostTaskGenerations = java.util.Collections.unmodifiableMap(new LinkedHashMap<Long, Long>(unchangedLostTaskGenerations));
		}

		public Set<Long> getLockedTaskIds() { return lockedTaskIds; }
		public Set<Long> getDirtyLostTaskIds() { return dirtyLostTaskGenerations.keySet(); }

		@Override
		public void close() {
			releaseOperationGate(token);
		}
	}

	private Object acquireOperationGate() {
		Object token = new Object();
		if (stopped || closePreparation.get() != null || !operationGateToken.compareAndSet(null, token))
			throw new CollaborationLockUnavailableException(Messages.getString("Collaboration.MetadataBusy"));
		// Close admission and operation admission race independently. If the
		// close ticket won after the first test, do not enter metadata code.
		if (stopped || closePreparation.get() != null) {
			releaseOperationGate(token);
			throw new CollaborationLockUnavailableException(Messages.getString("Collaboration.SessionClosing"));
		}
		return token;
	}

	private void releaseOperationGate(Object token) {
		if (operationGateToken.compareAndSet(token, null) && stopped) {
			boolean shouldFinalize;
			synchronized (lifecycleLock) {
				shouldFinalize = !closeWaitOwnsFinalization && !stopFinalizationAbandoned;
			}
			if (shouldFinalize) finishStop(stopDeferredUntilOperationCompletes);
			else releaseSelectedSidecarIfSettled();
		}
	}

	private boolean isTaskAcquisitionAllowed() {
		if (stopped) return false;
		Object gate = operationGateToken.get();
		Object batch = acquisitionBatchToken.get();
		return (batch != null && gate == batch) || (gate == null && closePreparation.get() == null);
	}

	private void reconcileLostLockBaselines(Map<Long, Long> lostLocks) {
		if (lostLocks.isEmpty()) return;
		synchronized (lockBaselineStates) {
			for (Map.Entry<Long, Long> lost : lostLocks.entrySet()) {
				Long baselineGeneration = lockBaselineGenerations.get(lost.getKey());
				if (baselineGeneration != null && baselineGeneration.longValue() <= lost.getValue().longValue()) {
					lostLockBaselineGenerations.put(lost.getKey(), baselineGeneration);
				}
			}
		}
	}

	private LostBaselineSnapshot snapshotLostLockBaselines() {
		LostBaselineSnapshot snapshot = new LostBaselineSnapshot();
		synchronized (lockBaselineStates) {
			for (Map.Entry<Long, Long> lost : lostLockBaselineGenerations.entrySet()) {
				ProjectMergeService.TaskState baseline = lockBaselineStates.get(lost.getKey());
				Task currentTask = project == null ? null : project.findByUniqueId(lost.getKey().longValue());
				ProjectMergeService.TaskState current = ProjectMergeService.TaskState.capture(currentTask);
				Map<Long, Long> destination = baseline != null && current != null && baseline.matches(current)
					? snapshot.unchanged : snapshot.dirty;
				destination.put(lost.getKey(), lost.getValue());
			}
		}
		return snapshot;
	}
	public boolean saveWorkspace(WorkspaceSetting workspace) {
		return saveWorkspace(workspace, false);
	}

	private boolean saveWorkspace(WorkspaceSetting workspace, boolean closingSession) {
		return saveWorkspace(workspace, closingSession, null);
	}

	private boolean saveWorkspace(WorkspaceSetting workspace, boolean closingSession, FirstWorkspaceTarget firstTarget) {
		if (workspace == null) return true;
		if (stopped && !closingSession) return false;
		long saveGeneration = workspaceSaveGeneration.incrementAndGet();
		String payload;
		try (ByteArrayOutputStream out = new ByteArrayOutputStream();
				ObjectOutputStream objectOut = new ObjectOutputStream(out)) {
			objectOut.writeObject(workspace);
			payload = Base64.getEncoder().encodeToString(out.toByteArray());
		} catch (Exception e) {
			logger.log(Level.WARNING, "Failed to serialize workspace state for user " + userKey, e);
			return false;
		}
		long saveStartedAt = workspaceSaveClock.getAsLong();
		if (saveGeneration != workspaceSaveGeneration.get()) return false;
		// A detached Close -> Save As can leave another open file owning
		// this selected alias's metadata. Do not stage a path-keyed fallback.
		if (firstWorkspaceTargetChanged(firstTarget)) return false;
		LocalWorkspaceStore localWorkspaceStore = projectFile == null ? null : new LocalWorkspaceStore(projectFile, userKey);
		if (localWorkspaceStore != null && !workspaceBaselineKnown && firstTarget == null) {
			captureWorkspaceBaseline(store.load());
		}
		boolean fallbackNeeded = localWorkspaceStore != null;
		boolean fallbackSaved = false;
		if (fallbackNeeded && localWorkspaceStore != null) {
			try {
				localWorkspaceStore.saveFallback(payload, clientInstanceId, saveGeneration, saveStartedAt);
				fallbackSaved = true;
				workspaceFallbackDurableGeneration.accumulateAndGet(saveGeneration, Math::max);
				workspaceFallbackStagedHook.accept(saveGeneration);
				if (saveGeneration != workspaceSaveGeneration.get()) {
					clearSupersededFallbackIfSafe(localWorkspaceStore, saveGeneration);
					return false;
				}
				localWorkspaceStore.clearFallbacksForSessionBefore(clientInstanceId, saveGeneration);
			} catch (Exception e) {
				logger.log(Level.WARNING, "Could not stage a local workspace fallback for user " + userKey, e);
			}
		}
		if (saveGeneration != workspaceSaveGeneration.get()) {
			if (fallbackSaved && localWorkspaceStore != null) {
				try {
					clearSupersededFallbackIfSafe(localWorkspaceStore, saveGeneration);
				} catch (Exception cleanupFailure) {
					logger.log(Level.WARNING, "Could not discard a superseded workspace fallback generation", cleanupFailure);
				}
			}
			return false;
		}
		if (localWorkspaceStore != null) {
			try {
				localWorkspaceStore.ensureFallbacksAgreeWithSidecar(payload);
			} catch (java.io.IOException ambiguous) {
				if (saveGeneration != workspaceSaveGeneration.get()) {
					try {
						clearSupersededFallbackIfSafe(localWorkspaceStore, saveGeneration);
					} catch (Exception cleanupFailure) {
						logger.log(Level.WARNING, "Could not discard a superseded workspace fallback generation", cleanupFailure);
					}
					return false;
				}
				if (firstWorkspaceTargetChanged(firstTarget)) {
					clearFirstWorkspaceFallback(localWorkspaceStore, saveGeneration);
					return false;
				}
				markWorkspaceConflict(saveGeneration);
				logger.log(Level.SEVERE, "Workspace save is ambiguous; preserving all local copies and the shared sidecar", ambiguous);
				return false;
			}
		}
		boolean[] committed = new boolean[1];
		boolean[] blockedBySidecarConflict = new boolean[1];
		boolean[] targetChanged = new boolean[1];
		try {
			// A detached first close has no observed baseline. Do not adopt a
			// competing same-user payload while acquiring this sidecar lock.
			store.mutateAndAfterCommit(metadata -> {
				if (saveGeneration != workspaceSaveGeneration.get()) return;
				if (firstWorkspaceTargetChanged(firstTarget)) {
					targetChanged[0] = true;
					// Returning would let the store normalize or create metadata
					// for a replacement archive or another open document.
					throw new IllegalStateException("The first-save workspace no longer owns its destination");
				}
				UserWorkspaceState existing = metadata.getPerUserWorkspace().get(userKey);
				String existingPayload = existing == null ? null : existing.getWorkspacePayload();
				if (!Objects.equals(existingPayload, workspaceBaselinePayload)
						&& !Objects.equals(existingPayload, payload)) {
					blockedBySidecarConflict[0] = true;
					return;
				}
				UserWorkspaceState state = new UserWorkspaceState();
				state.setUserKey(userKey);
				state.setDisplayName(displayName);
				state.setSavedAt(saveStartedAt);
				state.setWorkspacePayload(payload);
				metadata.getPerUserWorkspace().put(userKey, state);
				store.refreshProjectStats(metadata, verifiedProjectDataFile());
				committed[0] = true;
			}, metadata -> {
				if (committed[0]) {
					workspaceBaselinePayload = payload;
					workspaceBaselineKnown = true;
					clearWorkspaceConflictThrough(saveGeneration);
				}
			});
			if (!committed[0]) {
				if (firstWorkspaceTargetChanged(firstTarget)) {
					clearFirstWorkspaceFallback(localWorkspaceStore, saveGeneration);
					return false;
				}
				if (blockedBySidecarConflict[0]) {
					markWorkspaceConflict(saveGeneration);
					logger.warning("Workspace save was blocked because the shared sidecar changed concurrently; both versions were retained");
				}
				if (fallbackSaved && !blockedBySidecarConflict[0])
					clearSupersededFallbackIfSafe(localWorkspaceStore, saveGeneration);
				return false;
			}
			if (localWorkspaceStore != null && fallbackSaved) {
				try {
					localWorkspaceStore.clearFallbacksForSessionThrough(clientInstanceId, saveGeneration);
				} catch (Exception e) {
					logger.log(Level.WARNING, "Could not clear the workspace fallback marker for user " + userKey, e);
				}
			}
			try {
				refreshKnownState(store.load());
			} catch (RuntimeException e) {
				logger.log(Level.FINE, "Workspace was saved but metadata refresh failed", e);
			}
			return true;
		} catch (Exception e) {
			if (targetChanged[0] || firstWorkspaceTargetChanged(firstTarget)) {
				clearFirstWorkspaceFallback(localWorkspaceStore, saveGeneration);
				return false;
			}
			logger.log(Level.WARNING, "Failed to save workspace state for user " + userKey, e);
			if (closingSession && !fallbackSaved) {
				logger.warning("The latest workspace could not be saved locally; the shared sidecar will be retained");
			}
			return false;
		}
	}

	private void clearFirstWorkspaceFallback(LocalWorkspaceStore localStore, long generation) {
		try {
			localStore.clearFallbacksForSessionThrough(clientInstanceId, generation);
		} catch (java.io.IOException cleanupFailure) {
			logger.log(Level.WARNING, "Could not discard a first-close workspace that lost its destination", cleanupFailure);
		}
	}

	public WorkspaceSetting loadWorkspace() {
		Metadata metadata = store.load();
		UserWorkspaceState state = metadata == null ? null : metadata.getPerUserWorkspace().get(userKey);
		LocalWorkspaceStore localWorkspaceStore = projectFile == null ? null : new LocalWorkspaceStore(projectFile, userKey);
		String sidecarPayload = state == null ? null : state.getWorkspacePayload();
		String fallbackPayload;
		try {
			fallbackPayload = localWorkspaceStore == null ? null
				: localWorkspaceStore.loadFallbackComparedTo(sidecarPayload);
		} catch (java.io.IOException ambiguous) {
			workspaceFallbackAmbiguous = true;
			logger.log(Level.SEVERE, "Workspace recovery is ambiguous; retaining sidecar " + store.getSidecarFile()
					+ " and local recovery files " + (localWorkspaceStore == null ? java.util.Collections.emptyList()
							: localWorkspaceStore.getFallbackFiles()), ambiguous);
			return null;
		}
		String payload = fallbackPayload != null ? fallbackPayload
			: sidecarPayload != null ? sidecarPayload
				: localWorkspaceStore == null ? null : localWorkspaceStore.load();
		if (payload == null) {
			workspaceBaselinePayload = sidecarPayload;
			workspaceBaselineKnown = true;
			return null;
		}
		workspaceBaselinePayload = sidecarPayload;
		workspaceBaselineKnown = true;
		byte[] data = Base64.getDecoder().decode(payload);
		try (var in = SafeObjectInput.create(new ByteArrayInputStream(data))) {
				return (WorkspaceSetting) in.readObject();
			} catch (Exception e) {
			return null;
		}
	}

	public boolean hasAmbiguousWorkspaceFallback() {
		return workspaceFallbackAmbiguous || workspaceConflictNoticeGeneration.get() != 0L;
	}

	public boolean hasWorkspaceConflictNotice() {
		return workspaceFallbackAmbiguous || workspaceConflictNoticeGeneration.get() != 0L;
	}

	public String getSidecarFileName() {
		return store.getSidecarFile().getAbsolutePath();
	}

	public void setExternalReloadHandler(ExternalProjectReloadHandler externalReloadHandler) {
		synchronized (stateLock) {
			this.externalReloadHandler = externalReloadHandler;
		}
	}

	/** Transfers the pending notification, never loaded data or its baseline, to a rebuilt UI. */
	public void transferExternalReloadHandler(ExternalProjectReloadHandler handler) {
		boolean notify;
		synchronized (stateLock) {
			if (stopped || externalReloadHandler == handler) return;
			notify = externalReloadRequested && handler != null;
			externalReloadHandler = handler;
		}
		if (notify) handler.reload(project);
	}

	public boolean ownsExternalReloadHandler(ExternalProjectReloadHandler handler) {
		return !stopped && externalReloadHandler == handler;
	}

	public void setExternalChangeNoticeHandler(Consumer<String> externalChangeNoticeHandler) {
		this.externalChangeNoticeHandler = externalChangeNoticeHandler;
	}

	private static final class LostBaselineSnapshot {
		private final Map<Long, Long> dirty = new LinkedHashMap<Long, Long>();
		private final Map<Long, Long> unchanged = new LinkedHashMap<Long, Long>();
	}

	private static final class KnownMetadataState {
		private final Map<String, Long> otherUsers = new LinkedHashMap<String, Long>();
		private final Map<String, String> otherLocks = new LinkedHashMap<String, String>();
		private final Map<String, Long> otherWorkspaces = new LinkedHashMap<String, Long>();

		static KnownMetadataState capture(Metadata metadata, String currentUserKey, String currentClientInstanceId) {
			KnownMetadataState state = new KnownMetadataState();
			if (metadata == null) {
				return state;
			}
			long now = System.currentTimeMillis();
			for (Map.Entry<String, UserRecord> entry : metadata.getUsers().entrySet()) {
				UserRecord record = entry.getValue();
				if (record == null) {
					continue;
				}
				if (Objects.equals(currentUserKey, entry.getKey()) || Objects.equals(currentUserKey, record.getUserKey())) {
					continue;
				}
				if (record.getLastSeenAt() > 0L && record.getLastSeenAt() + TaskLockManager.DEFAULT_LEASE_MS * 2 < now) {
					continue;
				}
				state.otherUsers.put(entry.getKey() + "#" + safe(record.getClientInstanceId()), Long.valueOf(record.getLastSeenAt()));
			}
			for (Map.Entry<String, CollaborationMetadataStore.LockRecord> entry : metadata.getLocks().entrySet()) {
				CollaborationMetadataStore.LockRecord lock = entry.getValue();
				if (lock == null) {
					continue;
				}
				if (Objects.equals(currentUserKey, lock.getUserKey())) {
					continue;
				}
				if (lock.getLeaseUntil() > 0L && lock.getLeaseUntil() < now) {
					continue;
				}
				state.otherLocks.put(entry.getKey(), safe(lock.getOwnerKey()) + "|" + lock.getLeaseUntil() + "|" + lock.getUpdatedAt());
			}
			for (Map.Entry<String, UserWorkspaceState> entry : metadata.getPerUserWorkspace().entrySet()) {
				if (Objects.equals(currentUserKey, entry.getKey())) {
					continue;
				}
				UserWorkspaceState workspace = entry.getValue();
				if (workspace != null) {
					state.otherWorkspaces.put(entry.getKey(), Long.valueOf(workspace.getSavedAt()));
				}
			}
			return state;
		}

		private static String safe(String value) {
			return value == null ? "" : value;
		}

		@Override
		public boolean equals(Object obj) {
			if (this == obj) {
				return true;
			}
			if (!(obj instanceof KnownMetadataState)) {
				return false;
			}
			KnownMetadataState other = (KnownMetadataState) obj;
			return otherUsers.equals(other.otherUsers)
				&& otherLocks.equals(other.otherLocks)
				&& otherWorkspaces.equals(other.otherWorkspaces);
		}

		@Override
		public int hashCode() {
			return Objects.hash(otherUsers, otherLocks, otherWorkspaces);
		}
	}
}
