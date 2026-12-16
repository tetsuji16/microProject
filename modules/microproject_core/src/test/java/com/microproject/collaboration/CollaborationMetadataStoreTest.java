/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.collaboration;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.awt.EventQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import com.microproject.util.UiDispatcher;
import com.microproject.util.UiDispatch;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.AccessDeniedException;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

class CollaborationMetadataStoreTest {
	@BeforeEach
	void useEdtDispatcher() {
		UiDispatch.setDispatcher(new UiDispatcher() {
			@Override public void invokeLater(Runnable task) { EventQueue.invokeLater(task); }
			@Override public boolean isDispatchThread() { return EventQueue.isDispatchThread(); }
		});
	}

	@AfterEach
	void restoreUiDispatcher() {
		UiDispatch.setDispatcher(null);
	}

	@Test
	void onlyMpoFilesAreCollaborationCandidates() {
		assertTrue(CollaborationMetadataStore.isMpoCollaborationCandidate("plan.mpo"));
		assertTrue(CollaborationMetadataStore.isMpoCollaborationCandidate("plan.MPO"));
		assertFalse(CollaborationMetadataStore.isMpoCollaborationCandidate("plan.pod"));
		assertFalse(CollaborationMetadataStore.isMpoCollaborationCandidate("plan.xml"));
		assertFalse(CollaborationMetadataStore.isMpoCollaborationCandidate("plan.xlsx"));
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
	void deniedRenamePreservesOriginalBytesDuringAndAfterFailedTransaction(boolean closing,
			@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Path project = Files.createFile(dir.resolve("denied-close.mpo"));
		var seed = new CollaborationMetadataStore(project.toFile());
		seed.mutate(metadata -> metadata.setProjectFingerprint("original"));
		byte[] original = Files.readAllBytes(seed.getSidecarFile().toPath());
		var attempts = new java.util.concurrent.atomic.AtomicInteger();
		var staging = new java.util.concurrent.atomic.AtomicReference<Path>();
		var store = new CollaborationMetadataStore(project.toFile()) {
			@Override void moveMetadataFile(Path temporary, Path target) throws IOException {
				int attempt = attempts.incrementAndGet();
				if (attempt == 1) staging.set(temporary);
				else assertEquals(staging.get(), temporary, "the same staged file is reused under the lock");
				assertArrayEquals(original, Files.readAllBytes(target));
				throw new AccessDeniedException(temporary.toString(), target.toString(), "injected sharing conflict");
			}
		};
		if (closing) store.beginClosing();
		var failure = assertThrows(RuntimeException.class,
			() -> store.mutate(metadata -> metadata.setProjectFingerprint("must-not-commit")));
		assertInstanceOf(AccessDeniedException.class, failure.getCause());
		if (closing) assertTrue(attempts.get() > 1 && attempts.get() <= 8, "closing retries but is bounded");
		else assertEquals(1, attempts.get(), "active-document saves do not retry a denied move");
		assertArrayEquals(original, Files.readAllBytes(seed.getSidecarFile().toPath()));
		assertTrue(Files.isRegularFile(CollaborationMetadataStore.buildLockFile(seed.getSidecarFile()).toPath()));
		assertFalse(Files.exists(staging.get()), "the failed staged file is cleaned up");
		assertEquals("original", seed.load().getProjectFingerprint(), "the marker can be reacquired after failure");
	}

	@Test
	void closingRetryCommitsOnlyTheOriginalMutationAndPreservesPeerMetadata(
			@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Path project = Files.createFile(dir.resolve("transient-denial.mpo"));
		var seed = new CollaborationMetadataStore(project.toFile());
		long now = System.currentTimeMillis();
		seed.mutate(metadata -> {
			CollaborationMetadataStore.upsertSession(metadata, "alice", "Alice", "alice-1", now);
			CollaborationMetadataStore.upsertSession(metadata, "bob", "Bob", "bob-1", now);
			CollaborationMetadataStore.LockRecord lock = new CollaborationMetadataStore.LockRecord();
			lock.setOwnerKey("bob#bob-1");
			lock.setUserKey("bob");
			lock.setClientInstanceId("bob-1");
			lock.setTaskId(7L);
			lock.setLeaseUntil(now + CollaborationMetadataStore.SESSION_TTL_MS);
			metadata.getLocks().put("7", lock);
			UserWorkspaceState layout = new UserWorkspaceState();
			layout.setWorkspacePayload("bGF5b3V0");
			metadata.getPerUserWorkspace().put("bob", layout);
		});
		var attempts = new java.util.concurrent.atomic.AtomicInteger();
		var callbacks = new java.util.concurrent.atomic.AtomicInteger();
		var store = new CollaborationMetadataStore(project.toFile()) {
			@Override void moveMetadataFile(Path temporary, Path target) throws IOException {
				if (attempts.incrementAndGet() == 1)
					throw new AccessDeniedException(temporary.toString(), target.toString(), "injected sharing conflict");
				super.moveMetadataFile(temporary, target);
			}
		};
		store.beginClosing();
		store.mutate(metadata -> {
			callbacks.incrementAndGet();
			CollaborationMetadataStore.removeSession(metadata, "alice", "alice-1", now);
		});
		assertEquals(2, attempts.get());
		assertEquals(1, callbacks.get(), "only replacement is retried");
		var remaining = seed.load();
		assertTrue(remaining.getUsers().values().stream().noneMatch(user -> "alice-1".equals(user.getClientInstanceId())));
		assertEquals("bob-1", remaining.getUsers().get("bob").getClientInstanceId());
		assertEquals("bob#bob-1", remaining.getLocks().get("7").getOwnerKey());
		assertEquals("bGF5b3V0", remaining.getPerUserWorkspace().get("bob").getWorkspacePayload());
	}

	@Test
	void metadataRoundTripPreservesEscapedUserData() throws Exception {
		Path project = Files.createTempFile("mpo-collaboration-roundtrip", ".mpo");
		CollaborationMetadataStore store = new CollaborationMetadataStore(project.toFile());
		store.mutate(metadata -> {
			CollaborationMetadataStore.UserRecord user = new CollaborationMetadataStore.UserRecord();
			user.setUserKey("alice");
			user.setDisplayName("Alice \"A\"\nTeam");
			user.setClientInstanceId("client-1");
			user.setLastSeenAt(123456789L);
			metadata.getUsers().put(user.getUserKey(), user);

			CollaborationMetadataStore.LockRecord lock = new CollaborationMetadataStore.LockRecord();
			lock.setTaskId(42L);
			lock.setOwnerKey("alice#client-1");
			lock.setUserKey("alice");
			lock.setDisplayName(user.getDisplayName());
			lock.setClientInstanceId("client-1");
			lock.setLeaseUntil(987654321L);
			lock.setUpdatedAt(987654000L);
			metadata.getLocks().put("42", lock);
		});

		CollaborationMetadataStore.Metadata metadata = store.load();
		assertEquals(1, metadata.getUsers().size());
		assertEquals(1, metadata.getLocks().size());
		assertEquals("Alice \"A\"\nTeam", metadata.getUsers().get("alice").getDisplayName());
		assertEquals(42L, metadata.getLocks().get("42").getTaskId());

		String sidecar = Files.readString(store.getSidecarFile().toPath());
		assertTrue(sidecar.startsWith("{"));
		assertTrue(sidecar.contains("\"schemaVersion\""));
		assertTrue(sidecar.contains("\\n"));
	}

	@Test
	void unversionedLegacySidecarLoadsAndIsUpgradedWithoutLosingUsers() throws Exception {
		Path project = Files.createTempFile("mpo-collaboration-legacy", ".mpo");
		Path sidecar = legacySidecar(project);
		Files.writeString(sidecar,
			"{\"projectFingerprint\":\"legacy-fingerprint\",\"users\":{\"alice\":{\"userKey\":\"alice\"}}}",
			StandardCharsets.UTF_8);

		CollaborationMetadataStore store = new CollaborationMetadataStore(project.toFile());
		CollaborationMetadataStore.Metadata metadata = store.load();

		assertEquals(CollaborationMetadataStore.SCHEMA_VERSION, metadata.getSchemaVersion());
		assertEquals("legacy-fingerprint", metadata.getProjectFingerprint());
		assertEquals("alice", metadata.getUsers().get("alice").getUserKey());
		Path canonical = store.getSidecarFile().toPath();
		assertTrue(Files.exists(canonical), "legacy metadata is migrated on save");
		assertTrue(Files.exists(sidecar), "migration preserves the legacy file");
		String upgraded = Files.readString(canonical);
		assertTrue(upgraded.contains("\"schemaVersion\":1"));
	}

	@Test
	void canonicalSidecarWinsWhenBothNamesExist() throws Exception {
		Path project = Files.createTempFile("mpo-collaboration-priority", ".mpo");
		Path canonical = CollaborationMetadataStore.buildSidecarFile(project.toFile()).toPath();
		Path legacy = legacySidecar(project);
		Files.writeString(canonical, "{\"projectFingerprint\":\"canonical\"}");
		Files.writeString(legacy, "{\"projectFingerprint\":\"legacy\"}");

		CollaborationMetadataStore store = new CollaborationMetadataStore(project.toFile());
		assertEquals("canonical", store.load().getProjectFingerprint());
		assertTrue(Files.exists(legacy), "the losing legacy file is preserved");
	}

	@Test
	void malformedCanonicalSidecarDoesNotFallBackToLegacy() throws Exception {
		Path project = Files.createTempFile("mpo-collaboration-no-fallback", ".mpo");
		Path canonical = CollaborationMetadataStore.buildSidecarFile(project.toFile()).toPath();
		Path legacy = legacySidecar(project);
		byte[] partial = "{\"schemaVersion\":".getBytes(StandardCharsets.UTF_8);
		Files.write(canonical, partial);
		Files.writeString(legacy, "{\"projectFingerprint\":\"must-not-win\"}");

		CollaborationMetadataStore store = new CollaborationMetadataStore(project.toFile());
		assertThrows(RuntimeException.class, store::load);
		assertArrayEquals(partial, Files.readAllBytes(canonical));
	}

	@Test
	void malformedSidecarIsNeverReplacedDuringCloudSync() throws Exception {
		Path project = Files.createTempFile("mpo-collaboration", ".mpo");
		Path sidecar = CollaborationMetadataStore.buildSidecarFile(project.toFile()).toPath();
		byte[] partial = "{\"schemaVersion\":".getBytes(StandardCharsets.UTF_8);
		Files.write(sidecar, partial);

		CollaborationMetadataStore store = new CollaborationMetadataStore(project.toFile());
		assertThrows(RuntimeException.class, () -> store.mutate(metadata -> metadata.setProjectFingerprint("must-not-write")));
		assertArrayEquals(partial, Files.readAllBytes(sidecar));
	}

	@Test
	void lockFileUsesTheStableCompatibilityName() throws Exception {
		Path project = Files.createTempFile("mpo-collaboration", ".mpo");
		Path sidecar = CollaborationMetadataStore.buildSidecarFile(project.toFile()).toPath();

		assertTrue(sidecar.getFileName().toString().endsWith(".microproject-sync.json"));
		assertTrue(CollaborationMetadataStore.buildLockFile(sidecar.toFile()).getName()
				.endsWith(".microproject-sync.lock"));
	}

	@Test
	void lockMarkerRemainsButActiveOsLockIsReleasedAfterTransaction() throws Exception {
		Path project = Files.createTempFile("mpo-collaboration", ".mpo");
		CollaborationMetadataStore store = new CollaborationMetadataStore(project.toFile());
		store.mutate(metadata -> metadata.setProjectFingerprint("transaction-complete"));

		Path lockPath = CollaborationMetadataStore.buildLockFile(store.getSidecarFile()).toPath();
		assertTrue(Files.isRegularFile(lockPath), "compatibility marker remains after the transaction");
		try (FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.WRITE);
			 FileLock lock = channel.tryLock()) {
			assertNotNull(lock, "the transaction must release its active OS lock");
		}
	}

	@Test
	void eventDispatchThreadDoesNotWaitIndefinitelyForExternalMetadataLock() throws Exception {
		Path project = Files.createTempFile("mpo-collaboration-edt-lock", ".mpo");
		CollaborationMetadataStore store = new CollaborationMetadataStore(project.toFile());
		Path lockPath = CollaborationMetadataStore.buildLockFile(store.getSidecarFile()).toPath();
		long startedAt = System.nanoTime();
		try (FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
			 FileLock _ = channel.lock()) {
			java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
			EventQueue.invokeAndWait(() -> {
				try {
					store.load();
				} catch (Throwable error) {
					failure.set(error);
				}
			});
			long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
			assertInstanceOf(CollaborationLockUnavailableException.class, failure.get());
			assertTrue(elapsedMillis < 2000L, "the EDT lock wait must remain bounded");
		}
	}

	@Test
	void closingUserRetiresTheSidecarOnlyWhenNothingElseNeedsIt() throws Exception {
		Path project = Files.createTempFile("mpo-collaboration", ".mpo");
		CollaborationMetadataStore store = new CollaborationMetadataStore(project.toFile());
		Path sidecar = store.getSidecarFile().toPath();
		Path marker = CollaborationMetadataStore.buildLockFile(store.getSidecarFile()).toPath();
		CollaborationMetadataStore.WorkspaceKeeper noLayout = payload -> { throw new AssertionError("no layout expected"); };

		store.mutate(metadata -> {
			CollaborationMetadataStore.LockRecord lock = new CollaborationMetadataStore.LockRecord();
			lock.setOwnerKey("editor-1");
			lock.setLeaseUntil(System.currentTimeMillis() + 60_000L);
			metadata.getLocks().put("task-1", lock);
		});
		assertFalse(store.retireIfSoleUser("alice", "copy-1", noLayout), "a live lease blocks removal");
		store.mutate(metadata -> metadata.getLocks().clear());

		CollaborationMetadataStore.WorkspaceKeeper failing = payload -> { throw new IOException("disk full"); };
		store.mutate(metadata -> {
			UserWorkspaceState layout = new UserWorkspaceState();
			layout.setWorkspacePayload("bGF5b3V0");
			metadata.getPerUserWorkspace().put("alice", layout);
		});
		assertFalse(store.retireIfSoleUser("alice", "copy-1", failing), "a layout that cannot be kept stays in the sidecar");
		assertTrue(Files.isRegularFile(sidecar));

		Path legacy = project.resolveSibling(sidecar.getFileName().toString().replace(".microproject-sync.", ".projectlibre-sync."));
		Files.writeString(legacy, "{}");
		assertFalse(store.retireIfSoleUser("alice", "copy-1", payload -> { }), "a new sidecar would be migrated from the old one again");
		Files.delete(legacy);

		byte[] partial = "{\"users\":".getBytes(StandardCharsets.UTF_8);
		byte[] valid = Files.readAllBytes(sidecar);
		Files.write(sidecar, partial);
		assertFalse(store.retireIfSoleUser("alice", "copy-1", payload -> { }), "a damaged sidecar is never removed");
		assertArrayEquals(partial, Files.readAllBytes(sidecar));
		Files.write(sidecar, valid);

		assertTrue(store.retireIfSoleUser("alice", "copy-1", payload -> { }));
		assertFalse(Files.exists(sidecar));
		assertFalse(Files.exists(marker));
	}

	@Test
	void closingWaitsOutAProgramThatBrieflyHoldsTheFilesOpen() throws Exception {
		for (boolean holdSidecar : new boolean[] {true, false}) {
			Path project = Files.createTempFile("mpo-collaboration", ".mpo");
			CollaborationMetadataStore store = new CollaborationMetadataStore(project.toFile());
			store.mutate(metadata -> metadata.getLocks().clear());
			Path sidecar = store.getSidecarFile().toPath();
			Path marker = CollaborationMetadataStore.buildLockFile(store.getSidecarFile()).toPath();
			FileInputStream scanner = new FileInputStream((holdSidecar ? sidecar : marker).toFile());
			Thread finishes = new Thread(() -> {
				try {
					// Fixed sleep kept: the test needs the scanner handle to stay open for a real time span.
					Thread.sleep(500L);
					scanner.close();
				} catch (InterruptedException | IOException stopped) {
					throw new IllegalStateException(stopped);
				}
			});

			try {
				finishes.start();
				assertTrue(store.retireIfSoleUser("alice", "copy-1", payload -> { }), holdSidecar ? "sidecar held" : "marker held");
				assertFalse(Files.exists(sidecar));
				assertFalse(Files.exists(marker));
			} finally {
				finishes.join();
				scanner.close();
			}
		}
	}

	@Test
	void cleanupRemovesArtifactsOnlyWhenAllLeasesAreExpired() throws Exception {
		Path project = Files.createTempFile("mpo-collaboration", ".mpo");
		CollaborationMetadataStore store = new CollaborationMetadataStore(project.toFile());
		store.mutate(metadata -> {
			CollaborationMetadataStore.LockRecord lock = new CollaborationMetadataStore.LockRecord();
			lock.setOwnerKey("editor-1");
			lock.setLeaseUntil(System.currentTimeMillis() + 60_000L);
			metadata.getLocks().put("task-1", lock);
		});
		assertFalse(store.removeArtifactsIfUnowned(), "an active lease must block cleanup");
		assertTrue(Files.isRegularFile(store.getSidecarFile().toPath()));

		store.mutate(metadata -> metadata.getLocks().get("task-1")
				.setLeaseUntil(System.currentTimeMillis() - 1L));
		assertTrue(store.removeArtifactsIfUnowned(), "expired leases permit explicit cleanup");
		assertFalse(Files.exists(store.getSidecarFile().toPath()));
		assertFalse(Files.exists(CollaborationMetadataStore
				.buildLockFile(store.getSidecarFile()).toPath()));
	}

	@Test
	void cleanupNeverDeletesMalformedPartialSidecar() throws Exception {
		Path project = Files.createTempFile("mpo-collaboration", ".mpo");
		CollaborationMetadataStore store = new CollaborationMetadataStore(project.toFile());
		Path sidecar = store.getSidecarFile().toPath();
		byte[] partial = "{\"schemaVersion\":".getBytes(StandardCharsets.UTF_8);
		Files.write(sidecar, partial);
		assertFalse(store.removeArtifactsIfUnowned());
		assertArrayEquals(partial, Files.readAllBytes(sidecar));
	}

	@Test
	void jvmLockRegistryReclaimsEntriesAfterSuccessfulTransaction() throws Exception {
		Path project = Files.createTempFile("mpo-collaboration", ".mpo");
		CollaborationMetadataStore store = new CollaborationMetadataStore(project.toFile());
		store.mutate(metadata -> metadata.setProjectFingerprint("released"));
		assertEquals(0, CollaborationMetadataStore.jvmLockRegistrySizeForTests());
	}

	@Test
	void jvmLockRegistryStaysBoundedAcrossManyCanonicalPaths() throws Exception {
		Path root = Files.createTempDirectory("mpo-lock-registry-many-paths-");
		try {
			int maximumObserved = 0;
			for (int index = 0; index < 512; index++) {
				Path project = root.resolve("tenant-" + index).resolve("nested").resolve("plan.mpo");
				Files.createDirectories(project.getParent());
				CollaborationMetadataStore store = new CollaborationMetadataStore(project.toFile());
				String fingerprint = "path-" + index;
				store.mutate(metadata -> metadata.setProjectFingerprint(fingerprint));
				maximumObserved = Math.max(maximumObserved, CollaborationMetadataStore.jvmLockRegistrySizeForTests());
			}
			assertEquals(0, CollaborationMetadataStore.jvmLockRegistrySizeForTests(),
					"completed transactions must release every path entry");
			assertTrue(maximumObserved <= 1,
					"sequential canonical paths must not accumulate JVM lock entries");
		} finally {
			try (java.util.stream.Stream<Path> paths = Files.walk(root)) {
				paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
					try { Files.deleteIfExists(path); } catch (IOException ignored) { }
				});
			}
		}
	}

	@Test
	void jvmLockRegistryReclaimsEntriesWhenCallbackFails() throws Exception {
		Path project = Files.createTempFile("mpo-collaboration", ".mpo");
		CollaborationMetadataStore store = new CollaborationMetadataStore(project.toFile());
		RuntimeException failure = assertThrows(RuntimeException.class,
				() -> store.withLockedMetadata(new CollaborationMetadataStore.MetadataCallback<Void>() {
					@Override public Void execute(CollaborationMetadataStore.Metadata metadata) {
						throw new IllegalStateException("injected callback failure");
					}
				}));
		assertTrue(failure.getCause() instanceof IllegalStateException);
		assertEquals(0, CollaborationMetadataStore.jvmLockRegistrySizeForTests());
	}

	@Test
	void failedTemporaryWriteLeavesExistingSidecarByteForByteUnchanged() throws Exception {
		Path project = Files.createTempFile("mpo-collaboration", ".mpo");
		CollaborationMetadataStore store = new CollaborationMetadataStore(project.toFile());
		store.mutate(metadata -> metadata.setProjectFingerprint("before"));
		Path sidecar = store.getSidecarFile().toPath();
		byte[] original = Files.readAllBytes(sidecar);

		CollaborationMetadataStore failingStore = new CollaborationMetadataStore(project.toFile()) {
			@Override
			protected void writeTempFile(Path temporary, byte[] bytes) throws IOException {
				Files.write(temporary, new byte[] {'{'});
				throw new IOException("injected write failure");
			}
		};
		assertThrows(RuntimeException.class,
				() -> failingStore.mutate(metadata -> metadata.setProjectFingerprint("after")));
		assertArrayEquals(original, Files.readAllBytes(sidecar));
	}

	@Test
	void concurrentStoresPreserveBothUpdates() throws Exception {
		Path project = Files.createTempFile("mpo-collaboration", ".mpo");
		CollaborationMetadataStore first = new CollaborationMetadataStore(project.toFile());
		CollaborationMetadataStore second = new CollaborationMetadataStore(project.toFile());
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Void> firstUpdate = executor.submit(mutateUser(first, "first"));
			Future<Void> secondUpdate = executor.submit(mutateUser(second, "second"));
			firstUpdate.get();
			secondUpdate.get();
		} finally {
			executor.shutdownNow();
		}

		CollaborationMetadataStore.Metadata metadata = first.load();
		assertEquals("first", metadata.getUsers().get("first").getUserKey());
		assertEquals("second", metadata.getUsers().get("second").getUserKey());
		assertEquals(0, CollaborationMetadataStore.jvmLockRegistrySizeForTests());
	}

	@Test
	void concurrentLegacyMigrationAndUpdatesUseCanonicalLock() throws Exception {
		Path project = Files.createTempFile("mpo-collaboration-legacy-concurrent", ".mpo");
		Path legacy = legacySidecar(project);
		Files.writeString(legacy,
				"{\"users\":{\"legacy\":{\"userKey\":\"legacy\"}}}", StandardCharsets.UTF_8);
		CollaborationMetadataStore first = new CollaborationMetadataStore(project.toFile());
		CollaborationMetadataStore second = new CollaborationMetadataStore(project.toFile());
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Void> firstUpdate = executor.submit(mutateUser(first, "first"));
			Future<Void> secondUpdate = executor.submit(mutateUser(second, "second"));
			firstUpdate.get();
			secondUpdate.get();
		} finally {
			executor.shutdownNow();
		}

		CollaborationMetadataStore.Metadata metadata = first.load();
		assertTrue(Files.exists(first.getSidecarFile().toPath()));
		assertTrue(Files.exists(legacy), "migration preserves the legacy source");
		assertEquals("legacy", metadata.getUsers().get("legacy").getUserKey());
		assertEquals("first", metadata.getUsers().get("first").getUserKey());
		assertEquals("second", metadata.getUsers().get("second").getUserKey());
	}

	private static Callable<Void> mutateUser(CollaborationMetadataStore store, String userKey) {
		return () -> {
			store.mutate(metadata -> {
				CollaborationMetadataStore.UserRecord user = new CollaborationMetadataStore.UserRecord();
				user.setUserKey(userKey);
				metadata.getUsers().put(userKey, user);
			});
			return null;
		};
	}

	private static Path legacySidecar(Path project) {
		String name = project.getFileName().toString();
		int dot = name.lastIndexOf('.');
		return project.resolveSibling(name.substring(0, dot) + ".projectlibre-sync.json");
	}
	@Test
	void savedMetadataKeepsTheEstablishedBytes() throws Exception {
		Path project = Files.createTempFile("mpo-collaboration-bytes", ".mpo");
		CollaborationMetadataStore store = new CollaborationMetadataStore(project.toFile());
		store.mutate(metadata -> {
			metadata.setProjectFingerprint("test.mpo");
			metadata.setProjectFileName("test.mpo");
			metadata.setProjectFileLastModified(1234567890L);
			metadata.setProjectFileLength(1000L);
		});

		assertEquals("{\"schemaVersion\":1,\"projectFingerprint\":\"test.mpo\",\"projectFileName\":\"test.mpo\",\"projectFileLastModified\":1234567890,\"projectFileLength\":1000,\"users\":{},\"locks\":{},\"perUserWorkspace\":{}}",
				Files.readString(store.getSidecarFile().toPath(), StandardCharsets.UTF_8));
	}
}
