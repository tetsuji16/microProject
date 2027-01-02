/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.job.JobQueue;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.calendar.BaseCalendarChoicesFixture;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.NodeFactory;
import com.microproject.session.LocalSession;
import com.microproject.session.SessionFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiDispatcher;

/** Issue #4115: reading, merging and recovering one MPO never moves what another open document owns. */
class MpoAdmissionIsolationTest {
	@RegisterExtension final BaseCalendarChoicesFixture choices = new BaseCalendarChoicesFixture();
	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	@TempDir Path dir;
	private Path owner;
	private Path shared;

	@BeforeEach void files() throws Exception {
		// Written by documents that are never opened.
		owner = mpo(OpenDocumentProbe.ownerXml(), "owner.mpo");
		shared = mpo(OpenDocumentProbe.foreignXml("0"), "shared.mpo");
	}

	@Test void malformedSidecarIsRefusedWithoutPublishing() throws Exception {
		Path bad = malformed(shared);
		byte[] original = Files.readAllBytes(bad);
		try (var a = OpenDocumentProbe.open(owner, new MpoFileImporter())) {
			var reader = new MpoFileImporter();
			reader.setFileName(bad.toString());
			assertThrows(IOException.class, reader::importFile);
			assertNull(reader.getProject());
			a.assertUntouched();
			assertArrayEquals(original, Files.readAllBytes(bad));

			reader.setFileName(shared.toString());
			reader.importFile();
			Project c = reader.getProject();
			a.assertUntouched(c);
			assertTrue(a.factory.addProject(c, false, false));
			assertSame(OpenDocumentProbe.foreignResource(c), ResourcePool.findResource(OpenDocumentProbe.FOREIGN_RESOURCE));
			assertNotNull(CalendarService.findBaseCalendar(OpenDocumentProbe.FOREIGN_CALENDAR));
			a.assertUnchanged();
		}
	}

	@Test void openCommandRefusesAMalformedFileAndOpensTheNextOne() throws Exception {
		Path bad = malformed(shared);
		var session = SessionFactory.getInstance().getLocalSession();
		var previous = session.getJobQueue();
		session.setJobQueue(new JobQueue("mpo-admission", false));
		try (var a = OpenDocumentProbe.open(owner, new MpoFileImporter())) {
			assertNull(a.openCommand(LocalSession.MPO_PROJECT_IMPORTER, bad));
			a.assertUntouched();
			Project c = a.openCommand(LocalSession.MPO_PROJECT_IMPORTER, shared);
			assertNotNull(c);
			assertSame(OpenDocumentProbe.foreignResource(c), ResourcePool.findResource(OpenDocumentProbe.FOREIGN_RESOURCE));
			a.assertUnchanged();
		} finally {
			session.setJobQueue(previous);
		}
	}

	@Test void rejectedPoolOwnerMpoLeavesOriginalFilesAndEarlierHistoryIntact() throws Exception {
		try (var a = OpenDocumentProbe.open(owner, new MpoFileImporter())) {
			var reader = new MpoFileImporter();
			reader.setFileName(shared.toString());
			reader.importFile();
			Project candidate = reader.getProject();
			candidate.setFileName(shared.toString());
			var previousResource = a.project.getResourcePool().getResourceList().getFirst();
			var resource = candidate.getResourcePool().getResourceList().getFirst();
			assertEquals(previousResource.getUniqueId(), resource.getUniqueId());
			a.project.setSharedResourcePoolFile(shared.toString());
			a.project.setSharedResourcePoolProjectId(candidate.getUniqueId());
			a.project.setResourcePoolTakesPrecedence(true);
			a.project.markSaved();
			var dirty = a.project.captureDirtyState();
			long revision = a.project.getMutationState().revision();
			var previousPool = a.project.getResourcePool();
			var assignment = OpenDocumentProbe.task(a.project).findAssignment(previousResource);
			assertNotNull(assignment);
			long work = assignment.getWork(null);
			var oldHistory = a.project.getUndoController().getUndoPresentationName();
			byte[] originalOwner = Files.readAllBytes(owner);
			byte[] originalCandidate = Files.readAllBytes(shared);
			var hook = com.microproject.model.resource.SharedResourcePoolService.class
				.getDeclaredMethod("failAfterFirstRewireForTest", Runnable.class);
			hook.setAccessible(true);
			var injected = new IllegalStateException("rewire");
			hook.invoke(null, (Runnable) () -> { throw injected; });
			try {
				assertSame(injected, assertThrows(IllegalStateException.class,
					() -> a.factory.addProject(candidate, false, false)));
			} finally { hook.invoke(null, (Object) null); }
			assertSame(previousPool, a.project.getResourcePool());
			assertSame(previousResource, assignment.getResource());
			assertEquals(work, assignment.getWork(null));
			assertEquals(dirty, a.project.captureDirtyState());
			assertEquals(revision, a.project.getMutationState().revision());
			assertEquals(oldHistory, a.project.getUndoController().getUndoPresentationName());
			assertArrayEquals(originalOwner, Files.readAllBytes(owner));
			assertArrayEquals(originalCandidate, Files.readAllBytes(shared));
			assertTrue(a.factory.addProject(candidate, false, false));
			assertSame(candidate.getResourcePool(), a.project.getResourcePool());
			assertArrayEquals(originalOwner, Files.readAllBytes(owner));
			assertArrayEquals(originalCandidate, Files.readAllBytes(shared));
		}
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({"true,1", "false,1", "true,2", "false,2"})
	void failureAcrossTwoActualMposRestoresAllThreeFilesAndCalendarOwners(boolean poolWins, int failOn) throws Exception {
		Path secondFile = mpo(OpenDocumentProbe.ownerXml().replace("<Name>Owner</Name>", "<Name>Second peer</Name>")
			.replace(OpenDocumentProbe.RESOURCE, "Second engineer")
			.replace(OpenDocumentProbe.CALENDAR, "Second calendar"), "second.mpo");
		try (var a = OpenDocumentProbe.open(owner, new MpoFileImporter())) {
			var secondReader = new MpoFileImporter();
			secondReader.setFileName(secondFile.toString());
			secondReader.importFile();
			Project second = secondReader.getProject();
			second.setFileName(secondFile.toString());
			assertTrue(a.factory.addProject(second, false, false));
			var candidateReader = new MpoFileImporter();
			candidateReader.setFileName(shared.toString());
			candidateReader.importFile();
			Project candidate = candidateReader.getProject();
			candidate.setFileName(shared.toString());
			var candidatePool = candidate.getResourcePool();
			var candidateResource = candidatePool.getResourceList().getFirst();
			var peers = java.util.List.of(a.project, second);
			for (Project peer : peers) {
				assertEquals(candidateResource.getUniqueId(), peer.getResourcePool().getResourceList().getFirst().getUniqueId());
				peer.setSharedResourcePoolFile(shared.toString());
				peer.setSharedResourcePoolProjectId(candidate.getUniqueId());
				peer.setResourcePoolTakesPrecedence(poolWins);
				peer.markSaved();
				peer.getUndoController().addEdit(new javax.swing.undo.AbstractUndoableEdit() {
					@Override public String getPresentationName() { return "prior " + peer.getName(); }
				});
			}
			var projects = java.util.List.of(a.project, second, candidate);
			var pools = projects.stream().map(Project::getResourcePool).toList();
			var resources = pools.stream().map(pool -> pool.getResourceList().getFirst()).toList();
			var tasks = projects.stream().map(OpenDocumentProbe::task).toList();
			var assignments = java.util.stream.IntStream.range(0, projects.size())
				.mapToObj(i -> tasks.get(i).findAssignment(resources.get(i))).toList();
			var work = assignments.stream().map(assignment -> assignment.getWork(null)).toList();
			assertEquals(24L * 60 * 60 * 1000, work.stream().mapToLong(Long::longValue).sum(),
				"three actual imported bookings total 24 hours");
			var taskCalendars = tasks.stream().map(NormalTask::getTaskCalendar).toList();
			var resourceCalendars = resources.stream().map(resource -> resource.getWorkCalendar()).toList();
			var baseCalendars = java.util.List.copyOf(CalendarService.getInstance().getBaseCalendars());
			var derivedCalendars = java.util.List.copyOf(CalendarService.getInstance().getDerivedCalendars());
			var calendarUsers = new java.util.IdentityHashMap<com.microproject.model.calendar.WorkingCalendar,
				java.util.Set<com.microproject.model.calendar.HasCalendar>>();
			for (var calendar : baseCalendars) {
				var users = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<com.microproject.model.calendar.HasCalendar, Boolean>());
				users.addAll(calendar.getObjectsUsing());
				calendarUsers.put(calendar, users);
			}
			var dirty = projects.stream().map(Project::captureDirtyState).toList();
			var revisions = projects.stream().map(project -> project.getMutationState().revision()).toList();
			var poolRevisions = pools.stream().map(ResourcePool::getCoordinationRevision).toList();
			var history = projects.stream().map(project -> project.getUndoController().getUndoPresentationName()).toList();
			var offers = java.util.List.copyOf(com.microproject.model.resource.ResourcePoolFactory.getInstance().getResourcePools());
			var files = java.util.List.of(owner, secondFile, shared);
			var bytes = new java.util.ArrayList<byte[]>();
			for (Path file : files) bytes.add(Files.readAllBytes(file));
			var creates = new java.util.concurrent.atomic.AtomicInteger();
			a.factory.getPortfolio().getObjectEventManager().addListener(event -> {
				if (event.isCreate() && event.getObject() == candidate) creates.incrementAndGet();
			});
			var hook = com.microproject.model.resource.SharedResourcePoolService.class
				.getDeclaredMethod("failAfterFirstRewireForTest", Runnable.class);
			hook.setAccessible(true);
			var count = new java.util.concurrent.atomic.AtomicInteger();
			var failure = new IllegalStateException("rewire " + failOn);
			hook.invoke(null, new Runnable() {
				@Override public void run() {
					if (count.incrementAndGet() == failOn) throw failure;
					try { hook.invoke(null, this); } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
				}
			});
			try {
				assertSame(failure, assertThrows(IllegalStateException.class, () -> a.factory.addProject(candidate, false, false)));
			} finally { hook.invoke(null, (Object) null); }
			assertEquals(failOn, count.get());
			assertEquals(0, creates.get());
			var live = new java.util.ArrayList<Project>();
			a.factory.getPortfolio().forProjects(live::add);
			assertEquals(2, live.size());
			for (Project peer : peers) assertTrue(live.stream().anyMatch(project -> project == peer));
			assertEquals(offers, com.microproject.model.resource.ResourcePoolFactory.getInstance().getResourcePools());
			assertEquals(baseCalendars, CalendarService.getInstance().getBaseCalendars());
			assertEquals(derivedCalendars, CalendarService.getInstance().getDerivedCalendars());
			calendarUsers.forEach((calendar, users) -> {
				var actual = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<com.microproject.model.calendar.HasCalendar, Boolean>());
				actual.addAll(calendar.getObjectsUsing());
				assertEquals(users, actual, calendar.getName());
			});
			for (int i = 0; i < projects.size(); i++) {
				Project project = projects.get(i);
				assertSame(pools.get(i), project.getResourcePool());
				assertSame(resources.get(i), assignments.get(i).getResource());
				assertSame(assignments.get(i), tasks.get(i).findAssignment(resources.get(i)));
				assertEquals(work.get(i).longValue(), assignments.get(i).getWork(null));
				assertSame(taskCalendars.get(i), tasks.get(i).getTaskCalendar());
				assertSame(resourceCalendars.get(i), resources.get(i).getWorkCalendar());
				assertEquals(dirty.get(i), project.captureDirtyState());
				assertEquals(revisions.get(i).longValue(), project.getMutationState().revision());
				assertEquals(poolRevisions.get(i).longValue(), pools.get(i).getCoordinationRevision());
				assertEquals(history.get(i), project.getUndoController().getUndoPresentationName());
				assertArrayEquals(bytes.get(i), Files.readAllBytes(files.get(i)));
			}
			assertTrue(a.factory.addProject(candidate, false, false));
			assertEquals(1, creates.get());
			for (Project project : projects) {
				assertSame(candidatePool, project.getResourcePool());
				assertEquals(1, candidatePool.getProjects().stream().filter(member -> member == project).count());
			}
			assertEquals(3, candidatePool.getProjects().size());
			for (int i = 0; i < projects.size(); i++) {
				assertEquals(work.get(i).longValue(), assignments.get(i).getWork(null));
				assertArrayEquals(bytes.get(i), Files.readAllBytes(files.get(i)));
			}
		}
	}

	/** The child files of a refused master are already extracted when its schedules are read. */
	@Test void refusedMasterReleasesItsExtractedChildren() throws Exception {
		Project master = open(shared);
		var link = new DefaultSubProj(master, 9501L);
		link.setName("Child");
		link.setSubprojectFile(owner.toString());
		master.connectTask(link);
		master.addToDefaultOutline(null, NodeFactory.getInstance().createNode(link));
		Path file = dir.resolve("master.mpo");
		save(master, file);
		int extractions = MpoExtractionOwnershipRegistry.size();
		MpoFileImporter.setExtractionWorkspaceRoot(dir.resolve("extracted"));
		try (var a = OpenDocumentProbe.open(owner, new MpoFileImporter())) {
			Project valid = open(file);
			assertEquals(extractions + 1, MpoExtractionOwnershipRegistry.size());
			assertTrue(MpoExtractionOwnershipRegistry.close(valid));
			valid.dispose();
			var reader = new MpoFileImporter();
			reader.setFileName(malformed(file).toString());
			assertThrows(IOException.class, reader::importFile);
			assertEquals(extractions, MpoExtractionOwnershipRegistry.size());
			a.assertUntouched();
		} finally {
			MpoFileImporter.setExtractionWorkspaceRoot(null);
		}
	}

	/** Valid up to the schedule sidecar, which is read after the embedded project was converted. */
	private Path malformed(Path source) throws IOException {
		var entries = entries(source);
		String schedules = new String(entries.get(MpoFileImporter.TASK_SCHEDULES_ENTRY), StandardCharsets.UTF_8);
		return replaceEntry(entries, MpoFileImporter.TASK_SCHEDULES_ENTRY,
			schedules.replaceFirst("\"constraintType\":\\d+", "\"constraintType\":" + Integer.MAX_VALUE), "bad.mpo");
	}

	@Test void concurrentMergeKeepsTheOtherDocument() throws Exception {
		Project local = open(shared);
		Project peer = open(shared);
		OpenDocumentProbe.task(peer).setNotes("peer note");
		save(peer, shared);
		try (var a = OpenDocumentProbe.open(owner, new MpoFileImporter())) {
			local.setName("Renamed locally");
			local.setDirty(true);
			int[] checks = { 0 };
			var writer = new ObservedWriter(() -> { a.assertUntouched(local); checks[0]++; });
			writer.setProject(local);
			writer.setFileName(shared.toString());
			writer.exportFile();
			a.assertUntouched(local);
			assertEquals(3, checks[0], "staged, replaced and acknowledged");
			var result = open(shared);
			assertEquals("peer note", OpenDocumentProbe.task(result).getNotes());
			assertEquals("peer note", OpenDocumentProbe.task(local).getNotes());
			a.assertUntouched(local);
		}
	}

	/** The desktop replays the operations of a peer on the event thread, not on the one that saves. */
	@Test void mergeReplayOnTheEventThreadPublishesNoCandidate() throws Exception {
		Project seed = open(shared);
		var extra = (NormalTask) seed.createLocalTaskNode(null).getImpl();
		extra.setName("Extra");
		extra.setUniqueId(77L);
		save(seed, shared);
		Project local = open(shared);
		Project peer = open(shared);
		var resource = peer.getResourcePool().newResourceInstance();
		resource.setName("Peer engineer");
		peer.getResourcePool().setResourceUniqueId(resource, 55L);
		AssignmentService.getInstance().newAssignment((NormalTask) peer.findByUniqueId(77L), resource, 1D, 0L, null, false);
		save(peer, shared);
		UiDispatch.setDispatcher(new UiDispatcher() {
			@Override public void invokeLater(Runnable task) { SwingUtilities.invokeLater(task); }
			@Override public boolean isDispatchThread() { return SwingUtilities.isEventDispatchThread(); }
			@Override public void invokeAndWait(Runnable task)
					throws InterruptedException, java.lang.reflect.InvocationTargetException {
				SwingUtilities.invokeAndWait(task);
			}
		});
		try (var a = OpenDocumentProbe.open(owner, new MpoFileImporter())) {
			local.setName("Renamed locally");
			local.setDirty(true);
			int[] checks = { 0 };
			var writer = new MpoFileImporter() {
				@Override protected void moveTemporary(Path temporary, Path target) throws IOException {
					try { a.assertUntouched(local); } catch (Exception failure) { throw new AssertionError(failure); }
					checks[0]++;
					super.moveTemporary(temporary, target);
				}
			};
			writer.setProject(local);
			writer.setFileName(shared.toString());
			writer.exportFile();
			assertEquals(1, checks[0]);
			a.assertUnchanged();
			var merged = ResourcePool.findResourceByName("Peer engineer", local.getResourcePool());
			assertNotNull(merged);
			assertTrue(CalendarService.getInstance().getDerivedCalendars().contains(merged.getWorkCalendar()),
				"the live document keeps its registration");
		} finally {
			UiDispatch.setDispatcher(null);
		}
	}

	@Test void conflictRecoveryCopyKeepsTheOtherDocument() throws Exception {
		Project local = open(shared);
		Project peer = open(shared);
		OpenDocumentProbe.task(peer).setNotes("peer note");
		save(peer, shared);
		byte[] original = Files.readAllBytes(shared);
		try (var a = OpenDocumentProbe.open(owner, new MpoFileImporter())) {
			OpenDocumentProbe.task(local).setNotes("local note");
			int[] checks = { 0 };
			var writer = new ObservedWriter(() -> { a.assertUntouched(local); checks[0]++; });
			writer.setProject(local);
			writer.setFileName(shared.toString());
			var conflict = assertThrows(MpoConflictRecoveryException.class, writer::exportFile);
			a.assertUntouched(local);
			assertEquals(1, checks[0], "the recovery copy is staged");
			assertArrayEquals(original, Files.readAllBytes(shared));
			assertEquals("local note", OpenDocumentProbe.task(open(conflict.recoveryCopy())).getNotes());
			a.assertUntouched(local);
		}
	}

	private interface Check { void run() throws Exception; }

	/** Looks at the open document while the file is staged, replaced and acknowledged. */
	private static final class ObservedWriter extends MpoFileImporter {
		private final Check check;
		ObservedWriter(Check check) { this.check = check; }
		private void observe() {
			try { check.run(); } catch (Exception failure) { throw new AssertionError(failure); }
		}
		@Override protected File createTemporaryFile(File target) throws IOException {
			observe();
			return super.createTemporaryFile(target);
		}
		@Override protected void moveTemporary(Path temporary, Path target) throws IOException {
			super.moveTemporary(temporary, target);
			observe();
		}
		@Override protected void applyMergedOperationsOnEdt(Project project,
				java.util.List<com.microproject.collaboration.OperationLog.Operation> operations,
				java.util.Set<String> applied) throws IOException {
			super.applyMergedOperationsOnEdt(project, operations, applied);
			if (project == this.project) observe();
		}
	}

	private Path mpo(String xml, String name) throws Exception {
		var importer = new MicrosoftImporter();
		importer.setFileName(name + ".xml");
		Project project = importer.loadProject(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
		project.setLocal(true);
		Path file = dir.resolve(name);
		save(project, file);
		return file;
	}

	private Project open(Path file) throws Exception {
		var reader = new MpoFileImporter();
		reader.setFileName(file.toString());
		reader.importFile();
		return opened.open(reader.getProject());
	}

	private static void save(Project project, Path file) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
		assertTrue(writer.markSavedAfterConfirmation(project));
	}

	private static Map<String, byte[]> entries(Path file) throws IOException {
		var entries = new LinkedHashMap<String, byte[]>();
		try (var zip = new ZipInputStream(Files.newInputStream(file))) {
			for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry())
				entries.put(entry.getName(), zip.readAllBytes());
		}
		return entries;
	}

	private Path replaceEntry(Map<String, byte[]> entries, String name, String value, String file) throws IOException {
		byte[] previous = entries.put(name, value.getBytes(StandardCharsets.UTF_8));
		assertNotNull(previous);
		assertTrue(!java.util.Arrays.equals(previous, entries.get(name)));
		String manifest = new String(entries.get(MpoFileImporter.MANIFEST_ENTRY), StandardCharsets.UTF_8);
		String updated = manifest.replace(MpoFileImporter.sha256(previous), MpoFileImporter.sha256(entries.get(name)));
		assertTrue(!manifest.equals(updated));
		entries.put(MpoFileImporter.MANIFEST_ENTRY, updated.getBytes(StandardCharsets.UTF_8));
		var bytes = new ByteArrayOutputStream();
		try (var zip = new ZipOutputStream(bytes)) {
			MpoFileImporter.writeMimetypeEntry(zip);
			for (var entry : entries.entrySet())
				if (!MpoFileImporter.MIMETYPE_ENTRY.equals(entry.getKey()))
					MpoFileImporter.writeEntry(zip, entry.getKey(), entry.getValue());
		}
		return Files.write(dir.resolve(file), bytes.toByteArray());
	}
}
