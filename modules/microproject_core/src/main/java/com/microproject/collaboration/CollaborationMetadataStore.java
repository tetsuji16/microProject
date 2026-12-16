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

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Level;
import java.util.logging.Logger;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import com.microproject.session.FileHelper;
import com.microproject.util.RetirableFileLock;
import com.microproject.util.SafeFileReplace;

public class CollaborationMetadataStore {
	private static final Logger logger = Logger.getLogger(CollaborationMetadataStore.class.getName());
	private static final int MAX_METADATA_BYTES = 1024 * 1024; // 1 MB safety limit
	private static final long EDT_LOCK_TIMEOUT_MILLIS = 300L;
	private static final long CLOSE_TIMEOUT_MILLIS = 3000L;
	private static final long CLOSE_RETRY_MILLIS = 50L;
	private static final int MAX_CLOSE_REPLACE_ATTEMPTS = 8;
	static final long SESSION_TTL_MS = 120000L;
	private static final String SESSION_ENTRY_PREFIX = "__microproject_session_v1__";
	public static final int SCHEMA_VERSION = 1;
	private static final ObjectMapper OBJECT_MAPPER = JsonMapper.builderWithJackson2Defaults().build();
	private static final Object JVM_LOCK_REGISTRY_GUARD = new Object();
	private static final ConcurrentHashMap<String, JvmLockEntry> JVM_LOCKS = new ConcurrentHashMap<String, JvmLockEntry>();

	private static final class JvmLockEntry {
		private final ReentrantLock monitor = new ReentrantLock();
		private final AtomicInteger references = new AtomicInteger();
	}

	private final File projectFile;
	private final File sidecarFile;
	private final File legacySidecarFile;
	private final File lockFile;
	private volatile boolean retired;
	private volatile long closingDeadline;

	/**
	 * A callback whose {@code true} result removes the sidecar and its marker while the lock is held.
	 * A {@code null} result means the attempt could not finish; {@code false} is a decision to keep them.
	 */
	private interface RetiringCallback extends MetadataCallback<Boolean> {
		@Override
		default Boolean onError(Exception error) {
			logger.log(Level.FINE, "Collaboration files could not be removed yet", error);
			return null;
		}
	}

	/** Receives the leaving user's saved layout before the sidecar holding it is removed. */
	public interface WorkspaceKeeper {
		void keep(String workspacePayload) throws IOException;
	}

	public CollaborationMetadataStore(File projectFile) {
		this.projectFile = projectFile;
		this.sidecarFile = buildSidecarFile(projectFile);
		this.legacySidecarFile = buildLegacySidecarFile(projectFile);
		this.lockFile = buildLockFile(sidecarFile);
	}

	public static boolean isMpoCollaborationCandidate(String fileName) {
		return FileHelper.isMpoFile(fileName);
	}

	/**
	 * Compatibility alias for callers compiled against the previous API.  The
	 * collaboration policy itself is defined only by the MPO predicate above.
	 */
	@Deprecated
	public static boolean isCollaborationCandidate(String fileName) {
		return isMpoCollaborationCandidate(fileName);
	}

	public static File buildSidecarFile(File projectFile) {
		return buildMetadataFile(projectFile, ".microproject-sync.json");
	}

	private static File buildLegacySidecarFile(File projectFile) {
		return buildMetadataFile(projectFile, ".projectlibre-sync.json");
	}

	private static File buildMetadataFile(File projectFile, String suffix) {
		String name = projectFile.getName();
		int dot = name.lastIndexOf('.');
		String base = dot >= 0 ? name.substring(0, dot) : name;
		File parent = projectFile.getParentFile();
		return parent != null ? new File(parent, base + suffix) : new File(base + suffix);
	}

	public File getSidecarFile() {
		return sidecarFile;
	}

	/**
	 * Removes collaboration artifacts for an explicitly deleted/unshared
	 * project.  A malformed or partially synced sidecar is never treated as an
	 * empty lease table.  The sidecar and marker are removed only after the
	 * metadata has been read successfully and all leases are absent/expired,
	 * while the OS lock is held.
	 *
	 * @return {@code true} when both artifacts were removed, otherwise
	 *         {@code false} and the files are left untouched
	 */
	public boolean removeArtifactsIfUnowned() {
		final long now = System.currentTimeMillis();
		try {
			return Boolean.TRUE.equals(withLockedMetadata((RetiringCallback) metadata -> !hasLiveLease(metadata, now) && !hasFreshSession(metadata, now) && !hasUnrecognizedSessionKey(metadata)));
		} catch (CollaborationLockUnavailableException error) {
			logger.log(Level.FINE, "Collaboration lock is busy during cleanup " + projectFile, error);
			return false;
		}
	}

	/**
	 * Removes the sidecar and marker when a closing session was their only user.
	 * Anything that belongs to someone else keeps them in place: another user's
	 * record or saved layout, another running copy, a live lease, or an older
	 * release's sidecar that a new one would be migrated from again.  A busy
	 * lock or a file another program has open is only a delay, so those attempts
	 * repeat until {@link #beginClosing()}'s deadline.
	 *
	 * @return {@code true} when both artifacts were removed
	 */
	public boolean retireIfSoleUser(String userKey, String clientInstanceId, WorkspaceKeeper keeper) {
		if (retired) return true;
		beginClosing();
		while (true) {
			Boolean decided = attemptRetire(userKey, clientInstanceId, keeper);
			if (decided != null) return decided;
			if (!pauseWhileClosing()) {
				logger.log(Level.WARNING, "Collaboration files stay beside {0}: they stayed in use while it closed", projectFile);
				return false;
			}
		}
	}

	private Boolean attemptRetire(String userKey, String clientInstanceId, WorkspaceKeeper keeper) {
		try {
			return withLockedMetadata((RetiringCallback) metadata -> {
				long now = System.currentTimeMillis();
				if (legacySidecarFile.exists() || hasLiveLease(metadata, now) || hasFreshSession(metadata, now) || hasUnrecognizedSessionKey(metadata)) return false;
				if (!userKey.equals(soleKey(metadata.getUsers(), userKey))
						|| !userKey.equals(soleKey(metadata.getPerUserWorkspace(), userKey))) return false;
				UserRecord record = metadata.getUsers().get(userKey);
				if (record != null && record.getClientInstanceId() != null
						&& !clientInstanceId.equals(record.getClientInstanceId())) return false;
				UserWorkspaceState workspace = metadata.getPerUserWorkspace().get(userKey);
				if (workspace != null && workspace.getWorkspacePayload() != null) {
					try {
						keeper.keep(workspace.getWorkspacePayload());
					} catch (IOException error) {
						logger.log(Level.WARNING, "Could not keep the saved layout for " + projectFile, error);
						return false;
					}
				}
				return true;
			});
		} catch (CollaborationLockUnavailableException busy) {
			logger.log(Level.FINE, "Collaboration lock is busy during close " + projectFile, busy);
			return null;
		}
	}

	static void upsertSession(Metadata metadata, String userKey, String displayName, String instanceId, long now) {
		if (userKey.equals(sessionEntryKey(instanceId))) throw new IllegalStateException("User key collides with reserved session key");
		UserRecord canonical = canonicalUser(metadata, userKey);
		expireSessionEntries(metadata, now);
		if (canonical != null && canonical.getClientInstanceId() != null
				&& !canonical.getClientInstanceId().equals(instanceId)
				&& (isFresh(canonical.getLastSeenAt(), now) || canonical.getLastSeenAt() <= 0L)) {
			putSessionRecord(metadata, userKey, canonical.getDisplayName(), canonical.getClientInstanceId(), canonical.getLastSeenAt());
		}
		putSessionRecord(metadata, userKey, displayName, instanceId, now);
		if (canonical == null) {
			canonical = new UserRecord();
			canonical.setUserKey(userKey);
			metadata.getUsers().put(userKey, canonical);
		}
		canonical.setUserKey(userKey);
		canonical.setDisplayName(displayName);
		canonical.setClientInstanceId(instanceId);
		canonical.setLastSeenAt(now);
	}

	static boolean removeSession(Metadata metadata, String userKey, String instanceId, long now) {
		expireSessionEntries(metadata, now);
		String ownKey = sessionEntryKey(instanceId);
		UserRecord own = metadata.getUsers().get(ownKey);
		if (own != null && isSessionRecord(ownKey, own, instanceId) && userKey.equals(own.getUserKey())) metadata.getUsers().remove(ownKey);
		UserRecord canonical = canonicalUser(metadata, userKey);
		if (canonical != null && instanceId.equals(canonical.getClientInstanceId())) {
			UserRecord replacement = null;
			for (Map.Entry<String, UserRecord> entry : metadata.getUsers().entrySet()) {
				if (isSessionRecord(entry.getKey(), entry.getValue(), null)
						&& userKey.equals(entry.getValue().getUserKey())
						&& isFresh(entry.getValue().getLastSeenAt(), now)) { replacement = entry.getValue(); break; }
			}
			if (replacement == null) {
				// Keep the offline user's record while another user still has data in
				// this sidecar. A sole offline record may be removed with the sidecar
				// after its workspace has been preserved locally.
				canonical.setClientInstanceId(null);
				canonical.setLastSeenAt(0L);
			} else {
				canonical.setUserKey(userKey);
				canonical.setDisplayName(replacement.getDisplayName());
				canonical.setClientInstanceId(replacement.getClientInstanceId());
				canonical.setLastSeenAt(replacement.getLastSeenAt());
			}
		}
		return !hasFreshSession(metadata, now);
	}

	static boolean hasFreshSession(Metadata metadata, long now) {
		for (Map.Entry<String, UserRecord> entry : metadata.getUsers().entrySet())
			if (entry.getValue() != null && entry.getValue().getClientInstanceId() != null
					&& (isFresh(entry.getValue().getLastSeenAt(), now) || entry.getValue().getLastSeenAt() <= 0L)) return true;
		return false;
	}

	private static boolean hasUnrecognizedSessionKey(Metadata metadata) {
		for (Map.Entry<String, UserRecord> entry : metadata.getUsers().entrySet()) {
			if (entry.getKey().startsWith(SESSION_ENTRY_PREFIX) && !isSessionRecord(entry.getKey(), entry.getValue(), null)) return true;
		}
		return false;
	}

	static void refreshExistingSession(Metadata metadata, String userKey, String displayName, String instanceId, long now) {
		UserRecord canonical = canonicalUser(metadata, userKey);
		if (canonical == null) {
			canonical = new UserRecord();
			canonical.setUserKey(userKey);
			metadata.getUsers().put(userKey, canonical);
		}
		if (instanceId.equals(canonical.getClientInstanceId()) || canonical.getClientInstanceId() == null) {
			canonical.setDisplayName(displayName); canonical.setLastSeenAt(now);
			canonical.setClientInstanceId(instanceId);
		}
		String key = sessionEntryKey(instanceId);
		UserRecord instance = metadata.getUsers().get(key);
		if (isSessionRecord(key, instance, instanceId) && userKey.equals(instance.getUserKey())) {
			instance.setDisplayName(displayName); instance.setLastSeenAt(now);
		}
	}

	private static UserRecord canonicalUser(Metadata metadata, String userKey) {
		UserRecord record = metadata.getUsers().get(userKey);
		if (record != null && record.getUserKey() != null && !userKey.equals(record.getUserKey()))
			throw new IllegalStateException("User key is already occupied by another collaboration record");
		return record;
	}

	private static void expireSessionEntries(Metadata metadata, long now) {
		metadata.getUsers().entrySet().removeIf(entry -> isSessionRecord(entry.getKey(), entry.getValue(), null)
				&& entry.getValue().getLastSeenAt() > 0L && !isFresh(entry.getValue().getLastSeenAt(), now));
	}

	static boolean isFresh(long lastSeen, long now) {
		return lastSeen > 0L && (now <= lastSeen || now - lastSeen <= SESSION_TTL_MS);
	}
	private static String sessionEntryKey(String instanceId) { return SESSION_ENTRY_PREFIX + instanceId; }
	private static boolean isSessionRecord(String key, UserRecord record, String instanceId) {
		return record != null && record.getClientInstanceId() != null && record.getUserKey() != null
				&& !key.equals(record.getUserKey())
				&& key.equals(sessionEntryKey(record.getClientInstanceId()))
				&& (instanceId == null || instanceId.equals(record.getClientInstanceId()));
	}
	private static void putSessionRecord(Metadata metadata, String userKey, String displayName, String instanceId, long now) {
		String key = sessionEntryKey(instanceId);
		UserRecord existing = metadata.getUsers().get(key);
		if (existing != null && (!isSessionRecord(key, existing, instanceId) || !userKey.equals(existing.getUserKey())))
			throw new IllegalStateException("Reserved collaboration session key is already occupied");
		UserRecord record = existing == null ? new UserRecord() : existing;
		record.setUserKey(userKey); record.setDisplayName(displayName); record.setClientInstanceId(instanceId); record.setLastSeenAt(now);
		metadata.getUsers().put(key, record);
	}

	/**
	 * Starts the time allowed for a closing session, so that a lock nobody releases
	 * cannot stop the application from exiting.  The window's thread keeps its
	 * shorter limit.  Every later lock wait on this store shares the deadline.
	 */
	public void beginClosing() {
		if (closingDeadline != 0L) return;
		long allowed = com.microproject.util.UiDispatch.isDispatchThread() ? EDT_LOCK_TIMEOUT_MILLIS : CLOSE_TIMEOUT_MILLIS;
		closingDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(allowed);
	}

	/** Waits before another attempt at closing. @return {@code false} once the closing time has run out */
	boolean pauseWhileClosing() {
		long remaining = closingDeadline - System.nanoTime();
		if (remaining <= 0L) return false;
		try {
			TimeUnit.NANOSECONDS.sleep(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(CLOSE_RETRY_MILLIS)));
			return true;
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	private static String soleKey(Map<String, ?> entries, String expected) {
		if (entries.isEmpty()) return expected;
		return entries.size() == 1 ? entries.keySet().iterator().next() : null;
	}

	private static boolean hasLiveLease(Metadata metadata, long now) {
		return metadata.getLocks().values().stream()
				.anyMatch(lock -> lock != null && lock.getLeaseUntil() > now
						&& ((lock.getOwnerKey() != null && !lock.getOwnerKey().isBlank())
								|| (lock.getUserKey() != null && !lock.getUserKey().isBlank())));
	}

	static File buildLockFile(File sidecarFile) {
		String name = sidecarFile.getName();
		String suffix = ".json";
		String base = name.endsWith(suffix) ? name.substring(0, name.length() - suffix.length()) : name;
		File parent = sidecarFile.getParentFile();
		return parent != null ? new File(parent, base + ".lock") : new File(base + ".lock");
	}

	public Metadata load() {
		return withLockedMetadata(new MetadataCallback<Metadata>() {
			public Metadata execute(Metadata metadata) {
				return metadata;
			}
		});
	}

	public void mutate(MetadataMutation mutation) {
		withLockedMetadata(new MetadataCallback<Object>() {
			public Object execute(Metadata metadata) {
				mutation.mutate(metadata);
				return null;
			}
		});
	}

	/** Runs the completion hook after durable metadata replacement and before releasing the metadata lock. */
	public void mutateAndAfterCommit(MetadataMutation mutation, java.util.function.Consumer<Metadata> afterCommit) {
		withLockedMetadata(new MetadataCallback<Object>() {
			@Override
			public Object execute(Metadata metadata) {
				mutation.mutate(metadata);
				return null;
			}

			@Override
			public void afterCommit(Metadata metadata) {
				afterCommit.accept(metadata);
			}
		});
	}

	public <T> T withLockedMetadata(MetadataCallback<T> callback) {
		String lockKey;
		try {
			lockKey = lockFile.getCanonicalPath();
		} catch (IOException e) {
			lockKey = lockFile.getAbsolutePath();
		}
		JvmLockEntry entry;
		synchronized (JVM_LOCK_REGISTRY_GUARD) {
			entry = JVM_LOCKS.computeIfAbsent(lockKey, key -> new JvmLockEntry());
			entry.references.incrementAndGet();
		}
		long deadline = lockDeadline();
		try {
			acquireJvmLock(entry.monitor, deadline);
			try {
				return withLockedMetadataUnderJvmLock(callback, deadline);
			} finally {
				entry.monitor.unlock();
			}
		} finally {
			releaseJvmLock(lockKey, entry);
		}
	}

	private static void releaseJvmLock(String lockKey, JvmLockEntry entry) {
		synchronized (JVM_LOCK_REGISTRY_GUARD) {
			if (entry.references.decrementAndGet() == 0) {
				// Removal is guarded together with reference acquisition. A waiter
				// can therefore never observe a removed entry and create a second
				// monitor for the same canonical path.
				JVM_LOCKS.remove(lockKey, entry);
			}
		}
	}

	/** Package-private visibility keeps registry assertions out of production APIs. */
	static int jvmLockRegistrySizeForTests() {
		return JVM_LOCKS.size();
	}

	/** Package-private diagnostic used to prove monitor identity during contention. */
	static Object jvmLockMonitorForTests(File projectFile) {
		String key;
		try {
			key = buildLockFile(buildSidecarFile(projectFile)).getCanonicalPath();
		} catch (IOException e) {
			key = buildLockFile(buildSidecarFile(projectFile)).getAbsolutePath();
		}
		synchronized (JVM_LOCK_REGISTRY_GUARD) {
			JvmLockEntry entry = JVM_LOCKS.get(key);
			return entry == null ? null : entry.monitor;
		}
	}

	/** Package-private diagnostic used to ensure a waiter joined a lock entry. */
	static int jvmLockReferenceCountForTests(File projectFile) {
		String key;
		try {
			key = buildLockFile(buildSidecarFile(projectFile)).getCanonicalPath();
		} catch (IOException e) {
			key = buildLockFile(buildSidecarFile(projectFile)).getAbsolutePath();
		}
		synchronized (JVM_LOCK_REGISTRY_GUARD) {
			JvmLockEntry entry = JVM_LOCKS.get(key);
			return entry == null ? 0 : entry.references.get();
		}
	}

	private <T> T withLockedMetadataUnderJvmLock(MetadataCallback<T> callback, long deadline) {
		if (retired) {
			return callback.onError(new CollaborationLockUnavailableException("Collaboration metadata was closed"));
		}
		RetirableFileLock markerLock = null;
		FileChannel legacyChannel = null;
		FileLock legacyLock = null;
		try {
			File parent = sidecarFile.getParentFile();
			if (parent != null) {
				Files.createDirectories(parent.toPath());
			}
			markerLock = RetirableFileLock.acquire(lockFile.toPath(), channel -> acquireFileLock(channel, deadline));
			// The canonical path is authoritative once present. During one-time
			// migration, hold the legacy marker too so older local writers cannot
			// change the source while it is copied; all new writers serialize on
			// the canonical marker.
			boolean useLegacy = !sidecarFile.exists() && legacySidecarFile.exists();
			if (useLegacy) {
				File legacyLockFile = buildLockFile(legacySidecarFile);
				legacyChannel = FileChannel.open(legacyLockFile.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
				legacyLock = acquireFileLock(legacyChannel, deadline);
			}
			byte[] originalBytes = useLegacy ? readAllBytes(legacySidecarFile) : readAllBytes(sidecarFile);
			Metadata metadata;
			try {
				metadata = originalBytes.length == 0 ? createDefaultMetadata() : parseMetadata(originalBytes);
			} catch (Exception parseEx) {
				// A cloud sync client can expose a partial sidecar transiently. Never
				// replace it with an empty lock table: that would discard live leases
				// and permit concurrent edits. The caller must retry after sync settles.
				logger.log(Level.WARNING, "Failed to parse collaboration metadata for " + projectFile + "; leaving it unchanged", parseEx);
				return callback.onError(parseEx);
			}
			normalize(metadata);
			T result = callback.execute(metadata);
			if (callback instanceof RetiringCallback) {
				if (!Boolean.TRUE.equals(result)) return result;
				Files.deleteIfExists(sidecarFile.toPath());
				if (!markerLock.retire()) return callback.onError(new IOException("Lock marker stays in place"));
				retired = true;
				return result;
			}
			writeMetadataIfChanged(useLegacy ? null : originalBytes, metadata);
			callback.afterCommit(metadata);
			return result;
		} catch (Exception e) {
			return callback.onError(e);
		} finally {
			try {
				if (legacyLock != null) legacyLock.release();
			} catch (IOException e) {
				logger.log(Level.FINE, "Failed to release legacy file lock on {0}", legacySidecarFile);
			}
			try {
				if (legacyChannel != null) legacyChannel.close();
			} catch (IOException e) {
				logger.log(Level.FINE, "Failed to close legacy file channel on {0}", legacySidecarFile);
			}
			try {
				if (markerLock != null) {
					markerLock.close();
				}
			} catch (IOException e) {
				logger.log(Level.FINE, "Failed to release file lock on {0}", sidecarFile);
			}
		}
	}

	private long lockDeadline() {
		if (closingDeadline != 0L) return closingDeadline;
		return com.microproject.util.UiDispatch.isDispatchThread()
				? System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(EDT_LOCK_TIMEOUT_MILLIS)
				: 0L;
	}

	private static void acquireJvmLock(ReentrantLock lock, long deadline) {
		try {
			if (deadline == 0L) {
				lock.lock();
			} else if (!lock.tryLock(Math.max(0L, deadline - System.nanoTime()), TimeUnit.NANOSECONDS)) {
				throw new CollaborationLockUnavailableException("Timed out waiting for the local collaboration lock");
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new CollaborationLockUnavailableException("Interrupted while waiting for the local collaboration lock", e);
		}
	}

	private static FileLock acquireFileLock(FileChannel channel, long deadline) throws IOException {
		if (deadline == 0L) {
			return channel.lock();
		}
		while (true) {
			try {
				FileLock lock = channel.tryLock();
				if (lock != null) return lock;
			} catch (java.nio.channels.OverlappingFileLockException ignored) {
				// A different local session holds this marker; retry only until the EDT deadline.
			}
			long remaining = deadline - System.nanoTime();
			if (remaining <= 0L) {
				throw new CollaborationLockUnavailableException("Timed out waiting for the collaboration file lock");
			}
			try {
				TimeUnit.NANOSECONDS.sleep(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(10L)));
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new CollaborationLockUnavailableException("Interrupted while waiting for the collaboration file lock", e);
			}
		}
	}

	private byte[] readAllBytes(File source) throws IOException {
		if (!source.exists()) {
			return new byte[0];
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (java.io.InputStream input = Files.newInputStream(source.toPath())) {
			byte[] buf = new byte[4096];
			int read;
			int total = 0;
			while ((read = input.read(buf)) != -1) {
				total += read;
				if (total > MAX_METADATA_BYTES) {
					throw new IOException("Metadata file exceeds maximum allowed size of " + MAX_METADATA_BYTES + " bytes");
				}
				out.write(buf, 0, read);
			}
		}
		return out.toByteArray();
	}

	private void writeMetadataIfChanged(byte[] originalBytes, Metadata metadata) throws IOException {
		byte[] bytes;
		try {
			bytes = OBJECT_MAPPER.writeValueAsBytes(metadata);
		} catch (JacksonException exception) {
			throw new IOException("Failed to serialize collaboration metadata", exception);
		}
		if (Arrays.equals(originalBytes, bytes)) {
			return;
		}
		if (bytes.length > MAX_METADATA_BYTES) {
			throw new IOException("Metadata file exceeds maximum allowed size of " + MAX_METADATA_BYTES + " bytes");
		}
		Path parent = sidecarFile.toPath().toAbsolutePath().getParent();
		Path temporary = Files.createTempFile(parent, sidecarFile.getName() + ".", ".tmp");
		try {
			writeTempFile(temporary, bytes);
			SafeFileReplace.forceToDisk(temporary);
			replaceMetadataWhileLocked(temporary);
		} finally {
			Files.deleteIfExists(temporary);
		}
	}

	private void replaceMetadataWhileLocked(Path temporary) throws IOException {
		for (int attempt = 1; ; attempt++) {
			try {
				moveMetadataFile(temporary, sidecarFile.toPath());
				return;
			} catch (AccessDeniedException busy) {
				// A short-lived Windows reader can deny the rename even when we
				// own the collaboration lock. Keep the staged bytes and retry only
				// that move; releasing the lock would let a peer write a newer
				// sidecar that these staged bytes must not overwrite.
				if (closingDeadline == 0L || attempt >= MAX_CLOSE_REPLACE_ATTEMPTS || !pauseWhileClosing()) throw busy;
			}
		}
	}

	/** Fault-injection seam for the move, after the temporary file has been forced. */
	void moveMetadataFile(Path temporary, Path target) throws IOException {
		SafeFileReplace.moveAtomically(temporary, target, true);
	}

	/** Hook for fault-injection tests; the sidecar is not touched until this succeeds. */
	protected void writeTempFile(Path temporary, byte[] bytes) throws IOException {
		try (FileChannel output = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
			java.nio.ByteBuffer buffer = java.nio.ByteBuffer.wrap(bytes);
			while (buffer.hasRemaining()) {
				output.write(buffer);
			}
			output.force(true);
		}
	}

	private Metadata createDefaultMetadata() {
		Metadata metadata = new Metadata();
		metadata.setSchemaVersion(SCHEMA_VERSION);
		metadata.setProjectFileName(projectFile.getName());
		metadata.setProjectFingerprint(projectFile.getName());
		refreshProjectStats(metadata);
		return metadata;
	}

	public void refreshProjectStats(Metadata metadata) {
		refreshProjectStats(metadata, projectFile);
	}

	void refreshProjectStats(Metadata metadata, File dataFile) {
		if (dataFile == null) return;
		metadata.setProjectFileLastModified(dataFile.exists() ? dataFile.lastModified() : 0L);
		metadata.setProjectFileLength(dataFile.exists() ? dataFile.length() : 0L);
	}

	private Metadata parseMetadata(byte[] bytes) {
		try {
			return OBJECT_MAPPER.readValue(bytes, Metadata.class);
		} catch (JacksonException e) {
			throw new RuntimeException("Failed to parse collaboration metadata", e);
		}
	}

	private void normalize(Metadata metadata) {
		if (metadata.getSchemaVersion() <= 0) {
			metadata.setSchemaVersion(SCHEMA_VERSION);
		}
		if (metadata.getProjectFileName() == null) {
			metadata.setProjectFileName(projectFile.getName());
		}
		if (metadata.getProjectFingerprint() == null) {
			metadata.setProjectFingerprint(projectFile.getName());
		}
		if (metadata.getUsers() == null) {
			metadata.setUsers(new LinkedHashMap<String, UserRecord>());
		}
		if (metadata.getLocks() == null) {
			metadata.setLocks(new LinkedHashMap<String, LockRecord>());
		}
		if (metadata.getPerUserWorkspace() == null) {
			metadata.setPerUserWorkspace(new LinkedHashMap<String, UserWorkspaceState>());
		}
	}

	public interface MetadataMutation {
		void mutate(Metadata metadata);
	}

	public interface MetadataCallback<T> {
		T execute(Metadata metadata);

		default void afterCommit(Metadata metadata) {
		}

		default T onError(Exception e) {
			if (e instanceof CollaborationLockUnavailableException lockUnavailable) {
				throw lockUnavailable;
			}
			throw new RuntimeException(e);
		}
	}

	public static class Metadata implements java.io.Serializable {
		private static final long serialVersionUID = 1L;
		private int schemaVersion;
		private String projectFingerprint;
		private String projectFileName;
		private long projectFileLastModified;
		private long projectFileLength;
		private Map<String, UserRecord> users = new LinkedHashMap<String, UserRecord>();
		private Map<String, LockRecord> locks = new LinkedHashMap<String, LockRecord>();
		private Map<String, UserWorkspaceState> perUserWorkspace = new LinkedHashMap<String, UserWorkspaceState>();

		public static Metadata fromMap(Map<?, ?> map) {
			Metadata metadata = new Metadata();
			metadata.schemaVersion = asInt(map.get("schemaVersion"), SCHEMA_VERSION);
			metadata.projectFingerprint = asString(map.get("projectFingerprint"));
			metadata.projectFileName = asString(map.get("projectFileName"));
			metadata.projectFileLastModified = asLong(map.get("projectFileLastModified"));
			metadata.projectFileLength = asLong(map.get("projectFileLength"));
			Map<?, ?> usersMap = asMap(map.get("users"));
			if (usersMap != null) {
				for (Map.Entry<?, ?> entry : usersMap.entrySet()) {
					metadata.users.put(String.valueOf(entry.getKey()), UserRecord.fromMap(asMap(entry.getValue())));
				}
			}
			Map<?, ?> locksMap = asMap(map.get("locks"));
			if (locksMap != null) {
				for (Map.Entry<?, ?> entry : locksMap.entrySet()) {
					metadata.locks.put(String.valueOf(entry.getKey()), LockRecord.fromMap(asMap(entry.getValue())));
				}
			}
			Map<?, ?> workspaceMap = asMap(map.get("perUserWorkspace"));
			if (workspaceMap != null) {
				for (Map.Entry<?, ?> entry : workspaceMap.entrySet()) {
					metadata.perUserWorkspace.put(String.valueOf(entry.getKey()), fromWorkspaceMap(asMap(entry.getValue())));
				}
			}
			return metadata;
		}

		private static UserWorkspaceState fromWorkspaceMap(Map<?, ?> map) {
			UserWorkspaceState state = new UserWorkspaceState();
			if (map == null) {
				return state;
			}
			state.setUserKey(asString(map.get("userKey")));
			state.setDisplayName(asString(map.get("displayName")));
			state.setSavedAt(asLong(map.get("savedAt")));
			state.setWorkspacePayload(asString(map.get("workspacePayload")));
			return state;
		}

		public Map<String, Object> toMap() {
			Map<String, Object> map = new LinkedHashMap<String, Object>();
			map.put("schemaVersion", Integer.valueOf(schemaVersion));
			map.put("projectFingerprint", projectFingerprint);
			map.put("projectFileName", projectFileName);
			map.put("projectFileLastModified", Long.valueOf(projectFileLastModified));
			map.put("projectFileLength", Long.valueOf(projectFileLength));
			Map<String, Object> usersMap = LinkedHashMap.newLinkedHashMap(users.size());
			for (Map.Entry<String, UserRecord> entry : users.entrySet()) {
				usersMap.put(entry.getKey(), entry.getValue().toMap());
			}
			map.put("users", usersMap);
			Map<String, Object> locksMap = LinkedHashMap.newLinkedHashMap(locks.size());
			for (Map.Entry<String, LockRecord> entry : locks.entrySet()) {
				locksMap.put(entry.getKey(), entry.getValue().toMap());
			}
			map.put("locks", locksMap);
			Map<String, Object> workspaceMap = LinkedHashMap.newLinkedHashMap(perUserWorkspace.size());
			for (Map.Entry<String, UserWorkspaceState> entry : perUserWorkspace.entrySet()) {
				Map<String, Object> stateMap = LinkedHashMap.newLinkedHashMap(4);
				UserWorkspaceState state = entry.getValue();
				stateMap.put("userKey", state.getUserKey());
				stateMap.put("displayName", state.getDisplayName());
				stateMap.put("savedAt", Long.valueOf(state.getSavedAt()));
				stateMap.put("workspacePayload", state.getWorkspacePayload());
				workspaceMap.put(entry.getKey(), stateMap);
			}
			map.put("perUserWorkspace", workspaceMap);
			return map;
		}

		public int getSchemaVersion() {
			return schemaVersion;
		}

		public void setSchemaVersion(int schemaVersion) {
			this.schemaVersion = schemaVersion;
		}

		public String getProjectFingerprint() {
			return projectFingerprint;
		}

		public void setProjectFingerprint(String projectFingerprint) {
			this.projectFingerprint = projectFingerprint;
		}

		public String getProjectFileName() {
			return projectFileName;
		}

		public void setProjectFileName(String projectFileName) {
			this.projectFileName = projectFileName;
		}

		public long getProjectFileLastModified() {
			return projectFileLastModified;
		}

		public void setProjectFileLastModified(long projectFileLastModified) {
			this.projectFileLastModified = projectFileLastModified;
		}

		public long getProjectFileLength() {
			return projectFileLength;
		}

		public void setProjectFileLength(long projectFileLength) {
			this.projectFileLength = projectFileLength;
		}

		public Map<String, UserRecord> getUsers() {
			return users;
		}

		public void setUsers(Map<String, UserRecord> users) {
			this.users = users;
		}

		public Map<String, LockRecord> getLocks() {
			return locks;
		}

		public void setLocks(Map<String, LockRecord> locks) {
			this.locks = locks;
		}

		public Map<String, UserWorkspaceState> getPerUserWorkspace() {
			return perUserWorkspace;
		}

		public void setPerUserWorkspace(Map<String, UserWorkspaceState> perUserWorkspace) {
			this.perUserWorkspace = perUserWorkspace;
		}
	}

	public static class UserRecord implements java.io.Serializable {
		private static final long serialVersionUID = 1L;
		private String userKey;
		private String displayName;
		private String clientInstanceId;
		private long lastSeenAt;

		public static UserRecord fromMap(Map<?, ?> map) {
			UserRecord record = new UserRecord();
			if (map == null) {
				return record;
			}
			record.userKey = asString(map.get("userKey"));
			record.displayName = asString(map.get("displayName"));
			record.clientInstanceId = asString(map.get("clientInstanceId"));
			record.lastSeenAt = asLong(map.get("lastSeenAt"));
			return record;
		}

		public Map<String, Object> toMap() {
			Map<String, Object> map = LinkedHashMap.newLinkedHashMap(4);
			map.put("userKey", userKey);
			map.put("displayName", displayName);
			map.put("clientInstanceId", clientInstanceId);
			map.put("lastSeenAt", Long.valueOf(lastSeenAt));
			return map;
		}

		public String getUserKey() {
			return userKey;
		}

		public void setUserKey(String userKey) {
			this.userKey = userKey;
		}

		public String getDisplayName() {
			return displayName;
		}

		public void setDisplayName(String displayName) {
			this.displayName = displayName;
		}

		public String getClientInstanceId() {
			return clientInstanceId;
		}

		public void setClientInstanceId(String clientInstanceId) {
			this.clientInstanceId = clientInstanceId;
		}

		public long getLastSeenAt() {
			return lastSeenAt;
		}

		public void setLastSeenAt(long lastSeenAt) {
			this.lastSeenAt = lastSeenAt;
		}
	}

	public static class LockRecord implements java.io.Serializable {
		private static final long serialVersionUID = 1L;
		private long taskId;
		private String ownerKey;
		private String userKey;
		private String displayName;
		private String clientInstanceId;
		private long leaseUntil;
		private long updatedAt;

		public static LockRecord fromMap(Map<?, ?> map) {
			LockRecord record = new LockRecord();
			if (map == null) {
				return record;
			}
			record.taskId = asLong(map.get("taskId"));
			record.ownerKey = asString(map.get("ownerKey"));
			record.userKey = asString(map.get("userKey"));
			record.displayName = asString(map.get("displayName"));
			record.clientInstanceId = asString(map.get("clientInstanceId"));
			record.leaseUntil = asLong(map.get("leaseUntil"));
			record.updatedAt = asLong(map.get("updatedAt"));
			return record;
		}

		public Map<String, Object> toMap() {
			Map<String, Object> map = LinkedHashMap.newLinkedHashMap(7);
			map.put("taskId", Long.valueOf(taskId));
			map.put("ownerKey", ownerKey);
			map.put("userKey", userKey);
			map.put("displayName", displayName);
			map.put("clientInstanceId", clientInstanceId);
			map.put("leaseUntil", Long.valueOf(leaseUntil));
			map.put("updatedAt", Long.valueOf(updatedAt));
			return map;
		}

		public long getTaskId() {
			return taskId;
		}

		public void setTaskId(long taskId) {
			this.taskId = taskId;
		}

		public String getOwnerKey() {
			return ownerKey;
		}

		public void setOwnerKey(String ownerKey) {
			this.ownerKey = ownerKey;
		}

		public String getUserKey() {
			return userKey;
		}

		public void setUserKey(String userKey) {
			this.userKey = userKey;
		}

		public String getDisplayName() {
			return displayName;
		}

		public void setDisplayName(String displayName) {
			this.displayName = displayName;
		}

		public String getClientInstanceId() {
			return clientInstanceId;
		}

		public void setClientInstanceId(String clientInstanceId) {
			this.clientInstanceId = clientInstanceId;
		}

		public long getLeaseUntil() {
			return leaseUntil;
		}

		public void setLeaseUntil(long leaseUntil) {
			this.leaseUntil = leaseUntil;
		}

		public long getUpdatedAt() {
			return updatedAt;
		}

		public void setUpdatedAt(long updatedAt) {
			this.updatedAt = updatedAt;
		}
	}

	private static Map<?, ?> asMap(Object value) {
		return value instanceof Map<?, ?> map ? map : null;
	}

	private static String asString(Object value) {
		return value == null ? null : String.valueOf(value);
	}

	private static long asLong(Object value) {
		if (value instanceof Number) {
			return ((Number) value).longValue();
		}
		if (value == null) {
			return 0L;
		}
		try {
			return Long.parseLong(String.valueOf(value));
		} catch (NumberFormatException e) {
			return 0L;
		}
	}

	private static int asInt(Object value, int defaultValue) {
		if (value instanceof Number) {
			return ((Number) value).intValue();
		}
		if (value == null) {
			return defaultValue;
		}
		try {
			return Integer.parseInt(String.valueOf(value));
		} catch (NumberFormatException e) {
			return defaultValue;
		}
	}

}
