/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.Preferences;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.microproject.application.AutoRecoveryStore;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.exchange.LocalFileImporter;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.job.Job;
import com.microproject.job.JobRunnable;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.session.SessionFactory;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.util.UiDispatch;

/** Physical recovery prompt and document state using only temporary storage. */
class AutoRecoveryGuiAcceptanceTest {
	@TempDir Path temp;

	@ParameterizedTest
	@ValueSource(strings = {"menu", "window", "blocking", "async"})
	void quitDecisionsControlTheNextProcessRecoveryOffer(String route) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		Path libs = Path.of(System.getProperty("microproject.project.dir", ".")).toAbsolutePath()
			.resolve("modules/microproject_ui/build/install/microproject_ui/lib");
		assertTrue(Files.isRegularFile(libs.resolve("microproject_ui.jar")), "installDist required");
		String separator = java.io.File.pathSeparator;
		String cp = classRoot(ExitRecoveryProbe.class) + separator
			+ classRoot(com.microproject.ui.testsupport.InMemoryPreferencesFactory.class) + separator
			+ libs.resolve("microproject_ui.jar") + separator + libs + java.io.File.separator + "*";
		for (String decision : java.util.List.of("save", "discard", "cancel")) {
			Path root = Files.createDirectory(temp.resolve(decision)).toAbsolutePath();
			GraphicManagerQuitLifecycleTest.nativeLifecycle(route, decision, root);
			Path log = root.resolve("startup.log");
			Path executable = Path.of(System.getProperty("java.home"), "bin",
				System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java");
			ProcessBuilder child = new ProcessBuilder(executable.toString(), "--enable-native-access=ALL-UNNAMED",
				"-Djava.util.prefs.PreferencesFactory=com.microproject.ui.testsupport.InMemoryPreferencesFactory",
				"-Duser.home=" + root, "-Djava.io.tmpdir=" + root,
				"-Duser.language=" + System.getProperty("user.language"),
				"-Duser.country=" + System.getProperty("user.country", ""),
				"-cp", cp, ExitRecoveryProbe.class.getName(), root.toString());
			for (String key : java.util.List.of("APPDATA", "LOCALAPPDATA", "XDG_DATA_HOME", "XDG_CONFIG_HOME", "XDG_CACHE_HOME"))
				child.environment().put(key, root.toString());
			Process process = child.redirectErrorStream(true).redirectOutput(log.toFile()).start();
			try {
				assertTrue(process.waitFor(60, TimeUnit.SECONDS), () -> "startup hung: " + log);
				String output = Files.readString(log, java.nio.charset.StandardCharsets.ISO_8859_1);
				assertEquals(0, process.exitValue(), output);
				int expected = decision.equals("cancel") ? 1 : 0;
				assertTrue(output.contains("EXIT_RECOVERY dialogs=" + expected + " entries=" + expected + ";"), output);
			} finally {
				if (process.isAlive()) process.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
			}
		}
	}

	private static Path classRoot(Class<?> type) throws Exception {
		return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
	}

	/** Runs in a separate desktop JVM with the actual startup offer code, never the host's profile. */
	public static final class ExitRecoveryProbe {
		private static boolean hasRecoverButton(java.awt.Container parent) {
			for (Component item : parent.getComponents()) {
				if (item instanceof javax.swing.JButton button
						&& UsabilityStrings.text("recovery.recover").equals(button.getText())) return true;
				if (item instanceof java.awt.Container child && hasRecoverButton(child)) return true;
			}
			return false;
		}

		public static void main(String[] args) {
			try {
				Path root = Path.of(args[0]);
				AutoRecoveryStore store = new AutoRecoveryStore(root.resolve("snapshots0"));
				CountDownLatch finished = new CountDownLatch(1);
				java.util.concurrent.atomic.AtomicInteger dialogs = new java.util.concurrent.atomic.AtomicInteger();
				UiDispatch.setDispatcher(new SwingUiDispatcher());
				SwingUtilities.invokeAndWait(() -> {
					java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
						if (event.getID() == java.awt.event.WindowEvent.WINDOW_OPENED
								&& event.getSource() instanceof javax.swing.JDialog dialog && dialog.isShowing()
								&& UsabilityStrings.text("recovery.title").equals(dialog.getTitle())) {
							if (!hasRecoverButton(dialog)) System.exit(2); // A warning is not an offer.
							dialogs.incrementAndGet();
							// Closing the offer is non-destructive: the canceled edit must remain recoverable.
							dialog.dispatchEvent(new java.awt.event.WindowEvent(dialog, java.awt.event.WindowEvent.WINDOW_CLOSING));
						}
					}, java.awt.AWTEvent.WINDOW_EVENT_MASK);
					var manager = new GraphicManager(new javax.swing.JPanel(), root.resolve("next-workspace"),
						store, new MemoryPreferences());
					manager.offerRecoveryAtStartup(recovered -> {
						if (!recovered && SwingUtilities.isEventDispatchThread()) finished.countDown();
					});
				});
				if (!finished.await(40, TimeUnit.SECONDS)) throw new AssertionError("startup did not complete on EDT");
				System.out.println("EXIT_RECOVERY dialogs=" + dialogs.get() + " entries=" + store.listRecoverable().size() + ";");
			} catch (Throwable failure) {
				failure.printStackTrace();
				System.exit(1);
			}
			System.exit(0);
		}
	}


	@Test
	void guiTestsDoNotUseTheRealUserRecoveryStore() {
		Path buildDirectory = Path.of("build").toAbsolutePath().normalize();
		assertTrue(Path.of(System.getenv("LOCALAPPDATA")).startsWith(buildDirectory),
			"GUI tests must not read or write recovery data in the user's profile");
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void recoversSnapshotAndSavesTheRecoveredDocument(boolean rebuild) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		Path source = Path.of("../../samples/Commercial construction project plan2.pod").toAbsolutePath().normalize();
		LocalFileImporter importer = new LocalFileImporter();
		importer.setFileName(source.toString());
		importer.importFile();
		Project original = importer.getProject();
		Path file = temp.resolve("original.mpo");
		try (var out = Files.newOutputStream(file)) { assertTrue(new MpoFileImporter().saveProject(original, out)); }
		original.setFileName(file.toString());
		AutoRecoveryStore store = new AutoRecoveryStore(temp.resolve("recovery"));
		Preferences prefs = new MemoryPreferences();
		prefs.putBoolean(AutoRecoveryManager.ENABLED_PREFERENCE, true);
		ProjectFactory previousFactory = ProjectFactory.getInstance();
		var factoryField = ProjectFactory.class.getDeclaredField("projectFactory");
		factoryField.setAccessible(true);
		ProjectFactory factory = ProjectFactory.createInstance();
		factoryField.set(null, factory);
		var previousJobQueue = SessionFactory.getInstance().getJobQueue();
		UiDispatch.setDispatcher(new SwingUiDispatcher());
		MainRibbonFrame[] window = new MainRibbonFrame[1];
		GraphicManager[] manager = new GraphicManager[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				window[0] = new MainRibbonFrame("Recovery acceptance", null);
				manager[0] = new GraphicManager(window[0], temp.resolve("workspace"), store, prefs);
				window[0].setGraphicManager(manager[0]);
				manager[0].initView();
				// Production wires the session queue in StartupFactory; recovery saves and Ctrl+S need it.
				SessionFactory.getInstance().setJobQueue(manager[0].getJobQueue());
				factory.addProject(original, false, false);
				manager[0].addProjectFrame(original);
				window[0].setSize(1120, 700);
				window[0].setVisible(true);
			});
			Robot robot = new GuiRobot();
			robot.setAutoDelay(45);
			DocumentFrame frame = onEdt(() -> manager[0].getFrameForProject(original));
			SpreadSheet sheet = onEdt(() -> frame.getGanttView().getSpreadSheet());
			GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.isShowing() && sheet.getRowCount() > 0), "original Gantt missing");
			int row = onEdt(() -> firstTaskRow(sheet));
			int column = onEdt(() -> nameColumn(sheet));
			Task task = onEdt(() -> (Task) ((SpreadSheetModel) sheet.getModel()).getNodeForDisplayRow(row).getImpl());
			editName(robot, sheet, row, column, "Recovered Task");
			GuiAcceptanceSupport.await(() -> onEdt(() -> "Recovered Task".equals(task.getName())), "edit did not commit");
			assertEquals("Recovered Task", renderedName(sheet, row, column));
			AutoRecoveryManager recovery = recovery(manager[0]);
			SwingUtilities.invokeAndWait(recovery::saveDirtyProjects);
			GuiAcceptanceSupport.await(() -> { try { return !store.listRecoverable().isEmpty(); } catch (Exception ex) { throw new RuntimeException(ex); } }, "recovery snapshot not published");
			SwingUtilities.invokeAndWait(() -> { manager[0].cleanUp(); window[0].dispose(); });
			manager[0] = null;
			factory.removeProject(original, false, false, false);
			GuiAcceptanceSupport.await(() -> !factory.getDirtyProjectList().contains(original), "original project did not close");
			AtomicReference<Boolean> outcome = new AtomicReference<>();
			SwingUtilities.invokeAndWait(() -> {
				window[0] = new MainRibbonFrame("Recovery acceptance", null);
				manager[0] = new GraphicManager(window[0], temp.resolve("workspace"), store, prefs);
				window[0].setGraphicManager(manager[0]);
				manager[0].initView();
				// Production wires the session queue in StartupFactory; recovery saves and Ctrl+S need it.
				SessionFactory.getInstance().setJobQueue(manager[0].getJobQueue());
				window[0].setSize(1120, 700);
				window[0].setVisible(true);
				manager[0].offerRecoveryAtStartup(outcome::set);
			});
			AtomicReference<javax.swing.AbstractButton> button = new AtomicReference<>();
			GuiAcceptanceSupport.await(() -> {
				for (Window candidate : Window.getWindows()) {
					if (!candidate.isShowing()) continue;
					try { button.set(GuiAcceptanceSupport.findShowingButtonByText(candidate, UsabilityStrings.text("recovery.recover"))); }
					catch (Exception | AssertionError notShownYet) { }
					if (button.get() != null) return true;
				}
				return false;
			}, "recovery prompt missing");
			WindowAcceptanceAssertions.clickComponent(robot, button.get());
			GuiAcceptanceSupport.await(() -> Boolean.TRUE.equals(outcome.get()), "recovery did not complete");
			DocumentFrame recoveredFrame = onEdt(() -> manager[0].getCurrentFrame());
			assertNotNull(recoveredFrame);
			Project recovered = onEdt(recoveredFrame::getProject);
			assertEquals(file.toString(), recovered.getFileName());
			assertTrue(recovered.isGroupDirty());
			AutoRecoveryStore.Entry accepted = store.listRecoverable().getFirst();
			assertLeased(store, accepted);
			if (rebuild) {
				// This is the same Workspace rebuild invoked by Language Apply;
				// no preference mutation is needed for this regression test.
				GraphicManager previous = manager[0];
				AutoRecoveryManager retained = recovery(previous);
				manager[0] = rebuildWhileRecoveryWaitsForOldQueue(previous, retained, store, accepted);
				assertNotSame(previous, manager[0]);
				assertSame(window[0], manager[0].getContainer());
				assertSame(retained, recovery(manager[0]), "workspace rebuild lost the recovery lifetime");
				GuiAcceptanceSupport.await(() -> onEdt(() -> manager[0].getFrameForProject(recovered) != null),
					"workspace did not restore the exact recovered project");
				assertSame(recovered, onEdt(() -> manager[0].getFrameForProject(recovered).getProject()));
				assertLeased(store, accepted);
			}
			DocumentFrame editFrame = onEdt(() -> manager[0].getFrameForProject(recovered));
			SpreadSheet recoveredSheet = onEdt(() -> editFrame.getGanttView().getSpreadSheet());
			GuiAcceptanceSupport.await(() -> onEdt(() -> recoveredSheet.isShowing() && recoveredSheet.getRowCount() > 0), "recovered Gantt missing");
			int recoveredRow = onEdt(() -> firstTaskRow(recoveredSheet));
			int recoveredColumn = onEdt(() -> nameColumn(recoveredSheet));
			Task recoveredTask = onEdt(() -> (Task) ((SpreadSheetModel) recoveredSheet.getModel()).getNodeForDisplayRow(recoveredRow).getImpl());
			assertEquals("Recovered Task", onEdt(recoveredTask::getName));
			assertEquals("Recovered Task", renderedName(recoveredSheet, recoveredRow, recoveredColumn));
			editName(robot, recoveredSheet, recoveredRow, recoveredColumn, "Final Task");
			GuiAcceptanceSupport.await(() -> onEdt(() -> "Final Task".equals(recoveredTask.getName())), "post-recovery edit missing");
			key(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Z);
			GuiAcceptanceSupport.await(() -> onEdt(() -> "Recovered Task".equals(recoveredTask.getName())), "Undo failed");
			assertEquals("Recovered Task", renderedName(recoveredSheet, recoveredRow, recoveredColumn));
			key(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_Y);
			GuiAcceptanceSupport.await(() -> onEdt(() -> "Final Task".equals(recoveredTask.getName())), "Redo failed");
			key(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_S);
			GuiAcceptanceSupport.await(() -> onEdt(() -> !recovered.needsSaving()), "save did not complete");
			Project reloaded;
			try (var in = Files.newInputStream(file)) { reloaded = new MpoFileImporter().loadProject(in); }
			assertTrue(reloaded.getTaskList().stream().anyMatch(item -> "Final Task".equals(item.getName())));
			GuiAcceptanceSupport.await(() -> {
				try { return store.listRecoverable().isEmpty(); }
				catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
			}, "the precisely saved generation will be offered again by the next process");
		} finally {
			try {
				SwingUtilities.invokeAndWait(() -> { if (manager[0] != null) manager[0].cleanUp(); if (window[0] != null) window[0].dispose(); });
			} finally {
				SessionFactory.getInstance().setJobQueue(previousJobQueue);
				UiDispatch.setDispatcher(null);
				factoryField.set(null, previousFactory);
			}
		}
	}

	private static GraphicManager rebuildWhileRecoveryWaitsForOldQueue(GraphicManager previous,
			AutoRecoveryManager retained, AutoRecoveryStore store, AutoRecoveryStore.Entry accepted) throws Exception {
		var oldQueue = previous.getJobQueue();
		var entered = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		Job blocker = new Job(oldQueue, "recovery rebuild test blocker", "Blocking old queue", false);
		blocker.setDaemon(true);
		blocker.addRunnable(new JobRunnable("Hold only the isolated test queue") {
			@Override public Object run() throws Exception {
				entered.countDown();
				assertTrue(release.await(40, TimeUnit.SECONDS), "isolated blocker timed out waiting for test release");
				return null;
			}
		});
		GraphicManager replacement;
		try {
			SwingUtilities.invokeAndWait(() -> oldQueue.schedule(blocker));
			assertTrue(entered.await(10, TimeUnit.SECONDS), "old native queue blocker did not start");
			SwingUtilities.invokeAndWait(retained::saveDirtyProjects);
			GuiAcceptanceSupport.await(() -> Thread.getAllStackTraces().entrySet().stream().anyMatch(stack ->
				stack.getKey().getName().equals("saveProject_scheduler") &&
					java.util.Arrays.stream(stack.getValue()).anyMatch(frame -> frame.getMethodName().equals("tryBeginCriticalSection"))),
				"recovery admission did not reach the blocked old queue");
			StartupFactory startup = new StartupFactory() { };
			var rebuild = new FutureTask<GraphicManager>(() -> startup.restart(previous));
			SwingUtilities.invokeLater(rebuild);
			replacement = rebuild.get(18, TimeUnit.SECONDS);
			assertEquals(1L, release.getCount(), "EDT rebuild must finish while the old queue is still blocked");
		} finally {
			release.countDown();
		}
		GuiAcceptanceSupport.await(() -> !oldQueue.hasExecutingJobs(), "old admissions did not finish after rebuild");
		assertEquals(java.util.List.of(accepted), store.listRecoverable(), "the canceled old queue must not publish new recovery data");
		// The same recovery lifetime must still be able to claim and autosave
		// this dirty native document using only the replacement job queue.
		SwingUtilities.invokeAndWait(retained::saveDirtyProjects);
		GuiAcceptanceSupport.await(() -> {
			try { return store.listRecoverable().stream().anyMatch(entry -> !entry.equals(accepted)); }
			catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
		}, "old admission left its claim behind or the new queue is not bound");
		return replacement;
	}

	private static AutoRecoveryManager recovery(GraphicManager manager) throws Exception {
		var field = GraphicManager.class.getDeclaredField("autoRecoveryManager");
		field.setAccessible(true);
		return (AutoRecoveryManager) field.get(manager);
	}

	private static void assertLeased(AutoRecoveryStore store, AutoRecoveryStore.Entry accepted) throws Exception {
		try (var competitor = store.tryOffer(accepted)) {
			assertNull(competitor, "opening a recovery must hold its exact lease until saving or accepting close");
		}
	}

	private static int firstTaskRow(SpreadSheet sheet) {
		for (int row = 0; row < sheet.getRowCount(); row++) {
			var node = ((SpreadSheetModel) sheet.getModel()).getNodeForDisplayRow(row);
			if (node != null && node.getImpl() instanceof Task task && task.getName() != null && !task.getName().isBlank()) return row;
		}
		throw new AssertionError("no task row");
	}
	private static int nameColumn(SpreadSheet sheet) {
		for (int column = 0; column < sheet.getColumnCount(); column++) if (sheet.isNameFieldColumn(column)) return column;
		throw new AssertionError("no name column");
	}
	private static void editName(Robot robot, SpreadSheet sheet, int row, int column, String text) throws Exception {
		Rectangle cell = onEdt(() -> { sheet.scrollRectToVisible(sheet.getCellRect(row, column, true)); Rectangle bounds = sheet.getCellRect(row, column, true); Point origin = sheet.getLocationOnScreen(); return new Rectangle(origin.x + bounds.x, origin.y + bounds.y, bounds.width, bounds.height); });
		robot.mouseMove(cell.x + cell.width / 2, cell.y + cell.height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.await(() -> onEdt(sheet::isFocusOwner), "cell focus missing");
		robot.keyPress(KeyEvent.VK_F2); robot.keyRelease(KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> onEdt(sheet::isEditing), "editor missing");
		Component editor = onEdt(() -> ((NameCellComponent) sheet.getEditorComponent()).getTextComponent());
		SwingUtilities.invokeAndWait(editor::requestFocusInWindow);
		GuiAcceptanceSupport.await(() -> onEdt(editor::isFocusOwner), "editor focus missing");
		key(robot, KeyEvent.VK_CONTROL, KeyEvent.VK_A);
		for (char c : text.toCharArray()) { int code = KeyEvent.getExtendedKeyCodeForChar(c); if (Character.isUpperCase(c)) robot.keyPress(KeyEvent.VK_SHIFT); robot.keyPress(code); robot.keyRelease(code); if (Character.isUpperCase(c)) robot.keyRelease(KeyEvent.VK_SHIFT); }
		robot.keyPress(KeyEvent.VK_ENTER); robot.keyRelease(KeyEvent.VK_ENTER);
	}
	private static String renderedName(SpreadSheet sheet, int row, int column) { return onEdt(() -> { Component c = sheet.prepareRenderer(sheet.getCellRenderer(row, column), row, column); return c instanceof NameCellComponent name ? name.getText() : ((javax.swing.JLabel) c).getText(); }); }
	private static void key(Robot robot, int modifier, int key) { robot.keyPress(modifier); robot.keyPress(key); robot.keyRelease(key); robot.keyRelease(modifier); robot.waitForIdle(); }
	private static <T> T onEdt(java.util.concurrent.Callable<T> action) { try { FutureTask<T> task = new FutureTask<>(action); SwingUtilities.invokeAndWait(task); return task.get(); } catch (Exception ex) { throw new RuntimeException(ex); } }
	static final class MemoryPreferences extends AbstractPreferences {
		private final Map<String, String> values = new HashMap<>();
		MemoryPreferences() { super(null, ""); }
		protected void putSpi(String key, String value) { values.put(key, value); }
		protected String getSpi(String key) { return values.get(key); }
		protected void removeSpi(String key) { values.remove(key); }
		protected void removeNodeSpi() { values.clear(); }
		protected String[] keysSpi() { return values.keySet().toArray(String[]::new); }
		protected String[] childrenNamesSpi() { return new String[0]; }
		protected AbstractPreferences childSpi(String name) { throw new UnsupportedOperationException(); }
		protected void syncSpi() { }
		protected void flushSpi() { }
	}
}
