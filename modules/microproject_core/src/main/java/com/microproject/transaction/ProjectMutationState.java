/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.transaction;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongFunction;

/** Transient per-project barrier and revision for mutations that publish snapshots. */
public final class ProjectMutationState {
	private static final ReentrantLock COORDINATOR = new ReentrantLock(true);
	private static final ThreadLocal<CoordinatorContext> CONTEXT = new ThreadLocal<>();
	private final Deque<Scope> scopes = new ArrayDeque<>();
	private volatile long revision;
	private volatile long authoredProgressRevision;
	private final AtomicLong retainedEpoch = new AtomicLong();
	private final AtomicInteger persistenceReservations = new AtomicInteger();

	/** Acquires the project mutation barrier. Scopes must be closed in LIFO order. */
	public Scope begin() {
		COORDINATOR.lock();
		if (CONTEXT.get() == null) CONTEXT.set(new CoordinatorContext());
		Scope scope = new Scope(this, Thread.currentThread());
		scopes.push(scope);
		return scope;
	}

	/** A native capture may only observe committed state, not a reversible shared-pool resolution. */
	public long committedSnapshotGeneration() {
		long generation = retainedEpoch.get();
		if (persistenceReservations.get() != 0 || generation != retainedEpoch.get())
			throw new IllegalStateException("Project is participating in shared-pool resolution");
		return generation;
	}

	/**
	 * Native-persistence reservation only. It leaves ordinary mutation and publication
	 * semantics unchanged while the existing shared-pool receipt remains reversible.
	 */
	public static final class PersistenceReservation implements AutoCloseable {
		private final Thread owner = Thread.currentThread();
		private final java.util.Set<ProjectMutationState> projects = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		private boolean closed;
		private void validate() {
			if (closed || owner != Thread.currentThread())
				throw new IllegalStateException("Persistence reservation is not active");
		}
		public void reserve(Iterable<ProjectMutationState> states) {
			validate();
			coordinated(() -> {
				for (ProjectMutationState state : states)
					if (projects.add(state)) {
						// Deny readers before publishing the new generation; release in reverse order.
                        state.persistenceReservations.incrementAndGet();
                        state.retainedEpoch.incrementAndGet();
					}
			});
		}
		/** Only the reserved graph is blocked, even during synchronous callbacks. */
		public void apply(Runnable action) {
			validate();
			action.run();
		}
		@Override public void close() {
			if (closed) return;
			validate();
			coordinated(() -> {
				for (ProjectMutationState state : projects) {
					state.retainedEpoch.incrementAndGet();
                    state.persistenceReservations.decrementAndGet();
				}
			});
			closed = true;
		}
	}

	/** Returns the latest committed revision for this project. */
	public long revision() {
		return revision;
	}

	/**
	 * Process-local freshness witness for explicit user progress edits whose actuals can
	 * change independently of the task-level percentage recorded in a native journal.
	 */
	public long authoredProgressRevision() {
		return authoredProgressRevision;
	}

	/**
	 * Marks an actual change in the current document command. Commit propagates this
	 * fact through its nested scopes; an aborted atomic command never advances it.
	 */
	public void noteAuthoredProgressChange() {
		if (!hasActiveScopeForCurrentThread())
			throw new IllegalStateException("Authored progress requires an active model command");
		scopes.peek().authoredProgressChanged = true;
	}

	/** Returns whether the current thread already owns a project mutation scope. */
	public boolean isHeldByCurrentThread() {
		return COORDINATOR.isHeldByCurrentThread();
	}

	/** Returns whether the current thread owns an active mutation scope for this project. */
	public boolean hasActiveScopeForCurrentThread() {
		if (!COORDINATOR.isHeldByCurrentThread()) return false;
		Scope current = scopes.peek();
		return current != null && current.owner == Thread.currentThread();
	}

	/** Returns whether the current thread holds the process-wide coordinator for any project. */
	public static boolean isCoordinatorHeldByCurrentThread() {
		return COORDINATOR.isHeldByCurrentThread();
	}

	/** Diagnostic probe: whether the coordinator can be obtained within the timeout. */
	public static boolean isCoordinatorAvailable(long timeoutMillis) throws InterruptedException {
		if (!COORDINATOR.tryLock(timeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS)) return false;
		COORDINATOR.unlock();
		return true;
	}

	/** Runs a read or membership operation under the same process-wide coordination boundary. */
	public static <T> T coordinated(java.util.function.Supplier<T> operation) {
		COORDINATOR.lock();
		if (CONTEXT.get() == null) CONTEXT.set(new CoordinatorContext());
		try {
			return operation.get();
		} finally {
			releaseCoordinator();
		}
	}

	public static void coordinated(Runnable operation) {
		coordinated(() -> { operation.run(); return null; });
	}

	/** Defers observable work until every active coordinated mutation releases the barrier. */
	public static void publishAfterAllScopes(Runnable publication) {
		enqueuePublication(java.util.Objects.requireNonNull(publication, "publication"), null);
	}

	/**
	 * As {@link #publishAfterAllScopes(Runnable)}. When an enclosing command takes the change back, the
	 * publication never runs and {@code withdrawal} ends what it was to end, such as an Undo step.
	 */
	public static void publishAfterAllScopes(Runnable publication, Runnable withdrawal) {
		enqueuePublication(java.util.Objects.requireNonNull(publication, "publication"),
			java.util.Objects.requireNonNull(withdrawal, "withdrawal"));
	}

	/** Whether a completed batch must wait for other nested project publications. */
	public static boolean shouldDeferPublication() {
		if (!COORDINATOR.isHeldByCurrentThread()) return false;
		CoordinatorContext context = CONTEXT.get();
		return COORDINATOR.getHoldCount() > 1 || context != null && !context.publications.isEmpty();
	}

	/** Advances an independent shared-state revision at most once per coordinated operation. */
	public static long coordinatedRevision(Object owner, java.util.function.LongSupplier advanceRevision) {
		return coordinatedRevision(owner, advanceRevision, ignored -> { });
	}

	public static long coordinatedRevision(Object owner, java.util.function.LongSupplier advanceRevision,
			java.util.function.LongConsumer restoreRevision) {
		if (!COORDINATOR.isHeldByCurrentThread())
			throw new IllegalStateException("A coordinated revision requires the mutation coordinator");
		CoordinatorContext context = CONTEXT.get();
		if (context == null)
			throw new IllegalStateException("A coordinated revision requires an active context");
		Object key = java.util.Objects.requireNonNull(owner, "owner");
		context.revisionRestorers.putIfAbsent(key, java.util.Objects.requireNonNull(restoreRevision, "restoreRevision"));
		return context.revisions.computeIfAbsent(key, ignored -> advanceRevision.getAsLong());
	}

	/** Checkpoint for a coordinated operation that may need to retract deferred work. */
	public static Checkpoint checkpoint() {
		if (!COORDINATOR.isHeldByCurrentThread() || CONTEXT.get() == null)
			throw new IllegalStateException("A transaction checkpoint requires the mutation coordinator");
		CoordinatorContext context = CONTEXT.get();
		return new Checkpoint(context.publications.size(), context.completed.size(),
			new java.util.IdentityHashMap<>(context.revisions));
	}

	/** Discards deferred publications and restores coordinated revision owners changed since a checkpoint. */
	public static void rollback(Checkpoint checkpoint) {
		if (!COORDINATOR.isHeldByCurrentThread() || CONTEXT.get() == null)
			throw new IllegalStateException("A transaction rollback requires the mutation coordinator");
		CoordinatorContext context = CONTEXT.get();
		List<Publication> withdrawn = context.publications.subList(checkpoint.publications, context.publications.size());
		List<Runnable> withdrawals = withdrawn.stream().map(Publication::withdrawal).filter(java.util.Objects::nonNull).toList();
		withdrawn.clear();
		Throwable failure = null;
		for (Runnable withdrawal : withdrawals.reversed()) {
			try { withdrawal.run(); }
			catch (Throwable current) {
				if (failure != current) failure = combineRestoration(failure, current);
			}
		}
		while (context.completed.size() > checkpoint.completedScopes) {
			try { context.completed.removeLast().run(); }
			catch (Throwable current) {
				if (failure != current) failure = combineRestoration(failure, current);
			}
		}
		for (var entry : context.revisions.entrySet()) {
			Long before = checkpoint.revisions.get(entry.getKey());
			long value = before == null ? entry.getValue().longValue() - 1L : before.longValue();
			try { context.revisionRestorers.get(entry.getKey()).accept(value); }
			catch (Throwable current) {
				if (failure != current) failure = combineRestoration(failure, current);
			}
		}
		context.revisions.clear();
		context.revisions.putAll(checkpoint.revisions);
		context.revisionRestorers.keySet().retainAll(checkpoint.revisions.keySet());
		throwIfFailed(failure);
	}

	public record Checkpoint(int publications, int completedScopes, java.util.IdentityHashMap<Object, Long> revisions) { }

	/**
	 * Closes scopes opened in list order, innermost (last) first.  Every scope is
	 * closed even when an earlier close fails, so one failure cannot leave the
	 * process-wide coordinator held; the first failure is rethrown with the rest
	 * suppressed.
	 */
	public static void closeAll(List<Scope> openedInOrder) {
		Throwable failure = null;
		for (int i = openedInOrder.size() - 1; i >= 0; i--) {
			try {
				openedInOrder.get(i).close();
			} catch (Throwable current) {
				failure = combine(failure, current);
			}
		}
		throwIfFailed(failure);
	}

	private long finish(Scope scope) {
		if (Thread.currentThread() != scope.owner)
			throw new IllegalStateException("Project mutation scope must close on its owning thread");
		if (scopes.peek() != scope)
			throw new IllegalStateException("Project mutation scopes must close in LIFO order");
		scopes.pop();
		Scope parent = scopes.peek();
		if (scope.committed && scope.changed) {
			if (parent != null) {
				parent.changed = true;
				parent.authoredProgressChanged |= scope.authoredProgressChanged;
			} else {
				CoordinatorContext context = CONTEXT.get();
				// Another document can still fail inside the same coordinated command.
				if (context != null && COORDINATOR.getHoldCount() > 1) {
					long before = revision, authoredBefore = authoredProgressRevision;
					context.completed.add(() -> {
						revision = before;
						authoredProgressRevision = authoredBefore;
					});
				}
				revision++;
				if (scope.authoredProgressChanged) authoredProgressRevision++;
			}
		}
		long completedRevision = revision;
		Throwable failure = null;
		try {
			for (LongFunction<Runnable> publication : scope.publications) {
				try {
					Runnable deferred = publication.apply(completedRevision);
					if (deferred != null) enqueuePublication(deferred, scope.withdrawal);
				} catch (Throwable current) {
					failure = combine(failure, current);
				}
			}
		} finally {
			scope.closed = true;
			try {
				releaseCoordinator();
			} catch (Throwable current) {
				failure = combine(failure, current);
			}
		}
		throwIfFailed(failure);
		return completedRevision;
	}

	/**
	 * Identity of the coordinated operation this thread runs, or null outside one. Publications run after it
	 * ended, so state of the ended operation that is still on the thread does not match the ones they start.
	 */
	public static Object currentOperation() {
		return COORDINATOR.isHeldByCurrentThread() ? CONTEXT.get() : null;
	}

	/** Metadata withdrawal must finish independent bookkeeping, but cannot hide the first fatal restore. */
	private static Throwable combineRestoration(Throwable failure, Throwable current) {
		if (failure == null) return current;
		if (RestorationFailure.isFatal(failure)) {
			RestorationFailure.attachDiagnostic(failure, current);
			return failure;
		}
		return RestorationFailure.primary(failure, current);
	}

	private static Throwable combine(Throwable failure, Throwable current) {
		if (failure == null) return current;
		if (failure != current) failure.addSuppressed(current);
		return failure;
	}

	private static void throwIfFailed(Throwable failure) {
		if (failure instanceof Error error) throw error;
		if (failure instanceof RuntimeException runtime) throw runtime;
		if (failure != null) throw new IllegalStateException("Coordinated mutation completion failed", failure);
	}

	private static void releaseCoordinator() {
		List<Publication> publications = null;
		if (COORDINATOR.getHoldCount() == 1) {
			CoordinatorContext context = CONTEXT.get();
			if (context != null) publications = List.copyOf(context.publications);
			CONTEXT.remove();
		}
		COORDINATOR.unlock();
		if (publications == null) return;
		Throwable failure = null;
		for (Publication publication : publications) {
			try { publication.action().run(); }
			catch (Throwable current) {
				failure = combine(failure, current);
			}
		}
		if (failure instanceof Error error) throw error;
		if (failure instanceof RuntimeException runtime) throw runtime;
		if (failure != null) throw new IllegalStateException("Coordinated publication failed", failure);
	}

	/** Work after the last scope, and what to do instead when its change is taken back; the latter may be null. */
	private record Publication(Runnable action, Runnable withdrawal) { }

	private static final class CoordinatorContext {
		private final List<Publication> publications = new ArrayList<>();
		/** Takes back the revision of a document that finished while the coordinator stays held. */
		private final List<Runnable> completed = new ArrayList<>();
		private final java.util.IdentityHashMap<Object, Long> revisions = new java.util.IdentityHashMap<>();
		private final java.util.IdentityHashMap<Object, java.util.function.LongConsumer> revisionRestorers = new java.util.IdentityHashMap<>();
	}

	private static void enqueuePublication(Runnable publication, Runnable withdrawal) {
		CoordinatorContext context = CONTEXT.get();
		if (context == null || !COORDINATOR.isHeldByCurrentThread())
			throw new IllegalStateException("A coordinated publication requires an active mutation scope");
		context.publications.add(new Publication(publication, withdrawal));
	}

	public static final class Scope implements AutoCloseable {
		private final ProjectMutationState state;
		private final Thread owner;
		private boolean committed;
		private boolean changed;
		private boolean authoredProgressChanged;
		private boolean closed;
		private final List<LongFunction<Runnable>> publications = new ArrayList<>();
		private Runnable withdrawal;

		private Scope(ProjectMutationState state, Thread owner) {
			this.state = state;
			this.owner = owner;
		}

		/** Validates that this scope can still commit and close in stack order. */
		public void validateActive() {
			if (closed || Thread.currentThread() != owner)
				throw new IllegalStateException("Project mutation scope is not active on this thread");
			if (state.scopes.peek() != this)
				throw new IllegalStateException("Project mutation scopes must close in LIFO order");
		}

		/** Marks this completed mutation as committed; no-op commits leave the revision unchanged. */
		public void commit(boolean changed) {
			validateActive();
			this.committed = true;
			this.changed = changed;
		}

		/** Registers work to run only after all nested project scopes release the coordinator. */
		public void publishAfterAllScopes(Runnable publication) {
			if (closed || Thread.currentThread() != owner)
				throw new IllegalStateException("Project mutation scope is not active on this thread");
			enqueuePublication(java.util.Objects.requireNonNull(publication, "publication"), null);
		}

		/** Builds a publication with this scope's exact resulting revision before any scope unlocks. */
		public void afterCommitRevision(LongFunction<Runnable> publication) {
			if (closed || Thread.currentThread() != owner)
				throw new IllegalStateException("Project mutation scope is not active on this thread");
			publications.add(java.util.Objects.requireNonNull(publication, "publication"));
		}

		/** What runs instead of the publications when an enclosing command takes this one back. */
		public void onWithdrawal(Runnable action) {
			withdrawal = java.util.Objects.requireNonNull(action, "action");
		}

		/** Returns the revision this scope will expose when closed, without releasing the coordinator. */
		public long projectedRevision() {
			if (closed || Thread.currentThread() != owner)
				throw new IllegalStateException("Project mutation scope is not active on this thread");
			return state.scopes.size() == 1 && committed && changed ? state.revision + 1 : state.revision;
		}

		@Override public void close() {
			if (closed) return;
			state.finish(this);
			closed = true;
		}

		/** Closes this scope and returns its exact revision before another writer can advance it. */
		public long closeAndGetRevision() {
			if (closed) throw new IllegalStateException("Project mutation scope is already closed");
			long completedRevision = state.finish(this);
			closed = true;
			return completedRevision;
		}
	}
}
