/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.application.AutoRecoveryStore;
import com.microproject.exchange.LocalFileImporter;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.session.SessionFactory;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.util.Environment;
import com.microproject.util.UiDispatch;

/**
 * Issue #946 reproducer: an MPO opened through the real route (collaboration session, recovery timer) must keep
 * Gantt/Resource views usable for a long session. Detects (a) a blocked EDT, (b) a leaked process-wide mutation
 * coordinator and (c) uncaught exceptions. Duration: -Dmicroproject.soak.minutes or MICROPROJECT_SOAK_MINUTES (12).
 */
class ViewResponsivenessSoakGuiAcceptanceTest {
	private static final long STALL_SECONDS = 15;

	@TempDir
	Path temp;

	@Test
	@org.junit.jupiter.api.Timeout(value = 20, unit = TimeUnit.MINUTES)
	void mpoViewsStayResponsiveDuringLongSession() throws Exception {
		exerciseOpenedMpo(true);
	}

	@Test
	@org.junit.jupiter.api.Timeout(value = 2, unit = TimeUnit.MINUTES)
	void ribbonCcpmPreviewDoesNotMutateOpenedMpoAndApplyBuildsBaseline() throws Exception {
		exerciseOpenedMpo(false);
	}

	private void exerciseOpenedMpo(boolean longSoak) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Path pod = locateSample();
		Path mpo = temp.resolve("soak.mpo");
		LocalFileImporter in = new LocalFileImporter();
		in.setFileName(pod.toString());
		in.setProjectFactory(ProjectFactory.getInstance());
		in.importFile();
		MpoFileImporter out = new MpoFileImporter();
		out.setProject(in.getProject());
		out.setFileName(mpo.toString());
		out.exportFile();

		boolean clientSide = Environment.isClientSide(), newLook = Environment.isNewLook();
		Environment.setClientSide(true);
		Environment.setNewLook(true);
		UiDispatch.setDispatcher(new SwingUiDispatcher());
		List<Throwable> uncaught = new CopyOnWriteArrayList<>();
		Thread.UncaughtExceptionHandler previousHandler = Thread.getDefaultUncaughtExceptionHandler();
		Thread.setDefaultUncaughtExceptionHandler((thread, failure) -> {
			uncaught.add(failure);
			if (previousHandler != null) previousHandler.uncaughtException(thread, failure);
		});
		MainRibbonFrame[] w = new MainRibbonFrame[1];
		GraphicManager[] m = new GraphicManager[1];
		MpoOpenDiagnostic openDiagnostic = new MpoOpenDiagnostic(mpo);
		try {
			SwingUtilities.invokeAndWait(() -> {
				w[0] = new MainRibbonFrame("microProject - view responsiveness soak (#946)", null);
				// The soak saves dirty projects on purpose. Its snapshots must not reach
				// the store a later acceptance class opens, or that class gets a recovery prompt.
				var preferences = new AutoRecoveryGuiAcceptanceTest.MemoryPreferences();
				preferences.putBoolean(AutoRecoveryManager.ENABLED_PREFERENCE, true);
				m[0] = new GraphicManager(w[0], temp.resolve("workspace"),
					new AutoRecoveryStore(temp.resolve("recovery")), preferences);
				w[0].setGraphicManager(m[0]);
				m[0].initView();
				SessionFactory.getInstance().setJobQueue(m[0].getJobQueue());
				openDiagnostic.start(m[0]);
				w[0].setSize(1100, 700);
				w[0].setLocationByPlatform(true);
				w[0].setAlwaysOnTop(true);
				w[0].setVisible(true);
				openDiagnostic.enqueueStarted();
				m[0].openLocalProjectsSequentially(new String[] { mpo.toString() });
				openDiagnostic.enqueueReturned();
			});
			try {
				GuiAcceptanceSupport.await(() -> {
					if (m[0].findFrameForProjectFile(mpo.toString()) == null) return false;
					openDiagnostic.documentPublished();
					return true;
				}, "real Open route did not open the MPO");
			} finally {
				openDiagnostic.close();
			}
			DocumentFrame frame = m[0].findFrameForProjectFile(mpo.toString());
			Project project = frame.getProject();
			GuiAcceptanceSupport.await(() -> project.getCollaborationSession() != null,
				"MPO opened through the real route must own a CollaborationSession");
			GuiAcceptanceSupport.await(frame::isShowing, "document frame did not become visible");
			if (longSoak) {
				applyCcpm(project);
				soak(m[0], frame, project, uncaught);
			} else {
				byte[] original = Files.readAllBytes(mpo);
				physical(w[0], project);
				org.junit.jupiter.api.Assertions.assertArrayEquals(original, Files.readAllBytes(mpo),
					"Preview and Apply must not overwrite the opened MPO");
				assertTrue(uncaught.isEmpty(), "No exception may escape the command");
			}
		} finally {
			openDiagnostic.close();
			Thread.setDefaultUncaughtExceptionHandler(previousHandler);
			try {
				if (w[0] != null) GuiAcceptanceSupport.runOnEdtWithTimeout(w[0]::dispose, "soak window disposal");
				if (m[0] != null) GuiAcceptanceSupport.runOnEdtWithTimeout(m[0]::cleanUp, "soak manager cleanup");
			} catch (Exception | Error cleanupFailure) {
				System.out.println("SOAK cleanup failed (EDT possibly blocked): " + cleanupFailure);
			}
			Environment.setClientSide(clientSide);
			Environment.setNewLook(newLook);
		}
	}

	/** Low-rate, test-only timeline for diagnosing slow MPO opens without changing the open wait or assertion. */
	private static final class MpoOpenDiagnostic implements AutoCloseable {
		private final Path mpo;
		private final long started = System.nanoTime();
		private final AtomicBoolean running = new AtomicBoolean();
		private final AtomicBoolean published = new AtomicBoolean();
		private final AtomicReference<GraphicManager> manager = new AtomicReference<>();
		private final AtomicReference<String> lastEdtStage = new AtomicReference<>();
		private final List<String> events = new CopyOnWriteArrayList<>();
		private final Map<Long, String> workerStages = new ConcurrentHashMap<>();
		private final Logger root = Logger.getLogger("");
		private final Handler warnings = new Handler() {
			@Override public void publish(LogRecord record) {
				if (record != null && record.getLevel().intValue() >= Level.WARNING.intValue())
					event("warning " + record.getLoggerName() + " level=" + record.getLevel()
						+ (record.getThrown() == null ? "" : " exception=" + record.getThrown().getClass().getName()));
			}
			@Override public void flush() { }
			@Override public void close() { }
		};
		private Thread sampler;

		MpoOpenDiagnostic(Path mpo) {
			this.mpo = mpo;
		}

		void start(GraphicManager graphicManager) {
			manager.set(graphicManager);
			root.addHandler(warnings);
			running.set(true);
			sampler = new Thread(this::sample, "MPO open diagnostic");
			sampler.setDaemon(true);
			sampler.start();
			event("diagnostic-start size=" + fileSize());
		}

		void enqueueStarted() { event("enqueue-call"); }
		void enqueueReturned() { event("enqueue-returned"); }

		void documentPublished() {
			if (published.compareAndSet(false, true)) event("document-published");
		}

		private String fileSize() {
			try { return Long.toString(Files.size(mpo)); }
			catch (Exception failure) { return "unavailable"; }
		}

		private void sample() {
			boolean sawImporter = false;
			boolean sawQueue = false;
			boolean queueIdleReported = false;
			boolean queueWasActive = false;
			while (running.get()) {
				GraphicManager graphicManager = manager.get();
				if (graphicManager != null) {
					boolean queueActive = graphicManager.getJobQueue().hasExecutingJobs();
					if (queueActive != queueWasActive) {
						event("job-queue " + (queueActive ? "active" : "idle"));
						queueWasActive = queueActive;
					}
					if (queueActive) {
						sawQueue = true;
						queueIdleReported = false;
					} else if (sawQueue && !queueIdleReported && !published.get()) {
						event("job-queue-idle-before-document-publication");
						queueIdleReported = true;
					}
				}
				Map<Thread, StackTraceElement[]> traces = Thread.getAllStackTraces();
				boolean importerPresent = false;
				for (Entry<Thread, StackTraceElement[]> entry : traces.entrySet()) {
					Thread thread = entry.getKey();
					StackTraceElement[] trace = entry.getValue();
					if ("AWT-EventQueue-0".equals(thread.getName())) recordEdtStage(trace);
					String importerStage = importerStage(trace);
					if (importerStage == null) continue;
					importerPresent = true;
					boolean firstObservation = !sawImporter;
					sawImporter = true;
					String prior = workerStages.put(thread.getId(), importerStage);
					if (firstObservation)
						event("importer-start-observed thread=" + thread.getName() + " stage=" + importerStage);
					else if (!importerStage.equals(prior))
						event("import-stage thread=" + thread.getName() + " " + importerStage);
				}
				if (sawImporter && !importerPresent && !workerStages.isEmpty()) {
					event("importer-end-observed");
					workerStages.clear();
				}
				try { Thread.sleep(250); }
				catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return; }
			}
		}

		private void recordEdtStage(StackTraceElement[] trace) {
			for (StackTraceElement frame : trace) {
				String name = frame.getClassName() + "." + frame.getMethodName();
				if (name.contains("MainRibbonFrame.setVisible") || name.contains("ProjectFactory")
						|| name.contains("GraphicManager.addProjectFrame") || name.contains("DocumentFrame")) {
					String key = "edt:" + name;
					if (!key.equals(lastEdtStage.getAndSet(key))) event(key);
					return;
				}
			}
		}

		private static String importerStage(StackTraceElement[] trace) {
			for (StackTraceElement frame : trace) {
				if (frame.getClassName().startsWith("com.microproject.exchange.MpoFileImporter")
						|| frame.getClassName().startsWith("com.microproject.exchange.MpoArchiveBudgetValidator"))
					return frame.getClassName() + "." + frame.getMethodName();
			}
			return null;
		}

		private void event(String message) {
			events.add(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) + "ms " + message);
		}

		@Override public void close() {
			if (!running.getAndSet(false)) return;
			root.removeHandler(warnings);
			if (sampler != null) {
				sampler.interrupt();
				try { sampler.join(250); }
				catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
			}
			event("result=" + (published.get() ? "published" : "not-published-before-existing-deadline"));
			System.err.println("MPO_OPEN_DIAGNOSTIC_BEGIN");
			for (String item : new ArrayList<>(events)) System.err.println("MPO_OPEN_DIAGNOSTIC " + item);
			System.err.println("MPO_OPEN_DIAGNOSTIC_END");
		}
	}

	private final List<String> clickMisses = new java.util.concurrent.CopyOnWriteArrayList<>();
	private final java.util.Deque<String> recentMouse = new java.util.concurrent.ConcurrentLinkedDeque<>();

	private void soak(GraphicManager manager, DocumentFrame frame, Project project, List<Throwable> uncaught) throws Exception {
		String configured = System.getProperty("microproject.soak.minutes", System.getenv("MICROPROJECT_SOAK_MINUTES"));
		long minutes = configured == null || configured.isBlank() ? 12 : Long.parseLong(configured.trim());
		long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(minutes);
		long nextProgress = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
		long nextRecovery = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
			if (event.getID() != java.awt.event.MouseEvent.MOUSE_PRESSED) return;
			recentMouse.addLast(event.getSource().getClass().getSimpleName() + "@" + ((java.awt.event.MouseEvent) event).getPoint());
			while (recentMouse.size() > 4) recentMouse.pollFirst();
		}, java.awt.AWTEvent.MOUSE_EVENT_MASK);
		Task[] edited = new Task[1];
		String previousName = null;
		for (int cycle = 1; System.nanoTime() < deadline; cycle++) {
			SwingUtilities.invokeAndWait(frame::activateResourceView);
			int resourceRows = clickRow(robot, frame, cycle);
			SwingUtilities.invokeAndWait(frame::activateGanttView);
			int ganttRows = clickRow(robot, frame, cycle);
			if (cycle == 1) System.out.println("SOAK rows resource=" + resourceRows + " gantt=" + ganttRows
				+ (resourceRows == 0 ? " FINDING: Resource view is empty" : ""));
			if (cycle % 4 == 0 && ganttRows > 0) {
				SpreadSheet sheet = onEdt(frame::getActiveSpreadSheet);
				String before = editName(robot, sheet, nameCell(sheet, 1), "Soak edit " + cycle, edited);
				if (before != null) previousName = before;
			}
			if (System.nanoTime() >= nextRecovery) {
				nextRecovery = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
				SwingUtilities.invokeAndWait(() -> invokeRecoverySave(manager));
			}
			checkEdtRoundTrip(project);
			checkCoordinatorFromWorker();
			if (System.nanoTime() >= nextProgress) {
				nextProgress = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
				System.out.println("SOAK cycle=" + cycle + " uncaught=" + uncaught.size());
				for (Throwable t : uncaught) System.out.println(stack(t));
			}
		}
		if (edited[0] != null) {
			String expected = previousName;
			SwingUtilities.invokeAndWait(() -> project.getUndoController().undo());
			assertEquals(expected, onEdt(edited[0]::getName), "Undo of the last soak edit must restore the previous name");
		}
		assertNotNull(project.getCollaborationSession(), "collaboration session vanished during soak");
		for (Throwable t : uncaught) System.out.println(stack(t));
		assertTrue(clickMisses.isEmpty(), "clicks that did not select: " + clickMisses.size() + ", first: "
			+ (clickMisses.isEmpty() ? "" : clickMisses.get(0)));
		assertTrue(uncaught.isEmpty(), "uncaught throwables during soak: " + uncaught.size() + ", first: "
			+ (uncaught.isEmpty() ? "" : stack(uncaught.get(0))));
	}

	/** Robot-clicks a data row of the active view's spreadsheet and asserts the selection followed. Returns the row count. */
	private int clickRow(Robot robot, DocumentFrame frame, int cycle) throws Exception {
		SpreadSheet sheet = onEdt(frame::getActiveSpreadSheet);
		GuiAcceptanceSupport.await(() -> Boolean.TRUE.equals(onEdtQuiet(sheet::isShowing)), "spreadsheet of the active view did not show (cycle " + cycle + ")");
		int rows = onEdt(sheet::getRowCount);
		if (rows == 0) return 0;
		int row = rows > 1 ? 1 + cycle % Math.min(rows - 1, 8) : 0;
		clickCell(robot, sheet, nameCell(sheet, row));
		if (!selectedWithin(sheet, row, 5_000)) {
			String first = describeMiss(robot, sheet, row, cycle, rows);
			clickCell(robot, sheet, nameCell(sheet, row));
			boolean retried = selectedWithin(sheet, row, 5_000);
			String line = first + " retryOk=" + retried;
			System.out.println("SOAK MISS " + line);
			clickMisses.add(line);
		}
		return rows;
	}

	private boolean selectedWithin(SpreadSheet sheet, int row, long millis) throws Exception {
		try {
			com.microproject.ui.testsupport.TestAwait.awaitTrue(() -> Integer.valueOf(row).equals(onEdtQuiet(sheet::getSelectedRow)),
				java.time.Duration.ofMillis(millis), "row " + row + " to be selected");
			return true;
		} catch (AssertionError timedOut) {
			return false;
		}
	}

	private String describeMiss(Robot robot, SpreadSheet sheet, int row, int cycle, int rows) throws Exception {
		if (clickMisses.size() < 3) {
			java.nio.file.Path dir = java.nio.file.Path.of("build/reports/guiTest-artifacts");
			java.nio.file.Files.createDirectories(dir);
			javax.imageio.ImageIO.write(robot.createScreenCapture(new Rectangle(java.awt.Toolkit.getDefaultToolkit().getScreenSize())),
				"png", dir.resolve("soak-miss-" + clickMisses.size() + ".png").toFile());
		}
		return onEdt(() -> {
			Object node = ((com.microproject.ui.view.spreadsheet.SpreadSheetModel) sheet.getModel()).getNodeForDisplayRow(row);
			StringBuilder windows = new StringBuilder();
			for (java.awt.Window w : java.awt.Window.getWindows()) if (w.isShowing()) windows.append(w.getClass().getSimpleName()).append(w.isActive() ? "*" : "").append(',');
			java.awt.Component focus = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
			return "cycle=" + cycle + " row=" + row + " rows=" + rows + " selected=" + java.util.Arrays.toString(sheet.getSelectedRows())
				+ " editing=" + sheet.isEditing() + " rect=" + sheet.getCellRect(row, 0, true) + " visible=" + sheet.getVisibleRect()
				+ " node=" + (node == null ? "null" : node.getClass().getSimpleName()) + " focus=" + (focus == null ? "null" : focus.getClass().getSimpleName())
				+ " windows=" + windows + " mouse=" + recentMouse;
		});
	}

	private int[] nameCell(SpreadSheet sheet, int row) throws Exception {
		return onEdt(() -> {
			for (int c = 0; c < sheet.getColumnCount(); c++) if (sheet.isNameFieldColumn(c)) return new int[] { row, c };
			return new int[] { row, 0 };
		});
	}

	private void clickCell(Robot robot, SpreadSheet sheet, int[] cell) throws Exception {
		// Keep repeated clicks on one screen spot from registering as a double-click.
		GuiAcceptanceSupport.awaitMultiClickIntervalElapsed(robot);
		Rectangle[] r = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> {
			sheet.scrollRectToVisible(sheet.getCellRect(cell[0], cell[1], true));
			r[0] = sheet.getCellRect(cell[0], cell[1], true);
		});
		java.awt.Point origin = onEdt(sheet::getLocationOnScreen);
		robot.mouseMove(origin.x + r[0].x + Math.max(2, r[0].width / 2), origin.y + r[0].y + r[0].height / 2);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	/** F2 edit through Robot; returns the previous name (null when the row is no task) and stores the edited task in out[0]. */
	private String editName(Robot robot, SpreadSheet sheet, int[] cell, String newName, Task[] out) throws Exception {
		clickCell(robot, sheet, cell);
		Task task = onEdt(() -> {
			var node = ((SpreadSheetModel) sheet.getModel()).getNodeForDisplayRow(sheet.getSelectedRow());
			return node != null && node.getImpl() instanceof Task t ? t : null;
		});
		if (task == null) {
			System.out.println("SOAK edit skipped: selected row is not a task");
			return null;
		}
		String previous = onEdt(task::getName);
		robot.keyPress(KeyEvent.VK_F2);
		robot.keyRelease(KeyEvent.VK_F2);
		try {
			com.microproject.ui.testsupport.TestAwait.awaitTrue(() -> Boolean.TRUE.equals(onEdtQuiet(sheet::isEditing)), java.time.Duration.ofSeconds(5),
				"the sheet to enter edit mode");
		} catch (AssertionError timedOut) {
			// the miss is recorded below
		}
		if (!Boolean.TRUE.equals(onEdtQuiet(sheet::isEditing))) {
			String line = "F2 task=" + previous + " summary=" + onEdt(task::isWbsParent) + " editable=" + onEdt(() -> sheet.isCellEditable(cell[0], cell[1]))
				+ " " + describeMiss(robot, sheet, cell[0], 0, onEdt(sheet::getRowCount));
			System.out.println("SOAK MISS " + line);
			clickMisses.add(line);
			return null;
		}
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		for (char ch : newName.toCharArray()) {
			boolean upper = Character.isUpperCase(ch);
			int code = KeyEvent.getExtendedKeyCodeForChar(ch);
			if (upper) robot.keyPress(KeyEvent.VK_SHIFT);
			robot.keyPress(code);
			robot.keyRelease(code);
			if (upper) robot.keyRelease(KeyEvent.VK_SHIFT);
		}
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> newName.equals(onEdtQuiet(task::getName)),
			"edited name was not committed to the model (expected '" + newName + "')");
		String rendered = onEdt(() -> String.valueOf(sheet.getValueAt(cell[0], cell[1])));
		assertTrue(rendered.contains(newName), "rendered cell value '" + rendered + "' does not show '" + newName + "'");
		out[0] = task;
		return previous;
	}

	private static void physical(MainRibbonFrame w, Project p) throws Exception {
		var robot=new com.microproject.ui.testsupport.GuiRobot(); robot.setAutoDelay(45);
		var svc=new CriticalChainService();
		var before=onEdt(() -> stamp(p)); var rev=onEdt(() -> p.getMutationState().revision());
		for(int i=0;i<4;i++){Thread.sleep(200);assertTrue(before.equals(onEdt(() -> stamp(p))));assertTrue(rev.equals(onEdt(() -> p.getMutationState().revision())));}
		String tab=java.util.ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ProjectRibbonTask.title");
		clickProof(robot,button(w.getRibbonPanel(),tab));
		clickProof(robot,com.microproject.ui.testsupport.RibbonGuiSupport.findVisibleOrExpand(robot,w,"RibbonCCPMSettings"));
		GuiAcceptanceSupport.await(() -> settings()!=null,"Settings failed");
		var dlg=settings();var on=control(dlg,"ccpm.enabled");if(!on.isSelected())clickProof(robot,on);
		assertTrue(before.equals(onEdt(() -> stamp(p))),"Opening mutated schedule");
		clickProof(robot,control(dlg,"leveling.preview"));
		assertTrue(before.equals(onEdt(() -> stamp(p))), "Preview mutated task or assignment schedule");
		assertTrue(rev.equals(onEdt(() -> p.getMutationState().revision())), "Preview advanced mutation revision");
		assertTrue(onEdt(() -> svc.findBaseline(p)==null));
		var apply=control(dlg,"leveling.apply");assertTrue(apply.isEnabled());
		clickProof(robot,apply);
		for(var win:java.awt.Window.getWindows()) if(win.isShowing()&&win!=dlg&&win.getOwner()==dlg)
			for(var c:com.microproject.ui.menu.testsupport.UiComponentWalker.flatten(win))
				if(c instanceof javax.swing.JButton b&&b.isShowing()&&b.getText().equals(javax.swing.UIManager.getString("OptionPane.yesButtonText")))clickProof(robot,b);
		GuiAcceptanceSupport.await(() -> onEdtQuiet(() -> svc.findBaseline(p))!=null,"Apply failed to commit baseline");
		var after=onEdt(() -> stamp(p)); 
		var baseline=onEdt(() -> svc.findBaseline(p));
		assertTrue(baseline.projectBufferMillis() > 0 && !baseline.criticalTaskIds().isEmpty(), "Apply must produce a nonempty buffered critical-chain baseline");
		if ("Asia/Tokyo".equals(java.util.TimeZone.getDefault().getID()))
			org.junit.jupiter.api.Assertions.assertEquals(8_568_000_000L, baseline.projectBufferMillis(), "Known half-buffer of the repo fixture");
		assertTrue(!before.equals(after),"Leveling must move at least one task in this fixture");
		clickProof(robot,control(dlg,"common.close"));
	}
	private static List<String> stamp(Project project) {
		List<String> schedule = new java.util.ArrayList<>();
		for (Task task : project.getTaskList()) {
			schedule.add(task.getUniqueId() + ":" + task.getStart() + ":" + task.getEnd());
			if (task instanceof com.microproject.model.task.NormalTask normal) {
				for (Object value : normal.getAssignments()) {
					if (value instanceof com.microproject.model.assignment.Assignment assignment)
						schedule.add(assignment.getUniqueId() + ":" + assignment.getStart() + ":" + assignment.getEnd()
							+ ":" + assignment.getLevelingDelay() + ":" + assignment.getUnits() + ":" + assignment.getDurationMillis());
				}
			}
		}
		return List.copyOf(schedule);
	}
	private static com.microproject.ui.dialog.ResourceLevelingDialogBox settings(){for(var w:java.awt.Window.getWindows())if(w instanceof com.microproject.ui.dialog.ResourceLevelingDialogBox b&&b.isShowing())return b;return null;}
	private static javax.swing.AbstractButton control(java.awt.Container b,String k){return button(b,com.microproject.ui.dialog.UsabilityStrings.text(k));}
	private static javax.swing.AbstractButton button(java.awt.Container b,String text){return com.microproject.ui.menu.testsupport.UiComponentWalker.flatten(b).stream().filter(c->c instanceof javax.swing.AbstractButton x&&x.isShowing()&&text.equals(x.getText())).map(javax.swing.AbstractButton.class::cast).findFirst().orElseThrow(()->new AssertionError("Missing "+text));}
	private static void clickProof(Robot r,java.awt.Component c)throws Exception{var p=onEdt(()->{var q=c.getLocationOnScreen();q.translate(c.getWidth()/2,c.getHeight()/2);return q;});r.mouseMove(p.x,p.y);r.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);r.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);r.waitForIdle();}

	private void applyCcpm(Project project) {
		try {
			CriticalChainService service = new CriticalChainService();
			CriticalChainService.Settings settings = service.settings(project);
			settings.setEnabled(true);
			service.apply(project, null, settings);
			System.out.println("SOAK ccpm applied");
		} catch (RuntimeException refused) {
			System.out.println("SOAK ccpm refused: " + refused);
		}
	}

	private void invokeRecoverySave(GraphicManager manager) {
		try {
			var field = GraphicManager.class.getDeclaredField("autoRecoveryManager");
			field.setAccessible(true);
			Object recovery = field.get(manager);
			Method save = recovery.getClass().getDeclaredMethod("saveDirtyProjects");
			save.setAccessible(true);
			save.invoke(recovery);
		} catch (ReflectiveOperationException missing) {
			System.out.println("SOAK recovery save not available: " + missing);
		}
	}

	private void checkEdtRoundTrip(Project project) throws Exception {
		CountDownLatch done = new CountDownLatch(1);
		AtomicBoolean held = new AtomicBoolean();
		SwingUtilities.invokeLater(() -> {
			held.set(project.getMutationState().isHeldByCurrentThread());
			done.countDown();
		});
		if (!done.await(STALL_SECONDS, TimeUnit.SECONDS)) failWithStacks("EDT round trip exceeded " + STALL_SECONDS + "s (EDT blocked)");
		if (held.get()) failWithStacks("EDT holds a leaked ProjectMutationState scope while idle");
	}

	private void checkCoordinatorFromWorker() {
		CompletableFuture<Void> probe = new CompletableFuture<>();
		Thread worker = new Thread(() -> {
			try {
				ProjectMutationState.coordinated(() -> { });
				probe.complete(null);
			} catch (Throwable t) {
				probe.completeExceptionally(t);
			}
		}, "soak-coordinator-probe");
		worker.setDaemon(true);
		worker.start();
		try {
			probe.get(STALL_SECONDS, TimeUnit.SECONDS);
		} catch (java.util.concurrent.TimeoutException e) {
			failWithStacks("ProjectMutationState coordinator not obtainable from a worker within " + STALL_SECONDS + "s (leaked)");
		} catch (Exception e) {
			throw new AssertionError("coordinator probe failed: " + e, e);
		}
	}

	private void failWithStacks(String reason) {
		StringBuilder dump = new StringBuilder("SOAK FAILURE: ").append(reason).append('\n');
		for (Map.Entry<Thread, StackTraceElement[]> entry : Thread.getAllStackTraces().entrySet()) {
			dump.append('"').append(entry.getKey().getName()).append("\" ").append(entry.getKey().getState()).append('\n');
			for (StackTraceElement element : entry.getValue()) dump.append("\tat ").append(element).append('\n');
		}
		System.out.println(dump);
		try {
			Path file = Path.of("build", "soak-stacks-" + System.currentTimeMillis() + ".txt");
			Files.createDirectories(file.getParent());
			Files.writeString(file, dump);
			System.out.println("SOAK stacks written to " + file.toAbsolutePath());
		} catch (java.io.IOException e) {
			System.out.println("SOAK could not write stack file: " + e);
		}
		throw new AssertionError(reason);
	}

	private static String stack(Throwable t) {
		java.io.StringWriter w = new java.io.StringWriter();
		t.printStackTrace(new java.io.PrintWriter(w));
		return w.toString();
	}

	private static <T> T onEdt(java.util.concurrent.Callable<T> action) throws Exception {
		AtomicReference<T> result = new AtomicReference<>();
		AtomicReference<Throwable> failure = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				result.set(action.call());
			} catch (Throwable t) {
				failure.set(t);
			}
		});
		if (failure.get() != null) throw new AssertionError("EDT action failed", failure.get());
		return result.get();
	}

	private static <T> T onEdtQuiet(java.util.concurrent.Callable<T> action) {
		try {
			return onEdt(action);
		} catch (Exception | Error e) {
			return null;
		}
	}

	private static Path locateSample() {
		for (String prefix : new String[] { "samples", "../samples", "../../samples" }) {
			File candidate = Path.of(prefix, "Commercial construction project plan2.pod").toFile();
			if (candidate.isFile()) return candidate.toPath();
		}
		throw new AssertionError("samples/Commercial construction project plan2.pod not found");
	}
}
