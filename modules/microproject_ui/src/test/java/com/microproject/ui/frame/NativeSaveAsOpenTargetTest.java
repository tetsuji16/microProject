package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;
import com.microproject.application.AutoRecoveryStore;
import com.microproject.application.ProjectDocumentWorkflow;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.collaboration.ProjectMergeService;
import com.microproject.i18n.Messages;
import com.microproject.job.Job;
import com.microproject.job.JobQueue;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.session.LocalSession;
import com.microproject.session.SaveOptions;
import com.microproject.session.SessionFactory;
import com.microproject.ui.frame.workspace.FrameManager;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.util.OpenProjectFileIdentity;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiServices;
import com.microproject.workspace.WorkspaceSetting;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.prefs.Preferences;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sun.misc.Unsafe;

/** Keeps Save As admission and native writes real; only paints no windows and injects chooser paths. */
final class NativeSaveAsOpenTargetTest {
	@TempDir Path root;

	@ParameterizedTest
	@ValueSource(strings = {"direct", "hard link", "directory alias"})
	void saveAsCannotReplaceASecondOpenArchiveDirectlyOrByPhysicalAlias(String selection) throws Exception {
		try (var fixture = new Fixture(root)) {
			Pair pair = fixture.openPair();
			Path selected = switch (selection) {
				case "hard link" -> {
					try {
						yield Files.createLink(root.resolve("Second alias.mpo"), pair.secondFile);
					} catch (UnsupportedOperationException | java.io.IOException unavailable) {
						org.junit.jupiter.api.Assumptions.assumeTrue(false, "hard links unavailable");
						yield null;
					}
				}
				case "directory alias" -> {
					Path named = directoryAliasPath(pair.secondFile);
					assertNotEquals(pair.secondFile, named.normalize(), "only physical resolution gives the writer's target");
					yield named;
				}
				default -> pair.secondFile;
			};
			assertTrue(Files.isSameFile(selected, pair.secondFile));
			FileProof selectedBefore = FileProof.capture(selected);
			FileProof firstBefore = FileProof.capture(pair.firstFile);
			FileProof secondBefore = FileProof.capture(pair.secondFile);
			var sessionA = pair.first.getCollaborationSession();
			var sessionB = pair.second.getCollaborationSession();
			var sourceFrame = fixture.desktop.getCurrentFrame();
			var targetFrame = fixture.desktop.getFrameForProject(pair.second);
			fixture.edit(pair.first, "A unsaved task");
			fixture.edit(pair.second, "B unsaved task");
			SaveAttempt result = fixture.save(pair.first, selected, true);
			fixture.await(() -> result.job.getFailureException() != null || result.saved.get());
			assertFalse(result.saved.get(), "the rejected writer must not report successful Save As");
			assertNotNull(result.job.getFailureException());
			assertTrue(result.job.getFailureException().getMessage().contains("already bound to another open project"));
			fixture.assertActionableSaveRejection();
			firstBefore.assertUnchanged();
			secondBefore.assertUnchanged();
			selectedBefore.assertUnchanged();
			assertSame(sourceFrame, fixture.desktop.getCurrentFrame());
			assertSame(targetFrame, fixture.desktop.getFrameForProject(pair.second));
			assertSame(sessionA, pair.first.getCollaborationSession());
			assertSame(sessionB, pair.second.getCollaborationSession());
			assertEquals(OpenProjectFileIdentity.capture(pair.firstFile.toString()), pair.first.getOpenedFileIdentity());
			assertEquals(OpenProjectFileIdentity.capture(pair.secondFile.toString()), pair.second.getOpenedFileIdentity());
			assertTrue(pair.first.needsSaving() && pair.second.needsSaving());
			assertEquals("A unsaved task", taskName(pair.first));
			assertEquals("B unsaved task", taskName(pair.second));
			assertEquals(2, fixture.openProjects().size());
		}
	}

	@Test
	void aMissingButStillBoundFileCannotBeRecreatedThroughADirectoryAlias() throws Exception {
		try (var fixture = new Fixture(root)) {
			Pair pair = fixture.openPair();
			Path alias = directoryAliasPath(pair.secondFile);
			assertTrue(Files.isSameFile(alias, pair.secondFile));
			Path retained = root.resolve("Preserved original.mpo");
			Files.move(pair.secondFile, retained);
			FileProof retainedBefore = FileProof.capture(retained);
			FileProof firstBefore = FileProof.capture(pair.firstFile);
			fixture.edit(pair.first, "unsaved, not written");
			SaveAttempt result = fixture.save(pair.first, alias, true);
			fixture.await(() -> result.job.getFailureException() != null || result.saved.get());
			assertFalse(result.saved.get());
			assertNotNull(result.job.getFailureException());
			assertTrue(result.job.getFailureException().getMessage().contains("already bound to another open project"));
			fixture.assertActionableSaveRejection();
			assertTrue(Files.notExists(pair.secondFile));
			assertSame(pair.second, fixture.factory.findFromId(pair.second.getUniqueId()));
			assertTrue(pair.first.needsSaving());
			assertEquals("unsaved, not written", taskName(pair.first));
			assertEquals(pair.secondFile.getParent().toRealPath().resolve(pair.secondFile.getFileName()),
					pair.second.getOpenedFileIdentity().path());
			firstBefore.assertUnchanged();
			retainedBefore.assertUnchanged();
		}
	}

	private Path directoryAliasPath(Path target) throws Exception {
		Path nested = Files.createDirectories(root.resolve("Physical subfolder"));
		Path displayed = Files.createDirectories(root.resolve("Displayed subfolder")).resolve("Directory alias");
		try {
			Files.createSymbolicLink(displayed, nested);
		} catch (UnsupportedOperationException | java.io.IOException unavailable) {
			org.junit.jupiter.api.Assumptions.assumeTrue(false, "directory symlinks unavailable");
		}
		return displayed.resolve("..").resolve(target.getFileName());
	}

	@Test
	void ordinarySaveAndSaveAsToANewUnownedPathStillWork() throws Exception {
		try (var fixture = new Fixture(root)) {
			Pair pair = fixture.openPair();
			FileProof secondBefore = FileProof.capture(pair.secondFile);
			var id = pair.first.getDocumentId();
			fixture.edit(pair.first, "ordinary edit");
			fixture.awaitSaved(fixture.save(pair.first, pair.firstFile, false));
			assertArchive(pair.firstFile, id, "ordinary edit");
			var originalSession = pair.first.getCollaborationSession();
			fixture.edit(pair.first, "same-owner Save As");
			fixture.awaitSaved(fixture.save(pair.first, pair.firstFile, true));
			assertArchive(pair.firstFile, id, "same-owner Save As");
			assertSame(originalSession, pair.first.getCollaborationSession());
			FileProof firstAfter = FileProof.capture(pair.firstFile);
			Path copy = root.resolve("New folder").resolve("New copy.mpo");
			fixture.edit(pair.first, "copy only edit");
			fixture.awaitSaved(fixture.save(pair.first, copy, true));
			assertArchive(copy, id, "copy only edit");
			firstAfter.assertUnchanged();
			secondBefore.assertUnchanged();
			assertEquals(OpenProjectFileIdentity.capture(copy.toString()), pair.first.getOpenedFileIdentity());
			assertEquals(OpenProjectFileIdentity.capture(pair.secondFile.toString()), pair.second.getOpenedFileIdentity());
			assertNull(fixture.alerts.lastError.get());
		}
	}

	private static String taskName(Project project) { return project.getTaskOutlineIterator().next().getName(); }

	private static void assertArchive(Path file, String documentId, String task) {
		var result = new ProjectMergeService().loadExternalProjectResult(file.toString());
		assertTrue(result.isSuccess());
		assertEquals(documentId, result.getProject().getDocumentId());
		assertEquals(task, taskName(result.getProject()));
	}

	private record Pair(Path firstFile, Path secondFile, Project first, Project second) {}
	private record SaveAttempt(Job job, AtomicBoolean saved) {}
	private record FileProof(Path path, byte[] bytes, java.nio.file.attribute.FileTime mtime) {
		static FileProof capture(Path path) throws Exception {
			return new FileProof(path, Files.readAllBytes(path), Files.getLastModifiedTime(path));
		}
		void assertUnchanged() throws Exception {
			assertArrayEquals(bytes, Files.readAllBytes(path));
			assertEquals(mtime, Files.getLastModifiedTime(path));
		}
	}

	private static final class Fixture implements AutoCloseable {
		final ProjectFactory factory = ProjectFactory.createInstance();
		final LocalSession local = SessionFactory.getInstance().getLocalSession();
		final JobQueue previousQueue = local.getJobQueue();
		final ObservedQueue queue = new ObservedQueue();
		final Path root;
		final Preferences prefs = Preferences.userRoot().node("private-as-copy/" + UUID.randomUUID());
		final AtomicReference<Path> selection = new AtomicReference<>();
		final Presenter alerts = new Presenter();
		final HeadlessDesktop desktop;
		final UiServices.FileChooserProvider priorChooser = UiServices.getFileChooserProvider();
		final boolean originalBatch = Environment.isBatchMode();
		final boolean originalClient = Environment.isClientSide();

		Fixture(Path root) throws Exception {
			this.root = root;
			UiDispatch.setDispatcher(new SwingUiDispatcher());
			Environment.setClientSide(true);
			Environment.setBatchMode(false);
			local.setJobQueue(queue);
			prefs.putBoolean(AutoRecoveryManager.ENABLED_PREFERENCE, false);
			var created = new AtomicReference<HeadlessDesktop>();
			SwingUtilities.invokeAndWait(() -> {
				var manager = new HeadlessDesktop(factory, root, prefs, queue);
				manager.finishInitialization(); // File/Open uses the production startup readiness gate.
				created.set(manager);
			});
			desktop = created.get();
			Alert.setPresenter(alerts);
			UiServices.setFileChooserProvider((save, hint, parent) -> selection.get() == null ? null : selection.get().toString());
		}
		void open(Path file) throws Exception {
			selection.set(file);
			SwingUtilities.invokeAndWait(desktop::openLocalProject);
		}
		void writeSeed(Path file, String name, String task) throws Exception {
			var undo = new DataFactoryUndoController();
			var seed = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
			seed.setName(name);
			long storedId = Math.abs((long)file.toFile().getCanonicalPath().hashCode());
			seed.setUniqueId(storedId == 0L ? 1L : storedId);
			seed.setLocal(true);
			seed.createScriptedTask().setName(task);
			seed.setGroupDirty(true);
			var opt = new SaveOptions();
			opt.setLocal(true);
			opt.setFileName(file.toString());
			opt.setSaveAs(true);
			opt.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
			var job = local.getSaveProjectJob(List.of(seed), opt);
			var done = new CountDownLatch(1);
			job.addCompletionRunnable(done::countDown);
			SwingUtilities.invokeAndWait(() -> assertTrue(queue.trySchedule(job)));
			assertTrue(done.await(10, TimeUnit.SECONDS));
			assertTrue(Files.isRegularFile(file));
		}
		Pair openPair() throws Exception {
			Path a = root.resolve("First.mpo");
			Path b = root.resolve("Second.mpo");
			writeSeed(a, "First project", "A persisted task");
			writeSeed(b, "Second project", "B persisted task");
			open(a);
			await(() -> desktop.frames.size() == 1 && desktop.frames.getFirst().getProject().getCollaborationSession() != null);
			Project first = desktop.frames.getFirst().getProject();
			open(b);
			await(() -> desktop.frames.size() == 2 && desktop.frames.getLast().getProject().getCollaborationSession() != null);
			Project second = desktop.frames.getLast().getProject();
			assertNotEquals(first.getUniqueId(), second.getUniqueId());
			assertNotEquals(first.getDocumentId(), second.getDocumentId());
			assertSame(first, factory.findFromId(first.getUniqueId()));
			assertSame(second, factory.findFromId(second.getUniqueId()));
			open(a);
			await(() -> desktop.getCurrentFrame().getProject() == first);
			return new Pair(a, b, first, second);
		}
		void edit(Project owner, String name) throws Exception {
			SwingUtilities.invokeAndWait(() -> {
				var task = owner.getTaskOutlineIterator().next();
				task.setName(name);
				task.setDirty(true);
				owner.setGroupDirty(true);
			});
		}
		SaveAttempt save(Project owner, Path destination, boolean saveAs) throws Exception {
			var saved = new AtomicBoolean();
			queue.save.set(null);
			SwingUtilities.invokeAndWait(() -> {
				var session = owner.getCollaborationSession();
				boolean expectsRebind = !java.util.Objects.equals(owner.getFileName(), destination.toString());
				var opt = ProjectDocumentWorkflow.prepareSaveOptions(owner, destination.toString(), saveAs, true,
					session, "synthetic-owner", session == null ? null : session.getSidecarFileName(),
					new ProjectDocumentWorkflow.SaveCallbacks() {
						@Override public void persistWorkspace(Project exact) { assertSame(owner, exact); }
						@Override public int resolveSaveDecision(Project exact, CollaborationSession old) {
							assertSame(owner, exact);
							return com.microproject.ui.view.collaboration.CollaborationHelper.checkBeforeSave(old, null);
						}
						@Override public String chooseSaveAsCopyFileName(Project exact) { return destination.toString(); }
						@Override public void afterSave(Project exact, boolean wantedSaveAs, boolean changed, boolean collaboration) {
							assertSame(owner, exact);
							assertEquals(saveAs, wantedSaveAs);
							assertEquals(expectsRebind, changed);
							if (changed && exact.getCollaborationSession() != null) {
								exact.getCollaborationSession().stop();
								exact.setCollaborationSession(null);
							}
							saved.set(true);
						}
						@Override public void afterExport(Project exact, String path) { fail("must use native Save As"); }
					});
				assertNotNull(opt);
				factory.saveProject(owner, opt);
			});
			return new SaveAttempt(requireSaveJob(), saved);
		}
		private Job requireSaveJob() {
			var observed = queue.save.get();
			assertNotNull(observed, "actual ProjectFactory must admit a native save job");
			return observed;
		}
		void assertActionableSaveRejection() throws Exception {
			await(() -> alerts.lastError.get() != null);
			String key = "Message.saveAsTargetAlreadyOpen";
			String expected = Messages.getString(key);
			assertNotEquals('!' + key + '!', expected, "the actionable warning must have a resource");
			assertNotEquals(Messages.getString("Message.saveError"), expected);
			assertEquals(expected, alerts.lastError.get(), "the real save error handler must show the specific guidance");
		}
		void awaitSaved(SaveAttempt attempt) throws Exception {
			await(() -> attempt.saved.get() || attempt.job.getFailureException() != null);
			assertNull(attempt.job.getFailureException());
			assertTrue(attempt.saved.get());
			await(() -> !queue.hasExecutingJobs());
		}
		List<Project> openProjects() {
			var projects = new ArrayList<Project>();
			factory.getPortfolio().forProjects(projects::add);
			return projects;
		}
		void await(java.util.function.BooleanSupplier state) throws Exception {
			long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
			while (!state.getAsBoolean() && System.nanoTime() < until) {
				SwingUtilities.invokeAndWait(() -> { });
				Thread.sleep(7);
			}
			SwingUtilities.invokeAndWait(() -> { });
			assertTrue(state.getAsBoolean());
		}
		@Override public void close() throws Exception {
			await(() -> !queue.hasExecutingJobs());
			var cleanup = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Project, Boolean>());
			cleanup.addAll(openProjects());
			for (var view : desktop.frames) cleanup.add(view.getProject());
			for (Project project : cleanup) {
				var session = project.getCollaborationSession();
				if (session != null) session.stop();
				project.setCollaborationSession(null);
			}
			SwingUtilities.invokeAndWait(desktop::cleanUpForWorkspaceRebuild);
			prefs.removeNode();
			UiServices.setFileChooserProvider(priorChooser);
			Alert.setPresenter(null);
			local.setJobQueue(previousQueue);
			UiDispatch.setDispatcher(null);
			Environment.setClientSide(originalClient);
			Environment.setBatchMode(originalBatch);
		}
	}

	private static final class ObservedQueue extends JobQueue {
		final AtomicReference<Job> save = new AtomicReference<>();
		ObservedQueue() { super("synthetic desktop queue", false); }
		@Override public void schedule(Job job) {
			if ("saveProject".equals(job.getName())) save.set(job);
			super.schedule(job);
		}
	}

	private static final class HeadlessDesktop extends GraphicManager {
		final java.util.concurrent.CopyOnWriteArrayList<DocumentFrame> frames = new java.util.concurrent.CopyOnWriteArrayList<>();
		volatile DocumentFrame active;
		HeadlessDesktop(ProjectFactory isolated, Path root, Preferences prefs, JobQueue queue) {
			super(new JPanel(), root.resolve("workspace"), new AutoRecoveryStore(root.resolve("recovery")), prefs);
			jobQueue = queue;
			getProjectFactory().getPortfolio().removeObjectListener(this);
			projectFactory = isolated;
			isolated.getPortfolio().addObjectListener(this);
			setFrameManager((FrameManager) Proxy.newProxyInstance(FrameManager.class.getClassLoader(), new Class<?>[]{FrameManager.class},
				(proxy, method, args) -> {
					if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
					return switch (method.getName()) {
						case "getAllFrames" -> new ArrayList<>(frames);
						case "getSelectedFrame" -> active;
						case "isActive" -> true;
						default -> null;
					};
				}));
		}
		@Override public DocumentFrame addProjectFrame(Project owner) {
			try {
				var allocatorField = Unsafe.class.getDeclaredField("theUnsafe");
				allocatorField.setAccessible(true);
				FrameShell shell = (FrameShell) ((Unsafe)allocatorField.get(null)).allocateInstance(FrameShell.class);
				shell.setProject(owner);
				shell.setId(Long.toString(owner.getUniqueId()));
				var status = DocumentFrame.class.getDeclaredField("statusBar");
				status.setAccessible(true);
				status.set(shell, new DocumentStatusBar());
				frames.add(shell);
				setCurrentFrame(shell);
				return shell;
			} catch (ReflectiveOperationException failure) {
				throw new AssertionError(failure);
			}
		}
		@Override protected void setCurrentFrame(DocumentFrame frame) { active = frame; }
	}
	private static final class FrameShell extends DocumentFrame {
		private FrameShell() { super(null, null, "constructor not used by headless view shell"); }
		void setProject(Project owner) { project = owner; }
		@Override public void restoreWorkspace(WorkspaceSetting setting, int context) { }
	}
	private static final class Presenter implements AlertPresenter {
		final CountDownLatch error = new CountDownLatch(1);
		final AtomicReference<String> lastError = new AtomicReference<>();
		@Override public void warn(Object message, Object parent) { }
		@Override public void error(Object message, Object parent) { lastError.set(String.valueOf(message)); error.countDown(); }
		@Override public int confirmYesNo(Object message) { return confirm(message); }
		@Override public int confirm(Object message) { return Alert.NO_OPTION; }
		@Override public boolean okCancel(Object message) { return false; }
		@Override public String renameProject(String name, Set<String> names, boolean saveAs) { return name; }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
	}
}
