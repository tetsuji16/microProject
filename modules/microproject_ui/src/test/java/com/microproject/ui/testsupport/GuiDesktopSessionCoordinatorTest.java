/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GuiDesktopSessionCoordinatorTest {
	@TempDir
	Path temporaryDirectory;

	@Test
	void foreignForegroundCannotReceiveAKeyEvenWithoutWindowOverlap() {
		var keys = new java.util.ArrayList<Integer>();
		var released = new java.util.ArrayList<Integer>();
		var dispatch = new GuiRobot.KeyboardDispatch(
			key -> GuiDesktopSessionCoordinator.requireKeyboardOwner(123L,
				new GuiDesktopSessionCoordinator.KeyboardForeground(0x22L, 456L)),
			keys::add, released::add);
		var failure = assertThrows(GuiDesktopSessionCoordinator.DesktopContendedException.class,
			() -> dispatch.press(java.awt.event.KeyEvent.VK_A));
		assertTrue(failure.getMessage().contains("foregroundPid=456"), failure.getMessage());
		assertTrue(failure.getMessage().contains("expectedPid=123"), failure.getMessage());
		assertTrue(keys.isEmpty());
		assertTrue(released.isEmpty());
	}


	@Test
	void missingNativeForegroundCannotAuthorizeKeyDispatch() {
		var failure = assertThrows(IllegalStateException.class,
			() -> GuiDesktopSessionCoordinator.requireKeyboardOwner(123,
				new GuiDesktopSessionCoordinator.KeyboardForeground(0, 0)));
		assertTrue(failure.getMessage().contains("GUI_ENVIRONMENT_MONITOR_UNAVAILABLE"));
		GuiDesktopSessionCoordinator.requireKeyboardOwner(123,
			new GuiDesktopSessionCoordinator.KeyboardForeground(0x55, 123));
	}

	/** Reports a handoff in progress for the first reads, then the settled window. */
	private static java.util.function.Supplier<GuiDesktopSessionCoordinator.KeyboardForeground> handoffTo(long pid, int pendingReads) {
		var reads = new java.util.concurrent.atomic.AtomicInteger();
		return () -> {
			if (reads.getAndIncrement() < pendingReads)
				throw new GuiDesktopSessionCoordinator.ForegroundTransitionException("GUI_ENVIRONMENT_MONITOR_UNAVAILABLE: changing");
			return new GuiDesktopSessionCoordinator.KeyboardForeground(0x33L, pid);
		};
	}

	@Test
	void keyWaitsForAForegroundHandoffAndIsSentOnceTheOwnWindowSettles() {
		var keys = new java.util.ArrayList<Integer>();
		var probe = handoffTo(123L, 2);
		new GuiRobot.KeyboardDispatch(key -> GuiDesktopSessionCoordinator.requireKeyboardOwner(123L,
			GuiDesktopSessionCoordinator.settledForeground(probe, Duration.ofSeconds(5))), keys::add, key -> { })
			.press(java.awt.event.KeyEvent.VK_ENTER);
		assertEquals(java.util.List.of(java.awt.event.KeyEvent.VK_ENTER), keys);
	}

	@Test
	void keyIsRefusedWhenTheHandoffSettlesOnAnotherProcessOrNeverSettles() {
		var keys = new java.util.ArrayList<Integer>();
		var foreign = handoffTo(456L, 2);
		assertThrows(GuiDesktopSessionCoordinator.DesktopContendedException.class,
			() -> new GuiRobot.KeyboardDispatch(key -> GuiDesktopSessionCoordinator.requireKeyboardOwner(123L,
				GuiDesktopSessionCoordinator.settledForeground(foreign, Duration.ofSeconds(5))), keys::add, key -> { })
				.press(java.awt.event.KeyEvent.VK_ENTER));
		assertThrows(GuiDesktopSessionCoordinator.ForegroundTransitionException.class,
			() -> GuiDesktopSessionCoordinator.settledForeground(handoffTo(123L, Integer.MAX_VALUE), Duration.ofMillis(50)));
		assertTrue(keys.isEmpty());
	}

	@Test
	void blockedChordReleasesOnlyKeysThatRobotAlreadyPressedInReverseOrder() {
		var events = new java.util.ArrayList<String>();
		var permitted = new java.util.concurrent.atomic.AtomicBoolean(true);
		var dispatch = new GuiRobot.KeyboardDispatch(
			key -> { if (!permitted.get()) throw new GuiDesktopSessionCoordinator.DesktopContendedException("foreign"); },
			key -> events.add("press:" + key), key -> events.add("release:" + key));
		int ctrl = java.awt.event.KeyEvent.VK_CONTROL;
		int alt = java.awt.event.KeyEvent.VK_ALT;
		int a = java.awt.event.KeyEvent.VK_A;
		dispatch.press(ctrl);
		dispatch.press(alt);
		permitted.set(false);
		assertThrows(GuiDesktopSessionCoordinator.DesktopContendedException.class, () -> dispatch.press(a));
		dispatch.release(a);
		dispatch.release(alt);
		dispatch.release(ctrl);
		assertEquals(java.util.List.of("press:" + ctrl, "press:" + alt, "release:" + alt, "release:" + ctrl), events);
	}

	@Test
	void keyUpCompletesOwnPressEvenIfActionChangedForeground() {
		var permitted = new java.util.concurrent.atomic.AtomicBoolean(true);
		var released = new java.util.ArrayList<Integer>();
		var dispatch = new GuiRobot.KeyboardDispatch(
			key -> { if (!permitted.get()) throw new AssertionError("must not verify owned key release"); },
			key -> {}, released::add);
		int enter = java.awt.event.KeyEvent.VK_ENTER;
		dispatch.press(enter);
		permitted.set(false);
		dispatch.release(enter);
		dispatch.release(enter);
		assertEquals(java.util.List.of(enter), released);
	}

	@Test
	void failedKeyReleaseRetainsOwnershipForExplicitCleanup() {
		var attempts = new java.util.ArrayList<Integer>();
		var failRelease = new java.util.concurrent.atomic.AtomicBoolean(true);
		var dispatch = new GuiRobot.KeyboardDispatch(key -> {}, key -> {}, key -> {
			attempts.add(key);
			if (failRelease.get()) throw new IllegalStateException("native key-up failed");
		});
		int alt = java.awt.event.KeyEvent.VK_ALT;
		dispatch.press(alt);
		assertThrows(IllegalStateException.class, () -> dispatch.release(alt));
		failRelease.set(false);
		dispatch.release(alt);
		dispatch.release(alt);
		assertEquals(java.util.List.of(alt, alt), attempts, "only a key whose release failed remains owned");
	}

	@Test
	void competingRobotSessionGetsAnExplicitEnvironmentContentionFailure() throws Exception {
		Path lockFile = temporaryDirectory.resolve("shared-desktop.lock");
		try (GuiDesktopSessionCoordinator.Lease _ = GuiDesktopSessionCoordinator.acquire(lockFile,
				Duration.ofMillis(100))) {
			String competingProcess = runProbe(lockFile, "100");
			assertTrue(competingProcess.startsWith("CONTENDED"), competingProcess);
			assertTrue(competingProcess.contains("GUI environment contended"), competingProcess);
			assertTrue(competingProcess.contains("pid=" + ProcessHandle.current().pid()), competingProcess);
		}
		assertTrue(runProbe(lockFile, "1000").startsWith("ACQUIRED"));
	}

	@Test
	void contentionMarkerStopsLaterForksBeforeTheyReachRobotSetup() throws Exception {
		Path marker = temporaryDirectory.resolve("environment-contended.marker");
		GuiDesktopSessionCoordinator.failIfEnvironmentContended(marker);
		GuiDesktopSessionCoordinator.markEnvironmentContended(marker, "foreign foreground window overlapped the test frame");
		GuiDesktopSessionCoordinator.DesktopContendedException failure = assertThrows(
			GuiDesktopSessionCoordinator.DesktopContendedException.class,
			() -> GuiDesktopSessionCoordinator.failIfEnvironmentContended(marker));
		assertTrue(failure.getMessage().contains("later Robot tests were stopped before their setup"));
		assertTrue(failure.getMessage().contains("foreign foreground window overlapped"));
	}

	@Test
	void monitorDiagnosticsDoNotBecomeForegroundOverlapEvents() throws Exception {
		assumeTrue(System.getProperty("os.name", "").toLowerCase().contains("windows"));
		Path projectDirectory = Path.of("").toAbsolutePath();
		while (projectDirectory != null
			&& !Files.isRegularFile(projectDirectory.resolve(".github/scripts/capture-gui-desktop-state.ps1"))) {
			projectDirectory = projectDirectory.getParent();
		}
		assertTrue(projectDirectory != null, "could not find the repository root for the desktop monitor script");
		String previousProjectDirectory = System.getProperty("microproject.project.dir");
		System.setProperty("microproject.project.dir", projectDirectory.toString());
		Path eventLog;
		try {
			try (GuiDesktopSessionCoordinator.ForegroundMonitor monitor =
					GuiDesktopSessionCoordinator.monitorForegroundOverlaps(temporaryDirectory)) {
				long eventMark = GuiDesktopSessionCoordinator.beginRobotTest(monitor);
				try {
					try (var files = Files.list(temporaryDirectory)) {
						eventLog = files.filter(path -> path.getFileName().toString().startsWith("desktop-overlap-")
							&& path.getFileName().toString().endsWith(".log")
							&& !path.getFileName().toString().endsWith(".diagnostic.log"))
							.findFirst().orElseThrow(() -> new AssertionError("desktop event log was not created"));
					}
					Path diagnosticLog = eventLog.resolveSibling(eventLog.getFileName().toString()
						.replaceFirst("\\.log$", ".diagnostic.log"));
					try {
						TestAwait.awaitTrue(() -> GuiDesktopSessionCoordinator.logContains(diagnosticLog,
							"monitorFirstOverlapProbeExited="), Duration.ofSeconds(10), "the first overlap probe");
					} catch (AssertionError timedOut) {
						// asserted below
					}
					assertTrue(Files.readString(diagnosticLog, StandardCharsets.UTF_8)
						.contains("monitorFirstOverlapProbeExited="),
						"monitor did not complete its first overlap probe before the test deadline");
					assertTrue(monitor.eventsSince(eventMark).isBlank(),
						"monitor diagnostics must not be treated as foreground-overlap events");
					Files.writeString(eventLog, "GUI_ENVIRONMENT_CONTENDED observed=" + Instant.now()
						+ " foreground pid=42 process=foreign class=Window title=foreign bounds=0,0,1,1 "
						+ "overlaps=testWindow=fixture testBounds=0,0,1,1" + System.lineSeparator(),
						StandardCharsets.UTF_8, StandardOpenOption.APPEND);
					GuiDesktopSessionCoordinator.DesktopContendedException failure = assertThrows(
						GuiDesktopSessionCoordinator.DesktopContendedException.class,
						GuiDesktopSessionCoordinator::verifyDesktopBeforeRobotInput);
					assertTrue(failure.getMessage().contains("Robot input blocked before dispatch"), failure.getMessage());
				} finally {
					GuiDesktopSessionCoordinator.endRobotTest(monitor);
				}
			}
		} finally {
			if (previousProjectDirectory == null) System.clearProperty("microproject.project.dir");
			else System.setProperty("microproject.project.dir", previousProjectDirectory);
		}
		String eventText = Files.readString(eventLog, StandardCharsets.UTF_8);
		assertTrue(eventText.contains("GUI_ENVIRONMENT_CONTENDED observed="), eventText);
		assertFalse(eventText.contains("monitorFirst") || eventText.contains("monitorSlow")
			|| eventText.contains("monitorPid=") || eventText.contains("monitorStarted=")
			|| eventText.contains("monitorStopped="), eventText);
		Path diagnosticLog = eventLog.resolveSibling(eventLog.getFileName().toString()
			.replaceFirst("\\.log$", ".diagnostic.log"));
		String diagnosticText = Files.readString(diagnosticLog, StandardCharsets.UTF_8);
		assertTrue(diagnosticText.contains("monitorPid="), diagnosticText);
		assertTrue(diagnosticText.contains("monitorStarted="), diagnosticText);
		assertTrue(diagnosticText.contains("monitorFirstTargetCheckExited="), diagnosticText);
		assertTrue(diagnosticText.contains("monitorFirstOverlapProbeExited="), diagnosticText);
		Path processLog;
		try (var files = Files.list(temporaryDirectory)) {
			processLog = files.filter(path -> path.getFileName().toString().startsWith("desktop-monitor-process-"))
				.findFirst().orElseThrow();
		}
		String stages = Files.readString(processLog, StandardCharsets.UTF_8);
		int prior = -1;
		for (String stage : java.util.List.of("monitorProcessStartedUtc=", "monitorTypeInitializationEnteredUtc=",
				"monitorTypeInitializationExitedUtc=", "monitorLogOpenEnteredUtc=", "monitorReadyUtc=")) {
			int index = stages.indexOf(stage);
			assertTrue(index > prior, stage + " missing or out of order: " + stages);
			assertFalse(eventText.contains(stage), eventText);
			prior = index;
		}
	}

	@Test
	void startupTimeoutReleasesLogBeforeReturningFailure() {
		var child = new DelayedExitProcess();
		IOException failure = assertThrows(IOException.class, () -> start(child, Duration.ZERO));
		assertTrue(failure.getMessage().contains("did not report ready"), failure.toString());
		assertFalse(child.isAlive(), "the redirected log is still held by the child");
		assertEquals("destroy;wait;force;wait;", child.calls.toString());
	}

	@Test
	void timedOutStartupRetainsLastProcessStageAndEmptyOutputIsExplicit() throws IOException {
		var child = new DelayedExitProcess();
		var processLog = temporaryDirectory.resolve("process.log");
		Files.writeString(processLog, "monitorProcessStartedUtc=2027-01-01T00:00:00Z\n"
			+ "monitorTypeInitializationEnteredUtc=2027-01-01T00:00:01Z\n");
		IOException failure = assertThrows(IOException.class, () -> start(child, Duration.ZERO));
		assertTrue(failure.getMessage().contains("did not report ready"));
		assertTrue(Arrays.stream(failure.getSuppressed()).anyMatch(problem ->
			problem.getMessage().contains("monitorTypeInitializationEnteredUtc=")
				&& !problem.getMessage().contains("monitorReadyUtc=")));
		assertFalse(child.isAlive());
		Files.writeString(processLog, "");
		var second = new DelayedExitProcess();
		IOException empty = assertThrows(IOException.class, () -> start(second, Duration.ZERO));
		assertTrue(Arrays.stream(empty.getSuppressed()).anyMatch(problem ->
			problem.getMessage().contains("no process-stage marker received")));
		assertFalse(second.isAlive());
	}

	@Test
	void interruptedStartupReapsChildAndRestoresCallerInterrupt() {
		var child = new DelayedExitProcess();
		try {
			Thread.currentThread().interrupt();
			assertThrows(InterruptedException.class, () -> start(child, Duration.ofSeconds(30)));
			assertTrue(Thread.currentThread().isInterrupted(), "caller interrupt must survive cleanup");
			assertFalse(child.isAlive(), "interrupted acquisition leaked its child");
			assertEquals("destroy;wait;force;wait;", child.calls.toString());
		} finally {
			Thread.interrupted();
		}
	}

	@Test
	void startupFailureStaysPrimaryWhenTerminationFails() {
		var child = new DelayedExitProcess();
		child.stubborn = true;
		IOException failure = assertThrows(IOException.class, () -> start(child, Duration.ZERO));
		assertTrue(failure.getMessage().contains("did not report ready"));
		assertTrue(Arrays.stream(failure.getSuppressed())
			.anyMatch(problem -> problem.getMessage().contains("did not terminate")));
		assertEquals("destroy;wait;force;wait;", child.calls.toString());
	}

	@Test
	void interruptedTerminationWaitStillReapsChildAndPreservesStartupFailure() {
		var child = new DelayedExitProcess();
		child.interruptForceWait = true;
		try {
			IOException failure = assertThrows(IOException.class, () -> start(child, Duration.ZERO));
			assertTrue(failure.getMessage().contains("did not report ready"));
			assertTrue(Arrays.stream(failure.getSuppressed()).anyMatch(InterruptedException.class::isInstance));
			assertTrue(Thread.currentThread().isInterrupted());
			assertFalse(child.isAlive());
			assertEquals("destroy;wait;force;wait;wait;", child.calls.toString());
		} finally {
			Thread.interrupted();
		}
	}

	@Test
	void readyMonitorTransfersOwnershipUntilCallerCloses() throws Exception {
		var child = new DelayedExitProcess();
		Files.writeString(temporaryDirectory.resolve("diagnostic.log"), "monitorStarted=now");
		try (var monitor = start(child, Duration.ZERO)) {
			assertTrue(monitor != null && child.isAlive());
			assertEquals("", child.calls.toString());
		}
		assertFalse(child.isAlive());
		assertEquals("destroy;wait;force;wait;", child.calls.toString());
	}

	private GuiDesktopSessionCoordinator.ForegroundMonitor start(DelayedExitProcess child, Duration timeout)
			throws IOException, InterruptedException {
		return GuiDesktopSessionCoordinator.awaitMonitorStartup(child, temporaryDirectory.resolve("events.log"),
			temporaryDirectory.resolve("diagnostic.log"), temporaryDirectory.resolve("process.log"),
			System.nanoTime(), timeout);
	}

	/** Sending a signal alone does not release the redirected file; only observed process exit does. */
	private static final class DelayedExitProcess extends Process {
		final StringBuilder calls = new StringBuilder();
		boolean alive = true;
		boolean forced;
		boolean stubborn;
		boolean interruptForceWait;
		@Override public long pid() { return 42L; }
		@Override public boolean isAlive() { return alive; }
		@Override public void destroy() { calls.append("destroy;"); }
		@Override public Process destroyForcibly() { calls.append("force;"); forced = true; return this; }
		@Override public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException {
			if (timeout <= 0) throw new AssertionError("cleanup wait must be bounded and positive");
			calls.append("wait;");
			if (forced && interruptForceWait) {
				interruptForceWait = false;
				throw new InterruptedException("interrupted while waiting for force");
			}
			if (forced && !stubborn) alive = false;
			return !alive;
		}
		@Override public int waitFor() { throw new AssertionError("unbounded cleanup wait"); }
		@Override public int exitValue() { if (alive) throw new IllegalThreadStateException(); return 0; }
		@Override public OutputStream getOutputStream() { return OutputStream.nullOutputStream(); }
		@Override public InputStream getInputStream() { return InputStream.nullInputStream(); }
		@Override public InputStream getErrorStream() { return InputStream.nullInputStream(); }
	}

	private static String runProbe(Path lockFile, String waitMillis) throws Exception {
		Path classes = Path.of(GuiDesktopSessionCoordinatorTest.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		String javaExecutable = Path.of(System.getProperty("java.home"), "bin",
			System.getProperty("os.name", "").toLowerCase().contains("windows") ? "java.exe" : "java").toString();
		Process child = new ProcessBuilder(javaExecutable, "-cp", classes.toString(),
			GuiDesktopSessionLockProbe.class.getName(), lockFile.toString(), waitMillis)
			.start();
		if (!child.waitFor(5, TimeUnit.SECONDS)) {
			child.destroyForcibly();
			throw new AssertionError("desktop-lock child process did not finish within 5 seconds");
		}
		String output = new String(child.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
		String errors = new String(child.getErrorStream().readAllBytes(), StandardCharsets.UTF_8).trim();
		org.junit.jupiter.api.Assertions.assertEquals(0, child.exitValue(), errors);
		return output;
	}
}
