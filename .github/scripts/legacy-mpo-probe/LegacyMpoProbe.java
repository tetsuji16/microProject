/*
 * Copyright (c) 2026 microProject
 * SPDX-License-Identifier: MIT
 */
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Frame;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.accessibility.AccessibilityProvider;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.TableCellRenderer;
import javax.swing.text.JTextComponent;

/**
 * Test-only in-process bridge used only by the disposable installed-MSI acceptance job.
 * It drives the installed application through physical Robot input and reports what the
 * Swing components display; it never changes the application, the MSI or its runtime.
 */
public final class LegacyMpoProbe extends AccessibilityProvider {
	private Path directory;
	private volatile boolean running;
	private Robot robot;

	@Override public String getName() { return "LegacyMpoProbe"; }

	@Override public void activate() {
		String configured = System.getProperty("microproject.legacyProbe.directory");
		if (configured == null || configured.isBlank()) throw new IllegalStateException("Probe directory is missing");
		directory = Path.of(configured);
		if (!"true".equals(System.getenv("GITHUB_ACTIONS"))
				|| !"github-hosted".equals(System.getenv("RUNNER_ENVIRONMENT"))) {
			throw new IllegalStateException("Legacy MPO probe requires a disposable hosted runner");
		}
		// Update prompts are unrelated to this document journey and depend on
		// network timing. Set the normal user preference in the disposable VM.
		java.util.prefs.Preferences.userRoot().node("/com/microproject/preference/ui")
			.putBoolean("checkForUpdates", false);
		String zoneId = ZoneId.systemDefault().getId();
		if (!"Asia/Tokyo".equals(zoneId)) {
			write("ready.json", "{\"pid\":" + ProcessHandle.current().pid() + ",\"zoneId\":\""
				+ json(zoneId) + "\",\"error\":\"target JVM is not in Asia/Tokyo\"}");
			return;
		}
		running = true;
		Thread worker = new Thread(this::poll, "legacy-mpo-acceptance-probe");
		worker.setDaemon(true);
		worker.start();
		write("ready.json", "{\"pid\":" + ProcessHandle.current().pid()
			+ ",\"zoneId\":\"" + json(zoneId)
			+ "\",\"startedAt\":\"" + json(ZonedDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)) + "\"}");
	}

	private void poll() {
		Path command = directory.resolve("command.txt");
		while (running) {
			try {
				if (Files.isRegularFile(command)) {
					List<String> lines = Files.readAllLines(command, StandardCharsets.UTF_8);
					Files.deleteIfExists(command);
					if (!lines.isEmpty()) runCommand(lines);
				}
				Thread.sleep(100);
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
				return;
			} catch (Throwable failure) {
				try { dumpWindows("error"); } catch (Throwable ignored) { }
				Map<String, Object> error = new LinkedHashMap<>();
				error.put("passed", false);
				error.put("pid", ProcessHandle.current().pid());
				error.put("error", failure.toString());
				write("result.json", render(error));
			}
		}
	}

	// ------------------------------------------------------------------ commands

	private void runCommand(List<String> lines) throws Exception {
		String commandId = lines.get(0).trim();
		List<String> args = lines.subList(1, lines.size());
		if (robot == null) {
			robot = new Robot();
			robot.setAutoDelay(35);
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("commandId", commandId);
		result.put("pid", ProcessHandle.current().pid());
		switch (commandId) {
			case "welcome" -> welcome(args.get(0), result);
			case "snapshot" -> snapshotInto(result);
			case "observe-warm-association" -> observeWarmAssociation(args, result);
			case "discard-warm-association" -> discardWarmAssociation(Path.of(args.get(0)), result);
			case "await-rows" -> awaitRows(args, result);
			case "edit-predecessor-2719" -> {
				if (!"1".equals(args.get(1)) && !"1FS+1d".equals(args.get(1))) throw new IllegalArgumentException("Unexpected 2719 input");
				knownLockWarning = false;
				try {
					watchKnownLock = true;
					edit(args.get(0), "Field.predecessors", args.get(1), result);
				} finally { watchKnownLock = false; }
				result.put("knownLockWarning", knownLockWarning);
			}
			case "snapshot-after-lag-2719" -> snapshotAfterLag2719(Path.of(args.get(0)), result);
			case "edit" -> edit(args.get(0), args.get(1), args.get(2), result);
			case "add-task" -> addTask(Integer.parseInt(args.get(0)), args.get(1), result);
			case "link" -> link(args.get(0), args.get(1), result);
			case "backstage" -> backstage(args.get(0), args.get(1), result);
			case "ccpm" -> ccpm(result);
			case "backward-info" -> backwardInfo(null, false, result);
			case "backward-standard-mspdi" -> backwardInfo(null, true, result);
			case "backward-edit-finish" -> backwardInfo(args.get(0), false, result);
			case "backward-toggle-direction" -> toggleBackwardDirection(result);
			case "backward-history" -> backwardHistory(args.get(0), result);
			case "backward-recalculate" -> projectRibbonCommand("RibbonRecalculate", result);
			case "dependencies" -> dependencies(result);
			case "create-project" -> createProject(args.get(0), args.get(1), result);
			case "dump" -> { dumpWindows(args.isEmpty() ? "requested" : args.get(0)); }
			default -> throw new IllegalArgumentException("Unsupported command " + commandId);
		}
		result.put("passed", true);
		write("result.json", render(result));
	}

	/** Invoke the same EDT callback used by the recovery timer; observe publication off the EDT. */
	private void snapshotAfterLag2719(Path canonical, Map<String, Object> result) throws Exception {
		final String verifiedTarget = System.getProperty("microproject.legacyProbe.distributionAutoRecoveryTarget", "");
		final boolean candidateOptIn = "1".equals(System.getenv("MP_QA_2719_FULL"));
		if (verifiedTarget.isEmpty() && !candidateOptIn) throw new IllegalStateException("Recovery QA not enabled");
		final Path target = canonical.toRealPath();
		if (!verifiedTarget.isEmpty() && !Files.isSameFile(target, Path.of(verifiedTarget)))
			throw new IllegalStateException("Recovery QA target does not match the verified launch authorization");
		final Object[] identity = onEdt(() -> {
			JTable sheet = findTaskSheet();
			if (sheet == null || !sheet.isShowing()) throw new IllegalStateException("Target task sheet not visible");
			Class<?> gm = Class.forName("com.microproject.ui.frame.GraphicManager", true, sheet.getClass().getClassLoader());
			Object manager = gm.getMethod("getInstance", Component.class).invoke(null, sheet);
			Object frame = call(manager, "getCurrentFrame");
			Object project = call(frame, "getProject");
			if (!Files.isSameFile(target, Path.of((String)call(project, "getFileName"))) || !Boolean.TRUE.equals(call(project,"needsSaving")))
				throw new IllegalStateException("Expected dirty canonical project before recovery");
			var field = gm.getDeclaredField("autoRecoveryManager");
			field.setAccessible(true);
			Object recovery = field.get(manager);
			var storeField = recovery.getClass().getDeclaredField("store");
			storeField.setAccessible(true);
			return new Object[]{project, recovery, storeField.get(recovery), ((Number)call(project, "getUniqueId")).longValue(), call(recovery, "isEnabled")};
		});
		Object project = identity[0], recovery = identity[1], store = identity[2];
		long projectId = (Long)identity[3];
		boolean enabled = (Boolean)identity[4];
		java.util.Set<String> prior = new java.util.HashSet<>();
		for (Object receipt : (List<?>)call(store, "listRecoverable"))
			prior.add(call(receipt,"snapshot") + "|" + call(receipt,"savedAt"));
		try {
			onEdt(() -> { if (enabled) call(recovery,"saveDirtyProjects"); else call(recovery,"setEnabled",true); return null; });
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
			while (System.nanoTime() < deadline) {
				for (Object receipt : (List<?>)call(store,"listRecoverable")) {
					if (((Number)call(receipt,"projectId")).longValue() != projectId) continue;
					Object original = call(receipt,"originalFileName");
					if (!(original instanceof String file) || !Files.isSameFile(target, Path.of(file))) continue;
					Path snapshot = ((Path)call(receipt,"snapshot")).toRealPath();
					String savedAt = String.valueOf(call(receipt,"savedAt"));
					if (prior.contains(snapshot + "|" + savedAt)) continue;
					Path sandboxProfile = Path.of(System.getenv("LOCALAPPDATA")).toRealPath();
					if (!snapshot.startsWith(sandboxProfile) || Files.isSameFile(target,snapshot) || Files.size(snapshot)==0)
						throw new IllegalStateException("Unexpected recovery snapshot location");
					if (!onEdt(() -> Boolean.TRUE.equals(call(project,"needsSaving"))))
						throw new IllegalStateException("Recovery marked canonical saved");
					result.put("canonical",target.toString()); result.put("snapshot",snapshot.toString());
					result.put("projectId",projectId); result.put("savedAt",savedAt);
					return;
				}
				Thread.sleep(150);
			}
			throw new IllegalStateException("No fresh published recovery for the dirty canonical project");
		} finally {
			if (!enabled) onEdt(() -> { call(recovery,"setEnabled",false); return null; });
		}
	}

	/** Maximizes the application frame, then physically clicks one Welcome dialog button. */
	private void welcome(String which, Map<String, Object> result) throws Exception {
		Window main = onEdt(LegacyMpoProbe::findMainWindow);
		if (main == null) throw new IllegalStateException("No visible microProject frame in this process");
		if (main instanceof Frame frame) onEdt(() -> { frame.setExtendedState(Frame.MAXIMIZED_BOTH); return null; });
		String[] labels = "open".equals(which)
			? new String[] { "Open Project", "プロジェクトを開く" } : new String[] { "Create Project", "プロジェクトを作成" };
		AbstractButton button = awaitValue("Welcome dialog button " + which, 25, () -> {
			for (Window window : Window.getWindows()) {
				if (!window.isShowing() || !window.getClass().getName().equals("com.microproject.ui.dialog.WelcomeDialog")) continue;
				List<AbstractButton> buttons = new ArrayList<>();
				collect(window, AbstractButton.class, buttons);
				for (AbstractButton candidate : buttons) {
					if (candidate.isShowing() && candidate.isEnabled()
							&& (labels[0].equals(candidate.getText()) || labels[1].equals(candidate.getText()))) return candidate;
				}
			}
			return null;
		});
		Window welcome = onEdt(() -> SwingUtilities.getWindowAncestor(button));
		activate(welcome);
		click(button);
		result.put("clicked", which);
		result.put("windowTitle", onEdt(() -> main instanceof Frame frame ? frame.getTitle() : main.getClass().getName()));
	}

	private void snapshotInto(Map<String, Object> result) throws Exception {
		Map<String, Object> snapshot = onEdt(LegacyMpoProbe::readSheet);
		if (snapshot == null) throw new IllegalStateException("No task sheet is displayed");
		result.putAll(snapshot);
	}

	/** Read only the genuine shell-opened visible document; never invoke the Open command. */
	private void observeWarmAssociation(List<String> args, Map<String, Object> result) throws Exception {
		requireWarmAssociationScope(Path.of(args.get(0)));
		Path expected = Path.of(args.get(0)).toRealPath();
		Map<String, Object> observed = awaitValue("warm shell-opened document and visible named rows", 60, () -> {
			JTable sheet = findTaskSheet();
			if (sheet == null) return null;
			Class<?> gm = Class.forName("com.microproject.ui.frame.GraphicManager", true, sheet.getClass().getClassLoader());
			Object manager = gm.getMethod("getInstance", Component.class).invoke(null, sheet);
			Object frame = call(manager, "getCurrentFrame");
			if (frame == null || call(frame, "getTopSpreadSheet") != sheet) return null;
			Object project = call(frame, "getProject");
			String bound = (String)call(project, "getFileName");
			if (bound == null || !Files.isSameFile(expected, Path.of(bound))) return null;
			Map<String, Object> snapshot = readSheet();
			if (snapshot == null) return null;
			@SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>)snapshot.get("rows");
			int nameColumn = columnOf(sheet, "Field.name");
			for (String name : args.subList(1, args.size()))
				if (!visibleAssociationRow(sheet, nameColumn, rows, name)) return null;
			List<?> frames = (List<?>)call(call(manager, "getFrameManager"), "getDocumentFrames");
			int owners = 0;
			for (Object candidate : frames) {
				Object model = call(candidate, "getProject");
				if (model != null && call(model, "getFileName") instanceof String file
						&& Files.isSameFile(expected, Path.of(file))) owners++;
			}
			Object portfolio = call(call(manager, "getProjectFactory"), "getPortfolio");
			Collection<?> models = (Collection<?>)call(portfolio, "distinctProjects");
			int registered = 0;
			for (Object model : models)
				if (call(model, "getFileName") instanceof String file && Files.isSameFile(expected, Path.of(file))) registered++;
			snapshot.put("registeredOwnerCount", registered);
			snapshot.put("registeredModelCount", models.size());
			snapshot.put("ownerCount", owners);
			snapshot.put("frameCount", frames.size());
			snapshot.put("boundPath", Path.of(bound).toRealPath().toString());
			snapshot.put("projectId", call(project, "getUniqueId"));
			snapshot.put("projectIdentity", System.identityHashCode(project));
			snapshot.put("frameIdentity", System.identityHashCode(frame));
			snapshot.put("dirty", call(project, "needsSaving"));
			snapshot.put("revision", call(call(project, "getMutationState"), "revision"));
			Object history = call(project, "getUndoController");
			snapshot.put("undo", call(history, "getUndoNames", 100));
			snapshot.put("redo", call(history, "getRedoNames", 100));
			return snapshot;
		});
		result.putAll(observed);
	}

	static boolean visibleAssociationRow(JTable sheet, int nameColumn, List<Map<String, Object>> rows, String name) {
		return nameColumn >= 0 && rows.stream().anyMatch(row -> name.equals(row.get("name"))
			&& row.get("start") instanceof String date && !date.isBlank()
			&& sheet.getVisibleRect().intersects(sheet.getCellRect((Integer)row.get("row"), nameColumn, true)));
	}

	private static void requireWarmAssociationScope(Path path) throws Exception {
		String fixture = System.getenv("MP_QA_WARM_ASSOCIATION_SCOPE");
		if (fixture == null || !path.toRealPath().startsWith(Path.of(fixture).toRealPath()))
			throw new IllegalStateException("Warm association receipt requires the owned diagnostic fixture");
	}

	/** Acknowledge only the actual matching owner's save-confirmation dialog, never Save. */
	private void discardWarmAssociation(Path expected, Map<String, Object> result) throws Exception {
		requireWarmAssociationScope(expected);
		final String fileName = expected.getFileName().toString();
		Object[] match = awaitValue("owned unsaved association confirmation", 15, () -> {
			JTable sheet = findTaskSheet();
			if (sheet == null) return null;
			Class<?> gm = Class.forName("com.microproject.ui.frame.GraphicManager", true, sheet.getClass().getClassLoader());
			Object manager = gm.getMethod("getInstance", Component.class).invoke(null, sheet);
			Object frame = call(manager, "getCurrentFrame");
			if (frame == null || call(frame, "getTopSpreadSheet") != sheet) return null;
			Object project = call(frame, "getProject");
			if (!Files.isSameFile(expected, Path.of((String)call(project, "getFileName")))
					|| !Boolean.TRUE.equals(call(project, "needsSaving"))) return null;
			Window owner = SwingUtilities.getWindowAncestor(sheet);
			Class<?> messages = Class.forName("com.microproject.i18n.Messages", true, sheet.getClass().getClassLoader());
			Method getString = messages.getMethod("getString", String.class);
			String prefix = (String)getString.invoke(null, "Message.saveProjectBeforeClosing1");
			String suffix = (String)getString.invoke(null, "Message.saveProjectBeforeClosing2");
			Method format = messages.getMethod("format", String.class, Object[].class);
			String expectedText = (String)format.invoke(null, "Format.threeParts", new Object[]{prefix, fileName, suffix});
			List<Object[]> found = new ArrayList<>();
			for (Window candidate : Window.getWindows()) {
				if (!(candidate instanceof javax.swing.JDialog dialog) || !dialog.isShowing() || dialog.getOwner() != owner) continue;
				List<javax.swing.JOptionPane> panes = new ArrayList<>();
				collect(dialog, javax.swing.JOptionPane.class, panes);
				for (var pane : panes) {
					if (!expectedText.equals(pane.getMessage())
							|| pane.getOptionType() != javax.swing.JOptionPane.YES_NO_CANCEL_OPTION) continue;
					// PopupDialogSupport creates the options in Yes / No / Cancel
					// order, with a stable mnemonic on the actual No button.
					Object[] options = pane.getOptions();
					if (options != null && options.length == 3 && options[1] instanceof AbstractButton button
							&& button.getMnemonic() == KeyEvent.VK_N && button.isShowing() && button.isEnabled())
						found.add(new Object[]{dialog, pane, button, expectedText});
				}
			}
			return found.size() == 1 ? found.getFirst() : null;
		});
		result.put("expectedFile", expected.toRealPath().toString());
		result.put("confirmedMessage", match[3]);
		result.put("decision", "No");
		result.put("passed", true);
		// The normal UI can terminate the JVM immediately. Record the owned prompt
		// and decision before delivering its standard button action.
		write("discard-receipt.json", render(result));
		onEdt(() -> {
			var dialog = (javax.swing.JDialog)match[0];
			var pane = (javax.swing.JOptionPane)match[1];
			var button = (AbstractButton)match[2];
			if (!dialog.isShowing() || !match[3].equals(pane.getMessage()) || !button.isShowing() || !button.isEnabled()
					|| pane.getOptions() == null || pane.getOptions()[1] != button || button.getMnemonic() != KeyEvent.VK_N)
				throw new IllegalStateException("The owned save prompt changed before acknowledgement");
			button.doClick();
			return null;
		});
	}

	private void awaitRows(List<String> names, Map<String, Object> result) throws Exception {
		Map<String, Object> snapshot = awaitValue("task sheet with rows " + names, 60, () -> {
			Map<String, Object> current = readSheet();
			if (current == null) return null;
			@SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) current.get("rows");
			for (String name : names) {
				boolean found = false;
				for (Map<String, Object> row : rows) if (name.equals(row.get("name"))) found = true;
				if (!found) return null;
			}
			// Dates are rendered after the first recalculation; require a non-blank start.
			for (Map<String, Object> row : rows) if (String.valueOf(row.get("start")).isBlank()) return null;
			return current;
		});
		result.putAll(snapshot);
	}

	private void edit(String taskName, String fieldId, String text, Map<String, Object> result) throws Exception {
		JTable sheet = onEdt(LegacyMpoProbe::findTaskSheet);
		if (sheet == null) throw new IllegalStateException("No task sheet is displayed");
		int row = onEdt(() -> rowOf(sheet, taskName));
		if (row < 0) throw new IllegalStateException("Task row not found: " + taskName);
		int column = onEdt(() -> columnOf(sheet, fieldId));
		if (column < 0) throw new IllegalStateException("Task sheet has no column " + fieldId);
		enterCell(sheet, row, column, text);
		result.put("task", taskName);
		result.put("field", fieldId);
		result.put("typed", text);
	}

	private void addTask(int row, String name, Map<String, Object> result) throws Exception {
		JTable sheet = onEdt(LegacyMpoProbe::findTaskSheet);
		if (sheet == null) throw new IllegalStateException("No task sheet is displayed");
		int column = onEdt(() -> columnOf(sheet, "Field.name"));
		if (column < 0) throw new IllegalStateException("Task sheet has no Field.name column");
		enterCell(sheet, row, column, name);
		awaitValue("new task row " + name, 20, () -> rowOf(sheet, name) >= 0 ? Boolean.TRUE : null);
		result.put("row", row);
		result.put("task", name);
	}

	/** Types into one task-sheet cell exactly like a user: click, F2, select all, type, Enter. */
	private boolean watchKnownLock, knownLockWarning;

	/** Only acknowledge the exact already-reported same-process collaboration warning.
	 * Never accept a recovery warning, file dialog, or an unrecognised modal. */
	private void observeKnownLock(Window frame) throws Exception {
		long until = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
		while (System.nanoTime() < until) {
			final Dialog[] warningDialog = new Dialog[1];
			Point point = onEdt(() -> {
				Window active = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
				if (!(active instanceof Dialog d) || !d.isShowing()) return null;
				Window owner = d.getOwner();
				while (owner != null && owner != frame) owner = owner.getOwner();
				if (owner == null || !d.isModal() || !d.isActive()) throw new IllegalStateException("Unexpected active dialog ownership");
				java.util.ArrayDeque<Component> components = new java.util.ArrayDeque<>();
				components.add(d);
				boolean exact = false;
				List<AbstractButton> buttons = new ArrayList<>();
				while (!components.isEmpty()) {
					Component c = components.removeFirst();
					if (!c.isShowing()) continue;
					if (c instanceof Container container) for (Component child : container.getComponents()) components.add(child);
					String text = c instanceof JLabel l ? l.getText() : c instanceof JTextComponent t ? t.getText() : null;
					if ("Cannot edit because the collaboration lock is busy. Please try again.".equals(text)) exact = true;
					if (c instanceof javax.swing.JButton button && button.isEnabled()) buttons.add(button);
				}
				if (!exact || buttons.size() != 1 || !"OK".equalsIgnoreCase(buttons.get(0).getText()))
					throw new IllegalStateException("Unexpected modal; no click sent: " + d.getTitle());
				warningDialog[0] = d;
				AbstractButton button = buttons.get(0);
				Point at = button.getLocationOnScreen(); at.translate(button.getWidth()/2, button.getHeight()/2);
				return at;
			});
			if (point != null) {
				dumpWindows("known-2718-lock-before-ack");
				// A stale screen coordinate must never acknowledge another dialog.
				boolean stillOverOk = onEdt(() -> {
					Window active = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
					if (!(active instanceof Dialog dlg) || !dlg.isModal() || !dlg.isActive()) return false;
					Window owner = dlg.getOwner(); while (owner != null && owner != frame) owner = owner.getOwner();
					if (owner == null) return false;
					Point hit = new Point(point); SwingUtilities.convertPointFromScreen(hit, dlg);
					Component target = SwingUtilities.getDeepestComponentAt(dlg, hit.x, hit.y);
					return target instanceof javax.swing.JButton button && button.isShowing() && button.isEnabled()
						&& "OK".equalsIgnoreCase(button.getText()) && dlg == warningDialog[0];
				});
				if (!stillOverOk) throw new IllegalStateException("Known lock dialog changed before acknowledgement; no click sent");
				clickAt(point);
				knownLockWarning = true;
				return;
			}
			Thread.sleep(40);
		}
	}

	private void enterCell(JTable sheet, int row, int column, String text) throws Exception {
		Rectangle cell = awaitValue("task cell " + row + "," + column + " visible", 15, () -> {
			sheet.scrollRectToVisible(sheet.getCellRect(row, column, false));
			Rectangle bounds = sheet.getCellRect(row, column, false).intersection(sheet.getVisibleRect());
			if (!sheet.isShowing() || bounds.isEmpty()) return null;
			Point origin = sheet.getLocationOnScreen();
			bounds.translate(origin.x, origin.y);
			return bounds;
		});
		activate(onEdt(() -> SwingUtilities.getWindowAncestor(sheet)));
		clickAt(new Point(cell.x + cell.width / 2, cell.y + cell.height / 2));
		awaitValue("task sheet focus", 10, () -> sheet.isFocusOwner() ? Boolean.TRUE : null);
		key(KeyEvent.VK_F2);
		awaitValue("task cell editor", 10, () -> sheet.isEditing() ? Boolean.TRUE : null);
		awaitValue("task editor focus", 10, () -> {
			Component focused = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
			Component editor = sheet.getEditorComponent();
			return focused != null && editor != null && (focused == editor || SwingUtilities.isDescendingFrom(focused, editor))
				? Boolean.TRUE : null;
		});
		ctrl(KeyEvent.VK_A);
		typeText(text);
		key(KeyEvent.VK_ENTER);
		if (watchKnownLock) observeKnownLock(onEdt(() -> SwingUtilities.getWindowAncestor(sheet)));
		awaitValue("task cell commit", 15, () -> !sheet.isEditing() ? Boolean.TRUE : null);
	}

	/** Drags from one task bar to another in the Gantt chart, which creates a Finish-to-Start link. */
	private void link(String fromTask, String toTask, Map<String, Object> result) throws Exception {
		widenGantt(result);
		centerGantt(fromTask, toTask);
		Point source = ganttBarPoint(fromTask);
		Point target = ganttBarPoint(toTask);
		activate(onEdt(() -> SwingUtilities.getWindowAncestor(findGantt())));
		// Re-read after any scroll so both points belong to the same viewport.
		source = ganttBarPoint(fromTask);
		target = ganttBarPoint(toTask);
		result.put("sourcePoint", source.x + "," + source.y);
		result.put("targetPoint", target.x + "," + target.y);
		Point start = source, end = target;
		List<String> events = new ArrayList<>();
		java.awt.event.MouseAdapter tracker = new java.awt.event.MouseAdapter() {
			@Override public void mousePressed(java.awt.event.MouseEvent event) { events.add("press " + event.getX() + "," + event.getY()); }
			@Override public void mouseReleased(java.awt.event.MouseEvent event) { events.add("release " + event.getX() + "," + event.getY()); }
			@Override public void mouseDragged(java.awt.event.MouseEvent event) { if (events.size() < 60) events.add("drag " + event.getX() + "," + event.getY()); }
		};
		Component gantt = onEdt(LegacyMpoProbe::findGantt);
		onEdt(() -> { gantt.addMouseListener(tracker); gantt.addMouseMotionListener(tracker); return null; });
		Rectangle viewBefore = onEdt(() -> ((javax.swing.JComponent) gantt).getVisibleRect());
		moveTo(start);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		try {
			// Leave the source row vertically first, then slide along the destination row.
			int steps = 10;
			for (int step = 1; step <= steps; step++) moveTo(new Point(start.x + step % 2, start.y + (end.y - start.y) * step / steps));
			for (int step = 1; step <= steps; step++) moveTo(new Point(start.x + (end.x - start.x) * step / steps, end.y));
			moveTo(end);
		} finally {
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		}
		Object dependency;
		try {
			dependency = awaitValue("Gantt dependency " + fromTask + " -> " + toTask, 20, () -> {
				Object task = ganttTask(toTask);
				if (task == null) return null;
				Collection<?> predecessors = (Collection<?>) call(task, "getPredecessorList");
				return predecessors.isEmpty() ? null : predecessors.iterator().next();
			});
		} catch (IllegalStateException timeout) {
			Rectangle viewAfter = onEdt(() -> ((javax.swing.JComponent) gantt).getVisibleRect());
			throw new IllegalStateException(timeout.getMessage() + "; source " + start + " target " + end + "; gantt view before "
				+ viewBefore + " after " + viewAfter + "; mouse events " + events);
		} finally {
			onEdt(() -> { gantt.removeMouseListener(tracker); gantt.removeMouseMotionListener(tracker); return null; });
		}
		Object predecessor = call(dependency, "getPredecessor");
		result.put("dependencyPredecessor", String.valueOf(call(predecessor, "getName")));
		result.put("dependencySuccessor", toTask);
		result.put("dependencyKind", String.valueOf(call(dependency, "getDependencyKind")));
		result.put("dependencyLag", String.valueOf(call(dependency, "getLag")));
		result.put("mouseEvents", events);
	}

	/** Scrolls the chart so both bars sit mid-viewport; a drag near an edge would auto-scroll away from its target. */
	private void centerGantt(String firstTask, String secondTask) throws Exception {
		onEdt(() -> {
			Component gantt = findGantt();
			javax.swing.JViewport viewport = (javax.swing.JViewport) gantt.getParent();
			double sum = 0;
			for (String name : new String[] { firstTask, secondTask }) {
				Object task = ganttTask(name);
				if (task == null) throw new IllegalStateException("Gantt has no task " + name);
				double start = ((Number) call(task, "getStart")).doubleValue();
				double end = ((Number) call(task, "getEnd")).doubleValue();
				sum += ((Number) call(call(gantt, "getCoord"), "toX", (start + end) / 2d)).doubleValue();
			}
			int target = (int) Math.round(sum / 2d) - viewport.getWidth() / 2;
			int max = Math.max(0, gantt.getWidth() - viewport.getWidth());
			viewport.setViewPosition(new Point(Math.max(0, Math.min(max, target)), viewport.getViewPosition().y));
			return null;
		});
		Thread.sleep(400);
	}

	/** Drags the sheet/chart splitter left so the Gantt viewport is wide enough that drags need no auto-scroll. */
	private void widenGantt(Map<String, Object> result) throws Exception {
		Component gantt = awaitValue("Gantt chart", 20, LegacyMpoProbe::findGantt);
		javax.swing.JSplitPane split = onEdt(() -> {
			for (Component parent = gantt.getParent(); parent != null; parent = parent.getParent())
				if (parent instanceof javax.swing.JSplitPane pane) return pane;
			return null;
		});
		int before = onEdt(() -> ((javax.swing.JViewport) gantt.getParent()).getWidth());
		result.put("ganttViewportWidthBefore", before);
		if (split == null || before >= 600) return;
		Component divider = onEdt(() -> ((javax.swing.plaf.basic.BasicSplitPaneUI) split.getUI()).getDivider());
		Point from = onEdt(() -> {
			Point origin = divider.getLocationOnScreen();
			return new Point(origin.x + divider.getWidth() / 2, origin.y + Math.min(divider.getHeight() / 2, 200));
		});
		int targetX = onEdt(() -> split.getLocationOnScreen().x + 160);
		activate(onEdt(() -> SwingUtilities.getWindowAncestor(split)));
		moveTo(from);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		try {
			int steps = 12;
			for (int step = 1; step <= steps; step++) moveTo(new Point(from.x + (targetX - from.x) * step / steps, from.y));
		} finally {
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		}
		awaitValue("wide Gantt viewport", 15, () -> ((javax.swing.JViewport) gantt.getParent()).getWidth() >= 500 ? Boolean.TRUE : null);
		result.put("ganttViewportWidthAfter", onEdt(() -> ((javax.swing.JViewport) gantt.getParent()).getWidth()));
	}

	/** Reads every task bar's span and dependencies from the Gantt chart's own model. */
	private void dependencies(Map<String, Object> result) throws Exception {
		List<Map<String, Object>> tasks = onEdt(() -> {
			Component gantt = findGantt();
			if (gantt == null) throw new IllegalStateException("No Gantt chart is displayed");
			Object cache = call(call(gantt, "getModel"), "getCache");
			Object coord = call(gantt, "getCoord");
			List<Map<String, Object>> found = new ArrayList<>();
			int size = ((Number) call(cache, "getSize")).intValue();
			for (int row = 0; row < size; row++) {
				Object impl = call(call(call(cache, "getElementAt", row), "getNode"), "getImpl");
				if (impl == null || !hasMethod(impl, "getStart")) continue;
				double start = ((Number) call(impl, "getStart")).doubleValue();
				double end = ((Number) call(impl, "getEnd")).doubleValue();
				Map<String, Object> entry = new LinkedHashMap<>();
				entry.put("row", row);
				entry.put("name", String.valueOf(call(impl, "getName")));
				entry.put("modelStartDate", java.time.Instant.ofEpochMilli((long) start).atZone(ZoneId.of("UTC")).toLocalDate().toString());
				entry.put("modelEndDate", java.time.Instant.ofEpochMilli((long) end).atZone(ZoneId.of("UTC")).toLocalDate().toString());
				entry.put("barLeftPx", Math.round(((Number) call(coord, "toX", start)).doubleValue()));
				entry.put("barRightPx", Math.round(((Number) call(coord, "toX", end)).doubleValue()));
				List<Map<String, Object>> predecessors = new ArrayList<>();
				for (Object dependency : (Collection<?>) call(impl, "getPredecessorList")) {
					Map<String, Object> link = new LinkedHashMap<>();
					link.put("predecessor", String.valueOf(call(call(dependency, "getPredecessor"), "getName")));
					link.put("kind", String.valueOf(call(dependency, "getDependencyKind")));
					link.put("lag", String.valueOf(call(dependency, "getLag")));
					predecessors.add(link);
				}
				entry.put("predecessors", predecessors);
				found.add(entry);
			}
			return found;
		});
		result.put("tasks", tasks);
	}

	private Point ganttBarPoint(String taskName) throws Exception {
		for (int attempt = 0; attempt < 8; attempt++) {
			Point point = onEdt(() -> {
				Component gantt = findGantt();
				if (gantt == null) return null;
				Object model = call(gantt, "getModel");
				Object cache = call(model, "getCache");
				int size = ((Number) call(cache, "getSize")).intValue();
				for (int row = 0; row < size; row++) {
					Object node = call(cache, "getElementAt", row);
					Object impl = call(call(node, "getNode"), "getImpl");
					if (impl == null || !hasMethod(impl, "getStart") || !taskName.equals(call(impl, "getName"))) continue;
					double start = ((Number) call(impl, "getStart")).doubleValue();
					double end = ((Number) call(impl, "getEnd")).doubleValue();
					Object coord = call(gantt, "getCoord");
					int x = (int) Math.round(((Number) call(coord, "toX", (start + end) / 2d)).doubleValue());
					Object ui = call(gantt, "getUI");
					double barY = ((Number) call(ui, "getBarY", row)).doubleValue();
					Object shape = call(call(ui, "getGanttRenderer"), "barShapeFor", node);
					double offset = ((Number) call(shape, "offset")).doubleValue();
					int height = Math.max(4, ((Number) call(gantt, "getRowHeight")).intValue());
					Rectangle visible = ((javax.swing.JComponent) gantt).getVisibleRect();
					int baseY = (int) Math.ceil(barY + offset) + 1;
					if (!visible.contains(x, baseY)) {
						((javax.swing.JComponent) gantt).scrollRectToVisible(new Rectangle(x - 80, baseY - 30, 160, 60));
						return new Point(Integer.MIN_VALUE, row);
					}
					for (int y = baseY; y < baseY + height; y++) {
						Object zone = call(ui, "getNodeAt", (double) x, (double) y);
						if (zone == null || call(zone, "getObject") != node) continue;
						Point screen = new Point(x, y);
						SwingUtilities.convertPointToScreen(screen, gantt);
						return screen;
					}
					throw new IllegalStateException("Gantt row " + row + " for " + taskName + " has no addressable bar at x=" + x);
				}
				throw new IllegalStateException("Gantt has no bar for task " + taskName);
			});
			if (point.x != Integer.MIN_VALUE) return point;
			Thread.sleep(250);
		}
		throw new IllegalStateException("Gantt bar for " + taskName + " could not be scrolled into view");
	}

	private static Object ganttTask(String taskName) throws Exception {
		Component gantt = findGantt();
		if (gantt == null) return null;
		Object cache = call(call(gantt, "getModel"), "getCache");
		int size = ((Number) call(cache, "getSize")).intValue();
		for (int row = 0; row < size; row++) {
			Object impl = call(call(call(cache, "getElementAt", row), "getNode"), "getImpl");
			if (impl != null && hasMethod(impl, "getStart") && taskName.equals(call(impl, "getName"))) return impl;
		}
		return null;
	}

	/** File tab, then a Backstage destination, then one of its commands (all by physical clicks). */
	private void backstage(String page, String commandId, Map<String, Object> result) throws Exception {
		Window main = onEdt(LegacyMpoProbe::findMainWindow);
		activate(main);
		click(awaitValue("File tab", 15, () -> findNamed(main, "microProjectRibbonTab-FileRibbonTask")));
		awaitValue("Backstage view", 15, () -> findNamed(main, "officeBackstageView"));
		click(awaitValue("Backstage page " + page, 15, () -> findNamed(main, "officeBackstageNav-" + page)));
		Component command = awaitValue("Backstage command " + commandId, 15, () -> {
			Component candidate = findNamed(main, "officeBackstageCommand-" + commandId);
			return candidate != null && candidate.isEnabled() ? candidate : null;
		});
		click(command);
		result.put("page", page);
		result.put("command", commandId);
	}

	/** Physically switches a backward plan to forward scheduling in Project Information. */
	private void toggleBackwardDirection(Map<String, Object> result) throws Exception {
		backstage("info", "RibbonBackstageProjectInformation", result);
		Window dialog = awaitValue("Project Information for the direction change", 20, () -> {
			for (Window window : Window.getWindows())
				if (window.isShowing() && window.getClass().getName().endsWith(".ProjectInformationDialog")) return window;
			return null;
		});
		javax.swing.JCheckBox forward = (javax.swing.JCheckBox) onEdt(() -> {
			List<?> maps = (List<?>) declaredField(dialog, "maps");
			return call(maps.get(0), "existingComponent", "Field.forward");
		});
		Object project = onEdt(() -> call(dialog, "getObject"));
		if (forward == null || !onEdt(() -> forward.isShowing() && forward.isEnabled()))
			throw new IllegalStateException("The Project Information direction switch is not available");
		if (onEdt(forward::isSelected) || onEdt(() -> Boolean.TRUE.equals(call(project, "isForward"))))
			throw new IllegalStateException("Expected backward scheduling before the direction change");
		result.put("boundPath", onEdt(() -> String.valueOf(call(project, "getFileName"))));
		activate(dialog);
		click(forward);
		awaitValue("direction checkbox selected by the click", 10, () -> forward.isSelected() ? Boolean.TRUE : null);
		result.put("afterClick", onEdt(forward::isSelected) ? "forward" : "backward");
		AbstractButton ok = (AbstractButton) onEdt(() -> declaredField(dialog, "ok"));
		if (ok == null || !onEdt(() -> ok.isShowing() && ok.isEnabled()))
			throw new IllegalStateException("Project Information OK is not available");
		click(ok);
		awaitValue("Project Information closed via OK", 15, () -> !dialog.isShowing() ? Boolean.TRUE : null);
		result.put("dialogResult", onEdt(() -> call(dialog, "getDialogResult")));
		result.put("afterOk", onEdt(() -> Boolean.TRUE.equals(call(project, "isForward"))) ? "forward" : "backward");
	}

	/** Physically opens Project Information and reads its visible controls and bound document. */
	private void backwardInfo(String editFinish, boolean exportStandardMspdi, Map<String, Object> result) throws Exception {
		backstage("info", "RibbonBackstageProjectInformation", result);
		Window dialog = awaitValue("Project Information", 20, () -> {
			for (Window window : Window.getWindows()) {
				if (window.isShowing() && window.getClass().getName().endsWith(".ProjectInformationDialog")) return window;
			}
			return null;
		});
		if (editFinish != null) {
			Object finish = onEdt(() -> {
				List<?> maps = (List<?>) declaredField(dialog, "maps");
				return call(maps.get(0), "existingComponent", "Field.finishDate");
			});
			Object project = onEdt(() -> call(dialog, "getObject"));
			JTextComponent editor = (JTextComponent) onEdt(() -> call(finish, "getFormattedTextField"));
			result.put("editBefore", onEdt(() -> readBackwardFinishEdit(dialog, editor, finish, project)));
			if (!onEdt(() -> editor.isShowing() && editor.isEnabled() && editor.isEditable()))
				throw new IllegalStateException("Project Information finish date is not editable");
			activate(dialog);
			click(editor);
			awaitValue("finish editor physical focus", 5, () -> editor.isFocusOwner() ? Boolean.TRUE : null);
			ctrl(KeyEvent.VK_A);
			typeText(editFinish);
			result.put("typedFinish", onEdt(editor::getText));
			if (!editFinish.equals(result.get("typedFinish")))
				throw new IllegalStateException("Finish text did not arrive unchanged: " + result.get("typedFinish"));
			result.put("editTyped", onEdt(() -> readBackwardFinishEdit(dialog, editor, finish, project)));
			key(KeyEvent.VK_TAB);
			robot.waitForIdle();
			result.put("editAfterTab", onEdt(() -> readBackwardFinishEdit(dialog, editor, finish, project)));
			AbstractButton ok = (AbstractButton) onEdt(() -> declaredField(dialog, "ok"));
			if (ok == null || !onEdt(() -> ok.isShowing() && ok.isEnabled()))
				throw new IllegalStateException("Project Information OK is not available");
			click(ok);
			awaitValue("Project Information closed via OK", 15, () -> !dialog.isShowing() ? Boolean.TRUE : null);
			result.put("editAfterOk", onEdt(() -> readBackwardFinishEdit(dialog, editor, finish, project)));
			return;
		}
		onEdt(() -> {
			List<?> maps = (List<?>) declaredField(dialog, "maps");
			if (maps.isEmpty()) throw new IllegalStateException("Project Information has no General field map");
			Object general = maps.get(0);
			javax.swing.JCheckBox forward = (javax.swing.JCheckBox) call(general, "existingComponent", "Field.forward");
			Component start = (Component) call(general, "existingComponent", "Field.startDate");
			Component finish = (Component) call(general, "existingComponent", "Field.finishDate");
			if (forward == null || start == null || finish == null ||
					!forward.isShowing() || !start.isShowing() || !finish.isShowing())
				throw new IllegalStateException("Project Information General controls are not visible");
			readProjectDate(result, "start", start);
			readProjectDate(result, "finish", finish);
			result.put("forwardSelected", forward.isSelected() ? "forward" : "backward");
			Object project = call(dialog, "getObject");
			result.put("projectName", String.valueOf(call(project, "getName")));
			result.put("boundPath", String.valueOf(call(project, "getFileName")));
			result.put("modelDirection", Boolean.TRUE.equals(call(project, "isForward")) ? "forward" : "backward");
			List<Map<String, Object>> tasks = new ArrayList<>();
			for (Object task : (Collection<?>) call(project, "getTaskList")) {
				String name = String.valueOf(call(task, "getName"));
				if (!name.matches("Backward QA T[123]")) continue;
				tasks.add(Map.of("name", name, "start", wireDate(((Number) call(task, "getStart")).longValue()),
					"finish", wireDate(((Number) call(task, "getEnd")).longValue()),
					"constraintKind", ((Enum<?>) call(task, "getConstraintTypeKind")).name(),
					"constraintDate", wireDate(((Number) call(task, "getConstraintDate")).longValue())));
			}
			result.put("schedule", tasks);
			result.put("calculationState", call(call(project, "getSchedulingAlgorithm"), "getCalculationStateCount"));
			if (exportStandardMspdi) {
				// The serializer that Save As XML uses, called on the document this process loaded; not the MPO writer.
				Object serializer = Class.forName("com.microproject.exchange.serialize.MSPDISerializer", true,
					project.getClass().getClassLoader()).getConstructor().newInstance();
				var bytes = new java.io.ByteArrayOutputStream();
				call(serializer, "saveProjectOrThrow", project, bytes);
				result.put("standardMspdiBase64", java.util.Base64.getEncoder().encodeToString(bytes.toByteArray()));
			}
			return null;
		});
		AbstractButton cancel = (AbstractButton) onEdt(() -> declaredField(dialog, "cancel"));
		if (cancel == null || !onEdt(cancel::isShowing)) throw new IllegalStateException("Project Information Cancel is not visible");
		click(cancel);
		awaitValue("Project Information closed via Cancel", 15, () -> !dialog.isShowing() ? Boolean.TRUE : null);
	}

	private static Map<String, Object> readBackwardFinishEdit(Window dialog, JTextComponent editor,
			Object field, Object project) throws Exception {
		Map<String, Object> state = new LinkedHashMap<>();
		state.put("text", editor.getText());
		state.put("editorFocused", editor.isFocusOwner());
		state.put("dialogShowing", dialog.isShowing());
		state.put("dialogResult", call(dialog, "getDialogResult"));
		Object date = call(field, "getDateValue");
		state.put("editorDate", date instanceof java.util.Date d ? wireDate(d.getTime()) : null);
		state.put("boundModelFinish", wireDate(((Number) call(project, "getFinishDate")).longValue()));
		return state;
	}

	private static void readProjectDate(Map<String, Object> result, String prefix, Component field) throws Exception {
		JTextComponent editor = (JTextComponent) call(field, "getFormattedTextField");
		if (!editor.isShowing()) throw new IllegalStateException("Hidden Project Information " + prefix + " editor");
		result.put(prefix + "Text", editor.getText());
		result.put(prefix + "Day", canonicalDate(editor.getText()));
		Object actual = call(field, "getDateValue");
		if (!(actual instanceof java.util.Date date)) throw new IllegalStateException("Unparseable " + prefix + " editor");
		result.put(prefix + "EditorValue", wireDate(date.getTime()));
	}

	private static String wireDate(long millis) {
		return DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss")
			.withZone(ZoneId.of("UTC")).format(java.time.Instant.ofEpochMilli(millis));
	}

	private void backwardHistory(String command, Map<String, Object> result) throws Exception {
		Window main = onEdt(LegacyMpoProbe::findMainWindow);
		activate(main);
		awaitValue("document window active before history shortcut", 5, () -> main.isActive() ? Boolean.TRUE : null);
		ctrl(switch (command) {
			case "undo" -> KeyEvent.VK_Z;
			case "redo" -> KeyEvent.VK_Y;
			default -> throw new IllegalArgumentException("Unknown history shortcut: " + command);
		});
		robot.waitForIdle();
		result.put("historyShortcut", command);
	}

	private void projectRibbonCommand(String commandId, Map<String, Object> result) throws Exception {
		Window main = onEdt(LegacyMpoProbe::findMainWindow);
		activate(main);
		click(awaitValue("Project tab", 15, () -> findNamed(main, "microProjectRibbonTab-ProjectRibbonTask")));
		// The Project ribbon group may be collapsed into a popup at this window width.
		Object[] route = awaitValue(commandId, 20, () -> {
			List<AbstractButton> buttons = new ArrayList<>();
			collect(main, AbstractButton.class, buttons);
			for (AbstractButton button : buttons)
				if (isCommand(button, commandId) && button.isShowing() && button.isEnabled()) return new Object[] { null, button };
			for (AbstractButton button : buttons) {
				if (!button.isShowing() || !(button.getClientProperty("MicroProject.ribbonCollapsedPopup") instanceof javax.swing.JPopupMenu popup)) continue;
				List<AbstractButton> inner = new ArrayList<>();
				collect(popup, AbstractButton.class, inner);
				for (AbstractButton candidate : inner) if (isCommand(candidate, commandId)) return new Object[] { button, candidate };
			}
			return null;
		});
		AbstractButton command = (AbstractButton) route[1];
		if (route[0] != null) {
			result.put("route", "ribbon group popup click, then command click");
			click((Component) route[0]);
			awaitValue(commandId + " in the opened group", 15, () -> command.isShowing() && command.isEnabled() ? Boolean.TRUE : null);
		} else {
			result.put("route", "ribbon command click");
		}
		click(command);
		result.put("command", commandId);
	}

	/** Opens Project > CCPM settings, reads the displayed critical-chain indicator and closes the dialog. */
	private void ccpm(Map<String, Object> result) throws Exception {
		projectRibbonCommand("RibbonCCPMSettings", result);
		Window dialog = awaitValue("CCPM settings dialog", 20, () -> {
			for (Window window : Window.getWindows())
				if (window.isShowing() && window.getClass().getName().endsWith("ResourceLevelingDialogBox")) return window;
			return null;
		});
		String status = awaitValue("CCPM status", 40, () -> {
			List<JTextComponent> texts = new ArrayList<>();
			collect(dialog, JTextComponent.class, texts);
			for (JTextComponent text : texts)
				if (text.isShowing() && text.getText() != null && text.getText().contains("Critical chain:")) return text.getText();
			return null;
		});
		java.util.regex.Matcher matcher = java.util.regex.Pattern
			.compile("Critical chain: (\\d+) task\\(s\\); recommended project buffer: (.*?)\\.(?: Project buffer:|$)").matcher(status);
		result.put("dialogTitle", onEdt(() -> dialog instanceof Dialog d ? d.getTitle() : dialog.getName()));
		result.put("status", status);
		if (matcher.find()) {
			result.put("criticalChainTasks", matcher.group(1));
			result.put("recommendedProjectBuffer", matcher.group(2));
		} else {
			result.put("criticalChainTasks", "unparsed");
			result.put("recommendedProjectBuffer", "unparsed");
		}
		List<AbstractButton> buttons = new ArrayList<>();
		onEdt(() -> { collect(dialog, AbstractButton.class, buttons); return null; });
		AbstractButton close = null;
		for (AbstractButton button : buttons) if (button.isShowing() && "Close".equals(button.getText())) close = button;
		if (close == null) throw new IllegalStateException("CCPM settings dialog has no Close button");
		click(close);
		awaitValue("CCPM settings dialog closed", 15, () -> !dialog.isShowing() ? Boolean.TRUE : null);
	}

	private static boolean isCommand(AbstractButton button, String id) {
		return id.equals(button.getActionCommand()) || id.equals(button.getName());
	}

	private void createProject(String name, String startDate, Map<String, Object> result) throws Exception {
		Window dialog = awaitValue("New project dialog", 30, () -> {
			for (Window window : Window.getWindows())
				if (window.isShowing() && window.getClass().getName().endsWith(".ProjectDialog")) return window;
			return null;
		});
		activate(dialog);
		JTextComponent nameField = (JTextComponent) onEdt(() -> declaredField(dialog, "name"));
		click(nameField);
		ctrl(KeyEvent.VK_A);
		typeText(name);
		Component dateChooser = (Component) onEdt(() -> declaredField(dialog, "startDateChooser"));
		JTextComponent dateField = onEdt(() -> {
			if (dateChooser instanceof JTextComponent text) return text;
			List<JTextComponent> texts = new ArrayList<>();
			collect((Container) dateChooser, JTextComponent.class, texts);
			return texts.isEmpty() ? null : texts.get(0);
		});
		if (dateField == null) throw new IllegalStateException("Start date chooser has no text field");
		result.put("defaultStartText", onEdt(dateField::getText));
		click(dateField);
		ctrl(KeyEvent.VK_A);
		typeText(startDate);
		key(KeyEvent.VK_TAB);
		result.put("typedName", onEdt(nameField::getText));
		result.put("typedStart", onEdt(dateField::getText));
		if (!name.equals(onEdt(nameField::getText))) throw new IllegalStateException("Project name was not typed: " + onEdt(nameField::getText));
		List<AbstractButton> buttons = new ArrayList<>();
		onEdt(() -> { collect(dialog, AbstractButton.class, buttons); return null; });
		AbstractButton ok = null;
		for (AbstractButton button : buttons) if (button.isShowing() && "OK".equals(button.getText())) ok = button;
		if (ok == null) throw new IllegalStateException("New project dialog has no OK button");
		click(ok);
		awaitValue("new project task sheet", 60, () -> findTaskSheet() != null && !dialog.isShowing() ? Boolean.TRUE : null);
	}

	// ------------------------------------------------------------- sheet reading

	private static Window findMainWindow() {
		for (Window window : Window.getWindows()) {
			if (window.isShowing() && window instanceof Frame frame && !(window instanceof Dialog)
					&& (frame.getTitle() == null || frame.getTitle().toLowerCase().contains("microproject"))) return window;
		}
		for (Window window : Window.getWindows())
			if (window.isShowing() && window instanceof Frame && !(window instanceof Dialog)) return window;
		return null;
	}

	private static JTable findTaskSheet() {
		for (Window window : Window.getWindows()) if (window.isShowing()) {
			List<JTable> tables = new ArrayList<>();
			collect(window, JTable.class, tables);
			for (JTable table : tables)
				if (table.isShowing() && columnOf(table, "Field.name") >= 0 && columnOf(table, "Field.start") >= 0) return table;
		}
		return null;
	}

	private static Map<String, Object> readSheet() {
		JTable table = findTaskSheet();
		if (table == null) return null;
		int name = columnOf(table, "Field.name"), duration = columnOf(table, "Field.duration"),
			start = columnOf(table, "Field.start"), finish = columnOf(table, "Field.finish"),
			predecessors = columnOf(table, "Field.predecessors"), workPct = columnOf(table, "Field.percentWorkComplete");
		List<Map<String, Object>> rows = new ArrayList<>();
		for (int row = 0; row < table.getRowCount(); row++) {
			String taskName = renderedText(table, row, name);
			if (taskName.isBlank()) continue;
			Map<String, Object> entry = new LinkedHashMap<>();
			entry.put("row", row);
			entry.put("name", taskName);
			entry.put("duration", duration < 0 ? "" : renderedText(table, row, duration));
			String startText = renderedText(table, row, start);
			entry.put("start", startText);
			entry.put("startDate", canonicalDate(startText));
			String finishText = finish < 0 ? "" : renderedText(table, row, finish);
			entry.put("finish", finishText);
			entry.put("finishDate", finish < 0 ? "" : canonicalDate(finishText));
			entry.put("predecessors", predecessors < 0 ? "" : renderedText(table, row, predecessors));
			entry.put("percentWorkComplete", workPct < 0 ? "" : renderedText(table, row, workPct));
			rows.add(entry);
		}
		Map<String, Object> snapshot = new LinkedHashMap<>();
		Window window = SwingUtilities.getWindowAncestor(table);
		snapshot.put("windowTitle", window instanceof Frame frame ? frame.getTitle() : String.valueOf(window));
		snapshot.put("columns", columnIds(table));
		snapshot.put("rows", rows);
		return snapshot;
	}

	private static List<String> columnIds(JTable table) {
		List<String> ids = new ArrayList<>();
		for (int column = 0; column < table.getColumnCount(); column++) ids.add(fieldId(table, column));
		return ids;
	}

	private static int columnOf(JTable table, String fieldId) {
		for (int column = 0; column < table.getColumnCount(); column++)
			if (fieldId.equals(fieldId(table, column))) return column;
		return -1;
	}

	private static int rowOf(JTable table, String taskName) {
		int name = columnOf(table, "Field.name");
		if (name < 0) return -1;
		for (int row = 0; row < table.getRowCount(); row++) if (taskName.equals(renderedText(table, row, name))) return row;
		return -1;
	}

	private static String renderedText(JTable table, int row, int column) {
		TableCellRenderer renderer = table.getCellRenderer(row, column);
		Component component = table.prepareRenderer(renderer, row, column);
		List<String> fragments = new ArrayList<>();
		collectRenderedText(component, fragments);
		return String.join(" ", fragments).trim();
	}

	private static void collectRenderedText(Component component, List<String> fragments) {
		if (component instanceof JLabel label && label.getText() != null && !label.getText().isBlank())
			fragments.add(label.getText().trim());
		else if (component instanceof JTextComponent text && !text.getText().isBlank())
			fragments.add(text.getText().trim());
		else if (component instanceof Container nested)
			for (Component child : nested.getComponents()) collectRenderedText(child, fragments);
	}

	private static String fieldId(JTable table, int column) {
		try {
			Object field = table.getColumnModel().getClass().getMethod("getFieldInViewColumn", int.class)
				.invoke(table.getColumnModel(), column);
			return String.valueOf(field.getClass().getMethod("getId").invoke(field));
		} catch (ReflectiveOperationException inaccessible) { return ""; }
	}

	private static String canonicalDate(String displayed) {
		String value = displayed.trim();
		java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(\\d{1,4})[./-](\\d{1,2})[./-](\\d{1,4})").matcher(value);
		if (matcher.find()) {
			String first = matcher.group(1), second = matcher.group(2), third = matcher.group(3);
			value = first.length() == 4 ? first + "-" + second + "-" + third : first + "/" + second + "/" + third;
		}
		for (DateTimeFormatter format : List.of(DateTimeFormatter.ofPattern("M/d/uuuu"),
				DateTimeFormatter.ofPattern("M/d/uu"), DateTimeFormatter.ofPattern("uuuu/M/d"),
				DateTimeFormatter.ofPattern("uuuu-M-d"), DateTimeFormatter.ofPattern("M月d日, uuuu年"),
				DateTimeFormatter.ofPattern("uuuu年M月d日"))) {
			try { return java.time.LocalDate.parse(value, format).toString(); }
			catch (RuntimeException ignored) { }
		}
		return "unparsed:" + value;
	}

	// ------------------------------------------------------------ Swing helpers

	private static Component findGantt() {
		for (Window window : Window.getWindows()) if (window.isShowing()) {
			List<Component> all = new ArrayList<>();
			collect(window, Component.class, all);
			for (Component component : all) {
				for (Class<?> type = component.getClass(); type != null; type = type.getSuperclass())
					if (type.getName().equals("com.microproject.ui.view.gantt.Gantt") && component.isShowing()) return component;
			}
		}
		return null;
	}

	private static Component findNamed(Container root, String name) {
		List<Component> all = new ArrayList<>();
		collect(root, Component.class, all);
		for (Component component : all) if (component.isShowing() && name.equals(component.getName())) return component;
		return null;
	}

	private static Object declaredField(Object target, String name) {
		for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
			try {
				java.lang.reflect.Field field = type.getDeclaredField(name);
				field.setAccessible(true);
				return field.get(target);
			} catch (NoSuchFieldException missingHere) {
				// The registered application field may belong to a superclass.
			} catch (IllegalAccessException inaccessible) {
				throw new IllegalStateException("Inaccessible field " + name, inaccessible);
			}
		}
		throw new IllegalStateException("Missing field " + name);
	}

	private static <T extends Component> void collect(Container root, Class<T> type, List<T> found) {
		if (type.isInstance(root)) found.add(type.cast(root));
		for (Component child : root.getComponents()) if (child instanceof Container nested) collect(nested, type, found);
	}

	private static boolean hasMethod(Object target, String name) {
		for (Method method : target.getClass().getMethods()) if (method.getName().equals(name) && method.getParameterCount() == 0) return true;
		return false;
	}

	/** Calls a no-security-boundary method by name and arity on an application object. */
	private static Object call(Object target, String name, Object... args) throws Exception {
		for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
			List<Method> methods = new ArrayList<>(List.of(type.getDeclaredMethods()));
			if (type == target.getClass()) methods.addAll(List.of(type.getMethods()));
			for (Method method : methods) {
				if (!method.getName().equals(name) || method.getParameterCount() != args.length) continue;
				Class<?>[] parameters = method.getParameterTypes();
				boolean match = true;
				for (int index = 0; index < parameters.length; index++) match &= accepts(parameters[index], args[index]);
				if (!match) continue;
				method.setAccessible(true);
				return method.invoke(target, args);
			}
		}
		throw new NoSuchMethodException(target.getClass().getName() + "." + name);
	}

	private static boolean accepts(Class<?> parameter, Object argument) {
		if (argument == null) return !parameter.isPrimitive();
		if (parameter == int.class) return argument instanceof Integer;
		if (parameter == double.class) return argument instanceof Double;
		if (parameter == long.class) return argument instanceof Long;
		if (parameter == boolean.class) return argument instanceof Boolean;
		return parameter.isInstance(argument);
	}

	private static <T> T onEdt(EdtCall<T> call) throws Exception {
		if (SwingUtilities.isEventDispatchThread()) return call.run();
		java.util.concurrent.FutureTask<T> task = new java.util.concurrent.FutureTask<>(call::run);
		SwingUtilities.invokeLater(task);
		try {
			return task.get(10, TimeUnit.SECONDS);
		} catch (java.util.concurrent.ExecutionException failure) {
			if (failure.getCause() instanceof Exception cause) throw cause;
			throw failure;
		}
	}

	/** Polls a value on the EDT until it is non-null; fails with the description after the deadline. */
	private static <T> T awaitValue(String description, int seconds, EdtCall<T> supplier) throws Exception {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
		Exception last = null;
		while (System.nanoTime() < deadline) {
			try {
				T value = onEdt(supplier);
				if (value != null) return value;
			} catch (java.util.concurrent.TimeoutException | java.lang.reflect.InvocationTargetException transientFailure) {
				last = transientFailure;
			}
			Thread.sleep(120);
		}
		throw new IllegalStateException("Timed out after " + seconds + "s waiting for " + description
			+ (last == null ? "" : " (" + last + ")"));
	}

	// -------------------------------------------------------------- Robot input

	private void activate(Window window) throws Exception {
		onEdt(() -> { window.toFront(); window.requestFocus(); return null; });
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (!onEdt(window::isActive) && System.nanoTime() < deadline) Thread.sleep(100);
	}

	private void click(Component component) throws Exception {
		Point point = awaitValue("component on screen", 10, () -> {
			if (!component.isShowing() || component.getWidth() <= 0) return null;
			Point origin = component.getLocationOnScreen();
			return new Point(origin.x + component.getWidth() / 2, origin.y + component.getHeight() / 2);
		});
		clickAt(point);
	}

	private void clickAt(Point point) throws Exception {
		moveTo(point);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}

	private void moveTo(Point point) throws Exception {
		robot.mouseMove(point.x, point.y);
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (!MouseInfo.getPointerInfo().getLocation().equals(point) && System.nanoTime() < deadline) {
			robot.mouseMove(point.x, point.y);
			Thread.sleep(25);
		}
		if (!MouseInfo.getPointerInfo().getLocation().equals(point))
			throw new IllegalStateException("Robot pointer did not reach " + point + "; at " + MouseInfo.getPointerInfo().getLocation());
	}

	private void key(int keyCode) {
		robot.keyPress(keyCode);
		robot.keyRelease(keyCode);
	}

	private void ctrl(int keyCode) {
		robot.keyPress(KeyEvent.VK_CONTROL);
		key(keyCode);
		robot.keyRelease(KeyEvent.VK_CONTROL);
	}

	private void typeText(String text) {
		for (char character : text.toCharArray()) {
			int keyCode = character == '+' ? KeyEvent.VK_ADD : KeyEvent.getExtendedKeyCodeForChar(Character.toLowerCase(character));
			if (keyCode == KeyEvent.VK_UNDEFINED) throw new IllegalArgumentException("Cannot type '" + character + "'");
			boolean shift = Character.isUpperCase(character);
			if (shift) robot.keyPress(KeyEvent.VK_SHIFT);
			key(keyCode);
			if (shift) robot.keyRelease(KeyEvent.VK_SHIFT);
		}
		robot.waitForIdle();
	}

	// --------------------------------------------------------------- diagnostics

	/** Writes a bounded component outline of every showing window, for failure evidence. */
	private void dumpWindows(String label) throws Exception {
		List<String> lines = new ArrayList<>();
		onEdt(() -> {
			for (Window window : Window.getWindows()) {
				if (!window.isShowing()) continue;
				lines.add("WINDOW " + window.getClass().getName() + " title="
					+ (window instanceof Frame frame ? frame.getTitle() : window instanceof Dialog dialog ? dialog.getTitle() : "")
					+ " bounds=" + window.getBounds() + " active=" + window.isActive());
				dumpComponent(window, 1, lines);
			}
			return null;
		});
		Files.createDirectories(directory);
		Files.write(directory.resolve("dump-" + label.replaceAll("[^A-Za-z0-9._-]", "_") + ".txt"), lines, StandardCharsets.UTF_8);
	}

	private static void dumpComponent(Component component, int depth, List<String> lines) {
		if (lines.size() > 6000 || depth > 40) return;
		if (component instanceof Container container) for (Component child : container.getComponents()) {
			if (!child.isShowing()) continue;
			String text = child instanceof AbstractButton button ? button.getText()
				: child instanceof JLabel label ? label.getText()
				: child instanceof JTextComponent field ? field.getText() : null;
			lines.add("  ".repeat(depth) + child.getClass().getName() + " name=" + child.getName()
				+ (text == null ? "" : " text=" + text.replace("\n", "\\n")) + " bounds=" + child.getBounds());
			dumpComponent(child, depth + 1, lines);
		}
	}

	// ----------------------------------------------------------------- output

	private void write(String file, String content) {
		try {
			Files.createDirectories(directory);
			Path target = directory.resolve(file), temporary = directory.resolve(file + ".tmp");
			Files.writeString(temporary, content, StandardCharsets.UTF_8);
			try { Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
			catch (AtomicMoveNotSupportedException unsupported) { Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING); }
		}
		catch (IOException ignored) { }
	}

	private static String render(Object value) {
		if (value == null) return "null";
		if (value instanceof Map<?, ?> map) {
			StringBuilder out = new StringBuilder("{");
			boolean first = true;
			for (Map.Entry<?, ?> entry : map.entrySet()) {
				if (!first) out.append(',');
				first = false;
				out.append('"').append(json(String.valueOf(entry.getKey()))).append("\":").append(render(entry.getValue()));
			}
			return out.append('}').toString();
		}
		if (value instanceof Collection<?> collection) {
			StringBuilder out = new StringBuilder("[");
			boolean first = true;
			for (Object item : collection) {
				if (!first) out.append(',');
				first = false;
				out.append(render(item));
			}
			return out.append(']').toString();
		}
		if (value instanceof Number || value instanceof Boolean) return String.valueOf(value);
		return "\"" + json(String.valueOf(value)) + "\"";
	}

	private static String json(String value) {
		return value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "\\r").replace("\n", "\\n");
	}

	@FunctionalInterface private interface EdtCall<T> { T run() throws Exception; }
}
