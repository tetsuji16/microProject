/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.collaboration.ProjectMergeService;
import com.microproject.i18n.Messages;
import com.microproject.job.JobQueue;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.SubProj;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;

/** #410: when even the way back from a failed edit fails, the file keeps the last good state. */
class UncertainDocumentSaveTest {
	@TempDir Path folder;
	private final List<Object> shown = new ArrayList<>();
	private final boolean clientSide = Environment.isClientSide();

	@BeforeEach
	void collectMessages() {
		Environment.setClientSide(true);
		Alert.setPresenter((AlertPresenter) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { AlertPresenter.class },
			(proxy, method, arguments) -> {
				if (method.getReturnType() != void.class) throw new AssertionError("unexpected question: " + arguments[0]);
				shown.add(arguments[0]);
				return null;
			}));
	}

	@AfterEach
	void restoreMessages() {
		Alert.setPresenter(null);
		Environment.setClientSide(clientSide);
	}

	@Test
	void theContentCanBeSavedElsewhereButNotOverTheFile() throws Exception {
		SessionFactory.getInstance().getLocalSession().setJobQueue(new JobQueue("uncertain", false));
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("uncertain", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("Good name");
		Path file = folder.resolve("plan.mpo");
		assertTrue(save(project, file, false));
		byte[] good = Files.readAllBytes(file);

		List<Object> notRefillable = Arrays.asList("a"); // stands for any object that cannot be put back
		project.getExtraFields().put("unknown", notRefillable);
		assertThrows(IllegalStateException.class, () -> project.runModelMutation(markApplied -> {
			markApplied.run();
			notRefillable.set(0, "b");
			task.setName("Half done");
			throw new IllegalStateException("the edit failed");
		}));
		project.getExtraFields().remove("unknown");
		assertTrue(project.isReadOnly());
		List<Object> message = List.of(Messages.format("Message.contentUncertain", project.getName()));
		assertEquals(message, shown);

		shown.clear();
		assertFalse(save(project, file, false));
		assertEquals(message, shown);
		assertFalse(save(project, file, true));
		assertArrayEquals(good, Files.readAllBytes(file));
		assertTrue(save(project, folder.resolve("rescued.mpo"), true));
		assertArrayEquals(good, Files.readAllBytes(file));
	}

	@Test
	void aMasterWithALinkedProjectCanBeSavedElsewhereAndTheLinkedFileStays() throws Exception {
		SessionFactory.getInstance().getLocalSession().setJobQueue(new JobQueue("uncertain", false));
		Project master = projectWithTask("master"), child = projectWithTask("child");
		Path childFile = folder.resolve("child.mpo");
		assertTrue(save(child, childFile, false));
		byte[] good = Files.readAllBytes(childFile);
		master.setFileName(folder.resolve("master.mpo").toString());
		DefaultSubProj link = new DefaultSubProj(master, child.getUniqueId());
		Node row = NodeFactory.getInstance().createNode(link);
		master.addToDefaultOutline(null, row);
		ProjectFactory application = ProjectFactory.getInstance();
		for (Project open : List.of(master, child)) application.addProject(open, false, false);
		master.getSubprojectHandler().addSubproject(child, row, true, false);
		master.recalculate();
		child.setGroupDirty(true);
		failWithoutAWayBack(master);
		assertTrue(child.isContentUncertain());

		assertFalse(save(master, folder.resolve("master.mpo"), false));
		assertTrue(save(master, folder.resolve("rescued.mpo"), true));
		assertTrue(Files.size(folder.resolve("rescued.mpo")) > 0);
		assertArrayEquals(good, Files.readAllBytes(childFile));
	}

	@Test
	void aHealthyParentIsSavedAndTheDamagedLinkedProjectIsNamed() throws Exception {
		SessionFactory.getInstance().getLocalSession().setJobQueue(new JobQueue("uncertain", false));
		Project master = projectWithTask("healthy-master"), child = projectWithTask("damaged-child");
		Path childFile = folder.resolve("damaged-child.mpo");
		assertTrue(save(child, childFile, false));
		byte[] good = Files.readAllBytes(childFile);
		// A link needs a positive ID; an earlier import test in this process can leave negative ones.
		child.setUniqueId(Math.abs(child.getUniqueId()) + 1L);
		// The edit fails while the linked project is open on its own, before the parent takes it in.
		failWithoutAWayBack(child);
		Path masterFile = folder.resolve("healthy-master.mpo");
		master.setFileName(masterFile.toString());
		DefaultSubProj link = new DefaultSubProj(master, child.getUniqueId());
		Node row = NodeFactory.getInstance().createNode(link);
		master.addToDefaultOutline(null, row);
		ProjectFactory application = ProjectFactory.getInstance();
		for (Project open : List.of(master, child)) application.addProject(open, false, false);
		master.getSubprojectHandler().addSubproject(child, row, true, false);
		master.recalculate();
		child.setGroupDirty(true);
		assertSame(child, ((SubProj) row.getImpl()).getSubproject(), "the parent links the damaged project");
		assertTrue(child.isContentUncertain());
		assertFalse(master.isContentUncertain(), "only the linked project is damaged");
		String skipped = Messages.format("Message.linkedNotSavedContentUncertain", child.getName());

		shown.clear();
		assertTrue(save(master, masterFile, false));
		assertEquals(List.of(skipped), shown);
		assertArrayEquals(good, Files.readAllBytes(childFile));

		shown.clear();
		assertTrue(save(master, folder.resolve("healthy-copy.mpo"), true));
		assertEquals(List.of(skipped), shown);
		assertArrayEquals(good, Files.readAllBytes(childFile));

		assertFalse(save(master, childFile, true));
		assertArrayEquals(good, Files.readAllBytes(childFile));
	}

	/** #3587: projects compare by name, but only the document that could not be restored may be left out. */
	@ParameterizedTest
	@CsvSource({"damaged first,Plan,false", "damaged last,Plan,false", "damaged first,Master,false", "damaged last,Master,false",
		"damaged first,Plan,true", "damaged last,Plan,true", "damaged first,Master,true", "damaged last,Master,true"})
	void onlyTheDamagedLinkedProjectIsLeftOutWhenOthersShareItsName(String order, String takenName, boolean saveAs) throws Exception {
		SessionFactory.getInstance().getLocalSession().setJobQueue(new JobQueue("uncertain", false));
		var singleton = ProjectFactory.class.getDeclaredField("projectFactory");
		singleton.setAccessible(true);
		var previousFactory = ProjectFactory.getInstance();
		ProjectFactory factory = ProjectFactory.createInstance();
		singleton.set(null, factory); // a reference finds its child through the application's factory
		try {
			Project damaged = openedChild(factory, "damaged", takenName, 58701L);
			Project healthy = openedChild(factory, "healthy", takenName, 58702L);
			Path damagedFile = Path.of(damaged.getFileName()), healthyFile = Path.of(healthy.getFileName());
			byte[] good = Files.readAllBytes(damagedFile);
			failWithoutAWayBack(damaged);
			Project master = projectWithTask("Master");
			Path masterFile = folder.resolve("master.mpo");
			master.setFileName(masterFile.toString());
			factory.addProject(master, false, false);
			for (Project child : order.equals("damaged first") ? List.of(damaged, healthy) : List.of(healthy, damaged))
				attach(factory, master, child);
			assertFalse(master.isContentUncertain() || healthy.isContentUncertain(), "only one linked project is damaged");
			healthy.getTasks().getFirst().setName("Changed in the healthy child");
			healthy.setGroupDirty(true);
			master.setGroupDirty(true);

			shown.clear();
			Path target = saveAs ? folder.resolve("copy.mpo") : masterFile;
			saveToTheEnd(factory, master, options(target, saveAs));

			assertEquals(List.of(Messages.format("Message.linkedNotSavedContentUncertain", damaged.getName())), shown);
			assertArrayEquals(good, Files.readAllBytes(damagedFile));
			assertTrue(taskNames(target).contains("Task of Master"), "the chosen file holds the master");
			assertEquals(List.of("Changed in the healthy child"), taskNames(healthyFile));
		} finally {
			singleton.set(null, previousFactory);
		}
	}

	@Test
	void aFailureAfterSaveWasPressedDoesNotReplaceTheLastSavedFile() throws Exception {
		SessionFactory.getInstance().getLocalSession().setJobQueue(new JobQueue("uncertain", false));
		Project project = projectWithTask("pressed");
		Path file = folder.resolve("pressed.mpo");
		assertTrue(save(project, file, false));
		byte[] good = Files.readAllBytes(file);
		project.createScriptedTask().setName("Not yet saved");

		SaveOptions options = options(file, false);
		CountDownLatch saved = new CountDownLatch(1);
		options.setPostSaving(ignored -> saved.countDown());
		var job = ProjectFactory.getInstance().getSaveProjectJob(project, options);
		failWithoutAWayBack(project);
		shown.clear();
		job.execute();

		assertFalse(saved.await(5, TimeUnit.SECONDS));
		assertArrayEquals(good, Files.readAllBytes(file));
		assertEquals(List.of(Messages.format("Message.contentUncertain", project.getName())), shown);
	}

	@Test
	void theLastSavedFileStaysProtectedAfterACopyUnderEverySpelling() throws Exception {
		SessionFactory.getInstance().getLocalSession().setJobQueue(new JobQueue("uncertain", false));
		Project project = projectWithTask("copied");
		Path file = folder.resolve("copied.mpo");
		assertTrue(save(project, file, false));
		byte[] good = Files.readAllBytes(file);
		failWithoutAWayBack(project);
		assertTrue(save(project, folder.resolve("copy.mpo"), true));

		Files.createDirectory(folder.resolve("sub"));
		List<Path> spellings = new ArrayList<>(List.of(file, folder.resolve("sub/../copied.mpo"),
			Files.createLink(folder.resolve("hard.mpo"), file)));
		Path upper = folder.resolve("COPIED.MPO");
		if (Files.exists(upper)) spellings.add(upper); // a file system that ignores case
		try {
			spellings.add(Files.createSymbolicLink(folder.resolve("symbolic.mpo"), file));
		} catch (java.io.IOException | UnsupportedOperationException notAllowed) {
			// Windows without the right to create symbolic links
		}
		for (Path spelling : spellings) {
			assertFalse(save(project, spelling, true), spelling.toString());
			assertArrayEquals(good, Files.readAllBytes(file), spelling.toString());
		}
	}

	@Test
	void noRecoverySnapshotIsKeptOfContentThatCouldNotBeTakenBack() throws Exception {
		SessionFactory.getInstance().getLocalSession().setJobQueue(new JobQueue("uncertain", false));
		Project project = projectWithTask("recovered");
		assertTrue(save(project, folder.resolve("recovered.mpo"), false));
		project.createScriptedTask().setName("Not yet saved");

		// The failure happens between the start of the snapshot and its write.
		Path started = folder.resolve("started.mpo");
		SaveOptions options = options(started, true);
		options.setRecoverySnapshot(true);
		CountDownLatch saved = new CountDownLatch(1);
		options.setPostSaving(ignored -> saved.countDown());
		var job = ProjectFactory.getInstance().getSaveProjectJob(project, options);
		failWithoutAWayBack(project);
		job.execute();
		assertFalse(saved.await(5, TimeUnit.SECONDS));
		assertFalse(Files.exists(started));

		SaveOptions later = options(folder.resolve("later.mpo"), true);
		later.setRecoverySnapshot(true);
		assertNull(ProjectFactory.getInstance().getSaveProjectJob(project, later));
	}

	private static Project projectWithTask(String name) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.initialize(false, false);
		project.setName(name);
		project.createScriptedTask().setName("Task of " + name);
		project.recalculate();
		return project;
	}

	private Project openedChild(ProjectFactory factory, String directory, String name, long id) throws Exception {
		Project child = projectWithTask(name);
		child.setUniqueId(id); // a reference refuses the negative ids that a fixture can get after an import
		child.getTasks().getFirst().setName(directory);
		saveToTheEnd(factory, child, options(Files.createDirectory(folder.resolve(directory)).resolve("plan.mpo"), false));
		factory.addProject(child, false, false);
		return child;
	}

	private static void attach(ProjectFactory factory, Project master, Project child) {
		DefaultSubProj reference = new DefaultSubProj(master, child.getUniqueId());
		reference.setSubprojectFile(child.getFileName());
		Node node = NodeFactory.getInstance().createNode(reference);
		master.addToDefaultOutline(null, node);
		assertSame(child, factory.openSubproject(master, node, false));
		assertSame(child, reference.getSubproject());
	}

	/** Returns when the job has also given the file back, so that the next save can take it. */
	private static void saveToTheEnd(ProjectFactory factory, Project project, SaveOptions options) throws Exception {
		CountDownLatch saved = new CountDownLatch(1);
		options.setPostSaving(ignored -> saved.countDown());
		var job = factory.getSaveProjectJob(project, options);
		assertNotNull(job);
		CountDownLatch completed = new CountDownLatch(1);
		job.addCompletionRunnable(completed::countDown);
		SessionFactory.getInstance().getLocalSession().schedule(job);
		assertTrue(completed.await(30, TimeUnit.SECONDS), "the save did not finish");
		assertNull(job.getFailureException());
		assertTrue(saved.await(30, TimeUnit.SECONDS), "the saved state was not taken over");
	}

	private static List<String> taskNames(Path file) throws Exception {
		var opened = new ProjectMergeService().loadExternalProjectResult(file.toString());
		assertTrue(opened.isSuccess());
		List<String> names = new ArrayList<>();
		opened.getProject().getTaskOutlineIterator().forEachRemaining(task -> names.add(task.getName()));
		return names;
	}

	private static void failWithoutAWayBack(Project project) {
		List<Object> notRefillable = Arrays.asList("a"); // stands for any object that cannot be put back
		project.getExtraFields().put("unknown", notRefillable);
		assertThrows(IllegalStateException.class, () -> project.runModelMutation(markApplied -> {
			markApplied.run();
			notRefillable.set(0, "b");
			throw new IllegalStateException("the edit failed");
		}));
		project.getExtraFields().remove("unknown");
	}

	private static SaveOptions options(Path file, boolean saveAs) {
		SaveOptions options = new SaveOptions();
		options.setLocal(true);
		options.setSaveAs(saveAs);
		options.setFileName(file.toString());
		options.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
		return options;
	}

	private static boolean save(Project project, Path file, boolean saveAs) throws Exception {
		SaveOptions options = options(file, saveAs);
		CountDownLatch saved = new CountDownLatch(1);
		options.setPostSaving(ignored -> saved.countDown());
		var job = ProjectFactory.getInstance().getSaveProjectJob(project, options);
		if (job == null) return false;
		// The next save needs the reservation of the files, which the job releases after the acknowledgment.
		CountDownLatch released = new CountDownLatch(1);
		job.addCompletionRunnable(released::countDown);
		job.execute();
		return released.await(20, TimeUnit.SECONDS) && saved.await(20, TimeUnit.SECONDS);
	}
}
