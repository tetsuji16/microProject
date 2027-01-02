/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Serializes Robot acceptance sessions across Gradle forks and worktrees for this user. */
public final class GuiDesktopSessionCoordinator {
	private static final Duration DEFAULT_WAIT = Duration.ofMinutes(10);
	private static final long RETRY_MILLIS = 100;
	private static final Duration FOREGROUND_SETTLE_WAIT = Duration.ofSeconds(1);
	private static volatile RobotTest activeRobotTest;

	private record RobotTest(ForegroundMonitor monitor, long eventMark) {
	}

	private GuiDesktopSessionCoordinator() {
	}

	public static Lease acquireForCurrentProject() throws IOException, InterruptedException {
		Path lockFile = Path.of(System.getProperty("java.io.tmpdir"), "microproject-gui-acceptance.lock");
		long waitMillis = Long.getLong("microproject.gui.desktopLockWaitMillis", DEFAULT_WAIT.toMillis());
		return acquire(lockFile, Duration.ofMillis(Math.max(0, waitMillis)));
	}

	public static void failIfEnvironmentContended() throws IOException {
		failIfEnvironmentContended(contentionMarker());
	}

	static void failIfEnvironmentContended(Path marker) throws IOException {
		if (marker != null && Files.isRegularFile(marker)) {
			throw new DesktopContendedException("GUI_ENVIRONMENT_CONTENDED: this GUI acceptance invocation already "
				+ "detected desktop interference; later Robot tests were stopped before their setup. "
				+ Files.readString(marker, StandardCharsets.UTF_8));
		}
	}

	public static void markEnvironmentContended(String evidence) throws IOException {
		markEnvironmentContended(contentionMarker(), evidence);
	}

	public static long beginRobotTest(ForegroundMonitor monitor) throws IOException {
		long eventMark = monitor == null ? 0 : monitor.mark();
		activeRobotTest = monitor == null ? null : new RobotTest(monitor, eventMark);
		return eventMark;
	}

	public static void endRobotTest(ForegroundMonitor monitor) {
		RobotTest active = activeRobotTest;
		if (active != null && active.monitor() == monitor) activeRobotTest = null;
	}

	public static void verifyDesktopBeforeRobotInput() {
		RobotTest active = activeRobotTest;
		if (active == null) return;
		try {
			String overlap = active.monitor().eventsSince(active.eventMark());
			if (!overlap.isBlank()) {
				markEnvironmentContended("GUI_ENVIRONMENT_CONTENDED: Robot input blocked because a foreign foreground window overlaps the test window. "
					+ overlap);
				throw new DesktopContendedException("GUI_ENVIRONMENT_CONTENDED: Robot input blocked before dispatch. " + overlap);
			}
		} catch (IOException failure) {
			try {
				markEnvironmentContended("GUI_ENVIRONMENT_MONITOR_UNAVAILABLE: Robot input blocked because foreground ownership could not be verified. "
					+ failure.getMessage());
			} catch (IOException markerFailure) {
				failure.addSuppressed(markerFailure);
			}
			throw new IllegalStateException("GUI_ENVIRONMENT_MONITOR_UNAVAILABLE: Robot input blocked before dispatch.", failure);
		}
	}

	/** A keyboard targets a native foreground window even if it covers none of the test's pixels. */
	record KeyboardForeground(long hwnd, long pid) { }

	static void requireKeyboardOwner(long expectedPid, KeyboardForeground actual) {
		requireNativeOwner(expectedPid, actual, "Robot key press");
	}

	static void requireNativeOwner(long expectedPid, KeyboardForeground actual, String action) {
		if (actual.hwnd() == 0 || actual.pid() <= 0)
			throw new IllegalStateException("GUI_ENVIRONMENT_MONITOR_UNAVAILABLE: no native window hwnd/PID for " + action
				+ " foregroundPid=" + actual.pid() + " hwnd=0x" + Long.toHexString(actual.hwnd()) + " expectedPid=" + expectedPid);
		if (actual.pid() != expectedPid)
			throw new DesktopContendedException("GUI_ENVIRONMENT_CONTENDED: " + action + " blocked before dispatch. "
				+ "foregroundPid=" + actual.pid() + " hwnd=0x" + Long.toHexString(actual.hwnd())
				+ " expectedPid=" + expectedPid);
	}

	/** Snapshot immediately before sending a physical key; Windows-only, not the asynchronous overlap monitor. */
	static KeyboardForeground windowsKeyboardForeground() {
		try {
			return WindowsKeyboardForeground.read();
		} catch (LinkageError failure) {
			throw new IllegalStateException("GUI_ENVIRONMENT_MONITOR_UNAVAILABLE: cannot initialize native keyboard foreground probe", failure);
		}
	}

	/** A focus handoff observed in progress, for example while a dialog opens. It names no owner yet. */
	static final class ForegroundTransitionException extends IllegalStateException {
		ForegroundTransitionException(String message) { super(message); }
	}

	/** Downcall handles are created once, not loaded anew for each key of a string. */
	private static final class WindowsKeyboardForeground {
		private static final java.lang.foreign.SymbolLookup USER32 = java.lang.foreign.SymbolLookup.libraryLookup(
			"user32.dll", java.lang.foreign.Arena.global());
		private static final java.lang.foreign.Linker LINKER = java.lang.foreign.Linker.nativeLinker();
		private static final java.lang.foreign.AddressLayout PTR = java.lang.foreign.ValueLayout.ADDRESS;
		private static final java.lang.foreign.ValueLayout.OfInt I32 = java.lang.foreign.ValueLayout.JAVA_INT;
		private static final java.lang.invoke.MethodHandle GET_FOREGROUND = LINKER.downcallHandle(
			USER32.find("GetForegroundWindow").orElseThrow(), java.lang.foreign.FunctionDescriptor.of(PTR));
		private static final java.lang.invoke.MethodHandle GET_OWNER = LINKER.downcallHandle(
			USER32.find("GetWindowThreadProcessId").orElseThrow(), java.lang.foreign.FunctionDescriptor.of(I32, PTR, PTR));
		private static final java.lang.invoke.MethodHandle GET_CURSOR = LINKER.downcallHandle(
			USER32.find("GetCursorPos").orElseThrow(), java.lang.foreign.FunctionDescriptor.of(I32, PTR));
		// Win64 POINT is two 32-bit integers passed by value. Read the actual native cursor
		// so the hit test does not guess the conversion from AWT logical to device pixels.
		private static final java.lang.invoke.MethodHandle WINDOW_AT_POINT = LINKER.downcallHandle(
			USER32.find("WindowFromPoint").orElseThrow(),
			java.lang.foreign.FunctionDescriptor.of(PTR, java.lang.foreign.ValueLayout.JAVA_LONG));

		private static KeyboardForeground owner(java.lang.foreign.MemorySegment window,
				java.lang.foreign.Arena arena) throws Throwable {
			if (window.address() == 0) return new KeyboardForeground(0, 0);
			var pid = arena.allocate(I32);
			int thread = (int) GET_OWNER.invokeExact(window, pid);
			return new KeyboardForeground(window.address(), thread == 0 ? 0 : Integer.toUnsignedLong(pid.get(I32, 0)));
		}

		private static KeyboardForeground underCursor() {
			try (var arena = java.lang.foreign.Arena.ofConfined()) {
				var point = arena.allocate(java.lang.foreign.ValueLayout.JAVA_LONG);
				if ((int) GET_CURSOR.invokeExact(point) == 0)
					throw new IllegalStateException("GUI_ENVIRONMENT_MONITOR_UNAVAILABLE: cannot read native cursor");
				long packed = point.get(java.lang.foreign.ValueLayout.JAVA_LONG, 0);
				var window = (java.lang.foreign.MemorySegment) WINDOW_AT_POINT.invokeExact(packed);
				return owner(window, arena);
			} catch (IllegalStateException failure) {
				throw failure;
			} catch (Throwable failure) {
				throw new IllegalStateException("GUI_ENVIRONMENT_MONITOR_UNAVAILABLE: cannot query the native caption hit", failure);
			}
		}

		private static KeyboardForeground read() {
			try (var arena = java.lang.foreign.Arena.ofConfined()) {
				var window = (java.lang.foreign.MemorySegment) GET_FOREGROUND.invokeExact();
				var identity = owner(window, arena);
				var latest = (java.lang.foreign.MemorySegment) GET_FOREGROUND.invokeExact();
				if (latest.address() != window.address())
					throw new ForegroundTransitionException("GUI_ENVIRONMENT_MONITOR_UNAVAILABLE: keyboard foreground changed during ownership lookup"
						+ " before=0x" + Long.toHexString(window.address()) + " after=0x" + Long.toHexString(latest.address()));
				return identity;
			} catch (IllegalStateException failure) {
				throw failure;
			} catch (Throwable failure) {
				throw new IllegalStateException("GUI_ENVIRONMENT_MONITOR_UNAVAILABLE: cannot query native keyboard foreground", failure);
			}
		}
	}

	/** Refuse a caption click at a native cursor owned by another process; not an atomic HWND guarantee. */
	static void verifyDesktopBeforeActivationClick() {
		verifyDesktopBeforeRobotInput();
		if (activeRobotTest == null) return;
		try {
			requireNativeOwner(ProcessHandle.current().pid(), WindowsKeyboardForeground.underCursor(), "Robot caption click");
		} catch (RuntimeException failure) {
			throw nativeInputFailure(failure, "activation caption");
		} catch (LinkageError failure) {
			throw nativeInputFailure(new IllegalStateException("GUI_ENVIRONMENT_MONITOR_UNAVAILABLE: cannot initialize native caption hit probe",
				failure), "activation caption");
		}
	}

	/** During the existing activation deadline, a window may still be acquiring native focus. */
	static boolean nativeActivationForegroundReady() {
		if (activeRobotTest == null) return true;
		try {
			KeyboardForeground owner = windowsKeyboardForeground();
			return owner.hwnd() != 0 && owner.pid() == ProcessHandle.current().pid();
		} catch (ForegroundTransitionException pending) {
			return false;
		} catch (RuntimeException failure) {
			throw nativeInputFailure(failure, "activation foreground");
		}
	}

	static void verifyNativeActivationForeground() {
		if (activeRobotTest == null) return;
		try {
			requireNativeOwner(ProcessHandle.current().pid(), windowsKeyboardForeground(), "Robot window activation");
		} catch (RuntimeException failure) {
			throw nativeInputFailure(failure, "activation foreground");
		}
	}

	/**
	 * Reads the foreground again while a handoff is in progress. The caller still checks the owner of
	 * the settled window, so a foreign process is refused as before (#3467).
	 */
	static KeyboardForeground settledForeground(java.util.function.Supplier<KeyboardForeground> probe, Duration wait) {
		long deadline = System.nanoTime() + wait.toNanos();
		while (true) {
			try {
				return probe.get();
			} catch (ForegroundTransitionException pending) {
				if (System.nanoTime() - deadline >= 0) throw pending;
				java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
			}
		}
	}

	static void verifyDesktopBeforeRobotKeyPress(int keycode) {
		verifyDesktopBeforeRobotInput();
		if (activeRobotTest == null) return; // Linux/direct JUnit has no Windows desktop monitor
		try {
			requireKeyboardOwner(ProcessHandle.current().pid(),
				settledForeground(GuiDesktopSessionCoordinator::windowsKeyboardForeground, FOREGROUND_SETTLE_WAIT));
		} catch (RuntimeException failure) {
			throw nativeInputFailure(failure, "key=" + java.awt.event.KeyEvent.getKeyText(keycode));
		}
	}

	private static RuntimeException nativeInputFailure(RuntimeException failure, String action) {
		var keyboard = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager();
		java.awt.Window window = keyboard.getFocusedWindow();
		java.awt.Component owner = keyboard.getFocusOwner();
		String diagnostic = failure.getMessage() + " targetPid=" + ProcessHandle.current().pid() + " " + action
			+ " javaFocusedWindow=" + (window == null ? "none" : window.getClass().getName())
			+ " javaFocusOwner=" + (owner == null ? "none" : owner.getClass().getName());
		try { markEnvironmentContended(diagnostic); }
		catch (IOException markerFailure) { failure.addSuppressed(markerFailure); }
		RuntimeException classified = failure instanceof DesktopContendedException
			? new DesktopContendedException(diagnostic) : new IllegalStateException(diagnostic, failure);
		if (classified instanceof DesktopContendedException) classified.initCause(failure);
		return classified;
	}

	static void markEnvironmentContended(Path marker, String evidence) throws IOException {
		if (marker == null) return;
		Path parent = marker.toAbsolutePath().getParent();
		if (parent != null) Files.createDirectories(parent);
		Files.writeString(marker, evidence, StandardCharsets.UTF_8, StandardOpenOption.CREATE,
			StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
	}

	private static Path contentionMarker() {
		String configuredPath = System.getProperty("microproject.gui.contentionMarker");
		return configuredPath == null || configuredPath.isBlank() ? null : Path.of(configuredPath);
	}

	public static ForegroundMonitor monitorForegroundOverlaps(Path artifactDirectory) throws IOException, InterruptedException {
		if (!System.getProperty("os.name", "").toLowerCase().contains("windows")) return null;
		Path projectDirectory = Path.of(System.getProperty("microproject.project.dir", "."));
		Path script = projectDirectory.resolve(".github/scripts/capture-gui-desktop-state.ps1");
		if (!Files.isRegularFile(script)) {
			throw new IOException("GUI environment monitor unavailable: " + script + " was not found");
		}
		Files.createDirectories(artifactDirectory);
		String processId = Long.toString(ProcessHandle.current().pid());
		String sessionId = processId + "-" + UUID.randomUUID();
		Path eventLog = artifactDirectory.resolve("desktop-overlap-" + sessionId + ".log");
		Path diagnosticLog = artifactDirectory.resolve("desktop-overlap-" + sessionId + ".diagnostic.log");
		Path processLog = artifactDirectory.resolve("desktop-monitor-process-" + sessionId + ".log");
		long startupStarted = System.nanoTime();
		Process monitor = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
			"-ExecutionPolicy", "Bypass", "-File", script.toString(), "-TargetPid", processId,
			"-Watch", "-LogFile", eventLog.toString(), "-DiagnosticLogFile", diagnosticLog.toString()).redirectErrorStream(true)
			.redirectOutput(processLog.toFile()).start();
		return awaitMonitorStartup(monitor, eventLog, diagnosticLog, processLog, startupStarted, Duration.ofSeconds(30));
	}

	static ForegroundMonitor awaitMonitorStartup(Process monitor, Path eventLog, Path diagnosticLog, Path processLog,
			long startupStarted, Duration startupTimeout) throws IOException, InterruptedException {
		// Own the child from launch until a ready handle is returned, including failed/aborted startup.
		var owner = new ForegroundMonitor(monitor, eventLog, processLog);
		try {
			try {
				TestAwait.awaitTrue(() -> !monitor.isAlive() || logContains(diagnosticLog, "monitorStarted="),
					startupTimeout, "the desktop monitor to start");
			} catch (AssertionError timedOut) {
				// Recheck the marker and process together at the deadline.
			}
			if (monitor.isAlive() && logContains(diagnosticLog, "monitorStarted=")) return owner;
			long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startupStarted);
			String state = monitor.isAlive() ? "still running" : "exited with code " + monitor.exitValue();
			throw new IOException("GUI environment monitor did not report ready within " + elapsedMillis
				+ " ms (process " + state + "; log=" + processLog + ")");
		} catch (IOException | InterruptedException | RuntimeException | Error startupFailure) {
			try {
				owner.close();
			} catch (IOException | InterruptedException | RuntimeException cleanupFailure) {
				startupFailure.addSuppressed(cleanupFailure);
			}
			if (startupFailure instanceof InterruptedException) Thread.currentThread().interrupt();
			if (startupFailure instanceof IOException && Files.exists(processLog)) {
				try {
					String output = owner.processDiagnostics().strip();
					if (!output.isEmpty()) startupFailure.addSuppressed(new IOException("Desktop monitor output: " + output));
					else startupFailure.addSuppressed(new IOException("Desktop monitor output was empty (no process-stage marker received)"));
				} catch (IOException diagnosticFailure) {
					startupFailure.addSuppressed(diagnosticFailure);
				}
			}
			throw startupFailure;
		}
	}

	static boolean logContains(Path log, String marker) {
		try {
			return Files.exists(log) && Files.readString(log, StandardCharsets.UTF_8).contains(marker);
		} catch (IOException unreadable) {
			return false;
		}
	}

	static Lease acquire(Path lockFile, Duration maximumWait) throws IOException, InterruptedException {
		Files.createDirectories(lockFile.toAbsolutePath().getParent());
		long deadline = System.nanoTime() + maximumWait.toNanos();
		FileChannel channel = FileChannel.open(lockFile, StandardOpenOption.CREATE,
			StandardOpenOption.READ, StandardOpenOption.WRITE);
		try {
			while (true) {
				FileLock lock = tryLock(channel);
				if (lock != null) {
					writeOwner(ownerFile(lockFile));
					return new Lease(channel, lock, lockFile);
				}
				if (System.nanoTime() >= deadline) {
					throw new DesktopContendedException("GUI environment contended: another microProject Robot session "
						+ "owns the desktop lock " + lockFile + ". Current owner: " + readOwner(lockFile));
				}
				// Fixed sleep kept: back-off between attempts to take the cross-process desktop lock.
				Thread.sleep(Math.min(RETRY_MILLIS,
					Math.max(1, TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime()))));
			}
		} catch (IOException | InterruptedException | RuntimeException | Error failure) {
			try {
				channel.close();
			} catch (IOException closeFailure) {
				failure.addSuppressed(closeFailure);
			}
			throw failure;
		}
	}

	private static FileLock tryLock(FileChannel channel) throws IOException {
		try {
			return channel.tryLock();
		} catch (OverlappingFileLockException alreadyLockedInThisProcess) {
			return null;
		}
	}

	private static void writeOwner(Path ownerFile) throws IOException {
		String projectDirectory = System.getProperty("microproject.project.dir", "unknown");
		String metadata = "pid=" + ProcessHandle.current().pid() + System.lineSeparator()
			+ "user=" + System.getProperty("user.name", "unknown") + System.lineSeparator()
			+ "started=" + Instant.now() + System.lineSeparator()
			+ "project=" + projectDirectory + System.lineSeparator();
		Files.writeString(ownerFile, metadata, StandardCharsets.UTF_8, StandardOpenOption.CREATE,
			StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
	}

	private static String readOwner(Path lockFile) {
		try {
			return Files.readString(ownerFile(lockFile), StandardCharsets.UTF_8)
				.replaceAll("[\\r\\n]+", "; ").trim();
		} catch (IOException ignored) {
			return "owner metadata unavailable";
		}
	}

	private static Path ownerFile(Path lockFile) {
		return lockFile.resolveSibling(lockFile.getFileName() + ".owner");
	}

	static final class Lease implements AutoCloseable {
		private final FileChannel channel;
		private final FileLock lock;
		private final Path lockFile;
		private boolean closed;

		private Lease(FileChannel channel, FileLock lock, Path lockFile) {
			this.channel = channel;
			this.lock = lock;
			this.lockFile = lockFile;
		}

		Path lockFile() {
			return lockFile;
		}

		@Override
		public void close() throws IOException {
			if (closed) return;
			closed = true;
			try {
				lock.release();
			} finally {
				channel.close();
			}
		}
	}

	static final class DesktopContendedException extends RuntimeException {
		private static final long serialVersionUID = 1L;

		DesktopContendedException(String message) {
			super(message);
		}
	}

	public static final class ForegroundMonitor implements AutoCloseable {
		private final Process process;
		private final Path eventLog;
		private final Path processLog;

		private ForegroundMonitor(Process process, Path eventLog, Path processLog) {
			this.process = process;
			this.eventLog = eventLog;
			this.processLog = processLog;
		}

		public long mark() throws IOException {
			ensureRunning();
			return Files.exists(eventLog) ? Files.size(eventLog) : 0;
		}

		public String eventsSince(long mark) throws IOException {
			ensureRunning();
			if (!Files.exists(eventLog)) return "";
			byte[] contents = Files.readAllBytes(eventLog);
			int start = (int) Math.min(Math.max(0, mark), contents.length);
			return new String(contents, start, contents.length - start, StandardCharsets.UTF_8);
		}

		public String processDiagnostics() throws IOException {
			return Files.exists(processLog) ? Files.readString(processLog, StandardCharsets.UTF_8) : "monitor log unavailable";
		}

		private void ensureRunning() throws IOException {
			if (process.isAlive()) return;
			throw new IOException("GUI environment monitor exited unexpectedly: " + process.exitValue() + ". "
				+ processDiagnostics());
		}

		@Override
		public void close() throws IOException, InterruptedException {
			if (!process.isAlive()) return;
			InterruptedException interrupted = null;
			process.destroy();
			try {
				if (process.waitFor(2, TimeUnit.SECONDS)) return;
			} catch (InterruptedException waitInterrupted) {
				interrupted = waitInterrupted;
			}
			// destroyForcibly() can return before the child releases its redirected log on Windows.
			process.destroyForcibly();
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
			while (process.isAlive()) {
				long remaining = deadline - System.nanoTime();
				if (remaining <= 0) break;
				try {
					process.waitFor(remaining, TimeUnit.NANOSECONDS);
					break;
				} catch (InterruptedException waitInterrupted) {
					if (interrupted == null) interrupted = waitInterrupted;
					else interrupted.addSuppressed(waitInterrupted);
				}
			}
			if (process.isAlive()) {
				IOException stillAlive = new IOException("GUI environment monitor did not terminate: " + process.pid());
				if (interrupted == null) throw stillAlive;
				interrupted.addSuppressed(stillAlive);
			}
			if (interrupted != null) {
				Thread.currentThread().interrupt();
				throw interrupted;
			}
		}
	}
}
