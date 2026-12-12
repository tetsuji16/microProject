/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import java.io.File;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

import com.microproject.util.FilePathUtils;

/** Short-lived, process-local reservations shared by local project opens and writers. */
public final class LocalProjectFileAdmission {
	private final Object monitor = new Object();
	private final java.util.Map<String, PathState> states = new java.util.HashMap<>();
	private final IdentityHashMap<Project, Object> writingOwners = new IdentityHashMap<>();

	private static final class PathState {
		private int anonymousOpenLeases;
		private final IdentityHashMap<Project, Integer> openOwners = new IdentityHashMap<>();
		private Object writer;
		private final List<OpenRequest> waitingOpens = new ArrayList<>();
	}

	/**
	 * Reserves an open intent immediately. If a writer currently owns the path,
	 * the returned request becomes ready after that writer releases its lease.
	 */
	public OpenRequest requestOpen(String fileName) {
		String key = canonicalPathKey(fileName);
		OpenRequest request = new OpenRequest(key);
		boolean readyNow;
		synchronized (monitor) {
			PathState state = states.computeIfAbsent(key, ignored -> new PathState());
			readyNow = state.writer == null;
			if (readyNow) {
				state.anonymousOpenLeases++;
			} else {
				state.waitingOpens.add(request);
			}
		}
		if (readyNow)
			request.grant();
		return request;
	}

	/** Atomically reserves every output path or leaves the registry unchanged. */
	public WriteAttempt tryReserveWrites(List<String> fileNames) {
		return tryReserveWrites(prepareWritePaths(fileNames));
	}

	/** Resolves all path identities without holding the registry or project locks. */
	public PreparedWritePaths prepareWritePaths(List<String> fileNames) {
		Objects.requireNonNull(fileNames, "fileNames");
		LinkedHashSet<String> keys = new LinkedHashSet<>();
		for (String fileName : fileNames)
			keys.add(canonicalPathKey(fileName));
		return new PreparedWritePaths(keys.stream().map(key -> new PreparedTarget(key, null)).toList(), null);
	}

	/** Resolves target keys before any project or registry lock is acquired. */
	public PreparedWritePaths prepareWriteTargets(List<SaveTarget> targets) {
		Objects.requireNonNull(targets, "targets");
		java.util.LinkedHashMap<String, Project> owners = new java.util.LinkedHashMap<>();
		for (SaveTarget target : targets) {
			Objects.requireNonNull(target, "target");
			String path = canonicalPathKey(target.fileName());
			if (owners.containsKey(path) && owners.get(path) != target.owner())
				return new PreparedWritePaths(List.of(), target.fileName());
			owners.putIfAbsent(path, target.owner());
		}
		List<PreparedTarget> prepared = new ArrayList<>();
		owners.forEach((path, owner) -> prepared.add(new PreparedTarget(path, owner)));
		return new PreparedWritePaths(prepared, null);
	}

	/** Atomically reserves identities that were resolved before entering any project lock. */
	public WriteAttempt tryReserveWrites(PreparedWritePaths prepared) {
		Objects.requireNonNull(prepared, "prepared");
		if (prepared.invalidPath() != null)
			return new WriteAttempt(null, prepared.invalidPath());
		List<String> keys = prepared.targets().stream().map(PreparedTarget::key).toList();
		if (keys.isEmpty())
			return new WriteAttempt(new WriteLease(List.of(), List.of(), null), null);
		Object token = new Object();
		synchronized (monitor) {
			for (PreparedTarget target : prepared.targets()) {
				PathState state = states.get(target.key());
				boolean onlySameOwner = state != null && target.owner() != null
					&& state.anonymousOpenLeases == 0 && state.waitingOpens.isEmpty()
					&& state.openOwners.size() == 1 && state.openOwners.containsKey(target.owner());
				if ((state != null && (state.writer != null || !onlySameOwner))
						|| (target.owner() != null && writingOwners.containsKey(target.owner())))
					return new WriteAttempt(null, target.key());
			}
			for (PreparedTarget target : prepared.targets()) {
				PathState state = states.computeIfAbsent(target.key(), ignored -> new PathState());
				state.writer = token;
				if (target.owner() != null) writingOwners.put(target.owner(), token);
			}
		}
		IdentityHashMap<Project, Boolean> uniqueOwners = new IdentityHashMap<>();
		for (PreparedTarget target : prepared.targets())
			if (target.owner() != null) uniqueOwners.put(target.owner(), Boolean.TRUE);
		return new WriteAttempt(new WriteLease(List.copyOf(keys), List.copyOf(uniqueOwners.keySet()), token), null);
	}

	private void cancelOpen(OpenRequest request) {
		synchronized (monitor) {
			PathState state = states.get(request.key);
			if (state == null) return;
			if (state.waitingOpens.remove(request) && state.writer == null && state.anonymousOpenLeases == 0
					&& state.openOwners.isEmpty()
					&& state.waitingOpens.isEmpty())
				states.remove(request.key, state);
		}
	}

	private void bindOpen(String key, OpenLease lease, Project owner) {
		synchronized (monitor) {
			if (lease.closed.get() || lease.owner != null || owner == null) return;
			PathState state = states.get(key);
			if (state == null || state.anonymousOpenLeases == 0) return;
			state.anonymousOpenLeases--;
			state.openOwners.merge(owner, 1, Integer::sum);
			lease.owner = owner;
		}
	}

	private void releaseOpen(String key, Project owner) {
		PathState state = states.get(key);
		if (state == null) return;
		if (owner == null) {
			if (state.anonymousOpenLeases == 0) return;
			state.anonymousOpenLeases--;
		} else {
			Integer count = state.openOwners.get(owner);
			if (count == null) return;
			if (count == 1) state.openOwners.remove(owner); else state.openOwners.put(owner, count - 1);
		}
		if (state.anonymousOpenLeases == 0 && state.openOwners.isEmpty()
				&& state.writer == null && state.waitingOpens.isEmpty())
			states.remove(key, state);
	}

	private void releaseWrites(List<String> keys, List<Project> owners, Object token) {
		List<OpenRequest> ready = new ArrayList<>();
		synchronized (monitor) {
			for (String key : keys) {
				PathState state = states.get(key);
				if (state == null || state.writer != token) continue;
				state.writer = null;
				if (!state.waitingOpens.isEmpty()) {
					ready.addAll(state.waitingOpens);
					state.anonymousOpenLeases += state.waitingOpens.size();
					state.waitingOpens.clear();
				} else if (state.anonymousOpenLeases == 0 && state.openOwners.isEmpty()) {
					states.remove(key, state);
				}
			}
			for (Project owner : owners)
				if (writingOwners.get(owner) == token) writingOwners.remove(owner);
		}
		// Completing a future may run arbitrary continuations; never do it under the registry lock.
		for (OpenRequest request : ready)
			request.grant();
	}

	public static String canonicalPathKey(String fileName) {
		if (fileName == null || fileName.isBlank())
			throw new IllegalArgumentException("A local project path is required");
		String canonical = FilePathUtils.canonicalPath(fileName);
		return File.separatorChar == '\\' || fileName.matches("(?i)^[a-z]:[\\\\/].*")
			? canonical.toLowerCase(Locale.ROOT) : canonical;
	}

	public final class OpenRequest implements AutoCloseable {
		private final String key;
		private final CompletableFuture<OpenLease> ready = new CompletableFuture<>();
		private final AtomicBoolean closed = new AtomicBoolean();
		private final AtomicBoolean granted = new AtomicBoolean();
		private volatile OpenLease lease;

		private OpenRequest(String key) {
			this.key = key;
			ready.thenAccept(value -> {
				lease = value;
				if (closed.get()) value.close();
			});
		}

		public CompletableFuture<OpenLease> ready() {
			return ready;
		}

		public void bindOwner(Project owner) {
			OpenLease current = lease;
			if (current != null) bindOpen(key, current, owner);
			else ready.thenAccept(value -> bindOpen(key, value, owner));
		}

		private void grant() {
			if (!granted.compareAndSet(false, true)) return;
			OpenLease value = new OpenLease(key);
			if (!ready.complete(value)) value.close();
		}

		@Override
		public void close() {
			if (!closed.compareAndSet(false, true)) return;
			cancelOpen(this);
			OpenLease current = lease;
			if (current != null) current.close();
			else if (granted.get()) ready.thenAccept(OpenLease::close);
			else ready.completeExceptionally(new CancellationException("Project open request was cancelled"));
		}
	}

	public final class OpenLease implements AutoCloseable {
		private final String key;
		private final AtomicBoolean closed = new AtomicBoolean();
		private volatile Project owner;

		private OpenLease(String key) { this.key = key; }

		@Override public void close() {
			synchronized (monitor) {
				if (!closed.compareAndSet(false, true)) return;
				releaseOpen(key, owner);
			}
		}
	}

	public final class WriteLease implements AutoCloseable {
		private final List<String> keys;
		private final List<Project> owners;
		private final Object token;
		private final AtomicBoolean closed = new AtomicBoolean();

		private WriteLease(List<String> keys, List<Project> owners, Object token) {
			this.keys = keys;
			this.owners = owners;
			this.token = token;
		}

		@Override public void close() {
			if (closed.compareAndSet(false, true)) releaseWrites(keys, owners, token);
		}
	}

	public record WriteAttempt(WriteLease lease, String blockedPath) {
		public boolean acquired() { return lease != null; }
	}

	public record PreparedTarget(String key, Project owner) { }

	public record SaveTarget(Project owner, String fileName) {
		public SaveTarget {
			Objects.requireNonNull(owner, "owner");
			Objects.requireNonNull(fileName, "fileName");
		}
	}

	public record PreparedWritePaths(List<PreparedTarget> targets, String invalidPath) {
		public PreparedWritePaths {
			targets = List.copyOf(targets);
		}
	}
}
