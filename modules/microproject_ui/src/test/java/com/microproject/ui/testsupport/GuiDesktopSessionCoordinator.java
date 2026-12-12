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
		Path launchDiagnosticLog = artifactDirectory.resolve("desktop-monitor-launch-" + sessionId + ".diagnostic.log");
		Path processLog = artifactDirectory.resolve("desktop-monitor-process-" + sessionId + ".log");
		long startupStarted = System.nanoTime();
		Files.writeString(launchDiagnosticLog, "monitorProcessStartRequestedUtc=" + Instant.now()
			+ System.lineSeparator(), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
		long processBuilderStart = System.nanoTime();
		Process monitor;
		try {
			monitor = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
				"-ExecutionPolicy", "Bypass", "-File", script.toString(), "-TargetPid", processId,
				"-Watch", "-LogFile", eventLog.toString(), "-DiagnosticLogFile", diagnosticLog.toString()).redirectErrorStream(true)
				.redirectOutput(processLog.toFile()).start();
		} catch (IOException launchFailure) {
			String launchOutput = Files.readString(launchDiagnosticLog, StandardCharsets.UTF_8);
			throw new IOException("GUI environment monitor process start failed (launchDiagnosticLog="
				+ launchDiagnosticLog + "): " + launchOutput.trim(), launchFailure);
		}
		long processBuilderElapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - processBuilderStart);
		Files.writeString(launchDiagnosticLog, "monitorProcessStartReturnedUtc=" + Instant.now()
			+ " elapsedMs=" + processBuilderElapsedMillis + " pid=" + monitor.pid() + System.lineSeparator(),
			StandardCharsets.UTF_8, StandardOpenOption.APPEND);
		try {
			TestAwait.awaitTrue(() -> !monitor.isAlive() || logContains(diagnosticLog, "monitorStarted="),
				Duration.ofSeconds(30), "the desktop monitor to start");
		} catch (AssertionError timedOut) {
			// reported below with the process state
		}
		if (monitor.isAlive() && logContains(diagnosticLog, "monitorStarted=")) {
			return new ForegroundMonitor(monitor, eventLog, processLog);
		}
		long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startupStarted);
		String processState = monitor.isAlive() ? "still running" : "exited with code " + monitor.exitValue();
		monitor.destroyForcibly();
		boolean processExitedAfterDestroy = monitor.waitFor(5, TimeUnit.SECONDS);
		String failureOutput = Files.exists(processLog) ? Files.readString(processLog, StandardCharsets.UTF_8) : "no process output";
		String diagnosticOutput = Files.exists(diagnosticLog)
			? Files.readString(diagnosticLog, StandardCharsets.UTF_8) : "no diagnostic log";
		String launchDiagnosticOutput = Files.exists(launchDiagnosticLog)
			? Files.readString(launchDiagnosticLog, StandardCharsets.UTF_8) : "no launch diagnostic log";
		throw new IOException("GUI environment monitor did not report ready within " + elapsedMillis + " ms (process "
			+ processState + "; exitedAfterDestroy=" + processExitedAfterDestroy + "; log=" + processLog
			+ "; diagnosticLog=" + diagnosticLog + "; launchDiagnosticLog=" + launchDiagnosticLog
			+ "): process output: " + failureOutput.trim() + "; diagnostic output: " + diagnosticOutput.trim()
			+ "; launch diagnostic output: " + launchDiagnosticOutput.trim());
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
			process.destroy();
			if (!process.waitFor(2, TimeUnit.SECONDS)) {
				process.destroyForcibly();
				if (!process.waitFor(2, TimeUnit.SECONDS)) {
					throw new IOException("GUI environment monitor did not terminate: " + process.pid());
				}
			}
		}
	}
}
