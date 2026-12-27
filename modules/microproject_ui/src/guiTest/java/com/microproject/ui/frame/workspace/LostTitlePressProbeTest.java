/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame.workspace;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;

/** Temporary probe for #2507; it always fails so that the gate prints its report. */
class LostTitlePressProbeTest {
	private static final Linker LINKER = Linker.nativeLinker();
	private static SymbolLookup user32;
	private static final List<String> TRACE = Collections.synchronizedList(new ArrayList<>());
	private static volatile long started = System.nanoTime();
	private static volatile long delayMoveMillis;
	private static MethodHandle callNext;
	private static boolean otherForeground;

	private enum Variant { PLAIN, FOREIGN_BEFORE_SHOW, FOREIGN_AFTER_SHOW, CHILD_PROCESS, TOOLKIT_BUSY, POPUP_LEFT, MODAL_LEFT, NO_DELAY, DRAG, FOREIGN_AT_PRESS, CPU_LOAD, IME_OPEN, IME_COMPOSING, IME_COMPOSING_DRAG }

	/** Fails on purpose, so that the gate prints the trace of one ordinary press and of one caption. */
	@Test
	void showTheTrace() throws Exception {
		MainRibbonFrame[] frame = new MainRibbonFrame[1];
		SwingUtilities.invokeAndWait(() -> {
			frame[0] = new MainRibbonFrame("Trace", null);
			frame[0].setDefaultCloseOperation(javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE);
			frame[0].setBounds(20, 10, 640, 340);
			frame[0].setVisible(true);
		});
		Robot robot = new Robot();
		robot.waitForIdle();
		var trace = WindowAcceptanceAssertions.nativeTitleTrace(frame[0]);
		trace.sample("caption");
		trace.print("caption");
		WindowAcceptanceAssertions.clickNativeTitleButton(robot, frame[0], "Close");
		SwingUtilities.invokeAndWait(frame[0]::dispose);
		throw new AssertionError("trace printed");
	}

	@Test
	@org.junit.jupiter.api.Timeout(1000)
	void reportWhatHappensToTheFirstTitlePress() throws Throwable {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
		// Each acceptance class runs in its own JVM, so a lost press is the first one of a new process.
		// Rounds in one JVM (none lost in 1320) cannot show that; every round here is a new process.
		var arguments = java.nio.file.Files.createTempFile("probe", ".args");
		var lines = new ArrayList<String>();
		for (String option : java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments())
			if (option.startsWith("-Djava.") || option.startsWith("-Duser.") || option.startsWith("--") || option.startsWith("-Dsun.")
				|| option.startsWith("-Dflatlaf")) lines.add(quoted(option));
		lines.add("-Djava.awt.headless=false");
		lines.add("--enable-native-access=ALL-UNNAMED");
		lines.add("-cp");
		lines.add(quoted(System.getProperty("java.class.path")));
		lines.add(LostTitlePressProbeTest.class.getName());
		java.nio.file.Files.write(arguments, lines);
		StringBuilder report = new StringBuilder();
		// A panel of the Windows shell that is open in front when the new process starts.
		String[] flyouts = { "none", "start", "search", "notify", "tray", "run" };
		String[][] kinds = { { "PLAIN", "bare" }, { "DRAG", "bare" } };
		user32 = SymbolLookup.libraryLookup("user32.dll", Arena.global());
		var counts = new java.util.TreeMap<String, Integer>();
		int printed = 0;
		int broken = 0;
		long end = System.nanoTime() + 780_000_000_000L;
		for (int round = 0; round < 96 && System.nanoTime() < end; round++) {
			String[] kind = kinds[round % kinds.length];
			String flyout = flyouts[round / 2 % flyouts.length];
			open(flyout);
			String front = describe(foreground());
			var process = new ProcessBuilder(System.getProperty("java.home") + "\\bin\\java.exe", "@" + arguments, kind[0], kind[1])
				.redirectErrorStream(true).start();
			String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			process.waitFor();
			String outcome = output.lines().filter(l -> l.startsWith("OUTCOME ")).findFirst().orElse("OUTCOME BROKEN");
			String word = outcome.split(" ")[1];
			close(flyout);
			counts.merge(flyout + "[" + front + "]/" + kind[0] + "/" + word, 1, Integer::sum);
			if (word.equals("BROKEN") && broken++ < 2)
				report.append("\n[PROBE_BROKEN] ").append(output.replace('\n', ' ').replace('\r', ' '), 0, Math.min(1500, output.length()));
			if (word.equals("LOST") && printed++ < 15) report.append("\n[PROBE] ").append(flyout).append('/').append(kind[0]).append(" round=").append(round).append(' ').append(outcome);
			if (word.equals("OK") && round < 12) report.append("\n[PROBE_OK] ").append(flyout).append('/').append(kind[0]).append(' ').append(outcome);
		}
		report.append("\n[PROBE_TOTAL] ").append(counts);
		throw new AssertionError(report.toString());
	}

	private static String quoted(String value) {
		return '"' + value.replace("\\", "\\\\") + '"';
	}

	private static void open(String flyout) throws Exception {
		Robot robot = new Robot();
		robot.setAutoDelay(40);
		int[] keys = switch (flyout) {
			case "start" -> new int[] { KeyEvent.VK_WINDOWS };
			case "search" -> new int[] { KeyEvent.VK_WINDOWS, KeyEvent.VK_S };
			case "notify" -> new int[] { KeyEvent.VK_WINDOWS, KeyEvent.VK_N };
			case "tray" -> new int[] { KeyEvent.VK_WINDOWS, KeyEvent.VK_B };
			case "run" -> new int[] { KeyEvent.VK_WINDOWS, KeyEvent.VK_R };
			default -> new int[0];
		};
		for (int key : keys) robot.keyPress(key);
		for (int i = keys.length - 1; i >= 0; i--) robot.keyRelease(keys[i]);
		if (flyout.equals("tray")) {
			robot.keyPress(KeyEvent.VK_ENTER);
			robot.keyRelease(KeyEvent.VK_ENTER);
		}
		Thread.sleep(keys.length == 0 ? 100 : 1500);
	}

	private static void close(String flyout) throws Exception {
		if (flyout.equals("none")) return;
		Robot robot = new Robot();
		robot.setAutoDelay(40);
		robot.keyPress(KeyEvent.VK_ESCAPE);
		robot.keyRelease(KeyEvent.VK_ESCAPE);
		Thread.sleep(300);
	}

	/** Window class and process of a native window. */
	private static String describe(long hwnd) throws Throwable {
		try (var arena = Arena.ofConfined()) {
			var name = arena.allocate(512, 2);
			int length = (int) down("GetClassNameW", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT))
				.invokeExact(MemorySegment.ofAddress(hwnd), name, 256);
			byte[] text = new byte[Math.max(0, length) * 2];
			MemorySegment.copy(name, java.lang.foreign.ValueLayout.JAVA_BYTE, 0, text, 0, text.length);
			var pid = arena.allocate(4, 4);
			int thread = (int) down("GetWindowThreadProcessId", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS))
				.invokeExact(MemorySegment.ofAddress(hwnd), pid);
			String program = ProcessHandle.of(Integer.toUnsignedLong(pid.get(JAVA_INT, 0))).flatMap(h -> h.info().command()).orElse("?");
			return new String(text, StandardCharsets.UTF_16LE) + "@" + program.substring(program.lastIndexOf('\\') + 1);
		}
	}

	private static boolean withHooks = true;

	public static void main(String[] args) throws Throwable {
		withHooks = args[1].equals("hooks");
		String outcome;
		try (var arena = Arena.ofShared()) {
			user32 = SymbolLookup.libraryLookup("user32.dll", arena);
			callNext = down("CallNextHookEx", FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_INT, JAVA_LONG, JAVA_LONG));
			java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(event -> {
				int id = event.getID();
				if (id == java.awt.event.MouseEvent.MOUSE_PRESSED || id == java.awt.event.MouseEvent.MOUSE_RELEASED)
					mark("java " + (id == java.awt.event.MouseEvent.MOUSE_PRESSED ? "pressed" : "released") + "@" + event.getSource().getClass().getSimpleName());
			}, java.awt.AWTEvent.MOUSE_EVENT_MASK);
			outcome = new LostTitlePressProbeTest().round(Variant.valueOf(args[0]), arena);
			System.out.println();
			System.out.println("OUTCOME " + outcome);
			System.out.flush();
			Runtime.getRuntime().halt(0);
		}
	}

	private String round(Variant variant, Arena arena) throws Throwable {
		if (variant == Variant.POPUP_LEFT || variant == Variant.MODAL_LEFT) leaveSomethingBehind(variant);
		if (variant == Variant.FOREIGN_BEFORE_SHOW) foregroundToTaskbar();
		if (variant == Variant.IME_COMPOSING || variant == Variant.IME_COMPOSING_DRAG) leaveComposition();
		MainRibbonFrame[] frames = new MainRibbonFrame[3];
		AtomicBoolean closing = new AtomicBoolean();
		SwingUtilities.invokeAndWait(() -> {
			for (int i = 0; i < 3; i++) {
				frames[i] = new MainRibbonFrame("Probe " + i, null);
				frames[i].setDefaultCloseOperation(javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE);
				frames[i].setBounds(20, i == 0 ? 10 : 350, 640, 340);
				frames[i].setVisible(true);
			}
			frames[0].addWindowListener(new WindowAdapter() {
				@Override public void windowClosing(WindowEvent e) { closing.set(true); mark("java WINDOW_CLOSING"); }
			});
		});
		try {
			waitFor(() -> frames[0].isShowing() && frames[2].isShowing(), 3000);
			Robot robot = new Robot();
			robot.setAutoDelay(variant == Variant.NO_DELAY ? 0 : 40);
			robot.waitForIdle();
			if (variant == Variant.FOREIGN_AFTER_SHOW) foregroundToTaskbar();
			AbstractButton close = WindowAcceptanceAssertions.findFlatLafTitleButton(frames[0], "Close");
			long hwnd = hwnd(frames[0]);
			int toolkitThread = (int) down("GetWindowThreadProcessId", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS))
				.invokeExact(MemorySegment.ofAddress(hwnd), MemorySegment.NULL);
			Process child = null;
			if (variant == Variant.CHILD_PROCESS)
				child = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
					"-Command", "Start-Sleep -Milliseconds 1500").start();
			if (variant == Variant.CHILD_PROCESS) Thread.sleep((System.nanoTime() >>> 10) % 900);
			TRACE.clear();
			started = System.nanoTime();
			List<MemorySegment> hooks = new ArrayList<>();
			if (withHooks) for (int kind : new int[] { 3, 4, 7 }) hooks.add(hook(kind, toolkitThread, arena));
			try {
				SwingUtilities.invokeAndWait(() -> { frames[0].toFront(); frames[0].requestFocus(); });
				waitFor(frames[0]::isActive, 3000);
				mark("java active=" + frames[0].isActive() + " foreground=0x" + Long.toHexString(foreground())
					+ " target=0x" + Long.toHexString(hwnd));
				Point[] target = new Point[1];
				SwingUtilities.invokeAndWait(() -> {
					target[0] = close.getLocationOnScreen();
					target[0].translate(close.getWidth() / 2, close.getHeight() / 2);
				});
				if (variant == Variant.IME_OPEN) SwingUtilities.invokeAndWait(() -> {
					var context = frames[0].getInputContext();
					if (context != null && context.selectInputMethod(java.util.Locale.JAPANESE)) {
						try { context.setCompositionEnabled(true); } catch (UnsupportedOperationException none) { mark("no composition"); }
					} else mark("no Japanese input method");
				});
				if (variant == Variant.TOOLKIT_BUSY) delayMoveMillis = 400;
				if (variant == Variant.FOREIGN_AT_PRESS) foregroundToTaskbar();
				List<Thread> load = new ArrayList<>();
				var busy = new AtomicBoolean(variant == Variant.CPU_LOAD);
				if (busy.get()) for (int i = 0; i < Runtime.getRuntime().availableProcessors() * 3; i++)
					load.add(Thread.ofPlatform().daemon().start(() -> { while (busy.get()) System.getProperties().toString(); }));
				Point before = frames[0].getLocation();
				if (isDrag(variant)) drag(robot, new Point(before.x + 300, before.y + 15), hwnd);
				else click(robot, target[0], hwnd);
				delayMoveMillis = 0;
				if (isDrag(variant)) waitFor(() -> !frames[0].getLocation().equals(before), 1200);
				else waitFor(closing::get, 1200);
				boolean first = isDrag(variant) ? !frames[0].getLocation().equals(before) : closing.get();
				busy.set(false);
				for (Thread thread : load) thread.join();
				if (first) return "OK trace=" + String.join(" | ", TRACE);
				mark("second click foreground=" + describe(foreground()));
				click(robot, target[0], hwnd);
				waitFor(closing::get, 1200);
				return "LOST second=" + closing.get() + " trace=" + String.join(" | ", TRACE);
			} finally {
				MethodHandle unhook = down("UnhookWindowsHookEx", FunctionDescriptor.of(JAVA_INT, ADDRESS));
				for (MemorySegment hook : hooks) { int ignored = (int) unhook.invokeExact(hook); }
				if (child != null) child.destroy();
			}
		} finally {
			SwingUtilities.invokeAndWait(() -> { for (var frame : frames) frame.dispose(); });
		}
	}

	private static void drag(Robot robot, Point at, long hwnd) throws Throwable {
		robot.mouseMove(at.x, at.y);
		robot.waitForIdle();
		otherForeground = foreground() != hwnd;
		mark("robot press foreground=" + describe(foreground()));
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.delay(150);
		for (int step = 1; step <= 8; step++) robot.mouseMove(at.x + 3 * step, at.y + 3 * step);
		mark("robot release");
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static void click(Robot robot, Point at, long hwnd) throws Throwable {
		mark("robot move");
		robot.mouseMove(at.x, at.y);
		if (delayMoveMillis == 0) robot.waitForIdle();
		otherForeground = foreground() != hwnd;
		mark("robot press foreground=" + describe(foreground()));
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.delay(150);
		mark("robot release");
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static boolean isDrag(Variant variant) {
		return variant == Variant.DRAG || variant == Variant.IME_COMPOSING_DRAG;
	}

	private static final java.util.concurrent.atomic.AtomicInteger COMPOSED = new java.util.concurrent.atomic.AtomicInteger();

	/** An earlier window that goes away while its Japanese text is still being composed. */
	private static void leaveComposition() throws Exception {
		MainRibbonFrame[] owner = new MainRibbonFrame[1];
		var field = new javax.swing.JTextField(20);
		field.addInputMethodListener(new java.awt.event.InputMethodListener() {
			@Override public void inputMethodTextChanged(java.awt.event.InputMethodEvent e) { if (e.getText() != null) COMPOSED.incrementAndGet(); }
			@Override public void caretPositionChanged(java.awt.event.InputMethodEvent e) { }
		});
		SwingUtilities.invokeAndWait(() -> {
			owner[0] = new MainRibbonFrame("Earlier text", null);
			owner[0].setBounds(20, 10, 640, 340);
			owner[0].getContentPane().add(field, java.awt.BorderLayout.SOUTH);
			owner[0].setVisible(true);
			owner[0].toFront();
			field.requestFocus();
		});
		waitFor(field::isFocusOwner, 3000);
		SwingUtilities.invokeAndWait(() -> {
			var context = field.getInputContext();
			if (context != null && context.selectInputMethod(java.util.Locale.JAPANESE)) {
				try { context.setCompositionEnabled(true); } catch (UnsupportedOperationException none) { mark("no composition"); }
			}
		});
		Robot robot = new Robot();
		robot.setAutoDelay(30);
		for (int key : new int[] { java.awt.event.KeyEvent.VK_K, java.awt.event.KeyEvent.VK_A }) {
			robot.keyPress(key);
			robot.keyRelease(key);
		}
		robot.waitForIdle();
		Thread.sleep(80);
		SwingUtilities.invokeAndWait(owner[0]::dispose);
	}

	/** A popup or modal dialog that its owner's disposal takes down, as an earlier test can leave it. */
	private static void leaveSomethingBehind(Variant variant) throws Exception {
		MainRibbonFrame[] owner = new MainRibbonFrame[1];
		SwingUtilities.invokeAndWait(() -> {
			owner[0] = new MainRibbonFrame("Earlier test", null);
			owner[0].setBounds(20, 10, 640, 340);
			owner[0].setVisible(true);
		});
		Robot robot = new Robot();
		robot.waitForIdle();
		if (variant == Variant.POPUP_LEFT) {
			SwingUtilities.invokeAndWait(() -> {
				var menu = new JPopupMenu();
				for (int i = 0; i < 20; i++) menu.add(new JMenuItem("Entry " + i));
				menu.show(owner[0].getContentPane(), 300, 200);
			});
			robot.waitForIdle();
		} else {
			var dialog = new JDialog[1];
			SwingUtilities.invokeLater(() -> {
				dialog[0] = new JDialog(owner[0], "Modal", true);
				dialog[0].setSize(200, 120);
				dialog[0].setVisible(true);
			});
			waitFor(() -> dialog[0] != null && dialog[0].isShowing(), 3000);
			robot.waitForIdle();
		}
		SwingUtilities.invokeAndWait(owner[0]::dispose);
	}

	private static void waitFor(BooleanSupplier condition, long millis) throws Exception {
		long deadline = System.nanoTime() + millis * 1_000_000L;
		while (System.nanoTime() < deadline) {
			boolean[] value = new boolean[1];
			SwingUtilities.invokeAndWait(() -> value[0] = condition.getAsBoolean());
			if (value[0]) return;
			Thread.sleep(10);
		}
	}

	private static void mark(String text) {
		if (TRACE.size() < 160) TRACE.add("+" + (System.nanoTime() - started) / 1_000_000L + " " + text);
	}

	private static MethodHandle down(String name, FunctionDescriptor descriptor) {
		return LINKER.downcallHandle(user32.find(name).orElseThrow(), descriptor);
	}

	private static long foreground() throws Throwable {
		return ((MemorySegment) down("GetForegroundWindow", FunctionDescriptor.of(ADDRESS)).invokeExact()).address();
	}

	private static void foregroundToTaskbar() throws Throwable {
		try (var arena = Arena.ofConfined()) {
			byte[] bytes = "Shell_TrayWnd\0".getBytes(StandardCharsets.UTF_16LE);
			MemorySegment name = arena.allocate(bytes.length, 2);
			MemorySegment.copy(bytes, 0, name, java.lang.foreign.ValueLayout.JAVA_BYTE, 0, bytes.length);
			var tray = (MemorySegment) down("FindWindowW", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS))
				.invokeExact(name, MemorySegment.NULL);
			int done = (int) down("SetForegroundWindow", FunctionDescriptor.of(JAVA_INT, ADDRESS)).invokeExact(tray);
			mark("taskbar foreground asked=" + done);
			Thread.sleep(150);
		}
	}

	private static MemorySegment hook(int kind, int thread, Arena arena) throws Throwable {
		String method = switch (kind) { case 3 -> "retrieved"; case 4 -> "sent"; default -> "mouseHook"; };
		var target = MethodHandles.lookup().findStatic(LostTitlePressProbeTest.class, method,
			MethodType.methodType(long.class, int.class, long.class, long.class));
		var stub = LINKER.upcallStub(target, FunctionDescriptor.of(JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG), arena);
		return (MemorySegment) down("SetWindowsHookExW", FunctionDescriptor.of(ADDRESS, JAVA_INT, ADDRESS, ADDRESS, JAVA_INT))
			.invokeExact(kind, stub, MemorySegment.NULL, thread);
	}

	private static long next(int code, long wParam, long lParam) {
		try {
			return (long) callNext.invokeExact(MemorySegment.NULL, code, wParam, lParam);
		} catch (Throwable unavailable) {
			return 0;
		}
	}

	static long retrieved(int code, long wParam, long lParam) {
		try {
			var message = MemorySegment.ofAddress(lParam).reinterpret(48);
			int id = message.get(JAVA_INT, 8);
			if (code >= 0 && wParam == 1 && (id >= 0xA0 && id <= 0xA9 || id >= 0x200 && id <= 0x20E || id == 0x2A2 || id == 0x2A3)) {
				mark("get 0x" + Integer.toHexString(id) + " hwnd=0x" + Long.toHexString(message.get(JAVA_LONG, 0))
					+ " w=" + message.get(JAVA_LONG, 16));
				if (delayMoveMillis > 0 && (id == 0xA0 || id == 0x200)) {
					long delay = delayMoveMillis;
					delayMoveMillis = 0;
					Thread.sleep(delay);
				}
			}
		} catch (Throwable ignored) { }
		return next(code, wParam, lParam);
	}

	static long sent(int code, long wParam, long lParam) {
		try {
			var message = MemorySegment.ofAddress(lParam).reinterpret(32);
			int id = message.get(JAVA_INT, 16);
			switch (id) {
				case 0x0006, 0x0007, 0x0008, 0x001C, 0x001F, 0x0021, 0x0046, 0x0086, 0x0112, 0x0201, 0x0202, 0x0215, 0x0231, 0x0232 ->
					mark("sent 0x" + Integer.toHexString(id) + " hwnd=0x" + Long.toHexString(message.get(JAVA_LONG, 24))
						+ " w=0x" + Long.toHexString(message.get(JAVA_LONG, 8)) + " l=0x" + Long.toHexString(message.get(JAVA_LONG, 0)));
				default -> { }
			}
		} catch (Throwable ignored) { }
		return next(code, wParam, lParam);
	}

	static long mouseHook(int code, long wParam, long lParam) {
		try {
			var info = MemorySegment.ofAddress(lParam).reinterpret(32);
			if (wParam != 0x200 && wParam != 0xA0)
				mark("mouse 0x" + Long.toHexString(wParam) + " code=" + code + " hwnd=0x" + Long.toHexString(info.get(JAVA_LONG, 8))
					+ " hit=" + info.get(JAVA_INT, 16));
		} catch (Throwable ignored) { }
		return next(code, wParam, lParam);
	}

	private static long hwnd(MainRibbonFrame frame) throws Exception {
		Class<?> type = Class.forName("com.formdev.flatlaf.ui.FlatWindowsNativeWindowBorder");
		var instance = type.getDeclaredField("instance");
		var windows = type.getDeclaredField("windowsMap");
		instance.setAccessible(true);
		windows.setAccessible(true);
		Object proc = ((java.util.Map<?, ?>) windows.get(instance.get(null))).get(frame);
		var handle = proc.getClass().getDeclaredField("hwnd");
		handle.setAccessible(true);
		return handle.getLong(proc);
	}
}
