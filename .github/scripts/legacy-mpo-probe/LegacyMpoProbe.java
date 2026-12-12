/*
 * Copyright (c) 2026 microProject
 * SPDX-License-Identifier: MIT
 */
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Frame;
import java.awt.Point;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.accessibility.AccessibilityProvider;
import javax.swing.JLabel;
import javax.swing.AbstractButton;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import javax.swing.table.TableCellRenderer;

/** Test-only in-process bridge used only by the disposable installed-MSI acceptance job. */
public final class LegacyMpoProbe extends AccessibilityProvider {
	private Path directory;
	private volatile boolean running;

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
				write("result.json", "{\"passed\":false,\"pid\":" + ProcessHandle.current().pid()
					+ ",\"error\":\"" + json(failure.toString()) + "\"}");
			}
		}
	}

	private void runCommand(List<String> lines) throws Exception {
		String commandId = lines.get(0).trim();
		String fixture = lines.size() > 1 ? lines.get(1) : "";
		String expectedTask = lines.size() > 2 ? lines.get(2) : "Predecessor — 8h";
		String expectedDate = lines.size() > 3 ? lines.get(3) : "2030-06-03";
		if (!"open".equals(commandId)) throw new IllegalArgumentException("Unsupported command " + commandId);
		Robot robot = new Robot();
		robot.setAutoDelay(35);
		Window main = onEdt(() -> findMainWindow());
		if (main == null) throw new IllegalStateException("No visible microProject frame in this process");
		long welcomeDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
		AbstractButton open = null;
		while (open == null && System.nanoTime() < welcomeDeadline) {
			open = onEdt(LegacyMpoProbe::findWelcomeOpenButton);
			if (open == null) Thread.sleep(100);
		}
		if (open == null) throw new IllegalStateException("Welcome dialog Open Project button did not appear");
		AbstractButton openButton = open;
		Window welcome = onEdt(() -> SwingUtilities.getWindowAncestor(openButton));
		onEdt(() -> { welcome.toFront(); welcome.requestFocus(); return null; });
		long focusDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (!onEdt(welcome::isFocused) && System.nanoTime() < focusDeadline) Thread.sleep(100);
		if (!onEdt(welcome::isFocused)) throw new IllegalStateException("Owned welcome dialog did not receive focus");
		Point location = onEdt(() -> {
			Point point = openButton.getLocationOnScreen();
			point.translate(openButton.getWidth() / 2, openButton.getHeight() / 2);
			return point;
		});
		robot.mouseMove(location.x, location.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK); robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);

		write("open-request.json", "{\"pid\":" + ProcessHandle.current().pid() + ",\"fixture\":\""
			+ json(fixture) + "\",\"expectedTask\":\"" + json(expectedTask) + "\",\"expectedDate\":\""
			+ json(expectedDate) + "\"}");

		long loadDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(40);
		CellObservation observation = null;
		while (System.nanoTime() < loadDeadline) {
			observation = onEdt(() -> findStartDate(expectedTask));
			if (observation != null) break;
			Thread.sleep(150);
		}
		if (observation == null) {
			throw new IllegalStateException("Task table did not display the expected task and Start date column");
		}
		String actual = canonicalDate(observation.text);
		boolean passed = expectedDate.equals(actual);
		String result = "{\"commandId\":\"" + json(commandId) + "\",\"pid\":" + ProcessHandle.current().pid()
			+ ",\"windowTitle\":\"" + json(main instanceof Frame frame ? frame.getTitle() : main.getClass().getName())
			+ "\",\"task\":\"" + json(expectedTask) + "\",\"startColumn\":\"" + json(observation.header)
			+ "\",\"displayedStartDate\":\"" + json(observation.text) + "\",\"canonicalDate\":\"" + json(actual)
			+ "\",\"expectedDate\":\"" + json(expectedDate) + "\",\"passed\":" + passed + "}";
		write("result.json", result);
	}

	private static Window findMainWindow() {
		for (Window window : Window.getWindows()) {
			if (window.isShowing() && window instanceof Frame frame && !(window instanceof Dialog)
					&& (frame.getTitle() == null || frame.getTitle().toLowerCase().contains("microproject"))) return window;
		}
		for (Window window : Window.getWindows())
			if (window.isShowing() && window instanceof Frame && !(window instanceof Dialog)) return window;
		return null;
	}

	private static AbstractButton findWelcomeOpenButton() {
		for (Window window : Window.getWindows()) {
			if (!window.isShowing() || !window.getClass().getName().equals("com.microproject.ui.dialog.WelcomeDialog")) continue;
			List<AbstractButton> buttons = new ArrayList<>();
			collect(window, AbstractButton.class, buttons);
			for (AbstractButton button : buttons) {
				if (button.isShowing() && button.isEnabled()
						&& ("Open Project".equals(button.getText()) || "プロジェクトを開く".equals(button.getText()))) return button;
			}
		}
		return null;
	}

	private static CellObservation findStartDate(String taskName) {
		for (Window window : Window.getWindows()) if (window.isShowing()) {
			List<JTable> tables = new ArrayList<>(); collect(window, JTable.class, tables);
			for (JTable table : tables) {
				for (int row = 0; row < table.getRowCount(); row++) {
					boolean matchingTask = false;
					for (int column = 0; column < table.getColumnCount(); column++) {
						String text = renderedText(table, row, column);
						if (taskName.equals(text)) matchingTask = true;
					}
					if (!matchingTask) continue;
					for (int column = 0; column < table.getColumnCount(); column++) {
						String id = fieldId(table, column);
						if ("Field.start".equals(id)) {
							String header = String.valueOf(table.getColumnModel().getColumn(column).getHeaderValue());
							if (!isStartHeader(header)) throw new IllegalStateException("Start field has unexpected visible header: " + header);
							String text = renderedText(table, row, column);
							if (!text.isBlank() && table.getCellRect(row, column, true).intersects(table.getVisibleRect()))
								return new CellObservation(id + ":" + header, text);
						}
					}
				}
			}
		}
		return null;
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

	private static boolean isStartHeader(String header) {
		String normalized = header.trim().toLowerCase(java.util.Locale.ROOT);
		return normalized.equals("start") || normalized.equals("start date")
			|| normalized.equals("開始") || normalized.equals("開始日");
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

	private static <T extends Component> void collect(Container root, Class<T> type, List<T> found) {
		if (type.isInstance(root)) found.add(type.cast(root));
		for (Component child : root.getComponents()) if (child instanceof Container nested) collect(nested, type, found);
	}

	private static <T> T onEdt(EdtCall<T> call) throws Exception {
		if (SwingUtilities.isEventDispatchThread()) return call.run();
		java.util.concurrent.FutureTask<T> task = new java.util.concurrent.FutureTask<>(call::run);
		SwingUtilities.invokeLater(task);
		return task.get(5, TimeUnit.SECONDS);
	}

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

	private static String json(String value) {
		return value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "\\r").replace("\n", "\\n");
	}

	@FunctionalInterface private interface EdtCall<T> { T run() throws Exception; }
	private record CellObservation(String header, String text) { }
}
