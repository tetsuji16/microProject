/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;
import com.microproject.application.AutoRecoveryStore;
import com.microproject.application.RecentProjectStore;
import com.microproject.association.InvalidAssociationException;
import com.microproject.collaboration.CollaborationMetadataStore;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.collaboration.ProjectMergeService;
import com.microproject.i18n.Messages;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.job.Job;
import com.microproject.job.JobQueue;
import com.microproject.job.JobRunnable;
import com.microproject.model.assignment.AssignmentCalendarNotifications;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType.Kind;
import com.microproject.model.dependency.DependencyWarningNotifications;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.session.LocalSession;
import com.microproject.session.SaveOptions;
import com.microproject.session.SessionFactory;
import com.microproject.ui.frame.workspace.DefaultFrameManager;
import com.microproject.ui.testsupport.InMemoryPreferencesFactory;
import com.microproject.ui.testsupport.TestAwait;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.ui.view.spreadsheet.command.TaskCommandGateway;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiDispatcher;
import com.microproject.util.UiServices;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Recovery admission is independent of legacy project IDs and never bypasses native writer serialization. */
final class AutoRecoveryQueueAdmissionTest {
	@TempDir Path root;
	private static final long STORED_ID = 24116L;
	private static final String FIXTURE_RECENTS = "fixture-recent-projects";
	private static final String HISTORY_AUDIT = System.getenv().getOrDefault("MP_AUTORECOVERY_AUDIT", "");

	@Test
	void realRecoveryJobsForDetachedSameStoredIdSerializeAndProduceTheirOwnMpo() throws Exception {
		try (var f = new Fixture(root)) {
			var first = f.model("First project", "First original task", STORED_ID);
			var second = f.model("Second project", "Second original task", STORED_ID);
			assertNotSame(first, second);
			assertNull(f.factory.findFromId(STORED_ID));
			Path firstOriginal = root.resolve("first-source.mpo");
			Path secondOriginal = root.resolve("second-source.mpo");
			f.saveBackingFile(first, firstOriginal);
			f.saveBackingFile(second, secondOriginal);
			byte[] originalA = Files.readAllBytes(firstOriginal), originalB = Files.readAllBytes(secondOriginal);
			var timeA = Files.getLastModifiedTime(firstOriginal); var timeB = Files.getLastModifiedTime(secondOriginal);
			first.getTaskOutlineIterator().next().setName("First exact task");
			second.getTaskOutlineIterator().next().setName("Second exact task");
			first.setGroupDirty(true); second.setGroupDirty(true);
			var firstPath = f.store.newSnapshotPath(STORED_ID, true);
			var secondPath = f.store.newSnapshotPath(STORED_ID, true);
			var a = f.buildRecovery(first, firstPath);
			var b = f.buildRecovery(second, secondPath);
			assertNotSame(a, b);
			f.holdNativeQueue();
			var admitted = new AtomicReference<List<Boolean>>();
			SwingUtilities.invokeAndWait(() -> admitted.set(List.of(f.queue.trySchedule(a), f.queue.trySchedule(b))));
			assertEquals(List.of(true, true), admitted.get());
			assertTrue(a.getQueueAdmissionKey().startsWith("auto-recovery:"));
			assertTrue(b.getQueueAdmissionKey().startsWith("auto-recovery:"));
			assertNotEquals(a.getQueueAdmissionKey(), b.getQueueAdmissionKey());
			assertFalse(Files.exists(firstPath));
			assertFalse(Files.exists(secondPath));

			f.unblock.countDown();
			f.awaitEmpty();
			f.assertArchive(firstPath, STORED_ID, "First exact task");
			f.assertArchive(secondPath, STORED_ID, "Second exact task");
			assertArrayEquals(originalA, Files.readAllBytes(firstOriginal));
			assertArrayEquals(originalB, Files.readAllBytes(secondOriginal));
			assertEquals(timeA, Files.getLastModifiedTime(firstOriginal));
			assertEquals(timeB, Files.getLastModifiedTime(secondOriginal));
			assertEquals(firstOriginal.toString(), first.getFileName());
			assertEquals(secondOriginal.toString(), second.getFileName());
			assertTrue(first.needsSaving() && second.needsSaving());
		}
	}

	@Test
	void actualOneTickPublishesBothEligibleStandaloneMpoRecoveries() throws Exception {
		try (var f = new Fixture(root)) {
			var first = f.model("First app owner", "First app task", STORED_ID);
			var second = f.model("Second app owner", "Second app task", STORED_ID+1);
			String firstDocumentId = first.getDocumentId();
			String secondDocumentId = second.getDocumentId();
			assertNotEquals(firstDocumentId, secondDocumentId);
			f.factory.addProject(first, false, false);
			f.factory.addProject(second, false, false);
			assertSame(first, f.factory.getPortfolio().getNodeModel().search(first).getImpl());
			assertSame(second, f.factory.getPortfolio().getNodeModel().search(second).getImpl());
			assertEquals(2, f.factory.getDirtyProjectList().size());
			f.holdNativeQueue();
			SwingUtilities.invokeAndWait(f.recovery::saveDirtyProjects);
			assertTrue(f.queue.producedWrites.await(10, TimeUnit.SECONDS), "both owners actually reached real queue admission");
			assertEquals(List.of(true, true), f.queue.attempts.stream().map(Seen::accepted).toList());
			assertTrue(f.queue.attempts.stream().allMatch(seen -> seen.key().startsWith("auto-recovery:")));
			assertEquals(2L, f.queue.attempts.stream().map(Seen::key).distinct().count());
			assertTrue(f.store.listRecoverable().isEmpty(), "neither writer may bypass the held critical section");
			f.unblock.countDown();
			assertTrue(f.queue.finishedWrites.await(10, TimeUnit.SECONDS), "both actual writer jobs must finish");
			f.awaitEmpty();
			f.worker.submit(() -> { }).get(10, TimeUnit.SECONDS);
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
			var generations = f.store.listRecoverable();
			while (generations.size() < 2 && System.nanoTime() < deadline) {
				Thread.sleep(10);
				generations = f.store.listRecoverable();
			}
			assertEquals(2, generations.size());
			var byId = generations.stream().collect(java.util.stream.Collectors.toMap(AutoRecoveryStore.Entry::projectId, AutoRecoveryStore.Entry::snapshot));
			assertNotEquals(byId.get(STORED_ID), byId.get(STORED_ID + 1));
			assertEquals(firstDocumentId, f.assertArchive(byId.get(STORED_ID), STORED_ID, "First app task").getDocumentId());
			assertEquals(secondDocumentId, f.assertArchive(byId.get(STORED_ID + 1), STORED_ID + 1, "Second app task").getDocumentId());
			assertTrue(first.needsSaving() && second.needsSaving());
		}
	}

	@Test
	void realFileOpenAndTaskTableEditsAreRecoveredForBothStoredDocumentsFromOneTick() throws Exception {
		Path firstFile = root.resolve("First native document.mpo");
		Path secondFile = root.resolve("Second native document.mpo");
		String firstDocument = writeSeed(firstFile, "First native document", "First original task", STORED_ID);
		String secondDocument = writeSeed(secondFile, "Second native document", "Second original task", STORED_ID + 1);
		assertNotEquals(firstDocument, secondDocument);
		byte[] firstBytes = Files.readAllBytes(firstFile), secondBytes = Files.readAllBytes(secondFile);
		var firstMtime = Files.getLastModifiedTime(firstFile);
		var secondMtime = Files.getLastModifiedTime(secondFile);

		Path priorWorkspaceRoot = extractionRoot();
		try (var previousOwner = new Fixture(root.resolve("prior-owner"))) {
			var priorStore = new AtomicReference<RecentProjectStore>();
			HeadlessDocumentFixture.onEdt(() -> priorStore.set(previousOwner.installOwnedRecentStore()));
			for (int i = 0; i < 20; i++) {
				Path previous = Files.createFile(root.resolve("previous-unpinned-" + i + ".mpo"));
				priorStore.get().recordOpened(previous.toString());
			}
			assertEquals(20, priorStore.get().entries().size());
			var priorRecents = previousOwner.prefs.node(FIXTURE_RECENTS);
			PreferenceTree priorBefore = PreferenceTree.read(priorRecents);
			// Read existing raw nodes only; RecentProjectStore.entries() can reconcile and change the default store.
			var defaultRecents = Preferences.userNodeForPackage(RecentProjectStore.class).node("recentProjects");
			PreferenceTree defaultBefore = PreferenceTree.read(defaultRecents);
			Path previousOwnerWorkspace = extractionRoot();
			assertEquals(root.resolve("prior-owner").resolve("workspace").toAbsolutePath().normalize(), previousOwnerWorkspace);

			var actualFactory = ProjectFactory.createInstance();
			try (var ui = new NativeOpenEnvironment()) {
				ui.use(actualFactory);
				try (var f = new Fixture(root.resolve("desktop-recovery"), actualFactory)) {
					var ownRecents = new AtomicReference<RecentProjectStore>();
					HeadlessDocumentFixture.onEdt(() -> {
						ownRecents.set(f.installOwnedRecentStore());
						var manager = f.desktop;
						manager.beginInitialization();
						manager.setFrameManager(new DefaultFrameManager(manager.getContainer(), new JPanel(), manager));
						manager.finishInitialization();
					});
					DocumentFrame first = openThroughFileMenu(f, ui, firstFile);
					DocumentFrame second = openThroughFileMenu(f, ui, secondFile);
					assertEquals(defaultBefore, PreferenceTree.read(defaultRecents),
						"ordinary File/Open must not edit or evict any default recent entries");
					assertEquals(Set.of(firstFile.toRealPath(), secondFile.toRealPath()), ownRecents.get().entries().stream()
						.map(RecentProjectStore.Entry::resolvedPath).collect(java.util.stream.Collectors.toSet()));
					assertNotSame(first, second);
					Project firstModel = first.getProject(), secondModel = second.getProject();
					assertNotSame(firstModel, secondModel);
					assertNotEquals(firstModel.getUniqueId(), secondModel.getUniqueId());
					assertEquals(firstDocument, firstModel.getDocumentId());
					assertEquals(secondDocument, secondModel.getDocumentId());
					assertSame(firstModel, actualFactory.getPortfolio().getNodeModel().search(firstModel).getImpl());
					assertSame(secondModel, actualFactory.getPortfolio().getNodeModel().search(secondModel).getImpl());
					assertEquals(2, SwingUiDispatcher.callAndWait(() -> f.desktop.getFrameManager().getDocumentFrames().size()));
					SwingUtilities.invokeAndWait(() -> {
						editTaskName(f.desktop, first, "First unsaved table edit");
						editTaskName(f.desktop, second, "Second unsaved table edit");
					});
					assertEquals(2, actualFactory.getDirtyProjectList().size());
					assertTrue(ui.alerts.errors.isEmpty(), ui.alerts.errors::toString);

					f.holdNativeQueue();
					SwingUtilities.invokeAndWait(f.recovery::saveDirtyProjects);
					f.flushRecoveryAdmissions();
					assertEquals(List.of(true, true), f.queue.attempts.stream().map(Seen::accepted).toList(),
						"one real recovery tick must admit both dirty documents");
					assertTrue(f.store.listRecoverable().isEmpty());
					f.unblock.countDown();
					f.awaitEmpty();
					var byId = f.awaitReceipts(2).stream().collect(
						java.util.stream.Collectors.toMap(AutoRecoveryStore.Entry::projectId, AutoRecoveryStore.Entry::snapshot));
					Path firstRecovery = byId.get(firstModel.getUniqueId()), secondRecovery = byId.get(secondModel.getUniqueId());
					assertNotNull(firstRecovery);
					assertNotNull(secondRecovery);
					assertNotEquals(firstRecovery, secondRecovery);
					assertEquals(firstDocument, f.assertArchive(firstRecovery, firstModel.getUniqueId(), "First unsaved table edit").getDocumentId());
					assertEquals(secondDocument, f.assertArchive(secondRecovery, secondModel.getUniqueId(), "Second unsaved table edit").getDocumentId());
					assertTrue(firstModel.needsSaving() && secondModel.needsSaving(), "recovery does not become an ordinary Save");
					assertTrue(Files.isSameFile(firstFile, Path.of(firstModel.getFileName())));
					assertTrue(Files.isSameFile(secondFile, Path.of(secondModel.getFileName())));
					assertArrayEquals(firstBytes, Files.readAllBytes(firstFile));
					assertArrayEquals(secondBytes, Files.readAllBytes(secondFile));
					assertEquals(firstMtime, Files.getLastModifiedTime(firstFile));
					assertEquals(secondMtime, Files.getLastModifiedTime(secondFile));
				}
			}
			assertEquals(previousOwnerWorkspace, extractionRoot(), "the nested fixture must restore the previous extraction root");
			assertEquals(priorBefore, PreferenceTree.read(priorRecents), "the prior owner's full unpinned list stays unchanged");
			assertEquals(defaultBefore, PreferenceTree.read(defaultRecents), "default recents remain untouched through teardown");
		}
		assertEquals(priorWorkspaceRoot, extractionRoot(), "the outer fixture restores its caller's exact extraction root");

	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = {
		"peer-predecessor", "peer-successor", "peer-successor-after-borrow", "readonly-successor",
		"already-owned", "obtain-both", "pending-close", "closed-predecessor", "save-as-successor",
		"wrong-model-session", "typed-change-after-bind", "bind-after-other-close", "disabled-link-removal",
		"create-peer-predecessor", "create-peer-successor", "create-peer-preowned", "create-unlocked",
		"create-from-predecessor", "create-closed-predecessor", "create-save-as-successor", "create-cycle",
		"xml-xml", "xml-mpo", "mpo-xml"
	})
	void registeredCrossDocumentPropertiesHonorTheExistingLiveOwners(String mode) throws Exception {
		runRegisteredPropertiesInOwnJvm(mode);
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = {
		"history-close-undo", "history-close-redo", "history-move-undo", "history-move-redo",
		"history-move-peer-redo", "history-retry-undo", "history-retry-redo",
		"history-retry-dialog-undo", "history-retry-dialog-redo", "history-retry-name-undo", "history-retry-name-redo",
		"history-edited-undo", "history-cycle-redo", "history-conflict-redo",
		"history-readonly-undo", "history-project-id-redo", "history-saved-undo", "history-saved-redo",
		"history-observer-undo", "history-observer-redo"
	})
	void crossDocumentAddHistoryRequiresTheSameLiveOwners(String mode) throws Exception {
		runRegisteredPropertiesInOwnJvm(mode);
	}

	// Each real File/Open registers resource pools in process-wide desktop state.
	// As in StandaloneMpoChooserReplacementTest, keep a complete scenario (including its
	// normal fixture teardown) in a bounded JVM rather than inheriting another test's desktop.
	private void runRegisteredPropertiesInOwnJvm(String mode) throws Exception {
		Path home = Files.createDirectory(root.resolve("home")).toRealPath();
		Path exercise = Files.createDirectory(root.resolve("exercise")).toRealPath();
		Path log = root.resolve("exercise.log");
		Path javaBin = Path.of(System.getProperty("java.home"), "bin");
		Path executable = javaBin.resolve("java");
		if (!Files.isRegularFile(executable)) executable = javaBin.resolve("java.exe");
		var command = new ProcessBuilder(executable.toRealPath().toString(), "-Xmx512m",
			"-Djava.awt.headless=true", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8",
			"-Duser.home=" + home, "-Djava.io.tmpdir=" + home,
			"-Duser.language=" + Locale.getDefault().getLanguage(),
			"-Duser.country=" + Locale.getDefault().getCountry(),
			"-Duser.timezone=" + TimeZone.getDefault().getID(),
			"-Djava.util.prefs.PreferencesFactory=" + InMemoryPreferencesFactory.class.getName(),
			"-cp", registeredPropertiesClassPath(), AutoRecoveryQueueAdmissionTest.class.getName(),
			mode, exercise.toString());
		command.directory(exercise.toFile());
		for (String key : List.of("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS"))
			command.environment().remove(key);
		for (String key : List.of("HOME", "USERPROFILE", "APPDATA", "LOCALAPPDATA",
				"XDG_CONFIG_HOME", "XDG_DATA_HOME", "XDG_CACHE_HOME"))
			command.environment().put(key, home.toString());
		Process child = command.redirectErrorStream(true).redirectOutput(log.toFile()).start();
		try (AutoCloseable owned = () -> stopOwnedRegisteredPropertiesJvm(child)) {
			child.getOutputStream().close();
			assertTrue(child.waitFor(75, TimeUnit.SECONDS),
				() -> "Isolated dependency properties " + mode + " timed out:\n" + registeredPropertiesLogTail(log));
			String output = registeredPropertiesLogTail(log);
			assertEquals(0, child.exitValue(), output);
			String receipt = registeredPropertiesReceipt(mode, child.pid());
			assertEquals(1L, output.lines().filter(receipt::equals).count(), output);
			String witnessPrefix = "REGISTERED_PROPERTIES mode=" + mode + " ";
			var witnesses = output.lines().filter(line -> line.startsWith(witnessPrefix)).toList();
			assertEquals(1, witnesses.size(), output);
			// Retain both hard receipts in the ordinary Gradle JUnit XML even after @TempDir cleanup.
			output.lines().filter(line -> line.startsWith("HISTORY_AUDIT ")).forEach(System.out::println);
			System.out.println(witnesses.getFirst());
			System.out.println(receipt);
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw interrupted;
		}
	}

	private static String registeredPropertiesReceipt(String mode, long pid) {
		return "REGISTERED_PROPERTIES_CHILD_OK mode=" + mode + " pid=" + pid;
	}

	private static void stopOwnedRegisteredPropertiesJvm(Process child) {
		if (!child.isAlive()) return;
		child.destroyForcibly();
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		boolean interrupted = false;
		try {
			while (child.isAlive()) {
				long remaining = deadline - System.nanoTime();
				assertTrue(remaining > 0, "Isolated dependency properties process did not terminate");
				try {
					child.waitFor(remaining, TimeUnit.NANOSECONDS);
				} catch (InterruptedException ignored) {
					interrupted = true;
				}
			}
		} finally {
			if (interrupted) Thread.currentThread().interrupt();
		}
	}

	private static String registeredPropertiesClassPath() throws Exception {
		var paths = new LinkedHashSet<String>();
		// Gradle's test class loader owns the runtime entries; java.class.path alone is its launcher.
		for (ClassLoader loader = AutoRecoveryQueueAdmissionTest.class.getClassLoader();
				loader != null; loader = loader.getParent()) {
			if (loader instanceof URLClassLoader urls)
				for (var url : urls.getURLs())
					if ("file".equals(url.getProtocol())) addRegisteredPropertiesClassPath(paths, Path.of(url.toURI()));
		}
		for (String entry : System.getProperty("java.class.path").split(java.util.regex.Pattern.quote(File.pathSeparator)))
			addRegisteredPropertiesClassPath(paths, Path.of(entry));
		return String.join(File.pathSeparator, paths);
	}

	private static void addRegisteredPropertiesClassPath(Set<String> paths, Path path) throws IOException {
		if (Files.exists(path)) paths.add(path.toRealPath().toString());
	}

	private static String registeredPropertiesLogTail(Path log) {
		int tailBytes = 32_768;
		try (var input = Files.newInputStream(log)) {
			input.skipNBytes(Math.max(0, Files.size(log) - tailBytes));
			return new String(input.readNBytes(tailBytes), StandardCharsets.UTF_8);
		} catch (IOException failure) {
			return "Could not read the isolated dependency properties log: " + failure;
		}
	}

	public static void main(String[] args) {
		int exit;
		try {
			assertEquals(2, args.length);
			assertTrue(java.awt.GraphicsEnvironment.isHeadless());
			assertSame(new InMemoryPreferencesFactory().userRoot(), Preferences.userRoot());
			var test = new AutoRecoveryQueueAdmissionTest();
			test.root = Path.of(args[1]).toRealPath();
			assertTrue(Files.isSameFile(test.root, Path.of(".")));
			test.exerciseRegisteredCrossDocumentProperties(args[0]);
			// The original scenario, including all its resource cleanup, has returned.
			System.out.println(registeredPropertiesReceipt(args[0], ProcessHandle.current().pid()));
			exit = 0;
		} catch (Throwable failure) {
			failure.printStackTrace();
			exit = 1;
		}
		System.exit(exit); // only the dedicated JVM owns the desktop's process-wide workers
	}

	private void exerciseRegisteredCrossDocumentProperties(String mode) throws Exception {
		Path source = root.resolve(mode.startsWith("xml-") ? "Predecessor.xml" : "Predecessor.mpo");
		Path sink = root.resolve(mode.endsWith("-xml") ? "Successor.xml" : "Successor.mpo");
		writeSeed(source, "Predecessor project", "Exact predecessor", 51929L);
		writeSeed(sink, "Successor project", "Exact successor", 51930L);
		byte[] firstBytes = Files.readAllBytes(source), secondBytes = Files.readAllBytes(sink);
		var factory = ProjectFactory.createInstance();
		try (var ui = new NativeOpenEnvironment()) {
			ui.use(factory);
			try (var f = new Fixture(root.resolve("desktop"), factory)) {
				HeadlessDocumentFixture.onEdt(() -> {
					f.installOwnedRecentStore();
					var manager = f.desktop;
					manager.beginInitialization();
					manager.setFrameManager(new DefaultFrameManager(manager.getContainer(), new JPanel(), manager));
					manager.finishInitialization();
				});
				DocumentFrame firstFrame = openThroughFileMenu(f, ui, source);
				DocumentFrame secondFrame = openThroughFileMenu(f, ui, sink);
				Project first = firstFrame.getProject(), second = secondFrame.getProject();
				assertSame(first, factory.findFromId(first.getUniqueId()));
				assertSame(second, factory.findFromId(second.getUniqueId()));
				var before = first.getTaskOutlineIterator().next();
				var after = second.getTaskOutlineIterator().next();
				assertSame(first, before.getOwningProject());
				assertSame(second, after.getOwningProject());
				assertTrue(first.isLocal() && second.isLocal() && first.isMaster() && second.isMaster());
				assertFalse(first.isOpenedAsSubproject() || second.isOpenedAsSubproject());
				var firstSession = first.getCollaborationSession();
				var secondSession = second.getCollaborationSession();
				if (mode.contains("xml")) {
					assertNotNull(first.getOpenedFileIdentity());
					assertNotNull(second.getOpenedFileIdentity());
					assertEquals(!mode.startsWith("xml-"), firstSession != null);
					assertEquals(!mode.endsWith("-xml"), secondSession != null);
					SwingUiDispatcher.callAndWait(() -> {
						first.getUndoController().clear();
						second.getUndoController().clear();
						var edge = addFromTaskInfo(before, after, false);
						assertSame(edge, before.getSuccessorList().findRight(after));
						assertSame(edge, after.getPredecessorList().findLeft(before));
						assertFalse(first.getUndoController().canUndo());
						assertTrue(second.getUndoController().canUndo());
						second.getUndoController().undo();
						assertNull(before.getSuccessorList().findRight(after));
						assertNull(after.getPredecessorList().findLeft(before));
						System.out.printf("REGISTERED_PROPERTIES mode=%s created=true sessions=%b,%b%n",
							mode, firstSession != null, secondSession != null);
						return null;
					});
					assertArrayEquals(firstBytes, Files.readAllBytes(source));
					assertArrayEquals(secondBytes, Files.readAllBytes(sink));
					return;
				}
				assertNotNull(firstSession);
				assertNotNull(secondSession);
				assertNotSame(firstSession, secondSession);
				if (mode.startsWith("history-observer-")) {
					exerciseObserverFailure(mode, f, secondFrame, before, after);
					assertArrayEquals(firstBytes, Files.readAllBytes(source));
					assertArrayEquals(secondBytes, Files.readAllBytes(sink));
					return;
				}
				if (mode.startsWith("history-saved-")) {
					exerciseSavedHistory(mode, f, ui, factory, firstFrame, secondFrame, before, after, sink);
					return;
				}
				if (mode.equals("history-cycle-redo")) {
					// This case tests cycle rejection, not polling contention. Keep both
					// sessions registered so foreground authorization still checks the live owners.
					stopScheduledPolling(firstSession);
					stopScheduledPolling(secondSession);
				}
				if (mode.startsWith("history-")) {
					exerciseHistory(mode, f, ui, factory, firstFrame, secondFrame, first, second, before, after, firstSession,
						secondSession, source, sink, firstBytes, secondBytes);
					return;
				}
				if (mode.startsWith("create-")) {
					var pending = SwingUiDispatcher.callAndWait(() ->
						TaskCommandGateway.captureCrossDocumentCreations(after, List.of(before), true).get(before));
					assertNotNull(pending);
					if (mode.equals("create-closed-predecessor"))
						closePredecessor(f, factory, firstFrame, first, second);
					if (mode.equals("create-save-as-successor"))
						saveAsSuccessor(f, factory, secondFrame, second, secondSession);
					exerciseCreation(mode, first, second, before, after, firstSession, secondSession, pending);
					assertArrayEquals(firstBytes, Files.readAllBytes(source));
					assertArrayEquals(secondBytes, Files.readAllBytes(sink));
					return;
				}
				// An actual Add retains both leases. Other Properties scenarios require
				// an existing edge with no leases, so seed those at the model boundary.
				var edge = SwingUiDispatcher.callAndWait(() -> mode.equals("already-owned")
					? addFromTaskInfo(before, after, false)
					: DependencyService.getInstance().newDependency(before, after, Kind.FS, 0L, this, second));
				assertSame(edge, before.getSuccessorList().findRight(after));
				assertSame(edge, after.getPredecessorList().findLeft(before));
				Project detached = mode.equals("wrong-model-session")
					? new ProjectMergeService().loadExternalProjectResult(source.toString()).getProject() : null;
				if (detached != null)
					detached.setOpenedFileIdentity(first.getOpenedFileIdentity()); // Same cached file, deliberately different actual model.
				var wrongBinding = detached == null ? null
					: new com.microproject.collaboration.CollaborationSession(detached, source.toString(), "wrong-model-control");
				var firstPeer = mode.equals("peer-predecessor")
					? new com.microproject.collaboration.CollaborationSession(first, source.toString(), "legitimate-test-peer-first") : null;
				var secondPeer = mode.startsWith("peer-successor")
					? new com.microproject.collaboration.CollaborationSession(second, sink.toString(), "legitimate-test-peer-second") : null;
				try {
					if (wrongBinding != null) {
						assertNotSame(first, detached);
						assertEquals(first.getOpenedFileIdentity(), wrongBinding.getBoundProjectFileIdentity());
						wrongBinding.start();
						assertTrue(wrongBinding.isActiveBindingFor(detached, first.getOpenedFileIdentity()));
						assertFalse(wrongBinding.isActiveBindingFor(first, first.getOpenedFileIdentity()));
						SwingUtilities.invokeAndWait(() -> first.setCollaborationSession(wrongBinding));
					}
					boolean bindAfterClose = mode.equals("bind-after-other-close");
					boolean disabledRemoval = mode.equals("disabled-link-removal");
					if (disabledRemoval) SwingUtilities.invokeAndWait(() -> edge.setDisabled(true));
					var originalDialog = bindAfterClose ? null : SwingUiDispatcher.callAndWait(() -> dependencyProperties(edge, second));
					if (firstPeer != null || secondPeer != null) {
						// These cases assert the precise owner, not the separate busy-lock path.
						// Drain schedulers before acquiring leases; the live sessions and their
						// on-disk ownership must remain intact throughout the test.
						stopScheduledPolling(firstSession);
						stopScheduledPolling(secondSession);
					}
					if (firstPeer != null) {
						firstPeer.start();
						stopScheduledPolling(firstPeer);
						assertTrue(firstPeer.tryAcquireTaskLock(before));
						assertEquals(Set.of(before.getUniqueId()), firstPeer.getLocalLocks());
					}
					if (secondPeer != null) {
						secondPeer.start();
						stopScheduledPolling(secondPeer);
						assertTrue(secondPeer.tryAcquireTaskLock(after));
						assertEquals(Set.of(after.getUniqueId()), secondPeer.getLocalLocks());
					}
					boolean owned = mode.equals("already-owned");
					boolean shouldApply = owned || mode.equals("obtain-both") || disabledRemoval;
					if (owned || mode.equals("peer-successor")) assertTrue(firstSession.tryAcquireTaskLock(before));
					if (owned) assertTrue(secondSession.tryAcquireTaskLock(after));
					if (!owned && !mode.equals("peer-successor")) {
						assertTrue(firstSession.getLocalLocks().isEmpty());
						assertTrue(secondSession.getLocalLocks().isEmpty());
					}
					if (mode.equals("closed-predecessor") || bindAfterClose) {
						closePredecessor(f, factory, firstFrame, first, second);
						assertTrue(SwingUiDispatcher.callAndWait(() -> com.microproject.model.dependency.DependencyService.getInstance()
							.getIncidentDependencies(after).stream().anyMatch(candidate -> candidate == edge)),
							"the still-live successor exposes this exact relationship to the normal Calendar Properties chooser");
					}
					var dialog = bindAfterClose ? SwingUiDispatcher.callAndWait(() -> dependencyProperties(edge, second)) : originalDialog;
					if (mode.equals("save-as-successor")) {
						saveAsSuccessor(f, factory, secondFrame, second, secondSession);
					}
					if (mode.equals("typed-change-after-bind")) SwingUiDispatcher.callAndWait(() -> {
						var lag = com.microproject.datatype.Duration.getInstance(1.23456D, com.microproject.datatype.TimeUnit.HOURS,
							first.getDurationDefaults());
						com.microproject.model.dependency.DependencyService.getInstance().setFields(edge, lag,
							com.microproject.model.dependency.DependencyType.Kind.FS, this);
						assertEquals(lag, edge.getLag());
						return null;
					});
					var originalOwners = List.of(Set.copyOf(firstSession.getLocalLocks()), Set.copyOf(secondSession.getLocalLocks()));
					if (firstPeer != null || secondPeer != null) SwingUtilities.invokeAndWait(() -> {});
					int warningsBefore = ui.alerts.errors.size();
					try (var pending = mode.equals("pending-close") ? secondSession.beginClosePreparation() : null) {
						if (mode.equals("pending-close")) assertNotNull(pending, "use the real successor close operation gate");
						SwingUiDispatcher.callAndWait(() -> {
							if (mode.equals("readonly-successor")) second.setReadOnly(true);
							first.getUndoController().clear();
							second.getUndoController().clear();
							long startFirst = first.getMutationState().revision(), startSecond = second.getMutationState().revision();
							var initialFirst = first.captureDirtyState();
							var initialSecond = second.captureDirtyState();
							long originalLag = edge.getLag();
							var box = (javax.swing.JComboBox<?>) com.microproject.ui.testsupport.HeadlessDialogPanels.get(dialog, "typeCombo");
							if (firstPeer != null || secondPeer != null) {
								assertTrue(invokeDependencyProperties(dialog, "bind", false), "an untouched dialog needs no task lease");
								assertEquals(startFirst, first.getMutationState().revision());
								assertEquals(startSecond, second.getMutationState().revision());
							}
							if (!disabledRemoval) box.setSelectedIndex(1);
							else {
								assertFalse(box.isEnabled(), "disabled cross-link type remains view-only");
								assertTrue(((javax.swing.JButton) com.microproject.ui.testsupport.HeadlessDialogPanels
									.get(dialog, "removeButton")).isEnabled(), "disabled but exact live link remains removable");
								assertTrue(invokeDependencyProperties(dialog, "bind", false), "read-only viewing may close with OK");
							}
							boolean edited = !disabledRemoval && invokeDependencyProperties(dialog, "bind", false);
							boolean removed = (disabledRemoval || !shouldApply) && invokeDependencyProperties(dialog, "removeDependency", null);
							// Synthetic files only: record realized state even if the historical route wrote.
							System.out.printf("REGISTERED_PROPERTIES mode=%s owners=%b,%b master=%b,%b taskKeys=%d,%d projectKeys=%d,%d external=%b edited=%b removed=%b revisionDelta=%d,%d history=%b,%b%n",
								mode, factory.findFromId(first.getUniqueId()) == first, factory.findFromId(second.getUniqueId()) == second,
								first.isMaster(), second.isMaster(), before.getProjectId(), after.getProjectId(), first.getUniqueId(), second.getUniqueId(),
								edge.isExternal(), edited, removed, first.getMutationState().revision() - startFirst,
								second.getMutationState().revision() - startSecond, first.getUndoController().canUndo(), second.getUndoController().canUndo());
							var kind = com.microproject.model.dependency.DependencyType.Kind.FS;
							if (disabledRemoval) {
								assertTrue(removed);
								assertNull(before.getSuccessorList().findRight(after));
								assertNull(after.getPredecessorList().findLeft(before));
								assertEquals(startFirst + 1, first.getMutationState().revision());
								assertEquals(startSecond + 1, second.getMutationState().revision());
								assertEquals(Set.of(before.getUniqueId()), firstSession.getLocalLocks());
								assertEquals(Set.of(after.getUniqueId()), secondSession.getLocalLocks());
								assertTrue(first.getUndoController().canUndo());
								assertFalse(second.getUndoController().canUndo());
								first.getUndoController().undo();
								assertFalse(first.getUndoController().canUndo());
								assertSame(edge, before.getSuccessorList().findRight(after));
								assertSame(edge, after.getPredecessorList().findLeft(before));
								assertEquals(kind, edge.getDependencyKind());
								assertEquals(originalLag, edge.getLag());
								assertTrue(edge.isDisabled());
								assertFalse(edge.isEffectiveForScheduling());
							} else if (shouldApply) {
								assertTrue(edited);
								assertEquals(com.microproject.model.dependency.DependencyType.Kind.SS, edge.getDependencyKind());
								assertEquals(originalLag, edge.getLag());
								assertEquals(startFirst + 1, first.getMutationState().revision());
								assertEquals(startSecond + 1, second.getMutationState().revision());
								assertTrue(first.getUndoController().canUndo());
								assertFalse(second.getUndoController().canUndo());
								first.getUndoController().undo();
								assertEquals(kind, edge.getDependencyKind());
								assertEquals(originalLag, edge.getLag());
								assertFalse(first.getUndoController().canUndo());
								first.getUndoController().redo();
								assertEquals(com.microproject.model.dependency.DependencyType.Kind.SS, edge.getDependencyKind());
								first.getUndoController().clear();
								long removalFirst = first.getMutationState().revision(), removalSecond = second.getMutationState().revision();
								assertTrue(invokeDependencyProperties(dependencyProperties(edge, second), "removeDependency", null));
								assertNull(before.getSuccessorList().findRight(after));
								assertNull(after.getPredecessorList().findLeft(before));
								assertEquals(removalFirst + 1, first.getMutationState().revision());
								assertEquals(removalSecond + 1, second.getMutationState().revision());
								assertFalse(second.getUndoController().canUndo());
								first.getUndoController().undo();
								assertSame(edge, before.getSuccessorList().findRight(after));
								assertSame(edge, after.getPredecessorList().findLeft(before));
								assertEquals(originalLag, edge.getLag());
								assertFalse(first.getUndoController().canUndo());
							} else {
								assertAll("denied modification holds both live documents still",
									() -> assertFalse(edited),
									() -> assertFalse(removed),
									() -> assertSame(edge, before.getSuccessorList().findRight(after)),
									() -> assertSame(edge, after.getPredecessorList().findLeft(before)),
									() -> assertEquals(kind, edge.getDependencyKind()),
									() -> assertEquals(originalLag, edge.getLag()),
									() -> assertEquals(startFirst, first.getMutationState().revision()),
									() -> assertEquals(startSecond, second.getMutationState().revision()),
									() -> assertEquals(initialFirst, first.captureDirtyState()),
									() -> assertEquals(initialSecond, second.captureDirtyState()),
									() -> assertFalse(first.getUndoController().canUndo() || second.getUndoController().canUndo()));
							}
							return null;
						});
					}
					assertEquals(shouldApply ? Set.of(before.getUniqueId()) : originalOwners.getFirst(), firstSession.getLocalLocks());
					assertEquals(shouldApply ? Set.of(after.getUniqueId()) : originalOwners.getLast(), secondSession.getLocalLocks());
					if (firstPeer != null || secondPeer != null) {
						Task denied = firstPeer != null ? before : after;
						var deniedSession = firstPeer != null ? firstSession : secondSession;
						String expectedWarning = com.microproject.i18n.Messages.format("Message.dependencyTaskLocked",
							denied.getName(), deniedSession.describeLockOwner(denied));
						assertEquals(List.of(expectedWarning, expectedWarning), ui.alerts.errors.subList(warningsBefore, ui.alerts.errors.size()));
					}
					if (firstPeer != null) assertEquals(Set.of(before.getUniqueId()), firstPeer.getLocalLocks());
					if (secondPeer != null) assertEquals(Set.of(after.getUniqueId()), secondPeer.getLocalLocks());
					if (wrongBinding != null) assertTrue(wrongBinding.getLocalLocks().isEmpty());
					assertArrayEquals(firstBytes, Files.readAllBytes(source));
					assertArrayEquals(secondBytes, Files.readAllBytes(sink));
				} finally {
					if (wrongBinding != null) {
						SwingUtilities.invokeAndWait(() -> first.setCollaborationSession(firstSession));
						wrongBinding.stop();
						detached.dispose();
					}
					if (secondPeer != null) secondPeer.stop();
					if (firstPeer != null) firstPeer.stop();
				}
			}
		}
	}

	private static void closePredecessor(Fixture f, ProjectFactory factory, DocumentFrame firstFrame, Project first,
			Project second) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			first.markSaved(); // The fixture explicitly discards temporary edits on Close.
			f.desktop.closeDocumentWindow(firstFrame);
		});
		TestAwait.awaitTrue(() -> SwingUiDispatcher.callAndWait(() ->
			factory.findFromId(first.getUniqueId()) == null && first.getCollaborationSession() == null
				&& !f.queue.hasExecutingJobs()), Duration.ofSeconds(15), "exact predecessor closes");
		assertSame(second, factory.findFromId(second.getUniqueId()));
	}

	private void saveAsSuccessor(Fixture f, ProjectFactory factory, DocumentFrame secondFrame, Project second,
			CollaborationSession secondSession) throws Exception {
		Path moved = root.resolve("Successor save as.mpo");
		UiServices.setFileChooserProvider((save, suggested, parent) -> {
			assertTrue(save);
			return moved.toString();
		});
		SwingUtilities.invokeAndWait(() -> f.desktop.setCurrentFrame(secondFrame));
		assertTrue(SwingUiDispatcher.callAndWait(() -> f.desktop.saveLocalProject(true)));
		TestAwait.awaitTrue(() -> SwingUiDispatcher.callAndWait(() ->
			moved.toString().equals(second.getFileName()) && second.getCollaborationSession() != null
				&& second.getCollaborationSession() != secondSession && !f.queue.hasExecutingJobs()),
			Duration.ofSeconds(15), "ordinary Save As rebinds the exact opened successor model");
		assertTrue(Files.isRegularFile(moved));
		assertSame(second, factory.findFromId(second.getUniqueId()));
	}

	private Dependency addFromTaskInfo(Task before, Task after, boolean fromPredecessor) throws Exception {
		var method = com.microproject.ui.dialog.TaskInformationDialog.class.getDeclaredMethod("createDependency",
			Task.class, Task.class, boolean.class, Kind.class, long.class, Object.class);
		method.setAccessible(true);
		try {
			return (Dependency) (fromPredecessor
				? method.invoke(null, before, after, false, Kind.SS, 3_600_420L, this)
				: method.invoke(null, after, before, true, Kind.FS, 0L, this));
		} catch (InvocationTargetException failure) {
			if (failure.getCause() instanceof InvalidAssociationException rejected) throw rejected;
			throw failure;
		}
	}

	// A synchronous save-state observer sees the tentative graph. A deferred observer sees a committed edit.
	private void exerciseObserverFailure(String mode, Fixture f, DocumentFrame owner, Task before, Task after) throws Exception {
		var first = before.getProject();
		var second = after.getProject();
		var left = first.getCollaborationSession();
		var right = second.getCollaborationSession();
		var history = owner.getUndoController();
		boolean redo = mode.endsWith("-redo");
		SwingUiDispatcher.callAndWait(() -> {
			f.desktop.setCurrentFrame(owner);
			history.clear();
			var pending = TaskCommandGateway.captureCrossDocumentCreations(after, List.of(before), true).get(before);
			assertNotNull(pending);
			Dependency created = null;
			for (boolean creating : List.of(true, false)) {
				boolean edgeDirty = created != null && created.isDirty();
				var original = before.getSuccessorList().findRight(after);
				var cleanA = first.captureDirtyState();
				var cleanB = second.captureDirtyState();
				var tasks = List.of(before.isDirty(), after.isDirty());
				var undoNames = history.getUndoNames(3);
				var redoNames = history.getRedoNames(3);
				long a = first.getMutationState().revision(), b = second.getMutationState().revision();
				for (var observed : List.of(first, second)) {
					expectDirtyFailure(observed, false, () -> {
						if (creating) pending.create(Kind.FS, 0L, this);
						else f.desktop.doUndoRedo(!redo);
					});
					assertSame(original, before.getSuccessorList().findRight(after));
					assertSame(original, after.getPredecessorList().findLeft(before));
					if (created != null) assertEquals(edgeDirty, created.isDirty());
					assertEquals(cleanA, first.captureDirtyState());
					assertEquals(cleanB, second.captureDirtyState());
					assertEquals(tasks, List.of(before.isDirty(), after.isDirty()));
					assertEquals(undoNames, history.getUndoNames(3));
					assertEquals(redoNames, history.getRedoNames(3));
					assertFalse(first.getUndoController().canUndo());
					assertEquals(a, first.getMutationState().revision());
					assertEquals(b, second.getMutationState().revision());
					assertTrue(left.getLocalLocks().isEmpty() && right.getLocalLocks().isEmpty());
				}
				if (creating) {
					created = addFromTaskInfo(before, after, false);
					if (redo) f.desktop.doUndoRedo(true);
					releaseFixtureLease(left, before);
					releaseFixtureLease(right, after);
					first.markSaved();
					second.markSaved();
				} else {
					expectDirtyFailure(second, true, () -> f.desktop.doUndoRedo(!redo));
					assertEquals(a + 1, first.getMutationState().revision());
					assertEquals(b + 1, second.getMutationState().revision());
					assertTrue(first.needsSaving() && second.needsSaving());
					assertSame(redo ? created : null, before.getSuccessorList().findRight(after));
					assertSame(before.getSuccessorList().findRight(after), after.getPredecessorList().findLeft(before));
					assertEquals(redo, history.canUndo());
					assertEquals(!redo, history.canRedo());
					assertEquals(Set.of(before.getUniqueId()), left.getLocalLocks());
					assertEquals(Set.of(after.getUniqueId()), right.getLocalLocks());
				}
			}
			return null;
		});
		System.out.printf("REGISTERED_PROPERTIES mode=%s rolledBack=true deferredRetained=true%n", mode);
	}

	private static void expectDirtyFailure(Project observed, boolean deferred, org.junit.jupiter.api.function.Executable change) {
		var failure = new IllegalStateException("dirty observer");
		var listener = new com.microproject.model.task.ProjectListener() {
			@Override public void nameChanged(com.microproject.model.task.ProjectEvent e) { }
			@Override public void groupDirtyChanged(com.microproject.model.task.ProjectEvent e) {
				if (!deferred) throw failure;
				com.microproject.transaction.ProjectMutationState.publishAfterAllScopes(() -> { throw failure; });
			}
		};
		observed.addProjectListener(listener);
		try { assertSame(failure, assertThrows(IllegalStateException.class, change)); }
		finally { observed.removeProjectListener(listener); }
	}

	// A clean successor must reach the ordinary Save prompt path: it owns the persisted predecessor link.
	private void exerciseSavedHistory(String mode, Fixture f, NativeOpenEnvironment ui, ProjectFactory factory,
			DocumentFrame firstFrame, DocumentFrame secondFrame, Task before, Task after, Path sink) throws Exception {
		var first = firstFrame.getProject();
		var second = secondFrame.getProject();
		boolean redo = mode.endsWith("-redo");
		boolean fromFirst = !redo;
		var owner = fromFirst ? firstFrame : secondFrame;
		String taskName = after.getName();
		var edge = SwingUiDispatcher.callAndWait(() -> {
			f.desktop.setCurrentFrame(owner);
			assertFalse(first.needsSaving() || second.needsSaving());
			var created = addFromTaskInfo(before, after, fromFirst);
			assertTrue(first.needsSaving() && second.needsSaving());
			if (redo) f.desktop.doUndoRedo(true);
			assertSame(redo ? null : created, after.getPredecessorList().findLeft(before));
			return created;
		});
		saveBoth(f, firstFrame, secondFrame);
		SwingUiDispatcher.callAndWait(() -> {
			f.desktop.setCurrentFrame(owner);
			assertFalse(first.needsSaving() || second.needsSaving());
			f.desktop.doUndoRedo(!redo);
			assertSame(redo ? edge : null, before.getSuccessorList().findRight(after));
			assertSame(redo ? edge : null, after.getPredecessorList().findLeft(before));
			assertTrue(first.needsSaving() && second.needsSaving());
			return null;
		});
		saveBoth(f, firstFrame, secondFrame);
		SwingUtilities.invokeAndWait(() -> f.desktop.closeDocumentWindow(secondFrame));
		TestAwait.awaitTrue(() -> SwingUiDispatcher.callAndWait(() ->
			factory.findFromId(second.getUniqueId()) == null && second.getCollaborationSession() == null
				&& !f.queue.hasExecutingJobs()), Duration.ofSeconds(15), "saved successor closes");
		ui.use(factory);
		var reopened = openThroughFileMenu(f, ui, sink).getProject();
		SwingUiDispatcher.callAndWait(() -> {
			assertNotSame(second, reopened);
			var rows = reopened.getTaskList().stream().filter(t -> taskName.equals(t.getName())).toList();
			assertEquals(1, rows.size());
			// This tests the presence of the saved link, not external endpoint identity restoration.
			assertEquals(redo ? 1 : 0, rows.getFirst().getPredecessorList().size());
			return null;
		});
		System.out.printf("REGISTERED_PROPERTIES mode=%s savedBoth=true reopenedLinks=%d%n", mode, redo ? 1 : 0);
	}

	private static void saveBoth(Fixture f, DocumentFrame firstFrame, DocumentFrame secondFrame) throws Exception {
		for (var frame : List.of(firstFrame, secondFrame)) {
			var project = frame.getProject();
			var session = project.getCollaborationSession();
			assertTrue(SwingUiDispatcher.callAndWait(() -> {
				f.desktop.setCurrentFrame(frame);
				assertTrue(project.needsSaving());
				return f.desktop.saveLocalProject(false);
			}));
			TestAwait.awaitTrue(() -> SwingUiDispatcher.callAndWait(() ->
				!project.needsSaving() && !f.queue.hasExecutingJobs()), Duration.ofSeconds(15), "ordinary Save");
			assertSame(session, project.getCollaborationSession());
		}
	}

	// Exercise both live File/Open owners through the actual desktop history handler, not just a model edit.
	private void exerciseHistory(String mode, Fixture f, NativeOpenEnvironment ui, ProjectFactory factory, DocumentFrame firstFrame,
			DocumentFrame secondFrame, Project first, Project second, Task before, Task after,
			CollaborationSession firstSession, CollaborationSession secondSession, Path source, Path sink,
			byte[] firstBytes, byte[] secondBytes) throws Exception {
		boolean redo = mode.endsWith("-redo");
		boolean close = mode.startsWith("history-close-");
		boolean move = mode.startsWith("history-move-");
		boolean retry = mode.startsWith("history-retry-");
		boolean dialog = mode.startsWith("history-retry-dialog-");
		boolean nameEdit = mode.startsWith("history-retry-name-");
		boolean drained = nameEdit && HISTORY_AUDIT.equals("drained");
		historyAudit(mode, "opened-both");
		if (drained) {
			assertFalse(SwingUtilities.isEventDispatchThread());
			stopScheduledPolling(firstSession);
			stopScheduledPolling(secondSession);
			historyAudit(mode, "both-automatic-pollers-drained-owners-still-live");
		}
		var feedback = SwingUiDispatcher.callAndWait(() -> new javax.swing.JLabel("before dialog"));
		var left = first.getUndoController();
		var right = second.getUndoController();
		var edge = SwingUiDispatcher.callAndWait(() -> {
			f.desktop.setCurrentFrame(secondFrame);
			assertTrue(f.desktop.isDocumentActive());
			assertSame(secondFrame, f.desktop.getCurrentFrame());
			assertSame(right, secondFrame.getUndoController());
			left.clear();
			right.clear();
			right.getEditSupport().postEdit(new javax.swing.undo.AbstractUndoableEdit() {
				@Override public String getPresentationName() { return "older edit"; }
			});
			if (mode.equals("history-edited-undo")) {
				right.beginUpdate();
				try {
					assertThrows(InvalidAssociationException.class, () -> addFromTaskInfo(before, after, false));
				} finally { right.endUpdate(); }
				assertTrue(firstSession.getLocalLocks().isEmpty() && secondSession.getLocalLocks().isEmpty());
				assertEquals(List.of("older edit"), right.getUndoNames(3));
			}
			historyAudit(mode, "before-link-creation");
			var created = addFromTaskInfo(before, after, false);
			historyAudit(mode, "after-link-creation");
			assertSame(created, before.getSuccessorList().findRight(after));
			assertSame(created, after.getPredecessorList().findLeft(before));
			assertEquals(Set.of(before.getUniqueId()), firstSession.getLocalLocks());
			assertEquals(Set.of(after.getUniqueId()), secondSession.getLocalLocks());
			assertFalse(left.canUndo());
			assertEquals(List.of("DependencyCreation", "older edit"), right.getUndoNames(3));
			if (redo) {
				f.desktop.doUndoRedo(true);
				assertNull(before.getSuccessorList().findRight(after));
				assertNull(after.getPredecessorList().findLeft(before));
				assertEquals(List.of("older edit"), right.getUndoNames(3));
				assertEquals(List.of("DependencyCreation"), right.getRedoNames(3));
			}
			if (mode.equals("history-readonly-undo")) first.setReadOnly(true);
			if (mode.equals("history-project-id-redo")) {
				assertTrue(created.isExternal());
				before.setProjectId(after.getProjectId());
				assertFalse(created.isExternal());
			}
			if (mode.equals("history-cycle-redo"))
				addFromTaskInfo(after, before, false); // The other document added the reverse arc.
			if (mode.equals("history-conflict-redo"))
				addFromTaskInfo(before, after, true); // Same endpoints but an independent SS edge.
			if (mode.equals("history-edited-undo")) {
				var bound = TaskCommandGateway.captureCrossDocumentDependency(first, created);
				assertTrue(TaskCommandGateway.applyCrossDocumentDependencyProperties(bound, Kind.SS, 3_600_420L, false, this));
			}
			return created;
		});
		if (close) closePredecessor(f, factory, firstFrame, first, second);
		if (move) saveAsSuccessor(f, factory, secondFrame, second, secondSession);
		Path moved = move ? Path.of(second.getFileName()) : null;
		byte[] movedBefore = move ? Files.readAllBytes(moved) : null;
		var current = second.getCollaborationSession();
		assertTrue(current.isActiveBindingFor(second, second.getOpenedFileIdentity()));
		if (move) assertNotSame(secondSession, current);
		if (retry) {
			// Let a real peer take one lease without changing either model or its live session.
			// Also cover compensating the first newly acquired lease when the second is refused.
			releaseFixtureLease(firstSession, before);
			if (!redo) releaseFixtureLease(secondSession, after);
		}
		boolean lockFirst = retry && redo;
		Task blocked = lockFirst ? before : after;
		Path file = lockFirst ? source : move ? moved : sink;
		Project peerModel = retry || mode.equals("history-move-peer-redo")
			? new ProjectMergeService().loadExternalProjectResult(file.toString()).getProject() : null;
		if (retry || mode.equals("history-move-peer-redo")) assertNotNull(peerModel);
		var peer = peerModel == null ? null : new CollaborationSession(peerModel, file.toString(), "history-peer");
		try {
			if (peer != null) {
				assertNotSame(peerModel, blocked.getProject());
				var peerTask = peerModel.getTaskList().stream().filter(t -> t.getUniqueId() == blocked.getUniqueId())
					.findFirst().orElseThrow();
				assertEquals(blocked.getName(), peerTask.getName());
				assertFalse(peerTask.isExternal());
				peer.start();
				if (drained) stopScheduledPolling(peer);
				assertTrue(peer.tryAcquireTaskLock(peerTask));
				historyAudit(mode, "peer-lease-acquired task=" + blocked.getUniqueId());
				if (drained) assertTrue(historyAuditLeaseOwner(file, blocked.getUniqueId()).startsWith("\"history-peer#"),
					"temporary MPO sidecar must independently identify the deliberate peer");
				assertFalse((lockFirst ? firstSession : current).getLocalLocks().contains(blocked.getUniqueId()));
			}
			SwingUiDispatcher.callAndWait(() -> {
				f.desktop.setCurrentFrame(secondFrame);
				assertTrue(f.desktop.isDocumentActive());
				assertSame(secondFrame, f.desktop.getCurrentFrame());
				assertSame(right, secondFrame.getUndoController());
				assertSame(second, factory.findFromId(second.getUniqueId()));
				assertSame(close ? null : first, factory.findFromId(first.getUniqueId()));
				var outgoing = before.getSuccessorList().findRight(after);
				var incoming = after.getPredecessorList().findLeft(before);
				var reverse = after.getSuccessorList().findRight(before);
				if (mode.equals("history-conflict-redo")) {
					assertNotNull(outgoing);
					assertNotSame(edge, outgoing);
				} else assertSame(redo ? null : edge, outgoing);
				assertSame(outgoing, incoming);
				if (mode.equals("history-cycle-redo")) assertNotNull(reverse);
				if (mode.equals("history-edited-undo")) {
					assertEquals(Kind.SS, edge.getDependencyKind());
					assertEquals(3_600_420L, edge.getLag());
				}
				var kind = edge.getDependencyKind();
				long lag = edge.getLag();
				var priorLeft = left.getUndoNames(3);
				var undo = right.getUndoNames(3);
				var redoNames = right.getRedoNames(3);
				assertEquals(List.of("DependencyCreation"), redo ? redoNames : undo.subList(0, 1));
				assertTrue(undo.contains("older edit"));
				long a = first.getMutationState().revision(), b = second.getMutationState().revision();
				var dirtyFlags = List.of(before.isDirty(), after.isDirty(), edge.isDirty());
				var cleanFirst = first.captureDirtyState();
				var cleanSecond = second.captureDirtyState();
				var locksA = Set.copyOf(firstSession.getLocalLocks());
				var locksB = Set.copyOf(current.getLocalLocks());
				String otherStatus = close ? null : status(firstFrame);
				String expected = Messages.getString(retry ? "Message.dependencyHistoryLocked" : "Message.dependencyHistoryBlocked");
				assertFalse(expected.startsWith("!"));
				secondFrame.showStatusMessage("before history");
				if (close || retry) {
					// A raw controller replay has no UI owner; the CCPM dialog has its own shortcut and label.
					historyAudit(mode, "before-raw-refused-history");
					if (redo) right.redo();
					else right.undo();
					historyAudit(mode, "after-raw-refused-history");
					assertFalse(replayInStatusDialog(second, !redo, feedback));
					assertEquals(expected, feedback.getText());
					assertEquals("before history", status(secondFrame));
				}
				if (close) historyShortcut(f.desktop, redo);
				else f.desktop.doUndoRedo(!redo);
				assertEquals(expected, status(secondFrame));
				if (!close) assertEquals(otherStatus, status(firstFrame));
				assertSame(outgoing, before.getSuccessorList().findRight(after));
				assertSame(incoming, after.getPredecessorList().findLeft(before));
				assertSame(reverse, after.getSuccessorList().findRight(before));
				assertSame(reverse, before.getPredecessorList().findLeft(after));
				assertEquals(kind, edge.getDependencyKind());
				assertEquals(lag, edge.getLag());
				assertEquals(undo, right.getUndoNames(3));
				assertEquals(redoNames, right.getRedoNames(3));
				assertEquals(priorLeft, left.getUndoNames(3));
				assertEquals(a, first.getMutationState().revision());
				assertEquals(b, second.getMutationState().revision());
				assertEquals(dirtyFlags, List.of(before.isDirty(), after.isDirty(), edge.isDirty()));
				assertEquals(cleanFirst, first.captureDirtyState());
				assertEquals(cleanSecond, second.captureDirtyState());
				historyAudit(mode, "checking-compensation localFirst=" + firstSession.getLocalLocks()
					+ " localSecond=" + current.getLocalLocks());
				assertEquals(locksA, firstSession.getLocalLocks());
				assertEquals(locksB, current.getLocalLocks());
				if (peer != null) assertEquals(Set.of(blocked.getUniqueId()), peer.getLocalLocks());
				if (move && peer == null && !redo) {
					right.getEditSupport().postEdit(new javax.swing.undo.AbstractUndoableEdit() {
						@Override public String getPresentationName() { return "recent edit"; }
					});
					Object factoryUI = f.desktop.getMenuManager().getRibbonFactory();
					var historyMenu = (com.microproject.ui.ribbon.RibbonDropDownSource)
						accessField(factoryUI.getClass(), "dropDownSource").get(factoryUI);
					String command = "RibbonTopBarUndo";
					assertEquals(List.of("recent edit", "DependencyCreation", "older edit"), historyMenu.popupEntries(command));
					f.desktop.setMeAsLastGraphicManager();
					int priorCommands = GraphicManager.getHistory().size();
					secondFrame.showStatusMessage("before menu");
					historyMenu.selectPopupEntry(command, 2);
					assertEquals(priorCommands + 2, GraphicManager.getHistory().size(), "do not repeat a refused step");
					assertEquals(expected, status(secondFrame));
					assertEquals(otherStatus, status(firstFrame));
					assertEquals(undo, right.getUndoNames(3));
					assertEquals(List.of("recent edit"), right.getRedoNames(3));
					assertSame(edge, before.getSuccessorList().findRight(after));
					assertSame(edge, after.getPredecessorList().findLeft(before));
				}
				return null;
			});
		} finally {
			if (peer != null) {
				historyAudit(mode, "before-peer-stop");
				peer.stop();
				historyAudit(mode, "after-peer-stop-return");
				if (drained) {
					var wait = CollaborationSession.class.getDeclaredMethod("awaitStopFinalizationForTests");
					wait.setAccessible(true);
					wait.invoke(peer);
					assertEquals("", historyAuditLeaseOwner(file, blocked.getUniqueId()),
						"peer lease must actually be absent from disk after stop");
					historyAudit(mode, "peer-finalized-sidecar-lease-absent");
				}
			}
		}
		if (nameEdit) {
			if (drained) historyAuditBusyNameEditor(mode, ui, f.desktop, firstFrame, secondFrame, first, second,
				before, after, left, right, source, sink, firstBytes, secondBytes);
			historyAudit(mode, "before-positive-name-edit");
			int beforePositiveAlerts = ui.alerts.errors.size();
			// A new cell edit discards an outstanding Redo, but does not discard a deeper Undo.
			SwingUiDispatcher.callAndWait(() -> {
				commitTaskName(f.desktop, secondFrame, "ordinary edit");
				historyAudit(mode, "name-commit-succeeded");
				if (drained) {
					assertEquals("ordinary edit", historyAuditNameCell(secondFrame).displayed());
					assertEquals("Exact predecessor", historyAuditNameCell(firstFrame).displayed());
				}
				assertFalse(right.canRedo());
				if (!redo) f.desktop.doUndoRedo(true); // a different step must not resolve the refused Undo
				assertEquals(!redo, right.getUndoNames(3).contains("DependencyCreation"));
				if (drained) {
					assertEquals(redo ? "ordinary edit" : "Exact successor", historyAuditNameCell(secondFrame).displayed());
					assertEquals(redo ? "ordinary edit" : "Exact successor", after.getName());
					assertEquals("Exact predecessor", before.getName());
					assertSame(redo ? null : edge, before.getSuccessorList().findRight(after));
					assertSame(redo ? null : edge, after.getPredecessorList().findLeft(before));
					assertFalse(left.canUndo());
				}
				historyAudit(mode, "name-history-passed");
				return null;
			});
			SwingUiDispatcher.callAndWait(() -> {
				String locked = Messages.getString("Message.dependencyHistoryLocked");
				assertEquals(redo ? "before history" : locked, status(secondFrame));
				assertEquals(redo ? "before dialog" : locked, feedback.getText());
				if (drained) assertEquals(beforePositiveAlerts, ui.alerts.errors.size(),
					"the one positive cell edit/history route must not emit a collaboration warning");
				return null;
			});
		} else if (retry) SwingUiDispatcher.callAndWait(() -> {
			String otherStatus = status(firstFrame);
			if (dialog) {
				if (redo) secondFrame.statusBar.clearMessageIfEquals("before history");
				assertTrue(replayInStatusDialog(second, !redo, feedback));
			} else {
				if (redo) secondFrame.showStatusMessage("new notice");
				else feedback.setText("later dialog notice");
				f.desktop.doUndoRedo(!redo);
			}
			assertEquals(!redo ? "before history" : dialog ? Messages.getString("StatusBar.Ready") : "new notice",
				status(secondFrame));
			assertEquals(!dialog && !redo ? "later dialog notice" : "before dialog", feedback.getText());
			assertEquals(otherStatus, status(firstFrame));
			assertSame(redo ? edge : null, before.getSuccessorList().findRight(after));
			assertSame(redo ? edge : null, after.getPredecessorList().findLeft(before));
			assertEquals(redo ? List.of("DependencyCreation", "older edit") : List.of("older edit"), right.getUndoNames(3));
			assertEquals(redo ? List.of() : List.of("DependencyCreation"), right.getRedoNames(3));
			assertEquals(Set.of(before.getUniqueId()), firstSession.getLocalLocks());
			assertEquals(Set.of(after.getUniqueId()), current.getLocalLocks());
			return null;
		});
		assertArrayEquals(firstBytes, Files.readAllBytes(source));
		assertArrayEquals(secondBytes, Files.readAllBytes(sink));
		if (move) assertArrayEquals(movedBefore, Files.readAllBytes(moved));
		historyAudit(mode, "both-original-MPOs-byte-identical");
		System.out.printf("REGISTERED_PROPERTIES mode=%s refused=true olderIntact=true retryApplied=%b filesUnchanged=true%n", mode, retry && !nameEdit);
	}

	private static void historyAudit(String mode, String phase) {
		if (!mode.startsWith("history-retry-name-") || HISTORY_AUDIT.isEmpty()) return;
		System.out.printf("HISTORY_AUDIT mode=%s lane=%s thread=%s nano=%d phase=%s%n",
			mode, HISTORY_AUDIT, Thread.currentThread().getName(), System.nanoTime(), phase);
	}

	private static String historyAuditLeaseOwner(Path file, long taskId) throws IOException {
		var sidecar = CollaborationMetadataStore.buildSidecarFile(file.toFile()).toPath();
		var tree = tools.jackson.databind.json.JsonMapper.builder().build().readTree(Files.readAllBytes(sidecar));
		var owner = tree.path("locks").path(Long.toString(taskId)).path("ownerKey");
		return owner.isMissingNode() || owner.isNull() ? "" : owner.toString();
	}

	private record HistoryAuditCell(com.microproject.ui.view.spreadsheet.SpreadSheet sheet, int row, int column) {
		String displayed() {
			var cell = sheet.prepareRenderer(sheet.getCellRenderer(row, column), row, column);
			return assertInstanceOf(NameCellComponent.class, cell, "task Name cell renderer").getText();
		}
	}

	private static HistoryAuditCell historyAuditNameCell(DocumentFrame frame) {
		var project = frame.getProject();
		var task = project.getTaskOutlineIterator().next();
		var sheet = frame.getTopSpreadSheet();
		int row = sheet.taskNodeToViewRow(project.getTaskModel().search(task));
		assertTrue(row >= 0, "fixture task must have a displayed row");
		for (int col = 0; col < sheet.getColumnCount(); col++)
			if (sheet.isNameFieldColumn(col)) return new HistoryAuditCell(sheet, row, col);
		return fail("fixture Name column is not displayed");
	}

	private static void historyAuditBusyNameEditor(String mode, NativeOpenEnvironment ui, GraphicManager desktop,
			DocumentFrame firstFrame, DocumentFrame secondFrame, Project first, Project second, Task before, Task after,
			DataFactoryUndoController left, DataFactoryUndoController right, Path source, Path sink,
			byte[] firstBytes, byte[] secondBytes) throws Exception {
		assertFalse(SwingUtilities.isEventDispatchThread());
		var entered = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		var contender = new java.util.concurrent.FutureTask<Void>(() -> {
			new CollaborationMetadataStore(sink.toFile()).withLockedMetadata(metadata -> {
				entered.countDown();
				try {
					assertTrue(release.await(10, TimeUnit.SECONDS), "negative-control metadata reader must be released");
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
					throw new IllegalStateException(interrupted);
				}
				return null; // read-only, no task lease or fixture data mutation
			});
			return null;
		});
		Thread.ofPlatform().daemon().name("audit-occupied-metadata-read").start(contender);
		int warningIndex = ui.alerts.errors.size();
		try {
			assertTrue(entered.await(10, TimeUnit.SECONDS), "negative-control metadata reader holds the same sidecar");
			historyAudit(mode, "negative-metadata-monitor-held");
			SwingUiDispatcher.callAndWait(() -> {
				assertSame(secondFrame, desktop.getCurrentFrame());
				assertSame(right, secondFrame.getUndoController());
				var cell = historyAuditNameCell(secondFrame);
				assertEquals("Exact successor", cell.displayed());
				assertEquals("Exact predecessor", historyAuditNameCell(firstFrame).displayed());
				var prevRightUndo = right.getUndoNames(3);
				var prevRightRedo = right.getRedoNames(3);
				var prevLeftUndo = left.getUndoNames(3);
				var prevLeftRedo = left.getRedoNames(3);
				var prevFirst = first.captureDirtyState();
				var prevSecond = second.captureDirtyState();
				var prevIncoming = after.getPredecessorList().findLeft(before);
				var prevOutgoing = before.getSuccessorList().findRight(after);
				assertFalse(cell.sheet().editCellAt(cell.row(), cell.column()), "known occupied metadata must reject once");
				assertFalse(cell.sheet().isEditing());
				assertEquals("Exact successor", cell.displayed());
				assertEquals("Exact successor", after.getName());
				assertEquals("Exact predecessor", before.getName());
				assertEquals(prevRightUndo, right.getUndoNames(3));
				assertEquals(prevRightRedo, right.getRedoNames(3));
				assertEquals(prevLeftUndo, left.getUndoNames(3));
				assertEquals(prevLeftRedo, left.getRedoNames(3));
				assertEquals(prevFirst, first.captureDirtyState());
				assertEquals(prevSecond, second.captureDirtyState());
				assertSame(prevIncoming, after.getPredecessorList().findLeft(before));
				assertSame(prevOutgoing, before.getSuccessorList().findRight(after));
				return null;
			});
		} finally {
			release.countDown();
			contender.get(10, TimeUnit.SECONDS);
		}
		SwingUiDispatcher.callAndWait(() -> {
			assertEquals(List.of("Cannot edit because the collaboration lock is busy. Please try again."),
				ui.alerts.errors.subList(warningIndex, ui.alerts.errors.size()));
			return null;
		});
		assertArrayEquals(firstBytes, Files.readAllBytes(source));
		assertArrayEquals(secondBytes, Files.readAllBytes(sink));
		historyAudit(mode, "negative-rejected-exact-warning-no-editor-or-file-change-monitor-joined");
	}

	private static boolean replayInStatusDialog(Project project, boolean undo, javax.swing.JLabel feedback) throws Exception {
		var replay = com.microproject.ui.dialog.CriticalChainStatusDialogBox.class.getDeclaredMethod(
			"replayHistory", Project.class, boolean.class, com.microproject.ui.view.views.CriticalChainBufferChartPanel.class,
			javax.swing.JLabel.class);
		replay.setAccessible(true);
		return (boolean) replay.invoke(null, project, undo, null, feedback);
	}

	private static String status(DocumentFrame frame) {
		return ((javax.swing.JLabel) frame.statusBar.getComponent(2)).getText();
	}

	private static void historyShortcut(GraphicManager desktop, boolean redo) {
		var input = new javax.swing.InputMap();
		var actions = new javax.swing.ActionMap();
		desktop.applyMicrosoftShortcuts(input, actions);
		var stroke = javax.swing.KeyStroke.getKeyStroke(redo ? java.awt.event.KeyEvent.VK_Y : java.awt.event.KeyEvent.VK_Z,
			java.awt.event.InputEvent.CTRL_DOWN_MASK);
		var action = actions.get(input.get(stroke));
		assertNotNull(action);
		assertTrue(action.isEnabled());
		action.actionPerformed(new java.awt.event.ActionEvent(desktop, java.awt.event.ActionEvent.ACTION_PERFORMED,
			redo ? "redo" : "undo"));
	}

	private static void stopScheduledPolling(CollaborationSession session) throws Exception {
		var field = CollaborationSession.class.getDeclaredField("poller");
		field.setAccessible(true);
		var scheduler = (java.util.concurrent.ScheduledExecutorService) field.get(session);
		assertNotNull(scheduler, "session must still be started");
		scheduler.shutdown();
		assertTrue(scheduler.awaitTermination(10, TimeUnit.SECONDS), "scheduled collaboration polling must be drained");
	}

	private static void releaseFixtureLease(CollaborationSession session, Task task) throws Exception {
		var field = CollaborationSession.class.getDeclaredField("lockManager");
		field.setAccessible(true);
		((com.microproject.collaboration.TaskLockManager) field.get(session)).release(task.getUniqueId());
		assertTrue(session.getLocalLocks().isEmpty());
	}

	private void exerciseCreation(String mode, Project first, Project second, Task before, Task after,
			CollaborationSession firstSession, CollaborationSession secondSession,
			TaskCommandGateway.CrossDocumentCreation pending) throws Exception {
		boolean sourceLocked = mode.equals("create-peer-predecessor");
		boolean preowned = mode.equals("create-peer-preowned");
		boolean reverse = mode.equals("create-from-predecessor");
		boolean success = reverse || mode.equals("create-unlocked");
		Task denied = sourceLocked ? before : after;
		Project blocked = sourceLocked ? first : second;
		var peer = mode.startsWith("create-peer-")
			? new CollaborationSession(blocked, blocked.getFileName(), "legitimate-create-peer") : null;
		try {
			if (peer != null) {
				peer.start();
				assertTrue(peer.tryAcquireTaskLock(denied));
			}
			if (preowned) assertTrue(firstSession.tryAcquireTaskLock(before));
			SwingUiDispatcher.callAndWait(() -> {
				var opposing = mode.equals("create-cycle")
					? DependencyService.getInstance().newDependency(after, before, Kind.FS, 0L, this, first) : null;
				var left = first.getUndoController();
				var right = second.getUndoController();
				left.clear();
				right.clear();
				if (preowned) {
					left.getEditSupport().postEdit(new javax.swing.undo.AbstractUndoableEdit() {
						@Override public String getPresentationName() { return "existing Undo"; }
					});
					right.getEditSupport().postEdit(new javax.swing.undo.AbstractUndoableEdit() {
						@Override public String getPresentationName() { return "existing Redo"; }
					});
					right.undo();
				}
				long a = first.getMutationState().revision(), b = second.getMutationState().revision();
				var cleanFirst = first.captureDirtyState();
				var cleanSecond = second.captureDirtyState();
				if (success) {
					// A native file with a temporarily missing session must not revert to legacy Add.
					first.setCollaborationSession(null);
					try {
						assertThrows(InvalidAssociationException.class, () -> addFromTaskInfo(before, after, reverse));
						assertFalse(left.canUndo() || right.canUndo());
						assertTrue(firstSession.getLocalLocks().isEmpty() && secondSession.getLocalLocks().isEmpty());
					} finally {
						first.setCollaborationSession(firstSession);
					}
					var edge = addFromTaskInfo(before, after, reverse);
					var owner = reverse ? left : right;
					var other = reverse ? right : left;
					assertSame(edge, before.getSuccessorList().findRight(after));
					assertSame(edge, after.getPredecessorList().findLeft(before));
					assertEquals(reverse ? Kind.SS : Kind.FS, edge.getDependencyKind());
					assertEquals(reverse ? 3_600_420L : 0L, edge.getLag());
					assertSame(edge, pending.create(edge.getDependencyKind(), edge.getLag(), this));
					assertThrows(InvalidAssociationException.class, () -> pending.create(Kind.FF, 0L, this));
					assertEquals(a + 1, first.getMutationState().revision());
					assertEquals(b + 1, second.getMutationState().revision());
					assertEquals(Set.of(before.getUniqueId()), firstSession.getLocalLocks());
					assertEquals(Set.of(after.getUniqueId()), secondSession.getLocalLocks());
					assertFalse(other.canUndo());
					assertTrue(owner.canUndo());
					owner.undo();
					assertFalse(owner.canUndo());
					assertNull(before.getSuccessorList().findRight(after));
					assertNull(after.getPredecessorList().findLeft(before));
					owner.redo();
					assertSame(edge, before.getSuccessorList().findRight(after));
					assertSame(edge, after.getPredecessorList().findLeft(before));
					assertEquals(reverse ? 3_600_420L : 0L, edge.getLag());
				} else {
					if (opposing != null) {
						assertThrows(InvalidAssociationException.class, () -> pending.create(Kind.FS, 0L, this));
						assertSame(opposing, after.getSuccessorList().findRight(before));
						assertSame(opposing, before.getPredecessorList().findLeft(after));
					} else if (peer == null) {
						var failure = assertThrows(InvalidAssociationException.class, () -> pending.create(Kind.FS, 0L, this));
						assertEquals(Messages.getString("Message.dependencyChangedWhileEditing"), failure.getMessage());
						assertTrue(second.getCollaborationSession().getLocalLocks().isEmpty());
					} else {
						var failure = assertThrows(InvalidAssociationException.class, () -> addFromTaskInfo(before, after, false));
						assertEquals(Messages.format("Message.dependencyTaskLocked", denied.getName(),
							blocked.getCollaborationSession().describeLockOwner(denied)), failure.getMessage());
						assertEquals(Set.of(denied.getUniqueId()), peer.getLocalLocks());
					}
					assertNull(before.getSuccessorList().findRight(after));
					assertNull(after.getPredecessorList().findLeft(before));
					assertEquals(preowned ? List.of("existing Undo") : List.of(), left.getUndoNames(2));
					assertEquals(preowned ? List.of("existing Redo") : List.of(), right.getRedoNames(2));
					assertFalse(left.canRedo() || right.canUndo());
					assertEquals(a, first.getMutationState().revision());
					assertEquals(b, second.getMutationState().revision());
					assertEquals(cleanFirst, first.captureDirtyState());
					assertEquals(cleanSecond, second.captureDirtyState());
					assertEquals(preowned ? Set.of(before.getUniqueId()) : Set.of(), firstSession.getLocalLocks());
					assertTrue(secondSession.getLocalLocks().isEmpty());
				}
				System.out.printf("REGISTERED_PROPERTIES mode=%s created=%b leases=%s,%s%n", mode,
					before.getSuccessorList().findRight(after) != null, firstSession.getLocalLocks(), secondSession.getLocalLocks());
				return null;
			});
		} finally {
			if (peer != null) peer.stop();
		}
	}

	private static com.microproject.ui.dialog.DependencyDialog dependencyProperties(
			com.microproject.model.dependency.Dependency edge, Project owner) throws ReflectiveOperationException {
		var dialog = com.microproject.ui.testsupport.HeadlessDialogPanels.allocate(com.microproject.ui.dialog.DependencyDialog.class);
		com.microproject.ui.testsupport.HeadlessDialogPanels.set(dialog, "dependency", edge);
		com.microproject.ui.testsupport.HeadlessDialogPanels.set(dialog, "commandProject", owner);
		com.microproject.ui.testsupport.HeadlessDialogPanels.set(dialog, "preLabel", new javax.swing.JLabel());
		com.microproject.ui.testsupport.HeadlessDialogPanels.set(dialog, "sucLabel", new javax.swing.JLabel());
		com.microproject.ui.testsupport.HeadlessDialogPanels.set(dialog, "lagTextField", new javax.swing.JTextField());
		com.microproject.ui.testsupport.HeadlessDialogPanels.set(dialog, "removeButton", new javax.swing.JButton());
		String fs = com.microproject.model.dependency.DependencyType.mapValueToString(com.microproject.model.dependency.DependencyType.FS);
		String ss = com.microproject.model.dependency.DependencyType.mapValueToString(com.microproject.model.dependency.DependencyType.SS);
		com.microproject.ui.testsupport.HeadlessDialogPanels.set(dialog, "typeCombo", new javax.swing.JComboBox<>(new String[] {fs, ss}));
		assertTrue(invokeDependencyProperties(dialog, "bind", true));
		return dialog;
	}

	private static boolean invokeDependencyProperties(com.microproject.ui.dialog.DependencyDialog dialog,
			String methodName, Boolean flag) throws ReflectiveOperationException {
		var method = flag == null ? dialog.getClass().getDeclaredMethod(methodName)
			: dialog.getClass().getDeclaredMethod(methodName, boolean.class);
		method.setAccessible(true);
		return (Boolean) (flag == null ? method.invoke(dialog) : method.invoke(dialog, flag));
	}

	private static String writeSeed(Path file, String projectName, String taskName, long storedId) throws Exception {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool(projectName, undo), undo);
		project.initialize(false, false);
		project.setName(projectName);
		project.setUniqueId(storedId);
		project.createScriptedTask().setName(taskName);
		try (var output = Files.newOutputStream(file)) {
			if (CollaborationMetadataStore.isMpoCollaborationCandidate(file.toString()))
				assertTrue(new MpoFileImporter().saveProject(project, output), "real native MPO fixture");
			else
				assertTrue(new com.microproject.exchange.MicrosoftImporter().saveProject(project, output), "real XML fixture");
		}
		return project.getDocumentId();
	}

	private static DocumentFrame openThroughFileMenu(Fixture f, NativeOpenEnvironment ui, Path source) throws Exception {
		assertTrue(ui.selection.compareAndSet(null, source));
		SwingUtilities.invokeAndWait(f.desktop::openLocalProject);
		TestAwait.awaitTrue(() -> SwingUiDispatcher.callAndWait(() -> {
			DocumentFrame view = f.desktop.findFrameForProjectFile(source.toString());
			return view != null && (!CollaborationMetadataStore.isMpoCollaborationCandidate(source.toString())
					|| view.getProject().getCollaborationSession() != null)
				&& view.getTopSpreadSheet() != null && !f.queue.hasExecutingJobs();
		}), Duration.ofSeconds(15), "ordinary File/Open of " + source.getFileName());
		assertNull(ui.selection.get(), "the genuine File/Open path must consume the chooser result");
		return SwingUiDispatcher.callAndWait(() -> f.desktop.findFrameForProjectFile(source.toString()));
	}

	private static void editTaskName(GraphicManager manager, DocumentFrame frame, String edit) {
		assertFalse(frame.getProject().needsSaving(), "native Open must start clean");
		commitTaskName(manager, frame, edit);
	}

	private static void commitTaskName(GraphicManager manager, DocumentFrame frame, String edit) {
		manager.setCurrentFrame(frame);
		var project = frame.getProject();
		assertSame(frame, manager.getCurrentFrame());
		var task = project.getTaskOutlineIterator().next();
		var sheet = frame.getTopSpreadSheet();
		int row = sheet.taskNodeToViewRow(project.getTaskModel().search(task));
		int column = -1;
		for (int i = 0; i < sheet.getColumnCount(); i++) {
			if (sheet.isNameFieldColumn(i)) { column = i; break; }
		}
		assertTrue(row >= 0 && column >= 0 && sheet.editCellAt(row, column), "start the real task-name cell editor");
		var editor = assertInstanceOf(NameCellComponent.class, sheet.getEditorComponent());
		assertInstanceOf(JTextComponent.class, editor.getTextComponent()).setText(edit);
		assertTrue(sheet.getCellEditor().stopCellEditing(), "commit through the live task table");
		assertEquals(edit, task.getName());
		assertTrue(project.needsSaving(), "the UI edit must actually mark its own project dirty");
	}

	private static final class NativeOpenEnvironment implements AutoCloseable {
		final Field globalFactory = accessField(ProjectFactory.class, "projectFactory");
		final Object previousFactory = globalFactory.get(null);
		final AlertPresenter previousAlert = (AlertPresenter) readStatic(Alert.class, "presenter");
		final UiServices.FileChooserProvider previousChooser = UiServices.getFileChooserProvider();
		final boolean previousClient = Environment.isClientSide();
		final boolean previousLook = Environment.isNewLook();
		final boolean previousBatch = Environment.isBatchMode();
		final AtomicReference<Path> selection = new AtomicReference<>();
		final RecordingOpenAlerts alerts = new RecordingOpenAlerts();

		NativeOpenEnvironment() throws ReflectiveOperationException { }

		void use(ProjectFactory factory) throws ReflectiveOperationException {
			globalFactory.set(null, factory);
			Alert.setPresenter(alerts);
			Environment.setClientSide(true);
			Environment.setNewLook(true);
			Environment.setBatchMode(false);
			UiServices.setFileChooserProvider((save, suggested, parent) -> {
				assertFalse(save, "the only simulated user action is choosing an existing file to open");
				return assertNotNullPath(selection.getAndSet(null)).toString();
			});
		}

		private static Path assertNotNullPath(Path path) {
			assertNotNull(path, "no undeclared chooser interaction in this fixture");
			return path;
		}

		@Override public void close() throws ReflectiveOperationException {
			try {
				globalFactory.set(null, previousFactory);
			} finally {
				UiServices.setFileChooserProvider(previousChooser);
				Alert.setPresenter(previousAlert);
				Environment.setClientSide(previousClient);
				Environment.setNewLook(previousLook);
				Environment.setBatchMode(previousBatch);
			}
		}
	}

	private static final class RecordingOpenAlerts implements AlertPresenter {
		final List<String> errors = new CopyOnWriteArrayList<>();
		@Override public void error(Object message, Object parent) { errors.add(String.valueOf(message)); }
		@Override public void warn(Object message, Object parent) { errors.add(String.valueOf(message)); }
		@Override public int confirmYesNo(Object message) { return Alert.NO_OPTION; }
		@Override public int confirm(Object message) { return Alert.CANCEL_OPTION; }
		@Override public boolean okCancel(Object message) { return false; }
		@Override public String renameProject(String name, Set<String> names, boolean saveAs) { return null; }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
	}

	@Test
	void repeatedTicksStillCoalesceOneDocumentUntilItsRecoveryCompletes() throws Exception {
		try (var f = new Fixture(root)) {
			var project = f.model("One app owner", "first recovery revision", STORED_ID);
			f.factory.addProject(project, false, false);
			assertSame(project, f.factory.getPortfolio().getNodeModel().search(project).getImpl());
			f.holdNativeQueue();
			SwingUtilities.invokeAndWait(f.recovery::saveDirtyProjects);
			f.flushRecoveryAdmissions();
			assertEquals(1, f.queue.attempts.size());
			var first = f.queue.attempts.getFirst();
			assertTrue(first.accepted());

			SwingUtilities.invokeAndWait(() -> {
				for (int retry = 0; retry < 4; retry++) f.recovery.saveDirtyProjects();
			});
			f.flushRecoveryAdmissions();
			assertEquals(List.of(first), f.queue.attempts, "real in-flight manager claim must suppress repeat ticks");
			assertTrue(f.store.listRecoverable().isEmpty(), "the real writer is still held");

			f.unblock.countDown();
			f.awaitEmpty();
			Path firstSnapshot = f.awaitNewSnapshot(null);
			f.assertArchive(firstSnapshot, STORED_ID, "first recovery revision");
			f.flushRecoveryAdmissions(); // finish the first metadata task's claim release
			SwingUtilities.invokeAndWait(() -> {
				project.getTaskOutlineIterator().next().setName("later recovery revision");
				project.setGroupDirty(true);
				f.recovery.saveDirtyProjects();
			});
			f.flushRecoveryAdmissions();
			assertEquals(2, f.queue.attempts.size(), "a later recovery is not permanently suppressed");
			assertTrue(f.queue.attempts.getLast().accepted());
			f.awaitEmpty();
			f.assertArchive(f.awaitNewSnapshot(firstSnapshot), STORED_ID, "later recovery revision");
		}
	}

	@Test
	void recoveryExclusionsAndOrdinarySaveKeyAreSeparateControls() throws Exception {
		try (var f = new Fixture(root)) {
			var ordinary = f.model("ordinary", "manual task", STORED_ID);
			var write = f.factory.getSaveProjectJob(ordinary, f.options(root.resolve("manual.mpo"), false));
			assertNotNull(write);
			assertEquals("saveProject", write.getQueueAdmissionKey());
			var shared = f.model("shared", "shared task", STORED_ID+1);
			shared.setSharedResourcePoolFile(root.resolve("pool.mpo").toString());
			assertThrows(IllegalStateException.class, () -> f.factory.getSaveProjectJob(shared,
				f.options(f.store.newSnapshotPath(shared.getUniqueId(), true), true)));
			var external = f.model("external", "task with external file", STORED_ID+2);
			external.getTaskOutlineIterator().next().setExternalProjectFile(root.resolve("external.mpo").toString());
			assertThrows(IllegalStateException.class, () -> f.factory.getSaveProjectJob(external,
				f.options(f.store.newSnapshotPath(external.getUniqueId(), true), true)));
			assertTrue(f.store.listRecoverable().isEmpty());
		}
	}

	@Test
	void ordinarySaveStillCoalescesWithOrdinarySaveButDoesNotSuppressRecoveryOrCancelItsSibling() throws Exception {
		try (var f = new Fixture(root)) {
			var manual = f.model("Manual A", "manual A task", STORED_ID + 1);
			var manualOther = f.model("Manual B", "manual B task", STORED_ID + 2);
			var a = f.model("Recovery A", "recovery A task", STORED_ID);
			var b = f.model("Recovery B", "recovery B task", STORED_ID);
			Path manualPath = root.resolve("manual-a.mpo");
			Path manualOtherPath = root.resolve("manual-b.mpo");
			Path aPath = f.store.newSnapshotPath(STORED_ID, true);
			Path bPath = f.store.newSnapshotPath(STORED_ID, true);
			var manualJob = f.factory.getSaveProjectJob(manual, f.options(manualPath, false));
			var manualOtherJob = f.factory.getSaveProjectJob(manualOther, f.options(manualOtherPath, false));
			var recoveryA = f.buildRecovery(a, aPath);
			var recoveryB = f.buildRecovery(b, bPath);
			assertEquals("saveProject", manualJob.getQueueAdmissionKey());
			assertEquals("saveProject", manualOtherJob.getQueueAdmissionKey());
			f.holdNativeQueue();
			SwingUtilities.invokeAndWait(() -> {
				assertTrue(f.queue.trySchedule(manualJob));
				assertFalse(f.queue.trySchedule(manualOtherJob));
				assertTrue(f.queue.trySchedule(recoveryA));
				assertTrue(f.queue.trySchedule(recoveryB));
				recoveryA.cancel();
			});
			assertFalse(Files.exists(manualPath));
			assertFalse(Files.exists(aPath));
			assertFalse(Files.exists(bPath));
			f.unblock.countDown();
			f.awaitEmpty();
			f.assertArchive(manualPath, STORED_ID + 1, "manual A task");
			assertFalse(Files.exists(manualOtherPath));
			assertFalse(Files.exists(aPath));
			f.assertArchive(bPath, STORED_ID, "recovery B task");
			var retry = f.buildRecovery(a, aPath);
			assertNotEquals(recoveryA.getQueueAdmissionKey(), retry.getQueueAdmissionKey());
			SwingUtilities.invokeAndWait(() -> assertTrue(f.queue.trySchedule(retry)));
			f.awaitEmpty();
			f.assertArchive(aPath, STORED_ID, "recovery A task");
			f.assertArchive(bPath, STORED_ID, "recovery B task");
		}
	}

	@Test
	void fixtureRestoresExactSharedStateAfterSetupOrCleanupFailure() throws Exception {
		try (var previous = new FixtureGlobals()) {
			var installedDispatcher = new SwingUiDispatcher();
			UiDispatch.setDispatcher(installedDispatcher);
			var sessionQueue = new JobQueue("prior session factory queue", false);
			var localQueue = new JobQueue("prior local session queue", false);
			previous.sessions.setJobQueue(sessionQueue);
			previous.local.setJobQueue(localQueue);
			var expected = new FixtureGlobals();
			assertSame(installedDispatcher, expected.dispatcher);
			assertNotSame(expected.factoryQueue, expected.localQueue);

			var setupFailure = new IllegalStateException("fixture setup interruption");
			assertSame(setupFailure, assertThrows(IllegalStateException.class,
				() -> new Fixture(root.resolve("failed-setup"), () -> { throw setupFailure; }, () -> { })));
			expected.assertCurrent();

			var cleanupFailure = new IllegalStateException("fixture cleanup interruption");
			assertSame(cleanupFailure, assertThrows(IllegalStateException.class, () -> {
				try (var ignored = new Fixture(root.resolve("failed-cleanup"), () -> { }, () -> { throw cleanupFailure; })) {
					assertNotSame(installedDispatcher, readStatic(UiDispatch.class, "dispatcher"));
				}
			}));
			expected.assertCurrent();
		}
	}

	@Test
	void failedRealWorkspaceInitializationRestoresPriorDesktopIdentityOrder() throws Exception {
		try (var first = new Fixture(root.resolve("prior-first"));
				var second = new Fixture(root.resolve("prior-second"))) {
			var prior = new AtomicReference<RegistrySnapshot>();
			SwingUtilities.invokeAndWait(() -> {
				prior.set(RegistrySnapshot.capture());
				assertSame(second.desktop, prior.get().active());
				assertTrue(prior.get().contains(first.desktop));
			});
			var globals = new FixtureGlobals();
			Path failed = Files.createDirectories(root.resolve("workspace-failure"));
			Path regularFile = failed.resolve("workspace");
			byte[] fileContents = { 17, 23, 42 };
			Files.write(regularFile, fileContents);

			var wrapper = assertThrows(InvocationTargetException.class, () -> new Fixture(failed));
			var cause = assertInstanceOf(UncheckedIOException.class, wrapper.getCause());
			assertEquals(0, cause.getSuppressed().length, "constructor rollback must preserve the original IOException");
			assertEquals(0, wrapper.getSuppressed().length, "fixture teardown must not replace the primary failure");
			assertArrayEquals(fileContents, Files.readAllBytes(regularFile));
			SwingUtilities.invokeAndWait(prior.get()::assertCurrent);
			globals.assertCurrent();
		}
	}

	private record RegistrySnapshot(List<GraphicManager> managers, GraphicManager active) {
		static RegistrySnapshot capture() {
			assertTrue(SwingUtilities.isEventDispatchThread());
			var registry = GraphicManagerRegistry.getInstance();
			return new RegistrySnapshot(registry.snapshot(), registry.getActiveManager());
		}

		boolean contains(GraphicManager owner) {
			return managers.stream().anyMatch(manager -> manager == owner);
		}

		void assertCurrent() {
			RegistrySnapshot actual = capture();
			assertEquals(managers.size(), actual.managers.size(), "registered manager count");
			for (int i = 0; i < managers.size(); i++) assertSame(managers.get(i), actual.managers.get(i), "registry order " + i);
			assertSame(active, actual.active, "active manager");
		}
	}

	private static Field accessField(Class<?> owner, String name) throws ReflectiveOperationException {
		var field = owner.getDeclaredField(name);
		field.setAccessible(true);
		return field;
	}

	private static Object readStatic(Class<?> owner, String name) throws ReflectiveOperationException {
		// The production ports intentionally expose setters, not getters for process-wide callbacks.
		return accessField(owner, name).get(null);
	}

	private static Path extractionRoot() throws ReflectiveOperationException {
		return (Path) readStatic(MpoFileImporter.class, "extractionWorkspaceRoot");
	}

	private record PreferenceTree(Map<String, String> values, Map<String, PreferenceTree> children) {
		static PreferenceTree read(Preferences prefs) throws BackingStoreException {
			var values = new TreeMap<String, String>();
			for (String key : prefs.keys()) values.put(key, prefs.get(key, null));
			var children = new TreeMap<String, PreferenceTree>();
			for (String child : prefs.childrenNames()) children.put(child, read(prefs.node(child)));
			return new PreferenceTree(values, children);
		}
	}

	private static final class FixtureGlobals implements AutoCloseable {
		final SessionFactory sessions = SessionFactory.getInstance();
		final JobQueue factoryQueue = sessions.getJobQueue();
		final LocalSession local = sessions.getLocalSession();
		final JobQueue localQueue = local.getJobQueue();
		final UiDispatcher dispatcher;
		final Path extractionWorkspace;
		final Consumer<Task> assignmentWarning;
		final Consumer<String> dependencyWarning;

		@SuppressWarnings("unchecked")
		FixtureGlobals() throws ReflectiveOperationException {
			dispatcher = (UiDispatcher) readStatic(UiDispatch.class, "dispatcher");
			extractionWorkspace = extractionRoot();
			assignmentWarning = ((AtomicReference<Consumer<Task>>) readStatic(
				AssignmentCalendarNotifications.class, "HANDLER")).get();
			dependencyWarning = (Consumer<String>) readStatic(DependencyWarningNotifications.class, "circularLinkWarningHandler");
		}

		void assertCurrent() throws ReflectiveOperationException {
			assertSame(dispatcher, readStatic(UiDispatch.class, "dispatcher"));
			assertEquals(extractionWorkspace, extractionRoot());
			assertSame(factoryQueue, sessions.getJobQueue());
			assertSame(local, sessions.getLocalSession());
			assertSame(localQueue, local.getJobQueue());
			assertSame(assignmentWarning, ((AtomicReference<?>) readStatic(AssignmentCalendarNotifications.class, "HANDLER")).get());
			assertSame(dependencyWarning, readStatic(DependencyWarningNotifications.class, "circularLinkWarningHandler"));
		}

		@Override public void close() {
			try {
				sessions.setJobQueue(factoryQueue);
			} finally {
				local.setJobQueue(localQueue);
				AssignmentCalendarNotifications.setHandler(assignmentWarning);
				DependencyWarningNotifications.setCircularLinkWarningHandler(dependencyWarning);
				MpoFileImporter.setExtractionWorkspaceRoot(extractionWorkspace);
				UiDispatch.setDispatcher(dispatcher);
			}
		}
	}

	private record Seen(String key, boolean accepted) { }

	private static final class WatchingQueue extends JobQueue {
		final List<Seen> attempts = new CopyOnWriteArrayList<>();
		final CountDownLatch producedWrites = new CountDownLatch(2);
		final CountDownLatch finishedWrites = new CountDownLatch(2);
		WatchingQueue() { super("private recovery queue", false); }
		@Override public boolean trySchedule(Job job) {
			boolean writer = "saveProject".equals(job.getName());
			if (writer) job.addCompletionRunnable(finishedWrites::countDown);
			boolean accepted = super.trySchedule(job);
			if (writer) {
				attempts.add(new Seen(job.getQueueAdmissionKey(), accepted));
				producedWrites.countDown();
			}
			return accepted;
		}
	}

	private static final class Fixture implements AutoCloseable {
		final FixtureGlobals globals = new FixtureGlobals();
		final ProjectFactory factory;
		final WatchingQueue queue = new WatchingQueue();
		final CountDownLatch unblock = new CountDownLatch(1);
		final AutoRecoveryStore store;
		final Runnable beforeCleanup;
		Preferences prefs;
		ExecutorService worker;
		GraphicManager desktop;
		AutoRecoveryManager recovery;

		Fixture(Path root) throws Exception {
			this(root, ProjectFactory.createInstance());
		}

		Fixture(Path root, ProjectFactory factory) throws Exception {
			this(root, factory, () -> { }, () -> { });
		}

		Fixture(Path root, Runnable afterSetup, Runnable beforeCleanup) throws Exception {
			this(root, ProjectFactory.createInstance(), afterSetup, beforeCleanup);
		}

		private Fixture(Path root, ProjectFactory factory, Runnable afterSetup, Runnable beforeCleanup) throws Exception {
			this.factory = factory;
			this.beforeCleanup = beforeCleanup;
			store = new AutoRecoveryStore(root.resolve("snapshots"));
			try {
				prefs = Preferences.userRoot().node("private-recovery-queue/" + UUID.randomUUID());
				prefs.putBoolean(AutoRecoveryManager.ENABLED_PREFERENCE, false);
				worker = Executors.newSingleThreadExecutor();
				UiDispatch.setDispatcher(new SwingUiDispatcher());
				globals.sessions.setJobQueue(queue);
				SwingUtilities.invokeAndWait(() -> desktop = openDesktop(root));
				recovery = new AutoRecoveryManager(factory, desktop, store, prefs, worker);
				prefs.putBoolean(AutoRecoveryManager.ENABLED_PREFERENCE, true);
				afterSetup.run();
			} catch (Exception | Error failure) {
				try { close(); }
				catch (Exception | Error cleanupFailure) { failure.addSuppressed(cleanupFailure); }
				throw failure;
			}
		}

		private GraphicManager openDesktop(Path root) {
			// GraphicManager registers before opening its workspace. This synchronous
			// EDT slice owns only the new instance with this exact fixture identity.
			var before = RegistrySnapshot.capture();
			var registry = GraphicManagerRegistry.getInstance();
			try {
				return new FixtureDesktop(root);
			} catch (RuntimeException | Error constructionFailure) {
				try {
					var partial = registry.snapshot().stream()
						.filter(candidate -> !before.contains(candidate))
						.filter(candidate -> candidate instanceof FixtureDesktop owned && owned.belongsTo(this))
						.toList();
					if (partial.size() == 1) {
						// The failed constructor need not have initialized its cleanup ports.
						registry.remove(partial.getFirst());
					} else {
						assertTrue(partial.isEmpty(), "ambiguous fixture registration; do not change other managers");
					}
					before.assertCurrent();
				} catch (RuntimeException | Error rollbackFailure) {
					constructionFailure.addSuppressed(rollbackFailure);
				}
				throw constructionFailure;
			}
		}

		private final class FixtureDesktop extends GraphicManager {
			FixtureDesktop(Path root) {
				super(new JPanel(), root.resolve("workspace"), Fixture.this.store, Fixture.this.prefs);
			}

			boolean belongsTo(Fixture owner) { return Fixture.this == owner; }

			@Override public JobQueue getJobQueue() { return queue; }
		}

		RecentProjectStore installOwnedRecentStore() throws ReflectiveOperationException {
			assertTrue(SwingUtilities.isEventDispatchThread());
			assertTrue(desktop instanceof FixtureDesktop owned && owned.belongsTo(this));
			// Install before any File/Open. Both the store and removed preference node belong only to this fixture.
			var constructor = RecentProjectStore.class.getDeclaredConstructor(Preferences.class);
			constructor.setAccessible(true);
			var scoped = constructor.newInstance(prefs.node(FIXTURE_RECENTS));
			Field storeField = accessField(GraphicManager.class, "recentProjectStore");
			storeField.set(desktop, scoped);
			assertSame(scoped, storeField.get(desktop));
			return scoped;
		}

		Project model(String name, String task, long id) {
			var undo = new DataFactoryUndoController();
			var p = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
			p.setName(name); p.setUniqueId(id); p.setLocal(true);
			var t = p.createScriptedTask(); t.setName(task); p.connectTask(t); p.getTaskOutlines().addToAll(t, null);
			p.setGroupDirty(true);
			return p;
		}
		SaveOptions options(Path path, boolean recoverySnapshot) {
			var opt = new SaveOptions();
			opt.setLocal(true);
			opt.setSaveAs(true);
			opt.setRecoverySnapshot(recoverySnapshot);
			opt.setFileName(path.toString());
			opt.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
			return opt;
		}
		Job buildRecovery(Project owner, Path file) {
			var job = factory.getSaveProjectJob(owner, options(file, true));
			assertNotNull(job);
			assertSame(queue, job.getJobQueue());
			return job;
		}
		void saveBackingFile(Project project, Path path) throws Exception {
			var job = factory.getSaveProjectJob(project, options(path, false));
			assertNotNull(job);
			SwingUtilities.invokeAndWait(() -> assertTrue(queue.trySchedule(job)));
			awaitEmpty();
			assertTrue(Files.isRegularFile(path));
			assertEquals(path.toString(), project.getFileName());
		}
		void holdNativeQueue() throws Exception {
			var entered = new CountDownLatch(1);
			var blocker = new Job(queue, "test-critical-section-owner", "test", false);
			blocker.addRunnable(new JobRunnable("Hold actual queue critical section") {
				@Override public Object run() throws Exception {
					entered.countDown();
					assertTrue(unblock.await(12, TimeUnit.SECONDS));
					return null;
				}
			});
			SwingUtilities.invokeAndWait(() -> assertTrue(queue.trySchedule(blocker)));
			assertTrue(entered.await(10, TimeUnit.SECONDS));
		}
		void awaitEmpty() throws Exception {
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
			while (queue.hasExecutingJobs() && System.nanoTime() < deadline) Thread.sleep(10);
			assertFalse(queue.hasExecutingJobs());
			SwingUtilities.invokeAndWait(() -> { });
		}
		void flushRecoveryAdmissions() throws Exception {
			worker.submit(() -> { }).get(10, TimeUnit.SECONDS);
			SwingUtilities.invokeAndWait(() -> { });
		}

		List<AutoRecoveryStore.Entry> awaitReceipts(int expected) throws Exception {
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
			var entries = store.listRecoverable();
			while (entries.size() < expected && System.nanoTime() < deadline) {
				Thread.sleep(10);
				entries = store.listRecoverable();
			}
			assertEquals(expected, entries.size(), "File/Open documents must publish their recoverable MPOs");
			return entries;
		}

		Path awaitNewSnapshot(Path previous) throws Exception {
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
			do {
				for (var generation : store.listRecoverable())
					if (!generation.snapshot().equals(previous)) return generation.snapshot();
				Thread.sleep(10);
			} while (System.nanoTime() < deadline);
			return fail("the exact recovery generation never published");
		}

		Project assertArchive(Path path, long id, String expectedTask) {
			var result = new ProjectMergeService().loadExternalProjectResult(path.toString());
			assertTrue(result.isSuccess(), result::toString);
			var loaded = result.getProject();
			assertEquals(id, loaded.getUniqueId());
			var titles = new java.util.ArrayList<String>();
			var tasks = loaded.getTaskOutlineIterator();
			while (tasks.hasNext()) titles.add(tasks.next().getName());
			assertTrue(titles.contains(expectedTask), titles::toString);
			return loaded;
		}
		private void stopWorker() throws Exception {
			try {
				if (recovery != null) recovery.stop();
			} finally {
				if (worker != null) {
					worker.shutdown();
					assertTrue(worker.awaitTermination(10, TimeUnit.SECONDS));
				}
			}
		}

		private void closeDesktop() throws Exception {
			SwingUtilities.invokeAndWait(() -> {
				if (desktop == null) return;
				try (AutoCloseable ownedDesktop = desktop::cleanUpForWorkspaceRebuild) {
					if (desktop.getFrameManager() != null)
						for (var frame : desktop.getFrameManager().getDocumentFrames()) {
							var session = frame.getProject().getCollaborationSession();
							if (session != null) session.stop();
						}
				} catch (Exception failure) {
					throw new IllegalStateException("Could not release fixture desktop", failure);
				} finally {
					GraphicManagerRegistry.getInstance().remove(desktop);
				}
			});
		}

		@Override public void close() throws Exception {
			// Close in reverse order, including global restoration even if another step fails.
			try (AutoCloseable restore = globals;
					AutoCloseable preferences = () -> { if (prefs != null) prefs.removeNode(); };
					AutoCloseable ownedDesktop = this::closeDesktop;
					AutoCloseable ownedWorkers = this::stopWorker) {
				unblock.countDown();
				awaitEmpty();
				beforeCleanup.run();
			}
		}
	}
}
