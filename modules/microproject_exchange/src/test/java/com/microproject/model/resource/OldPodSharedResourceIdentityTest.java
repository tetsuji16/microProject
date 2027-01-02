/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.resource;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.EventQueue;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.microproject.exchange.LocalFileImporter;
import com.microproject.job.JobQueue;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.SharedResourcePoolService.ConflictPolicy;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.session.CreateOptions;
import com.microproject.session.LoadOptions;
import com.microproject.session.LocalSession;
import com.microproject.session.SaveOptions;
import com.microproject.session.SessionFactory;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiDispatcher;

/** The real sequence of #4125 and #4126: open an old POD, File > New, share, save as MPO, close, open again. */
class OldPodSharedResourceIdentityTest {
	private static final long HOUR = 60L * 60L * 1000L;
	private static final String SHARED = "Shared resource";
	private final JobQueue previousQueue = SessionFactory.getInstance().getJobQueue();
	private final List<Project> open = new ArrayList<>();

	@BeforeEach
	void useEventQueueForDesktopOperations() {
		SessionFactory.getInstance().setJobQueue(new JobQueue("old-pod-identity-test", false));
		UiDispatch.setDispatcher(new UiDispatcher() {
			@Override public void invokeLater(Runnable task) { EventQueue.invokeLater(task); }
			@Override public boolean isDispatchThread() { return EventQueue.isDispatchThread(); }
		});
	}

	@AfterEach
	void restoreDesktopServices() throws Exception {
		for (Project project : List.copyOf(open)) close(project);
		SessionFactory.getInstance().setJobQueue(previousQueue);
		UiDispatch.setDispatcher(null);
	}

	@Test
	void reopenedDocumentReplacesItsBookingOnTheSameResource(@TempDir Path folder) throws Exception {
		open(oldPod(folder));
		Path poolFile = folder.resolve("pool.mpo"), sharerFile = folder.resolve("sharer.mpo");
		Project pool = create("pool"), sharer = create("sharer");
		Resource shared = addResource(sharer, SHARED);
		assign(sharer, shared, "Sharer assignment");
		save(pool, poolFile);
		save(sharer, sharerFile);
		share(sharer, pool, ConflictPolicy.POOL_TAKES_PRECEDENCE);
		assign(pool, shared, "Pool assignment");
		save(pool, poolFile);
		save(sharer, sharerFile);
		close(sharer);
		open(sharerFile);

		assertEquals(2, usageRows(pool).size(), "rows of Resource Usage");
		assertEquals(List.of(16L), workOf(pool, SHARED), "hours of each resource");
	}

	@Test
	void bookingOfAnUnsavedDocumentSurvivesAnotherReopening(@TempDir Path folder) throws Exception {
		open(oldPod(folder));
		Path poolFile = folder.resolve("pool.mpo"), sharerFile = folder.resolve("sharer.mpo");
		Project pool = create("pool"), sharer = create("sharer"), unsaved = create("unsaved");
		Resource shared = addResource(pool, SHARED);
		save(pool, poolFile);
		share(sharer, pool, ConflictPolicy.POOL_TAKES_PRECEDENCE);
		share(unsaved, pool, ConflictPolicy.POOL_TAKES_PRECEDENCE);
		assign(sharer, shared, "Sharer assignment");
		assign(unsaved, shared, "Unsaved assignment");
		save(sharer, sharerFile);
		close(unsaved);
		close(sharer);
		open(sharerFile);

		assertEquals(2, usageRows(pool).size());
		assertEquals(List.of(16L), workOf(pool, SHARED));
		assertEquals(List.of("Sharer assignment", "Unsaved assignment"),
			usageRows(pool).stream().map(row -> row.getTask().getName()).sorted().toList());
	}

	@ParameterizedTest
	@EnumSource(ConflictPolicy.class)
	void documentsCreatedAfterAnOldPodKeepTheirSharedResource(ConflictPolicy policy, @TempDir Path folder)
			throws Exception {
		open(oldPod(folder));
		Path poolFile = folder.resolve("pool.mpo"), sharerFile = folder.resolve("sharer.mpo");
		Project pool = create("pool"), sharer = create("sharer");
		// Two people of one name: only their own identity may join them.
		assign(pool, addResource(pool, "Alex"), "Alex of the pool");
		assign(sharer, addResource(sharer, "Alex"), "Alex of the sharer");
		Resource shared = addResource(sharer, SHARED);
		assign(sharer, shared, "Sharer assignment");
		save(pool, poolFile);
		save(sharer, sharerFile);
		share(sharer, pool, policy);
		assign(pool, shared, "Pool assignment");
		save(pool, poolFile);
		save(sharer, sharerFile);
		assertEquals(List.of(8L, 8L), workOf(pool, "Alex"));
		assertEquals(List.of(16L), workOf(pool, SHARED));
		assertEquals(uidsIn(sharerFile), uidsOf(pool), "the file holds the UIDs that the open documents use");

		byte[] poolBytes = Files.readAllBytes(poolFile);
		for (int cycle = 0; cycle < 2; cycle++) {
			byte[] sharerBytes = Files.readAllBytes(sharerFile);
			close(sharer);
			assertEquals(List.of(16L), workOf(pool, SHARED));
			sharer = open(sharerFile);

			assertSame(pool.getResourcePool(), sharer.getResourcePool());
			assertEquals(List.of(16L), workOf(pool, SHARED), "one resource with both bookings");
			assertEquals(List.of(8L, 8L), workOf(pool, "Alex"));
			assertEquals(4, usageRows(pool).size());
			assertEquals(2, rowsOwnedBy(pool, pool));
			assertEquals(2, rowsOwnedBy(pool, sharer));
			for (Assignment row : usageRows(pool))
				assertTrue(row.getResource().getAssignments().contains(row), "the row belongs to its resource");
			assertArrayEquals(sharerBytes, Files.readAllBytes(sharerFile));
			assertArrayEquals(poolBytes, Files.readAllBytes(poolFile));
			save(sharer, sharerFile);
			assertEquals(uidsIn(poolFile), uidsIn(sharerFile), "saving again keeps the identities");
		}

		// The pool can come back to its open sharer as well.
		close(pool);
		pool = open(poolFile);
		assertSame(pool.getResourcePool(), sharer.getResourcePool());
		assertEquals(List.of(16L), workOf(pool, SHARED));
		assertEquals(List.of(8L, 8L), workOf(pool, "Alex"));
		assertEquals(4, usageRows(pool).size());

		// Another path is another document: the booking of the closed one stays, also once the copy shares the pool.
		close(sharer);
		byte[] original = Files.readAllBytes(sharerFile);
		Project copy = open(Files.copy(sharerFile, folder.resolve("copy.mpo")));
		assertEquals(List.of(16L), workOf(pool, SHARED));
		assertEquals(4, usageRows(pool).size());
		share(copy, pool, policy);
		assertEquals(List.of(24L), workOf(pool, SHARED));
		assertEquals(List.of(8L, 16L), workOf(pool, "Alex").stream().sorted().toList());
		assertEquals(6, usageRows(pool).size());
		assertArrayEquals(original, Files.readAllBytes(sharerFile));
	}

	@Test
	void resourceAddedToAnOldPodKeepsItsIdentityAsMpo(@TempDir Path folder) throws Exception {
		Project old = open(oldPod(folder));
		Set<Long> stored = new HashSet<>(uidsOf(old));
		Set<Long> tasks = new HashSet<>(taskUids(old));
		int taskCount = taskUids(old).size();
		for (int i = 0; i < 30; i++) assign(old, addResource(old, i == 29 ? SHARED : "Resource " + i), "Task " + i);
		assertEquals(stored.size() + 30, Set.copyOf(uidsOf(old)).size(), "no UID is used twice");
		tasks.addAll(taskUids(old));
		assertEquals(taskCount + 30, tasks.size(), "no task UID is used twice");

		Project pool = create("pool");
		Path poolFile = folder.resolve("pool.mpo"), oldFile = folder.resolve("old.mpo");
		save(pool, poolFile);
		save(old, oldFile);
		share(old, pool, ConflictPolicy.POOL_TAKES_PRECEDENCE);
		save(pool, poolFile);
		save(old, oldFile);
		assign(pool, resource(pool, SHARED), "Pool assignment");
		close(old);
		open(oldFile);

		assertEquals(1, workOf(pool, SHARED).size(), "one resource");
		assertEquals(2, resource(pool, SHARED).getAssignments().size());
		for (int i = 0; i < 29; i++) assertEquals(1, workOf(pool, "Resource " + i).size(), "one resource " + i);
	}

	/** An earlier version saved a document that was created after an old POD with the negative UIDs of that session. */
	@ParameterizedTest
	@EnumSource(ConflictPolicy.class)
	void negativeResourceUidOfAnOldPodIsReplacedWhenItIsOpened(ConflictPolicy policy, @TempDir Path folder)
			throws Exception {
		Project old = open(podWithNegativeResource(folder.resolve("old.pod")));
		assertEquals(List.of(8L), workOf(old, SHARED));
		assertTrue(resource(old, SHARED).getUniqueId() > 0L);
		Project pool = create("pool");
		Path poolFile = folder.resolve("pool.mpo"), oldFile = folder.resolve("old.mpo");
		save(pool, poolFile);
		save(old, oldFile);
		share(old, pool, policy);
		assign(pool, resource(pool, SHARED), "Pool assignment");
		save(pool, poolFile);
		save(old, oldFile);
		close(old);
		open(oldFile);

		assertEquals(List.of(16L), workOf(pool, SHARED));
		assertEquals(2, usageRows(pool).size());
	}

	/** Such files have no UID that can be compared, so the recovery by an unambiguous name stays. */
	@ParameterizedTest
	@EnumSource(ConflictPolicy.class)
	void oldPodsWithNegativeResourceUidsStillMeetByName(ConflictPolicy policy, @TempDir Path folder) throws Exception {
		Project pool = open(podWithNegativeResource(folder.resolve("pool.pod")));
		Project sharer = open(podWithNegativeResource(folder.resolve("sharer.pod")));
		share(sharer, pool, policy);
		assertEquals(List.of(16L), workOf(pool, SHARED));
	}

	@Test
	void unreadableOldPodLeavesNormalIdentities(@TempDir Path folder) throws Exception {
		byte[] bytes = Files.readAllBytes(oldPod(folder));
		Path broken = folder.resolve("broken.pod");
		Files.write(broken, java.util.Arrays.copyOf(bytes, bytes.length / 3));
		assertThrows(Exception.class, () -> assertNotNull(load(broken)));
		Project created = create("created");
		assertTrue(created.getUniqueId() > 0L);
		assertTrue(addResource(created, "Resource").getUniqueId() > 0L);
	}

	/** A later session counts from the start again and must step over what an opened file already uses. */
	@Test
	void newObjectsDoNotTakeTheIdentitiesOfAnOpenedFile(@TempDir Path folder) throws Exception {
		Path file = folder.resolve("earlier.mpo");
		Project earlier = create("earlier");
		long next = addResource(earlier, "probe").getUniqueId();
		// A dense range, because several internal objects count between two resources or tasks.
		for (int i = 0; i < 10; i++) {
			long uid = next + 300L + i;
			Resource kept = addResource(earlier, "kept " + i);
			kept.setUniqueId(uid);
			assign(earlier, kept, "kept task " + i);
			NormalTask task = (NormalTask) earlier.getTaskList().getLast();
			EventQueue.invokeAndWait(() -> task.setUniqueId(uid));
		}
		save(earlier, file);
		close(earlier);

		Project opened = open(file), created = create("created");
		assertEquals(next + 300L, resource(opened, "kept 0").getUniqueId());
		Set<Long> stored = Set.copyOf(uidsOf(opened));
		for (int i = 0; i < 80; i++) {
			assign(opened, addResource(opened, "Resource " + i), "Task " + i);
			assertFalse(stored.contains(addResource(created, "Resource " + i).getUniqueId()));
		}
		assertTrue(resource(opened, "Resource 79").getUniqueId() > next + 309L, "the counter has passed the file's UIDs");
		assertEquals(uidsOf(opened).size(), Set.copyOf(uidsOf(opened)).size());
		assertEquals(taskUids(opened).size(), Set.copyOf(taskUids(opened)).size());
	}

	private static Path oldPod(Path folder) throws Exception {
		File sample = new File("samples/June_1_sample.pod");
		if (!sample.isFile()) sample = new File("../../samples/June_1_sample.pod");
		return Files.copy(sample.toPath(), folder.resolve("old sample.pod"));
	}

	private Path podWithNegativeResource(Path file) throws Exception {
		Project source = create("source");
		Resource resource = addResource(source, SHARED);
		resource.setUniqueId(-999_999_976L);
		assign(source, resource, "Old assignment");
		LocalFileImporter writer = new LocalFileImporter();
		writer.setFileName(file.toString());
		writer.setProject(source);
		writer.exportFile();
		close(source);
		return file;
	}

	private Project create(String name) throws Exception {
		CreateOptions options = new CreateOptions();
		options.setLocal(true);
		options.setName(name);
		options.setSync(false);
		options.setVerify(false);
		Project project = onEdt(() -> ProjectFactory.getInstance().createProject(options));
		open.add(project);
		return project;
	}

	private static Project load(Path file) throws Exception {
		LocalSession session = SessionFactory.getInstance().getLocalSession();
		LoadOptions options = new LoadOptions();
		options.setFileName(file.toString());
		options.setId(session.registerProjectFile(file.toString()));
		options.setLocal(true);
		options.setSync(true);
		var job = session.getLoadProjectJob(options);
		job.addSync();
		session.schedule(job);
		return (Project) job.waitResult();
	}

	private Project open(Path file) throws Exception {
		Project project = load(file);
		assertNotNull(project);
		assertTrue(onEdt(() -> ProjectFactory.getInstance().addProject(project, false, false)));
		open.add(project);
		return project;
	}

	private void close(Project project) throws Exception {
		open.remove(project);
		CountDownLatch closed = new CountDownLatch(1);
		EventQueue.invokeAndWait(() -> {
			ProjectFactory.getInstance().removeProject(project, false, false, true);
			ProjectFactory.getInstance().runAfterProjectClosed(project.getUniqueId(), closed::countDown);
		});
		assertTrue(closed.await(20, TimeUnit.SECONDS), "project did not finish closing");
	}

	private static void save(Project project, Path file) {
		SaveOptions options = new SaveOptions();
		options.setFileName(file.toString());
		options.setLocal(true);
		options.setSync(true);
		options.setImporter(LocalSession.MPO_PROJECT_IMPORTER); // as the Save command does
		options.setSaveAs(project.getFileName() == null || !project.getFileName().equals(file.toString()));
		ProjectFactory.getInstance().saveProject(project, options);
		assertTrue(Files.isRegularFile(file));
		assertEquals(file.toString(), project.getFileName());
	}

	private static void share(Project sharer, Project pool, ConflictPolicy policy) throws Exception {
		EventQueue.invokeAndWait(() -> SharedResourcePoolService.getInstance().share(sharer, pool, policy));
	}

	private static Resource addResource(Project project, String name) throws Exception {
		return onEdt(() -> {
			Resource resource = project.getResourcePool().createScriptedResource();
			resource.setName(name);
			return resource;
		});
	}

	private static void assign(Project project, Resource resource, String taskName) throws Exception {
		EventQueue.invokeAndWait(() -> {
			NormalTask task = project.createScriptedTask();
			task.setName(taskName);
			AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, project, false).setWork(8L * HOUR, null);
		});
	}

	private static <T> T onEdt(Callable<T> action) throws Exception {
		var task = new java.util.concurrent.FutureTask<>(action);
		EventQueue.invokeAndWait(task);
		return task.get();
	}

	private static Resource resource(Project project, String name) {
		return project.getResourcePool().getResourceList().stream().filter(resource -> name.equals(resource.getName()))
			.findFirst().orElseThrow();
	}

	/** Hours per resource of that name: one entry for each resource. */
	private static List<Long> workOf(Project project, String name) {
		return project.getResourcePool().getResourceList().stream().filter(resource -> name.equals(resource.getName()))
			.map(resource -> resource.getAssignments().stream()
				.mapToLong(value -> ((Assignment) value).getWork(null)).sum() / HOUR).toList();
	}

	private static List<Assignment> usageRows(Project project) {
		List<Assignment> rows = new ArrayList<>();
		project.getResourcePool().getResourceOutline().iterator().forEachRemaining(node -> {
			if (node.getImpl() instanceof Assignment assignment && !assignment.isDefault()) rows.add(assignment);
		});
		return rows;
	}

	private static long rowsOwnedBy(Project shown, Project owner) {
		return usageRows(shown).stream().filter(row -> row.getOwningProject() == owner).count();
	}

	private static List<Long> uidsOf(Project project) {
		return project.getResourcePool().getResourceList().stream().map(Resource::getUniqueId).sorted().toList();
	}

	private static List<Long> taskUids(Project project) {
		return project.getTaskList().stream().map(task -> task.getUniqueId()).toList();
	}

	private static List<Long> uidsIn(Path mpo) throws Exception {
		try (ZipFile archive = new ZipFile(mpo.toFile())) {
			String xml = new String(archive.getInputStream(archive.getEntry("content.xml")).readAllBytes(),
				StandardCharsets.UTF_8);
			List<Long> uids = new ArrayList<>();
			var resources = java.util.regex.Pattern.compile("<Resource>.*?<UID>(-?\\d+)</UID>", java.util.regex.Pattern.DOTALL)
				.matcher(xml);
			while (resources.find()) uids.add(Long.valueOf(resources.group(1)));
			uids.remove(Long.valueOf(EnterpriseResource.UNASSIGNED_ID));
			return uids.stream().sorted().toList();
		}
	}
}
