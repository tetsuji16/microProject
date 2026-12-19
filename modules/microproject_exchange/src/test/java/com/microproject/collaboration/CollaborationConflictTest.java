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

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;
import org.mpxj.ProjectFile;
import org.mpxj.Task;
import org.mpxj.writer.ProjectWriter;
import com.microproject.exchange.ProjectWriterFactory;

import com.microproject.association.Association;
import com.microproject.association.AssociationList;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationDefaults;
import com.microproject.exchange.LocalFileImporter;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType.Kind;
import com.microproject.exchange.MpoConflictRecoveryException;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.exchange.MpoConflictRecoveryException;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourcePoolFactory;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.TaskSnapshot;
import com.microproject.port.PortRegistry;
import com.microproject.port.ProjectArtifactLifecyclePort;
import com.microproject.job.JobQueue;
import com.microproject.session.LoadOptions;
import com.microproject.session.LocalSession;
import com.microproject.util.OpenProjectFileIdentity;
import com.microproject.util.temporary.TemporaryRoot;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.workspace.WorkspaceSetting;

class CollaborationConflictTest {
	@TempDir
	Path tempDir;
	private Project previousLastDeserialized;
	private List<ResourcePool> previousRegisteredResourcePools;
	private ResourcePool previousGlobalResourcePool;

	@BeforeEach
	void captureGlobalProjectState() {
		previousLastDeserialized = Project.lastDeserialized;
		previousRegisteredResourcePools = new ArrayList<>(ResourcePoolFactory.getInstance().getResourcePools());
		previousGlobalResourcePool = readGlobalResourcePool();
	}

	@AfterEach
	void restoreGlobalProjectState() {
		Project.lastDeserialized = previousLastDeserialized;
		List<ResourcePool> registeredPools = ResourcePoolFactory.getInstance().getResourcePools();
		registeredPools.clear();
		registeredPools.addAll(previousRegisteredResourcePools);
		writeGlobalResourcePool(previousGlobalResourcePool);
	}

	@Test
	void ownHeartbeatDoesNotTriggerExternalWarning() throws Exception {
		File projectFile = createTempFile("collaboration", ".xlsx");
		AtomicInteger notices = new AtomicInteger();
		CollaborationSession session = new CollaborationSession(null, projectFile.getAbsolutePath(), "alice");
		session.setExternalChangeNoticeHandler(message -> notices.incrementAndGet());
		long now = System.currentTimeMillis();

		session.pollAt(now);
		session.pollAt(now + 6000L);

		assertFalse(session.requiresSaveConfirmation());
		assertEquals(0, notices.get());
	}

	@Test
	void otherUserMetadataChangeTriggersExternalWarning() throws Exception {
		File projectFile = createTempFile("collaboration", ".xlsx");
		AtomicInteger notices = new AtomicInteger();
		CollaborationSession session = new CollaborationSession(null, projectFile.getAbsolutePath(), "alice");
		session.setExternalChangeNoticeHandler(message -> notices.incrementAndGet());
		long now = System.currentTimeMillis();
		session.pollAt(now);

		CollaborationMetadataStore store = new CollaborationMetadataStore(projectFile);
		store.mutate(metadata -> {
			CollaborationMetadataStore.UserRecord other = new CollaborationMetadataStore.UserRecord();
			other.setUserKey("bob");
			other.setDisplayName("bob");
			other.setClientInstanceId("other-client");
			other.setLastSeenAt(System.currentTimeMillis());
			metadata.getUsers().put("bob", other);
		});

		session.pollAt(now + 1L);

		assertTrue(session.requiresSaveConfirmation());
		assertEquals(1, notices.get());
	}

	@Test
	void sameUserStaleLockDoesNotTriggerExternalWarning() throws Exception {
		File projectFile = createTempFile("collaboration", ".xlsx");

		CollaborationMetadataStore store = new CollaborationMetadataStore(projectFile);
		store.mutate(metadata -> {
			CollaborationMetadataStore.LockRecord lock = new CollaborationMetadataStore.LockRecord();
			lock.setTaskId(1L);
			lock.setOwnerKey("alice#old-client");
			lock.setUserKey("alice");
			lock.setDisplayName("alice");
			lock.setClientInstanceId("old-client");
			lock.setUpdatedAt(System.currentTimeMillis() - 60000L);
			lock.setLeaseUntil(System.currentTimeMillis() - 45000L);
			metadata.getLocks().put("1", lock);
		});

		CollaborationSession session = new CollaborationSession(null, projectFile.getAbsolutePath(), "alice");
		AtomicInteger notices = new AtomicInteger();
		session.setExternalChangeNoticeHandler(message -> notices.incrementAndGet());
		session.pollAt(System.currentTimeMillis());

		assertFalse(session.requiresSaveConfirmation());
		assertEquals(0, notices.get());
	}

	@Test
	void projectFileChangeWithoutMetadataChangeDoesNotWarnImmediately() throws Exception {
		File projectFile = createTempFile("collaboration", ".xlsx");

		CollaborationSession session = new CollaborationSession(null, projectFile.getAbsolutePath(), "alice");
		AtomicInteger notices = new AtomicInteger();
		session.setExternalChangeNoticeHandler(message -> notices.incrementAndGet());
		long now = System.currentTimeMillis();
		session.pollAt(now);
		assertTrue(projectFile.setLastModified(System.currentTimeMillis() + 2000L));
		session.pollAt(now + 1L);

		assertTrue(session.requiresSaveConfirmation());
		assertEquals(0, notices.get());
	}

	@Test
	void projectFileChangeRequestsReloadWhenProjectIsClean() throws Exception {
		File projectFile = createWorkbook("Baseline Task", "Unchanged Task");
		Project project = newProject();
		project.setGroupDirty(false);
		assertNotNull(project);
		assertFalse(project.needsSaving());

		AtomicInteger reloads = new AtomicInteger();
		CollaborationSession session = new CollaborationSession(project, projectFile.getAbsolutePath(), "alice");
		session.setExternalReloadHandler(new CollaborationSession.ExternalProjectReloadHandler() {
			public void reload(com.microproject.model.task.Project changedProject) {
				reloads.incrementAndGet();
			}
		});
		long now = System.currentTimeMillis();
		session.pollAt(now);

		assertTrue(projectFile.setLastModified(System.currentTimeMillis() + 2000L));
		session.pollAt(now + 1L);
		assertEquals(0, reloads.get());
		session.pollAt(now + 1L + 1500L);

		assertEquals(1, reloads.get());
		assertFalse(session.requiresSaveConfirmation());
	}

	@Test
	void projectFileChangeRequestsReloadWhenOnlyLocalLockExists() throws Exception {
		File projectFile = createWorkbook("Baseline Task", "Unchanged Task");
		Project project = new ProjectMergeService().loadExternalProject(projectFile.getAbsolutePath());
		project.setGroupDirty(false);

		AtomicInteger reloads = new AtomicInteger();
		CollaborationSession session = new CollaborationSession(project, projectFile.getAbsolutePath(), "alice");
		session.setExternalReloadHandler(new CollaborationSession.ExternalProjectReloadHandler() {
			public void reload(com.microproject.model.task.Project changedProject) {
				reloads.incrementAndGet();
			}
		});
		long now = System.currentTimeMillis();
		session.pollAt(now);
		com.microproject.model.task.Task localTask =
			(com.microproject.model.task.Task) project.getTasks().get(0);
		assertTrue(session.tryAcquireTaskLock(localTask));
		assertTrue(session.getLocalLocks().contains(Long.valueOf(localTask.getUniqueId())));

		assertTrue(projectFile.setLastModified(System.currentTimeMillis() + 2000L));
		session.pollAt(now + 1L);
		assertEquals(0, reloads.get());
		session.pollAt(now + 1L + 1500L);

		assertEquals(1, reloads.get());
		assertFalse(session.requiresSaveConfirmation());
	}

	@Test
	void projectFileChangeReloadsEvenWhenProjectIsLocallyDirty() throws Exception {
		File projectFile = createWorkbook("Baseline Task", "Unchanged Task");
		Project project = newProject();
		project.setGroupDirty(true);

		AtomicInteger reloads = new AtomicInteger();
		CollaborationSession session = new CollaborationSession(project, projectFile.getAbsolutePath(), "alice");
		session.setExternalReloadHandler(new CollaborationSession.ExternalProjectReloadHandler() {
			public void reload(com.microproject.model.task.Project changedProject) {
				reloads.incrementAndGet();
			}
		});
		long now = System.currentTimeMillis();
		session.pollAt(now);

		assertTrue(projectFile.setLastModified(System.currentTimeMillis() + 2000L));
		session.pollAt(now + 1L);
		session.pollAt(now + 1L + 1500L);

		assertEquals(1, reloads.get());
		assertFalse(session.requiresSaveConfirmation());
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
	void boundRefreshRetiresOnlyDetachedImportAndPreservesLateOwnerEdit(boolean rejectAtCommit) throws Exception {
		ProjectMergeService merge = new ProjectMergeService();
		File seed = createWorkbook("Original", "Unaffected");
		File file = tempDir.resolve("owned.mpo").toFile();
		saveNativeMpo(merge.loadExternalProject(seed.getAbsolutePath()), file);
		Project target = merge.loadExternalProject(file.getAbsolutePath());
		Project external = merge.loadExternalProject(file.getAbsolutePath());
		external.getTaskOutlineIterator().next().setName("Legitimate incoming revision");
		saveNativeMpo(external, file);
		target.markSaved();
		assertFalse(target.needsSaving());
		var identity = OpenProjectFileIdentity.capture(file.getAbsolutePath());
		assertNotNull(identity);
		var closed = new AtomicInteger();
		var sidecarChecks = new AtomicInteger();

		Field field = PortRegistry.class.getDeclaredField("artifactLifecycles");
		field.setAccessible(true);
		@SuppressWarnings("unchecked")
		var providers = (Map<String, ProjectArtifactLifecyclePort>) field.get(LocalSession.getPortRegistry());
		var real = providers.get(LocalSession.MPO_PROJECT_IMPORTER);
		providers.put(LocalSession.MPO_PROJECT_IMPORTER, new ProjectArtifactLifecyclePort() {
			@Override public String formatKey() { return real.formatKey(); }
			@Override public void setWorkspaceRoot(Path root) { real.setWorkspaceRoot(root); }
			@Override public void closeAll() { fail("refresh must not close global extraction ownership"); }
			@Override public void close(Project project) {
				assertNotSame(target, project);
				assertFalse(target.getMutationState().isHeldByCurrentThread());
				closed.incrementAndGet();
				real.close(project);
			}
		});
		try {
			var result = merge.refreshOpenedMpo(target, file.getAbsolutePath(), Set.of(), identity,
				() -> {
					assertFalse(target.getMutationState().isHeldByCurrentThread(), "path checks cannot run under the model coordinator");
					sidecarChecks.incrementAndGet();
					return true;
				},
				() -> {
					if (rejectAtCommit && target.getMutationState().isHeldByCurrentThread()) {
						target.setGroupDirty(true);
						return false;
					}
					return true;
				});
			assertEquals(2, sidecarChecks.get(), "the chosen path is verified before and after the file read only");
			assertEquals(1, closed.get(), "the detached MPO import ownership was retired");
			assertEquals(rejectAtCommit, result.hasLoadFailure());
			assertEquals(rejectAtCommit, target.needsSaving());
			assertEquals(rejectAtCommit ? "Original" : "Legitimate incoming revision",
				target.getTaskOutlineIterator().next().getName());
		} finally {
			providers.put(LocalSession.MPO_PROJECT_IMPORTER, real);
		}
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(ints = {0, 1, 2})
	void boundMpoNotesRefreshDoesNotRoundUnchangedWorkingLagEvenOnRollback(int failAfter) throws Exception {
		var bridge = new ProjectMergeService() {
			@Override void afterExternalTaskUpdateApplied(int applied) {
				if (applied == failAfter) throw new IllegalStateException("injected refresh rollback");
			}
		};
		File file = createMpoWithWorkingLag();
		Project target = openMpoThroughLocalSession(file);
		Project publisher = bridge.loadExternalProject(file.getAbsolutePath());
		var localFirst = namedTask(target, "Predecessor");
		var localSecond = namedTask(target, "Successor");
		var scheduleBefore = RefreshSchedule.of(localSecond);
		var old = firstPredecessor(localSecond);
		String firstNotes = localFirst.getNotes();
		String secondNotes = localSecond.getNotes();
		assertEquals(8_100_000L, old.getLag(), "baseline v1 itself preserves this 135-minute value");
		assertEquals(Kind.SS, old.getDependencyKind());
		assertFalse(old.isCrossProject(), "compare endpoint IDs locally, never against the path ID");
		assertSame(localFirst, old.getPredecessor());

		namedTask(publisher, "Predecessor").setNotes("Other user updated the first task's note");
		namedTask(publisher, "Successor").setNotes("Other user updated the successor's note");
		saveNativeMpo(publisher, file);
		var incomingOnDisk = bridge.loadExternalProject(file.getAbsolutePath());
		var incomingTask = namedTask(incomingOnDisk, "Successor");
		assertEquals("Other user updated the successor's note", incomingTask.getNotes());
		assertFalse(firstPredecessor(incomingTask).isCrossProject());
		assertEquals(8_100_000L, firstPredecessor(incomingTask).getLag(), "publisher never changed the link");
		assertEquals(localSecond.getUniqueIdPredecessors(), incomingTask.getUniqueIdPredecessors());

		// Independently run the old refresh text-setter on a detached control. This
		// lag is exactly representable in v1 but not in the three-digit day display.
		incomingTask.setUniqueIdPredecessors(incomingTask.getUniqueIdPredecessors());
		assertEquals(8_092_800L, Duration.millis(firstPredecessor(incomingTask).getLag()));

		OpenProjectFileIdentity identity = OpenProjectFileIdentity.capture(file.getAbsolutePath());
		assertNotNull(identity);
		assertEquals(identity, target.getOpenedFileIdentity());
		assertTrue(target.isMaster(), "LocalSession marks a top-level MPO master even without any linked projects");
		assertEquals(target.getDocumentId(), publisher.getDocumentId());
		assertNotEquals(target.getUniqueId(), publisher.getUniqueId(), "desktop owns a path-derived runtime project ID");
		target.markSaved();
		assertFalse(target.needsSaving());
		target.getUndoController().discardAllEdits();
		long revision = target.getMutationState().revision();
		var publications = new AtomicInteger();
		target.addScheduleListener(event -> publications.incrementAndGet());
		long dayStart = java.time.Instant.parse("2026-10-19T08:00:00Z").toEpochMilli();
		long boundary = old.calcForwardDependencyBoundary(dayStart, dayStart, true);
		byte[] bytesBefore = Files.readAllBytes(file.toPath());
		var modifiedBefore = Files.getLastModifiedTime(file.toPath());

		java.util.function.BooleanSupplier stillOwns = () -> identity.equals(target.getOpenedFileIdentity());
		if (failAfter == 0) {
			var result = bridge.refreshOpenedMpo(target, file.getAbsolutePath(), Set.of(),
				identity, () -> true, stillOwns);
			assertFalse(result.hasLoadFailure());
			assertEquals(2, result.getUpdatedTaskCount());
			assertEquals("Other user updated the first task's note", localFirst.getNotes());
			assertEquals("Other user updated the successor's note", localSecond.getNotes());
			assertEquals(revision + 1L, target.getMutationState().revision());
			assertTrue(publications.get() > 0);
		} else {
			var failure = assertThrows(IllegalStateException.class, () ->
				bridge.refreshOpenedMpo(target, file.getAbsolutePath(), Set.of(), identity, () -> true, stillOwns));
			assertEquals("injected refresh rollback", failure.getMessage());
			assertEquals(firstNotes, localFirst.getNotes());
			assertEquals(secondNotes, localSecond.getNotes());
			assertEquals(revision, target.getMutationState().revision());
			assertEquals(0, publications.get());
		}
		assertEquals(scheduleBefore, RefreshSchedule.of(localSecond));
		assertSame(old, firstPredecessor(localSecond));
		assertSame(old, localFirst.getSuccessorList().findRight(localSecond));
		assertEquals(8_100_000L, old.getLag());
		assertEquals(boundary, old.calcForwardDependencyBoundary(dayStart, dayStart, true));
		assertFalse(target.needsSaving());
		assertFalse(target.getUndoController().canUndo());
		assertArrayEquals(bytesBefore, Files.readAllBytes(file.toPath()));
		assertEquals(modifiedBefore, Files.getLastModifiedTime(file.toPath()));
	}

	@Test
	void boundMpoRefreshStillAcceptsADeliberateDependencyChange() throws Exception {
		var bridge = new ProjectMergeService();
		File file = createMpoWithWorkingLag();
		Project target = openMpoThroughLocalSession(file);
		Project publisher = bridge.loadExternalProject(file.getAbsolutePath());
		var localSecond = namedTask(target, "Successor");
		var remoteSecond = namedTask(publisher, "Successor");
		DependencyService.getInstance().setFields(firstPredecessor(remoteSecond), 7_200_000L, Kind.FF, this);
		saveNativeMpo(publisher, file);
		var identity = OpenProjectFileIdentity.capture(file.getAbsolutePath());
		assertNotNull(identity);
		assertEquals(identity, target.getOpenedFileIdentity());
		assertNotEquals(target.getUniqueId(), publisher.getUniqueId());
		target.markSaved();

		var result = bridge.refreshOpenedMpo(target, file.getAbsolutePath(), Set.of(),
			identity, () -> true, () -> identity.equals(target.getOpenedFileIdentity()));

		assertFalse(result.hasLoadFailure());
		assertTrue(result.getUpdatedTaskCount() > 0);
		var changed = firstPredecessor(localSecond);
		assertSame(namedTask(target, "Predecessor"), changed.getPredecessor());
		assertEquals(Kind.FF, changed.getDependencyKind());
		assertEquals(7_200_000L, Duration.millis(changed.getLag()));
	}

	@Test
	void equalDisplayButDifferentNativeLagDoesNotTakeTheUnchangedBypass() throws Exception {
		var bridge = new ProjectMergeService();
		File file = createMpoWithWorkingLag();
		Project target = openMpoThroughLocalSession(file);
		Project publisher = bridge.loadExternalProject(file.getAbsolutePath());
		var localSecond = namedTask(target, "Successor");
		var remoteSecond = namedTask(publisher, "Successor");
		assertEquals(8_100_000L, firstPredecessor(localSecond).getLag());
		DependencyService.getInstance().setFields(firstPredecessor(remoteSecond), 8_094_000L, Kind.SS, this);
		remoteSecond.setNotes("A separate change stages this row");
		saveNativeMpo(publisher, file);
		var onDisk = namedTask(bridge.loadExternalProject(file.getAbsolutePath()), "Successor");
		assertEquals(8_094_000L, firstPredecessor(onDisk).getLag(), "different but also exactly representable in v1");
		assertEquals(localSecond.getUniqueIdPredecessors(), onDisk.getUniqueIdPredecessors(),
			"both exact values share one day-display bucket");
		var identity = OpenProjectFileIdentity.capture(file.getAbsolutePath());
		assertNotNull(identity);

		var result = bridge.refreshOpenedMpo(target, file.getAbsolutePath(), Set.of(),
			identity, () -> true, () -> identity.equals(target.getOpenedFileIdentity()));

		assertFalse(result.hasLoadFailure());
		assertEquals("A separate change stages this row", localSecond.getNotes());
		// This control only rules out a false unchanged bypass. It does not require
		// the existing rounded setter to preserve the incoming encoded value.
		onDisk.setUniqueIdPredecessors(onDisk.getUniqueIdPredecessors());
		assertNotEquals(8_100_000L, Duration.millis(firstPredecessor(onDisk).getLag()));
		assertEquals(firstPredecessor(onDisk).getLag(), firstPredecessor(localSecond).getLag());
	}

	@Test
	void refreshIndexesFanOutOnceAndRejectsDuplicateOutgoingEndpoints() {
		var scans = new AtomicInteger();
		var fanOut = new AssociationList() {
			@Override public java.util.Iterator<Association> iterator() {
				scans.incrementAndGet();
				return super.iterator();
			}
			@Override public Association findRight(Object right) {
				throw new AssertionError("per-successor linear lookup");
			}
		};
		var source = new NormalTask() {
			@Override public AssociationList getSuccessorList() { return fanOut; }
		};
		List<com.microproject.model.task.Task> tasks = new ArrayList<>();
		tasks.add(source);
		for (int i = 0; i < 512; i++) {
			var target = new NormalTask();
			tasks.add(target);
			var edge = Dependency.getInstance(source, target, Kind.SS, 8_100_000L);
			// Direct fixture wiring keeps setup independent of the association add scan.
			fanOut.getList().add(edge);
			target.getPredecessorList().add(edge);
		}
		scans.set(0);
		var index = ProjectMergeService.indexRefreshLinks(tasks);
		assertNotNull(index);
		for (int i = 1; i < tasks.size(); i++)
			assertSame(firstPredecessor(tasks.get(i)), index.get(tasks.get(i)).get(source));
		assertEquals(1, scans.get());

		source.setWbsChildrenNodes(java.util.Collections.nCopies(500, null));
		assertNull(ProjectMergeService.indexRefreshLinks(tasks), "reject excessive per-edge WBS scans");
		source.setWbsChildrenNodes(null);
		var first = tasks.get(1);
		first.setProjectId(1L);
		assertNull(ProjectMergeService.indexRefreshLinks(tasks), "inconsistent endpoint project IDs");
		first.setProjectId(source.getProjectId());
		assertNotNull(ProjectMergeService.indexRefreshLinks(tasks));
		fanOut.getList().add(Dependency.getInstance(source, first, Kind.SS, 8_100_000L));
		assertNull(ProjectMergeService.indexRefreshLinks(tasks), "a second object for one pair is ambiguous");
	}

	@Test
	void mismatchedEndpointProjectIdsDoNotQualifyEvenWithOneOwningProject() throws Exception {
		var bridge = new ProjectMergeService();
		File file = createMpoWithWorkingLag();
		Project target = openMpoThroughLocalSession(file);
		var from = namedTask(target, "Predecessor");
		var local = namedTask(target, "Successor");
		var old = firstPredecessor(local);
		assertSame(from, old.getPredecessor());
		assertSame(target, from.getOwningProject());
		assertSame(target, local.getOwningProject());
		assertFalse(from.isExternal());
		assertFalse(local.isExternal());
		assertFalse(old.isCrossProject());
		assertEquals(8_100_000L, old.getLag());

		Project publisher = bridge.loadExternalProject(file.getAbsolutePath());
		namedTask(publisher, "Successor").setNotes("Still use the legacy setter");
		saveNativeMpo(publisher, file);
		var control = namedTask(bridge.loadExternalProject(file.getAbsolutePath()), "Successor");
		control.setUniqueIdPredecessors(control.getUniqueIdPredecessors());
		long replayed = firstPredecessor(control).getLag();
		assertNotEquals(old.getLag(), replayed);

		// Simulate stale local endpoint metadata without changing owner or UID.
		local.setProjectId(from.getProjectId() == 1L ? 2L : 1L);
		assertTrue(old.isCrossProject());
		assertSame(target, local.getOwningProject());
		assertFalse(local.isExternal());
		var identity = target.getOpenedFileIdentity();
		var result = bridge.refreshOpenedMpo(target, file.getAbsolutePath(), Set.of(),
			identity, () -> true, () -> identity.equals(target.getOpenedFileIdentity()));
		assertFalse(result.hasLoadFailure());
		assertEquals("Still use the legacy setter", local.getNotes());
		assertEquals(replayed, firstPredecessor(local).getLag());
	}

	@Test
	void lostOwnerAtCommitLeavesTheLiveDependencyAndNotesAlone() throws Exception {
		var bridge = new ProjectMergeService();
		File file = createMpoWithWorkingLag();
		Project target = openMpoThroughLocalSession(file);
		var local = namedTask(target, "Successor");
		var old = firstPredecessor(local);
		String notes = local.getNotes();
		Project publisher = bridge.loadExternalProject(file.getAbsolutePath());
		namedTask(publisher, "Successor").setNotes("Must not be applied");
		saveNativeMpo(publisher, file);
		var identity = target.getOpenedFileIdentity();
		var result = bridge.refreshOpenedMpo(target, file.getAbsolutePath(), Set.of(), identity, () -> true,
			() -> !target.getMutationState().isHeldByCurrentThread());
		assertTrue(result.hasLoadFailure());
		assertEquals(0, result.getUpdatedTaskCount());
		assertEquals(notes, local.getNotes());
		assertSame(old, firstPredecessor(local));
		assertEquals(8_100_000L, old.getLag());
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
	void unboundOrDifferentDocumentKeepsTheExistingSetter(boolean bound) throws Exception {
		var bridge = new ProjectMergeService();
		File file = createMpoWithWorkingLag();
		Project target = openMpoThroughLocalSession(file);
		var local = namedTask(target, "Successor");
		Project publisher = bridge.loadExternalProject(file.getAbsolutePath());
		namedTask(publisher, "Successor").setNotes("A separate change stages this row");
		saveNativeMpo(publisher, file);
		if (bound) target.setDocumentId(java.util.UUID.randomUUID().toString());
		var control = namedTask(bridge.loadExternalProject(file.getAbsolutePath()), "Successor");
		control.setUniqueIdPredecessors(control.getUniqueIdPredecessors());
		long replayed = firstPredecessor(control).getLag();
		assertNotEquals(replayed, firstPredecessor(local).getLag());
		var result = bound
			? bridge.refreshOpenedMpo(target, file.getAbsolutePath(), Set.of(), target.getOpenedFileIdentity(),
				() -> true, () -> true)
			: bridge.applyExternalTaskUpdates(target, file.getAbsolutePath(), Set.of());
		assertFalse(result.hasLoadFailure());
		assertEquals("A separate change stages this row", local.getNotes());
		assertEquals(replayed, firstPredecessor(local).getLag());
	}

	private record RefreshSchedule(long start, long end, long duration, long work, boolean milestone, boolean manual) {
		static RefreshSchedule of(com.microproject.model.task.Task task) {
			return new RefreshSchedule(task.getStart(), task.getEnd(), task.getDuration(), ((NormalTask) task).getWork(null),
				task.isMilestone(), task.isManuallyScheduled());
		}
	}

	private File createShortMpo(int minutes, boolean manual, boolean secondRow) throws Exception {
		Project seed = newProject();
		seed.setName("Local");
		seed.setLocal(true);
		seed.setMaster(true);
		seed.setDurationDefaults(DurationDefaults.PRODUCT_DEFAULTS);
		seed.initialize(false, false);
		seed.setStartDate(java.time.Instant.parse("2026-10-19T08:00:00Z").toEpochMilli());
		var first = (NormalTask) seed.createLocalTaskNode(null).getImpl();
		first.setName("Short");
		first.setDuration(minutes * 60_000L);
		if (secondRow) {
			var second = (NormalTask) seed.createLocalTaskNode(null).getImpl();
			second.setName("Rescheduled");
			second.setDuration(3_600_000L);
		}
		seed.recalculate();
		if (manual) first.setManualDates(first.getStart(), first.getEnd());
		File file = tempDir.resolve("short.mpo").toFile();
		saveNativeMpo(seed, file);
		return file;
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({"0,false", "60,false", "210,true"})
	void boundMpoNotesPreserveScheduleAlongsideRealDurationChange(int minutes, boolean manual) throws Exception {
		File file = createShortMpo(minutes, manual, true);
		Project target = openMpoThroughLocalSession(file);
		var shortTask = namedTask(target, "Short");
		var before = RefreshSchedule.of(shortTask);
		assertEquals(minutes * 60_000L, before.duration());
		assertEquals(minutes == 0, before.milestone());
		assertEquals(manual, before.manual());
		Project publisher = openMpoThroughLocalSession(file);
		namedTask(publisher, "Short").setNotes("Note only");
		var changed = (NormalTask) namedTask(publisher, "Rescheduled");
		changed.setNotes("Also changed duration");
		changed.setDuration(28_800_000L);
		publisher.recalculate();
		saveNativeMpo(publisher, file);
		Project disk = openMpoThroughLocalSession(file);
		assertEquals(before, RefreshSchedule.of(namedTask(disk, "Short")));
		var expected = RefreshSchedule.of(namedTask(disk, "Rescheduled"));
		assertEquals(28_800_000L, expected.duration());
		assertNotEquals(expected, RefreshSchedule.of(namedTask(target, "Rescheduled")));

		var id = target.getOpenedFileIdentity();
		var result = new ProjectMergeService().refreshOpenedMpo(target, file.getAbsolutePath(), Set.of(),
			id, () -> true, () -> id.equals(target.getOpenedFileIdentity()));
		assertFalse(result.hasLoadFailure());
		assertEquals(2, result.getUpdatedTaskCount());
		assertEquals("Note only", shortTask.getNotes());
		assertEquals("Also changed duration", namedTask(target, "Rescheduled").getNotes());
		assertEquals(expected, RefreshSchedule.of(namedTask(target, "Rescheduled")));
		assertEquals(before, RefreshSchedule.of(shortTask));
		assertFalse(target.needsSaving());
		target.recalculate();
		assertEquals(expected, RefreshSchedule.of(namedTask(target, "Rescheduled")));
		assertEquals(before, RefreshSchedule.of(shortTask));
		assertFalse(target.needsSaving());
	}

	@Test
	void openedMpoNotesPreserveOneHourThroughWatchedRefresh() throws Exception {
		File file = createShortMpo(60, false, false);
		String path = file.getAbsolutePath();
		Project target = openMpoThroughLocalSession(file);
		Project publisher = openMpoThroughLocalSession(file);
		var task = namedTask(target, "Short");
		var before = RefreshSchedule.of(task);
		assertEquals(3_600_000L, before.duration());
		assertEquals(before.start() + 3_600_000L, before.end());
		assertTrue(task.getPredecessorList().isEmpty());
		var watcher = CollaborationSession.create(target, path, "observer");
		assertNotNull(watcher);
		var id = watcher.getBoundProjectFileIdentity();
		assertEquals(target.getOpenedFileIdentity(), id);
		var refreshed = new java.util.concurrent.CompletableFuture<ProjectMergeService.ApplyResult>();
		watcher.setExternalReloadHandler(new CollaborationSession.ExternalProjectReloadHandler() {
			@Override public void reload(Project source) {
				javax.swing.SwingUtilities.invokeLater(() -> {
					try (var lease = watcher.beginExternalProjectRefresh()) {
						assertSame(target, source);
						var result = new ProjectMergeService().refreshOpenedMpo(source, path, lease.getLockedTaskIds(),
							id, () -> id.equals(OpenProjectFileIdentity.capture(path)),
							() -> watcher.ownsExternalReloadHandler(this) && target.getCollaborationSession() == watcher
								&& id.equals(target.getOpenedFileIdentity()));
						assertFalse(result.hasLoadFailure());
						watcher.afterExternalProjectRefresh(lease);
						refreshed.complete(result);
					} catch (Throwable failure) {
						refreshed.completeExceptionally(failure);
					}
				});
			}
		});
		target.setCollaborationSession(watcher);
		try {
			watcher.start();
			namedTask(publisher, "Short").setNotes("Updated note only");
			saveNativeMpo(publisher, file);
			byte[] bytes = Files.readAllBytes(file.toPath());
			var result = refreshed.get(15, java.util.concurrent.TimeUnit.SECONDS);
			assertEquals(1, result.getUpdatedTaskCount());
			assertEquals("Updated note only", task.getNotes());
			assertEquals(before, RefreshSchedule.of(namedTask(openMpoThroughLocalSession(file), "Short")));
			assertEquals(before, RefreshSchedule.of(task));
			assertFalse(target.needsSaving());
			target.recalculate();
			assertEquals(before, RefreshSchedule.of(task));
			assertFalse(target.needsSaving());
			assertArrayEquals(bytes, Files.readAllBytes(file.toPath()));
		} finally {
			watcher.stop();
			target.setCollaborationSession(null);
		}
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(ints = {120, 0, 480})
	void boundMpoDurationChangeMatchesTheReopenedFile(int minutes) throws Exception {
		File file = createShortMpo(60, false, false);
		Project target = openMpoThroughLocalSession(file);
		var task = namedTask(target, "Short");
		var before = RefreshSchedule.of(task);
		assertEquals(3_600_000L, before.duration());
		Project publisher = openMpoThroughLocalSession(file);
		((NormalTask) namedTask(publisher, "Short")).setDuration(minutes * 60_000L);
		publisher.recalculate();
		saveNativeMpo(publisher, file);
		var expected = RefreshSchedule.of(namedTask(openMpoThroughLocalSession(file), "Short"));
		assertEquals(minutes * 60_000L, expected.duration());
		assertEquals(before.start(), expected.start());
		assertEquals(minutes == 0, expected.milestone());

		var id = target.getOpenedFileIdentity();
		var result = new ProjectMergeService().refreshOpenedMpo(target, file.getAbsolutePath(), Set.of(),
			id, () -> true, () -> id.equals(target.getOpenedFileIdentity()));
		assertFalse(result.hasLoadFailure());
		assertEquals(1, result.getUpdatedTaskCount());
		assertEquals(expected, RefreshSchedule.of(task));
		assertFalse(target.needsSaving());
		target.recalculate();
		assertEquals(expected, RefreshSchedule.of(task));
		assertFalse(target.needsSaving());
	}

	private File createLinkedShortMpo() throws Exception {
		Project seed = newProject();
		seed.setName("Local");
		seed.setLocal(true);
		seed.setMaster(true);
		seed.setDurationDefaults(DurationDefaults.PRODUCT_DEFAULTS);
		seed.initialize(false, false);
		seed.setStartDate(java.time.Instant.parse("2026-10-19T08:00:00Z").toEpochMilli());
		var predecessor = (NormalTask) seed.createLocalTaskNode(null).getImpl();
		predecessor.setName("Predecessor");
		predecessor.setDuration(7_200_000L);
		var successor = (NormalTask) seed.createLocalTaskNode(null).getImpl();
		successor.setName("Successor");
		successor.setDuration(3_600_000L);
		DependencyService.getInstance().newDependency(predecessor, successor, Kind.FS, 0L, this);
		seed.recalculate();
		File file = tempDir.resolve("linked-short.mpo").toFile();
		saveNativeMpo(seed, file);
		return file;
	}

	/** Predecessor duration changes move an FS successor without changing its own duration or work. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(ints = {60, 0, 180, 480})
	void boundMpoPredecessorDurationChangeMovesSuccessorLikeTheReopenedFile(int minutes) throws Exception {
		File file = createLinkedShortMpo();
		Project target = openMpoThroughLocalSession(file);
		var successorBefore = RefreshSchedule.of(namedTask(target, "Successor"));
		assertEquals(3_600_000L, successorBefore.duration());
		assertEquals(RefreshSchedule.of(namedTask(target, "Predecessor")).end(), successorBefore.start());
		Project publisher = openMpoThroughLocalSession(file);
		((NormalTask) namedTask(publisher, "Predecessor")).setDuration(minutes * 60_000L);
		namedTask(publisher, "Successor").setNotes("Successor note");
		publisher.recalculate();
		saveNativeMpo(publisher, file);
		Project disk = openMpoThroughLocalSession(file);
		var expectedPredecessor = RefreshSchedule.of(namedTask(disk, "Predecessor"));
		var expectedSuccessor = RefreshSchedule.of(namedTask(disk, "Successor"));
		assertEquals(minutes * 60_000L, expectedPredecessor.duration());
		assertEquals(3_600_000L, expectedSuccessor.duration());
		assertEquals(3_600_000L, expectedSuccessor.work());
		assertTrue(expectedSuccessor.start() >= expectedPredecessor.end()); // 17:00 FS starts the next working morning

		var id = target.getOpenedFileIdentity();
		var result = new ProjectMergeService().refreshOpenedMpo(target, file.getAbsolutePath(), Set.of(),
			id, () -> true, () -> id.equals(target.getOpenedFileIdentity()));
		assertFalse(result.hasLoadFailure());
		assertEquals("Successor note", namedTask(target, "Successor").getNotes());
		assertEquals(expectedPredecessor, RefreshSchedule.of(namedTask(target, "Predecessor")));
		assertEquals(expectedSuccessor, RefreshSchedule.of(namedTask(target, "Successor")));
		assertFalse(target.needsSaving());
		target.recalculate();
		assertEquals(expectedPredecessor, RefreshSchedule.of(namedTask(target, "Predecessor")));
		assertEquals(expectedSuccessor, RefreshSchedule.of(namedTask(target, "Successor")));

		File resaved = tempDir.resolve("linked-short-resaved.mpo").toFile();
		saveNativeMpo(target, resaved);
		Project reopened = openMpoThroughLocalSession(resaved);
		assertEquals(expectedPredecessor, RefreshSchedule.of(namedTask(reopened, "Predecessor")));
		assertEquals(expectedSuccessor, RefreshSchedule.of(namedTask(reopened, "Successor")));
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(ints = {120, 0, 480})
	void boundMpoDurationChangeSurvivesReceiverResave(int minutes) throws Exception {
		File file = createShortMpo(60, false, false);
		Project target = openMpoThroughLocalSession(file);
		Project publisher = openMpoThroughLocalSession(file);
		((NormalTask) namedTask(publisher, "Short")).setDuration(minutes * 60_000L);
		publisher.recalculate();
		saveNativeMpo(publisher, file);
		var expected = RefreshSchedule.of(namedTask(openMpoThroughLocalSession(file), "Short"));
		var id = target.getOpenedFileIdentity();
		assertFalse(new ProjectMergeService().refreshOpenedMpo(target, file.getAbsolutePath(), Set.of(),
			id, () -> true, () -> id.equals(target.getOpenedFileIdentity())).hasLoadFailure());
		namedTask(target, "Short").setName("Renamed by receiver");
		File resaved = tempDir.resolve("short-resaved.mpo").toFile();
		saveNativeMpo(target, resaved);
		assertEquals(expected, RefreshSchedule.of(namedTask(openMpoThroughLocalSession(resaved), "Renamed by receiver")));
	}

	private static Project openMpoThroughLocalSession(File file) throws Exception {
		LocalSession session = new LocalSession();
		session.setJobQueue(new JobQueue("bound-mpo-ordinary-open", false));
		var options = new LoadOptions();
		var identity = OpenProjectFileIdentity.capture(file.getAbsolutePath());
		assertNotNull(identity);
		options.setFileName(file.getAbsolutePath());
		options.setRequestedFileIdentity(identity);
		options.setId(session.registerProjectFile(file.getAbsolutePath(), identity));
		assertTrue(options.getId() > 0);
		options.setLocal(true);
		options.setExplicitFileChooserOpen(true);
		var load = session.getLoadProjectJob(options);
		var done = new java.util.concurrent.CountDownLatch(1);
		load.addCompletionRunnable(done::countDown);
		session.schedule(load);
		assertTrue(done.await(15, java.util.concurrent.TimeUnit.SECONDS), "local MPO open did not complete");
		assertNull(load.getFailureException());
		Project opened = assertInstanceOf(Project.class, load.getCompletionResult());
		assertEquals(options.getId(), opened.getUniqueId());
		assertEquals(identity, opened.getOpenedFileIdentity());
		return opened;
	}

	private File createMpoWithWorkingLag() throws Exception {
		Project initial = new ProjectMergeService().loadExternalProject(
			createWorkbook("Predecessor", "Successor").getAbsolutePath());
		initial.setUniqueId(3_200_000_000L); // distinct from every 32-bit path-derived descriptor ID
		initial.setDurationDefaults(DurationDefaults.PRODUCT_DEFAULTS);
		DependencyService.getInstance().newDependency(namedTask(initial, "Predecessor"), namedTask(initial, "Successor"),
			Kind.SS, 8_100_000L, this);
		File file = tempDir.resolve("bound-ordinary-working-lag.mpo").toFile();
		saveNativeMpo(initial, file);
		return file;
	}

	private static com.microproject.model.task.Task namedTask(Project project, String name) {
		return project.getTaskList().stream().filter(task -> name.equals(task.getName())).findFirst().orElseThrow();
	}

	private static Dependency firstPredecessor(com.microproject.model.task.Task task) {
		assertEquals(1, task.getPredecessorList().size());
		return (Dependency) task.getPredecessorList().iterator().next();
	}

	@Test
	void xlsxConflictDetectionOnlyFlagsChangedLockedTasks() throws Exception {
		assertConflictDetectionOnlyFlagsChangedLockedTasks("xlsx");
	}

	@Test
	void podConflictDetectionOnlyFlagsChangedLockedTasks() throws Exception {
		assertConflictDetectionOnlyFlagsChangedLockedTasks("pod");
	}

	@Test
	void expiredTaskLeaseProtectsDirtyRefreshAndMpoSaveCreatesRecoveryCopy() throws Exception {
		ProjectMergeService mergeService = new ProjectMergeService();
		File workbook = createWorkbook("Original task", "Unchanged task");
		Project initial = mergeService.loadExternalProject(workbook.getAbsolutePath());
		assertNotNull(initial);
		File sharedMpo = Files.createTempFile(tempDir, "expired-lease-save-conflict", ".mpo").toFile();
		saveNativeMpo(initial, sharedMpo);

		Project aliceProject = mergeService.loadExternalProject(sharedMpo.getAbsolutePath());
		Project bobProject = mergeService.loadExternalProject(sharedMpo.getAbsolutePath());
		assertNotNull(aliceProject);
		assertNotNull(bobProject);
		com.microproject.model.task.Task aliceTask = (com.microproject.model.task.Task) aliceProject.getTasks().get(0);
		com.microproject.model.task.Task bobTask = (com.microproject.model.task.Task) bobProject.getTasks().get(0);
		long taskId = aliceTask.getUniqueId();
		CollaborationSession alice = new CollaborationSession(aliceProject, sharedMpo.getAbsolutePath(), "alice");
		CollaborationSession bob = new CollaborationSession(bobProject, sharedMpo.getAbsolutePath(), "bob");
		Path recoveryCopy = null;
		try {
			alice.start();
			assertTrue(alice.tryAcquireTaskLock(aliceTask));
			aliceTask.setName("Alice unsaved edit");
			assertTrue(aliceProject.needsSaving(), "Alice's change must remain unsaved in the open project");

			bob.start();
			CollaborationMetadataStore metadataStore = new CollaborationMetadataStore(sharedMpo);
			metadataStore.mutate(metadata -> {
				CollaborationMetadataStore.LockRecord lease = metadata.getLocks().get(Long.toString(taskId));
				assertNotNull(lease);
				lease.setLeaseUntil(System.currentTimeMillis() - 1L);
			});
			assertTrue(bob.tryAcquireTaskLock(bobTask), "Bob takes the task after Alice's lease expires");
			bobTask.setName("Bob committed edit");
			saveNativeMpo(bobProject, sharedMpo);
			byte[] bobCommittedArchive = Files.readAllBytes(sharedMpo.toPath());

			try (CollaborationSession.ExternalProjectRefreshLease refresh = alice.beginExternalProjectRefresh()) {
				assertTrue(refresh.getDirtyLostTaskIds().contains(Long.valueOf(taskId)),
						"refresh identifies Alice's locally changed task after confirming the lease expired");
				ProjectMergeService.ApplyResult refreshed = mergeService.applyExternalTaskUpdates(
						aliceProject, sharedMpo.getAbsolutePath(), refresh.getLockedTaskIds());
				assertFalse(refreshed.hasLoadFailure());
				assertTrue(refreshed.getSkippedLockedTaskIds().contains(Long.valueOf(taskId)),
						"the external refresh leaves Alice's unsaved task untouched");
				assertEquals("Alice unsaved edit", aliceTask.getName());
				alice.afterExternalProjectRefresh(refresh);
			}

			MpoFileImporter aliceWriter = new MpoFileImporter();
			aliceWriter.setFileName(sharedMpo.getAbsolutePath());
			aliceWriter.setProject(aliceProject);
			MpoConflictRecoveryException conflict = assertThrows(MpoConflictRecoveryException.class, aliceWriter::exportFile,
					"saving Alice's preserved stale-base edit must report the concurrent same-task change");
			recoveryCopy = conflict.recoveryCopy();
			assertFalse(conflict.conflicts().isEmpty());
			assertArrayEquals(bobCommittedArchive, Files.readAllBytes(sharedMpo.toPath()),
					"the shared MPO remains Bob's committed version instead of being silently overwritten");
			Project sharedAfterConflict = mergeService.loadExternalProject(sharedMpo.getAbsolutePath());
			assertEquals("Bob committed edit", ((com.microproject.model.task.Task) sharedAfterConflict.getTasks().get(0)).getName());
			assertTrue(Files.isRegularFile(recoveryCopy));
			Project recoveredAlice = mergeService.loadExternalProject(recoveryCopy.toString());
			assertEquals("Alice unsaved edit", ((com.microproject.model.task.Task) recoveredAlice.getTasks().get(0)).getName(),
					"the recovery copy contains Alice's protected unsaved value");
		} finally {
			if (recoveryCopy != null) Files.deleteIfExists(recoveryCopy);
			alice.stop();
			bob.stop();
		}
	}

	@Test
	void expiredDirtyTaskSurvivesExternalRefreshAndMpoConflictRecovery() throws Exception {
		File workbook = createWorkbook("Initial locked task", "Initial independent task");
		Project seedProject = new ProjectMergeService().loadExternalProject(workbook.getAbsolutePath());
		assertNotNull(seedProject);
		File shared = Files.createTempFile(tempDir, "lost-lease-mpo-", ".mpo").toFile();
		MpoFileImporter seed = new MpoFileImporter();
		seed.setFileName(shared.getAbsolutePath());
		seed.setProject(seedProject);
		seed.exportFile();

		Project local = new ProjectMergeService().loadExternalProject(shared.getAbsolutePath());
		Project remote = new ProjectMergeService().loadExternalProject(shared.getAbsolutePath());
		assertNotNull(local);
		assertNotNull(remote);
		com.microproject.model.task.Task localLocked = (com.microproject.model.task.Task) local.getTasks().get(0);
		com.microproject.model.task.Task localIndependent = (com.microproject.model.task.Task) local.getTasks().get(1);
		com.microproject.model.task.Task remoteLocked = (com.microproject.model.task.Task) remote.findByUniqueId(localLocked.getUniqueId());
		com.microproject.model.task.Task remoteIndependent = (com.microproject.model.task.Task) remote.findByUniqueId(localIndependent.getUniqueId());
		assertNotNull(remoteLocked);
		assertNotNull(remoteIndependent);

		CollaborationMetadataStore store = new CollaborationMetadataStore(shared);
		CollaborationSession alice = new CollaborationSession(local, shared.getAbsolutePath(), "alice");
		CollaborationSession bob = new CollaborationSession(remote, shared.getAbsolutePath(), "bob");
		Path recoveryCopy = null;
		try {
			alice.start();
			assertTrue(alice.tryAcquireTaskLock(localLocked));
			localLocked.setName("Alice unsaved value");

			remoteLocked.setName("Bob committed value");
			remoteIndependent.setName("Bob independent update");
			MpoFileImporter remoteWriter = new MpoFileImporter();
			remoteWriter.setFileName(shared.getAbsolutePath());
			remoteWriter.setProject(remote);
			remoteWriter.exportFile();

			bob.start();
			store.mutate(metadata -> metadata.getLocks().get(Long.toString(localLocked.getUniqueId()))
				.setLeaseUntil(System.currentTimeMillis() - 1L));
			assertTrue(bob.tryAcquireTaskLock(remoteLocked));

			CollaborationSession.ExternalProjectRefreshLease refresh = alice.beginExternalProjectRefresh();
			try {
				assertTrue(refresh.getDirtyLostTaskIds().contains(localLocked.getUniqueId()));
				ProjectMergeService.ApplyResult result = new ProjectMergeService().applyExternalTaskUpdates(
					local, shared.getAbsolutePath(), refresh.getLockedTaskIds());
				assertFalse(result.hasLoadFailure());
				assertTrue(result.getSkippedLockedTaskIds().contains(localLocked.getUniqueId()));
				assertEquals("Alice unsaved value", localLocked.getName(), "lease loss must not overwrite the unsaved local edit");
				assertEquals("Bob independent update", localIndependent.getName(), "unmodified tasks still receive external updates");
				alice.afterExternalProjectRefresh(refresh);
			} finally {
				refresh.close();
			}

			MpoFileImporter localWriter = new MpoFileImporter();
			localWriter.setFileName(shared.getAbsolutePath());
			localWriter.setProject(local);
			MpoConflictRecoveryException conflict = assertThrows(MpoConflictRecoveryException.class, localWriter::exportFile,
				"the existing MPO journal must report the divergent same-field edits rather than replacing either branch");
			recoveryCopy = conflict.recoveryCopy();
			assertEquals("Alice unsaved value", ((com.microproject.model.task.Task) new ProjectMergeService()
				.loadExternalProject(recoveryCopy.toString()).findByUniqueId(localLocked.getUniqueId())).getName(),
				"the MPO recovery copy must preserve the lease-lost local value");
		} finally {
			alice.stop();
			bob.stop();
			if (recoveryCopy != null) Files.deleteIfExists(recoveryCopy);
		}
	}

	private void assertConflictDetectionOnlyFlagsChangedLockedTasks(String extension) throws Exception {
		File original = createProjectFile(extension, "Baseline Task", "Unchanged Task");
		File changed = createProjectFile(extension, "Renamed Task", "Unchanged Task");

		ProjectMergeService mergeService = new ProjectMergeService();
		com.microproject.model.task.Project baselineProject = mergeService.loadExternalProject(original.getAbsolutePath());
		assertNotNull(baselineProject);
		assertTrue(baselineProject.getTasks().size() >= 2);

		Map<Long, ProjectMergeService.TaskState> lockedTaskStates = new LinkedHashMap<Long, ProjectMergeService.TaskState>();
		com.microproject.model.task.Task first = (com.microproject.model.task.Task) baselineProject.getTasks().get(0);
		com.microproject.model.task.Task second = (com.microproject.model.task.Task) baselineProject.getTasks().get(1);
		assertNotNull(first);
		assertNotNull(second);

		lockedTaskStates.put(Long.valueOf(first.getUniqueId()), ProjectMergeService.TaskState.capture(first));
		ProjectMergeService.ConflictResult changedConflict = mergeService.findTaskConflicts(changed.getAbsolutePath(), lockedTaskStates);
		assertTrue(changedConflict.hasConflicts());
		assertTrue(changedConflict.getChangedTaskIds().contains(Long.valueOf(first.getUniqueId())));

		lockedTaskStates.clear();
		lockedTaskStates.put(Long.valueOf(second.getUniqueId()), ProjectMergeService.TaskState.capture(second));
		ProjectMergeService.ConflictResult unchangedConflict = mergeService.findTaskConflicts(changed.getAbsolutePath(), lockedTaskStates);
		assertFalse(unchangedConflict.hasConflicts());
	}

	@Test
	void xlsxBackgroundRefreshUpdatesOnlyUnlockedExistingTasks() throws Exception {
		assertBackgroundRefreshUpdatesOnlyUnlockedExistingTasks("xlsx");
	}

	@Test
	void podBackgroundRefreshUpdatesOnlyUnlockedExistingTasks() throws Exception {
		assertBackgroundRefreshUpdatesOnlyUnlockedExistingTasks("pod");
	}

	@Test
	void backgroundRefreshPublishesOnlyAfterAllMatchedTasksAreUpdated() throws Exception {
		File original = createProjectFile("xlsx", "Baseline Task", "Unchanged Task");
		File changed = createWorkbookWithDurations("Renamed Task", "Externally Changed Task", 4.0, 5.0);
		ProjectMergeService mergeService = new ProjectMergeService();
		Project target = mergeService.loadExternalProject(original.getAbsolutePath());
		com.microproject.model.task.Task first = (com.microproject.model.task.Task) target.getTasks().get(0);
		com.microproject.model.task.Task second = (com.microproject.model.task.Task) target.getTasks().get(1);
		target.getUndoController().discardAllEdits();
		List<String> undoHistory = List.copyOf(target.getUndoController().getEditNames());
		List<Long> revisions = new java.util.ArrayList<>();
		AtomicBoolean observerSawCompleteState = new AtomicBoolean(true);
		target.addScheduleListener(event -> {
			revisions.add(event.getPublicationRevision());
			observerSawCompleteState.compareAndSet(true,
				"Renamed Task".equals(first.getName()) && "Externally Changed Task".equals(second.getName()));
		});
		long revision = target.getMutationState().revision();

		ProjectMergeService.ApplyResult result = mergeService.applyExternalTaskUpdates(target, changed.getAbsolutePath(), Set.of());

		assertEquals(2, result.getUpdatedTaskCount());
		assertEquals(4L * day(), first.getDuration());
		assertEquals(5L * day(), second.getDuration());
		assertEquals(revision + 1, target.getMutationState().revision());
		assertEquals(undoHistory, target.getUndoController().getEditNames(),
			"a background refresh is one atomic collaboration update, not a user Undo edit");
		assertEquals(List.of(revision + 1), revisions);
		assertTrue(observerSawCompleteState.get(), "Observers must see all matched tasks after the single commit");
	}

	@Test
	void externalRefreshPreservesUnrelatedNestedAndImmediateScheduleEvents() throws Exception {
		ProjectMergeService service = new ProjectMergeService();
		Project target = service.loadExternalProject(createWorkbook("A", "B").getAbsolutePath());
		File changed = createWorkbookWithDurations("A1", "B1", 4.0, 5.0);
		target.setGroupDirty(true);
		long revision = target.getMutationState().revision() + 1;
		List<Long> revisions = new ArrayList<>();
		List<Object> sources = new ArrayList<>();
		Object before = new Object();
		Object after = new Object();
		target.addScheduleListener(event -> {
			revisions.add(event.getPublicationRevision());
			sources.add(event.getSource());
		});
		target.runAtomicModelCommand(mark -> {
			target.fireScheduleChanged(before, com.microproject.schedule.ScheduleEvent.SCHEDULE);
			assertEquals(2, service.applyExternalTaskUpdates(target, changed.getAbsolutePath(), Set.of()).getUpdatedTaskCount());
			target.fireScheduleChanged(after, com.microproject.schedule.ScheduleEvent.SCHEDULE);
			assertTrue(revisions.isEmpty());
			return true;
		}, Boolean.TRUE::equals, updated -> true);
		assertEquals(List.of(before, target, after), sources);
		assertEquals(List.of(revision, revision, revision), revisions);
		assertTrue(target.isGroupDirty());
		target.fireScheduleChanged(before, com.microproject.schedule.ScheduleEvent.SCHEDULE);
		assertEquals(-1L, revisions.getLast());
	}

	@Test
	void externalRefreshPublishesFinalWbsAndSuccessorDatesBeforeAnyObserver() throws Exception {
		Project project = newProject();
		project.setLocal(true);
		project.setMaster(true);
		project.initialize(false, false);
		project.setStartDate(java.time.Instant.parse("2026-10-19T08:00:00Z").toEpochMilli());
		var root = project.createLocalTaskNode(null);
		var summary = (NormalTask) root.getImpl();
		var a = project.createLocalTaskNode(root);
		var b = project.createLocalTaskNode(root);
		var predecessor = (NormalTask) a.getImpl();
		var successor = (NormalTask) b.getImpl();
		predecessor.setDuration(7_200_000L);
		successor.setDuration(3_600_000L);
		DependencyService.getInstance().newDependency(predecessor, successor, Kind.FS, 0L, this);
		project.recalculate();
		long oldStart = successor.getStart();
		long expected = project.getMutationState().revision() + 1;
		List<Integer> states = new ArrayList<>();
		Runnable observe = () -> {
			assertEquals(expected, project.getMutationState().revision());
			assertSame(summary, predecessor.getWbsParentTask());
			assertSame(summary, successor.getWbsParentTask());
			assertSame(predecessor, firstPredecessor(successor).getPredecessor());
			assertTrue(successor.getStart() > oldStart);
			assertTrue(successor.getStart() >= predecessor.getEnd());
			assertEquals(predecessor.getStart(), summary.getStart());
			assertEquals(successor.getEnd(), summary.getEnd());
			states.add(project.getSchedulingAlgorithm().getCalculationStateCount());
		};
		project.addObjectListener(event -> observe.run());
		project.addScheduleListener(event -> observe.run());
		project.runAtomicModelCommand(mark -> {
			var batch = new com.microproject.model.task.TaskDurationBatchService(project,
				com.microproject.model.task.ProjectTaskSnapshot.capture(project));
			var refresh = project.beginExternalTaskRefresh(batch);
			batch.apply(predecessor, 14_400_000L);
			project.getObjectEventManager().fireUpdateEvent(this, predecessor);
			refresh.finish(List.of(a), false);
			assertTrue(states.isEmpty());
			return true;
		}, Boolean.TRUE::equals, updated -> true);
		assertTrue(states.size() >= 2);
		assertEquals(Set.of(project.getSchedulingAlgorithm().getCalculationStateCount()), Set.copyOf(states));
	}

	@Test
	void coordinatedExternalRefreshResolvesRowsOnlyOnTheirOwnProject() throws Exception {
		var service = new ProjectMergeService();
		var left = service.loadExternalProject(createWorkbook("A", "B").getAbsolutePath());
		var right = service.loadExternalProject(createWorkbook("A", "B").getAbsolutePath());
		var changedLeft = createWorkbookWithDurations("L1", "L2", 2, 4);
		var changedRight = createWorkbookWithDurations("R1", "R2", 3, 5);
		assertEquals(left.getTaskList().getFirst().getUniqueId(), right.getTaskList().getFirst().getUniqueId());
		List<Project> publications = new ArrayList<>();
		List<Project> schedules = new ArrayList<>();
		for (Project target : List.of(left, right)) {
			long expected = target.getMutationState().revision() + 1;
			var outline = target.getTaskOutline();
			target.addScheduleListener(event -> {
				assertSame(target, event.getSource());
				assertEquals(expected, event.getPublicationRevision());
				assertFalse(left.getMutationState().isHeldByCurrentThread());
				assertFalse(right.getMutationState().isHeldByCurrentThread());
				schedules.add(target);
			});
			outline.getHierarchy().addHierarchyListener(new com.microproject.node.event.HierarchyListener() {
				@Override public void nodesChanged(com.microproject.node.event.HierarchyEvent event) {
					assertEquals(expected, target.getMutationState().revision());
					assertArrayEquals(new Object[]{outline.search(target.getTaskList().get(0)),
						outline.search(target.getTaskList().get(1))}, event.getNodes());
					publications.add(target);
				}
				@Override public void nodesInserted(com.microproject.node.event.HierarchyEvent event) { }
				@Override public void nodesRemoved(com.microproject.node.event.HierarchyEvent event) { }
				@Override public void structureChanged(com.microproject.node.event.HierarchyEvent event) { }
			});
		}
		com.microproject.transaction.ProjectMutationState.coordinated(() -> {
			assertEquals(2, service.applyExternalTaskUpdates(left, changedLeft.getAbsolutePath(), Set.of()).getUpdatedTaskCount());
			assertEquals(2, service.applyExternalTaskUpdates(right, changedRight.getAbsolutePath(), Set.of()).getUpdatedTaskCount());
			assertTrue(publications.isEmpty());
			assertTrue(schedules.isEmpty());
		});
		assertEquals(List.of(left, right), publications);
		assertEquals(List.of(left, right), schedules);
	}

	@Test
	void newerObserverEditKeepsDirtyStateAndInvalidatesOldRowDelivery() throws Exception {
		var service = new ProjectMergeService();
		var target = service.loadExternalProject(createWorkbook("A", "B").getAbsolutePath());
		File changed = createWorkbookWithDurations("A1", "B1", 2, 4);
		target.setGroupDirty(false);
		AtomicInteger rowUpdates = new AtomicInteger();
		target.getTaskOutline().getHierarchy().addHierarchyListener(new com.microproject.node.event.HierarchyListener() {
			@Override public void nodesChanged(com.microproject.node.event.HierarchyEvent event) { rowUpdates.incrementAndGet(); }
			@Override public void nodesInserted(com.microproject.node.event.HierarchyEvent event) { }
			@Override public void nodesRemoved(com.microproject.node.event.HierarchyEvent event) { }
			@Override public void structureChanged(com.microproject.node.event.HierarchyEvent event) { }
		});
		long expected = target.getMutationState().revision() + 1;
		target.addScheduleListener(event -> {
			if (event.getPublicationRevision() != expected) return;
			assertFalse(target.isGroupDirty());
			target.runAtomicModelCommand(mark -> {
				target.setGroupDirty(true);
				target.fireScheduleChanged(this, com.microproject.schedule.ScheduleEvent.SCHEDULE);
				return true;
			}, Boolean.TRUE::equals, updated -> true);
		});
		service.applyExternalTaskUpdates(target, changed.getAbsolutePath(), Set.of());
		assertEquals(expected + 1, target.getMutationState().revision());
		assertEquals(0, rowUpdates.get());
		assertTrue(target.isGroupDirty());
	}

	@Test
	void externalRefreshMustNotPublishThroughLegacyScheduleBeginAfterEntry() throws Exception {
		var service = new ProjectMergeService();
		File original = createWorkbook("A", "B", 1.0, 1.0, true);
		var target = service.loadExternalProject(original.getAbsolutePath());
		File changed = createWorkbook("A1", "B1", 2.0, 1.0, true);
		var first = target.getTaskList().getFirst();
		long before = target.getMutationState().revision();
		var second = target.getTaskList().get(1);
		target.recalculate();
		assertSame(first, firstPredecessor(second).getPredecessor());
		long oldEnd = first.getEnd();
		long oldSuccessor = second.getStart();
		var control = service.loadExternalProject(original.getAbsolutePath());
		control.recalculate();
		assertFalse(service.applyExternalTaskUpdates(control, changed.getAbsolutePath(), Set.of()).hasLoadFailure());
		long expectedSuccessor = control.getTaskList().get(1).getStart();
		assertTrue(expectedSuccessor > oldSuccessor);
		target.setGroupDirty(false);
		var changedRow = new java.util.concurrent.CountDownLatch(1);
		var transactionOpen = new java.util.concurrent.CountDownLatch(1);
		var endTransaction = new java.util.concurrent.CountDownLatch(1);
		var start = new java.util.concurrent.FutureTask<Void>(() -> {
			assertTrue(changedRow.await(5, java.util.concurrent.TimeUnit.SECONDS));
			int tx = target.fireMultipleTransaction(0, true);
			try {
				transactionOpen.countDown();
				assertTrue(endTransaction.await(5, java.util.concurrent.TimeUnit.SECONDS));
			} finally {
				target.fireMultipleTransaction(tx, false);
			}
			return null;
		});
		var starter = Thread.ofPlatform().daemon().start(start);
		List<String> observed = new ArrayList<>();
		target.addScheduleListener(event -> observed.add(event.getPublicationRevision() + ":" + first.getName()
			+ ":" + first.getEnd() + ":" + second.getStart()));
		try {
			var refresh = new ProjectMergeService() {
				@Override void afterExternalTaskUpdateApplied(int count) {
					if (count != 1) return;
					changedRow.countDown();
					try { assertTrue(transactionOpen.await(5, java.util.concurrent.TimeUnit.SECONDS)); }
					catch (InterruptedException failure) { throw new AssertionError(failure); }
				}
			};
			var result = refresh.applyExternalTaskUpdates(target, changed.getAbsolutePath(), Set.of());
			String evidence = "oldEnd=" + oldEnd + ", liveEnd=" + first.getEnd() + ", revision=" + before
				+ " to " + target.getMutationState().revision() + ", observer=" + observed
				+ ", oldSuccessor=" + oldSuccessor + ", normalCompletedSuccessor=" + expectedSuccessor;
			System.out.println(evidence);
			assertTrue(result.hasLoadFailure(), evidence);
			assertEquals(ProjectMergeService.LoadStatus.TRANSIENT_FAILURE, result.getLoadStatus());
			assertEquals(0, result.getUpdatedTaskCount());
			assertEquals("A", first.getName());
			assertEquals(oldEnd, first.getEnd());
			assertEquals(oldSuccessor, second.getStart());
			assertEquals(before, target.getMutationState().revision());
			assertFalse(target.isGroupDirty());
			assertTrue(observed.isEmpty());
		} finally {
			endTransaction.countDown();
			start.get(5, java.util.concurrent.TimeUnit.SECONDS);
			starter.join();
		}
		observed.clear();
		var retry = service.applyExternalTaskUpdates(target, changed.getAbsolutePath(), Set.of());
		assertFalse(retry.hasLoadFailure());
		assertEquals(2, retry.getUpdatedTaskCount());
		assertTrue(observed.getFirst().startsWith((before + 1) + ":A1:"));
		assertTrue(first.getEnd() > oldEnd);
		assertEquals(expectedSuccessor, second.getStart());
	}

	@Test
	void externalRefreshDefersWithoutPublicationWhileLegacyScheduleBatchIsOpen() throws Exception {
		var service = new ProjectMergeService();
		var target = service.loadExternalProject(createWorkbook("A", "B").getAbsolutePath());
		File changed = createWorkbookWithDurations("A1", "B1", 2, 4);
		target.setGroupDirty(false);
		long before = target.getMutationState().revision();
		List<Long> revisions = new ArrayList<>();
		target.addScheduleListener(event -> revisions.add(event.getPublicationRevision()));
		int legacy = target.fireMultipleTransaction(0, true);
		try {
			var deferred = service.applyExternalTaskUpdates(target, changed.getAbsolutePath(), Set.of());
			assertTrue(deferred.hasLoadFailure());
			assertEquals(ProjectMergeService.LoadStatus.TRANSIENT_FAILURE, deferred.getLoadStatus());
			assertEquals(0, deferred.getUpdatedTaskCount());
			assertEquals("A", target.getTaskList().getFirst().getName());
			assertEquals(before, target.getMutationState().revision());
			assertFalse(target.isGroupDirty());
			assertTrue(revisions.isEmpty());
		} finally {
			target.fireMultipleTransaction(legacy, false);
		}
		revisions.clear();
		var retry = service.applyExternalTaskUpdates(target, changed.getAbsolutePath(), Set.of());
		assertFalse(retry.hasLoadFailure());
		assertEquals(2, retry.getUpdatedTaskCount());
		assertEquals("A1", target.getTaskList().getFirst().getName());
		assertEquals(List.of(before + 1), revisions);
		assertFalse(target.isGroupDirty());
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
	void refreshUsesEntryDirtyAndRollbackStateOnlyAfterItsFinalOwnershipCheck(boolean fail) throws Exception {
		File file = createLinkedShortMpo();
		Project target = openMpoThroughLocalSession(file);
		Project publisher = openMpoThroughLocalSession(file);
		namedTask(publisher, "Predecessor").setNotes("Updated remotely");
		saveNativeMpo(publisher, file);
		var task = namedTask(target, "Successor");
		var source = target.getOpenedFileIdentity();
		target.setGroupDirty(false);
		long revision = target.getMutationState().revision();
		var gateChecks = new AtomicInteger();
		var injected = new IllegalStateException("refresh failed after writing its first row");
		var service = new ProjectMergeService() {
			@Override void afterExternalTaskUpdateApplied(int count) {
				if (fail) throw injected;
			}
		};
		java.util.function.Supplier<ProjectMergeService.ApplyResult> refresh = () -> service.refreshOpenedMpo(
			target, file.getAbsolutePath(), Set.of(task.getUniqueId()), source, () -> true, () -> {
				if (gateChecks.incrementAndGet() == 3) {
					assertTrue(target.getMutationState().hasActiveScopeForCurrentThread());
					task.setNotes("Newer local note");
					target.setGroupDirty(true);
				}
				return true;
			});
		if (fail) {
			assertSame(injected, assertThrows(IllegalStateException.class, refresh::get));
			assertEquals(revision, target.getMutationState().revision());
			assertNotEquals("Updated remotely", namedTask(target, "Predecessor").getNotes());
		} else {
			assertEquals(1, refresh.get().getUpdatedTaskCount());
			assertEquals(revision + 1, target.getMutationState().revision());
			assertEquals("Updated remotely", namedTask(target, "Predecessor").getNotes());
		}
		assertEquals(3, gateChecks.get());
		assertEquals("Newer local note", task.getNotes());
		assertTrue(target.isGroupDirty());
	}

	@Test
	void externalRefreshHierarchyObserverFailureCannotRollBackCommittedTaskFacts() throws Exception {
		File original = createProjectFile("xlsx", "Baseline Task", "Unchanged Task");
		File changed = createWorkbookWithDurations("Renamed Task", "Externally Changed Task", 4.0, 5.0);
		ProjectMergeService mergeService = new ProjectMergeService();
		Project target = mergeService.loadExternalProject(original.getAbsolutePath());
		var first = target.getTaskList().get(0);
		var second = target.getTaskList().get(1);
		var outline = target.getTaskOutline();
		long expectedRevision = target.getMutationState().revision() + 1;
		List<String> undoHistory = List.copyOf(target.getUndoController().getEditNames());
		target.setGroupDirty(false);
		boolean importingBefore = com.microproject.util.Environment.isImporting();
		var injected = new IllegalStateException("post-commit hierarchy observer failure");
		AtomicInteger observed = new AtomicInteger();
		outline.getHierarchy().addHierarchyListener(new com.microproject.node.event.HierarchyListener() {
			@Override public void nodesChanged(com.microproject.node.event.HierarchyEvent event) {
				assertEquals(expectedRevision, target.getMutationState().revision());
				assertFalse(target.isGroupDirty());
				assertEquals(importingBefore, com.microproject.util.Environment.isImporting());
				assertFalse(target.getMutationState().isHeldByCurrentThread());
				assertArrayEquals(new Object[]{outline.search(first), outline.search(second)}, event.getNodes());
				assertEquals("Renamed Task", first.getName());
				assertEquals("Externally Changed Task", second.getName());
				observed.incrementAndGet();
				throw injected;
			}

			@Override public void nodesInserted(com.microproject.node.event.HierarchyEvent event) { }
			@Override public void nodesRemoved(com.microproject.node.event.HierarchyEvent event) { }
			@Override public void structureChanged(com.microproject.node.event.HierarchyEvent event) { }
		});

		assertSame(injected, assertThrows(IllegalStateException.class,
			() -> mergeService.applyExternalTaskUpdates(target, changed.getAbsolutePath(), Set.of())));
		assertEquals(1, observed.get());
		assertEquals(4L * day(), first.getDuration());
		assertEquals(5L * day(), second.getDuration());
		assertEquals(expectedRevision, target.getMutationState().revision());
		assertEquals(undoHistory, target.getUndoController().getEditNames());
		assertFalse(target.getMutationState().isHeldByCurrentThread());
	}



	@Test
	void externalRefreshHierarchyObserverFailureCannotRollBackCommittedTaskFacts() throws Exception {
		File original = createProjectFile("xlsx", "Baseline Task", "Unchanged Task");
		File changed = createWorkbookWithDurations("Renamed Task", "Externally Changed Task", 4.0, 5.0);
		ProjectMergeService mergeService = new ProjectMergeService();
		Project target = mergeService.loadExternalProject(original.getAbsolutePath());
		var first = target.getTaskList().get(0);
		var second = target.getTaskList().get(1);
		var outline = target.getTaskOutline();
		long expectedRevision = target.getMutationState().revision() + 1;
		List<String> undoHistory = List.copyOf(target.getUndoController().getEditNames());
		var injected = new IllegalStateException("post-commit hierarchy observer failure");
		AtomicInteger observed = new AtomicInteger();
		outline.getHierarchy().addHierarchyListener(new com.microproject.node.event.HierarchyListener() {
			@Override public void nodesChanged(com.microproject.node.event.HierarchyEvent event) {
				assertEquals(expectedRevision, target.getMutationState().revision());
				assertArrayEquals(new Object[]{outline.search(first), outline.search(second)}, event.getNodes());
				assertEquals("Renamed Task", first.getName());
				assertEquals("Externally Changed Task", second.getName());
				observed.incrementAndGet();
				throw injected;
			}

			@Override public void nodesInserted(com.microproject.node.event.HierarchyEvent event) { }
			@Override public void nodesRemoved(com.microproject.node.event.HierarchyEvent event) { }
			@Override public void structureChanged(com.microproject.node.event.HierarchyEvent event) { }
		});

		assertSame(injected, assertThrows(IllegalStateException.class,
			() -> mergeService.applyExternalTaskUpdates(target, changed.getAbsolutePath(), Set.of())));
		assertEquals(1, observed.get());
		assertEquals(4L * day(), first.getDuration());
		assertEquals(5L * day(), second.getDuration());
		assertEquals(expectedRevision, target.getMutationState().revision());
		assertEquals(undoHistory, target.getUndoController().getEditNames());
		assertFalse(target.getMutationState().isHeldByCurrentThread());
	}

	@Test
	void backgroundRefreshFailureRestoresTasksAndSuppressesPublication() throws Exception {
		File original = createProjectFile("xlsx", "Baseline Task", "Unchanged Task");
		File changed = createWorkbookWithDurations("Renamed Task", "Externally Changed Task", 4.0, 5.0);
		ProjectMergeService mergeService = new ProjectMergeService() {
			@Override void afterExternalTaskUpdateApplied(int appliedCount) {
				if (appliedCount == 1) throw new IllegalStateException("injected external refresh failure");
			}
		};
		Project target = mergeService.loadExternalProject(original.getAbsolutePath());
		com.microproject.model.task.Task first = (com.microproject.model.task.Task) target.getTasks().get(0);
		com.microproject.model.task.Task second = (com.microproject.model.task.Task) target.getTasks().get(1);
		first.setName("Original first name");
		first.setNotes("Original first notes");
		first.setUniqueIdPredecessors(Long.toString(second.getUniqueId()));
		first.setDuration(first.getDuration() + 86400000L);
		first.setEnd(first.getEnd() + 86400000L);
		first.setPercentComplete(0.4D);
		TaskSnapshot baseline = new TaskSnapshot();
		baseline.setCurrentSchedule((com.microproject.schedule.criticalpath.TaskSchedule) first.getCurrentSchedule().clone());
		first.setSnapshot(Integer.valueOf(0), baseline);
		String predecessor = first.getUniqueIdPredecessors();
		long start = first.getStart();
		long end = first.getEnd();
		long duration = first.getDuration();
		int firstCalculationState = first.getCalculationStateCount();
		int secondCalculationState = second.getCalculationStateCount();
		double percentComplete = first.getPercentComplete();
		long baselineStart = baseline.getCurrentSchedule().getStart();
		long baselineEnd = baseline.getCurrentSchedule().getEnd();
		String secondName = second.getName();
		long secondDuration = second.getDuration();
		long secondStart = second.getStart();
		long secondEnd = second.getEnd();
		first.setDirty(false);
		second.setDirty(false);
		target.setDirty(false);
		target.setGroupDirty(false);
		target.getUndoController().discardAllEdits();
		boolean dirty = target.isDirty();
		boolean groupDirty = target.isGroupDirty();
		boolean canUndo = target.getUndoController().canUndo();
		boolean canRedo = target.getUndoController().canRedo();
		AtomicInteger publications = new AtomicInteger();
		AtomicInteger objectPublications = new AtomicInteger();
		target.addScheduleListener(event -> publications.incrementAndGet());
		target.addObjectListener(event -> objectPublications.incrementAndGet());
		long revision = target.getMutationState().revision();

		assertThrows(IllegalStateException.class,
			() -> mergeService.applyExternalTaskUpdates(target, changed.getAbsolutePath(), Set.of()));

		assertEquals("Original first name", first.getName());
		assertEquals("Original first notes", first.getNotes());
		assertEquals(predecessor, first.getUniqueIdPredecessors());
		assertEquals(start, first.getStart());
		assertEquals(end, first.getEnd());
		assertEquals(duration, first.getDuration());
		assertEquals(firstCalculationState, first.getCalculationStateCount());
		assertEquals(percentComplete, first.getPercentComplete());
		TaskSnapshot restoredBaseline = (TaskSnapshot) first.getSnapshot(Integer.valueOf(0));
		assertEquals(baselineStart, restoredBaseline.getCurrentSchedule().getStart());
		assertEquals(baselineEnd, restoredBaseline.getCurrentSchedule().getEnd());
		assertEquals(secondName, second.getName());
		assertEquals(secondDuration, second.getDuration());
		assertEquals(secondStart, second.getStart());
		assertEquals(secondEnd, second.getEnd());
		assertEquals(secondCalculationState, second.getCalculationStateCount());
		assertFalse(first.isDirty());
		assertFalse(second.isDirty());
		assertEquals(dirty, target.isDirty());
		assertEquals(groupDirty, target.isGroupDirty());
		assertEquals(canUndo, target.getUndoController().canUndo());
		assertEquals(canRedo, target.getUndoController().canRedo());
		assertFalse(canUndo, "The rollback fixture starts without undo history");
		assertEquals(revision, target.getMutationState().revision());
		assertFalse(target.getMutationState().isHeldByCurrentThread());
		assertEquals(0, publications.get());
		assertEquals(0, objectPublications.get());
	}

	@Test
	void podCollaborationMetadataNeverChangesPodBytes() throws Exception {
		File podFile = createPodFile("Baseline Task", "Unchanged Task");
		byte[] before = Files.readAllBytes(podFile.toPath());
		long lastModified = podFile.lastModified();
		File sidecar = CollaborationMetadataStore.buildSidecarFile(podFile);
		if (sidecar.exists()) {
			assertTrue(sidecar.delete());
		}

		CollaborationSession session = new CollaborationSession(null, podFile.getAbsolutePath(), "alice");
		session.pollAt(System.currentTimeMillis());
		Project lockProject = new ProjectMergeService().loadExternalProject(podFile.getAbsolutePath());
		com.microproject.model.task.Task podTask =
			(com.microproject.model.task.Task) lockProject.getTasks().get(0);
		assertTrue(session.tryAcquireTaskLock(podTask));
		try {
			session.saveWorkspace(new TestWorkspaceSetting("gantt"));
			assertTrue(sidecar.exists());
			assertTrue(sidecar.length() > 0L);
		} finally {
			session.stop();
		}

		byte[] after = Files.readAllBytes(podFile.toPath());
		assertTrue(Arrays.equals(before, after),
			"Collaboration must store metadata in the sidecar, not mutate the POD file.");
		assertEquals(lastModified, podFile.lastModified());
	}

	/** Issue #967: closing a project leaves nothing beside it unless someone else still needs it. */
	@Test
	void closingTheLastSessionRemovesItsFilesAndKeepsTheLayoutOnThisComputer() throws Exception {
		String previousRoot = System.getProperty(TemporaryRoot.ROOT_PROPERTY);
		System.setProperty(TemporaryRoot.ROOT_PROPERTY, tempDir.resolve("application-data/temp").toString());
		try {
			File project = createPodFile("First", "Second");
			File sidecar = CollaborationMetadataStore.buildSidecarFile(project);
			File marker = CollaborationMetadataStore.buildLockFile(sidecar);
			File transactionLock = new File(project.getPath() + ".lock");
			assertTrue(transactionLock.createNewFile(), "a marker left by an older release");

			CollaborationSession closing = new CollaborationSession(null, project.getPath(), "alice");
			closing.start();
			closing.saveWorkspace(new TestWorkspaceSetting("gantt"));
			assertTrue(sidecar.exists());
			closing.stop();
			assertFalse(sidecar.exists());
			assertFalse(marker.exists());
			assertFalse(transactionLock.exists());
			closing.saveWorkspace(new TestWorkspaceSetting("late"));
			closing.pollAt(System.currentTimeMillis());
			assertFalse(sidecar.exists(), "a stopped session must not write its files back");
			assertFalse(marker.exists(), "a stopped session must not write its files back");

			CollaborationSession reopened = new CollaborationSession(null, project.getPath(), "alice");
			reopened.start();
			assertEquals("gantt", ((TestWorkspaceSetting) reopened.loadWorkspace()).viewName);

			CollaborationSession secondCopy = new CollaborationSession(null, project.getPath(), "alice");
			secondCopy.start();
			reopened.stop();
			assertTrue(sidecar.exists(), "the same user's other running copy still uses the sidecar");
			secondCopy.stop();
			assertFalse(sidecar.exists());

			CollaborationSession alice = new CollaborationSession(null, project.getPath(), "alice");
			CollaborationSession bob = new CollaborationSession(null, project.getPath(), "bob");
			alice.start();
			bob.start();
			alice.stop();
			CollaborationMetadataStore.Metadata afterAliceStops = new CollaborationMetadataStore(project).load();
			assertTrue(afterAliceStops.getUsers().containsKey("alice"));
			assertTrue(afterAliceStops.getUsers().containsKey("bob"), "the other user's record survives the first close");
			bob.stop();
			assertTrue(sidecar.exists(), "the other user's record must survive either close");
			assertTrue(marker.exists());
			CollaborationMetadataStore.Metadata afterBothStop = new CollaborationMetadataStore(project).load();
			assertTrue(afterBothStop.getUsers().containsKey("alice"));
			assertTrue(afterBothStop.getUsers().containsKey("bob"), "offline user records keep the shared sidecar available");
		} finally {
			if (previousRoot == null) System.clearProperty(TemporaryRoot.ROOT_PROPERTY);
			else System.setProperty(TemporaryRoot.ROOT_PROPERTY, previousRoot);
		}
	}

	@Test
	void podMergeUsesTheSameNativePayloadAsLocalLoad() throws Exception {
		File podFile = createPodFile("Native identity task", "Native second task");

		LocalFileImporter localImporter = new LocalFileImporter();
		localImporter.setFileName(podFile.getAbsolutePath());
		localImporter.importFile();
		Project localProject = localImporter.getProject();
		assertNotNull(localProject);

		Project mergeProject = new ProjectMergeService().loadExternalProject(podFile.getAbsolutePath());
		assertNotNull(mergeProject);
		assertEquals(localProject.getDocumentId(), mergeProject.getDocumentId(),
			"POD merge must use the native document identity");
		assertEquals(localProject.getTasks().size(), mergeProject.getTasks().size());
		for (int i = 0; i < localProject.getTasks().size(); i++) {
			com.microproject.model.task.Task localTask =
				(com.microproject.model.task.Task) localProject.getTasks().get(i);
			com.microproject.model.task.Task mergeTask =
				(com.microproject.model.task.Task) mergeProject.getTasks().get(i);
			assertEquals(localTask.getUniqueId(), mergeTask.getUniqueId());
			assertEquals(localTask.getName(), mergeTask.getName());
		}
	}

	private void assertBackgroundRefreshUpdatesOnlyUnlockedExistingTasks(String extension) throws Exception {
		File original = createProjectFile(extension, "Baseline Task", "Unchanged Task");
		File changed = createProjectFile(extension, "Renamed Task", "Externally Changed Task");

		ProjectMergeService mergeService = new ProjectMergeService();
		com.microproject.model.task.Project target = mergeService.loadExternalProject(original.getAbsolutePath());
		assertNotNull(target);

		com.microproject.model.task.Task first = (com.microproject.model.task.Task) target.getTasks().get(0);
		com.microproject.model.task.Task second = (com.microproject.model.task.Task) target.getTasks().get(1);
		Set<Long> locked = new LinkedHashSet<Long>();
		locked.add(Long.valueOf(first.getUniqueId()));

		ProjectMergeService.ApplyResult result = mergeService.applyExternalTaskUpdates(target, changed.getAbsolutePath(), locked);

		assertEquals("Baseline Task", first.getName());
		assertEquals("Externally Changed Task", second.getName());
		assertEquals(1, result.getUpdatedTaskCount());
		assertTrue(result.getSkippedLockedTaskIds().contains(Long.valueOf(first.getUniqueId())));
	}

	private File createProjectFile(String extension, String firstTaskName, String secondTaskName) throws Exception {
		if ("pod".equals(extension)) {
			return createPodFile(firstTaskName, secondTaskName);
		}
		return createWorkbook(firstTaskName, secondTaskName);
	}

	private static void saveNativeMpo(Project project, File target) throws Exception {
		MpoFileImporter exporter = new MpoFileImporter();
		exporter.setFileName(target.getAbsolutePath());
		exporter.setProject(project);
		exporter.exportFile();
	}

	private File createPodFile(String firstTaskName, String secondTaskName) throws Exception {
		File seed = createWorkbook(firstTaskName, secondTaskName);
		ProjectMergeService mergeService = new ProjectMergeService();
		com.microproject.model.task.Project project = mergeService.loadExternalProject(seed.getAbsolutePath());
		assertNotNull(project);

		File file = Files.createTempFile(tempDir, "collaboration", ".pod").toFile();
		LocalFileImporter exporter = new LocalFileImporter();
		exporter.setFileName(file.getAbsolutePath());
		exporter.setProject(project);
		exporter.exportFile();
		return file;
	}

	private File createWorkbook(String firstTaskName, String secondTaskName) throws Exception {
		return createWorkbook(firstTaskName, secondTaskName, null, null);
	}

	private File createWorkbookWithDurations(String firstTaskName, String secondTaskName,
			double firstDurationDays, double secondDurationDays) throws Exception {
		return createWorkbook(firstTaskName, secondTaskName, Double.valueOf(firstDurationDays),
			Double.valueOf(secondDurationDays));
	}

	private File createWorkbook(String firstTaskName, String secondTaskName,
			Double firstDurationDays, Double secondDurationDays) throws Exception {
		return createWorkbook(firstTaskName, secondTaskName, firstDurationDays, secondDurationDays, false);
	}

	private File createWorkbook(String firstTaskName, String secondTaskName,
			Double firstDurationDays, Double secondDurationDays, boolean link) throws Exception {
		File file = Files.createTempFile(tempDir, "collaboration", ".xlsx").toFile();

		ProjectFile project = new ProjectFile();
		project.addDefaultBaseCalendar();
		// Pin a Monday start: an unpinned project starts "today", so weekday-sensitive schedule assertions
		// (for example end + 1 day) would depend on the calendar day the suite runs.
		java.util.Date monday = java.util.Date.from(java.time.LocalDateTime.of(2026, 10, 19, 8, 0)
			.atZone(java.time.ZoneId.systemDefault()).toInstant());
		project.getProjectProperties().setStartDate(com.microproject.exchange.mpx.converter.MpxDates.toLocalDateTime(monday));
		Task first = project.addTask();
		first.setName(firstTaskName);
		first.setUniqueID(Integer.valueOf(1));
		first.setStart(com.microproject.exchange.mpx.converter.MpxDates.toLocalDateTime(monday));
		first.setNotes("Locked notes");
		if (firstDurationDays != null)
			first.setDuration(org.mpxj.Duration.getInstance(firstDurationDays.doubleValue(), org.mpxj.TimeUnit.DAYS));

		Task second = project.addTask();
		second.setName(secondTaskName);
		second.setUniqueID(Integer.valueOf(2));
		second.setStart(com.microproject.exchange.mpx.converter.MpxDates.toLocalDateTime(monday));
		if (secondDurationDays != null)
			second.setDuration(org.mpxj.Duration.getInstance(secondDurationDays.doubleValue(), org.mpxj.TimeUnit.DAYS));
		if (link) second.addPredecessor(new org.mpxj.Relation.Builder().predecessorTask(first)
			.successorTask(second).type(org.mpxj.RelationType.FINISH_START));

		ProjectWriter writer = ProjectWriterFactory.forFile(file.getAbsolutePath());
		writer.write(project, file);
		return file;
	}

	private File createTempFile(String prefix, String suffix) throws Exception {
		return Files.createTempFile(tempDir, prefix, suffix).toFile();
	}

	private static Project newProject() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		return Project.createProject(ResourcePool.createRourcePool("collaboration-test", undo), undo);
	}

	private static ResourcePool readGlobalResourcePool() {
		return updateGlobalResourcePool(null, false);
	}

	private static void writeGlobalResourcePool(ResourcePool pool) {
		updateGlobalResourcePool(pool, true);
	}

	private static ResourcePool updateGlobalResourcePool(ResourcePool value, boolean write) {
		try {
			Field field = ResourcePool.class.getDeclaredField("globalPool");
			field.setAccessible(true);
			ResourcePool previous = (ResourcePool) field.get(null);
			if (write) field.set(null, value);
			return previous;
		} catch (ReflectiveOperationException exception) {
			throw new AssertionError("Unable to isolate legacy global resource pool state", exception);
		}
	}

	private static final class TestWorkspaceSetting implements WorkspaceSetting {
		private static final long serialVersionUID = 1L;
		private final String viewName;

		private TestWorkspaceSetting(String viewName) {
			this.viewName = viewName;
		}
	}

	private long day() {
		return com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
	}
}
